package io.github.zhifalali.lib;

import com.mojang.logging.LogUtils;
import io.github.zhifalali.lib.block.FluidCellBlockEntity;
import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.FluidAppearance;
import io.github.zhifalali.lib.render.FluidColumn;
import io.github.zhifalali.lib.render.GreedyMesher;
import io.github.zhifalali.lib.render.GreedyMesher.Quad;
import io.github.zhifalali.lib.render.IGVoxel;
import io.github.zhifalali.lib.render.InterfaceBand;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.world.FluidWorld;
import io.github.zhifalali.lib.world.FluidWorldBench;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** M4 无人值守自检：在服务端启动后跑一遍 R1/R2/R5/R15 的硬指标并写日志；量纲基边长 B=10 与 B=20 都跑。 */
public final class M4SelfTest {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** 任务书要求同时支持并测试的两个基边长。 */
    public static final int[] TESTED_BASES = {10, 20};

    private M4SelfTest() {
    }

    public static boolean run() {
        List<String> failures = new ArrayList<>();
        int[] checks = {0};
        long start = System.nanoTime();

        for (int base : TESTED_BASES) {
            UnitScale scale = UnitScale.ofBase(base, UnitScale.DEFAULT_SCALE);
            String suffix = "[B=" + base + "]";
            check("R1-levels" + suffix, failures, checks, () -> {
                long capacity = scale.cellCapacity();
                long levels = scale.levels();
                long uPerLevel = scale.uPerLevel();
                boolean ok = scale.level(0) == 0
                        && scale.level(uPerLevel - 1) == 0
                        && scale.level(uPerLevel) == 1
                        && scale.level(capacity / 2) == levels / 2
                        && scale.level(capacity - uPerLevel) == levels - 1
                        && scale.level(capacity) == levels
                        && scale.level(capacity + 12_345) == levels
                        && scale.renderHeight(capacity) == 1.0F;
                LOGGER.info("[zhifalali][M4] R1 levels {}: full={}u->{} cap/2={}u->{} oneLevel={}u->{} drop={} (legacy 60-base 108000u/16200u/37800u examples superseded by §17 formula)",
                        suffix, capacity, scale.level(capacity), capacity / 2, scale.level(capacity / 2),
                        uPerLevel, scale.level(uPerLevel), scale.level(capacity) - scale.level(capacity - uPerLevel));
                return ok;
            });

            check("R1-dirty-chain" + suffix, failures, checks, () -> {
                long half = scale.cellCapacity() / 2;
                FluidWorld world = new FluidWorld(scale, 2048);
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        world.newCell(new CellPos(x, 0, z), "water");
                    }
                }
                for (long tick = 1; tick <= 12; tick++) {
                    world.tick(tick);
                }
                if (world.levelActiveCount() != 0) {
                    return false;
                }
                world.setLiquid(new CellPos(8, 0, 8), FluidCell.pure(half));
                world.tick(13);
                world.tick(14);
                for (CellPos p : world.engine().dirtyCells()) {
                    if (Math.abs(p.x() - 8) + Math.abs(p.y()) + Math.abs(p.z() - 8) > 1) {
                        return false;
                    }
                }
                return world.levelActiveCount() > 0 && world.levelActiveCount() <= 5;
            });

