package io.github.zhifalali.lib.core;

import java.util.Objects;

/**
 * 配置化量纲（任务书 §17）。
 *
 * <p>基边长 {@code B = baseSide}（10 或 20，默认 20）与倍率 {@code S = scale}（默认 1）：
 * 格边长 {@code L = B·S} px，容量 {@code V = L³ = B³·S³ u}，1 mB 对应 {@code V/1000 u}，
 * 液面共 {@code L = B·S} 级、每级 {@code L² = B²·S² u}。B 必须为 10 的倍数以保证
 * 1 mB 的 u 数为整数（B=10 → 1 u/mB，B=20 → 8 u/mB，B=60 → 216 u/mB）。</p>
 *
 * <p>与 B、S 无关的质量、温度、压力不在这里做缩放；每-u 热物性按整格体积反比缩放，
 * 保证每格水始终 1,000 kg、每格能量与级数无关的物理口径不变。所有公式只在本类实现，
 * 不在调用方硬编码。</p>
 *
 * <p>B、S 不设人为上限；容量以 Java {@code long} 计算，超出可表示范围时抛
 * {@link ArithmeticException}。边长 ≥ 240 px（容量 ≥ 13.824M u）时提醒调用方
 * 内存/算力开销显著上升（{@link #requiresHighScaleWarning()}）。</p>
 */
public final class UnitScale {

    /** 默认基边长（px）：20（20×20×20 = 8,000 u/格）。10 也可用（1,000 u/格）。 */
    public static final int DEFAULT_BASE_SIDE = 20;

    /** 默认缩放。 */
    public static final int DEFAULT_SCALE = 1;

    /** 高倍率警告阈值：边长 ≥ 240 px（容量 ≥ 240³ = 13,824,000 u/格）。 */
    public static final long HIGH_SCALE_WARNING_SIDE = 240L;

    /** 默认量纲（B = 20，S = 1）。 */
    public static final UnitScale DEFAULT = new UnitScale(DEFAULT_BASE_SIDE, DEFAULT_SCALE);

    /** 热物性基准体积（B=60、S=1 的 216,000 u）；基值按该体积给出，换 B/S 时按整格体积反比换算。 */
    private static final double REFERENCE_VOLUME = 216_000.0;
    private static final double WATER_GRAMS_PER_CELL = 1_000_000.0; // 1,000 kg
    private static final double WATER_VAPORIZATION_KJ_REFERENCE = 10_460.0;
    private static final double WATER_HEAT_CAPACITY_J_REFERENCE = 19.4;
    private static final double WATER_FUSION_KJ_REFERENCE = 1_550.0;

    private final int baseSide;
    private final int scale;
    private final long sideLength;
    private final long cellCapacity;
    private final long uPerMb;
    private final long levels;
    private final long uPerLevel;
    private final long drainThreshold;

    private UnitScale(int baseSide, int scale) {
        if (baseSide < 2 || baseSide % 10 != 0) {
            throw new IllegalArgumentException("baseSide must be a positive multiple of 10 (10 or 20), got " + baseSide);
        }
        if (scale < 1) {
            throw new IllegalArgumentException("unitScale must be >= 1, got " + scale);
        }
        this.baseSide = baseSide;
        this.scale = scale;
        long side = Math.multiplyExact((long) baseSide, (long) scale);
        long sideSquared = Math.multiplyExact(side, side);
        this.sideLength = side;
        this.levels = side;
        this.uPerLevel = sideSquared;
        this.cellCapacity = Math.multiplyExact(sideSquared, side);
        this.uPerMb = cellCapacity / 1_000L;
        this.drainThreshold = cellCapacity / 50L;
    }

    /** 取得默认基边长（B=20）下指定 S 的量纲；默认值复用 {@link #DEFAULT} 单例。 */
    public static UnitScale of(int scale) {
        return ofBase(DEFAULT_BASE_SIDE, scale);
    }

    /** 取得指定基边长 B（10 的倍数，常用 10/20）与倍率 S 的量纲。 */
    public static UnitScale ofBase(int baseSide, int scale) {
        return baseSide == DEFAULT_BASE_SIDE && scale == DEFAULT_SCALE
                ? DEFAULT : new UnitScale(baseSide, scale);
    }

    /** 基边长 B（px，S=1 时的格边长）。 */
    public int baseSide() {
        return baseSide;
    }

    public int scale() {
        return scale;
    }

    /** 格边长（体素数，px）：{@code B·S}。 */
    public long sideLength() {
        return sideLength;
    }

    /** 整格容量 {@code (B·S)³ u}。 */
    public long cellCapacity() {
        return cellCapacity;
    }

    /** 1 mB 对应的 u：{@code (B·S)³ / 1000}（B 为 10 的倍数时整除）。 */
    public long uPerMb() {
        return uPerMb;
    }

    /** 液面总级数：{@code B·S}。 */
    public long levels() {
        return levels;
    }

    /** 每级对应的 u：{@code (B·S)²}。 */
    public long uPerLevel() {
        return uPerLevel;
    }

    /** 排空提示阈值（附录 B：整格容量的 2%；B=60,S=1 时为 4,320 u，B=20 时为 160 u）。 */
    public long drainThreshold() {
        return drainThreshold;
    }

    /** 水每 u 的质量（克）：1,000 kg / 整格容量。 */
    public double waterGramsPerU() {
        return WATER_GRAMS_PER_CELL / cellCapacity;
    }

    /** 水每 u 的气化潜热（kJ/u），按整格体积反比缩放（每格能量恒定）。 */
    public double waterVaporizationKjPerU() {
        return WATER_VAPORIZATION_KJ_REFERENCE * REFERENCE_VOLUME / cellCapacity;
    }

    /** 水每 u 的比热（J/(u·K)），按整格体积反比缩放。 */
    public double waterHeatCapacityJPerUK() {
        return WATER_HEAT_CAPACITY_J_REFERENCE * REFERENCE_VOLUME / cellCapacity;
    }

    /** 水每 u 的熔化潜热（kJ/u），按整格体积反比缩放。 */
    public double waterFusionKjPerU() {
        return WATER_FUSION_KJ_REFERENCE * REFERENCE_VOLUME / cellCapacity;
    }

    /** 边长 ≥ 240 px（容量 ≥ 13.824M u）时需要提示高内存/算力开销；不禁止启动。 */
    public boolean requiresHighScaleWarning() {
        return sideLength >= HIGH_SCALE_WARNING_SIDE;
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
        return this == o || (o instanceof UnitScale other
                && baseSide == other.baseSide && scale == other.scale);
    }

    @Override
    public int hashCode() {
        return Objects.hash(baseSide, scale);
    }

    @Override
    public String toString() {
        return "UnitScale[B=" + baseSide + ", S=" + scale + ", side=" + sideLength
                + ", capacity=" + cellCapacity + ", uPerLevel=" + uPerLevel + "]";
    }
}
