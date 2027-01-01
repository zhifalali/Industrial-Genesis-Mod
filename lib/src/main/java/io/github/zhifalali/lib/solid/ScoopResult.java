package io.github.zhifalali.lib.solid;

/** 铲土产出的软料碎屑（bulk 口径）：组成、来自固定态/游离态 u 与随碎屑带走的吸收 moisture u。 */
public record ScoopResult(SolidComposition crumbs, long fromFixed, long fromFree, long moistureU) {

    public static ScoopResult empty() {
        return new ScoopResult(SolidComposition.empty(), 0L, 0L, 0L);
    }

    public long total() {
        return fromFixed + fromFree;
    }
}
