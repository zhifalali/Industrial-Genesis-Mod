package io.github.zhifalali.lib.world;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.sim.FluidDelta;
import io.github.zhifalali.lib.sim.SimulationNbtCodec;
import io.github.zhifalali.lib.sim.UpdateEngine;
import io.github.zhifalali.lib.sim.UpdateSnapshot;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FluidWorldTest {

    private static final UnitScale SCALE = UnitScale.DEFAULT;
    private static final long CAP = SCALE.cellCapacity();

    private static CellPos pos(int x, int y, int z) {
        return new CellPos(x, y, z);
    }

    @Test
    void engineCellRemovalAndSnapshotRestore() {
        UpdateEngine engine = new UpdateEngine(SCALE);
        CellPos p = pos(1, 2, 3);
        engine.newCell(p, "water");
        assertTrue(engine.isDirty(p));
        assertTrue(engine.positions().contains(p));
        engine.tick(2); // dispatch 清 dirty
        assertFalse(engine.isDirty(p));
        engine.markDirtyWithNeighbors(p);
        UpdateSnapshot.CellSnapshot removed = engine.removeCell(p).orElseThrow();
        assertFalse(engine.hasCell(p));
        assertFalse(engine.isDirty(p));
        engine.putSnapshotCell(p, removed);
        assertEquals(Set.of(p), engine.positions());
        assertTrue(engine.isDirty(p)); // 快照带着移除前的 dirty 状态
        assertThrows(IllegalArgumentException.class, () -> engine.putSnapshotCell(p, removed));
        assertTrue(engine.removeCell(p).isPresent());
        assertTrue(engine.removeCell(p).isEmpty());
    }

    @Test
    void lake16x16LevelsWithinOneLevelIn20Ticks() {
        FluidWorld world = new FluidWorld(SCALE, 2048);
        long total = 0;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                CellPos p = pos(x, 0, z);
                world.newCell(p, "water");
                long amount = ((x + z) % 2 == 0) ? 0L : CAP;
                world.setLiquid(p, FluidCell.pure(amount));
                total += amount;
            }
        }
        assertEquals(256 * CAP / 2, total);
        for (long tick = 1; tick <= 20; tick++) {
            world.tick(tick);
        }
        long min = Long.MAX_VALUE;
        long max = Long.MIN_VALUE;
        for (CellPos p : world.positions()) {
            long amount = world.liquid(p).amount();
            min = Math.min(min, amount);
            max = Math.max(max, amount);
        }
        assertEquals(total, world.engine().totalVolume(), "20 tick 后总量必须守恒（含在途收件箱）");
        assertTrue(max - min <= SCALE.uPerLevel(),
                "20 tick 后级差应 <= 1 级（" + SCALE.uPerLevel() + " u），实际 " + (max - min) + " u");
    }

    @Test
    void lakeCenterPourOnlyRecomputesDirtyChain() {
        FluidWorld world = new FluidWorld(SCALE, 2048);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                world.newCell(pos(x, 0, z), "water");
            }
        }
        for (long tick = 1; tick <= 12; tick++) {
            world.tick(tick);
        }
        assertEquals(0, world.levelActiveCount());
        world.setLiquid(pos(8, 0, 8), FluidCell.pure(108_000));
        world.tick(13);
        world.tick(14);
        Set<CellPos> dirty = world.engine().dirtyCells();
        assertTrue(dirty.contains(pos(8, 0, 8)));
        for (CellPos p : dirty) {
            int distance = Math.abs(p.x() - 8) + Math.abs(p.y()) + Math.abs(p.z() - 8);
            assertTrue(distance <= 1, "不应重算远处格: " + p);
        }
        assertFalse(dirty.contains(pos(0, 0, 0)));
        assertTrue(world.levelActiveCount() > 0);
        assertTrue(world.levelActiveCount() <= 5); // 中心 + 4 个水平邻格（y±1 无 cell）
    }

    @Test
    void injectCascadesDownstreamAndConserves() {
        FluidWorld world = new FluidWorld(SCALE, 2048);
        CellPos src = pos(0, 5, 0);
        long total = CAP + 5000;
        long injected = world.inject(src, "water", FluidDelta.volume(total));
        assertEquals(total, injected);
        assertEquals(CAP, world.liquid(src).amount());
        CellPos below = pos(0, 4, 0);
        assertTrue(world.hasCell(below));
        assertEquals(5000, world.liquid(below).amount());
        assertEquals(total, world.engine().totalVolume());
        // 已有部分液体的格先补满，再向下游溢出
        FluidWorld w2 = new FluidWorld(SCALE, 2048);
        w2.newCell(src, "water");
        w2.setLiquid(src, FluidCell.pure(100_000));
        assertEquals(50_000, w2.inject(src, "water", FluidDelta.volume(50_000)));
        assertEquals(150_000, w2.liquid(src).amount());
        assertEquals(70_000, w2.inject(src, "water", FluidDelta.volume(70_000)));
        assertEquals(CAP, w2.liquid(src).amount());
        assertEquals(4000, w2.liquid(below).amount());
        assertEquals(CAP + 4000, w2.engine().totalVolume());
    }

    @Test
    void injectSkipsOtherSolventAndSolid() {
        FluidWorld world = new FluidWorld(SCALE, 2048, (x, y, z) -> x == 5 && y == 1 && z == 5);
        assertThrows(IllegalArgumentException.class,
                () -> world.inject(pos(5, 1, 5), "water", FluidDelta.volume(100)));
        CellPos top = pos(0, 5, 0);
        CellPos below = pos(0, 4, 0);
        world.newCell(below, "brine");
        world.newCell(top, "water");
        world.setLiquid(top, FluidCell.pure(CAP));
        assertThrows(IllegalArgumentException.class,
                () -> world.inject(top, "brine", FluidDelta.volume(1)));
        long injected = world.inject(top, "water", FluidDelta.volume(100));
        assertEquals(100, injected);
        assertEquals(0, world.liquid(below).amount());
        assertEquals(100, world.liquid(pos(0, 5, -1)).amount()); // DOWN 敌溶剂被跳过，再到 NORTH
    }

    @Test
    void injectAndExtractSoluteRoundingAndConservation() {
        FluidWorld world = new FluidWorld(SCALE, 2048);
        CellPos p = pos(0, 0, 0);
        world.newCell(p, "water");
        long injected = world.inject(p, "water", FluidDelta.of(100_000, Map.of("salt", 1000L)));
        assertEquals(100_000, injected);
        assertEquals(1000, world.liquid(p).solute("salt"));
        FluidDelta out = world.extract(p, 50_000);
        assertEquals(50_000, out.amount());
        assertEquals(500, out.solute("salt"));
        assertEquals(50_000, world.liquid(p).amount());
        assertEquals(500, world.liquid(p).solute("salt"));
        assertEquals(50_000, world.engine().totalVolume());
        assertEquals(500, world.engine().totalSolute("salt"));

        FluidWorld w2 = new FluidWorld(SCALE, 2048);
        w2.newCell(p, "water");
        w2.setLiquid(p, FluidCell.of(10, Map.of("salt", 3L)));
        FluidDelta e = w2.extract(p, 1);
        assertEquals(1, e.amount());
        assertEquals(0, e.solute("salt")); // 溶质向下取整，整数部分留在原格
        assertEquals(9, w2.liquid(p).amount());
        assertEquals(3, w2.liquid(p).solute("salt"));
        assertEquals(3, w2.extract(p, 100).solute("salt"));
    }

    @Test
    void extractPartialSoluteKeepsTotal() {
        FluidWorld world = new FluidWorld(SCALE, 2048);
        CellPos p = pos(2, 0, 2);
        world.newCell(p, "water");
        world.setLiquid(p, FluidCell.of(100_000, Map.of("salt", 1000L, "sugar", 500L)));
        FluidDelta out = world.extract(p, 1);
        assertEquals(1, out.amount());
        assertEquals(0, out.solute("salt"));
        assertEquals(0, out.solute("sugar"));
        assertEquals(99_999, world.liquid(p).amount());
        assertEquals(1000, world.liquid(p).solute("salt"));
        assertEquals(500, world.liquid(p).solute("sugar"));
        assertEquals(99_999, world.engine().totalVolume());
        assertEquals(1000, world.engine().totalSolute("salt"));
        assertEquals(500, world.engine().totalSolute("sugar"));
    }

    @Test
    void chunkUnloadLoadOnlyRedirtiesBoundary() {
        FluidWorld world = new FluidWorld(SCALE, 2048);
        ChunkKey key = new ChunkKey(0, 0);
        ChunkKey other = new ChunkKey(1, 0);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                world.newCell(pos(x, 0, z), "water");
            }
        }
        world.newCell(pos(16, 0, 0), "water");
        for (long tick = 1; tick <= 10; tick++) {
            world.tick(tick); // 空 cell 无流动，清掉全部 dirty 与活跃集
        }
        assertTrue(world.engine().dirtyCells().isEmpty());
        assertEquals(0, world.levelActiveCount());

        CompoundTag tag = world.snapshotChunk(key);
        assertEquals(0, tag.getInt("cx"));
        assertEquals(0, tag.getInt("cz"));
        UpdateSnapshot decoded = SimulationNbtCodec.decode(tag);
        assertEquals(256, decoded.cells().size());
        assertTrue(other.contains(pos(16, 0, 0)));

        CompoundTag unloaded = world.unloadChunk(key);
        assertEquals(1, world.cellCount());
        assertEquals(0, world.levelActiveCount());
        assertEquals(256, SimulationNbtCodec.decode(unloaded).cells().size());

        int restored = world.loadChunk(key, unloaded);
        assertEquals(256, restored);
        assertEquals(257, world.cellCount());
        Set<CellPos> expectedBoundary = new HashSet<>();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                CellPos p = pos(x, 0, z);
                if (key.isBoundary(p)) {
                    expectedBoundary.add(p);
                }
            }
        }
        assertEquals(60, expectedBoundary.size());
        assertEquals(expectedBoundary, world.engine().dirtyCells(), "重载只应重算区块边界列");
        assertFalse(world.engine().isDirty(pos(5, 0, 5)));
        assertEquals(expectedBoundary, world.levelActiveCells());
        assertEquals(0, world.engine().totalVolume());

        // 快照里的 dirty 标记必须保留 (恢复 interior dirty 后与边界并集)
        world.engine().markDirty(pos(5, 0, 5));
        CompoundTag dirtyTag = world.unloadChunk(key);
        world.loadChunk(key, dirtyTag);
        Set<CellPos> dirty = world.engine().dirtyCells();
        assertEquals(61, dirty.size());
        assertTrue(dirty.contains(pos(5, 0, 5)));
        assertTrue(dirty.containsAll(expectedBoundary));
        assertEquals(0, world.loadChunk(key, dirtyTag), "已存在的格不重复恢复");
    }

    @Test
    void loadChunkRejectsWrongKeyAndScale() {
        FluidWorld world = new FluidWorld(SCALE, 2048);
        world.newCell(pos(0, 0, 0), "water");
        CompoundTag tag = world.snapshotChunk(new ChunkKey(0, 0));
        assertThrows(IllegalArgumentException.class, () -> world.loadChunk(new ChunkKey(1, 0), tag));
        CompoundTag wrongScale = tag.copy();
        wrongScale.putInt("unit_scale", 2);
        assertThrows(IllegalArgumentException.class, () -> world.loadChunk(new ChunkKey(0, 0), wrongScale));
        assertThrows(IllegalArgumentException.class, () -> world.setLiquid(pos(9, 9, 9), FluidCell.pure(1)));
    }

    @Test
    void thousandActiveCellsTickUnderTwoMillis() {
        // 共享口径（FluidWorldBench）：6 个同形世界预热后测 12 个新世界，各跑完整 20 tick，
        // 以当前线程 CPU 时间合计后除以 240 tick（剔除 OS 抢占与并发 GC/JIT 线程的干扰）。
        FluidWorldBench.Result result = FluidWorldBench.measureSteadyTick();
        assertEquals(1000, result.activeCells());
        assertTrue(result.avgMsPerTick() < 2.0,
                "1000 活跃格稳态平均 tick 应 < 2 ms，实际 " + result.avgMsPerTick() + " ms（按世界 "
                        + java.util.Arrays.toString(result.perWorldAvgMs()) + " ms/tick，cpuTimed=" + result.cpuTimed() + "）");
        assertEquals(result.expectedVolume(), result.totalVolume(), "20 tick 后逐格液相之和应守恒");
    }
}
