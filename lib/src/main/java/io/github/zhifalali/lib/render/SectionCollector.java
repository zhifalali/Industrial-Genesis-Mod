package io.github.zhifalali.lib.render;

import java.util.Arrays;

/**
 * R31 每帧流体收集器：客户端 BER 只把可见非空格压入这里，帧末按 RenderType 批量提交。
 * <p>数据存放在可复用原始类型数组中：热路径不创建 {@code BlockPos}、不装箱、不建 Map、
 * 不复制几何。每个条目带区块 section 键，排序后同一 section、同一 pass 的格连续输出，
 * 便于在 section 级做剔除与状态切换。</p>
 * <p>条目分两类：{@link #PASS_FLUID}（液柱 + 1 u 余量）与 {@link #PASS_INTERFACE_BAND}
 * （上方浓度差 &gt; 0.01 的 2 px 窄界面带）。两者当前都走同一个半透明 RenderType，
 * 但保留 pass 字段以便以后拆分 RenderType。</p>
 */
public final class SectionCollector {

    public static final int PASS_FLUID = 0;
    public static final int PASS_INTERFACE_BAND = 1;

    /** 视锥/可见性判定：输入格的世界包围盒，返回是否收集。BER 调度器已做视锥剔除，
     * 批处理路径默认传 null；测试或其它入口可用它做额外剔除。 */
    @FunctionalInterface
    public interface Visibility {
        boolean isVisible(int minX, int minY, int minZ, int maxX, int maxY, int maxZ);
    }

    private static final int DEFAULT_CAPACITY = 1024;

    private int capacity;
    private int size;
    private int[] xs;
    private int[] ys;
    private int[] zs;
    private int[] passes;
    private int[] lods;
    private int[] groupSizes;
    private int[] groupYs;
    private int[] groupZs;
    private long[] groupKeys;
    private int[] levels;
    private long[] remainders;
    private int[] tints;
    private int[] lights;
    private int[] overlays;
    private int[] freeMasks;
    private int[] occlWest;
    private int[] occlEast;
    private int[] occlNorth;
    private int[] occlSouth;
    private boolean[] hideTops;
    private long[] sectionKeys;
    /** pass(1 bit) + sectionKey(63 bit) 合并主键，供排序无符号比较。 */
    private long[] primaryKeys;
    private int[] order;

    public SectionCollector() {
        this(DEFAULT_CAPACITY);
    }

    public SectionCollector(int initialCapacity) {
        if (initialCapacity <= 0) {
            throw new IllegalArgumentException("initialCapacity must be > 0, got " + initialCapacity);
        }
        this.capacity = initialCapacity;
        this.xs = new int[initialCapacity];
        this.ys = new int[initialCapacity];
        this.zs = new int[initialCapacity];
        this.passes = new int[initialCapacity];
        this.lods = new int[initialCapacity];
        this.groupSizes = new int[initialCapacity];
        this.groupYs = new int[initialCapacity];
        this.groupZs = new int[initialCapacity];
        this.groupKeys = new long[initialCapacity];
        this.levels = new int[initialCapacity];
        this.remainders = new long[initialCapacity];
        this.tints = new int[initialCapacity];
        this.lights = new int[initialCapacity];
        this.overlays = new int[initialCapacity];
        this.freeMasks = new int[initialCapacity];
        this.occlWest = new int[initialCapacity];
        this.occlEast = new int[initialCapacity];
        this.occlNorth = new int[initialCapacity];
        this.occlSouth = new int[initialCapacity];
        this.hideTops = new boolean[initialCapacity];
        this.sectionKeys = new long[initialCapacity];
        this.primaryKeys = new long[initialCapacity];
    }

    /** 区块 section 键：x/y/z 各右移 4 位后按 21 位有符号打包，同级 section 键相同。 */
    public static long sectionKey(int x, int y, int z) {
        long cx = x >> 4;
        long cy = y >> 4;
        long cz = z >> 4;
        return ((cx & 0x1FFFFFL) << 42) | ((cy & 0x1FFFFFL) << 21) | (cz & 0x1FFFFFL);
    }

    /** 清空本帧条目；数组保留复用（不缩容、不分配）。 */
    public void clear() {
        size = 0;
    }

    public int size() {
        return size;
    }

    public int capacity() {
        return capacity;
    }

