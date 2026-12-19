package io.github.zhifalali.lib.world;

/** 世界固体屏障查询：返回 true 表示该格为不可穿过的固态方块（4 连通水体的阻隔）。 */
@FunctionalInterface
public interface SolidView {

    boolean isSolid(int x, int y, int z);

    /** 无任何屏障的开放世界（测试/默认用）。 */
    SolidView NONE = (x, y, z) -> false;
}
