package io.github.zhifalali.lib.core;

/**
 * 默认量纲（B=20、S=1）的便捷入口（任务书 §2 / R0 / R1 / §17）。
 *
 * <p>1 整格 = 8,000 u；1 u = 1 px³（20×20×20）；渲染 20 级、1 级 = 400 u；
 * Forge 对接 1 mB = 8 u，余数逐格记账。全部为整数，不用浮点。</p>
 *
 * <p>这些常量只代表默认量纲（B=20、S=1）；可配置量纲的调用方应改用 {@link UnitScale}，
 * 不应把这里的默认值复制到别处。</p>
 */
public final class Units {

    /** 整格容量。 */
    public static final int CELL_CAPACITY = Math.toIntExact(UnitScale.DEFAULT.cellCapacity());

    /** 1 mB 对应的 u 数（默认 8,000 / 1,000 = 8）。 */
    public static final int MB_TO_U = Math.toIntExact(UnitScale.DEFAULT.uPerMb());

    /** 一格渲染级数。 */
    public static final int RENDER_LEVELS = Math.toIntExact(UnitScale.DEFAULT.levels());

    /** 一级水位对应的 u 数（1 px）。 */
    public static final int U_PER_LEVEL = Math.toIntExact(UnitScale.DEFAULT.uPerLevel());

    /** 低于此值视为排空（容量 2%；默认 u < 160，B=60 时为 4,320）。 */
    public static final int DRAIN_THRESHOLD = Math.toIntExact(UnitScale.DEFAULT.drainThreshold());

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
        return (int) UnitScale.DEFAULT.clamp(u);
    }

    /** 水位级数（向下取整，不插值）。 */
    public static int level(int u) {
        return Math.toIntExact(UnitScale.DEFAULT.level(u));
    }

    /** 渲染高度（0..1），整级离散。 */
    public static float renderHeight(int u) {
        return UnitScale.DEFAULT.renderHeight(u);
    }

    public static int mbToU(int mb) {
        return Math.toIntExact(UnitScale.DEFAULT.mbToU(mb));
    }

    public static int uToMb(int u) {
        return Math.toIntExact(UnitScale.DEFAULT.uToMb(u));
    }

    /** 是否可视为已排空。 */
    public static boolean drained(int u) {
        return UnitScale.DEFAULT.drained(u);
    }
}