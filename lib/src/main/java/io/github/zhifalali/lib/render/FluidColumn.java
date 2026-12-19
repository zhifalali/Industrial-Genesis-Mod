package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.GreedyMesher.Quad;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * R15/R17 的 60 级液柱网格：截面 60S×60S px（与方块顶面一致），高 60S px，
 * y&lt;level 填充；每 10 px 一档（material=档号），底面贴地隐藏，顶面仅在液面输出一张 quad。
 */
public final class FluidColumn {

    private FluidColumn() {
    }

    /** 按整数级高度（0..60S）生成液柱网格；level=0 返回空列表。 */
    public static List<Quad> mesh(UnitScale scale, int level) {
        Objects.requireNonNull(scale, "scale");
        int levels = Math.toIntExact(scale.levels());
        if (level < 0 || level > levels) {
            throw new IllegalArgumentException("level must be 0.." + levels + ", got " + level);
        }
        if (level == 0) {
            return List.of();
        }
        int width = IGVoxel.topSizePx(scale.scale());
        int bandHeight = IGVoxel.LEVELS_PER_BAND;
        int bands = (level + bandHeight - 1) / bandHeight;
        List<Quad> out = new ArrayList<>(bands * 4 + 1);
        for (int band = 0; band < bands; band++) {
            int y0 = band * bandHeight;
            int y1 = Math.min(level, y0 + bandHeight);
            int h = y1 - y0;
            // 西(-X)/东(+X)：axis=0，u=y、v=z
            out.add(new Quad(0, -1, 0, y0, 0, h, width, band));
            out.add(new Quad(0, 1, width, y0, 0, h, width, band));
            // 北(-Z)/南(+Z)：axis=2，u=x、v=y
            out.add(new Quad(2, -1, 0, 0, y0, width, h, band));
            out.add(new Quad(2, 1, width, 0, y0, width, h, band));
        }
        out.add(new Quad(1, 1, level, 0, 0, width, width, IGVoxel.bandForHeight(level - 1)));
        return List.copyOf(out);
    }

    /** 按 u 自动取整级（floor(u / uPerLevel)，钳位）后生成网格。 */
    public static List<Quad> meshForAmount(UnitScale scale, long units) {
        Objects.requireNonNull(scale, "scale");
        return mesh(scale, Math.toIntExact(scale.level(units)));
    }

    /** 视觉高度（px）= 整数级数，1 级 = 1 px。 */
    public static int heightPx(UnitScale scale, long units) {
        Objects.requireNonNull(scale, "scale");
        return Math.toIntExact(scale.level(units));
    }
}
