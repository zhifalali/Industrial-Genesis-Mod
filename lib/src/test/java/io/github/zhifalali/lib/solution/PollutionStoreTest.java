package io.github.zhifalali.lib.solution;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.world.ChunkKey;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PollutionStoreTest {

    private static final UnitScale DEFAULT = UnitScale.ofBase(20, 1); // 8000 u/cell
    private static final UnitScale LEGACY = UnitScale.ofBase(60, 1); // 216000 u/cell, 216 u/mB
    private static final ChunkKey KEY = new ChunkKey(0, 0);

    @Test
    void biomeBaselinesCoverOceanRiverAndFrozenOcean() {
        assertEquals(0.03D, PollutionStore.baselineC0("ocean"), 0.0D);
        assertEquals(0.03D, PollutionStore.baselineC0("minecraft:deep_ocean"), 0.0D);
        assertEquals(0.03D, PollutionStore.baselineC0("warm_ocean"), 0.0D);
        assertEquals(0.02D, PollutionStore.baselineC0("frozen_ocean"), 0.0D);
        assertEquals(0.02D, PollutionStore.baselineC0("minecraft:deep_frozen_ocean"), 0.0D);
        assertEquals(0.003D, PollutionStore.baselineC0("river"), 0.0D);
        assertEquals(0.003D, PollutionStore.baselineC0("frozen_river"), 0.0D);
        assertEquals(0.0D, PollutionStore.baselineC0("plains"), 0.0D);
        assertEquals(PollutionStore.OCEAN_C0, PollutionStore.baselineC0("OCEAN"), 0.0D);
    }

    @Test
    void concentrationClampsBetweenBiomeBaselineAndMaximum() {
        PollutionStore store = new PollutionStore(DEFAULT);
        assertEquals(0.03D, store.concentration(KEY, "salt", "ocean", 0.15D), 0.0D);
        store.addPollution(KEY, "salt", 800.0D);
        assertEquals(0.1D, store.concentration(KEY, "salt", "ocean", 0.15D), 1.0E-12);
        store.addPollution(KEY, "salt", 400.0D);
        assertEquals(0.15D, store.concentration(KEY, "salt", "ocean", 0.15D), 1.0E-12);
        store.addPollution(KEY, "salt", 200.0D);
        assertEquals(0.15D, store.concentration(KEY, "salt", "ocean", 0.15D), 1.0E-12);
        assertEquals(0.175D, store.concentration(KEY, "salt", 0.0D, 1.0D), 1.0E-12);
        store.addPollution(KEY, "salt", -200.0D);
        // 800 + 400 + 200 - 200 = 1200 u，/ 8000 u = 0.15
        assertEquals(0.15D, store.concentration(KEY, "salt", 0.0D, 1.0D), 1.0E-12);
        assertEquals(0.0D, store.pollutionU(KEY, "sugar"), 0.0D);
        assertThrows(IllegalArgumentException.class, () -> store.concentration(KEY, "salt", 0.2D, 0.1D));
        assertThrows(IllegalArgumentException.class, () -> store.concentration(KEY, "salt", -0.1D, 0.1D));
    }

    @Test
    void drainingThousandMillibucketsRemovesPollutionAtCurrentConcentration() {
        PollutionStore store = new PollutionStore(LEGACY);
        long thousandMb = LEGACY.mbToU(1000);
        assertEquals(216_000L, thousandMb);
        store.addPollution(KEY, "salt", 21_600.0D); // c = 21600 / 216000 = 0.1
        double removed = store.drain(KEY, "salt", thousandMb, "ocean", 0.15D);
        assertEquals(21_600.0D, removed, 1.0E-6);
        assertEquals(0.0D, store.pollutionU(KEY, "salt"), 1.0E-6);
        // 抽走污染水后，该区块原版水回到群系基线浓度
        assertEquals(PollutionStore.OCEAN_C0, store.concentration(KEY, "salt", "ocean", 0.15D), 0.0D);
    }

    @Test
    void pouringConcentratedBrineBackRaisesConcentrationAndReconcilesTotal() {
        PollutionStore store = new PollutionStore(LEGACY);
        long thousandMb = LEGACY.mbToU(1000);
        store.addPollution(KEY, "salt", 21_600.0D);
        double c0 = store.concentration(KEY, "salt", "ocean", 0.15D);
        double removed = store.drain(KEY, "salt", thousandMb, "ocean", 0.15D);
        assertEquals(thousandMb * c0, removed, 1.0E-6);
        // 等量回灌：把抽走的溶质量加回（浓盐水侧由整数 u 账本发起）
        store.addPollution(KEY, "salt", removed);
        assertEquals(0.1D, store.concentration(KEY, "salt", "ocean", 0.15D), 1.0E-9);
        assertEquals(21_600.0D, store.pollutionU(KEY, "salt"), 1.0E-6);
        // 回灌更浓的水：污染质量增加，总量对账
        store.addPollution(KEY, "salt", 2_160.0D);
        assertTrue(store.concentration(KEY, "salt", "ocean", 0.15D) > 0.1D);
        assertEquals(23_760.0D, store.pollutionU(KEY, "salt"), 1.0E-6);
    }

    @Test
    void decayUsesElapsedTicksAndHalfLifeExactlyOnce() {
        PollutionStore store = new PollutionStore(DEFAULT);
        store.addPollution(KEY, "salt", 800.0D);
        store.decay(KEY, 0L, 30.0D);
        assertEquals(800.0D, store.pollutionU(KEY, "salt"), 1.0E-12);
        assertEquals(0L, store.lastDecayTick(KEY));
        store.decay(KEY, 18_000L, 30.0D); // 半衰期 30 min = 36,000 tick 的一半
        assertEquals(800.0D * Math.sqrt(0.5D), store.pollutionU(KEY, "salt"), 1.0E-6);
        assertEquals(18_000L, store.lastDecayTick(KEY));
        store.decay(KEY, 36_000L, 30.0D);
        assertEquals(400.0D, store.pollutionU(KEY, "salt"), 1.0E-6);
        store.decay(KEY, 36_000L, 30.0D);
        assertEquals(400.0D, store.pollutionU(KEY, "salt"), 1.0E-6);
        store.decay(KEY, 35_000L, 30.0D);
        assertEquals(400.0D, store.pollutionU(KEY, "salt"), 1.0E-6);
        store.decay(KEY, 72_000L, 30.0D);
        assertEquals(200.0D, store.pollutionU(KEY, "salt"), 1.0E-6);
        assertThrows(IllegalArgumentException.class, () -> store.decay(KEY, 0L, 0.0D));
    }

    @Test
    void nbtRoundTripSurvivesUnloadReloadWithoutChangingNumbers() {
        PollutionStore store = new PollutionStore(DEFAULT);
        store.addPollution(KEY, "salt", 800.0D);
        store.addPollution(KEY, "sugar", 80.0D);
        store.decay(KEY, 100L, 30.0D);
        double before = store.concentration(KEY, "salt", "ocean", 0.15D);
        CompoundTag tag = store.unloadChunk(KEY);
        assertFalse(store.hasChunk(KEY));
        assertEquals(0, tag.getInt("cx"));
        assertEquals(0, tag.getInt("cz"));
        assertEquals(8000.0D, tag.getDouble("u_cell"), 0.0D);
        assertEquals(100L, tag.getLong("last_decay_tick"));
        PollutionStore loaded = new PollutionStore(DEFAULT);
        loaded.loadChunk(KEY, tag);
        assertTrue(loaded.hasChunk(KEY));
        assertEquals(800.0D, loaded.pollutionU(KEY, "salt"), 1.0E-12);
        assertEquals(80.0D, loaded.pollutionU(KEY, "sugar"), 1.0E-12);
        assertEquals(100L, loaded.lastDecayTick(KEY));
        assertEquals(0.03D, store.concentration(KEY, "salt", "ocean", 0.15D), 0.0D);
        assertEquals(before, loaded.concentration(KEY, "salt", "ocean", 0.15D), 0.0D);
    }

    @Test
    void chunkMismatchOrDifferentScaleIsRejectedOnLoad() {
        PollutionStore store = new PollutionStore(DEFAULT);
        store.addPollution(KEY, "salt", 800.0D);
        CompoundTag tag = store.snapshotChunk(KEY);
        PollutionStore same = new PollutionStore(DEFAULT);
        assertThrows(IllegalArgumentException.class, () -> same.loadChunk(new ChunkKey(1, 0), tag));
        assertThrows(IllegalArgumentException.class, () -> same.loadChunk(new ChunkKey(0, 1), tag));
        PollutionStore otherScale = new PollutionStore(UnitScale.ofBase(10, 1));
        assertThrows(IllegalArgumentException.class, () -> otherScale.loadChunk(KEY, tag));
        assertThrows(IllegalArgumentException.class, () -> new PollutionStore(0.0D));
        assertThrows(IllegalArgumentException.class, () -> new PollutionStore(Double.NaN));
        assertThrows(NullPointerException.class, () -> new PollutionStore((UnitScale) null));
    }

    @Test
    void invalidArgumentsAndTinyResidueAreHandled() {
        PollutionStore store = new PollutionStore(DEFAULT);
        store.addPollution(KEY, "salt", 1.0E-13D);
        assertEquals(0.0D, store.pollutionU(KEY, "salt"), 0.0D);
        assertFalse(store.hasChunk(KEY));
        assertThrows(IllegalArgumentException.class, () -> store.addPollution(KEY, " ", 1.0D));
        assertThrows(IllegalArgumentException.class, () -> store.addPollution(KEY, "salt", Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> store.drain(KEY, "salt", -1L, "ocean", 0.15D));
        assertEquals(0.0D, store.drain(KEY, "salt", 0L, "ocean", 0.15D), 0.0D);
        assertThrows(NullPointerException.class, () -> store.pollutionU(null, "salt"));
    }
}