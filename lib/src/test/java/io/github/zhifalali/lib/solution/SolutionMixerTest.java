package io.github.zhifalali.lib.solution;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.sim.FluidDelta;
import io.github.zhifalali.lib.world.FluidWorld;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SolutionMixerTest {

    private static final UnitScale SCALE = UnitScale.ofBase(20, 1);
    private static final long CAP = SCALE.cellCapacity(); // 8000

    private static FluidCell brine(long amount, long salt) {
        return FluidCell.of(amount, Map.of("salt", salt));
    }

    @Test
    void exchangeUsesVolumeFormulaAndConservesSolute() {
        FluidCell first = brine(CAP, 800);
        FluidCell second = FluidCell.pure(CAP);
        SolutionMixer.Exchange exchange = SolutionMixer.exchange(first, second, SolutionMixer.DEFAULT_K);
        assertEquals(400, exchange.volume());
        assertEquals(CAP, exchange.first().amount());
        assertEquals(CAP, exchange.second().amount());
        assertEquals(760, exchange.first().solute("salt"));
        assertEquals(40, exchange.second().solute("salt"));
        assertEquals(800, exchange.first().soluteTotal() + exchange.second().soluteTotal());
        assertEquals(2 * CAP, exchange.first().amount() + exchange.second().amount());
    }

    @Test
    void exchangeWithUnequalAmountsMatchesConcentrationDrivenFormula() {
        FluidCell first = brine(CAP, 800);
        FluidCell second = FluidCell.pure(CAP / 2);
        SolutionMixer.Exchange exchange = SolutionMixer.exchange(first, second, SolutionMixer.DEFAULT_K);
        // V = floor(0.05 * min(8000, 4000)) = 200; 盐转移 = floor(800 * 200 / 8000) = 20
        assertEquals(200, exchange.volume());
        assertEquals(CAP, exchange.first().amount());
        assertEquals(CAP / 2, exchange.second().amount());
        assertEquals(780, exchange.first().solute("salt"));
        assertEquals(20, exchange.second().solute("salt"));
    }

    @Test
    void equalSolutionsEmptyCellsAndZeroKAreNoop() {
        FluidCell a = brine(CAP, 800);
        FluidCell b = brine(CAP, 800);
        assertSame(a, SolutionMixer.exchange(a, b, 0.05D).first());
        assertEquals(0, SolutionMixer.exchange(a, b, 0.05D).volume());
        assertEquals(0, SolutionMixer.exchange(a, FluidCell.pure(CAP), 0.0D).volume());
        assertEquals(0, SolutionMixer.exchange(FluidCell.empty(), b, 0.05D).volume());
        assertEquals(0.1D, SolutionMixer.maxConcentrationDifference(FluidCell.empty(), b), 1.0E-12);
        assertEquals(0.1D, SolutionMixer.maxConcentrationDifference(a, FluidCell.pure(CAP)), 1.0E-12);
        assertEquals(0.1D, SolutionMixer.concentration(a, "salt"), 1.0E-12);
        assertEquals(0.0D, SolutionMixer.concentration(FluidCell.empty(), "salt"), 1.0E-12);
    }

    @Test
    void extractRoundsSolutesDownAndLeavesRemainderAsSolvent() {
        FluidCell source = FluidCell.of(3000, Map.of("salt", 100L, "sugar", 50L));
        FluidDelta delta = SolutionMixer.extract(source, 1000);
        assertEquals(1000, delta.amount());
        assertEquals(33, delta.solutes().get("salt"));
        assertEquals(16, delta.solutes().get("sugar"));
        // 1000 - 33 - 16 = 951 纯溶剂
        assertEquals(951, delta.amount() - delta.solutes().values().stream().mapToLong(Long::longValue).sum());
        FluidDelta full = SolutionMixer.extract(source, source.amount());
        assertEquals(3000, full.amount());
        assertEquals(source.solutes(), full.solutes());
        assertEquals(0, SolutionMixer.extract(source, 0).amount());
    }

    @Test
    void extractThenReinjectRestoresCellExactly() {
        FluidCell cell = FluidCell.of(CAP, Map.of("salt", 800L, "sugar", 400L));
        FluidDelta delta = SolutionMixer.extract(cell, 3000);
        assertEquals(300, delta.solutes().get("salt"));
        assertEquals(150, delta.solutes().get("sugar"));
        FluidCell remaining = cell.minus(delta);
        assertEquals(CAP - 3000, remaining.amount());
        assertEquals(500, remaining.solute("salt"));
        assertEquals(250, remaining.solute("sugar"));
        assertEquals(cell, remaining.plus(delta));
    }

    @Test
    void halfExtractionPreservesBrineConcentrationWithinTwoPercent() {
        FluidCell cell = brine(CAP, 800);
        double before = SolutionMixer.concentration(cell, "salt");
        FluidDelta extracted = SolutionMixer.extract(cell, CAP / 2);
        FluidCell remaining = cell.minus(extracted);
        double after = SolutionMixer.concentration(remaining, "salt");
        assertEquals(0.1D, before, 1.0E-12);
        assertTrue(Math.abs(after - before) / before < 0.02D, "concentration drift " + after);
        assertEquals(400, remaining.solute("salt"));
        assertEquals(400, extracted.solutes().get("salt"));
    }

    @Test
    void hundredBrineRoundTripsThroughWorldPreserveSaltExactly() {
        FluidWorld world = new FluidWorld(SCALE, 2048);
        CellPos pos = new CellPos(0, 0, 0);
        world.newCell(pos, "water");
        FluidCell initial = brine(CAP, 800);
        world.setLiquid(pos, initial);
        for (int i = 0; i < 100; i++) {
            FluidDelta extracted = world.extract(pos, CAP / 2);
            assertEquals(CAP / 2, extracted.amount());
            assertEquals(400, extracted.solutes().get("salt"));
            assertEquals(400, world.liquid(pos).solute("salt"));
            assertEquals(CAP / 2, world.inject(pos, "water", extracted));
            assertEquals(800, world.totalSolute("salt"));
            assertEquals(CAP, world.totalVolume());
            assertEquals(initial, world.liquid(pos));
        }
    }

    @Test
    void invalidInputsAreRejected() {
        FluidCell cell = brine(CAP, 800);
        assertThrows(IllegalArgumentException.class, () -> SolutionMixer.exchange(cell, cell, -0.1D));
        assertThrows(IllegalArgumentException.class, () -> SolutionMixer.exchange(cell, cell, 1.01D));
        assertThrows(IllegalArgumentException.class, () -> SolutionMixer.exchange(cell, cell, Double.NaN));
        assertThrows(NullPointerException.class, () -> SolutionMixer.exchange(null, cell, 0.05D));
        assertThrows(IllegalArgumentException.class, () -> SolutionMixer.extract(cell, -1));
        assertThrows(IllegalArgumentException.class, () -> SolutionMixer.extract(cell, CAP + 1));
        assertThrows(NullPointerException.class, () -> SolutionMixer.extract(null, 1));
    }
}