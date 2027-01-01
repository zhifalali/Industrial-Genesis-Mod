package io.github.zhifalali.lib;

import net.minecraftforge.common.ForgeConfigSpec;
import org.apache.commons.lang3.tuple.Pair;

/**
 * COMMON 配置：对应任务书 §7.2 的 {@code config/zhifalali_lib-common.toml} 字段。
 * 默认值取自附录 B（R1/R3/R10/R11 的默认参数）。
 */
public final class Config {

    public static final ForgeConfigSpec SPEC;
    public static final Config INSTANCE;

    /** 基边长 B（§17）：10 或 20（默认 20，须为 10 的倍数）；格边长 L=B·S、容量 (B·S)³ u。 */
    public static final ForgeConfigSpec.IntValue UNIT_BASE_SIDE;
    /** 量纲倍率 S（§17）：默认 1；所有体积/级数/热物性由 UnitScale 派生。 */
    public static final ForgeConfigSpec.IntValue UNIT_SCALE;
    /** 世界层浓度上限（附录 B：0.15）。 */
    public static final ForgeConfigSpec.DoubleValue C_MAX;
    /** 污染半衰期，分钟（附录 B：30 min）。 */
    public static final ForgeConfigSpec.IntValue DECAY_HALF_LIFE;
    /** 每 tick 结算上限（附录 B：2048 格）。 */
    public static final ForgeConfigSpec.IntValue TICK_BUDGET;
    /** 打开 Embeddium 兼容路径；不兼容时降级为整格显示。 */
    public static final ForgeConfigSpec.BooleanValue EMBEDDIUM_COMPAT;
    /** 气体扩散系数，格/10 tick（附录 B：0.02–0.1）。 */
    public static final ForgeConfigSpec.DoubleValue GAS_DIFFUSION;
    /** R17 竖直分层重力系数 k_g（附录 B：默认 1.0，范围 [-1,1]；0 关闭，负值反向）。 */
    public static final ForgeConfigSpec.DoubleValue GRAVITY_SCALE;
    /** 爆炸缩放（附录 B：0.1–2.0）。 */
    public static final ForgeConfigSpec.DoubleValue EXPLOSION_SCALE;
    /** 是否允许爆炸破坏方块与掉落物品。 */
    public static final ForgeConfigSpec.BooleanValue GRIEFING;
    /** R31 距离 LOD：是否按相机距离降低远处流体精细度（默认开启）。 */
    public static final ForgeConfigSpec.BooleanValue LOD_ENABLED;
    /** R3 溶液交换系数 k（默认 0.05）。 */
    public static final ForgeConfigSpec.DoubleValue MIX_K;
    /** R3 溶解/混合结算节拍，tick（默认 3，范围 2–5）。 */
    public static final ForgeConfigSpec.IntValue SETTLEMENT_INTERVAL;
    /** R3 相邻格交换节拍，tick（默认 10）。 */
    public static final ForgeConfigSpec.IntValue EXCHANGE_INTERVAL;
    /** R4.2 潜热转机械功比例 workFraction（默认 0.35）。 */
    public static final ForgeConfigSpec.DoubleValue WORK_FRACTION;

    static {
        final Pair<Config, ForgeConfigSpec> specPair = new ForgeConfigSpec.Builder().configure(Config::new);
        INSTANCE = specPair.getLeft();
        SPEC = specPair.getRight();

        UNIT_BASE_SIDE = INSTANCE.unitBaseSide;
        UNIT_SCALE = INSTANCE.unitScale;
        C_MAX = INSTANCE.cMax;
        DECAY_HALF_LIFE = INSTANCE.decayHalfLife;
        TICK_BUDGET = INSTANCE.tickBudget;
        EMBEDDIUM_COMPAT = INSTANCE.embeddiumCompat;
        GAS_DIFFUSION = INSTANCE.gasDiffusion;
        GRAVITY_SCALE = INSTANCE.gravityScale;
        EXPLOSION_SCALE = INSTANCE.explosionScale;
        GRIEFING = INSTANCE.griefing;
        LOD_ENABLED = INSTANCE.lodEnabled;
        MIX_K = INSTANCE.mixK;
        SETTLEMENT_INTERVAL = INSTANCE.settlementInterval;
        EXCHANGE_INTERVAL = INSTANCE.exchangeInterval;
        WORK_FRACTION = INSTANCE.workFraction;
    }

