package io.github.zhifalali.lib.solid;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * 不可变的固体组成：物质 id → 非负整数 u，零量组分不入表。
 *
 * <p>R16 的游离固体与固定固体共用这套整数账本；密度不写进组成，由
 * {@link SolidWorld} 的密度表另查。切分采用比例向下取整 + 最大余数，保证
 * 任意搬运/拆分前后每种物质的总 u 不变。</p>
 */
public record SolidComposition(Map<String, Long> amounts) {

    public SolidComposition {
        Objects.requireNonNull(amounts, "amounts");
        TreeMap<String, Long> sorted = new TreeMap<>();
        for (Map.Entry<String, Long> entry : amounts.entrySet()) {
            String id = Objects.requireNonNull(entry.getKey(), "substance id");
            if (id.isBlank()) {
                throw new IllegalArgumentException("substance id must not be blank");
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

    public static SolidComposition empty() {
        return new SolidComposition(Map.of());
    }

    public static SolidComposition of(String substanceId, long amount) {
        Objects.requireNonNull(substanceId, "substanceId");
        if (substanceId.isBlank()) {
            throw new IllegalArgumentException("substance id must not be blank");
        }
        if (amount < 0) {
            throw new IllegalArgumentException("negative amount for " + substanceId + ": " + amount);
        }
        if (amount == 0) {
            return empty();
        }
        return new SolidComposition(Map.of(substanceId, amount));
    }

    public static SolidComposition of(Map<String, Long> amounts) {
        return new SolidComposition(amounts);
    }

    public long amountOf(String substanceId) {
        Objects.requireNonNull(substanceId, "substanceId");
        return amounts.getOrDefault(substanceId, 0L);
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

    public SolidComposition plus(SolidComposition other) {
        Objects.requireNonNull(other, "other");
        if (other.isEmpty()) {
            return this;
        }
        if (isEmpty()) {
            return other;
        }
        TreeMap<String, Long> merged = new TreeMap<>(amounts);
        for (Map.Entry<String, Long> entry : other.amounts.entrySet()) {
            long sum = Math.addExact(merged.getOrDefault(entry.getKey(), 0L), entry.getValue());
            merged.put(entry.getKey(), sum);
        }
        return new SolidComposition(merged);
    }

    /** 从本组成中扣除 {@code other}；任何组分不足都拒绝，结果不会出现负数。 */
    public SolidComposition minus(SolidComposition other) {
        Objects.requireNonNull(other, "other");
        if (other.isEmpty()) {
            return this;
        }
        TreeMap<String, Long> result = new TreeMap<>(amounts);
        for (Map.Entry<String, Long> entry : other.amounts.entrySet()) {
            long have = result.getOrDefault(entry.getKey(), 0L);
            if (have < entry.getValue()) {
                throw new IllegalArgumentException("not enough " + entry.getKey() + ": have " + have
                        + ", need " + entry.getValue());
            }
            long left = have - entry.getValue();
            if (left == 0) {
                result.remove(entry.getKey());
            } else {
                result.put(entry.getKey(), left);
            }
        }
        return result.isEmpty() ? empty() : new SolidComposition(result);
    }

    /**
     * 取出最多 {@code units} u 的一份：各组分按比例向下取整，剩余整数 u 按最大余数
     * 依次补 1（余数相同按物质 id 字典序），保证返回组成的总量恰为 {@code min(units, total)}。
     */
    public SolidComposition take(long units) {
        if (units < 0) {
            throw new IllegalArgumentException("units must be >= 0, got " + units);
        }
        long total = total();
        if (units == 0 || total == 0) {
            return empty();
        }
        if (units >= total) {
            return this;
        }
        TreeMap<String, Long> taken = new TreeMap<>();
        List<Remainder> remainders = new ArrayList<>();
        BigInteger totalBig = BigInteger.valueOf(total);
        BigInteger wantedBig = BigInteger.valueOf(units);
        long takenSum = 0L;
        for (Map.Entry<String, Long> entry : amounts.entrySet()) {
            BigInteger product = BigInteger.valueOf(entry.getValue()).multiply(wantedBig);
            long floor = product.divide(totalBig).longValueExact();
            long remainder = product.remainder(totalBig).longValueExact();
            if (floor > 0) {
                taken.put(entry.getKey(), floor);
                takenSum += floor;
            }
            if (remainder > 0) {
                remainders.add(new Remainder(entry.getKey(), remainder));
            }
        }
        remainders.sort(Comparator.comparingLong(Remainder::remainder).reversed()
                .thenComparing(Remainder::id));
        long left = units - takenSum;
        for (Remainder rem : remainders) {
            if (left <= 0) {
                break;
            }
            long have = taken.getOrDefault(rem.id(), 0L);
            long cap = amounts.get(rem.id());
            if (have < cap) {
                taken.put(rem.id(), have + 1L);
                left--;
            }
        }
        if (left != 0) {
            throw new IllegalStateException("solid composition split lost " + left + " u");
        }
        return new SolidComposition(taken);
    }

    private record Remainder(String id, long remainder) {
    }
}
