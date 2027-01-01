package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.GreedyMesher.Quad;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** R31 第二阶段（收集 → 排序 → 单次批量提交 → VertexWriter）纯 Java 验证。 */
class BatchSubmissionTest {

    private static final UnitScale B20 = UnitScale.ofBase(20, 1);
    private static final int TINT = 0x993366CC;
    private static final int LIGHT = 0x00F000F0;
    private static final int OVERLAY = 0x00010000;

    /** 只记录计数与最后一个顶点的 sink；热路径不分配。 */
    private static final class RecordingSink implements VertexSink {
        long vertices;
        long quads;
        float originX;
        float originY;
        float originZ;
        float pixelSize;
        float lastX;
        float lastY;
        float lastZ;
        float lastU;
        float lastV;
        float lastNx;
        float lastNy;
        float lastNz;
        int lastArgb;
        int lastLight;
        int lastOverlay;
        float firstX;
        float firstY;
        float firstZ;
        float firstU;
        float firstV;
        float firstNx;
        float firstNy;
        float firstNz;
        int firstArgb;

        @Override
        public void setCellOrigin(float x, float y, float z, float pixelSize) {
            this.originX = x;
            this.originY = y;
            this.originZ = z;
            this.pixelSize = pixelSize;
        }

        @Override
        public void vertex(float xPx, float yPx, float zPx, int argb, float u, float v,
                           int packedLight, int packedOverlay, float nx, float ny, float nz) {
            if (vertices == 0L) {
                this.firstX = xPx;
                this.firstY = yPx;
                this.firstZ = zPx;
                this.firstU = u;
                this.firstV = v;
                this.firstArgb = argb;
                this.firstNx = nx;
                this.firstNy = ny;
                this.firstNz = nz;
            }
            this.lastX = xPx;
            this.lastY = yPx;
            this.lastZ = zPx;
            this.lastArgb = argb;
            this.lastU = u;
            this.lastV = v;
            this.lastLight = packedLight;
            this.lastOverlay = packedOverlay;
            this.lastNx = nx;
            this.lastNy = ny;
            this.lastNz = nz;
            this.vertices++;
            if ((vertices & 3L) == 0L) {
                this.quads++;
            }
        }

        void reset() {
            vertices = 0L;
            quads = 0L;
        }
    }

    private static final class RecordingTarget implements FluidSubmitTarget {
        final RecordingSink sink = new RecordingSink();
        int acquires;
        int releases;

        @Override
        public VertexSink acquire() {
            acquires++;
            return sink;
        }

        @Override
        public void release() {
            releases++;
        }
    }

    private static void reset(RecordingTarget target) {
        target.acquires = 0;
        target.releases = 0;
        target.sink.reset();
    }

    /** 性能测量用的只计数 sink：不记录顶点属性，避免测试夹具开销计入提交耗时。 */
    private static final class CountingSink implements VertexSink {
        long vertices;
        long quads;

        @Override
        public void setCellOrigin(float x, float y, float z, float pixelSize) {
        }

        @Override
        public void vertex(float xPx, float yPx, float zPx, int argb, float u, float v,
                           int packedLight, int packedOverlay, float nx, float ny, float nz) {
            vertices++;
            if ((vertices & 3L) == 0L) {
                quads++;
            }
        }
    }

    private static final class CountingTarget implements FluidSubmitTarget {
        final CountingSink sink = new CountingSink();
        int acquires;
        int releases;

        @Override
        public VertexSink acquire() {
            acquires++;
            return sink;
        }

        @Override
        public void release() {
            releases++;
        }
    }