    /** 压入一个液柱条目（含余量参数）；返回条目索引。 */
    public int addFluid(int x, int y, int z, int level, long remainder, int tint,
                        int packedLight, int packedOverlay,
                        int occludeWest, int occludeEast, int occludeNorth, int occludeSouth,
                        boolean hideTop) {
        int i = size;
        if (i >= capacity) {
            grow(i + 1);
        }
        xs[i] = x;
        ys[i] = y;
        zs[i] = z;
        passes[i] = PASS_FLUID;
        lods[i] = DistanceLod.BAND_FINE;
        groupSizes[i] = 1;
        groupYs[i] = 1;
        groupZs[i] = 1;
        groupKeys[i] = 0L;
        levels[i] = level;
        remainders[i] = remainder;
        tints[i] = tint;
        lights[i] = packedLight;
        overlays[i] = packedOverlay;
        freeMasks[i] = 0;
        occlWest[i] = occludeWest;
        occlEast[i] = occludeEast;
        occlNorth[i] = occludeNorth;
        occlSouth[i] = occludeSouth;
        hideTops[i] = hideTop;
        sectionKeys[i] = sectionKey(x, y, z);
        primaryKeys[i] = sectionKeys[i];
        size = i + 1;
        return i;
    }

    /** 视锥内才压入液柱条目；被剔除返回 -1。 */
    public int addFluidIfVisible(Visibility visibility, int x, int y, int z, int level,
                                 long remainder, int tint, int packedLight, int packedOverlay,
                                 int occludeWest, int occludeEast, int occludeNorth, int occludeSouth,
                                 boolean hideTop) {
        if (visibility != null && !visibility.isVisible(x, y, z, x + 1, y + 1, z + 1)) {
            return -1;
        }
        return addFluid(x, y, z, level, remainder, tint, packedLight, packedOverlay,
                occludeWest, occludeEast, occludeNorth, occludeSouth, hideTop);
    }

    /**
     * 压入一个带距离 LOD 档位的流体条目。{@code lod == BAND_FINE} 时等价于 {@link #addFluid}；
     * 粗粒度档位按 {@code groupX/Y/Z}（各轴合并格数，1/2/4）计算合并分组键（组对齐到对应格数）。
     * 对按显示单位量化后的条目，{@code level} 存放量化后的盒高度 px；{@code remainder} 为 0。
     */
    public int addFluidLod(int x, int y, int z, int lod, int groupX, int groupY, int groupZ,
                           int level, long remainder,
                           int tint, int packedLight, int packedOverlay,
                           int occludeWest, int occludeEast, int occludeNorth, int occludeSouth,
                           boolean hideTop) {
        if (lod < 0 || lod >= DistanceLod.BAND_COUNT) {
            throw new IllegalArgumentException("lod " + lod + " out of 0.." + (DistanceLod.BAND_COUNT - 1));
        }
        if (groupX <= 0 || groupY <= 0 || groupZ <= 0) {
            throw new IllegalArgumentException("group dimensions must be > 0, got "
                    + groupX + "x" + groupY + "x" + groupZ);
        }
        int i = addFluid(x, y, z, level, remainder, tint, packedLight, packedOverlay,
                occludeWest, occludeEast, occludeNorth, occludeSouth, hideTop);
        lods[i] = lod;
        groupSizes[i] = groupX;
        groupYs[i] = groupY;
        groupZs[i] = groupZ;
        if (lod == DistanceLod.BAND_FINE) {
            groupSizes[i] = 1;
            groupYs[i] = 1;
            groupZs[i] = 1;
            groupKeys[i] = 0L;
        } else {
            groupKeys[i] = groupKey(Math.floorDiv(x, groupX), Math.floorDiv(y, groupY),
                    Math.floorDiv(z, groupZ));
        }
        return i;
    }

    private static long groupKey(int gx, int gy, int gz) {
        return ((long) (gx & 0x1FFFFF) << 42) | ((long) (gy & 0x1FFFFF) << 21) | (long) (gz & 0x1FFFFF);
    }

