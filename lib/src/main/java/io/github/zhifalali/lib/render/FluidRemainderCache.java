package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.GreedyMesher.Quad;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * 不足一整级（1 级 = L² u）的余量按 1 u = 1×1×1 px 小方块渲染的缓存。
 * <p>整级部分仍由 {@link FluidColumn} / {@link FluidMeshCache} 生成大面；余量单独占
 * y∈[level, level+1) 的 1 px 薄层。小方块从格中心按 Chebyshev 距离向外扩展，
 * 同材质共面 greedy 合并，所以既保留 1 u 的可见体积，又不会退化成每 u 6 个 quad。
 * 底面隐藏（与液柱底面一致），平面正上方有完整方块/流体时的顶面剔除由渲染器负责。</p>
 */
public final class FluidRemainderCache {

    private final UnitScale scale;
    private final int width;
    /** 格内 L×L 单元按 Chebyshev 距离由中心向外的顺序（值为 z*L+x）。 */
    private final int[] order;
    private final MeshCache<Long> cache = new MeshCache<>(MeshCache.DEFAULT_CAPACITY, MeshCache.DEFAULT_MAX_QUADS);
    /**
     * 热路径原始 long 键直映缓存，挡在 LRU 之前：命中时零装箱、零分配。
     * 键为 (level &lt;&lt; 32) | remainder，非负，因此 -1 可作空槽标记。
     * 槽位数组定长，值都是不可变 quad 列表；即使 LRU 淘汰后这里仍可安全复用同一几何。
     */
    private static final int FAST_CAPACITY = 4096;
    private static final int FAST_MASK = FAST_CAPACITY - 1;
    private final long[] fastKeys = new long[FAST_CAPACITY];
    @SuppressWarnings("unchecked")
    private final List<Quad>[] fastValues = (List<Quad>[]) new List<?>[FAST_CAPACITY];
    private long builds;

    public FluidRemainderCache(UnitScale scale) {
        this.scale = Objects.requireNonNull(scale, "scale");
        this.width = IGVoxel.topSizePx(scale);
        long cells = (long) width * (long) width;
        if (cells > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("unit cross-section too large: " + width + "x" + width);
        }
        int cellCount = (int) cells;
        Integer[] boxed = new Integer[cellCount];
        for (int i = 0; i < cellCount; i++) {
            boxed[i] = i;
        }
        int center = width - 1;
        Arrays.sort(boxed, (a, b) -> {
            int ax = a % width;
            int az = a / width;
            int bx = b % width;
            int bz = b / width;
            int ka = Math.max(Math.abs(2 * ax - center), Math.abs(2 * az - center));
            int kb = Math.max(Math.abs(2 * bx - center), Math.abs(2 * bz - center));
            return ka != kb ? Integer.compare(ka, kb) : Integer.compare(a, b);
        });
        int[] sorted = new int[cellCount];
        for (int i = 0; i < cellCount; i++) {
            sorted[i] = boxed[i];
        }
        this.order = sorted;
        Arrays.fill(fastKeys, -1L);
    }

    public UnitScale scale() {
        return scale;
    }

    public int width() {
        return width;
    }

    /**
     * 返回余量层（y∈[level, level+1)）的网格；remainderUnits == 0 返回空表。
     * @param level 已满的整级数（0..levels），余量层贴在其上
     * @param remainderUnits 余量 u，范围 0..L²-1
     */
    public List<Quad> remainder(int level, long remainderUnits) {
        int levels = Math.toIntExact(scale.levels());
        if (level < 0 || level > levels) {
            throw new IllegalArgumentException("level must be 0.." + levels + ", got " + level);
        }
        long perLevel = (long) width * (long) width;
        if (remainderUnits < 0 || remainderUnits >= perLevel) {
            throw new IllegalArgumentException("remainderUnits must be 0.." + (perLevel - 1)
                    + ", got " + remainderUnits);
        }
        if (remainderUnits == 0) {
            return List.of();
        }
        if (level >= levels) {
            throw new IllegalArgumentException("a full column has no remainder layer");
        }
        int r = (int) remainderUnits;
        long key = ((long) level << 32) | (r & 0xFFFFFFFFL);
        int slot = fastSlot(key);
        if (fastKeys[slot] == key) {
            return fastValues[slot];
        }
        List<Quad> cached = cache.get(key);
        if (cached != null) {
            fastKeys[slot] = key;
            fastValues[slot] = cached;
            return cached;
        }
        List<Quad> built = build(level, r);
        builds++;
        List<Quad> stored = cache.put(key, built);
        fastKeys[slot] = key;
        fastValues[slot] = stored;
        return stored;
    }

    /** 按 u 自动拆分整级与余量后取余量层网格。 */
    public List<Quad> remainderForAmount(long units) {
        long clamped = scale.clamp(units);
        long perLevel = scale.uPerLevel();
        int level = Math.toIntExact(clamped / perLevel);
        long remainder = clamped - (long) level * perLevel;
        return remainder(level, remainder);
    }

    private static int fastSlot(long key) {
        return Long.hashCode(key) & FAST_MASK;
    }

    /** 实际执行 GreedyMesher 构建余量层的次数（诊断/测试用）。 */
    public long builds() {
        return builds;
    }

    public int cachedEntries() {
        return cache.size();
    }

    private List<Quad> build(int level, int remainderUnits) {
        boolean[] occupied = new boolean[width * width];
        for (int i = 0; i < remainderUnits; i++) {
            occupied[order[i]] = true;
        }
        List<Quad> raw = GreedyMesher.mesh(new LayerVolume(width, occupied), GreedyMesher.FACE_DOWN);
        int sideHeight = IGVoxel.sideHeightPx(scale);
        int band = IGVoxel.bandForHeight(Math.min(level, sideHeight - 1));
        List<Quad> translated = new ArrayList<>(raw.size());
        for (Quad q : raw) {
            int axis = q.axis();
            int plane = q.plane();
            int u0 = q.u0();
            int v0 = q.v0();
            if (axis == 0) {
                u0 += level; // axis0 的 u 是 y
            } else if (axis == 2) {
                v0 += level; // axis2 的 v 是 y
            } else {
                plane += level; // axis1 的 plane 是 y
            }
            translated.add(new Quad(axis, q.sign(), plane, u0, v0, q.width(), q.height(), band));
        }
        return List.copyOf(translated);
    }

    /** 1 px 高的薄层体素卷：仅 y=0 层可能有材质 0（占用）或 -1（空）。 */
    private static final class LayerVolume implements VoxelVolume {
        private final int width;
        private final boolean[] occupied;

        LayerVolume(int width, boolean[] occupied) {
            this.width = width;
            this.occupied = occupied;
        }

        @Override
        public int sizeX() {
            return width;
        }

        @Override
        public int sizeY() {
            return 1;
        }

        @Override
        public int sizeZ() {
            return width;
        }

        @Override
        public int materialAt(int x, int y, int z) {
            if (y != 0 || x < 0 || x >= width || z < 0 || z >= width) {
                return -1;
            }
            return occupied[z * width + x] ? 0 : -1;
        }
    }
}
