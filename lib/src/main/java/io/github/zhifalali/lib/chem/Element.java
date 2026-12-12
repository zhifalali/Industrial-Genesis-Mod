package io.github.zhifalali.lib.chem;

import java.util.List;

/**
 * 元素（任务书附录 C.1）：{@code atomic_mass} 是标准原子量、也是摩尔质量的唯一权威；
 * {@code isotopes} 可选，只用于同位素变体/互操作（1–118 全注册时多数元素不带同位素表）。
 */
public record Element(int atomicNumber, String symbol, double atomicMass, List<Isotope> isotopes) {

    public Element {
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("element symbol is blank");
        }
        if (!(atomicMass > 0.0)) {
            throw new IllegalArgumentException("element " + symbol + " atomic_mass must be > 0");
        }
        isotopes = isotopes == null ? List.of() : List.copyOf(isotopes);
    }

    /** 兼容旧构造：未给 atomic_mass 时按同位素丰度加权推导。 */
    public Element(int atomicNumber, String symbol, List<Isotope> isotopes) {
        this(atomicNumber, symbol, isotopeAverageMass(symbol, isotopes), isotopes);
    }

    /** 平均原子质量，单位 u（数值等于 g/mol）。 */
    public double averageMass() {
        return atomicMass;
    }

    /** 按同位素表加权平均；只给变体/校验用，不参与 M。 */
    public static double isotopeAverageMass(String symbol, List<Isotope> isotopes) {
        if (isotopes == null || isotopes.isEmpty()) {
            throw new IllegalArgumentException("element " + symbol + " has no isotopes and no atomic_mass");
        }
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

    /** 单一同位素；放射性同位素带 {@code radioactive/halfLifeYears/decayTo}。 */
    public record Isotope(int massNumber, double abundance, double mass,
                          boolean radioactive, Double halfLifeYears, String decayTo) {

        public Isotope(int massNumber, double abundance, double mass) {
            this(massNumber, abundance, mass, false, null, null);
        }
    }
}
