package io.github.zhifalali.lib.chem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 化学式：只做"元素符号 + 计数 + 括号"的解析，用于由元素表算摩尔质量（任务书 R12）。
 *
 * <p>支持：{@code H2O}、{@code C2H6O}、{@code NaCl}、{@code Ca(OH)2}、{@code Fe2(SO4)3}。
 * 不支持：电荷、结晶水点号、同位素标记。有机物身份以 SMILES 字符串为准，本类不解析结构。</p>
 */
public final class Formula {

    private final String text;
    private final Map<String, Integer> counts;

    private Formula(String text, Map<String, Integer> counts) {
        this.text = text;
        this.counts = counts;
    }

    public static Formula parse(String text) {
        if (text == null || text.isBlank()) {
            throw new FormulaException("formula is blank");
        }
        Parser parser = new Parser(text);
        Map<String, Integer> counts = parser.parseGroup(false);
        if (!parser.atEnd()) {
            throw new FormulaException("unexpected trailing input at index " + parser.index + " in " + text);
        }
        return new Formula(text, counts);
    }

    public String text() {
        return text;
    }

    /** 元素符号 → 原子数（只含出现过的元素）。 */
    public Map<String, Integer> counts() {
        return counts;
    }

    /** 用元素表计算摩尔质量（g/mol，数值等于 u）。缺元素时抛 {@link IllegalArgumentException}。 */
    public double molarMass(ElementTable table) {
        double sum = 0.0;
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            sum += table.require(entry.getKey()).averageMass() * entry.getValue();
        }
        return sum;
    }

    /** 贪心判断公式是否只由已知元素组成（用于加载期告警，不抛异常）。 */
    public List<String> unknownElements(ElementTable table) {
        List<String> missing = new ArrayList<>();
        for (String symbol : counts.keySet()) {
            if (!table.contains(symbol)) {
                missing.add(symbol);
            }
        }
        return missing;
    }

    @Override
    public String toString() {
        return text;
    }

    /** 括号递归下降解析器。 */
    private static final class Parser {

        private final String input;
        private int index;

        Parser(String input) {
            this.input = input;
        }

        boolean atEnd() {
            return index >= input.length();
        }

        Map<String, Integer> parseGroup(boolean insideParentheses) {
            Map<String, Integer> counts = new LinkedHashMap<>();
            while (!atEnd()) {
                char c = input.charAt(index);
                if (c == '(') {
                    index++;
                    merge(counts, parseGroup(true), 1);
                } else if (c == ')') {
                    if (!insideParentheses) {
                        throw new FormulaException("unbalanced ')' at index " + index + " in " + input);
                    }
                    index++;
                    return counts;
                } else if (Character.isUpperCase(c)) {
                    String symbol = readSymbol();
                    int count = readCount();
                    counts.merge(symbol, count, Integer::sum);
                } else {
                    throw new FormulaException("unexpected character '" + c + "' at index " + index + " in " + input);
                }
            }
            if (insideParentheses) {
                throw new FormulaException("unbalanced '(' in " + input);
            }
            return counts;
        }

        private String readSymbol() {
            int start = index;
            index++;
            while (index < input.length() && Character.isLowerCase(input.charAt(index))) {
                index++;
            }
            return input.substring(start, index);
        }

        private int readCount() {
            int start = index;
            while (index < input.length() && Character.isDigit(input.charAt(index))) {
                index++;
            }
            if (start == index) {
                return 1;
            }
            int value = Integer.parseInt(input.substring(start, index));
            if (value <= 0) {
                throw new FormulaException("non-positive count in " + input);
            }
            return value;
        }

        private static void merge(Map<String, Integer> target, Map<String, Integer> source, int multiplier) {
            for (Map.Entry<String, Integer> entry : source.entrySet()) {
                target.merge(entry.getKey(), entry.getValue() * multiplier, Integer::sum);
            }
        }
    }

    /** 公式解析失败。 */
    public static final class FormulaException extends IllegalArgumentException {
        public FormulaException(String message) {
            super(message);
        }
    }
}