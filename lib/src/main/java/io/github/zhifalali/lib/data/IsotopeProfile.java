package io.github.zhifalali.lib.data;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * 稀疏同位素分数（任务书 R12.2d）：{@code 元素 → {质量数 → 分数}}。
 *
 * <p>缺省（null/空）= 天然丰度；储存层只存这个稀疏表，物化时才拆成变体。
 * 分数之和必须为 1；拆分遵循「整数 u，余数归主变体」以保证守恒。</p>
 */
public final class IsotopeProfile {

    public static final IsotopeProfile NATURAL = new IsotopeProfile(Map.of());

    private final Map<String, Map<Integer, Double>> fractions;

    private IsotopeProfile(Map<String, Map<Integer, Double>> fractions) {
        this.fractions = fractions;
    }

    public static IsotopeProfile natural() {
        return NATURAL;
    }

    public static IsotopeProfile of(Map<String, Map<Integer, Double>> raw) {
        Map<String, Map<Integer, Double>> copy = new LinkedHashMap<>();
        raw.forEach((element, byMass) -> {
            if (byMass == null || byMass.isEmpty()) {
                return;
            }
            double sum = 0.0;
            Map<Integer, Double> sorted = new TreeMap<>(byMass);
            for (double fraction : sorted.values()) {
                if (fraction < 0.0 || fraction > 1.0) {
                    throw new IllegalArgumentException("isotope fraction out of [0,1]: " + element);
                }
                sum += fraction;
            }
            if (Math.abs(sum - 1.0) > 1e-6) {
                throw new IllegalArgumentException("isotope fractions for " + element + " sum to " + sum);
            }
            copy.put(element, Map.copyOf(sorted));
        });
        return copy.isEmpty() ? NATURAL : new IsotopeProfile(Map.copyOf(copy));
    }

    public boolean isNatural() {
        return fractions.isEmpty();
    }

    /** 某元素的目标分数；未指定返回 null（= 天然）。 */
    @Nullable
    public Map<Integer, Double> fractionsFor(String element) {
        return fractions.get(element);
    }

    /**
     * 把一个同位素分数拆成「主变体 + 少数变体」的整数 u。
     *
     * <p>规则（R12.2d）：先按元素里分数最高的核素算主变体 u，余数归主变体，
     * 其余核素按向下取整分配；总量恒等于参数 {@code units}。</p>
     *
     * @param massNumberOf 主核素选择器：给定元素应使用的质量数
     * @return 质量数 → u，总和恒等于 {@code units}
     */
    public Map<Integer, Integer> split(String element, int massNumberOf, int units) {
        Map<Integer, Double> byMass = fractions.get(element);
        if (byMass == null || units <= 0) {
            return Map.of(massNumberOf, Math.max(0, units));
        }
        Map<Integer, Integer> result = new LinkedHashMap<>();
        int remaining = units;
        Map<Integer, Double> sorted = new TreeMap<>(byMass);
        // 主核素最后处理，吸收所有取整余数
        for (Map.Entry<Integer, Double> entry : sorted.entrySet()) {
            if (entry.getKey() == massNumberOf) {
                continue;
            }
            int amount = (int) Math.floor(entry.getValue() * units);
            if (amount > 0) {
                result.merge(entry.getKey(), amount, Integer::sum);
                remaining -= amount;
            }
        }
        result.merge(massNumberOf, Math.max(0, remaining), Integer::sum);
        return result;
    }

    /** 合并两份分数（按 u 加权），返回新 profile；两边都为天然时返回天然。 */
    public static IsotopeProfile merge(IsotopeProfile a, int unitsA, IsotopeProfile b, int unitsB) {
        int total = unitsA + unitsB;
        if (total <= 0) {
            return NATURAL;
        }
        Map<String, Map<Integer, Double>> merged = new LinkedHashMap<>();
        for (String element : union(a, b)) {
            Map<Integer, Double> fa = a.fractionsFor(element);
            Map<Integer, Double> fb = b.fractionsFor(element);
            if (fa == null && fb == null) {
                continue;
            }
            Map<Integer, Double> acc = new TreeMap<>();
            double naturalShare = 0.0;
            if (fa == null) {
                naturalShare += unitsA;
            } else {
                fa.forEach((mass, fraction) -> acc.merge(mass, fraction * unitsA, Double::sum));
            }
            if (fb == null) {
                naturalShare += unitsB;
            } else {
                fb.forEach((mass, fraction) -> acc.merge(mass, fraction * unitsB, Double::sum));
            }
            if (naturalShare > 0) {
                return NATURAL; // 有天然组分时整体回到天然，交给物化阶段处理
            }
            Map<Integer, Double> normalized = new TreeMap<>();
            acc.forEach((mass, value) -> normalized.put(mass, value / total));
            merged.put(element, normalized);
        }
        return of(merged);
    }

    private static java.util.Set<String> union(IsotopeProfile a, IsotopeProfile b) {
        java.util.Set<String> set = new java.util.TreeSet<>(a.fractions.keySet());
        set.addAll(b.fractions.keySet());
        return set;
    }

    public Map<String, Map<Integer, Double>> view() {
        return fractions;
    }
}