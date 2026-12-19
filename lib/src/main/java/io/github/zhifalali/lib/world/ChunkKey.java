package io.github.zhifalali.lib.world;

import io.github.zhifalali.lib.sim.CellPos;

/** 区块坐标（16×16 列，含全高度）。 */
public record ChunkKey(int cx, int cz) {

    public static final int CHUNK_SIZE = 16;

    public static ChunkKey of(CellPos pos) {
        return new ChunkKey(Math.floorDiv(pos.x(), CHUNK_SIZE), Math.floorDiv(pos.z(), CHUNK_SIZE));
    }

    public int localX(CellPos pos) {
        return Math.floorMod(pos.x(), CHUNK_SIZE);
    }

    public int localZ(CellPos pos) {
        return Math.floorMod(pos.z(), CHUNK_SIZE);
    }

    public boolean contains(CellPos pos) {
        return Math.floorDiv(pos.x(), CHUNK_SIZE) == cx && Math.floorDiv(pos.z(), CHUNK_SIZE) == cz;
    }

    /** 区块边界列（任一水平坐标落在 0 或 15），重载时只需把这些格重新标脏。 */
    public boolean isBoundary(CellPos pos) {
        int lx = localX(pos);
        int lz = localZ(pos);
        return lx == 0 || lx == CHUNK_SIZE - 1 || lz == 0 || lz == CHUNK_SIZE - 1;
    }
}
