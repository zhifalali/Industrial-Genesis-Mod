package io.github.zhifalali.lib.sim;

import java.util.Collections;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * M2 更新内核的可序列化状态（R18）。
 *
 * <p>包含 dirty、相态、方向位 A 与在途 inbox；不含全局 tick / 电子钟，
 * 拍号由恢复后的调用方按世界时间传入。</p>
 */
public final class UpdateSnapshot {

    public static final int FORMAT_VERSION = 1;

    public static final Comparator<CellPos> CELL_ORDER = Comparator
            .comparingInt(CellPos::x)
            .thenComparingInt(CellPos::y)
            .thenComparingInt(CellPos::z);

    /** 单格的不可变持久化记录。 */
    public record CellSnapshot(
            String solventId,
            FluidCell liquid,
            FluidCell solid,
            FluidCell gas,
            InboxSnapshot inbox,
            boolean direction,
            boolean dirty) {

        public CellSnapshot {
            Objects.requireNonNull(solventId, "solventId");
            Objects.requireNonNull(liquid, "liquid");
            Objects.requireNonNull(solid, "solid");
            Objects.requireNonNull(gas, "gas");
            Objects.requireNonNull(inbox, "inbox");
        }
    }

    private final int formatVersion;
    private final int unitScale;
    private final Map<CellPos, CellSnapshot> cells;

    public UpdateSnapshot(int formatVersion, int unitScale, Map<CellPos, CellSnapshot> cells) {
        if (formatVersion != FORMAT_VERSION) {
            throw new IllegalArgumentException("Unsupported M2 snapshot format: " + formatVersion);
        }
        if (unitScale < 1) {
            throw new IllegalArgumentException("unitScale must be >= 1, got " + unitScale);
        }
        TreeMap<CellPos, CellSnapshot> sorted = new TreeMap<>(CELL_ORDER);
        for (Map.Entry<CellPos, CellSnapshot> entry : Objects.requireNonNull(cells, "cells").entrySet()) {
            CellPos pos = Objects.requireNonNull(entry.getKey(), "pos");
            CellSnapshot cell = Objects.requireNonNull(entry.getValue(), "cell");
            if (sorted.put(pos, cell) != null) {
                throw new IllegalArgumentException("Duplicate cell in snapshot: " + pos);
            }
        }
        this.formatVersion = formatVersion;
        this.unitScale = unitScale;
        this.cells = Collections.unmodifiableMap(sorted);
    }

    public int formatVersion() {
        return formatVersion;
    }

    public int unitScale() {
        return unitScale;
    }

    public Map<CellPos, CellSnapshot> cells() {
        return cells;
    }

    @Override
    public boolean equals(Object o) {
        return this == o
                || (o instanceof UpdateSnapshot other
                && formatVersion == other.formatVersion
                && unitScale == other.unitScale
                && cells.equals(other.cells));
    }

    @Override
    public int hashCode() {
        return Objects.hash(formatVersion, unitScale, cells);
    }
}