    private final ForgeConfigSpec.IntValue unitBaseSide;
    private final ForgeConfigSpec.IntValue unitScale;
    private final ForgeConfigSpec.DoubleValue cMax;
    private final ForgeConfigSpec.IntValue decayHalfLife;
    private final ForgeConfigSpec.IntValue tickBudget;
    private final ForgeConfigSpec.BooleanValue embeddiumCompat;
    private final ForgeConfigSpec.DoubleValue gasDiffusion;
    private final ForgeConfigSpec.DoubleValue gravityScale;
    private final ForgeConfigSpec.DoubleValue explosionScale;
    private final ForgeConfigSpec.BooleanValue griefing;
    private final ForgeConfigSpec.BooleanValue lodEnabled;
    private final ForgeConfigSpec.DoubleValue mixK;
    private final ForgeConfigSpec.IntValue settlementInterval;
    private final ForgeConfigSpec.IntValue exchangeInterval;
    private final ForgeConfigSpec.DoubleValue workFraction;

    private Config(final ForgeConfigSpec.Builder builder) {
        builder.comment("zhifalali's Lib 通用设置").push("engine");

        this.unitBaseSide = builder
                .comment("基边长 B（10 或 20，默认 20；须为 10 的倍数）：格边长 L=B*S px、容量 (B*S)^3 u；20 适合后续固体材质（20x20 > 原版16x16）")
                .defineInRange("unitBaseSide", 20, 10, 60);
        this.unitScale = builder
                .comment("量纲倍率 S（默认 1）：格边长 B*S、容量 (B*S)^3 u；L>=240 将显著增加内存/算力开销")
                .defineInRange("unitScale", 1, 1, Integer.MAX_VALUE);
        this.cMax = builder
                .comment("世界层浓度上限（0–1）")
                .defineInRange("cMax", 0.15D, 0.0D, 1.0D);
        this.decayHalfLife = builder
                .comment("污染半衰期（分钟），只对无限水生效")
                .defineInRange("decayHalfLife", 30, 1, 1440);
        this.tickBudget = builder
                .comment("每 tick 最多结算的格数（流体与气体共享）")
                .defineInRange("tickBudget", 2048, 64, 65536);
        this.embeddiumCompat = builder
                .comment("启用 Embeddium 兼容渲染路径；关闭则退回整格显示")
                .define("embeddiumCompat", true);
        this.gasDiffusion = builder
                .comment("气体扩散系数，格/10 tick")
                .defineInRange("gasDiffusion", 0.05D, 0.0D, 0.5D);
        this.gravityScale = builder
                .comment("R17 竖直分层重力系数 k_g（[-1,1]，默认 1）：0 关闭，负值反向，绝对值<1 线性放慢")
                .defineInRange("gravityScale", 1.0D, -1.0D, 1.0D);
        this.explosionScale = builder
                .comment("爆炸能量缩放（0.1–2.0）")
                .defineInRange("explosionScale", 1.0D, 0.1D, 2.0D);
        this.griefing = builder
                .comment("爆炸是否破坏方块、掉落物品")
                .define("griefing", true);

        builder.pop();
        builder.comment("R31 流体距离 LOD 设置").push("render");
        this.lodEnabled = builder
                .comment("是否按相机距离降低远处流体的模型精细度（默认开启）")
                .define("lodEnabled", true);
        builder.pop();
        builder.comment("M5 溶液混合与能量账本（R3/R4.2）").push("solution");
        this.mixK = builder
                .comment("R3 相邻格浓度差交换系数 k（0–1，默认 0.05）")
                .defineInRange("mixK", 0.05D, 0.0D, 1.0D);
        this.settlementInterval = builder
                .comment("R3 溶解/混合结算节拍，tick（默认 3，范围 2–5）")
                .defineInRange("settlementInterval", 3, 2, 5);
        this.exchangeInterval = builder
                .comment("R3 相邻格交换节拍，tick（默认 10）")
                .defineInRange("exchangeInterval", 10, 1, 200);
        this.workFraction = builder
                .comment("R4.2 潜热转机械功比例 workFraction（0–1，默认 0.35）；余热回写格温度")
                .defineInRange("workFraction", 0.35D, 0.0D, 1.0D);
        builder.pop();
    }
}