    /** 压入一个界面带条目（heightPx 为下方液位，freeMask 为自由侧面位图）；返回条目索引。 */
    public int addInterfaceBand(int x, int y, int z, int heightPx, int freeSideMask, int tint,
                                int packedLight, int packedOverlay) {
        int i = size;
        if (i >= capacity) {
            grow(i + 1);
        }
        xs[i] = x;
        ys[i] = y;
        zs[i] = z;
        passes[i] = PASS_INTERFACE_BAND;
        lods[i] = DistanceLod.BAND_FINE;
        groupSizes[i] = 1;
        groupYs[i] = 1;
        groupZs[i] = 1;
        groupKeys[i] = 0L;
        levels[i] = heightPx;
        remainders[i] = 0L;
        tints[i] = tint;
        lights[i] = packedLight;
        overlays[i] = packedOverlay;
        freeMasks[i] = freeSideMask & GreedyMesher.SIDE_FACES;
        occlWest[i] = 0;
        occlEast[i] = 0;
        occlNorth[i] = 0;
        occlSouth[i] = 0;
        hideTops[i] = false;
        sectionKeys[i] = sectionKey(x, y, z);
        primaryKeys[i] = sectionKeys[i] | Long.MIN_VALUE;
        size = i + 1;
        return i;
    }

    /** 视锥内才压入界面带条目；被剔除返回 -1。 */
    public int addInterfaceBandIfVisible(Visibility visibility, int x, int y, int z,
                                         int heightPx, int freeSideMask, int tint,
                                         int packedLight, int packedOverlay) {
        if (visibility != null && !visibility.isVisible(x, y, z, x + 1, y + 1, z + 1)) {
            return -1;
        }
        return addInterfaceBand(x, y, z, heightPx, freeSideMask, tint, packedLight, packedOverlay);
    }

    /**
     * 按 pass → section 键 → level → remainder → freeMask → tint 排序（同键按收集顺序稳定）。
     * 使用原始 int 索引数组快速排序，全程不装箱；排序后通过 {@link #sortedEntry(int)} 访问。
     */
    public void sort() {
        if (size == 0) {
            return;
        }
        if (order == null || order.length < size) {
            order = new int[Math.max(size, capacity)];
        }
        order[0] = 0;
        if (size == 1) {
            return;
        }
        for (int i = 1; i < size; i++) {
            order[i] = i;
        }
        sortRange(0, size - 1);
    }

    /** 排序后第 position 个条目的原始索引。必须先调用 {@link #sort()}。 */
    public int sortedEntry(int position) {
        if (position < 0 || position >= size) {
            throw new IndexOutOfBoundsException("position " + position + " out of 0.." + (size - 1));
        }
        if (order == null || order.length < size) {
            throw new IllegalStateException("sort() must be called before sortedEntry()");
        }
        return order[position];
    }

    /** 排序后连续分组数（同 pass + 同 section 为一组）。 */
    public int sortedGroupCount() {
        if (size == 0) {
            return 0;
        }
        int groups = 1;
        int prev = sortedEntry(0);
        for (int p = 1; p < size; p++) {
            int cur = sortedEntry(p);
            if (passes[cur] != passes[prev]
                    || sectionKeys[cur] != sectionKeys[prev]) {
                groups++;
            }
            prev = cur;
        }
        return groups;
    }

    public long sortedSectionKey(int position) {
        return sectionKeys[sortedEntry(position)];
    }

    public int sortedPass(int position) {
        return passes[sortedEntry(position)];
    }

    public int x(int i) {
        return xs[i];
    }

    public int y(int i) {
        return ys[i];
    }

    public int z(int i) {
        return zs[i];
    }

    public int pass(int i) {
        return passes[i];
    }

    public int level(int i) {
        return levels[i];
    }

    public int lod(int i) {
        return lods[i];
    }

    public int groupX(int i) {
        return groupSizes[i];
    }

    public int groupY(int i) {
        return groupYs[i];
    }

    public int groupZ(int i) {
        return groupZs[i];
    }

    public long groupKey(int i) {
        return groupKeys[i];
    }

    public long remainder(int i) {
        return remainders[i];
    }

    public int tint(int i) {
        return tints[i];
    }

    public int packedLight(int i) {
        return lights[i];
    }

    public int packedOverlay(int i) {
        return overlays[i];
    }

    public int freeSideMask(int i) {
        return freeMasks[i];
    }

    public int occludeWest(int i) {
        return occlWest[i];
    }

    public int occludeEast(int i) {
        return occlEast[i];
    }

