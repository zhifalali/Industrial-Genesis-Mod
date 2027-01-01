package io.github.zhifalali.lib.solid;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.world.FluidWorld;
import io.github.zhifalali.lib.world.SolidView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SoftMaterialTest {

    private static final UnitScale SCALE = UnitScale.ofBase(20, 1);
    private static final long CAP = SCALE.cellCapacity();
    private static final SolidView FLOOR = (x, y, z) -> y <= 0;

    private static SolidWorld newWorld() {
        FluidWorld fluids = new FluidWorld(SCALE, 2048, FLOOR);
        return new SolidWorld(SCALE, fluids, FLOOR);
    }

    @Test
    void shovelRemovesTopLayerAndPickaxeQuarterLayer() {
        SolidWorld w = newWorld();
        CellPos pos = new CellPos(2, 5, 2);
        w.setFixedSolid(pos, FixedSolid.full(SCALE, SolidComposition.of("dirt", CAP), "fixed", 300.0D));
        ScoopResult shovel = w.scoop(pos, ToolKind.SHOVEL, 0L);
        assertEquals(400L, shovel.total());
        assertEquals(400L, shovel.fromFixed());
        assertEquals(0L, shovel.fromFree());
        assertEquals(8L, shovel.moistureU());
        FixedSolid after = w.fixedSolid(pos).orElseThrow();
        assertEquals(7600, after.voxelCount());
        assertFalse(after.mask().get(0, 19, 0));
        assertTrue(after.mask().get(0, 18, 0));
        assertEquals(152L, w.absorbed(pos).moisture());
        ScoopResult pick = w.scoop(pos, ToolKind.PICKAXE, 0L);
        assertEquals(100L, pick.total());
        assertEquals(7500, w.fixedSolid(pos).orElseThrow().voxelCount());
    }

    @Test
    void scoopUnitsCapAndHardMaterialRejection() {
        SolidWorld w = newWorld();
        CellPos pos = new CellPos(2, 5, 2);
        w.setFixedSolid(pos, FixedSolid.full(SCALE, SolidComposition.of("clay", CAP), "fixed", 300.0D));
        ScoopResult limited = w.scoop(pos, ToolKind.SHOVEL, 50L);
        assertEquals(50L, limited.total());
        assertEquals(CAP - 50L, (long) w.fixedSolid(pos).orElseThrow().voxelCount());
        CellPos stone = new CellPos(4, 5, 4);
        w.setFixedSolid(stone, FixedSolid.full(SCALE, SolidComposition.of("stone", CAP), "fixed", 300.0D));
        assertEquals(0L, w.scoop(stone, ToolKind.SHOVEL, 0L).total());
        assertThrows(IllegalArgumentException.class, () -> w.scoop(pos, ToolKind.SHOVEL, -1L));
        assertEquals(ToolKind.SHOVEL, ToolKind.parse("shovel"));
        assertEquals(ToolKind.PICKAXE, ToolKind.parse("pick"));
        assertEquals(ToolKind.HAND, ToolKind.parse(""));
        assertEquals(ToolKind.OTHER, ToolKind.parse("axe"));
    }

    @Test
    void adjacentSameMaterialCrumbsMergeDeterministically() {
        SolidWorld w = newWorld();
        CellPos dest = new CellPos(2, 5, 2);
        CellPos src = new CellPos(2, 6, 2);
        w.setFreeSolid(dest, SolidComposition.of("dirt", 1000L));
        w.setFreeSolid(src, SolidComposition.of("dirt", 1000L));
        assertEquals(1000L, w.mergeSoftOnce());
        assertEquals(2000L, w.freeSolid(dest).amountOf("dirt"));
        assertTrue(w.freeSolid(src).isEmpty());
        assertEquals(40L, w.absorbed(dest).moisture());
        assertTrue(w.absorbed(src).isEmpty());
        assertEquals(1000L, w.mergedUnits());
        assertEquals(0L, w.mergeSoftOnce());
    }

    @Test
    void differentMaterialsOrMoistureRatiosDoNotMerge() {
        SolidWorld w = newWorld();
        CellPos dest = new CellPos(2, 5, 2);
        CellPos clay = new CellPos(2, 6, 2);
        w.setFreeSolid(dest, SolidComposition.of("dirt", 1000L));
        w.setFreeSolid(clay, SolidComposition.of("clay", 1000L));
        assertEquals(0L, w.mergeSoftOnce());
        assertEquals(1000L, w.freeSolid(clay).amountOf("clay"));
        CellPos wet = new CellPos(6, 6, 6);
        CellPos base = new CellPos(6, 5, 6);
        w.setFreeSolid(base, SolidComposition.of("dirt", 1000L));
        w.setFreeSolid(wet, SolidComposition.of("dirt", 1000L));
        assertEquals(0L, w.absorb(wet, LiquidAttributes.MOISTURE, 60L));
        assertEquals(0L, w.mergeSoftOnce());
        assertEquals(1000L, w.freeSolid(wet).amountOf("dirt"));
    }

    @Test
    void mergeRespectsMoistureToleranceAndDestinationRoom() {
        SolidWorld w = newWorld();
        CellPos dest = new CellPos(2, 5, 2);
        CellPos src = new CellPos(2, 6, 2);
        w.setFreeSolid(dest, SolidComposition.of("dirt", 1000L));
        w.setFreeSolid(src, SolidComposition.of("dirt", 1000L));
        assertEquals(0L, w.absorb(src, LiquidAttributes.MOISTURE, 40L));
        assertEquals(1000L, w.mergeSoftOnce());
        assertEquals(2000L, w.freeSolid(dest).amountOf("dirt"));
        CellPos dest2 = new CellPos(6, 5, 6);
        CellPos src2 = new CellPos(6, 6, 6);
        w.setFreeSolid(dest2, SolidComposition.of("dirt", 3000L));
        w.setFreeSolid(src2, SolidComposition.of("dirt", 3000L));
        assertEquals(3000L, w.mergeSoftOnce());
        assertEquals(6000L, w.freeSolid(dest2).amountOf("dirt"));
        assertTrue(w.freeSolid(src2).isEmpty());
    }
}