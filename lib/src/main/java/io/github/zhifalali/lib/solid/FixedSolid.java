package io.github.zhifalali.lib.solid;

import io.github.zhifalali.lib.core.UnitScale;

import java.util.Objects;

/**
 * R16 固定态固体：占用位图 + 与位图体素数完全相等的组成 + 变体/温度。
 *
 * <p>固定态是粘合冻结的整块，不参与每 tick 的沉降结算；挖掉后经
 * {@link SolidWorld#breakFixed} 原量回到游离态。</p>
 */
public record FixedSolid(VoxelMask mask, SolidComposition composition, String variantId, double temperatureK) {

    public FixedSolid {
        Objects.requireNonNull(mask, "mask");
        Objects.requireNonNull(composition, "composition");
        Objects.requireNonNull(variantId, "variantId");
        if (variantId.isBlank()) {
            throw new IllegalArgumentException("variantId must not be blank");
        }
        if (mask.isEmpty()) {
            throw new IllegalArgumentException("fixed solid mask must not be empty");
        }
        if (composition.total() != mask.bitCount()) {
            throw new IllegalArgumentException("fixed solid composition total " + composition.total()
                    + " does not match mask voxel count " + mask.bitCount());
        }
        if (!Double.isFinite(temperatureK) || temperatureK < 0.0D) {
            throw new IllegalArgumentException("temperatureK must be finite and >= 0, got " + temperatureK);
        }
    }

    public static FixedSolid full(UnitScale scale, SolidComposition composition, String variantId,
                                  double temperatureK) {
        Objects.requireNonNull(scale, "scale");
        Objects.requireNonNull(composition, "composition");
        int side = Math.toIntExact(scale.sideLength());
        VoxelMask mask = VoxelMask.full(side);
        if (composition.total() != mask.bitCount()) {
            throw new IllegalArgumentException("full fixed solid needs " + mask.bitCount()
                    + " u, got " + composition.total());
        }
        return new FixedSolid(mask, composition, variantId, temperatureK);
    }

    public int side() {
        return mask.side();
    }

    public int voxelCount() {
        return mask.bitCount();
    }
}
