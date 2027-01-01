package io.github.zhifalali.lib.solid;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.LiquidComposition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChamberCellTest {

    private static final UnitScale SCALE = UnitScale.ofBase(20, 1);
    private static final long V = SCALE.cellCapacity();

    private static FixedSolid plateFixed(UnitScale scale, String id) {
        int side = Math.toIntExact(scale.sideLength());
        int lower = side * 4 / 10;
        int thickness = Math.max(1, side / 10);
        VoxelMask mask = VoxelMask.builder(side)
                .fillBox(0, lower, 0, side, lower + thickness, side)
                .build();
        return new FixedSolid(mask, SolidComposition.of(id, mask.bitCount()), id, 300.0D);
    }

    private static FixedSolid oneLayerFixed(UnitScale scale, String id, int plateY) {
        int side = Math.toIntExact(scale.sideLength());
        VoxelMask mask = VoxelMask.builder(side)
                .fillBox(0, plateY, 0, side, plateY + 1, side)
                .build();
        return new FixedSolid(mask, SolidComposition.of(id, mask.bitCount()), id, 300.0D);
    }

    @Test
    void emptyCellIsOneZeroCostChamber() {
        for (UnitScale scale : new UnitScale[]{UnitScale.ofBase(10, 1), UnitScale.ofBase(20, 1), UnitScale.ofBase(60, 1)}) {
            long capacity = scale.cellCapacity();
            ChamberCell cell = ChamberCell.empty(scale);
            assertEquals(1, cell.chamberCount());
            assertEquals(capacity, cell.chamberCapacity(0));
            assertTrue(cell.layout().isEmpty());
            assertTrue(cell.fixedSolid().isEmpty());
            assertTrue(cell.freeSolid().isEmpty());
            assertTrue(cell.liquid(0).isEmpty());
            assertEquals(0L, cell.totalLiquid());
            assertEquals(0L, cell.totalSolid());
            assertEquals(0L, cell.total());
            assertEquals(capacity, cell.free());
            VoxelMask mask = cell.occupancyMask();
            assertTrue(mask.isEmpty());
            assertEquals(Math.toIntExact(scale.sideLength()), mask.side());
            assertEquals(capacity, mask.volume());
        }
    }

    @Test
    void thinPlateSeparatesChambersAndEnforcesChamberCapacity() {
        FixedSolid fixed = plateFixed(SCALE, "stone");
        ChamberCell cell = ChamberCell.empty(SCALE).withFixedSolid(fixed);
        assertEquals(2, cell.chamberCount());
        assertEquals(V * 4 / 10, cell.chamberCapacity(0));
        assertEquals(V * 5 / 10, cell.chamberCapacity(1));
        assertEquals(fixed.mask(), cell.occupancyMask());

        cell = cell.addLiquid(1, "salt", 100L).addLiquid(0, "water", 200L);
        assertEquals(100L, cell.liquid(1).amountOf("salt"));
        assertEquals(0L, cell.liquid(1).amountOf("water"));
        assertEquals(200L, cell.liquid(0).amountOf("water"));
        assertEquals(0L, cell.liquid(0).amountOf("salt"));
        assertEquals(300L, cell.totalLiquid());
        assertEquals(fixed.voxelCount(), cell.totalSolid());
        assertEquals(fixed.voxelCount() + 300L, cell.total());
        assertEquals(V - fixed.voxelCount() - 300L, cell.free());

        // 下腔室可恰好装满到其自由体素数 3,200。
        ChamberCell filledLower = cell.addLiquid(0, "water", cell.chamberCapacity(0) - 200L);
        assertEquals(cell.chamberCapacity(0), filledLower.liquid(0).total());
        assertThrows(IllegalArgumentException.class, () -> filledLower.addLiquid(0, "water", 1L));
        // 上腔室容量独立于下腔室。
        ChamberCell filledBoth = filledLower.addLiquid(1, "salt", cell.chamberCapacity(1) - 100L);
        assertEquals(cell.chamberCapacity(1), filledBoth.liquid(1).total());
        assertThrows(IllegalArgumentException.class, () -> filledBoth.addLiquid(1, "salt", 1L));
        assertEquals(V, filledBoth.total());
        assertEquals(0L, filledBoth.free());
    }

    @Test
    void removingPlateMergesChambersByComponentSum() {
        FixedSolid fixed = plateFixed(SCALE, "stone");
        ChamberCell cell = ChamberCell.empty(SCALE).withFixedSolid(fixed)
                .addLiquid(1, "salt", 100L).addLiquid(1, "water", 50L)
                .addLiquid(0, "water", 200L).addLiquid(0, "salt", 7L);
        long beforeTotal = cell.total();
        long beforeLiquid = cell.totalLiquid();
        ChamberCell merged = cell.withoutFixedSolid();
        assertEquals(1, merged.chamberCount());
        assertTrue(merged.layout().isEmpty());
        assertTrue(merged.fixedSolid().isEmpty());
        assertEquals(V, merged.chamberCapacity(0));
        assertEquals(107L, merged.liquid(0).amountOf("salt"));
        assertEquals(250L, merged.liquid(0).amountOf("water"));
        assertEquals(357L, merged.liquid(0).total());
        assertEquals(beforeLiquid, merged.totalLiquid());
        assertEquals(0L, merged.totalSolid());
        assertEquals(beforeLiquid, merged.total());
        assertEquals(beforeTotal, beforeLiquid + fixed.voxelCount());
        ChamberCell direct = ChamberCell.empty(SCALE).addLiquid(0, "salt", 107L).addLiquid(0, "water", 250L);
        assertEquals(direct, merged);
        assertSame(merged, merged.withoutFixedSolid());
    }

    @Test
    void singleVoxelHoleConnectsChambersAndConservesVolume() {
        int side = 20;
        int plateY = side / 2;
        FixedSolid oneLayer = oneLayerFixed(SCALE, "stone", plateY);
        long solidBefore = oneLayer.voxelCount();
        ChamberCell cell = ChamberCell.empty(SCALE).withFixedSolid(oneLayer)
                .addLiquid(1, "salt", 30L).addLiquid(1, "water", 70L)
                .addLiquid(0, "water", 50L).addLiquid(0, "salt", 5L);
        assertEquals(2, cell.chamberCount());
        long beforeTotal = cell.total();

        VoxelMask holed = oneLayer.mask().withCleared(5, plateY, 5);
        FixedSolid newFixed = new FixedSolid(holed, SolidComposition.of("stone", holed.bitCount()), "stone", 300.0D);
        ChamberCell opened = cell.withFreeSolid(SolidComposition.of("stone", 1L)).withFixedSolid(newFixed);
        assertEquals(1, opened.chamberCount());
        assertEquals(35L, opened.liquid(0).amountOf("salt"));
        assertEquals(120L, opened.liquid(0).amountOf("water"));
        assertEquals(155L, opened.totalLiquid());
        assertEquals(1L, opened.freeSolid().amountOf("stone"));
        assertEquals(solidBefore - 1L, opened.fixedSolid().orElseThrow().voxelCount());
        assertEquals(solidBefore, opened.totalSolid());
        assertEquals(beforeTotal, opened.total());
        assertEquals(holed, opened.occupancyMask());
    }

    @Test
    void addingPlateSplitsLiquidConservativelyAndDeterministically() {
        FixedSolid fixed = plateFixed(SCALE, "stone");
        ChamberCell original = ChamberCell.empty(SCALE).addLiquid(0, "salt", 800L).addLiquid(0, "water", 3200L);
        ChamberCell split = original.withFixedSolid(fixed);
        assertEquals(2, split.chamberCount());
        // 比例：下腔 3,200 体素 / 上腔 4,000 体素；最大余数按字典序（腔室 id 升序）补足。
        assertEquals(356L, split.liquid(0).amountOf("salt"));
        assertEquals(1422L, split.liquid(0).amountOf("water"));
        assertEquals(444L, split.liquid(1).amountOf("salt"));
        assertEquals(1778L, split.liquid(1).amountOf("water"));
        assertEquals(800L, split.liquid(0).amountOf("salt") + split.liquid(1).amountOf("salt"));
        assertEquals(3200L, split.liquid(0).amountOf("water") + split.liquid(1).amountOf("water"));
        assertTrue(split.liquid(0).total() <= split.chamberCapacity(0));
        assertTrue(split.liquid(1).total() <= split.chamberCapacity(1));
        assertEquals(4000L, split.totalLiquid());
        assertEquals(fixed.voxelCount() + 4000L, split.total());
        assertEquals(split, original.withFixedSolid(plateFixed(SCALE, "stone")));

        ChamberCell merged = split.withoutFixedSolid();
        assertEquals(original.liquid(0), merged.liquid(0));
        assertEquals(0L, merged.totalSolid());
    }

    @Test
    void freeSolidUsesCellCapacityWithoutSplittingChambers() {
        ChamberCell cell = ChamberCell.empty(SCALE).withFreeSolid(SolidComposition.of("sand", V / 2));
        assertEquals(1, cell.chamberCount());
        assertTrue(cell.layout().isEmpty());
        assertTrue(cell.occupancyMask().isEmpty());
        assertEquals(V / 2, cell.freeSolid().amountOf("sand"));
        assertEquals(V / 2, cell.totalSolid());
        assertEquals(V / 2, cell.free());
        ChamberCell full = cell.addLiquid(0, "water", V / 2);
        assertEquals(V, full.total());
        assertEquals(0L, full.free());
        assertThrows(IllegalArgumentException.class, () -> full.addLiquid(0, "water", 1L));
        assertThrows(IllegalArgumentException.class, () -> full.withFreeSolid(SolidComposition.of("sand", V / 2 + 1L)));
        assertThrows(IllegalArgumentException.class, () -> ChamberCell.empty(SCALE)
                .withFreeSolid(SolidComposition.of("sand", V)).addLiquid(0, "water", 1L));

        FixedSolid plate = plateFixed(SCALE, "stone");
        ChamberCell plated = ChamberCell.empty(SCALE).withFixedSolid(plate)
                .withFreeSolid(SolidComposition.of("sand", V / 2))
                .addLiquid(0, "water", V * 4 / 10);
        assertEquals(V, plated.total());
        assertThrows(IllegalArgumentException.class, () -> plated.addLiquid(1, "water", 1L));
    }

    @Test
    void invalidChambersAndSolidValuesAreRejected() {
        ChamberCell empty = ChamberCell.empty(SCALE);
        assertThrows(IllegalArgumentException.class, () -> empty.liquid(-1));
        assertThrows(IllegalArgumentException.class, () -> empty.liquid(1));
        assertThrows(IllegalArgumentException.class, () -> empty.chamberCapacity(1));
        assertThrows(IllegalArgumentException.class, () -> empty.addLiquid(1, "water", 1L));
        assertThrows(NullPointerException.class, () -> empty.withChamberLiquid(0, null));
        assertThrows(IllegalArgumentException.class, () -> empty.addLiquid(0, "water", -1L));

        int side = 20;
        VoxelMask one = VoxelMask.builder(side).set(0, 0, 0).build();
        assertThrows(IllegalArgumentException.class,
                () -> new FixedSolid(VoxelMask.empty(side), SolidComposition.empty(), "stone", 300.0D));
        assertThrows(IllegalArgumentException.class,
                () -> new FixedSolid(one, SolidComposition.of("stone", 2L), "stone", 300.0D));
        assertThrows(IllegalArgumentException.class,
                () -> new FixedSolid(one, SolidComposition.of("stone", 1L), " ", 300.0D));
        assertThrows(IllegalArgumentException.class,
                () -> new FixedSolid(one, SolidComposition.of("stone", 1L), "stone", Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> new FixedSolid(one, SolidComposition.of("stone", 1L), "stone", -1.0D));
        FixedSolid validOne = new FixedSolid(one, SolidComposition.of("stone", 1L), "stone", 300.0D);
        assertEquals(1, validOne.voxelCount());
        assertEquals(side, validOne.side());
        assertThrows(IllegalArgumentException.class,
                () -> FixedSolid.full(SCALE, SolidComposition.of("stone", V - 1L), "stone", 300.0D));
        FixedSolid full = FixedSolid.full(SCALE, SolidComposition.of("stone", V), "stone", 300.0D);
        assertEquals(V, full.voxelCount());
        assertThrows(IllegalArgumentException.class,
                () -> SolidState.of(SCALE, SolidComposition.of("sand", V), full));

        UnitScale ten = UnitScale.ofBase(10, 1);
        FixedSolid otherScale = FixedSolid.full(ten, SolidComposition.of("stone", ten.cellCapacity()), "stone", 300.0D);
        assertThrows(IllegalArgumentException.class, () -> empty.withFixedSolid(otherScale));
        assertEquals(side * side * side, empty.occupancyMask().volume());
        assertFalse(empty.fixedSolid().isPresent());
        assertEquals(LiquidComposition.empty(), empty.liquid(0));
    }
}