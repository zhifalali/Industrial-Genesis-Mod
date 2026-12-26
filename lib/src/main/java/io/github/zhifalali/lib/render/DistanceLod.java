package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.core.UnitScale;

/**
 * R31 距离 LOD 的显示单位表（纯 Java，可单测）。相机到格中心的欧氏距离（方块）决定
 * 一个显示单位在 x / y / z 三个轴上的边长（单位 u；默认 S=unitScale=1 时 1u = 1px）：
 * <pre>
 *   最大距离(格)   显示单位 (x, y, z) (u)
 *   &lt;= 5          ( 1,  1,  1)   精细段（R31 原 1u 余量 + 液柱 + 界面带）
 *   &lt;= 10         ( 2,  2,  2)
 *   &lt;= 15         ( 5,  5,  5)
 *   &lt;= 25         (10,  5, 10)
 *   &lt;= 35         (10S, 10S, 10S)
 *   &lt;= 45         (20S, 10S, 20S)
 *   &lt;= 60         (20S, 20S, 20S)
 *   &lt;= 80         (40S, 40S, 40S)  超过 80 格保持最粗一档
 * </pre>
 * <p>前四档（&lt;=5/10/15/25 格）是固定的 u 值，不乘 S；只有后四档（&lt;=35/45/60/80 格）按
 * s=unitScale 缩放。S=1 时两种写法数值相同。</p>
 * <p>量化规则“一单位不足显示一单位”：非空流体格先向上取整到显示单位的整数倍；
 * 当某个轴的显示单位大于格边长 L=B·S 时，用该轴 1/2/4 个相邻格合并成一个完整显示单位
 * （门限格内任意一格非空即显示整个单位），不会出现小于一个显示单位的残留几何。</p>
 */
public final class DistanceLod {

    /** 精细段（&lt;= 5 格）：沿用 R31 的整级液柱 + 1u 余量 + 界面带缓存几何。 */
    public static final int BAND_FINE = 0;
    // 显式命名各档，便于测试/日志与分档判断。
    public static final int BAND_2 = 1;
    public static final int BAND_5 = 2;
    public static final int BAND_10_5_10 = 3;
    public static final int BAND_10 = 4;
    public static final int BAND_20_10_20 = 5;
    public static final int BAND_20 = 6;
    public static final int BAND_40 = 7;
    public static final int BAND_COUNT = 8;

    /** 各档最大距离（方块），按 BAND_FINE..BAND_40 升序。 */
    private static final double[] MAX_DISTANCE = {5.0D, 10.0D, 15.0D, 25.0D, 35.0D, 45.0D, 60.0D, 80.0D};
    /** 前四档（0..3）为固定 u 值、不乘 S；后四档（4..7）为乘以 S 的倍数。x / y / z 分开，体现 (20,10,20) 与 (10,5,10) 的纵向先降精度。 */
    private static final int FIXED_UNIT_BANDS = 4;
    private static final int[] UNIT_X = {1, 2, 5, 10, 10, 20, 20, 40};
    private static final int[] UNIT_Y = {1, 2, 5, 5, 10, 10, 20, 40};
    private static final int[] UNIT_Z = {1, 2, 5, 10, 10, 20, 20, 40};

    private DistanceLod() {
    }

    /** 相机到格中心距离平方（方块²）对应的档位（0..7）；NaN/负数按最近档，超过 80 格钳到最粗档。 */
    public static int band(double distanceSq) {
        if (Double.isNaN(distanceSq) || distanceSq <= 0.0D) {
            return BAND_FINE;
        }
        for (int i = 0; i < MAX_DISTANCE.length; i++) {
            double max = MAX_DISTANCE[i];
            if (distanceSq <= max * max) {
                return i;
            }
        }
        return BAND_COUNT - 1;
    }

    /** 档位对应的最大距离（方块）；越界档位按最近档钳位。 */
    public static double maxDistance(int band) {
        return MAX_DISTANCE[clampBand(band)];
    }

    /** 档位总数（8 档：精细 + 7 个粗粒度显示单位档）。 */
    public static int bandCount() {
        return BAND_COUNT;
    }

    /** x 轴显示单位边长（u；恰为 1u 时也等于 1px）。前四档固定，不乘 S。 */
    public static int unitX(UnitScale scale, int band) {
        return scaledUnit(scale, band, UNIT_X);
    }

    /** y 轴显示单位边长（u；垂直量化步长）。前四档固定，不乘 S。 */
    public static int unitY(UnitScale scale, int band) {
        return scaledUnit(scale, band, UNIT_Y);
    }

    /** z 轴显示单位边长（u）。前四档固定，不乘 S。 */
    public static int unitZ(UnitScale scale, int band) {
        return scaledUnit(scale, band, UNIT_Z);
    }

    private static int scaledUnit(UnitScale scale, int band, int[] table) {
        int s = scaleValue(scale);
        int b = checkBand(band);
        return table[b] * (b < FIXED_UNIT_BANDS ? 1 : s);
    }

    /** 是否需要合并相邻格（某轴显示单位 > 格边长 L=B·S）。 */
    public static boolean isGrouped(UnitScale scale, int band) {
        return groupX(scale, band) > 1 || groupY(scale, band) > 1 || groupZ(scale, band) > 1;
    }

    /** x 轴合并格数：显示单位 &lt;= L 时为 1；大于 L 时向上取整为若干格（覆盖至少一个完整显示单位）。 */
    public static int groupX(UnitScale scale, int band) {
        int side = Math.toIntExact(scale.sideLength());
        return groupCount(unitX(scale, band), side);
    }

    public static int groupY(UnitScale scale, int band) {
        int side = Math.toIntExact(scale.sideLength());
        return groupCount(unitY(scale, band), side);
    }

    public static int groupZ(UnitScale scale, int band) {
        int side = Math.toIntExact(scale.sideLength());
        return groupCount(unitZ(scale, band), side);
    }

    private static int groupCount(int unit, int side) {
        if (unit <= side) {
            return 1;
        }
        return (unit + side - 1) / side;
    }

    /** 将非空流体高度（px，1u=1px 轴长）向上取整到显示单位 y 边长的整数倍；至少一个单位。 */
    public static int quantizedHeight(int occupiedHeightPx, int unitY) {
        if (occupiedHeightPx <= 0) {
            return 0;
        }
        if (unitY <= 0) {
            throw new IllegalArgumentException("unitY must be > 0, got " + unitY);
        }
        long layers = ((long) occupiedHeightPx + unitY - 1L) / unitY;
        long height = layers * unitY;
        return (int) Math.min(Integer.MAX_VALUE, height);
    }

    private static int scaleValue(UnitScale scale) {
        if (scale == null) {
            throw new NullPointerException("scale");
        }
        return scale.scale();
    }

    private static int checkBand(int band) {
        if (band < 0 || band >= BAND_COUNT) {
            throw new IllegalArgumentException("band " + band + " out of 0.." + (BAND_COUNT - 1));
        }
        return band;
    }

    private static int clampBand(int band) {
        if (band < 0) {
            return 0;
        }
        return Math.min(band, BAND_COUNT - 1);
    }
}
