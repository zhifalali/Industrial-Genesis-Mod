package io.github.zhifalali.lib.sim;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * 不可变的单格液体组成：组分 id → 非负整数 u。零量组分不入表，键按字典序排列。
 *
 * <p>这是 R17 纯液体沉降的组成向量；密度不存进组成，由调用方用物性表另给，
 * 因此换密度/换维度规则不会改写已存的质量账本。M5 的溶液/多溶剂模型可在其上扩展。</p>
 */
public record LiquidComposition(Map<String, Long> amounts) {

    public LiquidComposition {
        Objects.requireNonNull(amounts, "amounts");
        TreeMap<String, Long> sorted = new TreeMap<>();
        for (Map.Entry<String, Long> entry : amounts.entrySet()) {
            String id = Objects.requireNonNull(entry.getKey(), "component id");
            if (id.isBlank()) {
                throw new IllegalArgumentException("component id must not be blank");
            }
            Long amount = Objects.requireNonNull(entry.getValue(), "amount for " + id);
            if (amount < 0) {
                throw new IllegalArgumentException("negative amount for " + id + ": " + amount);
            }
            if (amount > 0) {
                sorted.put(id, amount);
            }
        }
        amounts = Collections.unmodifiableMap(sorted);
    }

    public static LiquidComposition empty() {
        return new LiquidComposition(Map.of());
    }

    /** 单组分组成；零量归一化为空组成，负量拒绝。 */
    public static LiquidComposition of(String componentId, long amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("negative amount for " + componentId + ": " + amount);
        }
        if (amount == 0) {
            if (componentId == null || componentId.isBlank()) {
                throw new IllegalArgumentException("component id must not be blank");
            }
            return empty();
        }
        return new LiquidComposition(Map.of(componentId, amount));
    }

    public static LiquidComposition of(Map<String, Long> amounts) {
        return new LiquidComposition(amounts);
    }

    public long amountOf(String componentId) {
        Objects.requireNonNull(componentId, "componentId");
        return amounts.getOrDefault(componentId, 0L);
    }

    public long total() {
        long sum = 0L;
        for (long amount : amounts.values()) {
            sum = Math.addExact(sum, amount);
        }
        return sum;
    }

    public boolean isEmpty() {
        return amounts.isEmpty();
    }
}
