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
    private static final UnitScale[] SCALES = {
            UnitScale.ofBase(10, 1),
            UnitScale.ofBase(10, 2),
            UnitScale.ofBase(20, 1),
            UnitScale.ofBase(20, 2)
    };

    private static CellPos pos(int x, int y, int z) {
        return new CellPos(x, y, z);
    }

    @Test
    void engineCellRemovalAndSnapshotRestore() {
        for (UnitScale scale : SCALES) {
            UpdateEngine engine = new UpdateEngine(scale);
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
    }

    @Test
    void lake16x16LevelsWithinOneLevelIn20Ticks() {
        for (UnitScale scale : SCALES) {
            long cap = scale.cellCapacity();
            FluidWorld world = new FluidWorld(scale, 2048);
            long total = 0;
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    CellPos p = pos(x, 0, z);
                    world.newCell(p, "water");
                    long amount = ((x + z) % 2 == 0) ? 0L : cap;
                    world.setLiquid(p, FluidCell.pure(amount));
                    total += amount;
                }
            }
            assertEquals(256 * cap / 2, total);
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
            assertEquals(total, world.engine().totalVolume(),
                    "20 tick 后总量必须守恒（含在途收件箱） " + scale);
            assertTrue(max - min <= scale.uPerLevel(),
                    "20 tick 后级差应 <= 1 级（" + scale.uPerLevel() + " u），实际 " + (max - min) + " u " + scale);
        }
    }

    @Test
    void lakeCenterPourOnlyRecomputesDirtyChain() {
        for (UnitScale scale : new UnitScale[]{UnitScale.ofBase(10, 1), UnitScale.ofBase(10, 2), UnitScale.ofBase(20, 1)}) {
            FluidWorld world = new FluidWorld(scale, 2048);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    world.newCell(pos(x, 0, z), "water");
                }
            }
            for (long tick = 1; tick <= 12; tick++) {
                world.tick(tick);
            }
            assertEquals(0, world.levelActiveCount());
            world.setLiquid(pos(8, 0, 8), FluidCell.pure(scale.cellCapacity() / 2));
            world.tick(13);
            world.tick(14);
            Set<CellPos> dirty = world.engine().dirtyCells();
            assertTrue(dirty.contains(pos(8, 0, 8)));
            for (CellPos p : dirty) {
                int distance = Math.abs(p.x() - 8) + Math.abs(p.y()) + Math.abs(p.z() - 8);
                assertTrue(distance <= 1, "不应重算远处格: " + p + " " + scale);
            }
            assertFalse(dirty.contains(pos(0, 0, 0)));
            assertTrue(world.levelActiveCount() > 0);
            assertTrue(world.levelActiveCount() <= 5); // 中心 + 4 个水平邻格（y±1 无 cell）
        }
    }

    @Test
    void injectCascadesDownstreamAndConserves() {
        for (UnitScale scale : new UnitScale[]{UnitScale.ofBase(10, 1), UnitScale.ofBase(10, 2), UnitScale.ofBase(20, 1)}) {
            long cap = scale.cellCapacity();
            long part = cap / 4;
            FluidWorld world = new FluidWorld(scale, 2048);
            CellPos src = pos(0, 5, 0);
            long total = cap + part;
            long injected = world.inject(src, "water", FluidDelta.volume(total));
            assertEquals(total, injected, scale.toString());
            assertEquals(cap, world.liquid(src).amount());
            CellPos below = pos(0, 4, 0);
            assertTrue(world.hasCell(below));
            assertEquals(part, world.liquid(below).amount());
            assertEquals(total, world.engine().totalVolume());
            // 已有部分液体的格先补满，再向下游溢出
            FluidWorld w2 = new FluidWorld(scale, 2048);
            w2.newCell(src, "water");
            w2.setLiquid(src, FluidCell.pure(cap / 2));
            assertEquals(part, w2.inject(src, "water", FluidDelta.volume(part)));
            assertEquals(cap / 2 + part, w2.liquid(src).amount());
            assertEquals(cap / 2, w2.inject(src, "water", FluidDelta.volume(cap / 2)));
            assertEquals(cap, w2.liquid(src).amount());
            assertEquals(part, w2.liquid(below).amount());
            assertEquals(cap + part, w2.engine().totalVolume());
        }
    }

    @Test
    void injectSkipsOtherSolventAndSolid() {
        long cap = SCALE.cellCapacity();
        FluidWorld world = new FluidWorld(SCALE, 2048, (x, y, z) -> x == 5 && y == 1 && z == 5);
        assertThrows(IllegalArgumentException.class,
                () -> world.inject(pos(5, 1, 5), "water", FluidDelta.volume(100)));
        CellPos top = pos(0, 5, 0);
        CellPos below = pos(0, 4, 0);
        world.newCell(below, "brine");
        world.newCell(top, "water");
        world.setLiquid(top, FluidCell.pure(cap));
        assertThrows(IllegalArgumentException.class,
                () -> world.inject(top, "brine", FluidDelta.volume(1)));
        long injected = world.inject(top, "water", FluidDelta.volume(100));
        assertEquals(100, injected);
        assertEquals(0, world.liquid(below).amount());
        assertEquals(100, world.liquid(pos(0, 5, -1)).amount()); // DOWN 敌溶剂被跳过，再到 NORTH
    }

    @Test
    void injectAndExtractSoluteRoundingAndConservation() {
        for (UnitScale scale : new UnitScale[]{UnitScale.ofBase(10, 1), UnitScale.ofBase(10, 2), UnitScale.ofBase(20, 1)}) {
            long cap = scale.cellCapacity();
            long salt = cap / 100;
            FluidWorld world = new FluidWorld(scale, 2048);
            CellPos p = pos(0, 0, 0);
            world.newCell(p, "water");
            long injected = world.inject(p, "water", FluidDelta.of(cap, Map.of("salt", salt)));
            assertEquals(cap, injected);
            assertEquals(salt, world.liquid(p).solute("salt"));
            FluidDelta out = world.extract(p, cap / 2);
            assertEquals(cap / 2, out.amount());
            assertEquals(salt / 2, out.solute("salt"));
            assertEquals(cap / 2, world.liquid(p).amount());
            assertEquals(salt / 2, world.liquid(p).solute("salt"));
            assertEquals(cap / 2, world.engine().totalVolume());
            assertEquals(salt / 2, world.engine().totalSolute("salt"));

            FluidWorld w2 = new FluidWorld(scale, 2048);
            w2.newCell(p, "water");
            w2.setLiquid(p, FluidCell.of(10, Map.of("salt", 3L)));
            FluidDelta e = w2.extract(p, 1);
            assertEquals(1, e.amount());
            assertEquals(0, e.solute("salt")); // 溶质向下取整，整数部分留在原格
            assertEquals(9, w2.liquid(p).amount());
            assertEquals(3, w2.liquid(p).solute("salt"));
            assertEquals(3, w2.extract(p, 100).solute("salt"));
        }
    }

    @Test
    void extractPartialSoluteKeepsTotal() {
        for (UnitScale scale : new UnitScale[]{UnitScale.ofBase(10, 1), UnitScale.ofBase(10, 2), UnitScale.ofBase(20, 1)}) {
            long cap = scale.cellCapacity();
            long salt = cap / 100;
            long sugar = cap / 200;
            FluidWorld world = new FluidWorld(scale, 2048);
            CellPos p = pos(2, 0, 2);
            world.newCell(p, "water");
            world.setLiquid(p, FluidCell.of(cap, Map.of("salt", salt, "sugar", sugar)));
            FluidDelta out = world.extract(p, 1);
            assertEquals(1, out.amount());
            assertEquals(0, out.solute("salt"));
            assertEquals(0, out.solute("sugar"));
            assertEquals(cap - 1, world.liquid(p).amount());
            assertEquals(salt, world.liquid(p).solute("salt"));
            assertEquals(sugar, world.liquid(p).solute("sugar"));
            assertEquals(cap - 1, world.engine().totalVolume());
            assertEquals(salt, world.engine().totalSolute("salt"));
            assertEquals(sugar, world.engine().totalSolute("sugar"));
        }
    }

    @Test
    void chunkUnloadLoadOnlyRedirtiesBoundary() {
        for (UnitScale scale : new UnitScale[]{UnitScale.ofBase(10, 1), UnitScale.ofBase(20, 1)}) {
            FluidWorld world = new FluidWorld(scale, 2048);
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
            assertEquals(scale.baseSide(), decoded.unitBaseSide());
            assertEquals(scale.scale(), decoded.unitScale());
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
        CompoundTag wrongBase = tag.copy();
        wrongBase.putInt("base_side", 10);
        assertThrows(IllegalArgumentException.class, () -> world.loadChunk(new ChunkKey(0, 0), wrongBase));
        // 数值容量相同但 (B,S) 不同也不得混用: B=10,S=2 ≠ B=20,S=1。
        CompoundTag sameSideDifferentBase = tag.copy();
        sameSideDifferentBase.putInt("base_side", 10);
        sameSideDifferentBase.putInt("unit_scale", 2);
        assertThrows(IllegalArgumentException.class,
                () -> world.loadChunk(new ChunkKey(0, 0), sameSideDifferentBase));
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
