package io.github.zhifalali.lib.solid;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChamberLayoutTest {

    private static VoxelMask plate(int side) {
        int lower = side * 4 / 10;
        int thickness = Math.max(1, side / 10);
        return VoxelMask.builder(side).fillBox(0, lower, 0, side, lower + thickness, side).build();
    }

    @Test
    void emptyMaskDegeneratesToSingleChamber() {
        for (UnitScale scale : new UnitScale[]{UnitScale.ofBase(10, 1), UnitScale.ofBase(20, 1), UnitScale.ofBase(60, 1)}) {
            int side = Math.toIntExact(scale.sideLength());
            int volume = Math.toIntExact(scale.cellCapacity());
            ChamberLayout layout = ChamberLayout.analyze(side, VoxelMask.empty(side));
            assertTrue(layout.isDegenerate());
            assertEquals(1, layout.chamberCount());
            assertEquals(volume, layout.chamberVolume(0));
            assertEquals(0, layout.chamberAt(0, 0, 0));
            assertEquals(0, layout.chamberAt(side - 1, side - 1, side - 1));
            assertEquals(0, layout.chamberAtIndex(0));
            for (Direction direction : Direction.values()) {
                assertEquals(0, layout.chamberAtFace(direction, 0, 0));
                assertEquals(0, layout.chamberAtFace(direction, side - 1, side - 1));
            }
        }
    }

    @Test
    void thinPlateSplitsIntoLowerAndUpperChambers() {
        for (UnitScale scale : new UnitScale[]{UnitScale.ofBase(10, 1), UnitScale.ofBase(20, 1), UnitScale.ofBase(60, 1)}) {
            int side = Math.toIntExact(scale.sideLength());
            int volume = Math.toIntExact(scale.cellCapacity());
            int lower = side * 4 / 10;
            int thickness = Math.max(1, side / 10);
            VoxelMask mask = plate(side);
            assertEquals(volume / 10, mask.bitCount());
            ChamberLayout layout = ChamberLayout.analyze(side, mask);
            assertFalse(layout.isDegenerate());
            assertEquals(2, layout.chamberCount());
            assertEquals(volume * 4 / 10, layout.chamberVolume(0));
            assertEquals(volume * 5 / 10, layout.chamberVolume(1));
            assertEquals(volume, layout.chamberVolume(0) + layout.chamberVolume(1) + mask.bitCount());
            assertEquals(0, layout.chamberAt(0, lower - 1, 0));
            assertEquals(-1, layout.chamberAt(0, lower, 0));
            assertEquals(-1, layout.chamberAt(0, lower + thickness - 1, side - 1));
            assertEquals(1, layout.chamberAt(0, lower + thickness, 0));
            assertEquals(0, layout.chamberAtFace(Direction.DOWN, 0, 0));
            assertEquals(1, layout.chamberAtFace(Direction.UP, 0, 0));
            assertEquals(0, layout.chamberAtFace(Direction.WEST, 0, lower - 1));
            assertEquals(-1, layout.chamberAtFace(Direction.WEST, 0, lower));
            assertEquals(1, layout.chamberAtFace(Direction.WEST, 0, lower + thickness));
            assertEquals(0, layout.chamberAtFace(Direction.NORTH, 0, lower - 1));
            assertEquals(1, layout.chamberAtFace(Direction.SOUTH, side - 1, lower + thickness));
            assertThrows(IllegalArgumentException.class, () -> layout.chamberVolume(-1));
            assertThrows(IllegalArgumentException.class, () -> layout.chamberVolume(2));
        }
    }

    @Test
    void oneVoxelHoleInOneLayerPlateConnectsChambers() {
        int side = 20;
        int plateY = side / 2;
        VoxelMask layer = VoxelMask.builder(side).fillBox(0, plateY, 0, side, plateY + 1, side).build();
        ChamberLayout before = ChamberLayout.analyze(side, layer);
        assertEquals(2, before.chamberCount());
        assertEquals(side * side * plateY, before.chamberVolume(0));
        assertEquals(side * side * (side - plateY - 1), before.chamberVolume(1));
        assertEquals(0, before.chamberAt(5, plateY - 1, 5));
        assertEquals(1, before.chamberAt(5, plateY + 1, 5));
        assertEquals(-1, before.chamberAt(5, plateY, 5));

        VoxelMask holed = layer.withCleared(5, plateY, 5);
        assertEquals(layer.bitCount() - 1, holed.bitCount());
        ChamberLayout after = ChamberLayout.analyze(side, holed);
        assertEquals(1, after.chamberCount());
        assertEquals(side * side * side - holed.bitCount(), after.chamberVolume(0));
        assertEquals(0, after.chamberAt(5, plateY - 1, 5));
        assertEquals(0, after.chamberAt(5, plateY, 5));
        assertEquals(0, after.chamberAt(5, plateY + 1, 5));
        assertEquals(0, after.chamberAtFace(Direction.DOWN, 0, 0));
        assertEquals(0, after.chamberAtFace(Direction.UP, 0, 0));
    }

    @Test
    void holeThroughWholePlateThicknessAlsoConnectsChambers() {
        int side = 20;
        int lower = side * 4 / 10;
        int thickness = Math.max(1, side / 10);
        VoxelMask holed = plate(side);
        for (int y = lower; y < lower + thickness; y++) {
            holed = holed.withCleared(7, y, 9);
        }
        ChamberLayout layout = ChamberLayout.analyze(side, holed);
        assertEquals(1, layout.chamberCount());
        assertEquals(side * side * side - holed.bitCount(), layout.chamberVolume(0));
        assertEquals(0, layout.chamberAt(7, lower - 1, 9));
        assertEquals(0, layout.chamberAt(7, lower + thickness, 9));
    }

    @Test
    void fullMaskHasNoChambersAndFacesAreSolid() {
        int side = 20;
        VoxelMask full = VoxelMask.full(side);
        ChamberLayout layout = ChamberLayout.analyze(side, full);
        assertFalse(layout.isDegenerate());
        assertEquals(0, layout.chamberCount());
        assertEquals(-1, layout.chamberAt(0, 0, 0));
        assertEquals(-1, layout.chamberAtFace(Direction.UP, 3, 4));
        assertEquals(-1, layout.chamberAtFace(Direction.DOWN, 3, 4));
        assertThrows(IllegalArgumentException.class, () -> layout.chamberVolume(0));
    }

    @Test
    void oppositeFacesUseTheSameParameterOrdering() {
        int side = 20;
        VoxelMask mask = plate(side);
        ChamberLayout layout = ChamberLayout.analyze(side, mask);
        for (int u = 0; u < side; u++) {
            for (int v = 0; v < side; v++) {
                assertEquals(layout.chamberAtFace(Direction.WEST, u, v), layout.chamberAtFace(Direction.EAST, u, v));
                assertEquals(layout.chamberAtFace(Direction.NORTH, u, v), layout.chamberAtFace(Direction.SOUTH, u, v));
                assertEquals(layout.chamberAtFace(Direction.WEST, u, v), layout.chamberAt(0, v, u));
                assertEquals(layout.chamberAtFace(Direction.EAST, u, v), layout.chamberAt(side - 1, v, u));
                assertEquals(layout.chamberAtFace(Direction.NORTH, u, v), layout.chamberAt(u, v, 0));
                assertEquals(layout.chamberAtFace(Direction.SOUTH, u, v), layout.chamberAt(u, v, side - 1));
                assertEquals(layout.chamberAtFace(Direction.DOWN, u, v), layout.chamberAt(u, 0, v));
                assertEquals(layout.chamberAtFace(Direction.UP, u, v), layout.chamberAt(u, side - 1, v));
            }
        }
    }

    @Test
    void invalidArgumentsAreRejected() {
        assertThrows(NullPointerException.class, () -> ChamberLayout.analyze(20, null));
        assertThrows(IllegalArgumentException.class, () -> ChamberLayout.analyze(10, VoxelMask.empty(20)));
        ChamberLayout layout = ChamberLayout.analyze(20, VoxelMask.empty(20));
        assertThrows(IllegalArgumentException.class, () -> layout.chamberAt(20, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> layout.chamberAtIndex(-1));
        assertThrows(IllegalArgumentException.class, () -> layout.chamberAtIndex(8000));
        assertThrows(NullPointerException.class, () -> layout.chamberAtFace(null, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> layout.chamberAtFace(Direction.UP, 20, 0));
        assertThrows(IllegalArgumentException.class, () -> layout.chamberAtFace(Direction.UP, 0, -1));
    }
}