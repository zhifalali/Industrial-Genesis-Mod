package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.render.GreedyMesher.Quad;

import java.util.List;

/**
 * R31 顶点写入器：把已缓存的 {@link Quad} 列表按既有 BER 规则（绕序、UV、tint、每 10 级
 * ±3% 明度、邻格遮挡、顶面剔除）直接写入 {@link VertexSink}。
 * <p>热路径只做原始类型运算、按索引遍历 {@code List<Quad>}（不使用 enhanced-for，避免
 * 每格创建迭代器），不装箱、不建 Map、不合并流、不复制几何。</p>
 */
public final class VertexWriter {

    private VertexWriter() {
    }

    /**
     * 写入一组 quad，返回实际写出的 quad 数。
     *
     * @param tint       顶点色（含 alpha）；顶面直接使用，侧面按 quad 档位做 ±3% 明度
     * @param topWidth   顶面 / 侧面宽度（px）
     * @param sideHeight 液柱总高度（px = levels）
     * @param occludeWest/East/North/South 邻格同溶剂已占据的高度（px）；0 表示不遮挡
     * @param hideTop    是否剔除位于 y = sideHeight 的整格顶面（未满格液面不受影响）
     */
    public static int writeQuads(VertexSink sink, List<Quad> quads, int tint,
                                 int packedLight, int packedOverlay,
                                 int topWidth, int sideHeight,
                                 int occludeWest, int occludeEast,
                                 int occludeNorth, int occludeSouth,
                                 boolean hideTop) {
        int written = 0;
        int size = quads.size();
        for (int i = 0; i < size; i++) {
            Quad q = quads.get(i);
            int axis = q.axis();
            int sign = q.sign();
            if (axis == 1) {
                if (sign > 0 && hideTop && q.plane() == sideHeight) {
                    continue;
                }
            } else {
                int occlude;
                int yTop;
                if (axis == 0) {
                    occlude = sign < 0 ? occludeWest : occludeEast;
                    yTop = q.u0() + q.width();
                } else {
                    occlude = sign < 0 ? occludeNorth : occludeSouth;
                    yTop = q.v0() + q.height();
                }
                if (yTop <= occlude) {
                    continue;
                }
            }
            // 顶面统一 tint；侧面按每 10 级一档（quad.material 即档位）做 ±3% 明度阶梯。
            int quadTint = axis == 1 ? tint : IGVoxel.bandColor(tint, q.material());
            int u0 = q.u0();
            int v0 = q.v0();
            int u1 = u0 + q.width();
            int v1 = v0 + q.height();
            boolean standard = axis == 2
                    || (axis == 0 && sign > 0)
                    || (axis == 1 && sign < 0);
            float nx = axis == 0 ? sign : 0.0F;
            float ny = axis == 1 ? sign : 0.0F;
            float nz = axis == 2 ? sign : 0.0F;
            if (standard) {
                vertex(sink, axis, q.plane(), u0, v0, quadTint, packedLight, packedOverlay,
                        nx, ny, nz, topWidth, sideHeight);
                vertex(sink, axis, q.plane(), u1, v0, quadTint, packedLight, packedOverlay,
                        nx, ny, nz, topWidth, sideHeight);
                vertex(sink, axis, q.plane(), u1, v1, quadTint, packedLight, packedOverlay,
                        nx, ny, nz, topWidth, sideHeight);
                vertex(sink, axis, q.plane(), u0, v1, quadTint, packedLight, packedOverlay,
                        nx, ny, nz, topWidth, sideHeight);
            } else {
                vertex(sink, axis, q.plane(), u0, v0, quadTint, packedLight, packedOverlay,
                        nx, ny, nz, topWidth, sideHeight);
                vertex(sink, axis, q.plane(), u0, v1, quadTint, packedLight, packedOverlay,
                        nx, ny, nz, topWidth, sideHeight);
                vertex(sink, axis, q.plane(), u1, v1, quadTint, packedLight, packedOverlay,
                        nx, ny, nz, topWidth, sideHeight);
                vertex(sink, axis, q.plane(), u1, v0, quadTint, packedLight, packedOverlay,
                        nx, ny, nz, topWidth, sideHeight);
            }
            written++;
        }
        return written;
    }

    private static void vertex(VertexSink sink, int axis, int plane,
                               int u, int v, int argb,
                               int packedLight, int packedOverlay,
                               float nx, float ny, float nz,
                               int topWidth, int sideHeight) {
        float xPx;
        float yPx;
        float zPx;
        switch (axis) {
            case 0 -> {
                xPx = plane;
                yPx = u;
                zPx = v;
            }
            case 1 -> {
                xPx = u;
                yPx = plane;
                zPx = v;
            }
            default -> {
                xPx = u;
                yPx = v;
                zPx = plane;
            }
        }
        float tu;
        float tv;
        if (axis == 1) {
            tu = xPx / (float) topWidth;
            tv = zPx / (float) topWidth;
        } else if (axis == 0) {
            tu = zPx / (float) topWidth;
            tv = 1.0F - yPx / (float) sideHeight;
        } else {
            tu = xPx / (float) topWidth;
            tv = 1.0F - yPx / (float) sideHeight;
        }
        sink.vertex(xPx, yPx, zPx, argb, tu, tv, packedLight, packedOverlay, nx, ny, nz);
    }
}