    public int occludeNorth(int i) {
        return occlNorth[i];
    }

    public int occludeSouth(int i) {
        return occlSouth[i];
    }

    public boolean hideTop(int i) {
        return hideTops[i];
    }

    private void grow(int minCapacity) {
        int newCapacity = Math.max(minCapacity, capacity + (capacity >> 1) + 1);
        xs = Arrays.copyOf(xs, newCapacity);
        ys = Arrays.copyOf(ys, newCapacity);
        zs = Arrays.copyOf(zs, newCapacity);
        passes = Arrays.copyOf(passes, newCapacity);
        lods = Arrays.copyOf(lods, newCapacity);
        groupSizes = Arrays.copyOf(groupSizes, newCapacity);
        groupYs = Arrays.copyOf(groupYs, newCapacity);
        groupZs = Arrays.copyOf(groupZs, newCapacity);
        groupKeys = Arrays.copyOf(groupKeys, newCapacity);
        levels = Arrays.copyOf(levels, newCapacity);
        remainders = Arrays.copyOf(remainders, newCapacity);
        tints = Arrays.copyOf(tints, newCapacity);
        lights = Arrays.copyOf(lights, newCapacity);
        overlays = Arrays.copyOf(overlays, newCapacity);
        freeMasks = Arrays.copyOf(freeMasks, newCapacity);
        occlWest = Arrays.copyOf(occlWest, newCapacity);
        occlEast = Arrays.copyOf(occlEast, newCapacity);
        occlNorth = Arrays.copyOf(occlNorth, newCapacity);
        occlSouth = Arrays.copyOf(occlSouth, newCapacity);
        hideTops = Arrays.copyOf(hideTops, newCapacity);
        sectionKeys = Arrays.copyOf(sectionKeys, newCapacity);
        primaryKeys = Arrays.copyOf(primaryKeys, newCapacity);
        capacity = newCapacity;
    }

    private boolean less(int a, int b) {
        long ka = primaryKeys[a];
        long kb = primaryKeys[b];
        if (ka != kb) {
            return Long.compareUnsigned(ka, kb) < 0;
        }
        int loda = lods[a];
        int lodb = lods[b];
        if (loda != lodb) {
            return loda < lodb;
        }
        long ga = groupKeys[a];
        long gb = groupKeys[b];
        if (ga != gb) {
            return ga < gb;
        }
        int la = levels[a];
        int lb = levels[b];
        if (la != lb) {
            return la < lb;
        }
        long ra = remainders[a];
        long rb = remainders[b];
        if (ra != rb) {
            return ra < rb;
        }
        int ma = freeMasks[a];
        int mb = freeMasks[b];
        if (ma != mb) {
            return ma < mb;
        }
        int ta = tints[a];
        int tb = tints[b];
        if (ta != tb) {
            return ta < tb;
        }
        return a < b;
    }

    private void sortRange(int lo, int hi) {
        while (lo < hi) {
            if (hi - lo < 16) {
                insertionSort(lo, hi);
                return;
            }
            int mid = (lo + hi) >>> 1;
            int pivot = medianOfThree(lo, mid, hi);
            int i = lo;
            int j = hi;
            while (i <= j) {
                while (less(order[i], pivot)) {
                    i++;
                }
                while (less(pivot, order[j])) {
                    j--;
                }
                if (i <= j) {
                    int tmp = order[i];
                    order[i] = order[j];
                    order[j] = tmp;
                    i++;
                    j--;
                }
            }
            if (j - lo < hi - i) {
                sortRange(lo, j);
                lo = i;
            } else {
                sortRange(i, hi);
                hi = j;
            }
        }
    }

    private void insertionSort(int lo, int hi) {
        for (int i = lo + 1; i <= hi; i++) {
            int value = order[i];
            int j = i - 1;
            while (j >= lo && less(value, order[j])) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = value;
        }
    }

    private int medianOfThree(int a, int b, int c) {
        if (less(order[b], order[a])) {
            swapOrder(a, b);
        }
        if (less(order[c], order[a])) {
            swapOrder(a, c);
        }
        if (less(order[c], order[b])) {
            swapOrder(b, c);
        }
        return order[b];
    }

    private void swapOrder(int a, int b) {
        int tmp = order[a];
        order[a] = order[b];
        order[b] = tmp;
    }
}
