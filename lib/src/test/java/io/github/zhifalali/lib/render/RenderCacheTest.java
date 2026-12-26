package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.GreedyMesher.Quad;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** R31 第一层（缓存）纯 Java 验证，不依赖 Minecraft 客户端类。 */
class RenderCacheTest {

    private static final UnitScale B10 = UnitScale.ofBase(10, 1);
    private static final UnitScale B20 = UnitScale.ofBase(20, 1);
    private static final UnitScale B60 = UnitScale.ofBase(60, 1);
    private static final UnitScale B20S2 = UnitScale.of(2);

    private static Quad quad(int material) {
        return new Quad(1, 1, 0, 0, 0, 1, 1, material);
    }

    @Test
    void fluidMeshCacheReusesPerLevelGeometry() {
        for (UnitScale scale : List.of(B10, B20, B60, B20S2)) {
            FluidMeshCache cache = new FluidMeshCache(scale);
            int levels = Math.toIntExact(scale.levels());
            assertEquals(levels, cache.levels());
            List<Quad> full = cache.mesh(levels);
            assertEquals(4 * IGVoxel.bandCount(scale) + 1, full.size(), scale.toString());
            for (int i = 0; i < 60; i++) {
                assertSame(full, cache.mesh(levels), "60 次渲染命中同一缓存实例");
            }
            assertEquals(1, cache.builds(), "同一 level 只构建一次");
            assertSame(cache.mesh(0), cache.mesh(0));
            assertEquals(2, cache.builds(), "空液位也只构建一次");
            assertThrows(IllegalArgumentException.class, () -> cache.mesh(-1));
            assertThrows(IllegalArgumentException.class, () -> cache.mesh(levels + 1));
            assertEquals(2, cache.builds(), "越界调用不构建");
        }
    }

    @Test
    void interfaceBandCacheReusesPerHeightAndMask() {
        for (UnitScale scale : List.of(B10, B20, B60, B20S2)) {
            InterfaceBandCache cache = new InterfaceBandCache(scale);
            int levels = Math.toIntExact(scale.levels());
            List<Quad> allSides = cache.band(levels, GreedyMesher.SIDE_FACES);
            assertFalse(allSides.isEmpty());
            for (int i = 0; i < 60; i++) {
                assertSame(allSides, cache.band(levels, GreedyMesher.SIDE_FACES));
            }
            assertEquals(1, cache.builds(), "同 height/mask 只构建一次");
            List<Quad> west = cache.band(levels, GreedyMesher.FACE_WEST);
            assertEquals(1, west.size(), scale.toString());
            assertEquals(2, cache.builds(), "mask 变化才重建");
            assertSame(allSides, cache.band(levels, GreedyMesher.FACE_WEST | 63),
                    "掩码只取 SIDE_FACES 位，规范化后命中既有条目");
            assertEquals(2, cache.builds());
            assertTrue(cache.band(0, GreedyMesher.SIDE_FACES).isEmpty());
            assertTrue(cache.band(levels, 0).isEmpty());
            assertSame(cache.band(levels, GreedyMesher.SIDE_FACES), cache.band(levels + 5, GreedyMesher.SIDE_FACES));
            assertEquals(4, cache.builds());
        }
    }

    @Test
    void meshCacheIsLruWithQuadBudget() {
        assertEquals(4096, new MeshCache<String>().capacity());
        assertEquals(MeshCache.DEFAULT_MAX_QUADS, new MeshCache<String>().maxQuads());

        MeshCache<String> lru = new MeshCache<>(2, 100);
        List<Quad> one = lru.put("a", List.of(quad(0)));
        lru.put("b", List.of(quad(0), quad(1)));
        assertSame(one, lru.get("a"));
        assertEquals(1, lru.hits());
        lru.put("c", List.of(quad(0)));
        assertEquals(2, lru.size());
        assertNull(lru.get("b"), "最久未访问的 b 被淘汰");
        assertNotNull(lru.get("a"));
        assertNotNull(lru.get("c"));
        assertEquals(1, lru.evictions());
        assertEquals(2, lru.quadCount());

        MeshCache<String> budget = new MeshCache<>(10, 3);
        budget.put("big", List.of(quad(0), quad(0), quad(0)));
        budget.put("two", List.of(quad(0), quad(1)));
        assertEquals(1, budget.size(), "quad 总数超过 3 时淘汰最老条目");
        assertEquals(2, budget.quadCount());
        assertEquals(1, budget.evictions());
        assertThrows(IllegalArgumentException.class,
                () -> budget.put("tooBig", List.of(quad(0), quad(1), quad(2), quad(3))));
        assertEquals(2, budget.quadCount(), "拒绝超预算条目且不改缓存");
        budget.put("two", List.of(quad(2)));
        assertEquals(1, budget.quadCount(), "替换旧键先扣旧 quad 数");
        budget.clear();
        assertEquals(0, budget.size());
        assertEquals(0, budget.quadCount());
        assertThrows(IllegalArgumentException.class, () -> new MeshCache<String>(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new MeshCache<String>(1, 0));
    }

    @Test
    void interfaceBandConcentrationOverloadUsesStrictThreshold() {
        assertNull(InterfaceBand.interfaceBand(0.05, 0.06, B20, 20, GreedyMesher.SIDE_FACES));
        assertNotNull(InterfaceBand.interfaceBand(0.05, 0.0601, B20, 20, GreedyMesher.SIDE_FACES));
        assertNotNull(InterfaceBand.interfaceBand(0.10, 0.05, B20, 20, GreedyMesher.SIDE_FACES));
        assertNull(InterfaceBand.interfaceBand(Double.NaN, 0.2, B20, 20, GreedyMesher.SIDE_FACES));
    }

    @Test
    void fluidColumnMatchesR31BufferedLargeFaceBudget() {
        for (UnitScale scale : List.of(B10, B20, B60, B20S2)) {
            int levels = Math.toIntExact(scale.levels());
            int bands = IGVoxel.bandCount(scale);
            for (int level = 0; level <= levels; level++) {
                List<Quad> quads = FluidColumn.mesh(scale, level);
                if (level == 0) {
                    assertTrue(quads.isEmpty());
                    continue;
                }
                int sideQuads = 4 * ((level + IGVoxel.LEVELS_PER_BAND - 1) / IGVoxel.LEVELS_PER_BAND);
                assertEquals(sideQuads + 1, quads.size(), scale + " level=" + level);
                assertTrue(quads.size() <= 1 + 4 * bands, "无界面流体格 quad 上限");
            }
        }
    }
}
