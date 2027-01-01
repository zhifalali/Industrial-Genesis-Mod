package io.github.zhifalali.lib.solid;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.world.FluidWorld;
import io.github.zhifalali.lib.world.SolidView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FluidizeTest {

    private static final UnitScale SCALE = UnitScale.ofBase(20, 1);
    private static final long CAP = SCALE.cellCapacity();
    private static final SolidView FLOOR = (x, y, z) -> y <= 0;

    private static SolidWorld newWorld() {
        FluidWorld fluids = new FluidWorld(SCALE, 2048, FLOOR);
        return new SolidWorld(SCALE, fluids, FLOOR);
    }

    @Test
    void dirtAboveThresholdFluidizesToMudWithConservation() {
        SolidWorld w = newWorld();
        CellPos pos = new CellPos(2, 5, 2);
        long dry = CAP / 2;
        w.setFreeSolid(pos, SolidComposition.of("dirt", dry));
        assertEquals(0L, w.absorb(pos, LiquidAttributes.MOISTURE, 1000L));
        assertEquals(2800L, w.fluidize(pos));
        FluidCell liquid = w.fluids().liquid(pos);
        assertEquals("mud", w.fluids().requireCell(pos).solventId());
        assertEquals(3880L, liquid.amount());
        assertEquals(2800L, liquid.solute("fine:dirt"));
        assertEquals(1200L, w.totalSolid(pos));
        assertEquals(dry + 80L + 1000L, w.totalSolid(pos) + liquid.amount());
        assertEquals(1L, w.fluidizedCount());
        assertEquals(0L, w.fluidize(pos));
    }

    @Test
    void clayFluidizesToClaySlurryAtTemplateFraction() {
        SolidWorld w = newWorld();
        CellPos pos = new CellPos(2, 5, 2);
        long dry = CAP / 2;
        w.setFreeSolid(pos, SolidComposition.of("clay", dry));
        assertEquals(0L, w.absorb(pos, LiquidAttributes.MOISTURE, 1100L));
        assertEquals(3400L, w.fluidize(pos));
        assertEquals("clay_slurry", w.fluids().requireCell(pos).solventId());
        assertEquals(3400L, w.fluids().liquid(pos).solute("fine:clay"));
        assertEquals(600L, w.totalSolid(pos));
        assertEquals(dry + 160L + 1100L, w.totalSolid(pos) + w.fluids().liquid(pos).amount());
    }

    @Test
    void moistureAtOrBelowThresholdDoesNotFluidize() {
        SolidWorld w = newWorld();
        CellPos pos = new CellPos(2, 5, 2);
        w.setFreeSolid(pos, SolidComposition.of("dirt", CAP / 2));
        assertEquals(0L, w.absorb(pos, LiquidAttributes.MOISTURE, 920L));
        assertEquals(1000L, w.absorbed(pos).moisture());
        assertEquals(0L, w.fluidize(pos));
        assertEquals(CAP / 2, w.totalSolid(pos));
        assertEquals(0L, w.fluids().liquid(pos).amount());
    }

    @Test
    void solidifyIsBlockedByHighSolventThenSucceedsAfterDrying() {
        SolidWorld w = newWorld();
        CellPos pos = new CellPos(2, 5, 2);
        long dry = CAP / 2;
        w.setFreeSolid(pos, SolidComposition.of("dirt", dry));
        assertEquals(0L, w.absorb(pos, LiquidAttributes.MOISTURE, 1000L));
        assertEquals(2800L, w.fluidize(pos));
        assertEquals(0L, w.solidify(pos));
        assertEquals(500L, w.evaporateFree(pos, 500L));
        assertEquals(2800L, w.solidify(pos));
        assertEquals(dry, w.totalSolid(pos));
        assertEquals(0L, w.fluids().liquid(pos).amount());
        assertEquals(580L, w.absorbed(pos).moisture());
        assertEquals(dry + 80L + 1000L, w.totalSolid(pos) + w.absorbed(pos).total()
                + w.fluids().liquid(pos).amount() + w.moistureEvaporated());
        assertEquals(1L, w.solidifiedCount());
    }

    @Test
    void reversibleCycleKeepsLedgerStableAcrossTwoRounds() {
        SolidWorld w = newWorld();
        CellPos pos = new CellPos(2, 5, 2);
        long dry = CAP / 2;
        w.setFreeSolid(pos, SolidComposition.of("dirt", dry));
        long ledger = dry + w.absorbed(pos).total();
        for (int i = 0; i < 2; i++) {
            long added = 1001L;
            ledger += added;
            assertEquals(0L, w.absorb(pos, LiquidAttributes.MOISTURE, added));
            assertEquals(2800L, w.fluidize(pos));
            assertEquals(0L, w.fluidize(pos));
            assertEquals(500L, w.evaporateFree(pos, 500L));
            assertEquals(2800L, w.solidify(pos));
            assertEquals(dry, w.totalSolid(pos));
            assertEquals(ledger, w.totalSolid(pos) + w.absorbed(pos).total()
                    + w.fluids().liquid(pos).amount() + w.moistureEvaporated());
            long left = w.absorbed(pos).moisture();
            assertEquals(left, w.evaporate(pos, left));
            assertEquals(0L, w.absorbed(pos).total());
            assertEquals(0L, w.fluids().liquid(pos).amount());
            assertEquals(ledger, w.totalSolid(pos) + w.absorbed(pos).total()
                    + w.fluids().liquid(pos).amount() + w.moistureEvaporated());
        }
    }

    @Test
    void gravelAndHardMaterialsNeverFluidize() {
        SolidWorld w = newWorld();
        CellPos gravel = new CellPos(2, 5, 2);
        w.setFreeSolid(gravel, SolidComposition.of("gravel", CAP / 2));
        assertEquals(CAP / 2, w.totalSolid(gravel));
        assertEquals(0L, w.fluidize(gravel));
        CellPos stone = new CellPos(4, 5, 4);
        w.setFreeSolid(stone, SolidComposition.of("stone", CAP / 2));
        assertEquals(0L, w.absorb(stone, LiquidAttributes.MOISTURE, 0L));
        assertEquals(0L, w.fluidize(stone));
        assertEquals(CAP / 2, w.totalSolid(stone));
    }
}