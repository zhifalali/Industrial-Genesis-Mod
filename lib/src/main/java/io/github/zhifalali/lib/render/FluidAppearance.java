package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.sim.PhaseCell;

import java.util.Locale;

/** R5 视觉参数：浓度/温度 → 颜色与光照等级（不依赖客户端类，可单测）。 */
public final class FluidAppearance {

    public static final double DEFAULT_TEMPERATURE_K = 300.0;
    public static final double GLOW_START_K = 800.0;
    public static final double GLOW_MID_K = 1500.0;
    public static final double GLOW_HIGH_K = 2000.0;
    public static final double INTERFACE_THRESHOLD = 0.01;

    /** 浓度对饱和度/明度的最大作用权重。 */
    public static final double CONCENTRATION_STRENGTH = 0.85;
    /** 高温发光色对基色的最大混合权重。 */
    public static final double MAX_GLOW_WEIGHT = 0.55;

    private static final int WATER_BASE = 0xFF2F5FD0;
    private static final int GLOW_800 = 0xFF8B1A0A; // 暗红
    private static final int GLOW_1500 = 0xFFFFD8A8; // 橙白
    private static final int GLOW_2000 = 0xFFFFFF66; // 亮黄

    private FluidAppearance() {
    }

    /** 溶剂基色（ARGB）。未知溶剂退回中性灰蓝。 */
    public static int baseColor(String solventId) {
        String id = solventId == null ? "" : solventId.toLowerCase(Locale.ROOT);
        return switch (id) {
            case "water" -> WATER_BASE;
            case "heavy_water", "d2o" -> 0xFF3A6FD8;
            case "brine" -> 0xFF2F7F9F;
            case "steam", "air", "gas" -> 0xFFC8D2DC;
            case "molten_iron", "iron", "molten_metal" -> 0xFFFF7A1F;
            case "lava" -> 0xFFFF5A00;
            case "crude_oil", "oil" -> 0xFF2A2A2E;
            case "acid" -> 0xFF8FBF2F;
            default -> 0xFF7F8FA8;
        };
    }

    /** 格内平均浓度 c = Σ溶质 / 总量；空液返回 0。 */
    public static double concentration(FluidCell cell) {
        if (cell == null || cell.amount() <= 0) {
            return 0.0;
        }
        return (double) cell.soluteTotal() / (double) cell.amount();
    }

    public static double concentration(PhaseCell cell) {
        return cell == null ? 0.0 : concentration(cell.liquid());
    }

    /**
     * 按浓度与温度着色：浓度升高 → 提亮 + 降饱和（变浅）；温度升高 → 向发光色混合。
     * 返回 ARGB（alpha 沿用基色）。
     */
    public static int tint(int baseArgb, double c, double temperatureK) {
        double cc = clamp01(c);
        // HSB 转换全部用原始局部变量完成，避免每格每帧分配 double[]（R31 热路径零分配）。
        double rd = ((baseArgb >> 16) & 0xFF) / 255.0;
        double gd = ((baseArgb >> 8) & 0xFF) / 255.0;
        double bd = (baseArgb & 0xFF) / 255.0;
        double max = Math.max(rd, Math.max(gd, bd));
        double min = Math.min(rd, Math.min(gd, bd));
        double d = max - min;
        double h = 0.0;
        if (d > 1e-12) {
            if (max == rd) {
                h = ((gd - bd) / d) % 6.0;
            } else if (max == gd) {
                h = ((bd - rd) / d) + 2.0;
            } else {
                h = ((rd - gd) / d) + 4.0;
            }
            h /= 6.0;
            if (h < 0.0) {
                h += 1.0;
            }
        }
        double s0 = max <= 1e-12 ? 0.0 : d / max;
        double s = s0 * (1.0 - CONCENTRATION_STRENGTH * cc);
        double v = max + (1.0 - max) * CONCENTRATION_STRENGTH * cc;
        int rgb = hsbToRgb(h, clamp01(s), clamp01(v)) & 0x00FFFFFF;
        double w = hotWeight(temperatureK);
        if (w > 0.0) {
            int glow = glowColor(temperatureK) & 0x00FFFFFF;
            int r = lerpRgb((rgb >> 16) & 0xFF, (glow >> 16) & 0xFF, w);
            int g = lerpRgb((rgb >> 8) & 0xFF, (glow >> 8) & 0xFF, w);
            int b = lerpRgb(rgb & 0xFF, glow & 0xFF, w);
            rgb = (r << 16) | (g << 8) | b;
        }
        int alpha = (baseArgb >>> 24) & 0xFF;
        return (alpha << 24) | rgb;
    }

