package io.github.zhifalali.lib.solid;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** §20.3 固体吸收/吸附的液体属性（与 R0 腔室自由液体分开记的两套账）。 */
public record LiquidAttributes(Map<String, Long> amounts) {

    public static final String MOISTURE = "moisture";

    public LiquidAttributes {
        Objects.requireNonNull(amounts, "amounts");
        TreeMap<String, Long> sorted = new TreeMap<>();
        for (Map.Entry<String, Long> entry : amounts.entrySet()) {
            String id = Objects.requireNonNull(entry.getKey(), "fluid id");
            if (id.isBlank()) {
                throw new IllegalArgumentException("fluid id must not be blank");
            }
            Long amount = Objects.requireNonNull(entry.getValue(), "amount for " + id);
            if (amount < 0L) {
                throw new IllegalArgumentException("negative amount for " + id + ": " + amount);
            }
            if (amount > 0L) {
                sorted.put(id, amount);
            }
        }
        amounts = Collections.unmodifiableMap(sorted);
    }

    public static LiquidAttributes empty() {
        return new LiquidAttributes(Map.of());
    }

    public static LiquidAttributes of(String fluidId, long units) {
        return new LiquidAttributes(units > 0L ? Map.of(fluidId, units) : Map.of());
    }

    public long amountOf(String fluidId) {
        return amounts.getOrDefault(Objects.requireNonNull(fluidId, "fluidId"), 0L);
    }

    public long moisture() {
        return amountOf(MOISTURE);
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

    public LiquidAttributes plus(String fluidId, long units) {
        if (units < 0L) {
            throw new IllegalArgumentException("units must be >= 0, got " + units);
        }
        if (units == 0L) {
            return this;
        }
        TreeMap<String, Long> merged = new TreeMap<>(amounts);
        merged.put(fluidId, Math.addExact(amountOf(fluidId), units));
        return new LiquidAttributes(merged);
    }

    public LiquidAttributes minus(String fluidId, long units) {
        if (units < 0L) {
            throw new IllegalArgumentException("units must be >= 0, got " + units);
        }
        if (units == 0L) {
            return this;
        }
        long have = amountOf(fluidId);
        if (have < units) {
            throw new IllegalArgumentException("not enough " + fluidId + ": have " + have + ", need " + units);
        }
        TreeMap<String, Long> left = new TreeMap<>(amounts);
        if (have == units) {
            left.remove(fluidId);
        } else {
            left.put(fluidId, have - units);
        }
        return left.isEmpty() ? empty() : new LiquidAttributes(left);
    }
}
