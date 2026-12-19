package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.core.UnitScale;

/**
 * R15/R17 的离散方块/流体体素规格：由 {@link UnitScale} 派生——边长 L = B·S px、
 * 高 L = B·S 级（1 级 = 1 px）；每 10 级（10 px）一档 ±3% 明度；贴图只用一张 30×30
 * 灰度基础图（R5、§1 ≤32×32），档位明度在网格 quad 的顶点色里实现，任意 B/S 都准确。
 */
public final class IGVoxel {

    /** 每档覆盖的级数（px）。 */
    public static final int LEVELS_PER_BAND = 10;
    public static final double BAND_BRIGHTNESS = 0.03;

    /** 单张基础贴图边长：任务书 R5 的 30×30 灰度基础贴图，且满足 §1 全部贴图 ≤32×32。 */
    public static final int BASE_TEXTURE_PX = 30;
    public static final int TOP_TEXTURE_PX = BASE_TEXTURE_PX;
    public static final int SIDE_TEXTURE_PX = BASE_TEXTURE_PX;
    public static final String BASE_TEXTURE = "zhifalali_lib:textures/fluid/ig_voxel.png";
    /** 资源位置（不含 textures/ 前缀与 .png，供 IClientFluidTypeExtensions 使用）。 */
    public static final String BASE_TEXTURE_ID = "zhifalali_lib:fluid/ig_voxel";

    private IGVoxel() {
    }

    /** 顶面边长（px）= L = B·S。 */
    public static int topSizePx(UnitScale scale) {
        return Math.toIntExact(scale.sideLength());
    }

    /** 侧面宽（px）= L = B·S。 */
    public static int sideWidthPx(UnitScale scale) {
        return Math.toIntExact(scale.sideLength());
    }

    /** 侧面高（px）= 液面总级数 = B·S。 */
    public static int sideHeightPx(UnitScale scale) {
        return Math.toIntExact(scale.levels());
    }

    /** 明度档数 = ceil(B·S / 10)：B=10→1、B=20→2、B=60→6。 */
    public static int bandCount(UnitScale scale) {
        return Math.toIntExact((scale.levels() + LEVELS_PER_BAND - 1) / LEVELS_PER_BAND);
    }

    /** 像素高度 y（0..L-1）所属明度档。 */
    public static int bandForHeight(int y) {
        if (y < 0) {
            throw new IllegalArgumentException("height px must be >= 0, got " + y);
        }
        return y / LEVELS_PER_BAND;
    }

    /** 档位明度系数：偶数档 +3%，奇数档 -3%。 */
    public static double brightness(int band) {
        if (band < 0) {
            throw new IllegalArgumentException("band must be >= 0, got " + band);
        }
        return (band % 2 == 0) ? 1.0 + BAND_BRIGHTNESS : 1.0 - BAND_BRIGHTNESS;
    }

    /** 按系数缩放 RGB（alpha 保留），通道钳位到 0..255。 */
    public static int shade(int argb, double factor) {
        int a = (argb >>> 24) & 0xFF;
        int r = channel((argb >> 16) & 0xFF, factor);
        int g = channel((argb >> 8) & 0xFF, factor);
        int b = channel(argb & 0xFF, factor);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static int bandColor(int argb, int band) {
        return shade(argb, brightness(band));
    }

    private static int channel(int value, double factor) {
        if (Double.isNaN(factor) || factor < 0.0) {
            throw new IllegalArgumentException("invalid brightness factor " + factor);
        }
        return (int) Math.round(Math.max(0.0, Math.min(255.0, value * factor)));
    }
}
