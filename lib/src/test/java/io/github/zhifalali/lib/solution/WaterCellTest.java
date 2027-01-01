package io.github.zhifalali.lib.solution;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.data.Phase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaterCellTest {

    private static final UnitScale DEFAULT = UnitScale.ofBase(20, 1);
    private static final UnitScale LEGACY = UnitScale.ofBase(60, 1);

    @Test
    void sensibleHeatingRaisesTemperatureWithoutChangingPhase() {
        WaterCell cell = WaterCell.liquid(1000L, 300.0D);
        double heat = WaterThermodynamics.sensibleHeatJ(1000L, 300.0D, 320.0D, DEFAULT);
        WaterCell.HeatResult result = cell.applyHeat(heat, DEFAULT);
        assertEquals(320.0D, cell.temperatureK(), 1.0E-9);
        assertEquals(1000L, cell.liquidUnits());
        assertEquals(0L, cell.gasUnits());
        assertEquals(0L, cell.solidUnits());
        assertEquals(Phase.LIQUID, result.phase());
        assertEquals(heat, result.sensibleJ(), 1.0E-6);
        assertEquals(0.0D, result.latentJ(), 1.0E-9);
        assertEquals(0.0D, result.leftoverJ(), 1.0E-6);
        assertEquals(result.inputJ(), result.sensibleJ() + result.latentJ() + result.leftoverJ(), 1.0E-6);
    }

    @Test
    void boilingPlateauHoldsTemperatureUntilLatentHeatIsSettled() {
        WaterCell cell = WaterCell.liquid(1000L, WaterThermodynamics.BOILING_POINT_K);
        double partial = WaterThermodynamics.vaporizationJ(400L, DEFAULT) + 10.0D;
        WaterCell.HeatResult result = cell.applyHeat(partial, DEFAULT);
        assertEquals(600L, cell.liquidUnits());
        assertEquals(400L, cell.gasUnits());
        assertEquals(400L, result.vaporizedUnits());
        assertEquals(WaterThermodynamics.BOILING_POINT_K, cell.temperatureK(), 1.0E-9);
        assertEquals(WaterThermodynamics.vaporizationJ(400L, DEFAULT), result.latentJ(), 1.0E-3);
        assertEquals(10.0D, result.leftoverJ(), 1.0E-6);
        assertEquals(partial, result.sensibleJ() + result.latentJ() + result.leftoverJ(), 1.0E-6);
        WaterCell.HeatResult done = cell.applyHeat(WaterThermodynamics.vaporizationJ(600L, DEFAULT)
                + WaterThermodynamics.vaporizationJ(1L, DEFAULT), DEFAULT);
        assertEquals(0L, cell.liquidUnits());
        // 总水量只有 1000u；额外的 1u 潜热能量在液相耗尽后用于升高气相温度，不能凭空多出 1u 质量。
        assertEquals(1000L, cell.gasUnits());
        assertEquals(Phase.GAS, done.phase());
        assertEquals(Phase.GAS, cell.phase());
        assertEquals(600L, done.vaporizedUnits());
        assertTrue(cell.temperatureK() > WaterThermodynamics.BOILING_POINT_K, "gas should heat after boiling");
        assertEquals(done.inputJ(), done.sensibleJ() + done.latentJ() + done.leftoverJ(), 1.0E-3);
    }

    @Test
    void condensationReleasesLatentHeatAndReturnsToLiquid() {
        WaterCell cell = WaterCell.gas(400L, WaterThermodynamics.BOILING_POINT_K, 1.0D);
        WaterCell.HeatResult partial = cell.applyHeat(-WaterThermodynamics.vaporizationJ(100L, DEFAULT), DEFAULT);
        assertEquals(300L, cell.gasUnits());
        assertEquals(100L, cell.liquidUnits());
        assertEquals(100L, partial.condensedUnits());
        assertEquals(-WaterThermodynamics.vaporizationJ(100L, DEFAULT), partial.latentJ(), 1.0E-3);
        assertEquals(WaterThermodynamics.BOILING_POINT_K, cell.temperatureK(), 1.0E-9);
        // 冷却量 = 300u 冷凝潜热 + 全部 400u 从沸点降到 360K 的显热（sensibleHeatJ 的 from→to 为负降温方向）。
        WaterCell.HeatResult all = cell.applyHeat(-WaterThermodynamics.vaporizationJ(300L, DEFAULT)
                + WaterThermodynamics.sensibleHeatJ(400L, WaterThermodynamics.BOILING_POINT_K, 360.0D, DEFAULT), DEFAULT);
        assertEquals(0L, cell.gasUnits());
        assertEquals(400L, cell.liquidUnits());
        assertEquals(Phase.LIQUID, all.phase());
        assertEquals(360.0D, cell.temperatureK(), 1.0E-9);
        assertEquals(all.inputJ(), all.sensibleJ() + all.latentJ() + all.leftoverJ(), 1.0E-3);
    }

    @Test
    void freezingPlateauHoldsTemperatureUntilFusionHeatIsSettled() {
        WaterCell cell = WaterCell.liquid(1000L, WaterThermodynamics.FREEZING_POINT_K);
        WaterCell.HeatResult partial = cell.applyHeat(-WaterThermodynamics.fusionJ(400L, DEFAULT), DEFAULT);
        assertEquals(600L, cell.liquidUnits());
        assertEquals(400L, cell.solidUnits());
        assertEquals(400L, partial.frozenUnits());
        assertEquals(-WaterThermodynamics.fusionJ(400L, DEFAULT), partial.latentJ(), 1.0E-3);
        assertEquals(WaterThermodynamics.FREEZING_POINT_K, cell.temperatureK(), 1.0E-9);
        WaterCell.HeatResult all = cell.applyHeat(-WaterThermodynamics.fusionJ(600L, DEFAULT) - 1000.0D, DEFAULT);
        assertEquals(0L, cell.liquidUnits());
        assertEquals(1000L, cell.solidUnits());
        assertEquals(Phase.SOLID, all.phase());
        assertTrue(cell.temperatureK() < WaterThermodynamics.FREEZING_POINT_K);
        WaterCell solid = WaterCell.solid(1000L, WaterThermodynamics.FREEZING_POINT_K, 1.0D);
        WaterCell.HeatResult melt = solid.applyHeat(WaterThermodynamics.fusionJ(300L, DEFAULT), DEFAULT);
        assertEquals(700L, solid.solidUnits());
        assertEquals(300L, solid.liquidUnits());
        assertEquals(300L, melt.meltedUnits());
        assertEquals(WaterThermodynamics.fusionJ(300L, DEFAULT), melt.latentJ(), 1.0E-3);
    }

    @Test
    void wholeWaterCellVaporizationMatchesEnegrySpecification() {
        WaterCell cell = WaterCell.liquid(216_000L, WaterThermodynamics.BOILING_POINT_K);
        double latent = WaterThermodynamics.vaporizationJ(216_000L, LEGACY);
        WaterCell.HeatResult result = cell.applyHeat(latent, LEGACY);
        assertEquals(0L, cell.liquidUnits());
        assertEquals(216_000L, cell.gasUnits());
        assertEquals(216_000L, result.vaporizedUnits());
        assertEquals(Phase.GAS, result.phase());
        assertEquals(latent, result.latentJ(), 1.0E-3);
        assertEquals(latent, result.sensibleJ() + result.latentJ() + result.leftoverJ(), 1.0E-3);
        assertTrue(Math.abs(latent - 2.26E9D) / 2.26E9D < 0.05D);
    }

    @Test
    void zeroHeatIsIdentityAndInvalidStatesAreRejected() {
        WaterCell cell = WaterCell.liquid(500L, 300.0D);
        WaterCell.HeatResult result = cell.applyHeat(0.0D, DEFAULT);
        assertEquals(300.0D, cell.temperatureK(), 0.0D);
        assertEquals(500L, cell.liquidUnits());
        assertEquals(0.0D, result.inputJ(), 0.0D);
        assertThrows(IllegalArgumentException.class, () -> WaterCell.liquid(0L, 300.0D));
        assertThrows(IllegalArgumentException.class, () -> WaterCell.liquid(1L, 0.0D));
        assertThrows(IllegalArgumentException.class, () -> WaterCell.gas(1L, 300.0D, 0.0D));
        assertThrows(IllegalArgumentException.class, () -> cell.applyHeat(Double.NaN, DEFAULT));
        assertThrows(NullPointerException.class, () -> cell.applyHeat(1.0D, null));
        assertEquals(300.0D, WaterCell.liquid(10L, 300.0D).temperatureK(), 0.0D);
    }
}