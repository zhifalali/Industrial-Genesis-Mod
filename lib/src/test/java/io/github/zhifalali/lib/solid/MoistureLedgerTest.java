package io.github.zhifalali.lib.solid;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.world.ChunkKey;
import io.github.zhifalali.lib.world.FluidWorld;
import io.github.zhifalali.lib.world.SolidView;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MoistureLedgerTest {

    private static final UnitScale SCALE = UnitScale.ofBase(20, 1);
    private static final long CAP = SCALE.cellCapacity();
    private static final SolidView FLOOR = (x, y, z) -> y <= 0;

    private static SolidWorld newWorld() {
        FluidWorld fluids = new FluidWorld(SCALE, 2048, FLOOR);
        return new SolidWorld(SCALE, fluids, FLOOR);
    }

    @Test
    void absorbFillsCapacityThenExcessSeepsAsFreeLiquid() {
        SolidWorld w = newWorld();
        CellPos pos = new CellPos(2, 5, 2);
        long dry = CAP / 2;
        w.setFreeSolid(pos, SolidComposition.of("dirt", dry));
        assertEquals(80L, w.absorbed(pos).moisture());
        assertEquals(1200L, w.moistureCapacity(pos));
        assertEquals(0L, w.absorb(pos, LiquidAttributes.MOISTURE, 1120L));
        assertEquals(1200L, w.absorbed(pos).moisture());
        assertEquals(0L, w.absorb(pos, LiquidAttributes.MOISTURE, 100L));
        assertEquals(100L, w.fluids().liquid(pos).amount());
        assertEquals(dry + 1200L + 100L, w.totalSolid(pos) + w.absorbed(pos).total()
                + w.fluids().liquid(pos).amount());
        assertEquals(100L, w.moistureSeeped());
    }

    @Test
    void hardMaterialDoesNotAbsorb() {
        SolidWorld w = newWorld();
        CellPos pos = new CellPos(2, 5, 2);
        w.setFreeSolid(pos, SolidComposition.of("stone", CAP / 2));
        assertFalse(w.hasSoftSolid(pos));
        assertNull(w.dominantSoft(pos));
        assertEquals(0L, w.moistureCapacity(pos));
        assertEquals(100L, w.absorb(pos, LiquidAttributes.MOISTURE, 100L));
        assertTrue(w.absorbed(pos).isEmpty());
        w.ensureCell(pos, "water");
        w.fluids().setLiquid(pos, FluidCell.pure(100L));
        assertEquals(0L, w.absorbFromCell(pos, 100L));
        assertEquals(100L, w.fluids().liquid(pos).amount());
    }

    @Test
    void squeezeAndEvaporateConserveSolidPlusAbsorbedPlusLiquid() {
        SolidWorld w = newWorld();
        CellPos pos = new CellPos(2, 5, 2);
        long dry = CAP / 2;
        w.setFreeSolid(pos, SolidComposition.of("clay", dry));
        long init = w.absorbed(pos).moisture();
        assertEquals(0L, w.absorb(pos, LiquidAttributes.MOISTURE, 800L));
        assertEquals(200L, w.squeeze(pos, 200L));
        assertEquals(200L, w.fluids().liquid(pos).amount());
        assertEquals(60L, w.evaporate(pos, 60L));
        long total = dry + w.absorbed(pos).total() + w.fluids().liquid(pos).amount() + w.moistureEvaporated();
        assertEquals(dry + init + 800L, total);
        assertEquals(init + 540L, w.absorbed(pos).moisture());
    }

    @Test
    void absorbFromCellMovesSolventIntoMoistureWithoutChangingSum() {
        SolidWorld w = newWorld();
        CellPos pos = new CellPos(2, 5, 2);
        long dry = CAP / 2;
        w.setFreeSolid(pos, SolidComposition.of("sand", dry));
        w.fluids().setLiquid(pos, FluidCell.pure(1000L));
        assertEquals(700L, w.absorbFromCell(pos, 700L));
        assertEquals(700L, w.absorbed(pos).moisture());
        assertEquals(300L, w.fluids().liquid(pos).amount());
        assertEquals(1000L, w.fluids().liquid(pos).amount() + w.absorbed(pos).moisture());
        assertEquals(300L, w.absorbFromCell(pos, 700L));
        assertEquals(1000L, w.absorbed(pos).moisture());
        assertEquals(0L, w.fluids().liquid(pos).amount());
        assertEquals(0L, w.absorbFromCell(pos, 700L));
    }

    @Test
    void diffusionPrefersDownAndEvaporationUsesTemplateStep() {
        SolidWorld w = newWorld();
        CellPos donor = new CellPos(2, 10, 2);
        CellPos below = new CellPos(2, 9, 2);
        w.setFreeSolid(donor, SolidComposition.of("dirt", CAP / 2));
        w.setFreeSolid(below, SolidComposition.of("dirt", CAP / 2));
        assertEquals(0L, w.absorb(donor, LiquidAttributes.MOISTURE, 1120L));
        assertEquals(80L, w.diffuseMoistureOnce());
        assertEquals(1120L, w.absorbed(donor).moisture());
        assertEquals(160L, w.absorbed(below).moisture());
        assertEquals(80L, w.moistureMoved());
        // Donor is still wetter than below (0.28 vs 0.04), so a second template step moves another 80 u
        // and the two cells converge toward equal moisture ratios instead of stopping after one step.
        assertEquals(80L, w.diffuseMoistureOnce());
        assertEquals(1040L, w.absorbed(donor).moisture());
        assertEquals(240L, w.absorbed(below).moisture());
        assertEquals(160L, w.moistureMoved());
        SolidWorld lone = newWorld();
        CellPos p = new CellPos(2, 5, 2);
        lone.setFreeSolid(p, SolidComposition.of("dirt", CAP / 2));
        assertEquals(20L, lone.evaporateMoistureOnce());
        assertEquals(60L, lone.absorbed(p).moisture());
        assertEquals(20L, lone.moistureEvaporated());
    }

    @Test
    void evaporateFreeRemovesOnlySolvent() {
        SolidWorld w = newWorld();
        CellPos pos = new CellPos(2, 5, 2);
        w.setFreeSolid(pos, SolidComposition.of("sand", CAP / 2));
        w.fluids().setLiquid(pos, FluidCell.of(1000L, java.util.Map.of("fine:sand", 200L)));
        assertEquals(400L, w.evaporateFree(pos, 400L));
        assertEquals(600L, w.fluids().liquid(pos).amount());
        assertEquals(200L, w.fluids().liquid(pos).solute("fine:sand"));
        assertEquals(1000L, w.fluids().liquid(pos).amount() + w.moistureEvaporated());
    }

    @Test
    void chunkUnloadLoadRestoresAbsorbedLedger() {
        SolidWorld w = newWorld();
        CellPos pos = new CellPos(2, 5, 2);
        w.setFreeSolid(pos, SolidComposition.of("dirt", CAP / 2));
        assertEquals(0L, w.absorb(pos, LiquidAttributes.MOISTURE, 1000L));
        ChunkKey key = ChunkKey.of(pos);
        CompoundTag tag = w.unloadChunk(key);
        assertFalse(w.hasSolid(pos));
        assertTrue(w.absorbed(pos).isEmpty());
        SolidWorld restored = newWorld();
        assertTrue(restored.loadChunk(key, tag) >= 1);
        assertEquals(CAP / 2, restored.totalSolid(pos));
        assertEquals(1080L, restored.absorbed(pos).moisture());
        assertEquals(0L, restored.diffuseMoistureOnce());
    }
}