package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.GreedyMesher.Quad;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 1 u = 1×1×1 px 余量小方块的纯 Java 验证（不依赖 Minecraft 客户端类）。 */
class FluidRemainderCacheTest {

    private static final UnitScale B10 = UnitScale.ofBase(10, 1);
    private static final UnitScale B20 = UnitScale.ofBase(20, 1);
    private static final UnitScale B60 = UnitScale.ofBase(60, 1);
    private static final UnitScale B20S2 = UnitScale.of(2);

    private static long topArea(List<Quad> quads) {
        long area = 0;
        for (Quad q : quads) {
            if (q.axis() == 1 && q.sign() > 0) {
                area += q.area();
            }
        }
        return area;
    }

    private static void assertInsideCell(List<Quad> quads, int width, int minY, int maxY) {
        for (Quad q : quads) {
            assertTrue(q.plane() >= 0 && q.plane() <= width, "plane=" + q.plane());
            if (q.axis() == 0) {
                assertTrue(q.u0() >= minY && q.u0() + q.width() <= maxY, "axis0 y extent " + q);
                assertTrue(q.v0() >= 0 && q.v0() + q.height() <= width, "axis0 z extent " + q);
            } else if (q.axis() == 1) {
                assertTrue(q.plane() >= minY && q.plane() <= maxY, "axis1 plane " + q);
                assertTrue(q.u0() + q.width() <= width && q.v0() + q.height() <= width, "axis1 xz extent " + q);
            } else {
                assertTrue(q.v0() >= minY && q.v0() + q.height() <= maxY, "axis2 y extent " + q);
                assertTrue(q.u0() + q.width() <= width, "axis2 x extent " + q);
            }
        }
    }

    @Test
    void singleUnitIsVisibleAsOnePixelVoxel() {
        for (UnitScale scale : List.of(B10, B20, B60, B20S2)) {
            FluidRemainderCache cache = new FluidRemainderCache(scale);
            int width = IGVoxel.topSizePx(scale);
            assertEquals(width, cache.width());
            List<Quad> quads = cache.remainderForAmount(1);
            assertEquals(5, quads.size(), "1 u 小方块 = 1 顶面 + 4 侧面（底面隐藏）: " + scale);
            assertEquals(1, topArea(quads), "顶面面积 = 1 px²");
            int tops = 0;
            int bottoms = 0;
            for (Quad q : quads) {
                assertEquals(1, q.width());
                assertEquals(1, q.height());
                assertEquals(0, q.material());
                if (q.axis() == 1 && q.sign() > 0) {
                    tops++;
                    assertEquals(1, q.plane());
                }
                if (q.axis() == 1 && q.sign() < 0) {
                    bottoms++;
                }
            }
            assertEquals(1, tops);
            assertEquals(0, bottoms, "底面隐藏");
            assertInsideCell(quads, width, 0, 1);
            assertEquals(1, cache.builds());
            assertSame(quads, cache.remainderForAmount(1));
            assertEquals(1, cache.builds(), "同一余量命中缓存");
        }
    }

    @Test
    void remainderSitsAboveFullLevelsAndUsesThatBand() {
        long perLevel = B20.uPerLevel();
        FluidRemainderCache cache = new FluidRemainderCache(B20);
        assertEquals(0, cache.remainderForAmount(perLevel * 3).size());
        List<Quad> low = cache.remainderForAmount(perLevel * 3 + 1);
        assertEquals(5, low.size());
        assertInsideCell(low, 20, 3, 4);
        for (Quad q : low) {
            assertEquals(IGVoxel.bandForHeight(3), q.material());
        }
        List<Quad> high = cache.remainderForAmount(perLevel * 13 + 1);
        assertEquals(5, high.size());
        assertInsideCell(high, 20, 13, 14);
        for (Quad q : high) {
            assertEquals(IGVoxel.bandForHeight(13), q.material());
        }
        int levels = Math.toIntExact(B20.levels());
        assertTrue(cache.remainder(levels, 0).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> cache.remainder(levels, 1));
        assertThrows(IllegalArgumentException.class, () -> cache.remainder(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> cache.remainder(0, perLevel));
        assertThrows(IllegalArgumentException.class, () -> cache.remainder(0, -1));
    }

    @Test
    void remainderFillsFromCenterAndMergesSmallFaces() {
        for (UnitScale scale : List.of(B10, B20)) {
            FluidRemainderCache cache = new FluidRemainderCache(scale);
            int width = IGVoxel.topSizePx(scale);
            long perLevel = scale.uPerLevel();
            for (int r = 1; r < perLevel; r++) {
                List<Quad> quads = cache.remainder(0, r);
                assertFalse(quads.isEmpty(), "r=" + r);
                assertEquals(r, topArea(quads), "顶面投影面积 = 占用像素数 r=" + r);
                assertTrue(quads.size() <= 11, "Chebyshev 分层 greedy 合并应 <= 11 quads, r=" + r + " got " + quads.size());
                assertInsideCell(quads, width, 0, 1);
            }
            assertEquals(perLevel - 1, cache.builds());
        }
    }

    @Test
    void sixtyScaleRemaindersStaySmall() {
        FluidRemainderCache cache = new FluidRemainderCache(B60);
        long[] samples = {1, 2, 7, 100, 1000, 1800, 3599};
        for (long r : samples) {
            List<Quad> quads = cache.remainder(0, r);
            assertEquals(r, topArea(quads), "r=" + r);
            assertTrue(quads.size() <= 11, "r=" + r + " quads=" + quads.size());
            assertInsideCell(quads, 60, 0, 1);
        }
        assertEquals(samples.length, cache.builds());
    }

    @Test
    void remainderCacheKeyIncludesLevelAndRemainder() {
        FluidRemainderCache cache = new FluidRemainderCache(B20);
        List<Quad> first = cache.remainder(0, 123);
        for (int i = 0; i < 60; i++) {
            assertSame(first, cache.remainder(0, 123));
        }
        assertEquals(1, cache.builds());
        List<Quad> above = cache.remainder(1, 123);
        assertNotSame(first, above);
        assertEquals(first.size(), above.size(), "同一形状只平移 y");
        assertEquals(2, cache.builds());
        List<Quad> other = cache.remainder(0, 124);
        assertNotSame(first, other);
        assertEquals(3, cache.builds());
        assertEquals(3, cache.cachedEntries());
    }
}