            check("R2-lake-16x16-20ticks" + suffix, failures, checks, () -> {
                long cap = scale.cellCapacity();
                FluidWorld world = new FluidWorld(scale, 2048);
                long total = 0;
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        CellPos p = new CellPos(x, 0, z);
                        world.newCell(p, "water");
                        long amount = ((x + z) % 2 == 0) ? 0L : cap;
                        world.setLiquid(p, FluidCell.pure(amount));
                        total += amount;
                    }
                }
                for (long tick = 1; tick <= 20; tick++) {
                    world.tick(tick);
                }
                long min = Long.MAX_VALUE;
                long max = Long.MIN_VALUE;
                long sum = 0;
                for (CellPos p : world.positions()) {
                    long amount = world.liquid(p).amount();
                    min = Math.min(min, amount);
                    max = Math.max(max, amount);
                    sum += amount;
                }
                LOGGER.info("[zhifalali][M4] R2 lake 16x16 {}: level gap {}u (limit {}u), total {} (expected {})",
                        suffix, max - min, scale.uPerLevel(), sum, total);
                return max - min <= scale.uPerLevel() && world.engine().totalVolume() == total;
            });

            check("R15-fluid-column-and-mesher" + suffix, failures, checks, () -> {
                int levels = Math.toIntExact(scale.levels());
                int side = Math.toIntExact(scale.sideLength());
                long cap = scale.cellCapacity();
                long uPerLevel = scale.uPerLevel();
                boolean ok = FluidColumn.mesh(scale, 1).size() == 5
                        && FluidColumn.mesh(scale, levels).size() == 4 * ((levels + 9) / 10) + 1
                        && FluidColumn.mesh(scale, 0).isEmpty()
                        && FluidColumn.heightPx(scale, cap / 2) == levels / 2
                        && FluidColumn.heightPx(scale, cap - uPerLevel) == levels - 1;
                for (int level = 1; level <= levels && ok; level++) {
                    List<Quad> quads = FluidColumn.mesh(scale, level);
                    long tops = quads.stream().filter(q -> q.axis() == 1 && q.sign() == 1).count();
                    ok = quads.size() == 4 * ((level + 9) / 10) + 1 && tops == 1
                            && quads.stream().noneMatch(q -> q.axis() == 1 && q.sign() == -1);
                }
                List<Quad> cube = GreedyMesher.mesh(new FixedVolume(side, side, side, 0), 0);
                List<Quad> eight = GreedyMesher.mesh(new FixedVolume(side, side, side, -2), 0);
                List<Quad> shell = GreedyMesher.mesh(new FixedVolume(3, 3, 3, 1), 0);
                List<Quad> multi = GreedyMesher.mesh(new SplitVolume(4, 3, 3), 0);
                LOGGER.info("[zhifalali][M4] R15 mesher {}: side={} levels={} cube={} shell3x3={} multiPart={} eightPart={} quads (limit 600)",
                        suffix, side, levels, cube.size(), shell.size(), multi.size(), eight.size());
                return ok && cube.size() == 6 && shell.size() == 12 && multi.size() == 12 && eight.size() <= 600;
            });

            check("R5-tint-glow-interface" + suffix, failures, checks, () -> {
                int levels = Math.toIntExact(scale.levels());
                int baseColor = FluidAppearance.baseColor("water");
                int c05 = FluidAppearance.tint(baseColor, 0.05, 300.0);
                int c10 = FluidAppearance.tint(baseColor, 0.10, 300.0);
                int diff = 0;
                for (int shift = 0; shift <= 16; shift += 8) {
                    diff = Math.max(diff, Math.abs(((c05 >> shift) & 0xFF) - ((c10 >> shift) & 0xFF)));
                }
                boolean ok = diff >= 4
                        && FluidAppearance.lightLevel(800.0) == 4
                        && FluidAppearance.lightLevel(1500.0) == 9
                        && FluidAppearance.lightLevel(2000.0) == 15
                        && !InterfaceBand.shouldDraw(0.05, 0.06)
                        && InterfaceBand.shouldDraw(0.05, 0.0601);
                List<Quad> band = InterfaceBand.band(scale, levels, GreedyMesher.SIDE_FACES);
                LOGGER.info("[zhifalali][M4] R5 tint {}: c=0.05 0x{} c=0.10 0x{} maxChannelDiff={} light(800/1500/2000)={}/{}/{} bandQuads={} bandForTop={}",
                        suffix, String.format("%08X", c05), String.format("%08X", c10), diff,
                        FluidAppearance.lightLevel(800.0), FluidAppearance.lightLevel(1500.0),
                        FluidAppearance.lightLevel(2000.0), band.size(), IGVoxel.bandForHeight(levels - 1));
                return ok && band.size() == 4
                        && band.stream().allMatch(q -> q.axis() != 1 && q.area() == 2 * (int) scale.sideLength())
                        && IGVoxel.bandForHeight(levels - 1) == (levels - 1) / IGVoxel.LEVELS_PER_BAND;
            });
        }

        check("perf-1000-active[B=" + UnitScale.DEFAULT_BASE_SIDE + "]", failures, checks, () -> {
            FluidWorldBench.Result result = FluidWorldBench.measureSteadyTick();
            LOGGER.info("[zhifalali][M4] perf: {} active cells ({} after), avg {} ms/tick over {}x{} ticks (wall {} ms/tick, cpuTimed={}, limit 2.0 ms), total {} (expected {})",
                    result.activeCells(), result.activeCellsAfter(),
                    String.format(java.util.Locale.ROOT, "%.3f", result.avgMsPerTick()),
                    FluidWorldBench.DEFAULT_MEASURED_WORLDS, FluidWorldBench.TICKS,
                    String.format(java.util.Locale.ROOT, "%.3f", result.wallAvgMsPerTick()),
                    result.cpuTimed(), result.totalVolume(), result.expectedVolume());
            return result.activeCells() == 1000 && result.totalVolume() == result.expectedVolume()
                    && result.avgMsPerTick() < 2.0;
        });

        check("forge-be-nbt-roundtrip", failures, checks, () -> {
            long amount = UnitScale.DEFAULT.cellCapacity() / 2;
            FluidCellBlockEntity be = new FluidCellBlockEntity(BlockPos.ZERO,
                    ModFluids.FLUID_CELL_BLOCK.get().defaultBlockState());
            be.setCell(amount, 0.05, 900.0, "water");
            CompoundTag tag = be.saveWithoutMetadata();
            FluidCellBlockEntity copy = new FluidCellBlockEntity(BlockPos.ZERO,
                    ModFluids.FLUID_CELL_BLOCK.get().defaultBlockState());
            copy.load(tag);
            LOGGER.info("[zhifalali][M4] forge roundtrip: block={} fluidType={} amount={} c={} T={} light={}",
                    ModFluids.FLUID_CELL_BLOCK.getId(), ModFluids.TEST_FLUID_TYPE.getId(),
                    copy.amountU(), copy.concentration(), copy.temperatureK(),
                    FluidAppearance.lightLevel(copy.temperatureK()));
            return copy.amountU() == amount
                    && Math.abs(copy.concentration() - 0.05) < 1e-9
                    && Math.abs(copy.temperatureK() - 900.0) < 1e-9
                    && "water".equals(copy.solventId())
                    && ModFluids.TEST_FLUID.isPresent()
                    && ModFluids.TEST_FLUID_FLOWING.isPresent();
        });

        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        for (String failure : failures) {
            LOGGER.error("[zhifalali][M4] FAIL {}", failure);
        }
        LOGGER.info("[zhifalali][M4] selftest {} ({} checks, {} failures, {} ms)",
                failures.isEmpty() ? "PASS" : "FAIL", checks[0], failures.size(), elapsedMs);
        return failures.isEmpty();
    }

    private static void check(String name, List<String> failures, int[] checks, BooleanSupplier body) {
        checks[0]++;
        try {
            if (!body.getAsBoolean()) {
                failures.add(name);
            }
        } catch (Throwable t) {
            failures.add(name + " threw " + t);
            LOGGER.error("[zhifalali][M4] check {} threw", name, t);
        }
    }

    private static final class FixedVolume implements io.github.zhifalali.lib.render.VoxelVolume {
        private final int sx;
        private final int sy;
        private final int sz;
        private final int mode;

        private FixedVolume(int sx, int sy, int sz, int mode) {
            this.sx = sx;
            this.sy = sy;
            this.sz = sz;
            this.mode = mode;
        }

        @Override
        public int sizeX() {
            return sx;
        }

        @Override
        public int sizeY() {
            return sy;
        }

        @Override
        public int sizeZ() {
            return sz;
        }

        @Override
        public int materialAt(int x, int y, int z) {
            if (mode == 0) {
                return 0;
            }
            if (mode == 1) {
                return (x == 1 && y == 1 && z == 1) ? -1 : 0;
            }
            // 8 个分体：按三轴各切两半编号（side=60→30 块，side=20→10 块，side=10→5 块）。
            return (x / Math.max(1, sx / 2)) * 4 + (y / Math.max(1, sy / 2)) * 2 + (z / Math.max(1, sz / 2));
        }
    }

    private static final class SplitVolume implements io.github.zhifalali.lib.render.VoxelVolume {
        private final int sx;
        private final int sy;
        private final int sz;

        private SplitVolume(int sx, int sy, int sz) {
            this.sx = sx;
            this.sy = sy;
            this.sz = sz;
        }

        @Override
        public int sizeX() {
            return sx;
        }

        @Override
        public int sizeY() {
            return sy;
        }

        @Override
        public int sizeZ() {
            return sz;
        }

        @Override
        public int materialAt(int x, int y, int z) {
            return x < 2 ? 1 : 2;
        }
    }
}
