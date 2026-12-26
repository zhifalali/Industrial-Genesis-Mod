package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.render.GreedyMesher.Quad;

import java.util.List;
import java.util.Objects;

/**
 * R31 纯 Java 帧末提交核心：排序收集器中的条目，对同一 RenderType 只调用一次
 * {@link FluidSubmitTarget#acquire()} 与一次 {@link FluidSubmitTarget#release()}，
 * 按 section 顺序把每个可见格的缓存几何经 {@link VertexWriter} 写入同一 sink。
 * <p>热路径不创建对象（不装箱、不建 Map、不复制 quad 列表），只做数组/列表索引访问。
 * 客户端 {@code FluidRenderBatch} 与单元测试共用本类，保证测试覆盖的就是实际提交循环。</p>
 * <p>距离 LOD（显示单位表见 {@link DistanceLod}）：精细档 {@link DistanceLod#BAND_FINE} 仍走
 * 原液柱 + 1u 余量 + 界面带；粗粒度档按量化盒写 5 个 quad。需要跨格合并（显示单位大于格边长 L）
 * 的档位把同组条目去重为一个完整的显示单位盒（不足一单位也显示一单位）；其余档位每格
 * 写一个按 y 轴显示单位向上取整的盒。</p>
 */
public final class FluidBatchSubmitter {

    private FluidBatchSubmitter() {
    }

    /**
     * 提交本帧收集到的全部条目并清空收集器。
     *
     * @param originX/originY/originZ 相机世界坐标（方块）；格原点写入为 (格坐标 - 相机坐标)
     * @return 实际写入的 quad 数
     */
    public static long submit(FluidGeometryCache geometry, SectionCollector collector,
                              FluidSubmitTarget target, double originX,
                              double originY, double originZ) {
        Objects.requireNonNull(geometry, "geometry");
        Objects.requireNonNull(collector, "collector");
        Objects.requireNonNull(target, "target");
        int size = collector.size();
        if (size == 0) {
            collector.clear();
            return 0L;
        }
        collector.sort();
        VertexSink sink = target.acquire();
        int cellSide = geometry.side();
        int topWidth = geometry.topWidth();
        int sideHeight = geometry.sideHeight();
        float pixelSize = geometry.pixelSize();
        long written = 0L;
        try {
            int n = 0;
            while (n < size) {
                int i = collector.sortedEntry(n);
                int lod = collector.lod(i);
                int x = collector.x(i);
                int y = collector.y(i);
                int z = collector.z(i);
                int tint = collector.tint(i);
                int light = collector.packedLight(i);
                int overlay = collector.packedOverlay(i);
                if (lod == DistanceLod.BAND_FINE) {
                    sink.setCellOrigin((float) (x - originX), (float) (y - originY),
                            (float) (z - originZ), pixelSize);
                    if (collector.pass(i) == SectionCollector.PASS_FLUID) {
                        int level = collector.level(i);
                        List<Quad> main = geometry.column(level);
                        written += VertexWriter.writeQuads(sink, main, tint, light, overlay,
                                topWidth, sideHeight,
                                collector.occludeWest(i), collector.occludeEast(i),
                                collector.occludeNorth(i), collector.occludeSouth(i),
                                collector.hideTop(i));
                        long remainder = collector.remainder(i);
                        if (remainder > 0L) {
                            List<Quad> extra = geometry.remainder(level, remainder);
                            written += VertexWriter.writeQuads(sink, extra, tint, light, overlay,
                                    topWidth, sideHeight,
                                    collector.occludeWest(i), collector.occludeEast(i),
                                    collector.occludeNorth(i), collector.occludeSouth(i),
                                    collector.hideTop(i));
                        }
                    } else {
                        List<Quad> band = geometry.band(collector.level(i),
                                collector.freeSideMask(i));
                        written += VertexWriter.writeQuads(sink, band, tint, light, overlay,
                                topWidth, sideHeight, 0, 0, 0, 0, false);
                    }
                    n++;
                    continue;
                }
                int gx = collector.groupX(i);
                int gy = collector.groupY(i);
                int gz = collector.groupZ(i);
                if (gx > 1 || gy > 1 || gz > 1) {
                    long groupKey = collector.groupKey(i);
                    // 整组显示一个完整显示单位盒（高度 = gy 个格边长），组内任一格非空即显示；
                    // 组内容高度不再参与，因为“不足一单位也显示一单位”。
                    int heightPx = gy * cellSide;
                    int runEnd = n + 1;
                    while (runEnd < size) {
                        int j = collector.sortedEntry(runEnd);
                        if (collector.lod(j) != lod || collector.groupX(j) != gx
                                || collector.groupY(j) != gy || collector.groupZ(j) != gz
                                || collector.groupKey(j) != groupKey) {
                            break;
                        }
                        runEnd++;
                    }
                    int minX = Math.floorDiv(x, gx) * gx;
                    int minY = Math.floorDiv(y, gy) * gy;
                    int minZ = Math.floorDiv(z, gz) * gz;
                    int widthPx = gx * cellSide;
                    int depthPx = gz * cellSide;
                    sink.setCellOrigin((float) (minX - originX), (float) (minY - originY),
                            (float) (minZ - originZ), pixelSize);
                    List<Quad> box = geometry.box(widthPx, heightPx, depthPx);
                    written += VertexWriter.writeQuads(sink, box, tint, light, overlay,
                            widthPx, heightPx, 0, 0, 0, 0, collector.hideTop(i));
                    n = runEnd;
                    continue;
                }
                int heightPx = DistanceLod.quantizedHeight(collector.level(i),
                        DistanceLod.unitY(geometry.scale(), lod));
                sink.setCellOrigin((float) (x - originX), (float) (y - originY),
                        (float) (z - originZ), pixelSize);
                List<Quad> box = geometry.box(cellSide, heightPx, cellSide);
                written += VertexWriter.writeQuads(sink, box, tint, light, overlay,
                        cellSide, heightPx,
                        collector.occludeWest(i), collector.occludeEast(i),
                        collector.occludeNorth(i), collector.occludeSouth(i),
                        collector.hideTop(i));
                n++;
            }
        } finally {
            collector.clear();
            target.release();
        }
        return written;
    }
}
