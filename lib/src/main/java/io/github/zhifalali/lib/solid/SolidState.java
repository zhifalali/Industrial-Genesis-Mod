package io.github.zhifalali.lib.solid;

import io.github.zhifalali.lib.core.UnitScale;

import java.util.Objects;
import java.util.Optional;

/**
 * R16 单格固体状态：游离固体（不建 mask、不切分腔室）+ 可选固定固体（带占用位图）。
 * 两者共用整格容量 V；与液体同格时由 {@link ChamberCell}/{@link SolidWorld} 再校验
 * {@code 固体 + 液体 ≤ V}。
 */
public final class SolidState {

    private final UnitScale scale;
    private final SolidComposition free;
    private final FixedSolid fixed;

    private SolidState(UnitScale scale, SolidComposition free, FixedSolid fixed) {
        this.scale = Objects.requireNonNull(scale, "scale");
        this.free = Objects.requireNonNull(free, "free");
        this.fixed = fixed;
        long total = Math.addExact(free.total(), fixed == null ? 0L : fixed.composition().total());
        if (total > scale.cellCapacity()) {
            throw new IllegalArgumentException("solid total " + total + " exceeds cell capacity "
                    + scale.cellCapacity());
        }
    }

    public static SolidState empty(UnitScale scale) {
        return new SolidState(scale, SolidComposition.empty(), null);
    }

    /** {@code fixed} 可为 null，表示无固定固体。 */
    public static SolidState of(UnitScale scale, SolidComposition free, FixedSolid fixed) {
        Objects.requireNonNull(free, "free");
        return new SolidState(scale, free, fixed);
    }

    public UnitScale scale() {
        return scale;
    }

    public SolidComposition free() {
        return free;
    }

    public Optional<FixedSolid> fixed() {
        return Optional.ofNullable(fixed);
    }

    public FixedSolid fixedOrNull() {
        return fixed;
    }

    public SolidComposition fixedComposition() {
        return fixed == null ? SolidComposition.empty() : fixed.composition();
    }

    public long freeTotal() {
        return free.total();
    }

    public long fixedTotal() {
        return fixed == null ? 0L : fixed.composition().total();
    }

    public long total() {
        return Math.addExact(free.total(), fixedTotal());
    }

    public boolean isEmpty() {
        return free.isEmpty() && fixed == null;
    }

    public SolidState withFree(SolidComposition newFree) {
        return new SolidState(scale, newFree, fixed);
    }

    /** 替换固定固体（null 清除）；游离固体原样保留。 */
    public SolidState withFixed(FixedSolid newFixed) {
        return new SolidState(scale, free, newFixed);
    }

    public SolidState withoutFixed() {
        return new SolidState(scale, free, null);
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof SolidState other
                && scale.equals(other.scale) && free.equals(other.free)
                && Objects.equals(fixed, other.fixed));
    }

    @Override
    public int hashCode() {
        return Objects.hash(scale, free, fixed);
    }

    @Override
    public String toString() {
        return "SolidState[free=" + free.total() + ", fixed=" + (fixed == null ? 0 : fixed.voxelCount()) + "]";
    }
}
