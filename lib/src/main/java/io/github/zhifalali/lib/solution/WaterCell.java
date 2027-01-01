package io.github.zhifalali.lib.solution;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.data.Phase;

import java.util.Objects;

/**
 * R4.1 单格水的温度/三相/潜热账本（纯 Java）。
 *
 * <p>同一格可同时存在固/液/气三相的 u 数；温度在冰点/沸点处遇到相变时停在平台，
 * 直到该平台的潜热（熔化/气化）结算完。加热与冷却完全对称：冷凝聚热、凝固放热都
 * 计入 {@link HeatResult#latentJ()}（负值表示潜热释放回流）。</p>
 */
public final class WaterCell {

    private long solidUnits;
    private long liquidUnits;
    private long gasUnits;
    private double temperatureK;
    private final double pressureAtm;

    private WaterCell(long solidUnits, long liquidUnits, long gasUnits, double temperatureK, double pressureAtm) {
        if (solidUnits < 0 || liquidUnits < 0 || gasUnits < 0) {
            throw new IllegalArgumentException("phase units must be >= 0");
        }
        long total = Math.addExact(Math.addExact(solidUnits, liquidUnits), gasUnits);
        if (total <= 0) {
            throw new IllegalArgumentException("water cell must contain at least 1 u");
        }
        if (!Double.isFinite(temperatureK) || temperatureK <= 0.0D) {
            throw new IllegalArgumentException("temperatureK must be finite and > 0, got " + temperatureK);
        }
        WaterThermodynamics.boilingTemperatureK(pressureAtm);
        this.solidUnits = solidUnits;
        this.liquidUnits = liquidUnits;
        this.gasUnits = gasUnits;
        this.temperatureK = temperatureK;
        this.pressureAtm = pressureAtm;
    }

    public static WaterCell liquid(long units, double temperatureK, double pressureAtm) {
        return new WaterCell(0L, units, 0L, temperatureK, pressureAtm);
    }

    public static WaterCell liquid(long units, double temperatureK) {
        return liquid(units, temperatureK, WaterThermodynamics.DEFAULT_PRESSURE_ATM);
    }

    public static WaterCell gas(long units, double temperatureK, double pressureAtm) {
        return new WaterCell(0L, 0L, units, temperatureK, pressureAtm);
    }

    public static WaterCell solid(long units, double temperatureK, double pressureAtm) {
        return new WaterCell(units, 0L, 0L, temperatureK, pressureAtm);
    }

    public long solidUnits() {
        return solidUnits;
    }

    public long liquidUnits() {
        return liquidUnits;
    }

    public long gasUnits() {
        return gasUnits;
    }

    public long totalUnits() {
        return solidUnits + liquidUnits + gasUnits;
    }

    public double temperatureK() {
        return temperatureK;
    }

    public double pressureAtm() {
        return pressureAtm;
    }

    /** 主相：有液相即 LIQUID，否则有固相 SOLID，否则 GAS。 */
    public Phase phase() {
        if (liquidUnits > 0) {
            return Phase.LIQUID;
        }
        if (solidUnits > 0) {
            return Phase.SOLID;
        }
        return Phase.GAS;
    }

    /** 一次加热/冷却的能量拆分；恒有 inputJ = sensibleJ + latentJ + leftoverJ。 */
    public record HeatResult(double inputJ, double sensibleJ, double latentJ, long vaporizedUnits,
                             long condensedUnits, long meltedUnits, long frozenUnits,
                             double leftoverJ, double temperatureK, Phase phase) {
    }

    /**
     * 施加净能量（J，正加热/负冷却）。显热改变温度；到 0°C/沸点平台后，剩余能量用于
     * 熔化/凝固或气化/冷凝，温度在相应相完全转化前保持不变。
     */
    public HeatResult applyHeat(double energyJ, UnitScale scale) {
        Objects.requireNonNull(scale, "scale");
        if (!Double.isFinite(energyJ)) {
            throw new IllegalArgumentException("energyJ must be finite, got " + energyJ);
        }
        if (energyJ == 0.0D) {
            return new HeatResult(0.0D, 0.0D, 0.0D, 0L, 0L, 0L, 0L, 0.0D, temperatureK, phase());
        }
        double cp = scale.waterHeatCapacityJPerUK();
        double vapCost = scale.waterVaporizationKjPerU() * 1000.0D;
        double fusCost = scale.waterFusionKjPerU() * 1000.0D;
        if (cp <= 0.0D || vapCost <= 0.0D || fusCost <= 0.0D) {
            throw new IllegalStateException("water thermal constants must be > 0");
        }
        if (energyJ > 0.0D) {
            return heatUp(energyJ, cp, vapCost, fusCost);
        }
        return coolDown(energyJ, cp, vapCost, fusCost);
    }

