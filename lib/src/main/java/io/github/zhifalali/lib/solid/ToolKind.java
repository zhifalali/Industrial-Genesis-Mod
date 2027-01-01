package io.github.zhifalali.lib.solid;

/** §20.1/20.2 铲土工具类别：锹高效，镐/手/其他对软料每次只能取更小一层。 */
public enum ToolKind {
    SHOVEL, PICKAXE, HAND, OTHER;

    public static ToolKind parse(String value) {
        if (value == null || value.isBlank()) {
            return HAND;
        }
        String v = value.trim().toLowerCase(java.util.Locale.ROOT);
        if (v.startsWith("shovel") || v.startsWith("spade")) {
            return SHOVEL;
        }
        if (v.startsWith("pick") || v.startsWith("chisel")) {
            return PICKAXE;
        }
        return v.equals("hand") ? HAND : OTHER;
    }
}
