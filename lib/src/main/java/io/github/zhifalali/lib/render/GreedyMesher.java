package io.github.zhifalali.lib.render;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * 体素暴露面 greedy 合并网格器（§15.3 B 方案）：只输出面向空/异材质的可见面，
 * 同材质共面按最大矩形合并。六向位图与四邻隐藏掩码共用 {@link #faceBit(int, int)}。
 */
public final class GreedyMesher {

    public static final int FACE_WEST = 1 << 0;  // -X
    public static final int FACE_EAST = 1 << 1;  // +X
    public static final int FACE_DOWN = 1 << 2;  // -Y
    public static final int FACE_UP = 1 << 3;    // +Y
    public static final int FACE_NORTH = 1 << 4; // -Z
    public static final int FACE_SOUTH = 1 << 5; // +Z
    public static final int SIDE_FACES = FACE_WEST | FACE_EAST | FACE_NORTH | FACE_SOUTH;

    private GreedyMesher() {
    }

    /** 一个合并后的四边形面：面所在平面 axis=plane，法线 sign；u/v 为面内坐标，width/height 为合并尺寸。 */
    public record Quad(int axis, int sign, int plane, int u0, int v0, int width, int height, int material) {

        public Quad {
            if (axis < 0 || axis > 2) {
                throw new IllegalArgumentException("axis must be 0..2, got " + axis);
            }
            if (sign != -1 && sign != 1) {
                throw new IllegalArgumentException("sign must be -1 or +1, got " + sign);
            }
            if (plane < 0) {
                throw new IllegalArgumentException("plane must be >= 0, got " + plane);
            }
            if (u0 < 0 || v0 < 0 || width <= 0 || height <= 0) {
                throw new IllegalArgumentException("invalid quad extent");
            }
            if (material < 0) {
                throw new IllegalArgumentException("material must be >= 0, got " + material);
            }
        }

        /** 面内 u 方向对应的世界轴：axis0→y、axis1→x、axis2→x。 */
        public int uAxis() {
            return GreedyMesher.uAxis(axis);
        }

        /** 面内 v 方向对应的世界轴：axis0→z、axis1→z、axis2→y。 */
        public int vAxis() {
            return GreedyMesher.vAxis(axis);
        }

        public int maxU() {
            return u0 + width;
        }

        public int maxV() {
            return v0 + height;
        }

        public long area() {
            return (long) width * (long) height;
        }

        public int faceBit() {
            return GreedyMesher.faceBit(axis, sign);
        }
    }

    /** 六向位：axis 0/1/2 的负向为 1<<(2a)，正向为 1<<(2a+1)。 */
    public static int faceBit(int axis, int sign) {
        if (axis < 0 || axis > 2) {
            throw new IllegalArgumentException("axis must be 0..2, got " + axis);
        }
        if (sign != -1 && sign != 1) {
            throw new IllegalArgumentException("sign must be -1 or +1, got " + sign);
        }
        return 1 << (axis * 2 + (sign > 0 ? 1 : 0));
    }

    public static int uAxis(int axis) {
        return axis == 0 ? 1 : 0;
    }

    public static int vAxis(int axis) {
        return axis == 2 ? 1 : 2;
    }

    public static List<Quad> mesh(VoxelVolume volume) {
        return mesh(volume, 0);
    }

    /**
     * 生成网格；{@code hiddenBoundaryMask} 中的面位表示该卷边界外侧面不输出
     * （例如流体格底面与下方方块贴合、界面带只画自由面）。
     */
    public static List<Quad> mesh(VoxelVolume volume, int hiddenBoundaryMask) {
        Objects.requireNonNull(volume, "volume");
        int sx = volume.sizeX();
        int sy = volume.sizeY();
        int sz = volume.sizeZ();
        if (sx < 0 || sy < 0 || sz < 0) {
            throw new IllegalArgumentException("negative volume size");
        }
        int[] dims = {sx, sy, sz};
        List<Quad> out = new ArrayList<>();
        for (int axis = 0; axis < 3; axis++) {
            int sizeAxis = dims[axis];
            if (sizeAxis == 0) {
                continue;
            }
            int uA = uAxis(axis);
            int vA = vAxis(axis);
            int uSize = dims[uA];
            int vSize = dims[vA];
            if (uSize == 0 || vSize == 0) {
                continue;
            }
            for (int signIndex = 0; signIndex < 2; signIndex++) {
                int sign = signIndex == 0 ? -1 : 1;
                for (int plane = 0; plane <= sizeAxis; plane++) {
                    boolean outer = (plane == 0 && sign == -1) || (plane == sizeAxis && sign == 1);
                    if (outer && (hiddenBoundaryMask & faceBit(axis, sign)) != 0) {
                        continue;
                    }
                    int[] mask = new int[uSize * vSize];
                    Arrays.fill(mask, -1);
                    for (int v = 0; v < vSize; v++) {
                        for (int u = 0; u < uSize; u++) {
                            int a = plane > 0
                                    ? materialAt(volume, axis, plane - 1, uA, u, vA, v)
                                    : -1;
                            int b = plane < sizeAxis
                                    ? materialAt(volume, axis, plane, uA, u, vA, v)
                                    : -1;
                            int m = -1;
                            if (sign > 0) {
                                if (a >= 0 && b != a) {
                                    m = a;
                                }
                            } else if (b >= 0 && a != b) {
                                m = b;
                            }
                            if (m >= 0) {
                                mask[u + v * uSize] = m;
                            }
                        }
                    }
                    emitGreedy(out, axis, sign, plane, mask, uSize, vSize);
                }
            }
        }
        return List.copyOf(out);
    }

    private static void emitGreedy(List<Quad> out, int axis, int sign, int plane,
                                   int[] mask, int uSize, int vSize) {
        for (int v = 0; v < vSize; v++) {
            for (int u = 0; u < uSize; u++) {
                int m = mask[u + v * uSize];
                if (m < 0) {
                    continue;
                }
                int w = 1;
                while (u + w < uSize && mask[u + w + v * uSize] == m) {
                    w++;
                }
                int h = 1;
                outer:
                while (v + h < vSize) {
                    for (int dx = 0; dx < w; dx++) {
                        if (mask[u + dx + (v + h) * uSize] != m) {
                            break outer;
                        }
                    }
                    h++;
                }
                for (int dv = 0; dv < h; dv++) {
                    for (int du = 0; du < w; du++) {
                        mask[u + du + (v + dv) * uSize] = -1;
                    }
                }
                out.add(new Quad(axis, sign, plane, u, v, w, h, m));
                u += w - 1;
            }
        }
    }

    private static int materialAt(VoxelVolume volume, int axis, int coordAxis,
                                  int uA, int u, int vA, int v) {
        int[] coords = new int[3];
        coords[axis] = coordAxis;
        coords[uA] = u;
        coords[vA] = v;
        return volume.materialAt(coords[0], coords[1], coords[2]);
    }
}
