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
        int size = quads.size();
        if (size == 0) {
            return 0;
        }
        // 每格只求一次倒数并缓存同档位颜色，避免每个顶点重复除法、每个 quad 重复算明度。
        float invTop = 1.0F / (float) topWidth;
        float invSide = 1.0F / (float) sideHeight;
        int cachedMaterial = -1;
        int cachedBandColor = 0;
        int written = 0;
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
            int quadTint;
            if (axis == 1) {
                quadTint = tint;
            } else {
                int material = q.material();
                if (material == cachedMaterial) {
                    quadTint = cachedBandColor;
                } else {
                    quadTint = IGVoxel.bandColor(tint, material);
                    cachedMaterial = material;
                    cachedBandColor = quadTint;
                }
            }
            int plane = q.plane();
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
            if (axis == 0) {
                // x=plane, y=u, z=v; tu=z/top, tv=1-y/side
                float x = plane;
                float tu0 = v0 * invTop;
                float tu1 = v1 * invTop;
                float tv0 = 1.0F - u0 * invSide;
                float tv1 = 1.0F - u1 * invSide;
                if (standard) {
                    sink.vertex(x, u0, v0, quadTint, tu0, tv0, packedLight, packedOverlay, nx, ny, nz);
                    sink.vertex(x, u1, v0, quadTint, tu0, tv1, packedLight, packedOverlay, nx, ny, nz);
                    sink.vertex(x, u1, v1, quadTint, tu1, tv1, packedLight, packedOverlay, nx, ny, nz);
                    sink.vertex(x, u0, v1, quadTint, tu1, tv0, packedLight, packedOverlay, nx, ny, nz);
                } else {
                    sink.vertex(x, u0, v0, quadTint, tu0, tv0, packedLight, packedOverlay, nx, ny, nz);
                    sink.vertex(x, u0, v1, quadTint, tu1, tv0, packedLight, packedOverlay, nx, ny, nz);
                    sink.vertex(x, u1, v1, quadTint, tu1, tv1, packedLight, packedOverlay, nx, ny, nz);
                    sink.vertex(x, u1, v0, quadTint, tu0, tv1, packedLight, packedOverlay, nx, ny, nz);
                }
            } else if (axis == 1) {
                // x=u, y=plane, z=v; tu=u/top, tv=v/top
                float y = plane;
                float tu0 = u0 * invTop;
                float tu1 = u1 * invTop;
                float tv0 = v0 * invTop;
                float tv1 = v1 * invTop;
                if (standard) {
                    sink.vertex(u0, y, v0, quadTint, tu0, tv0, packedLight, packedOverlay, nx, ny, nz);
                    sink.vertex(u1, y, v0, quadTint, tu1, tv0, packedLight, packedOverlay, nx, ny, nz);
                    sink.vertex(u1, y, v1, quadTint, tu1, tv1, packedLight, packedOverlay, nx, ny, nz);
                    sink.vertex(u0, y, v1, quadTint, tu0, tv1, packedLight, packedOverlay, nx, ny, nz);
                } else {
                    sink.vertex(u0, y, v0, quadTint, tu0, tv0, packedLight, packedOverlay, nx, ny, nz);
                    sink.vertex(u0, y, v1, quadTint, tu0, tv1, packedLight, packedOverlay, nx, ny, nz);
                    sink.vertex(u1, y, v1, quadTint, tu1, tv1, packedLight, packedOverlay, nx, ny, nz);
                    sink.vertex(u1, y, v0, quadTint, tu1, tv0, packedLight, packedOverlay, nx, ny, nz);
                }
            } else {
                // x=u, y=v, z=plane; tu=u/top, tv=1-v/side；axis2 始终为标准绕序
                float z = plane;
                float tu0 = u0 * invTop;
                float tu1 = u1 * invTop;
                float tv0 = 1.0F - v0 * invSide;
                float tv1 = 1.0F - v1 * invSide;
                sink.vertex(u0, v0, z, quadTint, tu0, tv0, packedLight, packedOverlay, nx, ny, nz);
                sink.vertex(u1, v0, z, quadTint, tu1, tv0, packedLight, packedOverlay, nx, ny, nz);
                sink.vertex(u1, v1, z, quadTint, tu1, tv1, packedLight, packedOverlay, nx, ny, nz);
                sink.vertex(u0, v1, z, quadTint, tu0, tv1, packedLight, packedOverlay, nx, ny, nz);
            }
            written++;
        }
        return written;
    }
}
