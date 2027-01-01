package io.github.zhifalali.lib.solution;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.world.FluidWorld;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SolutionFieldTest {

    private static final UnitScale SCALE = UnitScale.ofBase(20, 1);
    private static final long CAP = SCALE.cellCapacity(); // 8000

    private static FluidCell brine(long salt) {
        return FluidCell.of(CAP, Map.of("salt", salt));
    }

    private static FluidWorld newWorld() {
        return new FluidWorld(SCALE, 2048);
    }

    private static void place(FluidWorld world, SolutionField field, CellPos pos, String solvent, FluidCell cell) {
        world.newCell(pos, solvent);
        field.setLiquid(pos, cell);
    }

    @Test
    void settlementIntervalGatesActiveSetAndExchangeIntervalGatesMixing() {
        FluidWorld world = newWorld();
        FluidWorld worldRef = world;
        SolutionField field = new SolutionField(world);
        CellPos a = new CellPos(0, 0, 0);
        CellPos b = new CellPos(1, 0, 0);
        place(worldRef, field, a, "water", brine(800));
        place(worldRef, field, b, "water", FluidCell.pure(CAP));
        assertEquals(2, field.pendingCount());
        assertEquals(0, field.tick(1));
        assertEquals(0, field.tick(2));
        assertEquals(0, field.activeCount());
        assertEquals(0, field.processedCells());
        assertEquals(0, field.tick(3));
        assertEquals(2, field.activeCount());
        assertEquals(0, field.pendingCount());
        assertEquals(0, field.exchanges());
        assertEquals(1, field.tick(10));
        assertEquals(2, field.processedCells());
        assertEquals(760, world.liquid(a).solute("salt"));
        assertEquals(40, world.liquid(b).solute("salt"));
        assertEquals(800, world.totalSolute("salt"));
        assertEquals(0, field.tick(11));
        assertEquals(1, field.tick(20));
        assertEquals(2, field.exchanges());
        assertEquals(724, world.liquid(a).solute("salt"));
        assertEquals(76, world.liquid(b).solute("salt"));
        assertEquals(800, world.totalSolute("salt"));
        assertEquals(2 * CAP, world.totalVolume());
    }

    @Test
    void differentSolventsNeverExchange() {
        FluidWorld world = newWorld();
        SolutionField field = new SolutionField(world);
        CellPos a = new CellPos(0, 0, 0);
        CellPos b = new CellPos(1, 0, 0);
        place(world, field, a, "water", brine(800));
        place(world, field, b, "oil", FluidCell.pure(CAP));
        assertEquals(0, field.tick(3));
        assertEquals(0, field.activeCount());
        assertEquals(0, field.tick(10));
        assertEquals(0, field.exchanges());
        assertEquals(800, world.totalSolute("salt"));
        assertEquals(800, world.liquid(a).solute("salt"));
        assertEquals(0, world.liquid(b).soluteTotal());
    }

    @Test
    void dirtyMarkingOnlyTouchesExistingCellsAndSixNeighbors() {
        FluidWorld world = newWorld();
        SolutionField field = new SolutionField(world);
        CellPos origin = new CellPos(0, 0, 0);
        world.newCell(origin, "water");
        world.newCell(origin.neighbor(io.github.zhifalali.lib.sim.Direction.EAST), "water");
        world.newCell(origin.neighbor(io.github.zhifalali.lib.sim.Direction.UP), "water");
        field.markDirty(origin);
        assertEquals(3, field.pendingCount());
        field.markDirty(new CellPos(100, 100, 100));
        assertEquals(3, field.pendingCount());
        field.clear();
        assertEquals(0, field.pendingCount());
        field.setLiquid(origin, FluidCell.pure(CAP));
        assertEquals(3, field.pendingCount());
        field.touch(origin);
        assertEquals(3, field.pendingCount());
    }

    @Test
    void tickBudgetLimitsProcessedCellsPerExchangeTick() {
        FluidWorld world = newWorld();
        SolutionField field = new SolutionField(world, 0.05D, 10, 10, 1);
        CellPos a1 = new CellPos(0, 0, 0);
        CellPos a2 = new CellPos(1, 0, 0);
        CellPos b1 = new CellPos(0, 0, 10);
        CellPos b2 = new CellPos(1, 0, 10);
        place(world, field, a1, "water", brine(800));
        place(world, field, a2, "water", FluidCell.pure(CAP));
        place(world, field, b1, "water", brine(800));
        place(world, field, b2, "water", FluidCell.pure(CAP));
        assertEquals(1, field.tick(10));
        assertEquals(1, field.processedCells());
        assertEquals(1, field.exchanges());
        // 排序第一的 a1 在本拍被处理并与 a2 交换；b1/b2 这一拍尚未轮到。
        assertEquals(760, world.liquid(a1).solute("salt"));
        assertEquals(40, world.liquid(a2).solute("salt"));
        assertEquals(800, world.liquid(b1).solute("salt"));
        assertEquals(0, world.liquid(b2).solute("salt"));
        assertEquals(1, field.tick(20));
        assertEquals(2, field.processedCells());
        assertEquals(2, field.exchanges());
        assertEquals(1600, world.totalSolute("salt"));
    }

    @Test
    void farCellsAreSkippedUntilFarIntervalAllowsThem() {
        FluidWorld world = newWorld();
        SolutionField field = new SolutionField(world, 0.05D, 2, 2, 2048);
        field.setPlayerPosition(0.5D, 0.0D, 0.5D);
        CellPos nearA = new CellPos(0, 0, 0);
        CellPos nearB = new CellPos(1, 0, 0);
        CellPos farA = new CellPos(1000, 0, 0);
        CellPos farB = new CellPos(1001, 0, 0);
        place(world, field, nearA, "water", brine(800));
        place(world, field, nearB, "water", FluidCell.pure(CAP));
        place(world, field, farA, "water", brine(800));
        place(world, field, farB, "water", FluidCell.pure(CAP));
        assertTrue(field.tick(2) >= 1);
        assertEquals(2, field.processedCells());
        assertEquals(800, world.liquid(farA).solute("salt"));
        assertTrue(field.tick(4) >= 1);
        assertEquals(4, field.processedCells());
        assertEquals(800, world.liquid(farA).solute("salt"));
        assertEquals(0, field.tick(5));
        assertEquals(4, field.processedCells());
        assertTrue(field.tick(10) >= 1);
        assertEquals(8, field.processedCells());
        assertEquals(760, world.liquid(farA).solute("salt"));
        assertEquals(40, world.liquid(farB).solute("salt"));
        assertEquals(1600, world.totalSolute("salt"));
    }

    @Test
    void allNearPairsExchangeOncePerExchangeTick() {
        FluidWorld world = newWorld();
        SolutionField field = new SolutionField(world);
        CellPos a1 = new CellPos(0, 0, 0);
        CellPos a2 = new CellPos(1, 0, 0);
        CellPos b1 = new CellPos(0, 0, 10);
        CellPos b2 = new CellPos(1, 0, 10);
        place(world, field, a1, "water", brine(800));
        place(world, field, a2, "water", FluidCell.pure(CAP));
        place(world, field, b1, "water", brine(800));
        place(world, field, b2, "water", FluidCell.pure(CAP));
        assertEquals(2, field.tick(10));
        assertEquals(4, field.processedCells());
        assertEquals(760, world.liquid(a1).solute("salt"));
        assertEquals(40, world.liquid(a2).solute("salt"));
        assertEquals(760, world.liquid(b1).solute("salt"));
        assertEquals(40, world.liquid(b2).solute("salt"));
        assertEquals(1600, world.totalSolute("salt"));
        assertEquals(4 * CAP, world.totalVolume());
    }

    @Test
    void mixingConvergesAndGoesQuiescent() {
        FluidWorld world = newWorld();
        SolutionField field = new SolutionField(world);
        CellPos a = new CellPos(0, 0, 0);
        CellPos b = new CellPos(1, 0, 0);
        place(world, field, a, "water", brine(800));
        place(world, field, b, "water", FluidCell.pure(CAP));
        for (int i = 1; i <= 500; i++) {
            field.tick(i * 10L);
        }
        assertTrue(field.exchanges() > 0);
        assertEquals(0, field.activeCount());
        assertEquals(0, field.tick(5010));
        assertEquals(800, world.totalSolute("salt"));
        long diff = Math.abs(world.liquid(a).solute("salt") - world.liquid(b).solute("salt"));
        assertTrue(diff < 20, "residual salt difference " + diff);
        assertEquals(2 * CAP, world.totalVolume());
        assertFalse(field.needsMixing(a));
        assertFalse(field.needsMixing(b));
    }

    @Test
    void invalidArgumentsAreRejected() {
        assertThrows(NullPointerException.class, () -> new SolutionField(null));
        FluidWorld world = newWorld();
        assertThrows(IllegalArgumentException.class, () -> new SolutionField(world, -0.1D, 3, 10, 2048));
        assertThrows(IllegalArgumentException.class, () -> new SolutionField(world, 1.1D, 3, 10, 2048));
        assertThrows(IllegalArgumentException.class, () -> new SolutionField(world, Double.NaN, 3, 10, 2048));
        assertThrows(IllegalArgumentException.class, () -> new SolutionField(world, 0.05D, 0, 10, 2048));
        assertThrows(IllegalArgumentException.class, () -> new SolutionField(world, 0.05D, 3, 0, 2048));
        assertThrows(IllegalArgumentException.class, () -> new SolutionField(world, 0.05D, 3, 10, 0));
    }
}