package io.github.zhifalali.lib.sim;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * 带符号的流体增量：{@code amount} 是总 u，{@code solutes} 是各溶质 u。
 *
 * <p>增量由发送方按自己浓度算好，接收方直接用该权威值，不重新按接收方
 * 浓度计算。负的 amount 可携带负的溶质（例如取出/逆流），零值项不入表。</p>
 */
public record FluidDelta(long amount, Map<String, Long> solutes) {

    public static final FluidDelta ZERO = new FluidDelta(0, Map.of());

    public FluidDelta {
        Objects.requireNonNull(solutes, "solutes");
        if (solutes.isEmpty()) {
            solutes = Collections.emptyMap();
        } else {
            TreeMap<String, Long> copy = new TreeMap<>();
            for (Map.Entry<String, Long> entry : solutes.entrySet()) {
                String key = Objects.requireNonNull(entry.getKey(), "solute id");
                if (key.isBlank()) {
                    throw new IllegalArgumentException("solute id must not be blank");
                }
                Long value = Objects.requireNonNull(entry.getValue(), "solute amount");
                if (value != 0) {
                    copy.put(key, value);
                }
            }
            solutes = Collections.unmodifiableMap(copy);
        }
    }

    public static FluidDelta of(long amount, Map<String, Long> solutes) {
        return new FluidDelta(amount, solutes);
    }

    /** 仅体积增量，不带溶质（例如纯溶剂搬运）。 */
    public static FluidDelta volume(long amount) {
        return new FluidDelta(amount, Map.of());
    }

    public long solute(String id) {
        return solutes.getOrDefault(id, 0L);
    }

    /** amount 与所有溶质都为 0。 */
    public boolean isEmpty() {
        return amount == 0 && solutes.isEmpty();
    }

    public FluidDelta plus(FluidDelta other) {
        Objects.requireNonNull(other, "other");
        long newAmount = Math.addExact(amount, other.amount());
        if (other.solutes().isEmpty()) {
            return new FluidDelta(newAmount, solutes);
        }
        TreeMap<String, Long> merged = new TreeMap<>(solutes);
        for (Map.Entry<String, Long> entry : other.solutes().entrySet()) {
            long value = Math.addExact(merged.getOrDefault(entry.getKey(), 0L), entry.getValue());
            if (value == 0) {
                merged.remove(entry.getKey());
            } else {
                merged.put(entry.getKey(), value);
            }
        }
        return new FluidDelta(newAmount, merged);
    }

    public FluidDelta negate() {
        if (solutes.isEmpty()) {
            return new FluidDelta(Math.negateExact(amount), Map.of());
        }
        TreeMap<String, Long> negated = new TreeMap<>();
        for (Map.Entry<String, Long> entry : solutes.entrySet()) {
            negated.put(entry.getKey(), Math.negateExact(entry.getValue()));
        }
        return new FluidDelta(Math.negateExact(amount), negated);
    }
}