    @Test
    void fullCellWritesExpectedQuadsVerticesAndVertexAttributes() {
        FluidGeometryCache geometry = new FluidGeometryCache(B20);
        SectionCollector collector = new SectionCollector(8);
        RecordingTarget target = new RecordingTarget();
        collector.addFluid(10, 64, -5, 20, 0L, TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);

        long written = FluidBatchSubmitter.submit(geometry, collector, target, 3.5, 70.0, -2.25);

        assertEquals(9L, written, "B=20 满格 = 2 档 × 4 侧面 + 1 顶面");
        assertEquals(9L, target.sink.quads);
        assertEquals(36L, target.sink.vertices);
        assertEquals(1, target.acquires, "每帧同 RenderType 只取一次缓冲");
        assertEquals(1, target.releases, "每帧同 RenderType 只提交一次");
        assertEquals(0, collector.size(), "提交后收集器清空");
        assertEquals(10.0F - 3.5F, target.sink.originX, 0.0001F);
        assertEquals(64.0F - 70.0F, target.sink.originY, 0.0001F);
        assertEquals(-5.0F + 2.25F, target.sink.originZ, 0.0001F);
        assertEquals(1.0F / 20.0F, target.sink.pixelSize, 0.0001F);

        // 最后一个顶点是顶面的 (u1, v0)：(20, 20, 0) px，顶面 UV = (1, 0)，颜色为原始 tint。
        assertEquals(20.0F, target.sink.lastX, 0.0001F);
        assertEquals(20.0F, target.sink.lastY, 0.0001F);
        assertEquals(0.0F, target.sink.lastZ, 0.0001F);
        assertEquals(1.0F, target.sink.lastU, 0.0001F);
        assertEquals(0.0F, target.sink.lastV, 0.0001F);
        assertEquals(TINT, target.sink.lastArgb, "顶面不做侧面档位明暗");
        assertEquals(0.0F, target.sink.lastNx, 0.0001F);
        assertEquals(1.0F, target.sink.lastNy, 0.0001F);
        assertEquals(0.0F, target.sink.lastNz, 0.0001F);
        assertEquals(LIGHT, target.sink.lastLight);
        assertEquals(OVERLAY, target.sink.lastOverlay);
    }

    @Test
    void firstVertexUsesSideBrightnessUvAndNormal() {
        FluidGeometryCache geometry = new FluidGeometryCache(B20);
        SectionCollector collector = new SectionCollector(8);
        RecordingTarget target = new RecordingTarget();
        collector.addFluid(0, 0, 0, 20, 0L, TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);

        FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0);

