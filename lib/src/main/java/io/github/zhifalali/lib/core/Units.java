package io.github.zhifalali.lib.core;

/**
 * 体积单位与换算（任务书 §2 / R0 / R1）。
 *
 * <p>1 整格 = 54,000 u；1 u = 1 px³（30×30×60）；渲染 60 级、1 级 = 900 u；
 * Forge 对接 1 mB = 54 u，余数逐格记账。全部为整数，不用浮点。</p>
 */
public final class Units {

    /** 整格容量。 */
    public static final int CELL_CAPACITY = 54_000;

    /** 1 mB 对应的 u 数（54,000 / 1,000）。 */
    public static final int MB_TO_U = 54;

    /** 一格渲染级数。 */
    public static final int RENDER_LEVELS = 60;

    /** 一级水位对应的 u 数（1 px）。 */
    public static final int U_PER_LEVEL = 900;

    /** 低于此值视为排空（附录 B：u < 1,080）。 */
    public static final int DRAIN_THRESHOLD = 1_080;

    /** 摄氏度 → 开尔文。数据文件（JSON）一律写 °C，引擎内部一律用 K。 */
    public static double celsiusToKelvin(double celsius) {
        return celsius + 273.15;
    }

    /** 开尔文 → 摄氏度（展示、回写数据文件时用）。 */
    public static double kelvinToCelsius(double kelvin) {
        return kelvin - 273.15;
    }
    private Units() {
    }

    /** 钳位到 [0, CELL_CAPACITY]。 */
    public static int clamp(int u) {
        return u < 0 ? 0 : Math.min(u, CELL_CAPACITY);
    }

    /** 水位级数（向下取整，不插值）。 */
    public static int level(int u) {
        return clamp(u) / U_PER_LEVEL;
    }

    /** 渲染高度（0..1），整级离散。 */
    public static float renderHeight(int u) {
        return level(u) / (float) RENDER_LEVELS;
    }

    public static int mbToU(int mb) {
        return mb * MB_TO_U;
    }

    public static int uToMb(int u) {
        return u / MB_TO_U;
    }

    /** 是否可视为已排空。 */
    public static boolean drained(int u) {
        return u < DRAIN_THRESHOLD;
    }
}