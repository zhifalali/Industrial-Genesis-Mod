package io.github.zhifalali.lib.solution;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EnergyLedgerTest {

    @Test
    void sourceIsPartitionedIntoHeatLatentAndWorkWithoutLoss() {
        EnergyLedger ledger = new EnergyLedger();
        ledger.recordSource(1000.0D);
        ledger.storeLatent(600.0D);
        double work = ledger.divideLatentToWork();
        assertEquals(210.0D, work, 1.0E-9);
        assertEquals(390.0D, ledger.latentStoredJ(), 1.0E-9);
        ledger.recordHeat(400.0D);
        assertEquals(1000.0D, ledger.accountedJ(), 1.0E-9);
        assertEquals(0.0D, ledger.balanceError(), 1.0E-12);
        assertTrue(ledger.isBalanced(0.05D));
        assertFalse(ledger.audit());
        assertTrue(ledger.terrainDamageAllowed());
    }

    @Test
    void condensationReturnsStoredLatentHeatIntoHeatAccount() {
        EnergyLedger ledger = new EnergyLedger();
        ledger.recordSource(1000.0D);
        ledger.storeLatent(1000.0D);
        double released = ledger.releaseLatent(400.0D);
        assertEquals(400.0D, released, 0.0D);
        assertEquals(600.0D, ledger.latentStoredJ(), 0.0D);
        assertEquals(400.0D, ledger.heatJ(), 0.0D);
        assertEquals(400.0D, ledger.latentReturnedJ(), 0.0D);
        assertEquals(1000.0D, ledger.accountedJ(), 0.0D);
        assertEquals(600.0D, ledger.releaseLatent(10000.0D), 0.0D);
        assertEquals(0.0D, ledger.latentStoredJ(), 0.0D);
        assertEquals(1000.0D, ledger.heatJ(), 0.0D);
        assertEquals(1000.0D, ledger.latentReturnedJ(), 0.0D);
        assertEquals(1000.0D, ledger.accountedJ(), 0.0D);
        assertEquals(0.0D, ledger.releaseLatent(10.0D), 0.0D);
        assertEquals(0.0D, ledger.balanceError(), 0.0D);
    }

    @Test
    void defaultWorkFractionSplitsLatentInPlace() {
        EnergyLedger ledger = new EnergyLedger();
        assertEquals(0.35D, ledger.workFraction(), 0.0D);
        ledger.storeLatent(200.0D);
        assertEquals(70.0D, ledger.divideLatentToWork(), 1.0E-9);
        assertEquals(130.0D, ledger.latentStoredJ(), 1.0E-9);
        assertEquals(45.5D, ledger.divideLatentToWork(), 1.0E-9);
        assertEquals(84.5D, ledger.latentStoredJ(), 1.0E-9);
        assertEquals(115.5D, ledger.workJ(), 1.0E-9);
        assertEquals(200.0D, ledger.workJ() + ledger.latentStoredJ(), 1.0E-9);
        EnergyLedger full = new EnergyLedger(1.0D);
        full.storeLatent(100.0D);
        assertEquals(100.0D, full.divideLatentToWork(), 0.0D);
        assertEquals(0.0D, full.latentStoredJ(), 0.0D);
        EnergyLedger none = new EnergyLedger(0.0D);
        none.storeLatent(100.0D);
        assertEquals(0.0D, none.divideLatentToWork(), 0.0D);
        assertEquals(100.0D, none.latentStoredJ(), 0.0D);
    }

    @Test
    void auditFailsAboveFivePercentAndDisablesTerrainDamageOnly() {
        EnergyLedger good = new EnergyLedger();
        good.recordSource(1000.0D);
        good.recordHeat(970.0D);
        good.recordRejected(30.0D);
        assertEquals(0.0D, good.balanceError(), 1.0E-12);
        assertFalse(good.audit());
        assertTrue(good.terrainDamageAllowed());
        assertTrue(good.steamCloudAllowed());
        EnergyLedger bad = new EnergyLedger();
        bad.recordSource(1000.0D);
        bad.recordHeat(940.0D);
        assertEquals(0.06D, bad.balanceError(), 1.0E-9);
        assertFalse(bad.isBalanced(0.05D));
        assertTrue(bad.isBalanced(0.07D));
        assertTrue(bad.audit());
        assertTrue(bad.degraded());
        assertFalse(bad.terrainDamageAllowed());
        assertTrue(bad.steamCloudAllowed());
        EnergyLedger within = new EnergyLedger();
        within.recordSource(1000.0D);
        within.recordHeat(955.0D);
        assertFalse(within.audit());
        assertTrue(within.terrainDamageAllowed());
        EnergyLedger empty = new EnergyLedger();
        assertEquals(0.0D, empty.balanceError(), 0.0D);
        assertFalse(empty.audit());
    }

    @Test
    void rejectedAndWorkOutletsCountTowardBalance() {
        EnergyLedger ledger = new EnergyLedger();
        ledger.recordSource(500.0D);
        ledger.storeLatent(300.0D);
        assertEquals(105.0D, ledger.divideLatentToWork(), 1.0E-9);
        ledger.recordRejected(95.0D);
        ledger.recordHeat(105.0D);
        assertEquals(500.0D, ledger.workJ() + ledger.latentStoredJ() + ledger.rejectedJ() + ledger.heatJ(), 1.0E-9);
        assertEquals(0.0D, ledger.balanceError(), 1.0E-12);
        assertFalse(ledger.audit());
        assertEquals(10, EnergyLedger.AUDIT_INTERVAL_TICKS);
        assertEquals(0.05D, EnergyLedger.DEFAULT_TOLERANCE, 0.0D);
        assertEquals(0.35D, EnergyLedger.DEFAULT_WORK_FRACTION, 0.0D);
    }

    @Test
    void invalidArgumentsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new EnergyLedger(-0.1D));
        assertThrows(IllegalArgumentException.class, () -> new EnergyLedger(1.1D));
        assertThrows(IllegalArgumentException.class, () -> new EnergyLedger(Double.NaN));
        EnergyLedger ledger = new EnergyLedger();
        assertThrows(IllegalArgumentException.class, () -> ledger.recordSource(-1.0D));
        assertThrows(IllegalArgumentException.class, () -> ledger.storeLatent(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> ledger.releaseLatent(-1.0D));
        assertThrows(IllegalArgumentException.class, () -> ledger.recordHeat(-1.0D));
        assertThrows(IllegalArgumentException.class, () -> ledger.audit(-0.1D));
    }
}