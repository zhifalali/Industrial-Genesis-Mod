package io.github.zhifalali.lib.chem;

import java.util.List;

/**
 * 元素（任务书附录 C.1）：以同位素丰度加权得到平均原子质量，单位 u（数值等于 g/mol）。
 */
public record Element(int atomicNumber, String symbol, List<Isotope> isotopes) {

    public Element {
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("element symbol is blank");
        }
        isotopes = List.copyOf(isotopes);
        if (isotopes.isEmpty()) {
            throw new IllegalArgumentException("element " + symbol + " has no isotopes");
        }
    }

    /** 平均原子质量：Σ(abundance × mass) / Σ(abundance)，单位 u。 */
    public double averageMass() {
        double weight = 0.0;
        double total = 0.0;
        for (Isotope isotope : isotopes) {
            weight += isotope.abundance() * isotope.mass();
            total += isotope.abundance();
        }
        if (total <= 0.0) {
            throw new IllegalStateException("element " + symbol + " has zero total abundance");
        }
        return weight / total;
    }

    /** 单一同位素。 */
    public record Isotope(int massNumber, double abundance, double mass) {
    }
}