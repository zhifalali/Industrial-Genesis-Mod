package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.GreedyMesher.Quad;
import io.github.zhifalali.lib.sim.FluidCell;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VoxelMeshTest {

    private static final UnitScale SCALE = UnitScale.DEFAULT;
    private static final UnitScale[] SCALES = {
            UnitScale.ofBase(10, 1),
            UnitScale.ofBase(10, 2),
            UnitScale.ofBase(20, 1),
            UnitScale.ofBase(20, 2),
            UnitScale.ofBase(60, 1)
    };

    @FunctionalInterface
    private interface MaterialFn {
        int at(int x, int y, int z);
    }

    private static VoxelVolume volume(int sx, int sy, int sz, MaterialFn fn) {
        return new VoxelVolume() {
            @Override
            public int sizeX() {
                return sx;
            }

            @Override
            public int sizeY() {
                return sy;
            }

            @Override
            public int sizeZ() {
                return sz;
            }

            @Override
            public int materialAt(int x, int y, int z) {
                return fn.at(x, y, z);
            }
        };
    }

    private static int minY(Quad q) {
        assertFalse(q.axis() == 1, "不是侧面 quad");
        return q.uAxis() == 1 ? q.u0() : q.v0();
    }

    private static int yExtent(Quad q) {
        assertFalse(q.axis() == 1, "不是侧面 quad");
        return q.uAxis() == 1 ? q.width() : q.height();
    }

    @Test
    void fullCubeIsSixQuads() {
        List<Quad> quads = GreedyMesher.mesh(volume(60, 60, 60, (x, y, z) -> 0));
        assertEquals(6, quads.size());
        for (Quad q : quads) {
            assertEquals(3600, q.area());
        }
        for (int face = 0; face < 6; face++) {
            int bit = 1 << face;
            assertTrue(quads.stream().anyMatch(q -> q.faceBit() == bit));
        }
    }

    @Test
    void shellWithCavityEmitsOuterAndInnerFaces() {
        List<Quad> quads = GreedyMesher.mesh(volume(3, 3, 3,
                (x, y, z) -> (x == 1 && y == 1 && z == 1) ? -1 : 0));
        assertEquals(12, quads.size()); // 6 个外表面（各自合并成 1 个）+ 6 个空腔面
        long outer = quads.stream().filter(q -> q.width() == 3 && q.height() == 3).count();
        assertEquals(6, outer);
        long inner = quads.stream().filter(q -> q.width() == 1 && q.height() == 1).count();
        assertEquals(6, inner);
    }

    @Test
    void multiPartEmitsInternalInterfaceBetweenMaterials() {
        List<Quad> quads = GreedyMesher.mesh(volume(4, 3, 3, (x, y, z) -> x < 2 ? 1 : 2));
        assertEquals(12, quads.size()); // 10 外表面 + 2 内部异材质界面
        long mat1 = quads.stream().filter(q -> q.material() == 1).count();
        long mat2 = quads.stream().filter(q -> q.material() == 2).count();
        assertEquals(6, mat1);
        assertEquals(6, mat2);
        long interfaceFaces = quads.stream().filter(q -> q.axis() == 0 && q.plane() == 2).count();
        assertEquals(2, interfaceFaces);
    }

    @Test
    void eightPartBlockStaysWellUnderSixHundredQuads() {
        List<Quad> quads = GreedyMesher.mesh(volume(60, 60, 60,
                (x, y, z) -> (x / 30) * 4 + (y / 30) * 2 + (z / 30)));
        assertTrue(quads.size() <= 600, "2×2×2 分体 quad 数 " + quads.size() + " 应 <= 600");
        assertEquals(48, quads.size());
    }

    @Test
    void hiddenBoundaryMaskSuppressesSelectedOuterFaces() {
        VoxelVolume cube = volume(2, 2, 2, (x, y, z) -> 0);
        List<Quad> all = GreedyMesher.mesh(cube, 0);
        assertEquals(6, all.size());
        int downOnly = GreedyMesher.faceBit(1, -1);
        List<Quad> hidden = GreedyMesher.mesh(cube, downOnly);
        assertEquals(5, hidden.size());
        assertTrue(hidden.stream().noneMatch(q -> q.faceBit() == downOnly));
        assertEquals(63, GreedyMesher.SIDE_FACES | GreedyMesher.FACE_DOWN | GreedyMesher.FACE_UP);
        assertEquals(4, GreedyMesher.faceBit(1, -1));
        assertEquals(8, GreedyMesher.faceBit(1, 1));
        assertEquals(1, GreedyMesher.faceBit(0, -1));
        assertEquals(2, GreedyMesher.faceBit(0, 1));
        assertEquals(16, GreedyMesher.faceBit(2, -1));
        assertEquals(32, GreedyMesher.faceBit(2, 1));
    }

    @Test
    void fluidColumnMatchesEveryScaleDiscreteLevels() {
        for (UnitScale scale : SCALES) {
            int levels = Math.toIntExact(scale.levels());
            int side = Math.toIntExact(scale.sideLength());
            long cap = scale.cellCapacity();
            long step = scale.uPerLevel();
            assertEquals(5, FluidColumn.mesh(scale, 1).size(), scale.toString());
            int fullBands = (levels + 9) / 10;
            assertEquals(4 * fullBands + 1, FluidColumn.mesh(scale, levels).size(), scale.toString());
            assertTrue(FluidColumn.mesh(scale, 0).isEmpty());
            for (int level = 1; level <= levels; level++) {
                List<Quad> quads = FluidColumn.mesh(scale, level);
                int bands = (level + 9) / 10;
                assertEquals(4 * bands + 1, quads.size(), "level=" + level + " " + scale);
                assertTrue(quads.stream().noneMatch(q -> q.axis() == 1 && q.sign() == -1), "底面应隐藏");
                List<Quad> tops = quads.stream().filter(q -> q.axis() == 1 && q.sign() == 1).toList();
                assertEquals(1, tops.size());
                assertEquals(level, tops.get(0).plane());
                assertEquals(side * side, tops.get(0).area());
                assertEquals(side, tops.get(0).width());
                assertEquals(side, tops.get(0).height());
                // 每个 quad 严格落在液面以下
                for (Quad q : quads) {
                    if (q.axis() == 0 || q.axis() == 2) {
                        int low = minY(q);
                        int high = low + yExtent(q);
                        assertTrue(low >= 0 && high <= level, "level=" + level + " quad=" + q);
                    }
                }
            }
            assertThrowsIllegal(() -> FluidColumn.mesh(scale, -1));
            assertThrowsIllegal(() -> FluidColumn.mesh(scale, levels + 1));
            assertEquals(levels, FluidColumn.heightPx(scale, cap), scale.toString());
            assertEquals(levels - 1, FluidColumn.heightPx(scale, cap - step), scale.toString());
            assertEquals(levels / 2, FluidColumn.heightPx(scale, cap / 2), scale.toString());
            assertEquals(1, FluidColumn.heightPx(scale, step), scale.toString());
            assertEquals(0, FluidColumn.heightPx(scale, step - 1), scale.toString());
            assertEquals(levels / 2, FluidColumn.heightPx(scale, cap / 2), scale.toString());
            assertEquals(FluidColumn.mesh(scale, (int) (cap / 2 / step)).size(),
                    FluidColumn.meshForAmount(scale, cap / 2).size(), scale.toString());
            assertEquals((levels + 9) / 10, IGVoxel.bandCount(scale), scale.toString());
        }
        UnitScale doubled = UnitScale.of(2);
        assertEquals(40, doubled.levels());
        assertEquals(17, FluidColumn.mesh(doubled, 40).size());
    }

    @Test
    void defaultBaseTwentyExampleAmounts() {
        // B=20,S=1：capacity 8000，20 级，每级 400 u。
        assertEquals(20, SCALE.levels());
        assertEquals(20, SCALE.sideLength());
        assertEquals(10, FluidColumn.heightPx(SCALE, 4_000));
        assertEquals(19, FluidColumn.heightPx(SCALE, 7_600));
        assertEquals(1, FluidColumn.heightPx(SCALE, 400));
        assertEquals(0, FluidColumn.heightPx(SCALE, 399));
        int expectedTopBands = (10 + 9) / 10;
        assertEquals(4 * expectedTopBands + 1, FluidColumn.meshForAmount(SCALE, 4_000).size());
        UnitScale ten = UnitScale.ofBase(10, 1);
        assertEquals(5, FluidColumn.heightPx(ten, 500)); // B=10,S=1：10 级，每级 100 u
        assertEquals(9, FluidColumn.heightPx(ten, 900));
        assertEquals(5, FluidColumn.mesh(ten, 10).size());
    }

    private static void assertThrowsIllegal(Runnable runnable) {
        boolean thrown = false;
        try {
            runnable.run();
        } catch (IllegalArgumentException expected) {
            thrown = true;
        }
        assertTrue(thrown, "应抛 IllegalArgumentException");
    }

    @Test
    void interfaceBandOnlyForConcentrationDifferenceAboveThreshold() {
        assertEquals(0.01, InterfaceBand.CONCENTRATION_DELTA, 0.0);
        assertFalse(InterfaceBand.shouldDraw(0.05, 0.06)); // 差恰 0.01 不画
        assertTrue(InterfaceBand.shouldDraw(0.05, 0.0601));
        assertTrue(InterfaceBand.shouldDraw(0.10, 0.05));
        assertFalse(InterfaceBand.shouldDraw(0.05, 0.05));
        assertFalse(InterfaceBand.shouldDraw(Double.NaN, 0.1));
        FluidCell pure = FluidCell.pure(100_000);
        FluidCell c001 = FluidCell.of(100_000, Map.of("salt", 1000L));
        FluidCell c002 = FluidCell.of(100_000, Map.of("salt", 2010L)); // 0.0201 - 0.01 = 0.0101 > 0.01
        int height = Math.toIntExact(SCALE.sideLength());
        assertNull(InterfaceBand.interfaceBand(pure, c001, SCALE, height, GreedyMesher.SIDE_FACES));
        assertNull(InterfaceBand.interfaceBand(pure, null, SCALE, height, GreedyMesher.SIDE_FACES));
        assertNull(InterfaceBand.interfaceBand(pure, FluidCell.empty(), SCALE, height, GreedyMesher.SIDE_FACES));
        assertNotNull(InterfaceBand.interfaceBand(c001, c002, SCALE, height, GreedyMesher.SIDE_FACES));
    }

    @Test
    void interfaceBandIsNarrowAndOnlyOnFreeSides() {
        for (UnitScale scale : new UnitScale[]{UnitScale.ofBase(10, 1), UnitScale.ofBase(20, 1), UnitScale.of(2)}) {
            int side = Math.toIntExact(scale.sideLength());
            List<Quad> all = InterfaceBand.band(scale, side, GreedyMesher.SIDE_FACES);
            assertEquals(4, all.size(), scale.toString());
            for (Quad q : all) {
                assertTrue(q.axis() != 1, "界面带不画顶/底盖");
                assertTrue((q.faceBit() & GreedyMesher.SIDE_FACES) != 0);
                assertEquals(2, yExtent(q), "界面带应窄于满格（2 px）");
                int low = minY(q);
                assertTrue(low >= side - 2 && low + yExtent(q) <= side, "窄带应贴在界面下方: " + q);
                assertEquals(2 * side, q.area(), scale.toString());
            }
            // 只保留自由面掩码命中的方向
            List<Quad> west = InterfaceBand.band(scale, side, GreedyMesher.FACE_WEST);
            assertEquals(1, west.size());
            assertEquals(GreedyMesher.FACE_WEST, west.get(0).faceBit());
            List<Quad> northSouth = InterfaceBand.band(scale, side,
                    GreedyMesher.FACE_NORTH | GreedyMesher.FACE_SOUTH);
            assertEquals(2, northSouth.size());
            // 自由面掩码里的上下方向会被忽略
            assertEquals(4, InterfaceBand.band(scale, side, 63).size());
            // 低液面厚度取 min(2, height)
            List<Quad> thin = InterfaceBand.band(scale, 1, GreedyMesher.SIDE_FACES);
            assertEquals(4, thin.size());
            assertEquals(1, yExtent(thin.get(0)));
            assertTrue(InterfaceBand.band(scale, 0, GreedyMesher.SIDE_FACES).isEmpty());
            assertTrue(InterfaceBand.band(scale, -3, GreedyMesher.SIDE_FACES).isEmpty());
            assertTrue(InterfaceBand.band(scale, side, 0).isEmpty());
        }
        // 贴图基础资产须 ≤32×32（R5 / §1 单文件上限）
        assertEquals(30, IGVoxel.TOP_TEXTURE_PX);
        assertEquals(30, IGVoxel.SIDE_TEXTURE_PX);
        assertTrue(IGVoxel.BASE_TEXTURE_PX <= 32);
    }

    @Test
    void modelCacheEvictsLeastRecentlyUsed() {
        ModelCache<String, Integer> cache = new ModelCache<>(2);
        cache.put("a", 1);
        cache.put("b", 2);
        assertEquals(1, cache.get("a")); // 访问 a，b 成为最久未用
        cache.put("c", 3);
        assertEquals(2, cache.size());
        assertFalse(cache.contains("b"));
        assertTrue(cache.contains("a"));
        assertTrue(cache.contains("c"));
        cache.put("a", 10);
        assertEquals(10, cache.get("a"));
        cache.put("d", 4); // 访问 a 后 c 最久未用
        assertFalse(cache.contains("c"));
        assertTrue(cache.contains("a"));
        cache.clear();
        assertEquals(0, cache.size());
        assertEquals(2, cache.capacity());
        assertThrowsIllegal(() -> new ModelCache<String, Integer>(0));
    }
}
