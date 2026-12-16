package io.github.zhifalali.lib.sim;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.data.Phase;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CellPhaseTest {

    private static final String WATER = "zhifalali:water";
    private static final String SALT = "zhifalali:salt";

    @Test
    void fluidDeltaStripsZerosKeepsSignsAndIsImmutable() {
        FluidDelta delta = new FluidDelta(-100, Map.of(SALT, -20L, "zhifalali:zero", 0L));
        assertEquals(-100, delta.amount());
        assertEquals(Map.of(SALT, -20L), delta.solutes());
        assertFalse(delta.isEmpty());
        assertEquals(-20, delta.solute(SALT));
        assertEquals(0, delta.solute("missing"));
        assertTrue(FluidDelta.ZERO.isEmpty());
        assertTrue(FluidDelta.volume(0).isEmpty());
        assertTrue(new FluidDelta(0, Map.of(SALT, 0L)).isEmpty());
        assertEquals(FluidDelta.ZERO, delta.plus(delta.negate()));
        assertThrows(ArithmeticException.class, () -> new FluidDelta(Long.MIN_VALUE, Map.of()).negate());
        assertThrows(UnsupportedOperationException.class, () -> delta.solutes().put(SALT, 1L));
    }

    @Test
    void fluidCellKeepsVolumeAndSoluteAccountingInclusive() {
        FluidCell cell = new FluidCell(100, Map.of(SALT, 40L));
        assertEquals(100, cell.amount());
        assertEquals(40, cell.soluteTotal());
        assertEquals(60, cell.solventAmount());
        Liquid:
        {
            FluidCell changed = cell.plus(new FluidDelta(-30, Map.of(SALT, -10L)));
            assertEquals(70, changed.amount());
            assertEquals(30, changed.soluteTotal());
            assertEquals(40, changed.solventAmount());
        }
        assertEquals(FluidCell.of(100, Map.of(SALT, 40L)), cell.plus(FluidDelta.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new FluidCell(10, Map.of(SALT, 11L)));
        assertThrows(IllegalArgumentException.class, () -> FluidCell.pure(-1));
        assertThrows(IllegalArgumentException.class, () -> new FluidCell(100, Map.of(SALT, -1L)));
        assertThrows(IllegalArgumentException.class, () -> cell.plus(new FluidDelta(-101, Map.of())));
        assertThrows(IllegalArgumentException.class, () -> cell.plus(new FluidDelta(-70, Map.of(SALT, -41L))));
    }

    @Test
    void phaseShiftMovesOnlySolventInWholeUnits() {
        UnitScale scale = UnitScale.DEFAULT;
        PhaseCell cell = PhaseCell.empty(scale, WATER)
                .withLiquid(FluidCell.of(1_000, Map.of(SALT, 200L)));
        PhaseCell frozen = cell.phaseShift(Phase.LIQUID, Phase.SOLID, 300);
        assertEquals(700, frozen.liquid().amount());
        assertEquals(200, frozen.liquid().solute(SALT));
        assertEquals(500, frozen.liquid().solventAmount());
        assertEquals(300, frozen.solid().amount());
        assertEquals(0, frozen.gas().amount());
        assertEquals(1_000, frozen.total());
        assertEquals(200, frozen.liquid().soluteTotal());

        PhaseCell moreFrozen = frozen.phaseShift(Phase.LIQUID, Phase.SOLID, 500);
        assertEquals(200, moreFrozen.liquid().amount());
        assertEquals(0, moreFrozen.liquid().solventAmount());
        assertEquals(800, moreFrozen.solid().amount());
        assertEquals(1_000, moreFrozen.total());
        assertThrows(IllegalArgumentException.class,
                () -> moreFrozen.phaseShift(Phase.LIQUID, Phase.GAS, 1));

        PhaseCell melted = moreFrozen.phaseShift(Phase.SOLID, Phase.LIQUID, 800);
        assertEquals(1_000, melted.liquid().amount());
        assertEquals(200, melted.liquid().solute(SALT));
        assertEquals(0, melted.solid().amount());
        PhaseCell vaporised = melted.phaseShift(Phase.LIQUID, Phase.GAS, 600);
        assertEquals(400, vaporised.liquid().amount());
        assertEquals(200, vaporised.liquid().solute(SALT));
        assertEquals(600, vaporised.gas().amount());
        assertEquals(1_000, vaporised.total());
    }

    @Test
    void phaseCellCapacityIsSharedByAllPhasesAndInputsAreValidated() {
        UnitScale scale = UnitScale.of(2);
        long capacity = scale.cellCapacity();
        assertThrows(IllegalArgumentException.class, () -> new PhaseCell(
                scale, WATER, FluidCell.pure(capacity), FluidCell.pure(1), FluidCell.empty()));
        PhaseCell full = PhaseCell.empty(scale, WATER).withPhase(Phase.GAS, FluidCell.pure(capacity));
        assertEquals(0, full.free());
        assertEquals(capacity, full.total());
        assertThrows(IllegalArgumentException.class, () -> full.withPhase(Phase.LIQUID, FluidCell.pure(1)));
        assertThrows(IllegalArgumentException.class, () -> full.addLiquid(FluidDelta.volume(1)));
        assertThrows(IllegalArgumentException.class,
                () -> PhaseCell.empty(scale, WATER).withLiquid(FluidCell.of(100, Map.of(WATER, 10L))));
        assertThrows(IllegalArgumentException.class,
                () -> PhaseCell.empty(scale, WATER).phaseShift(Phase.LIQUID, Phase.SOLID, 1));
        assertThrows(IllegalArgumentException.class,
                () -> PhaseCell.empty(scale, WATER).withLiquid(FluidCell.pure(100))
                        .phaseShift(Phase.LIQUID, Phase.LIQUID, 1));
        assertThrows(IllegalArgumentException.class,
                () -> PhaseCell.empty(scale, WATER).withLiquid(FluidCell.pure(100))
                        .phaseShift(Phase.LIQUID, Phase.SOLID, 0));
    }

    @Test
    void inboxKeepsRawBatchesPerSourceAndIgnoresZero() {
        Inbox inbox = new Inbox();
        FluidDelta first = new FluidDelta(100, Map.of(SALT, 20L));
        FluidDelta second = new FluidDelta(-30, Map.of(SALT, -6L));
        inbox.add(Direction.WEST, first);
        inbox.add(Direction.WEST, second);
        inbox.add(Direction.WEST, FluidDelta.ZERO);
        inbox.add(Direction.EAST, new FluidDelta(0, Map.of(SALT, 0L)));
        assertEquals(List.of(first, second), inbox.batches(Direction.WEST));
        assertTrue(inbox.batches(Direction.EAST).isEmpty());
        assertEquals(new FluidDelta(70, Map.of(SALT, 14L)), inbox.total());
        InboxSnapshot snapshot = inbox.snapshot();
        assertEquals(List.of(first, second), snapshot.batches(Direction.WEST));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.batches().clear());
        inbox.clear();
        assertTrue(inbox.isEmpty());
        assertFalse(snapshot.isEmpty());
    }
}
