package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.GreedyMesher.Quad;
import io.github.zhifalali.lib.sim.FluidCell;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** R5 分层界面带：只有相邻浓度差 > 0.01 时在自由侧面画一条窄带（不画满格）。 */
public final class InterfaceBand {

    public static final double CONCENTRATION_DELTA = 0.01;
    /** 界面带厚度（px，即 2 级高度，任意 B/S 均按级计）。 */
    public static final int BAND_THICKNESS_PX = 2;

    private InterfaceBand() {
    }

    /** 严格大于阈值才算界面格。 */
    public static boolean shouldDraw(double below, double above) {
        if (Double.isNaN(below) || Double.isNaN(above)) {
            return false;
        }
        return Math.abs(below - above) > CONCENTRATION_DELTA;
    }

    /**
     * 在液面高度 heightPx 下方生成仅含自由侧面（freeSideMask 命中的面位）的窄界面带。
     * 顶部/底部与无自由面的方向全部剔除；heightPx<=0 或 freeSideMask=0 返回空列表。
     */
    public static List<Quad> band(UnitScale scale, int heightPx, int freeSideMask) {
        Objects.requireNonNull(scale, "scale");
        int freeMask = freeSideMask & GreedyMesher.SIDE_FACES;
        int width = IGVoxel.topSizePx(scale);
        int height = Math.toIntExact(scale.levels());
        if (heightPx <= 0 || freeMask == 0) {
            return List.of();
        }
        int top = Math.min(heightPx, height);
        int thickness = Math.min(BAND_THICKNESS_PX, top);
        int y0 = top - thickness;
        VoxelVolume volume = new VoxelVolume() {
            @Override
            public int sizeX() {
                return width;
            }

            @Override
            public int sizeY() {
                return height;
            }

            @Override
            public int sizeZ() {
                return width;
            }

            @Override
            public int materialAt(int x, int y, int z) {
                if (x < 0 || x >= width || z < 0 || z >= width || y < y0 || y >= top) {
                    return -1;
                }
                return 0;
            }
        };
        List<Quad> all = GreedyMesher.mesh(volume, 0);
        List<Quad> filtered = new ArrayList<>();
        for (Quad quad : all) {
            if (quad.axis() == 1) {
                continue; // 只要竖直侧面，不要顶/底盖
            }
            if ((freeMask & quad.faceBit()) != 0) {
                filtered.add(quad);
            }
        }
        return List.copyOf(filtered);
    }

    /** 若上方格浓度与下方格差不超过 0.01（或上方为空）返回 null，否则返回窄带网格。 */
    public static List<Quad> interfaceBand(FluidCell below, FluidCell above,
                                           UnitScale scale, int heightPx, int freeSideMask) {
        if (above == null || above.amount() <= 0) {
            return null;
        }
        return interfaceBand(FluidAppearance.concentration(below),
                FluidAppearance.concentration(above), scale, heightPx, freeSideMask);
    }

    /**
     * 直接按两格浓度判定界面带（供 BE 渲染路径使用，不构造 FluidCell/Map）。
     * 浓度差不超过 0.01 时返回 null，否则返回窄带网格。
     */
    public static List<Quad> interfaceBand(double belowConcentration, double aboveConcentration,
                                           UnitScale scale, int heightPx, int freeSideMask) {
        if (!shouldDraw(belowConcentration, aboveConcentration)) {
            return null;
        }
        return band(scale, heightPx, freeSideMask);
    }
}
