package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.GreedyMesher.Quad;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * R31 流体路径的几何缓存集合：把液柱 / 1 u 余量 / 界面带三条缓存合并到一处，
 * 同时缓存当前量纲的像素尺寸，供批提交与立即渲染（降级路径）共用。
 * <p>整格渲染只需按 level / remainder / mask 查表，静止时不再调用 {@link FluidColumn#mesh}、
 * {@link InterfaceBand#band} 或运行 {@link GreedyMesher}。</p>
 */
public final class FluidGeometryCache {

    private final UnitScale scale;
    private final int side;
    private final int topWidth;
    private final int sideHeight;
    private final int levels;
    private final float pixelSize;
    private final FluidMeshCache columns;
    private final FluidRemainderCache remainders;
    private final InterfaceBandCache bands;
    private final List<List<Quad>> layeredBoxes;
    /** 距离 LOD 的量化盒缓存：按需构建一次，之后逐帧线性查找（不装箱、不分配）。 */
    private final List<BoxEntry> boxCache = new ArrayList<>();

    public FluidGeometryCache(UnitScale scale) {
        this.scale = Objects.requireNonNull(scale, "scale");
        this.side = Math.toIntExact(scale.sideLength());
        this.topWidth = IGVoxel.topSizePx(scale);
        this.sideHeight = IGVoxel.sideHeightPx(scale);
        this.levels = Math.toIntExact(scale.levels());
        this.pixelSize = 1.0F / (float) side;
        this.columns = new FluidMeshCache(scale);
        this.remainders = new FluidRemainderCache(scale);
        this.bands = new InterfaceBandCache(scale);
        this.layeredBoxes = new ArrayList<>(levels + 1);
        for (int h = 0; h <= levels; h++) {
            this.layeredBoxes.add(h == 0 ? List.of() : buildBox(topWidth, h, topWidth));
        }
    }

    public UnitScale scale() {
        return scale;
    }

    public int side() {
        return side;
    }

    public int topWidth() {
        return topWidth;
    }

    public int sideHeight() {
        return sideHeight;
    }

    public int levels() {
        return levels;
    }

    /** 1 px 对应的方块尺寸 = 1 / (B·S)。 */
    public float pixelSize() {
        return pixelSize;
    }

    public List<Quad> column(int level) {
        return columns.mesh(level);
    }

    public List<Quad> remainder(int level, long remainderUnits) {
        return remainders.remainder(level, remainderUnits);
    }

    public List<Quad> band(int heightPx, int freeSideMask) {
        return bands.band(heightPx, freeSideMask);
    }

    /**
     * 距离 LOD 的量化盒（无底面，5 quads）：宽 widthPx、高 heightPx、深 depthPx（局部 px，
     * 以当前格边长 L 为 1 方块单位，经 {@code pixelSize=1/L} 缩放）。
     * 同一组尺寸只构建一次；热路径线性扫描缓存，不装箱、不创建对象。
     */
    public List<Quad> box(int widthPx, int heightPx, int depthPx) {
        if (widthPx <= 0 || heightPx <= 0 || depthPx <= 0) {
            return List.of();
        }
        if (widthPx == topWidth && depthPx == topWidth && heightPx <= levels) {
            return layeredBoxes.get(heightPx);
        }
        long key = ((long) widthPx << 42) | ((long) heightPx << 21) | (long) depthPx;
        for (int i = 0; i < boxCache.size(); i++) {
            BoxEntry entry = boxCache.get(i);
            if (entry.key == key) {
                return entry.quads;
            }
        }
        List<Quad> built = buildBox(widthPx, heightPx, depthPx);
        boxCache.add(new BoxEntry(key, built));
        return built;
    }

    private List<Quad> buildBox(int widthPx, int heightPx, int depthPx) {
        List<Quad> quads = new ArrayList<>(5);
        // axis0: u=y(height) v=z(depth)；axis2: u=x(width) v=y(height)；axis1: u=x(width) v=z(depth)。
        quads.add(new Quad(0, -1, 0, 0, 0, heightPx, depthPx, 0));
        quads.add(new Quad(0, 1, widthPx, 0, 0, heightPx, depthPx, 0));
        quads.add(new Quad(2, -1, 0, 0, 0, widthPx, heightPx, 0));
        quads.add(new Quad(2, 1, depthPx, 0, 0, widthPx, heightPx, 0));
        quads.add(new Quad(1, 1, heightPx, 0, 0, widthPx, depthPx, 0));
        return List.copyOf(quads);
    }

    public long columnBuilds() {
        return columns.builds();
    }

    public long remainderBuilds() {
        return remainders.builds();
    }

    public long bandBuilds() {
        return bands.builds();
    }

    /** 量化盒缓存条目（只在首次遇到新尺寸时创建）。 */
    private static final class BoxEntry {
        final long key;
        final List<Quad> quads;

        BoxEntry(long key, List<Quad> quads) {
            this.key = key;
            this.quads = quads;
        }
    }
}