    private HeatResult heatUp(double energyJ, double cp, double vapCost, double fusCost) {
        double remaining = energyJ;
        double sensible = 0.0D;
        double latent = 0.0D;
        long vaporized = 0L;
        long melted = 0L;
        if (solidUnits > 0L) {
            if (temperatureK < WaterThermodynamics.FREEZING_POINT_K) {
                double need = solidUnits * cp * (WaterThermodynamics.FREEZING_POINT_K - temperatureK);
                if (remaining < need) {
                    temperatureK += remaining / (solidUnits * cp);
                    return result(energyJ, sensible + remaining, latent, vaporized, 0L, melted, 0L, 0.0D);
                }
                remaining -= need;
                sensible += need;
                temperatureK = WaterThermodynamics.FREEZING_POINT_K;
            }
            long m = wholeUnits(remaining, fusCost, solidUnits);
            if (m > 0L) {
                solidUnits -= m;
                liquidUnits += m;
                double used = m * fusCost;
                remaining -= used;
                latent += used;
                melted += m;
            }
            if (solidUnits > 0L) {
                return result(energyJ, sensible, latent, vaporized, 0L, melted, 0L, remaining);
            }
        }
        if (liquidUnits > 0L) {
            double boilK = WaterThermodynamics.boilingTemperatureK(pressureAtm);
            if (temperatureK < boilK) {
                double need = liquidUnits * cp * (boilK - temperatureK);
                if (remaining < need) {
                    temperatureK += remaining / (liquidUnits * cp);
                    return result(energyJ, sensible + remaining, latent, vaporized, 0L, melted, 0L, 0.0D);
                }
                remaining -= need;
                sensible += need;
                temperatureK = boilK;
            }
            long v = wholeUnits(remaining, vapCost, liquidUnits);
            if (v > 0L) {
                liquidUnits -= v;
                gasUnits += v;
                double used = v * vapCost;
                remaining -= used;
                latent += used;
                vaporized += v;
            }
            if (liquidUnits > 0L) {
                return result(energyJ, sensible, latent, vaporized, 0L, melted, 0L, remaining);
            }
        }
        if (gasUnits > 0L) {
            temperatureK += remaining / (gasUnits * cp);
            sensible += remaining;
            remaining = 0.0D;
        }
        return result(energyJ, sensible, latent, vaporized, 0L, melted, 0L, remaining);
    }

    private HeatResult coolDown(double energyJ, double cp, double vapCost, double fusCost) {
        double remaining = energyJ; // negative
        double sensible = 0.0D;
        double latent = 0.0D;
        long condensed = 0L;
        long frozen = 0L;
        if (gasUnits > 0L) {
            double boilK = WaterThermodynamics.boilingTemperatureK(pressureAtm);
            if (temperatureK > boilK) {
                double need = gasUnits * cp * (temperatureK - boilK);
                if (-remaining < need) {
                    temperatureK += remaining / (gasUnits * cp);
                    return result(energyJ, sensible + remaining, latent, 0L, condensed, 0L, frozen, 0.0D);
                }
                remaining += need;
                sensible -= need;
                temperatureK = boilK;
            }
            long c = wholeUnits(-remaining, vapCost, gasUnits);
            if (c > 0L) {
                gasUnits -= c;
                liquidUnits += c;
                double used = c * vapCost;
                remaining += used;
                latent -= used;
                condensed += c;
            }
            if (gasUnits > 0L) {
                return result(energyJ, sensible, latent, 0L, condensed, 0L, frozen, remaining);
            }
        }
        if (liquidUnits > 0L) {
            if (temperatureK > WaterThermodynamics.FREEZING_POINT_K) {
                double need = liquidUnits * cp * (temperatureK - WaterThermodynamics.FREEZING_POINT_K);
                if (-remaining < need) {
                    temperatureK += remaining / (liquidUnits * cp);
                    return result(energyJ, sensible + remaining, latent, 0L, condensed, 0L, frozen, 0.0D);
                }
                remaining += need;
                sensible -= need;
                temperatureK = WaterThermodynamics.FREEZING_POINT_K;
            }
            long f = wholeUnits(-remaining, fusCost, liquidUnits);
            if (f > 0L) {
                liquidUnits -= f;
                solidUnits += f;
                double used = f * fusCost;
                remaining += used;
                latent -= used;
                frozen += f;
            }
            if (liquidUnits > 0L) {
                return result(energyJ, sensible, latent, 0L, condensed, 0L, frozen, remaining);
            }
        }
        if (solidUnits > 0L) {
            temperatureK += remaining / (solidUnits * cp);
            sensible += remaining;
            remaining = 0.0D;
        }
        return result(energyJ, sensible, latent, 0L, condensed, 0L, frozen, remaining);
    }

    /**
     * 用容差取整把可用能量换算为整 u：浮点整倍数（如 600u·cost + 1u·cost，或 10_460/10_460）
     * 不应因舍入误差少算 1 u。
     */
    private static long wholeUnits(double availableJ, double costPerUnitJ, long cap) {
        if (cap <= 0L || !(availableJ > 0.0D)) {
            return 0L;
        }
        double raw = availableJ / costPerUnitJ;
        double nearest = Math.rint(raw);
        if (Math.abs(raw - nearest) <= 1.0E-9D * Math.max(1.0D, Math.abs(raw))) {
            raw = nearest;
        }
        if (raw <= 0.0D) {
            return 0L;
        }
        if (raw >= (double) cap) {
            return cap;
        }
        long units = (long) Math.floor(raw);
        return Math.max(0L, Math.min(cap, units));
    }

    private HeatResult result(double inputJ, double sensibleJ, double latentJ, long vaporized,
                              long condensed, long melted, long frozen, double leftoverJ) {
        return new HeatResult(inputJ, sensibleJ, latentJ, vaporized, condensed, melted, frozen,
                leftoverJ, temperatureK, phase());
    }

    @Override
    public String toString() {
        return "WaterCell{solid=" + solidUnits + ", liquid=" + liquidUnits + ", gas=" + gasUnits
                + ", T=" + temperatureK + "K, p=" + pressureAtm + "atm}";
    }
}