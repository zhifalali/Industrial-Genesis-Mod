package io.github.zhifalali.lib.render;

/**
 * R15/R17 的 60 级方块/流体体素规格：令 S=unitScale，边长 L=60·S px（S=1 时 60×60×60 px，
 * 截面 L×L、高 L）；每 10 级（10 px）一档 ±3% 明度；贴图只用一张 30×30 灰度基础图（R5、§1 ≤32×32），
 * 档位明度在网格 quad 的顶点色里实现，任意 S 都准确。
 */
public final class IGVoxel {

    public static final int BASE_SIDE_PX = 60;
    public static final int BASE_HEIGHT_PX = 60;
    public static final int LEVELS_PER_BAND = 10;
    public static final double BAND_BRIGHTNESS = 0.03;
    /** 每级 1 px，60 级 = 60 px 高；每 10 级 = 10 px 一档。 */
    public static final int BANDS_PER_BASE_HEIGHT = BASE_HEIGHT_PX / LEVELS_PER_BAND;

    /** 单张基础贴图边长：任务书 R5 的 30×30 灰度基础贴图，且满足 §1 全部贴图 ≤32×32。 */
    public static final int BASE_TEXTURE_PX = 30;
    public static final int TOP_TEXTURE_PX = BASE_TEXTURE_PX;
    public static final int SIDE_TEXTURE_PX = BASE_TEXTURE_PX;
    public static final String BASE_TEXTURE = "zhifalali_lib:textures/fluid/ig_voxel.png";
    /** 资源位置（不含 textures/ 前缀与 .png，供 IClientFluidTypeExtensions 使用）。 */
    public static final String BASE_TEXTURE_ID = "zhifalali_lib:fluid/ig_voxel";

    private IGVoxel() {
    }

    public static int topSizePx(int scale) {
        requireScale(scale);
        return BASE_SIDE_PX * scale;
    }

    public static int sideWidthPx(int scale) {
        requireScale(scale);
        return BASE_SIDE_PX * scale;
    }

    public static int sideHeightPx(int scale) {
        requireScale(scale);
        return BASE_HEIGHT_PX * scale;
    }

    /** 明度档数 = 60S / 10 = 6S。 */
    public static int bandCount(int scale) {
        requireScale(scale);
        return BANDS_PER_BASE_HEIGHT * scale;
    }

    /** 像素高度 y（0..60S-1）所属明度档。 */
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

    private static void requireScale(int scale) {
        if (scale < 1) {
            throw new IllegalArgumentException("scale must be >= 1, got " + scale);
        }
    }
}