    /** 替换 ARGB 的 alpha 通道（R/G/B 保留）。 */
    public static int withAlpha(int argb, int alpha) {
        return (argb & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    /** 高温色混合权重：<800K 为 0，800–2000K 线性升到 {@link #MAX_GLOW_WEIGHT}，之后保持。 */
    public static double hotWeight(double temperatureK) {
        if (temperatureK <= GLOW_START_K) {
            return 0.0;
        }
        if (temperatureK >= GLOW_HIGH_K) {
            return MAX_GLOW_WEIGHT;
        }
        return (temperatureK - GLOW_START_K) / (GLOW_HIGH_K - GLOW_START_K) * MAX_GLOW_WEIGHT;
    }

    /** 温度发光色：800K 暗红 → 1500K 橙白 → 2000K 亮黄；区间内线性插值。 */
    public static int glowColor(double temperatureK) {
        if (temperatureK <= GLOW_START_K) {
            return GLOW_800;
        }
        if (temperatureK < GLOW_MID_K) {
            return lerpArgb(GLOW_800, GLOW_1500, (temperatureK - GLOW_START_K) / (GLOW_MID_K - GLOW_START_K));
        }
        if (temperatureK < GLOW_HIGH_K) {
            return lerpArgb(GLOW_1500, GLOW_2000, (temperatureK - GLOW_MID_K) / (GLOW_HIGH_K - GLOW_MID_K));
        }
        return GLOW_2000;
    }

    /** 温度 → 光照等级 0–15：<800K 不发光；800K≈4，1500K≈9，≥2000K=15。 */
    public static int lightLevel(double temperatureK) {
        if (temperatureK < GLOW_START_K) {
            return 0;
        }
        if (temperatureK >= GLOW_HIGH_K) {
            return 15;
        }
        if (temperatureK < GLOW_MID_K) {
            return (int) Math.round(4.0 + (temperatureK - GLOW_START_K) / (GLOW_MID_K - GLOW_START_K) * 5.0);
        }
        return (int) Math.round(9.0 + (temperatureK - GLOW_MID_K) / (GLOW_HIGH_K - GLOW_MID_K) * 6.0);
    }

    private static int lerpRgb(int a, int b, double t) {
        double value = a + (b - a) * clamp01(t);
        return (int) Math.round(Math.max(0.0, Math.min(255.0, value)));
    }

    private static int lerpArgb(int from, int to, double t) {
        double tt = clamp01(t);
        int a = lerpRgb((from >>> 24) & 0xFF, (to >>> 24) & 0xFF, tt);
        int r = lerpRgb((from >> 16) & 0xFF, (to >> 16) & 0xFF, tt);
        int g = lerpRgb((from >> 8) & 0xFF, (to >> 8) & 0xFF, tt);
        int b = lerpRgb(from & 0xFF, to & 0xFF, tt);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static double clamp01(double value) {
        if (Double.isNaN(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static int hsbToRgb(double h, double s, double v) {
        double hue = ((h % 1.0) + 1.0) % 1.0 * 6.0;
        int sector = (int) Math.floor(hue);
        double f = hue - sector;
        double p = v * (1.0 - s);
        double q = v * (1.0 - s * f);
        double t = v * (1.0 - s * (1.0 - f));
        double r;
        double g;
        double b;
        switch (sector % 6) {
            case 0 -> { r = v; g = t; b = p; }
            case 1 -> { r = q; g = v; b = p; }
            case 2 -> { r = p; g = v; b = t; }
            case 3 -> { r = p; g = q; b = v; }
            case 4 -> { r = t; g = p; b = v; }
            default -> { r = v; g = p; b = q; }
        }
        int ri = (int) Math.round(Math.max(0.0, Math.min(255.0, r * 255.0)));
        int gi = (int) Math.round(Math.max(0.0, Math.min(255.0, g * 255.0)));
        int bi = (int) Math.round(Math.max(0.0, Math.min(255.0, b * 255.0)));
        return (ri << 16) | (gi << 8) | bi;
    }
}
