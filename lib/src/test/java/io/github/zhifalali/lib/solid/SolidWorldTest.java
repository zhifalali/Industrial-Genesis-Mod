package io.github.zhifalali.lib.solid;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.world.ChunkKey;
import io.github.zhifalali.lib.world.FluidWorld;
import io.github.zhifalali.lib.world.SolidView;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SolidWorldTest {

    private static final UnitScale SCALE = UnitScale.ofBase(20, 1);
    private static final long V = SCALE.cellCapacity();
    private static final SolidView FLOOR = (x, y, z) -> y <= 0;

    private static SolidWorld newWorld(UnitScale scale) {
        FluidWorld fluids = new FluidWorld(scale, 2048, (x, y, z) -> y <= 0);
        return new SolidWorld(scale, fluids, (x, y, z) -> y <= 0);
    }

    private static SolidWorld newWorld() {
        return newWorld(SCALE);
    }

    private static void setFluid(FluidWorld fluids, CellPos pos, String solvent, FluidCell cell) {
        fluids.newCell(pos, solvent);
        fluids.setLiquid(pos, cell);
    }

    @Test
    void settleIntervalGatesMovementAndMovesOneCellPerEvent() {
        SolidWorld world = newWorld();
        CellPos start = new CellPos(2, 3, 2);
        world.setFreeSolid(start, SolidComposition.of("sand", V / 2));
        for (long tick = 1; tick <= 9; tick++) {
            world.tick(tick);
        }
        assertEquals(9, world.tickCount());
        assertEquals(0, world.settleEvents());
        assertEquals(0, world.solidMoves());
        assertEquals(V / 2, world.freeSolid(start).amountOf("sand"));

        world.tick(10);
        assertEquals(1, world.settleEvents());
        assertEquals(1, world.solidMoves());
        CellPos atY2 = new CellPos(2, 2, 2);
        assertFalse(world.hasSolid(start));
        assertEquals(V / 2, world.freeSolid(atY2).amountOf("sand"));
        assertEquals(2, atY2.x());
        assertEquals(2, atY2.z());

        for (long tick = 11; tick <= 19; tick++) {
            world.tick(tick);
        }
        assertEquals(1, world.solidMoves());
        world.tick(20);
        CellPos atY1 = new CellPos(2, 1, 2);
        assertEquals(2, world.solidMoves());
        assertEquals(V / 2, world.freeSolid(atY1).amountOf("sand"));
        world.tick(30);
        assertEquals(2, world.solidMoves());
        assertEquals(V / 2, world.freeSolid(atY1).amountOf("sand"));
        assertEquals(1, world.solidPositions().size());
        assertEquals(V / 2, world.totalSolid(atY1));
        assertEquals(0L, world.fluids().totalVolume());
    }

    @Test
    void sandDisplacesLiquidWithSoluteConservation() {
        SolidWorld world = newWorld();
        CellPos target = new CellPos(0, 1, 0);
        CellPos source = new CellPos(0, 2, 0);
        setFluid(world.fluids(), target, "water", FluidCell.of(V, Map.of("salt", 100L)));
        world.setFreeSolid(source, SolidComposition.of("sand", V / 2));

        world.tick(10);
        assertEquals(1, world.solidMoves());
        assertTrue(world.freeSolid(source).isEmpty());
        assertEquals(V / 2, world.freeSolid(target).amountOf("sand"));
        FluidCell targetLiquid = world.fluids().liquid(target);
        FluidCell sourceLiquid = world.fluids().liquid(source);
        assertEquals(V / 2, targetLiquid.amount());
        assertEquals(V / 2, sourceLiquid.amount());
        assertEquals(50L, targetLiquid.solutes().getOrDefault("salt", 0L));
        assertEquals(50L, sourceLiquid.solutes().getOrDefault("salt", 0L));
        assertEquals(V, targetLiquid.amount() + sourceLiquid.amount());
        assertEquals(100L, world.fluids().totalSolute("salt"));
        assertEquals(V, world.totalSolid(target) + targetLiquid.amount());
        assertEquals(V / 2, world.totalSolid(source) + sourceLiquid.amount());

        world.tick(20);
        assertEquals(1, world.solidMoves());
        assertEquals(V / 2, world.freeSolid(target).amountOf("sand"));
        assertEquals(V, targetLiquid.amount() + sourceLiquid.amount());
    }

    @Test
    void woodChipsFloatAndStopAtSurface() {
        SolidWorld world = newWorld();
        CellPos y1 = new CellPos(0, 1, 0);
        CellPos y2 = new CellPos(0, 2, 0);
        setFluid(world.fluids(), y1, "water", FluidCell.pure(V / 2));
        world.setFreeSolid(y1, SolidComposition.of("wood_chips", V / 2));
        setFluid(world.fluids(), y2, "water", FluidCell.pure(V / 2));

        world.tick(10);
        assertEquals(1, world.solidMoves());
        assertTrue(world.freeSolid(y1).isEmpty());
        assertEquals(V / 2, world.freeSolid(y2).amountOf("wood_chips"));
        assertEquals(V / 2, world.fluids().liquid(y1).amount());
        assertEquals(V / 2, world.fluids().liquid(y2).amount());
        assertEquals(V, world.fluids().totalVolume());

        for (long tick = 20; tick <= 100; tick += 10) {
            world.tick(tick);
        }
        assertEquals(1, world.solidMoves());
        assertEquals(V / 2, world.freeSolid(y2).amountOf("wood_chips"));
        assertTrue(world.fixedSolid(y2).isEmpty());
        assertEquals(0, world.freezes());

        // 木屑已经在水面之上（所在格无液体、下方是水）：不再继续上浮，也不下沉。
        SolidWorld surface = newWorld();
        CellPos waterPos = new CellPos(1, 1, 1);
        CellPos woodPos = new CellPos(1, 2, 1);
        setFluid(surface.fluids(), waterPos, "water", FluidCell.pure(V / 2));
        surface.setFreeSolid(woodPos, SolidComposition.of("wood_chips", V / 2));
        surface.tick(10);
        assertEquals(0, surface.solidMoves());
        assertEquals(V / 2, surface.freeSolid(woodPos).amountOf("wood_chips"));
    }

    @Test
    void fullFreeSolidFreezesOnlyWhenRestingAndBreakReturnsEqual() {
        SolidWorld world = newWorld();
        CellPos start = new CellPos(0, 2, 0);
        CellPos rest = new CellPos(0, 1, 0);
        world.setFreeSolid(start, SolidComposition.of("sand", V));

        world.tick(10);
        assertEquals(1, world.solidMoves());
        assertTrue(world.fixedSolid(rest).isEmpty());
        assertEquals(V, world.freeSolid(rest).amountOf("sand"));
        assertEquals(0, world.freezes());

        world.tick(20);
        FixedSolid fixed = world.fixedSolid(rest).orElseThrow();
        assertEquals(VoxelMask.full(20), fixed.mask());
        assertEquals(V, fixed.composition().amountOf("sand"));
        assertEquals(SolidWorld.FIXED_VARIANT_ID, fixed.variantId());
        assertEquals(SolidWorld.DEFAULT_TEMPERATURE_K, fixed.temperatureK(), 0.0D);
        assertTrue(world.freeSolid(rest).isEmpty());
        assertEquals(1, world.freezes());
        assertEquals(1, world.solidMoves());

        world.tick(30);
        assertEquals(1, world.solidMoves());
        assertEquals(fixed, world.fixedSolid(rest).orElseThrow());

        SolidComposition mined = world.breakFixed(rest);
        assertEquals(SolidComposition.of("sand", V), mined);
        assertTrue(world.fixedSolid(rest).isEmpty());
        assertEquals(V, world.freeSolid(rest).amountOf("sand"));
        world.tick(40);
        assertEquals(2, world.freezes());
        assertTrue(world.fixedSolid(rest).isPresent());
        assertEquals(V, world.totalSolid(rest));
        assertEquals(0L, world.fluids().liquid(rest).amount());
    }

    @Test
    void fixedSolidIsFrozenAndCanBeBrokenOut() {
        SolidWorld world = newWorld();
        FixedSolid fixed = FixedSolid.full(SCALE, SolidComposition.of("stone", V), "stone_block", 350.0D);
        CellPos pos = new CellPos(3, 5, 3);
        world.setFixedSolid(pos, fixed);
        for (long tick = 1; tick <= 100; tick++) {
            world.tick(tick);
        }
        assertEquals(0, world.solidMoves());
        assertEquals(0, world.freezes());
        assertEquals(fixed, world.fixedSolid(pos).orElseThrow());
        assertTrue(world.freeSolid(pos).isEmpty());
        assertEquals(V, world.totalSolid(pos));
        assertEquals(fixed.composition(), world.breakFixed(pos));
        assertTrue(world.fixedSolid(pos).isEmpty());
        assertEquals(fixed.composition(), world.freeSolid(pos));
        assertTrue(world.hasSolid(pos));
    }

    @Test
    void differentSolventRefusesDisplacementWhileSameSolventAcceptsIt() {
        SolidWorld water = newWorld();
        CellPos target = new CellPos(0, 1, 0);
        CellPos source = new CellPos(0, 2, 0);
        setFluid(water.fluids(), target, "brine", FluidCell.pure(V));
        water.setFreeSolid(source, SolidComposition.of("sand", V / 2));
        water.tick(10);
        assertEquals(0, water.solidMoves());
        assertEquals(V / 2, water.freeSolid(source).amountOf("sand"));
        assertTrue(water.freeSolid(target).isEmpty());
        assertEquals(V, water.fluids().liquid(target).amount());
        assertEquals(0L, water.fluids().liquid(source).amount());

        SolidWorld brine = newWorld();
        setFluid(brine.fluids(), target, "brine", FluidCell.pure(V));
        brine.fluids().newCell(source, "brine");
        brine.setFreeSolid(source, SolidComposition.of("sand", V / 2));
        brine.tick(10);
        assertEquals(1, brine.solidMoves());
        assertEquals(V / 2, brine.freeSolid(target).amountOf("sand"));
        assertEquals(V / 2, brine.fluids().liquid(target).amount());
        assertEquals(V / 2, brine.fluids().liquid(source).amount());
        assertEquals("brine", brine.fluids().requireCell(source).solventId());
        assertEquals(V, brine.fluids().totalVolume());
    }

    @Test
    void equalDensityDoesNotMove() {
        FluidWorld fluids = new FluidWorld(SCALE, 2048, FLOOR);
        SolidWorld world = new SolidWorld(SCALE, fluids, FLOOR, 10,
                Map.of("plastic", 1000.0D), Map.of("water", 1000.0D));
        CellPos pos = new CellPos(0, 1, 0);
        setFluid(fluids, pos, "water", FluidCell.pure(V / 2));
        world.setFreeSolid(pos, SolidComposition.of("plastic", V / 2));
        for (long tick = 1; tick <= 30; tick++) {
            world.tick(tick);
        }
        assertEquals(0, world.solidMoves());
        assertEquals(V / 2, world.freeSolid(pos).amountOf("plastic"));
        assertEquals(V / 2, fluids.liquid(pos).amount());
        assertEquals(0, world.freezes());
    }

    @Test
    void writesValidateCapacityAndArguments() {
        FluidWorld fluids = new FluidWorld(SCALE, 2048, FLOOR);
        assertThrows(NullPointerException.class, () -> new SolidWorld(SCALE, null, FLOOR));
        assertThrows(IllegalArgumentException.class,
                () -> new SolidWorld(UnitScale.ofBase(10, 1), fluids, FLOOR));
        assertThrows(IllegalArgumentException.class, () -> new SolidWorld(SCALE, fluids, FLOOR, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new SolidWorld(SCALE, fluids, FLOOR, 10, Map.of("sand", 0.0D), Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new SolidWorld(SCALE, fluids, FLOOR, 10, Map.of("sand", Double.NaN), Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new SolidWorld(SCALE, fluids, FLOOR, 10, Map.of(), Map.of("water", -1.0D)));
        assertThrows(NullPointerException.class, () -> new SolidWorld(SCALE, fluids, FLOOR, 10, null, Map.of()));
        assertThrows(NullPointerException.class, () -> new SolidWorld(SCALE, fluids, null));

        SolidWorld world = newWorld();
        CellPos a = new CellPos(0, 1, 0);
        assertThrows(IllegalArgumentException.class, () -> world.addFreeSolid(a, "sand", -1L));
        world.addFreeSolid(a, "sand", 0L);
        assertFalse(world.hasSolid(a));
        world.setFreeSolid(a, SolidComposition.of("sand", V / 2));
        assertEquals(V / 2, world.freeSolid(a).amountOf("sand"));

        CellPos full = new CellPos(1, 1, 0);
        setFluid(world.fluids(), full, "water", FluidCell.pure(V));
        assertThrows(IllegalArgumentException.class,
                () -> world.setFreeSolid(full, SolidComposition.of("sand", 1L)));
        assertThrows(IllegalArgumentException.class, () -> world.addFreeSolid(full, "sand", 1L));
        assertThrows(IllegalArgumentException.class, () -> world.setFixedSolid(full,
                FixedSolid.full(SCALE, SolidComposition.of("stone", V), "stone", 300.0D)));

        CellPos chunkCell = new CellPos(2, 1, 0);
        world.ensureCell(chunkCell, "water");
        assertThrows(IllegalArgumentException.class, () -> world.ensureCell(chunkCell, "brine"));
        CellPos noSolid = new CellPos(3, 1, 0);
        assertThrows(IllegalArgumentException.class, () -> world.freeze(noSolid));
        assertEquals(SolidComposition.empty(), world.breakFixed(noSolid));
        CellPos partial = new CellPos(4, 1, 0);
        world.setFreeSolid(partial, SolidComposition.of("sand", V / 2));
        assertThrows(IllegalArgumentException.class, () -> world.freeze(partial));
        assertEquals(SolidComposition.empty(), world.breakFixed(partial));
    }

    @Test
    void solidTickDoesNotDriveFluidWorld() {
        SolidWorld world = newWorld();
        CellPos left = new CellPos(0, 1, 0);
        CellPos right = new CellPos(1, 1, 0);
        setFluid(world.fluids(), left, "water", FluidCell.pure(V));
        setFluid(world.fluids(), right, "water", FluidCell.pure(0L));
        world.tick(10);
        assertEquals(V, world.fluids().liquid(left).amount());
        assertEquals(0L, world.fluids().liquid(right).amount());
        assertEquals(1, world.settleEvents());

        world.fluids().tick(10);
        assertTrue(world.fluids().liquid(right).amount() > 0L);
    }

    @Test
    void chunkRoundTripPreservesFreeFixedAndLiquidValues() {
        SolidWorld world = newWorld();
        ChunkKey key = new ChunkKey(0, 0);
        CellPos a = new CellPos(2, 1, 1);
        CellPos b = new CellPos(3, 1, 1);
        CellPos c = new CellPos(4, 1, 1);
        setFluid(world.fluids(), a, "water", FluidCell.of(V / 2, Map.of("salt", 40L)));
        world.setFreeSolid(a, SolidComposition.of("sand", V / 4));
        FixedSolid fixedB = FixedSolid.full(SCALE, SolidComposition.of("stone", V), "stone", 320.0D);
        world.setFixedSolid(b, fixedB);
        setFluid(world.fluids(), c, "water", FluidCell.of(V / 5, Map.of("salt2", 3L)));
        world.setFreeSolid(c, SolidComposition.of("wood_chips", V / 10));

        world.snapshotChunk(key);
        assertTrue(world.hasSolid(a));
        assertTrue(world.hasSolid(b));
        assertTrue(world.hasSolid(c));
        assertEquals(V / 2, world.fluids().liquid(a).amount());

        CompoundTag unloaded = world.unloadChunk(key);
        assertFalse(world.hasSolid(a));
        assertFalse(world.hasSolid(b));
        assertFalse(world.hasSolid(c));
        assertEquals(0, world.fluids().cellCount());
        assertTrue(world.solidPositions().isEmpty());

        SolidWorld loaded = newWorld();
        int restored = loaded.loadChunk(key, unloaded);
        assertEquals(3, restored);
        assertEquals(V / 4, loaded.freeSolid(a).amountOf("sand"));
        assertEquals(V / 2, loaded.fluids().liquid(a).amount());
        assertEquals(40L, loaded.fluids().liquid(a).solutes().getOrDefault("salt", 0L));
        assertEquals(fixedB, loaded.fixedSolid(b).orElseThrow());
        assertEquals(0L, loaded.fluids().liquid(b).amount());
        assertEquals(V / 10, loaded.freeSolid(c).amountOf("wood_chips"));
        assertEquals(V / 5, loaded.fluids().liquid(c).amount());
        assertEquals(3L, loaded.fluids().liquid(c).solutes().getOrDefault("salt2", 0L));
        assertEquals(3, loaded.fluids().cellCount());
        assertEquals(V / 2 + V / 5, loaded.fluids().totalVolume());
        assertEquals(V / 4 + V + V / 10, loaded.totalSolid(a) + loaded.totalSolid(b) + loaded.totalSolid(c));
        assertEquals(43L, loaded.fluids().totalSolute("salt") + loaded.fluids().totalSolute("salt2"));
        assertEquals(0, loaded.loadChunk(key, unloaded));
        assertEquals(3, loaded.fluids().cellCount());
    }

    @Test
    void chunkLoadRejectsWrongKeyScaleAndNullArguments() {
        SolidWorld world = newWorld();
        ChunkKey key = new ChunkKey(0, 0);
        CellPos pos = new CellPos(1, 1, 1);
        world.setFixedSolid(pos, FixedSolid.full(SCALE, SolidComposition.of("stone", V), "stone", 300.0D));
        CompoundTag tag = world.unloadChunk(key);

        SolidWorld same = newWorld();
        assertThrows(IllegalArgumentException.class, () -> same.loadChunk(new ChunkKey(1, 0), tag));
        SolidWorld otherScale = newWorld(UnitScale.ofBase(10, 1));
        assertThrows(IllegalArgumentException.class, () -> otherScale.loadChunk(key, tag));
        assertThrows(NullPointerException.class, () -> same.loadChunk(null, tag));
        assertThrows(NullPointerException.class, () -> same.loadChunk(key, null));
        assertFalse(same.hasSolid(pos));
        assertEquals(0, same.fluids().cellCount());
    }
}