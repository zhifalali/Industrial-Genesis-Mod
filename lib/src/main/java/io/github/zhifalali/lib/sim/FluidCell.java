package io.github.zhifalali.lib.sim;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * 单相流体读数：{@code amount} 是总 u（含溶质），不把溶质另加到体积上。
 *
 * <p>{@code 0 ≤ Σsolutes ≤ amount}；溶剂体积是两者之差。M2 的每一相
 * 用各自的 FluidCell 记账，三相共享 {@link PhaseCell} 的整格容量。</p>
 */
public record FluidCell(long amount, Map<String, Long> solutes) {

    public FluidCell {
        if (amount < 0) {
            throw new IllegalArgumentException("amount must be >= 0, got " + amount);
        }
        Objects.requireNonNull(solutes, "solutes");
        if (solutes.isEmpty()) {
            solutes = Collections.emptyMap();
        } else {
            TreeMap<String, Long> copy = new TreeMap<>();
            long soluteTotal = 0;
            for (Map.Entry<String, Long> entry : solutes.entrySet()) {
                String key = Objects.requireNonNull(entry.getKey(), "solute id");
                if (key.isBlank()) {
                    throw new IllegalArgumentException("solute id must not be blank");
                }
                Long value = Objects.requireNonNull(entry.getValue(), "solute amount");
                if (value <= 0) {
                    throw new IllegalArgumentException("solute amount must be > 0, got " + value + " for " + key);
                }
                soluteTotal = Math.addExact(soluteTotal, value);
                copy.put(key, value);
            }
            if (soluteTotal > amount) {
                throw new IllegalArgumentException("solute total " + soluteTotal + " exceeds amount " + amount);
            }
            solutes = Collections.unmodifiableMap(copy);
        }
    }

    public static FluidCell empty() {
        return new FluidCell(0, Map.of());
    }

    public static FluidCell of(long amount, Map<String, Long> solutes) {
        return new FluidCell(amount, solutes);
    }

    public static FluidCell pure(long amount) {
        return new FluidCell(amount, Map.of());
    }

    public long solute(String id) {
        return solutes.getOrDefault(id, 0L);
    }

    public long soluteTotal() {
        long total = 0;
        for (long value : solutes.values()) {
            total = Math.addExact(total, value);
        }
        return total;
    }

    public long solventAmount() {
        return amount - soluteTotal();
    }

    public boolean isEmpty() {
        return amount == 0;
    }

    /** 加上带符号增量；结果不合法（负量/负溶质/溶质超总量）即拒绝。 */
    public FluidCell plus(FluidDelta delta) {
        Objects.requireNonNull(delta, "delta");
        if (delta.solutes().isEmpty()) {
            return new FluidCell(Math.addExact(amount, delta.amount()), solutes);
        }
        TreeMap<String, Long> merged = new TreeMap<>(solutes);
        for (Map.Entry<String, Long> entry : delta.solutes().entrySet()) {
            long value = Math.addExact(merged.getOrDefault(entry.getKey(), 0L), entry.getValue());
            if (value < 0) {
                throw new IllegalArgumentException("negative solute " + entry.getKey() + " -> " + value);
            }
            if (value == 0) {
                merged.remove(entry.getKey());
            } else {
                merged.put(entry.getKey(), value);
            }
        }
        return new FluidCell(Math.addExact(amount, delta.amount()), merged);
    }

    public FluidCell minus(FluidDelta delta) {
        Objects.requireNonNull(delta, "delta");
        if (delta.solutes().isEmpty()) {
            return new FluidCell(Math.subtractExact(amount, delta.amount()), solutes);
        }
        return plus(delta.negate());
    }
}
