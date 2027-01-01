package io.github.zhifalali.lib.solid;

/** §20.1 方块软硬二分。 */
public enum HardnessClass {
    /** 石/矿/金属/玻璃/陶瓷等：走 §19 原生组件细分。 */
    HARD,
    /** 土/沙/黏土/雪/软岩/软有机物等：走铲土、粘连、含水量与流化。 */
    SOFT;

    public static HardnessClass parse(String value) {
        if (value == null) {
            throw new IllegalArgumentException("hardness class must be hard or soft");
        }
        return switch (value.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "hard" -> HARD;
            case "soft" -> SOFT;
            default -> throw new IllegalArgumentException("hardness class must be hard or soft, got " + value);
        };
    }
}