        // 第一个 quad 是西面(-X)第一档：非标准绕序先写 (u0,v0)，即 (0,0,0) px。
        assertEquals(0.0F, target.sink.firstX, 0.0001F);
        assertEquals(0.0F, target.sink.firstY, 0.0001F);
        assertEquals(0.0F, target.sink.firstZ, 0.0001F);
        assertEquals(IGVoxel.bandColor(TINT, 0), target.sink.firstArgb);
        assertEquals(-1.0F, target.sink.firstNx, 0.0001F);
        assertEquals(0.0F, target.sink.firstNy, 0.0001F);
        assertEquals(0.0F, target.sink.firstNz, 0.0001F);
        assertEquals(0.0F, target.sink.firstU, 0.0001F);
        assertEquals(1.0F, target.sink.firstV, 0.0001F);
    }

    @Test
    void hideTopOcclusionRemainderAndInterfaceBandAreHonored() {
        FluidGeometryCache geometry = new FluidGeometryCache(B20);

        SectionCollector hide = new SectionCollector(4);
        hide.addFluid(0, 0, 0, 20, 0L, TINT, LIGHT, OVERLAY, 0, 0, 0, 0, true);
        RecordingTarget target = new RecordingTarget();
        assertEquals(8L, FluidBatchSubmitter.submit(geometry, hide, target, 0, 0, 0),
                "满格 hideTop 只剔除顶面，8 个侧面档位保留");

        SectionCollector occluded = new SectionCollector(4);
        occluded.addFluid(0, 0, 0, 20, 0L, TINT, LIGHT, OVERLAY, 0, 20, 0, 0, false);
        assertEquals(7L, FluidBatchSubmitter.submit(geometry, occluded, target, 0, 0, 0),
                "东侧整列两档都被同溶剂邻格遮挡");

        SectionCollector rem = new SectionCollector(4);
        rem.addFluid(0, 0, 0, 19, 1L, TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        long expectedRem = geometry.column(19).size() + geometry.remainder(19, 1L).size();
        assertEquals(expectedRem, FluidBatchSubmitter.submit(geometry, rem, target, 0, 0, 0),
                "1 u 余量层与整级液柱一并写出");
        assertEquals(14L, expectedRem, "19 级 = 9 quad；1 u 余量 = 5 quad");

        SectionCollector band = new SectionCollector(4);
        band.addInterfaceBand(0, 0, 0, 20, GreedyMesher.SIDE_FACES, TINT, LIGHT, OVERLAY);
        reset(target);
        assertEquals(geometry.band(20, GreedyMesher.SIDE_FACES).size(),
                FluidBatchSubmitter.submit(geometry, band, target, 0, 0, 0));
        assertEquals(4L, target.sink.quads, "界面带条目提交的是缓存的窄带四侧面");
    }

    @Test
    void collectorSortsByPassSectionAndLevelWithStableGroups() {
        SectionCollector collector = new SectionCollector(2);
        collector.addFluid(16, 0, 0, 5, 0L, TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        collector.addFluid(0, 0, 0, 9, 0L, TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        collector.addFluid(0, 0, 0, 3, 0L, TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        collector.addInterfaceBand(0, 0, 0, 4, GreedyMesher.SIDE_FACES, TINT, LIGHT, OVERLAY);
        assertTrue(collector.capacity() >= 4, "数组按需增长");

        collector.sort();

        assertEquals(SectionCollector.PASS_FLUID, collector.sortedPass(0));
        assertEquals(0L, collector.sortedSectionKey(0));
        assertEquals(3, collector.level(collector.sortedEntry(0)), "同 section 按 level 升序");
        assertEquals(9, collector.level(collector.sortedEntry(1)));
        assertEquals(SectionCollector.PASS_FLUID, collector.sortedPass(2));
        assertEquals(SectionCollector.sectionKey(16, 0, 0), collector.sortedSectionKey(2));
        assertEquals(SectionCollector.PASS_INTERFACE_BAND, collector.sortedPass(3));
        assertEquals(3, collector.sortedGroupCount(), "流体 section0、section1、界面带各一组");

        collector.clear();
        assertEquals(0, collector.size());
        assertTrue(collector.capacity() >= 4, "clear 不释放/缩容数组");

        SectionCollector unsorted = new SectionCollector(4);
        unsorted.addFluid(0, 0, 0, 1, 0L, TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        unsorted.addFluid(1, 0, 0, 1, 0L, TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        assertThrows(IllegalStateException.class, () -> unsorted.sortedEntry(0));
        assertThrows(IndexOutOfBoundsException.class, () -> unsorted.sortedEntry(2));
    }

    @Test
    void sectionKeyMatchesOnBlockSectionBoundariesIncludingNegatives() {
        assertEquals(SectionCollector.sectionKey(0, 0, 0), SectionCollector.sectionKey(15, 15, 15));
        assertNotEquals(SectionCollector.sectionKey(0, 0, 0), SectionCollector.sectionKey(16, 0, 0));
        assertNotEquals(SectionCollector.sectionKey(0, 0, 0), SectionCollector.sectionKey(0, 16, 0));
        assertNotEquals(SectionCollector.sectionKey(0, 0, 0), SectionCollector.sectionKey(0, 0, 16));
        assertEquals(SectionCollector.sectionKey(-1, 0, 0), SectionCollector.sectionKey(-16, 15, 0),
                "-1 与 -16 属于同一 section");
        assertNotEquals(SectionCollector.sectionKey(-1, 0, 0), SectionCollector.sectionKey(0, 0, 0));

        SectionCollector collector = new SectionCollector(2);
        int visible = collector.addFluidIfVisible(
                (minX, minY, minZ, maxX, maxY, maxZ) -> maxX > 0 && minX < 16,
                0, 0, 0, 5, 0L, TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        assertEquals(0, visible);
        int culled = collector.addFluidIfVisible(
                (minX, minY, minZ, maxX, maxY, maxZ) -> maxX > 100,
                0, 0, 0, 5, 0L, TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        assertEquals(-1, culled, "不可见格返回 -1 且不入队");
        assertEquals(1, collector.size());
        assertEquals(-1, collector.addInterfaceBandIfVisible(
                (minX, minY, minZ, maxX, maxY, maxZ) -> false,
                0, 0, 0, 5, GreedyMesher.SIDE_FACES, TINT, LIGHT, OVERLAY));
        assertEquals(1, collector.size());
    }

    private static int lakeLevel(int x, int z) {
        return 8 + ((x * 3 + z) % 12);
    }

    private static long lakeRemainder(int x, int z, int level) {
        if (level >= 20 || ((x + z) % 7) != 0) {
            return 0L;
        }
        return 1L + (((long) x * 5L + (long) z * 3L) % 399L);
    }

    private static void fillLake(SectionCollector collector) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int level = lakeLevel(x, z);
                long rem = lakeRemainder(x, z, level);
                int tint = TINT + x * 17 + z * 31;
                collector.addFluid(x, 64, z, level, rem, tint, LIGHT, OVERLAY, 0, 0, 0, 0, false);
            }
        }
    }

    @Test
    void sixtyStaticFramesDoNotRebuildGeometryAndKeepAllocationsUnderBudget() {
        FluidGeometryCache geometry = new FluidGeometryCache(B20);
        SectionCollector collector = new SectionCollector(256);
        RecordingTarget target = new RecordingTarget();

        // 第一帧建立全部用到的液位/余量缓存。
        fillLake(collector);
        long expected = FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0);
        assertTrue(expected > 0L);
        assertTrue(geometry.columnBuilds() > 0L);

        // JIT 预热（也验证静态帧不会触发重建）。
        for (int f = 0; f < 100; f++) {
            fillLake(collector);
            assertEquals(expected, FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0));
        }
        long columns = geometry.columnBuilds();
        long remainders = geometry.remainderBuilds();
        long bands = geometry.bandBuilds();
        reset(target);

        com.sun.management.ThreadMXBean allocationBean = null;
        java.lang.management.ThreadMXBean rawBean = ManagementFactory.getThreadMXBean();
        if (rawBean instanceof com.sun.management.ThreadMXBean bean
                && bean.isThreadAllocatedMemorySupported()) {
            if (!bean.isThreadAllocatedMemoryEnabled()) {
                bean.setThreadAllocatedMemoryEnabled(true);
            }
            allocationBean = bean;
        }
        long threadId = Thread.currentThread().getId();
        long before = allocationBean == null ? 0L : allocationBean.getThreadAllocatedBytes(threadId);

        for (int frame = 0; frame < 60; frame++) {
            fillLake(collector);
            assertEquals(expected, FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0),
                    "frame " + frame);
        }

        long after = allocationBean == null ? 0L : allocationBean.getThreadAllocatedBytes(threadId);
        assertEquals(columns, geometry.columnBuilds(), "60 帧未脏格 FluidColumn.mesh 调用 0 次");
        assertEquals(remainders, geometry.remainderBuilds(), "余量缓存零重建");
        assertEquals(bands, geometry.bandBuilds(), "界面带缓存零重建");
        assertEquals(60, target.acquires, "60 帧每帧 1 次缓冲获取");
        assertEquals(60, target.releases, "60 帧每帧 1 次提交");
        assertEquals(0, collector.size());
        if (allocationBean != null) {
            long perFrame = (after - before) / 60L;
            assertTrue(perFrame <= 2048L,
                    "渲染热路径每帧分配应 <= 2 KB，实测 " + perFrame + " B/帧");
        }
    }

    private static void fillThousand(SectionCollector collector) {
        for (int i = 0; i < 1000; i++) {
            int x = i % 40;
            int z = i / 40;
            int level = 1 + ((i * 7) % 10);
            long rem = (i % 10 == 0) ? 1L + ((i * 13) % 399) : 0L;
            int tint = TINT + (i & 0xFF);
            collector.addFluid(x, 64, z, level, rem, tint, LIGHT + (i & 3), OVERLAY, 0, 0, 0, 0, false);
        }
    }

    @Test
    void thousandVisibleCellsSubmitWithinOneMillisecond() {
        FluidGeometryCache geometry = new FluidGeometryCache(B20);
        SectionCollector collector = new SectionCollector(1024);
        CountingTarget target = new CountingTarget();

        long written = 0L;
        int warmupFrames = 600;
        for (int frame = 0; frame < warmupFrames; frame++) {
            fillThousand(collector);
            written = FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0);
        }
        assertTrue(written > 0L);
        assertEquals(0, collector.size());
        target.acquires = 0;
        target.releases = 0;
        target.sink.vertices = 0L;
        target.sink.quads = 0L;

        // 任务书 M21 验收口径是“CPU 提交 < 1 ms/帧”：优先用线程 CPU 时间，避免共享机器上
        // 其它进程抢占造成的墙钟噪声；不支持时退回 nanoTime。sink 只计数。
        java.lang.management.ThreadMXBean threadBean = ManagementFactory.getThreadMXBean();
        boolean useCpuTime = threadBean.isCurrentThreadCpuTimeSupported();
        if (useCpuTime && !threadBean.isThreadCpuTimeEnabled()) {
            try {
                threadBean.setThreadCpuTimeEnabled(true);
            } catch (RuntimeException ex) {
                useCpuTime = false;
            }
        }

        int measuredFrames = 120;
        long[] nanos = new long[measuredFrames];
        long totalQuads = 0L;
        for (int frame = 0; frame < measuredFrames; frame++) {
            fillThousand(collector);
            long start = useCpuTime ? threadBean.getCurrentThreadCpuTime() : System.nanoTime();
            long quads = FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0);
            long elapsed = (useCpuTime ? threadBean.getCurrentThreadCpuTime() : System.nanoTime()) - start;
            nanos[frame] = elapsed;
            totalQuads += quads;
            assertEquals(written, quads);
        }
        Arrays.sort(nanos);
        long median = nanos[measuredFrames / 2];
        long mean = totalQuads / measuredFrames;
        long sum = 0L;
        for (long n : nanos) {
            sum += n;
        }
        long avg = sum / measuredFrames;
        assertTrue(median < 1_000_000L,
                "1000 可见格（B=20）纯 Java 提交中位 CPU 耗时应 < 1 ms（sink 只计数），实测 median="
                        + (median / 1_000_000.0) + " ms, avg=" + (avg / 1_000_000.0)
                        + " ms, quads/frame=" + mean + ", cpuTime=" + useCpuTime);
        assertEquals(measuredFrames, target.acquires);
        assertEquals(measuredFrames, target.releases);
        assertEquals(written * 4L * measuredFrames, target.sink.vertices,
                "sink 累计写入的顶点数应与每帧 quad 数一致");
        assertEquals(written * measuredFrames, target.sink.quads);
    }

    @Test
    void fineBandThroughAddFluidLodKeepsRemainderGeometry() {
        FluidGeometryCache geometry = new FluidGeometryCache(B20);
        SectionCollector collector = new SectionCollector(4);
        RecordingTarget target = new RecordingTarget();
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_FINE, 1, 1, 1, 20, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        assertEquals(9L, FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0));
        assertEquals(1.0F / 20.0F, target.sink.pixelSize, 0.0001F);

        reset(target);
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_FINE, 1, 1, 1, 10, 123L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        long fine = FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0);
        assertTrue(fine > 5L, "band0 仍写液柱 + 1u 余量，实测 " + fine + " quads");
        assertEquals(fine, target.sink.quads);
        assertEquals(1.0F / 20.0F, target.sink.pixelSize, 0.0001F);
    }

    @Test
    void coarseBandsQuantizeOccupancyUpToWholeDisplayUnits() {
        FluidGeometryCache geometry = new FluidGeometryCache(B20);
        SectionCollector collector = new SectionCollector(4);
        RecordingTarget target = new RecordingTarget();

        // band1 (5,5,5)：3px 占用向上取整为 5px 盒。
        reset(target);
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_5, 1, 1, 1, 3, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        assertEquals(5L, FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0));
        assertEquals(5.0F, target.sink.lastY, 0.0001F, "band1：quantized height = 5px");
        assertEquals(1.0F / 20.0F, target.sink.pixelSize, 0.0001F);

        // band2 (10,10,10)：1px 占用 -> 10px。
        reset(target);
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_10, 1, 1, 1, 1, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        assertEquals(5L, FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0));
        assertEquals(10.0F, target.sink.lastY, 0.0001F, "band2：quantized height = 10px");

        // band3 (20,10,20)：6px 占用 -> 10px；x 方向仍为格边长 20px。
        reset(target);
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_20_10_20, 1, 1, 1, 6, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        assertEquals(5L, FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0));
        assertEquals(10.0F, target.sink.lastY, 0.0001F, "band3：quantized height = 10px");
        assertEquals(20.0F, target.sink.lastX, 0.0001F, "x 方向仍为格边长 20px");

        // band4 (20,20,20)：1px 占用 -> 20px 整格高；hideTop 时顶面被剔除为 4 quads。
        reset(target);
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_20, 1, 1, 1, 1, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        assertEquals(5L, FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0));
        assertEquals(20.0F, target.sink.lastY, 0.0001F, "band4：1px 占用也显示一个完整 20px 单位");
        reset(target);
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_20, 1, 1, 1, 1, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, true);
        assertEquals(4L, FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0),
                "量化盒高 == 格边长时 hideTop 才剔除顶面");

        // band5 (40s,40s,40s)：单格（组 1,1,1）时 1px 占用也向上取整为 40px 高，盒宽/深仍为 L=20px。
        reset(target);
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_40, 1, 1, 1, 1, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        assertEquals(5L, FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0));
        assertEquals(40.0F, target.sink.lastY, 0.0001F, "band5：单格 1px 占用显示 40px 单位");
        assertEquals(20.0F, target.sink.lastX, 0.0001F, "单格盒 x 方向仍为格边长 20px");
        reset(target);
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_40, 1, 1, 1, 1, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, true);
        assertEquals(4L, FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0),
                "40px 量化高度 >= 20px 格边长时 hideTop 剔除顶面");
    }

    @Test
    void groupedBandsCollapseEachGroupToOneWholeDisplayUnitBox() {
        FluidGeometryCache geometry = new FluidGeometryCache(B20);
        SectionCollector collector = new SectionCollector(16);
        RecordingTarget target = new RecordingTarget();

        // B20 band5 (40,40,40)：一组 2x2x2 格；只放 1 格非空也显示完整 40px 盒。
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_40, 2, 2, 2, 7, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        long written = FluidBatchSubmitter.submit(geometry, collector, target, 0.5, 0.5, 0.5);
        assertEquals(5L, written, "组内仅 1 格非空也合并为一个完整显示单位盒（5 quads）");
        assertEquals(5L, target.sink.quads);
        assertEquals(20L, target.sink.vertices);
        assertEquals(-0.5F, target.sink.originX, 0.0001F);
        assertEquals(-0.5F, target.sink.originY, 0.0001F);
        assertEquals(-0.5F, target.sink.originZ, 0.0001F);
        assertEquals(1.0F / 20.0F, target.sink.pixelSize, 0.0001F, "像素尺寸不再放大，盒几何本身是 40px");
        assertEquals(40.0F, target.sink.lastY, 0.0001F, "顶面高度 = gy * 格边长 = 40px");
        assertEquals(40.0F, target.sink.lastX, 0.0001F, "顶面宽 = gx * 格边长 = 40px");
        assertEquals(1, target.acquires);
        assertEquals(1, target.releases);
        assertEquals(0, collector.size());

        // 同组多格（不同液位/遮挡属性）只写一个盒，高度固定为整显示单位。
        reset(target);
        for (int i = 0; i < 4; i++) {
            collector.addFluidLod(i & 1, (i >> 1) & 1, i & 1, DistanceLod.BAND_40, 2, 2, 2,
                    1 + i * 7, 0L, TINT, LIGHT, OVERLAY, i == 0 ? 20 : 0, 0, 0, 0, false);
        }
        assertEquals(5L, FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0),
                "同组 4 格去重为一个 5 quad 盒（不再逐格回退）");
        assertEquals(40.0F, target.sink.lastY, 0.0001F);

        // 组边界对齐：x=2 属于下一组，所以两个组 -> 10 quads。
        reset(target);
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_40, 2, 2, 2, 20, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        collector.addFluidLod(1, 1, 1, DistanceLod.BAND_40, 2, 2, 2, 20, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        collector.addFluidLod(2, 0, 0, DistanceLod.BAND_40, 2, 2, 2, 20, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        assertEquals(10L, FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0),
                "两组 -> 2 个盒 = 10 quads");
    }

    @Test
    void anisotropicDisplayUnitsMergeOnlyTheLongAxes() {
        UnitScale b10 = UnitScale.ofBase(10, 1);
        FluidGeometryCache geometry = new FluidGeometryCache(b10);
        SectionCollector collector = new SectionCollector(8);
        RecordingTarget target = new RecordingTarget();

        // B=10,S=1 band3 = (20,10,20)：L=10，x/z 合并 2 格、y 不合并；盒尺寸 20 x 10 x 20 px。
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_20_10_20, 2, 1, 2, 3, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        collector.addFluidLod(1, 0, 1, DistanceLod.BAND_20_10_20, 2, 1, 2, 9, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        assertEquals(5L, FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0),
                "20x10x20 组盒（同组两格去重）");
        assertEquals(1.0F / 10.0F, target.sink.pixelSize, 0.0001F);
        assertEquals(10.0F, target.sink.lastY, 0.0001F, "高 = gy * L = 10px");
        assertEquals(20.0F, target.sink.lastX, 0.0001F, "宽 = gx * L = 20px");

        // 直接检查 20x10x20 盒几何：3 个轴的尺寸分别是 20/10/20 px。
        java.util.List<Quad> box = geometry.box(20, 10, 20);
        assertEquals(5, box.size());
        for (Quad q : box) {
            if (q.axis() == 0) {
                assertTrue(q.plane() == 0 || q.plane() == 20, "东/西面在 x=0/20，实测 " + q.plane());
                assertEquals(10, q.width(), "侧面高 10px");
                assertEquals(20, q.height(), "侧面深 20px");
            } else if (q.axis() == 2) {
                assertTrue(q.plane() == 0 || q.plane() == 20, "南/北面在 z=0/20，实测 " + q.plane());
                assertEquals(20, q.width(), "侧面宽 20px");
                assertEquals(10, q.height(), "侧面高 10px");
            } else {
                assertEquals(1, q.sign());
                assertEquals(10, q.plane(), "顶面 y=10");
                assertEquals(20, q.width());
                assertEquals(20, q.height());
            }
        }

        // B=60,S=1 band5 (40,40,40) 未超过边长 60：不合并，量化后是 60x40x60 的单格盒。
        FluidGeometryCache wide = new FluidGeometryCache(UnitScale.ofBase(60, 1));
        reset(target);
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_40, 1, 1, 1, 1, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        assertEquals(5L, FluidBatchSubmitter.submit(wide, collector, target, 0.0, 0.0, 0.0));
        assertEquals(1.0F / 60.0F, target.sink.pixelSize, 0.0001F);
        assertEquals(40.0F, target.sink.lastY, 0.0001F, "40px 量化高度，小于格边长 60px");
    }

    @Test
    void coarseSingleCellOcclusionSkipsCoveredSides() {
        FluidGeometryCache geometry = new FluidGeometryCache(B20);
        SectionCollector collector = new SectionCollector(4);
        RecordingTarget target = new RecordingTarget();
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_5, 1, 1, 1, 3, 0L,
                TINT, LIGHT, OVERLAY, 5, 5, 0, 0, false);
        assertEquals(3L, FluidBatchSubmitter.submit(geometry, collector, target, 0.0, 0.0, 0.0),
                "5 quads - 西/东两面遮挡 = 3 quads");
        assertEquals(5.0F, target.sink.lastY, 0.0001F);
    }

    @Test
    void collectorSortsByLodThenGroupKeyWithinSection() {
        SectionCollector collector = new SectionCollector(8);
        collector.addFluidLod(1, 0, 0, DistanceLod.BAND_40, 2, 2, 2, 20, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        collector.addFluid(0, 0, 0, 5, 0L, TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_20_10_20, 1, 1, 1, 3, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        collector.addFluidLod(0, 0, 0, DistanceLod.BAND_40, 2, 2, 2, 20, 0L,
                TINT, LIGHT, OVERLAY, 0, 0, 0, 0, false);
        collector.sort();

        assertEquals(DistanceLod.BAND_FINE, collector.lod(collector.sortedEntry(0)));
        assertEquals(DistanceLod.BAND_20_10_20, collector.lod(collector.sortedEntry(1)));
        assertEquals(DistanceLod.BAND_40, collector.lod(collector.sortedEntry(2)));
        assertEquals(DistanceLod.BAND_40, collector.lod(collector.sortedEntry(3)));
        assertEquals(1, collector.groupX(collector.sortedEntry(0)));
        assertEquals(2, collector.groupX(collector.sortedEntry(2)));
        assertEquals(2, collector.groupY(collector.sortedEntry(2)));
        assertEquals(2, collector.groupZ(collector.sortedEntry(2)));
        assertEquals(collector.groupKey(collector.sortedEntry(2)),
                collector.groupKey(collector.sortedEntry(3)), "同组合并条目相邻");
        assertEquals(SectionCollector.sectionKey(1, 0, 0), SectionCollector.sectionKey(0, 0, 0));
    }
}
