package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.GreedyMesher.Quad;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * R31 MeshCache 的流体路径：按 {@link UnitScale} 预分配液位表，缓存
 * {@link FluidColumn#mesh(UnitScale, int)} 结果。同一 level 只构建一次。
 * <p>只在客户端渲染线程访问；不是并发容器。</p>
 */
public final class FluidMeshCache {

    private final UnitScale scale;
    private final List<List<Quad>> byLevel;
    private long builds;

    public FluidMeshCache(UnitScale scale) {
        this.scale = Objects.requireNonNull(scale, "scale");
        int levels = Math.toIntExact(scale.levels());
        this.byLevel = new ArrayList<>(levels + 1);
        for (int i = 0; i <= levels; i++) {
            byLevel.add(null);
        }
    }

    public UnitScale scale() {
        return scale;
    }

    /** 返回 level 对应的不可变 quad 列表；首次访问才调用 FluidColumn.mesh。 */
    public List<Quad> mesh(int level) {
        int levels = levels();
        if (level < 0 || level > levels) {
            throw new IllegalArgumentException("level must be 0.." + levels + ", got " + level);
        }
        List<Quad> cached = byLevel.get(level);
        if (cached == null) {
            cached = FluidColumn.mesh(scale, level);
            byLevel.set(level, cached);
            builds++;
        }
        return cached;
    }

    /** 实际执行 FluidColumn.mesh 的次数（诊断/测试用）。 */
    public long builds() {
        return builds;
    }

    public int levels() {
        return byLevel.size() - 1;
    }
}
