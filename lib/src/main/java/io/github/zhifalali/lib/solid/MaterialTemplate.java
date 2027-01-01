package io.github.zhifalali.lib.solid;

/**
 * §20 材料模板（数据包 {@code data/zhifalali/templates/moisture/<id>.json}）：软硬分类、
 * 吸湿容量/初始值、模板扩散/蒸发步进、软碎屑合并容差与流化参数。
 * <p>容量/初始/扩散/蒸发均以“干软固体 u 的比例”表示，运行时按 UnitScale 与当前干固体量查表换算，
 * 不依赖具体 B/S；所有结算都是查表乘比例，不解方程。</p>
 */
public record MaterialTemplate(
        String id,
        HardnessClass hardnessClass,
        double capacity,
        double init,
        double diffuse,
        int diffuseInterval,
        boolean downward,
        double evap,
        int evapInterval,
        double mergeTolerance,
        double fluidizeThreshold,
        String product,
        double fineFraction) {

    public MaterialTemplate {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("material id must not be blank");
        }
        if (hardnessClass == null) {
            throw new IllegalArgumentException("hardnessClass is required for " + id);
        }
        checkRange("capacity", capacity, 0.0, 100.0);
        checkRange("init", init, 0.0, 100.0);
        if (init > capacity + 1.0E-12) {
            throw new IllegalArgumentException("init " + init + " exceeds capacity " + capacity + " for " + id);
        }
        checkRange("diffuse", diffuse, 0.0, 100.0);
        if (diffuseInterval < 1) {
            throw new IllegalArgumentException("diffuseInterval must be >= 1, got " + diffuseInterval);
        }
        checkRange("evap", evap, 0.0, 100.0);
        if (evapInterval < 1) {
            throw new IllegalArgumentException("evapInterval must be >= 1, got " + evapInterval);
        }
        checkRange("mergeTolerance", mergeTolerance, 0.0, 100.0);
        checkRange("fluidizeThreshold", fluidizeThreshold, 0.0, 100.0);
        if (product == null) {
            throw new IllegalArgumentException("product must not be null for " + id);
        }
        checkRange("fineFraction", fineFraction, 0.0, 1.0);
        if (hardnessClass == HardnessClass.HARD && (capacity > 0.0 || fluidizeThreshold > 0.0)) {
            throw new IllegalArgumentException("hard material " + id + " cannot have moisture capacity/fluidize threshold");
        }
        if (fluidizeThreshold > 0.0 && (product.isBlank() || fineFraction <= 0.0)) {
            throw new IllegalArgumentException("fluidizable material " + id + " needs product and fineFraction > 0");
        }
    }

    private static void checkRange(String name, double value, double min, double max) {
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(name + " must be finite in [" + min + ", " + max + "], got " + value);
        }
    }

    public boolean isSoft() {
        return hardnessClass == HardnessClass.SOFT;
    }

    public boolean isFluidizable() {
        return isSoft() && fluidizeThreshold > 0.0 && !product.isBlank() && fineFraction > 0.0;
    }

    /** 按当前干软固体 u 把模板比例换算成 u（四舍五入，至少 1 时由调用方决定）。 */
    public long scaled(double fraction, long drySolidU) {
        if (drySolidU <= 0L || fraction <= 0.0) {
            return 0L;
        }
        return Math.round(fraction * (double) drySolidU);
    }

    public static MaterialTemplate hard(String id) {
        return new MaterialTemplate(id, HardnessClass.HARD, 0.0, 0.0, 0.0, 1, false,
                0.0, 1, 0.0, 0.0, "", 0.0);
    }
}
