package io.github.zhifalali.lib.solid;

import io.github.zhifalali.lib.sim.Direction;

import java.util.Arrays;
import java.util.Objects;

/**
 * R0 格内腔室划分：由固定固体占用位图现场 6 连通 flood fill 得到，仅作为缓存，不落盘。
 *
 * <p>空位图（无固定固体）为零成本退化：不分配逐体素数组、单腔室 0、容量 L³。
 * 每面 {@code L²} 个体素保存所属腔室 id（-1=该边界体素是固体），对面映射使用
 * 同一组 (u,v) 参数：DOWN/UP 用 (x,z)，NORTH/SOUTH 用 (x,y)，WEST/EAST 用 (z,y)。</p>
 */
public final class ChamberLayout {

    private final int side;
    private final int volume;
    private final int chamberCount;
    /** null 仅出现在空位图退化情形：所有自由体素都属于腔室 0。 */
    private final int[] voxelToChamber;
    private final int[] chamberVolumes;
    /** null 仅出现在空位图退化情形：所有面体素都属于腔室 0。 */
    private final int[] faceChambers;
    private final VoxelMask mask;

    private ChamberLayout(int side, int volume, int chamberCount, int[] voxelToChamber,
                          int[] chamberVolumes, int[] faceChambers, VoxelMask mask) {
        this.side = side;
        this.volume = volume;
        this.chamberCount = chamberCount;
        this.voxelToChamber = voxelToChamber;
        this.chamberVolumes = chamberVolumes;
        this.faceChambers = faceChambers;
        this.mask = mask;
    }

    public static ChamberLayout analyze(int side, VoxelMask mask) {
        Objects.requireNonNull(mask, "mask");
        if (mask.side() != side) {
            throw new IllegalArgumentException("mask side " + mask.side() + " != side " + side);
        }
        int volume = mask.volume();
        if (mask.isEmpty()) {
            return new ChamberLayout(side, volume, 1, null, new int[]{volume}, null, mask);
        }

        int[] voxel = new int[volume];
        int freeCount = 0;
        for (int idx = 0; idx < volume; idx++) {
            if (mask.getAt(idx)) {
                voxel[idx] = -1;
            } else {
                voxel[idx] = -2;
                freeCount++;
            }
        }
        int[] volumes = new int[Math.max(1, freeCount)];
        int[] stack = new int[Math.max(1, freeCount)];
        int count = 0;
        int layer = side * side;
        for (int start = 0; start < volume; start++) {
            if (voxel[start] != -2) {
                continue;
            }
            int chamber = count++;
            int top = 0;
            stack[top++] = start;
            voxel[start] = chamber;
            int vol = 0;
            while (top > 0) {
                int idx = stack[--top];
                vol++;
                int x = idx % side;
                int z = (idx / side) % side;
                int y = idx / layer;
                if (x > 0) {
                    top = push(voxel, stack, top, idx - 1, chamber);
                }
                if (x + 1 < side) {
                    top = push(voxel, stack, top, idx + 1, chamber);
                }
                if (z > 0) {
                    top = push(voxel, stack, top, idx - side, chamber);
                }
                if (z + 1 < side) {
                    top = push(voxel, stack, top, idx + side, chamber);
                }
                if (y > 0) {
                    top = push(voxel, stack, top, idx - layer, chamber);
                }
                if (y + 1 < side) {
                    top = push(voxel, stack, top, idx + layer, chamber);
                }
            }
            volumes[chamber] = vol;
        }
        int[] chamberVolumes = Arrays.copyOf(volumes, count);

        int faceSize = side * side;
        int[] faces = new int[Direction.values().length * faceSize];
        for (Direction direction : Direction.values()) {
            int ordinal = direction.ordinal();
            for (int v = 0; v < side; v++) {
                for (int u = 0; u < side; u++) {
                    int x;
                    int y;
                    int z;
                    switch (direction) {
                        case DOWN -> {
                            x = u;
                            y = 0;
                            z = v;
                        }
                        case UP -> {
                            x = u;
                            y = side - 1;
                            z = v;
                        }
                        case NORTH -> {
                            x = u;
                            y = v;
                            z = 0;
                        }
                        case SOUTH -> {
                            x = u;
                            y = v;
                            z = side - 1;
                        }
                        case WEST -> {
                            x = 0;
                            y = v;
                            z = u;
                        }
                        case EAST -> {
                            x = side - 1;
                            y = v;
                            z = u;
                        }
                        default -> throw new IllegalStateException("unknown direction " + direction);
                    }
                    faces[(ordinal * side + v) * side + u] = voxel[VoxelMask.index(side, x, y, z)];
                }
            }
        }
        return new ChamberLayout(side, volume, count, voxel, chamberVolumes, faces, mask);
    }

    private static int push(int[] voxel, int[] stack, int top, int idx, int chamber) {
        if (voxel[idx] == -2) {
            voxel[idx] = chamber;
            stack[top++] = idx;
        }
        return top;
    }

    public int side() {
        return side;
    }

    public int volume() {
        return volume;
    }

    public int chamberCount() {
        return chamberCount;
    }

    public VoxelMask mask() {
        return mask;
    }

    public boolean isDegenerate() {
        return voxelToChamber == null;
    }

    public int chamberAt(int x, int y, int z) {
        return chamberAtIndex(VoxelMask.index(side, x, y, z));
    }

    /** 按体素线性下标（(y·L+z)·L+x）查询腔室；固体体素返回 -1。 */
    public int chamberAtIndex(int index) {
        if (index < 0 || index >= volume) {
            throw new IllegalArgumentException("voxel index out of bounds: " + index);
        }
        return voxelToChamber == null ? 0 : voxelToChamber[index];
    }

    public int chamberVolume(int chamberId) {
        checkChamber(chamberId);
        return chamberVolumes[chamberId];
    }

    /** 边界体素所属腔室；-1 表示该边界体素本身是固定固体。 */
    public int chamberAtFace(Direction direction, int u, int v) {
        Objects.requireNonNull(direction, "direction");
        if (u < 0 || u >= side || v < 0 || v >= side) {
            throw new IllegalArgumentException("face coordinate out of bounds: u=" + u + ", v=" + v);
        }
        if (faceChambers == null) {
            return 0;
        }
        return faceChambers[(direction.ordinal() * side + v) * side + u];
    }

    private void checkChamber(int chamberId) {
        if (chamberId < 0 || chamberId >= chamberCount) {
            throw new IllegalArgumentException("chamber id out of range: " + chamberId
                    + " (count " + chamberCount + ")");
        }
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof ChamberLayout other
                && side == other.side && mask.equals(other.mask));
    }

    @Override
    public int hashCode() {
        return 31 * side + mask.hashCode();
    }

    @Override
    public String toString() {
        return "ChamberLayout[side=" + side + ", chambers=" + chamberCount
                + ", solidVoxels=" + mask.bitCount() + "]";
    }
}
