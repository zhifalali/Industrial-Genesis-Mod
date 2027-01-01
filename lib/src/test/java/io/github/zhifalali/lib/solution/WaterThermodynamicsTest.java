package io.github.zhifalali.lib.solution;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.data.Phase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaterThermodynamicsTest {

    private static final UnitScale DEFAULT = UnitScale.ofBase(20, 1); // 8000 u, 523.8 J/uK, 282.42 kJ/u
    private static final UnitScale LEGACY = UnitScale.ofBase(60, 1); // 216000 u, 19.4 J/uK, 10.46 kJ/u

    @Test
    void boilingPointFollowsClausiusClapeyron() {
        assertEquals(373.15D, WaterThermodynamics.boilingTemperatureK(1.0D), 1.0E-9);
        double twoAtm = WaterThermodynamics.boilingTemperatureK(2.0D);
        assertTrue(Math.abs(twoAtm - 393.0D) < 1.5D, "2 atm boiling " + twoAtm);
        double halfAtm = WaterThermodynamics.boilingTemperatureK(0.5D);
        assertTrue(halfAtm < 373.15D && halfAtm > 340.0D, "0.5 atm boiling " + halfAtm);
        assertTrue(WaterThermodynamics.boilingTemperatureK(3.0D) > twoAtm);
        assertThrows(IllegalArgumentException.class, () -> WaterThermodynamics.boilingTemperatureK(0.0D));
        assertThrows(IllegalArgumentException.class, () -> WaterThermodynamics.boilingTemperatureK(-1.0D));
        assertThrows(IllegalArgumentException.class, () -> WaterThermodynamics.boilingTemperatureK(Double.NaN));
    }

    @Test
    void referenceCellMatchesSpecHeatAndVaporizationEnergies() {
        // 216,000 u 水 20->100°C 约 334 MJ（±5%）
        double sensible = WaterThermodynamics.sensibleHeatJ(216_000L, 293.15D, 373.15D, LEGACY);
        assertEquals(335_232_000.0D, sensible, 1.0E-3);
        assertTrue(Math.abs(sensible - 334.0E6D) / 334.0E6D < 0.05D);
        // 整格气化约 2.26 GJ（±5%）
        double vapor = WaterThermodynamics.vaporizationJ(216_000L, LEGACY);
        assertEquals(2_259_360_000.0D, vapor, 1.0E-3);
        assertTrue(Math.abs(vapor - 2.26E9D) / 2.26E9D < 0.05D);
        // 1 u 水汽化 10.46 kJ（参考 B=60,S=1）
        assertEquals(10_460.0D, WaterThermodynamics.vaporizationJ(1L, LEGACY), 1.0E-9);
        // 默认 B=20,S=1 的量纲派生值
        assertEquals(523.8D, DEFAULT.waterHeatCapacityJPerUK(), 1.0E-9);
        assertEquals(282_420.0D, WaterThermodynamics.vaporizationJ(1L, DEFAULT), 1.0E-9);
        assertEquals(41_850.0D, WaterThermodynamics.fusionJ(1L, DEFAULT), 1.0E-9);
    }

    @Test
    void vaporizationIsCappedAtTenPercentPerTickAndByHeat() {
        assertEquals(21_600L, WaterThermodynamics.maxVaporizationUnitsPerTick(216_000L));
        assertEquals(800L, WaterThermodynamics.maxVaporizationUnitsPerTick(8_000L));
        assertEquals(21_600L, WaterThermodynamics.vaporizationUnitsPerTick(216_000L, 1.0E15D, DEFAULT));
        assertEquals(100L, WaterThermodynamics.vaporizationUnitsPerTick(216_000L,
                WaterThermodynamics.vaporizationJ(100L, DEFAULT), DEFAULT));
        assertEquals(0L, WaterThermodynamics.vaporizationUnitsPerTick(216_000L, 0.0D, DEFAULT));
        assertEquals(1L, WaterThermodynamics.unitsForLatentHeat(10_460.0D, LEGACY));
        assertEquals(0L, WaterThermodynamics.unitsForLatentHeat(10_459.0D, LEGACY));
        assertEquals(0L, WaterThermodynamics.unitsForLatentHeat(-1.0D, LEGACY));
        assertThrows(IllegalArgumentException.class, () -> WaterThermodynamics.maxVaporizationUnitsPerTick(-1L));
    }

    @Test
    void phaseAtHonorsBoilingPointAndFreezeHoldTicks() {
        assertEquals(Phase.GAS, WaterThermodynamics.phaseAt(373.15D, 1.0D, 0, 20));
        assertEquals(Phase.LIQUID, WaterThermodynamics.phaseAt(372.99D, 1.0D, 0, 20));
        assertEquals(Phase.LIQUID, WaterThermodynamics.phaseAt(273.14D, 1.0D, 19, 20));
        assertEquals(Phase.SOLID, WaterThermodynamics.phaseAt(273.14D, 1.0D, 20, 20));
        assertEquals(Phase.SOLID, WaterThermodynamics.phaseAt(250.0D, 1.0D, 100, 20));
        assertEquals(Phase.GAS, WaterThermodynamics.phaseAt(400.0D, 1.0D, 0, 20));
        assertThrows(IllegalArgumentException.class, () -> WaterThermodynamics.phaseAt(300.0D, 1.0D, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> WaterThermodynamics.heatCapacityJPerK(-1L, DEFAULT));
        assertThrows(NullPointerException.class, () -> WaterThermodynamics.heatCapacityJPerK(1L, null));
    }
}