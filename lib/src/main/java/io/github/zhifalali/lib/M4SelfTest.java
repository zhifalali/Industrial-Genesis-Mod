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
import java.util.Map;
import java.util.function.BooleanSupplier;

/** M4 无人值守自检：在服务端启动后跑一遍 R1/R2/R5/R15 的硬指标并写日志。 */
public final class M4SelfTest {

    private static final Logger LOGGER = LogUtils.getLogger();

    private M4SelfTest() {
    }

    public static boolean run() {
        List<String> failures = new ArrayList<>();
        int[] checks = {0};
        long start = System.nanoTime();

        check("R1-levels", failures, checks, () -> {
            UnitScale s = UnitScale.DEFAULT;
            boolean ok = s.level(108_000) == 30 && s.level(16_200) == 4 && s.level(37_800) == 10
                    && s.level(108_000 - 3_600) == 29;
            LOGGER.info("[zhifalali][M4] R1 levels: 108000u->{} 16200u->{} 37800u->{} delta={}px "
                            + "(legacy 24px in R1 superseded by §17 formula)",
                    s.level(108_000), s.level(16_200), s.level(37_800),
                    s.level(37_800) - s.level(16_200));
            return ok;
        });

        check("R1-dirty-chain", failures, checks, () -> {
            FluidWorld world = new FluidWorld(UnitScale.DEFAULT, 2048);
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
            world.setLiquid(new CellPos(8, 0, 8), FluidCell.pure(108_000));
            world.tick(13);
            world.tick(14);
            for (CellPos p : world.engine().dirtyCells()) {
                if (Math.abs(p.x() - 8) + Math.abs(p.y()) + Math.abs(p.z() - 8) > 1) {
                    return false;
                }
            }
            return world.levelActiveCount() > 0 && world.levelActiveCount() <= 5;
        });

        check("R2-lake-16x16-20ticks", failures, checks, () -> {
            UnitScale scale = UnitScale.DEFAULT;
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
            LOGGER.info("[zhifalali][M4] R2 lake 16x16: level gap {}u (limit {}u), total {} (expected {})",
                    max - min, scale.uPerLevel(), sum, total);
            return max - min <= scale.uPerLevel() && world.engine().totalVolume() == total;
        });

        check("perf-1000-active", failures, checks, () -> {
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

        check("R15-fluid-column-and-mesher", failures, checks, () -> {
            UnitScale scale = UnitScale.DEFAULT;
            boolean ok = FluidColumn.mesh(scale, 1).size() == 5
                    && FluidColumn.mesh(scale, 30).size() == 13
                    && FluidColumn.mesh(scale, 60).size() == 25
                    && FluidColumn.mesh(scale, 0).isEmpty()
                    && FluidColumn.heightPx(scale, 16_200) == 4
                    && FluidColumn.heightPx(scale, 108_000) == 30;
            for (int level = 1; level <= 60 && ok; level++) {
                List<Quad> quads = FluidColumn.mesh(scale, level);
                long tops = quads.stream().filter(q -> q.axis() == 1 && q.sign() == 1).count();
                ok = quads.size() == 4 * ((level + 9) / 10) + 1 && tops == 1
                        && quads.stream().noneMatch(q -> q.axis() == 1 && q.sign() == -1);
            }
            List<Quad> cube = GreedyMesher.mesh(new FixedVolume(60, 60, 60, 0), 0);
            List<Quad> eight = GreedyMesher.mesh(new FixedVolume(60, 60, 60, -2), 0);
            List<Quad> shell = GreedyMesher.mesh(new FixedVolume(3, 3, 3, 1), 0);
            List<Quad> multi = GreedyMesher.mesh(new SplitVolume(4, 3, 3), 0);
            LOGGER.info("[zhifalali][M4] R15 mesher: cube={} shell3x3={} multiPart={} eightPart={} quads (limit 600)",
                    cube.size(), shell.size(), multi.size(), eight.size());
            return ok && cube.size() == 6 && shell.size() == 12 && multi.size() == 12 && eight.size() <= 600;
        });

        check("R5-tint-glow-interface", failures, checks, () -> {
            int base = FluidAppearance.baseColor("water");
            int c05 = FluidAppearance.tint(base, 0.05, 300.0);
            int c10 = FluidAppearance.tint(base, 0.10, 300.0);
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
            List<Quad> band = InterfaceBand.band(UnitScale.DEFAULT, 30, GreedyMesher.SIDE_FACES);
            LOGGER.info("[zhifalali][M4] R5 tint: c=0.05 0x{} c=0.10 0x{} maxChannelDiff={} light(800/1500/2000)={}/{}/{} bandQuads={}",
                    String.format("%08X", c05), String.format("%08X", c10), diff,
                    FluidAppearance.lightLevel(800.0), FluidAppearance.lightLevel(1500.0),
                    FluidAppearance.lightLevel(2000.0), band.size());
            return ok && band.size() == 4 && IGVoxel.bandForHeight(59) == 5;
        });

        check("forge-be-nbt-roundtrip", failures, checks, () -> {
            FluidCellBlockEntity be = new FluidCellBlockEntity(BlockPos.ZERO,
                    ModFluids.FLUID_CELL_BLOCK.get().defaultBlockState());
            be.setCell(108_000, 0.05, 900.0, "water");
            CompoundTag tag = be.saveWithoutMetadata();
            FluidCellBlockEntity copy = new FluidCellBlockEntity(BlockPos.ZERO,
                    ModFluids.FLUID_CELL_BLOCK.get().defaultBlockState());
            copy.load(tag);
            LOGGER.info("[zhifalali][M4] forge roundtrip: block={} fluidType={} amount={} c={} T={} light={}",
                    ModFluids.FLUID_CELL_BLOCK.getId(), ModFluids.TEST_FLUID_TYPE.getId(),
                    copy.amountU(), copy.concentration(), copy.temperatureK(),
                    FluidAppearance.lightLevel(copy.temperatureK()));
            return copy.amountU() == 108_000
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
            return (x / 30) * 4 + (y / 30) * 2 + (z / 30);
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
