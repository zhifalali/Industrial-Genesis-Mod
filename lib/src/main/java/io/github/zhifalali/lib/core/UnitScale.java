package io.github.zhifalali.lib.core;

import java.util.Objects;

/**
 * 配置化量纲（任务书 §17）。
 *
 * <p>令 {@code S = unitScale}（默认 1）：格边长 {@code 60·S} px，容量
 * {@code 216,000·S³ u}，1 mB 对应 {@code 216·S³ u}，液面共 {@code 60·S} 级、
 * 每级 {@code 3,600·S² u}。与 S 无关的质量、温度、压力不在这里做缩放；
 * 每-u 热物性按 S³ 反比缩放。所有公式只在本类实现，不在调用方硬编码。</p>
 *
 * <p>S 不设人为上限；容量以 Java {@code long} 计算，超出可表示范围时
 * {@link #of(int)} 抛 {@link ArithmeticException}。从 S ≥ 4 起提醒调用方
 * 内存/算力开销显著上升（{@link #requiresHighScaleWarning()}）。</p>
 */
public final class UnitScale {

    /** 默认缩放。 */
    public static final int DEFAULT_SCALE = 1;

    /** 高倍率警告阈值：S ≥ 4 即边长 ≥ 240、容量 ≥ 13.8M u。 */
    public static final int HIGH_SCALE_WARNING_THRESHOLD = 4;

    /** 默认量纲（S = 1）。 */
    public static final UnitScale DEFAULT = new UnitScale(DEFAULT_SCALE);

    // 以下基准量对应 S=1 的数据口径；所有派生值由构造器统一计算。
    private static final long BASE_SIDE = 60L;
    private static final long BASE_VOLUME = 216_000L;
    private static final long BASE_U_PER_MB = 216L;
    private static final long BASE_LEVELS = 60L;
    private static final long BASE_U_PER_LEVEL = 3_600L;
    private static final long BASE_DRAIN_THRESHOLD = 4_320L;
    private static final double WATER_GRAMS_PER_CELL = 1_000_000.0; // 1,000 kg
    private static final double WATER_VAPORIZATION_KJ_BASE = 10_460.0;
    private static final double WATER_HEAT_CAPACITY_J_BASE = 19.4;
    private static final double WATER_FUSION_KJ_BASE = 1_550.0;

    private final int scale;
    private final long scaleCubed;
    private final long sideLength;
    private final long cellCapacity;
    private final long uPerMb;
    private final long levels;
    private final long uPerLevel;
    private final long drainThreshold;

    private UnitScale(int scale) {
        if (scale < 1) {
            throw new IllegalArgumentException("unitScale must be >= 1, got " + scale);
        }
        this.scale = scale;
        long s = scale;
        long sSquared = Math.multiplyExact(s, s);
        this.scaleCubed = Math.multiplyExact(sSquared, s);
        this.sideLength = Math.multiplyExact(BASE_SIDE, s);
        this.cellCapacity = Math.multiplyExact(BASE_VOLUME, scaleCubed);
        this.uPerMb = Math.multiplyExact(BASE_U_PER_MB, scaleCubed);
        this.levels = Math.multiplyExact(BASE_LEVELS, s);
        this.uPerLevel = Math.multiplyExact(BASE_U_PER_LEVEL, sSquared);
        this.drainThreshold = Math.multiplyExact(BASE_DRAIN_THRESHOLD, scaleCubed);
    }

    /** 取得指定 S 的量纲；默认值复用 {@link #DEFAULT} 单例。 */
    public static UnitScale of(int scale) {
        return scale == DEFAULT_SCALE ? DEFAULT : new UnitScale(scale);
    }

    public int scale() {
        return scale;
    }

    /** 格边长（体素数，px）。 */
    public long sideLength() {
        return sideLength;
    }

    /** 整格容量 {@code 216,000·S³ u}。 */
    public long cellCapacity() {
        return cellCapacity;
    }

    /** 1 mB 对应的 u：{@code 216·S³}。 */
    public long uPerMb() {
        return uPerMb;
    }

    /** 液面总级数：{@code 60·S}。 */
    public long levels() {
        return levels;
    }

    /** 每级对应的 u：{@code 3,600·S²}。 */
    public long uPerLevel() {
        return uPerLevel;
    }

    /** 排空提示阈值（附录 B：S=1 为 4,320 u，按体积 ×S³）。 */
    public long drainThreshold() {
        return drainThreshold;
    }

    /** 水每 u 的质量（克）：1,000 kg / 整格容量。 */
    public double waterGramsPerU() {
        return WATER_GRAMS_PER_CELL / cellCapacity;
    }

    /** 水每 u 的气化潜热（kJ/u），随 S³ 反比。 */
    public double waterVaporizationKjPerU() {
        return WATER_VAPORIZATION_KJ_BASE / scaleCubed;
    }

    /** 水每 u 的比热（J/(u·K)），随 S³ 反比。 */
    public double waterHeatCapacityJPerUK() {
        return WATER_HEAT_CAPACITY_J_BASE / scaleCubed;
    }

    /** 水每 u 的熔化潜热（kJ/u），随 S³ 反比。 */
    public double waterFusionKjPerU() {
        return WATER_FUSION_KJ_BASE / scaleCubed;
    }

    /** S ≥ 4 时需要提示高内存/算力开销；不禁止启动。 */
    public boolean requiresHighScaleWarning() {
        return scale >= HIGH_SCALE_WARNING_THRESHOLD;
    }

    public long clamp(long u) {
        return u < 0 ? 0 : Math.min(u, cellCapacity);
    }

    /** 液面级数（向下取整，不插值）。 */
    public long level(long u) {
        return clamp(u) / uPerLevel;
    }

    /** 渲染高度 0..1，离散到 {@link #levels()} 级。 */
    public float renderHeight(long u) {
        return level(u) / (float) levels;
    }

    /** mB → u；整数精确相乘，溢出即报告。 */
    public long mbToU(long mb) {
        if (mb < 0) {
            throw new IllegalArgumentException("mb must be >= 0");
        }
        return Math.multiplyExact(mb, uPerMb);
    }

    /** u → 整 mB（向下取整，余数由调用方记账）。 */
    public long uToMb(long u) {
        if (u < 0) {
            throw new IllegalArgumentException("u must be >= 0");
        }
        return u / uPerMb;
    }

    public boolean drained(long u) {
        return u < drainThreshold;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof UnitScale other && scale == other.scale);
    }

    @Override
    public int hashCode() {
        return Objects.hash(scale);
    }

    @Override
    public String toString() {
        return "UnitScale[S=" + scale + ", capacity=" + cellCapacity + ", uPerLevel=" + uPerLevel + "]";
    }
}
