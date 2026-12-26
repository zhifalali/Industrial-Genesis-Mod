package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.GreedyMesher.Quad;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * R31 MeshCache 的界面带路径：按 {@code heightPx} 与自由侧面掩码缓存
 * {@link InterfaceBand#band(UnitScale, int, int)} 结果，避免每帧运行 GreedyMesher。
 */
public final class InterfaceBandCache {

    private static final int MASK_COUNT = 64;

    private final UnitScale scale;
    private final List<List<Quad>> byHeightMask;
    private long builds;

    public InterfaceBandCache(UnitScale scale) {
        this.scale = Objects.requireNonNull(scale, "scale");
        int levels = Math.toIntExact(scale.levels());
        this.byHeightMask = new ArrayList<>((levels + 1) * MASK_COUNT);
        for (int i = 0; i < (levels + 1) * MASK_COUNT; i++) {
            byHeightMask.add(null);
        }
    }

    public UnitScale scale() {
        return scale;
    }

    /** 返回 heightPx/freeSideMask 对应的不可变窄带列表；空几何也会被缓存。 */
    public List<Quad> band(int heightPx, int freeSideMask) {
        int levels = Math.toIntExact(scale.levels());
        int mask = freeSideMask & GreedyMesher.SIDE_FACES;
        int height = Math.max(0, Math.min(heightPx, levels));
        int index = height * MASK_COUNT + mask;
        List<Quad> cached = byHeightMask.get(index);
        if (cached == null) {
            cached = InterfaceBand.band(scale, height, mask);
            byHeightMask.set(index, cached);
            builds++;
        }
        return cached;
    }

    /** 实际执行 InterfaceBand.band 的次数（诊断/测试用）。 */
    public long builds() {
        return builds;
    }
}
