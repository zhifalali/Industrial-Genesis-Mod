package io.github.zhifalali.lib.solution;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.data.Phase;

/**
 * R4.1 水的物态与热力学换算（全部能量单位为 J）。
 *
 * <p>比热、气化潜热、熔化潜热都由 {@link UnitScale} 的每 u 值派生（默认 B=20,S=1 与参考
 * B=60,S=1 自动得到附录 B 的不同数值）；压强对沸点用 Clausius–Clapeyron 公式
 * {@code 1/T = 1/373.15 - (R/ΔH_vap)·ln(p/atm)}，ΔH_vap=40.65 kJ/mol。</p>
 */
public final class WaterThermodynamics {

    public static final double FREEZING_POINT_K = 273.15D;
    public static final double BOILING_POINT_K = 373.15D;
    public static final double LATENT_HEAT_VAPORIZATION_J_PER_MOL = 40_650.0D;
    public static final double GAS_CONSTANT_J_PER_MOL_K = 8.314D;
    public static final double DEFAULT_TEMPERATURE_K = 300.0D;
    public static final double DEFAULT_PRESSURE_ATM = 1.0D;
    public static final double VAPOR_RATE_FRACTION_PER_TICK = 0.1D;
    public static final int DEFAULT_FREEZE_HOLD_TICKS = 20;

    private WaterThermodynamics() {
    }

    /** 压强 p（atm）下的沸点（K）；p<=0 或超出对数有效范围抛 IAE。 */
    public static double boilingTemperatureK(double pressureAtm) {
        if (!Double.isFinite(pressureAtm) || pressureAtm <= 0.0D) {
            throw new IllegalArgumentException("pressureAtm must be finite and > 0, got " + pressureAtm);
        }
        double inverse = 1.0D / BOILING_POINT_K
                - (GAS_CONSTANT_J_PER_MOL_K / LATENT_HEAT_VAPORIZATION_J_PER_MOL) * Math.log(pressureAtm);
        if (inverse <= 0.0D) {
            throw new IllegalArgumentException("pressure beyond Clausius-Clapeyron range: " + pressureAtm);
        }
        return 1.0D / inverse;
    }

    public static double heatCapacityJPerK(long units, UnitScale scale) {
        requireUnits(units);
        return units * java.util.Objects.requireNonNull(scale, "scale").waterHeatCapacityJPerUK();
    }

    /** 显热 Q = units·cp·(toK-fromK)，fromK>toK 时为负（放热）。 */
    public static double sensibleHeatJ(long units, double fromK, double toK, UnitScale scale) {
        requireUnits(units);
        if (!Double.isFinite(fromK) || !Double.isFinite(toK)) {
            throw new IllegalArgumentException("temperature must be finite");
        }
        return units * java.util.Objects.requireNonNull(scale, "scale").waterHeatCapacityJPerUK() * (toK - fromK);
    }

    public static double vaporizationJ(long units, UnitScale scale) {
        requireUnits(units);
        return units * java.util.Objects.requireNonNull(scale, "scale").waterVaporizationKjPerU() * 1000.0D;
    }

    public static double fusionJ(long units, UnitScale scale) {
        requireUnits(units);
        return units * java.util.Objects.requireNonNull(scale, "scale").waterFusionKjPerU() * 1000.0D;
    }

    /** 给定潜热（J）最多能气化（或冷凝）多少整 u（向下取整）。 */
    public static long unitsForLatentHeat(double heatJ, UnitScale scale) {
        if (heatJ <= 0.0D || !Double.isFinite(heatJ)) {
            return 0L;
        }
        double perU = java.util.Objects.requireNonNull(scale, "scale").waterVaporizationKjPerU() * 1000.0D;
        if (perU <= 0.0D) {
            throw new IllegalStateException("vaporization energy per u must be > 0");
        }
        double raw = heatJ / perU;
        double nearest = Math.rint(raw);
        if (Math.abs(raw - nearest) <= 1.0E-9D * Math.max(1.0D, Math.abs(raw))) {
            raw = nearest;
        }
        if (raw <= 0.0D) {
            return 0L;
        }
        if (raw >= (double) Long.MAX_VALUE) {
            return Long.MAX_VALUE;
        }
        return (long) Math.floor(raw);
    }

    /** 单格每 tick 的气化上限：0.1·u（向下取整）。 */
    public static long maxVaporizationUnitsPerTick(long cellUnits) {
        requireUnits(cellUnits);
        return (long) Math.floor(cellUnits * VAPOR_RATE_FRACTION_PER_TICK);
    }

    /** 受热速率 Q J/tick 与 0.1·u/tick 限速共同约束的气化量（u/tick）。 */
    public static long vaporizationUnitsPerTick(long cellUnits, double heatJPerTick, UnitScale scale) {
        long byRate = maxVaporizationUnitsPerTick(cellUnits);
        long byHeat = unitsForLatentHeat(heatJPerTick, scale);
        return Math.min(byRate, byHeat);
    }

    /**
     * 物态判定：T>=沸点(p) 为 GAS；T<273.15 且连续低于冰点达到 freezeHoldTicks 为 SOLID；
     * 其余为 LIQUID（过冷液体也记为 LIQUID）。
     */
    public static Phase phaseAt(double temperatureK, double pressureAtm, int subZeroTicks, int freezeHoldTicks) {
        if (freezeHoldTicks < 1) {
            throw new IllegalArgumentException("freezeHoldTicks must be >= 1, got " + freezeHoldTicks);
        }
        if (temperatureK >= boilingTemperatureK(pressureAtm)) {
            return Phase.GAS;
        }
        if (temperatureK < FREEZING_POINT_K && subZeroTicks >= freezeHoldTicks) {
            return Phase.SOLID;
        }
        return Phase.LIQUID;
    }

    private static void requireUnits(long units) {
        if (units < 0) {
            throw new IllegalArgumentException("units must be >= 0, got " + units);
        }
    }
}