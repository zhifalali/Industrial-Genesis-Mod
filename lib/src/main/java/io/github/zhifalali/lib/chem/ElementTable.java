package io.github.zhifalali.lib.chem;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * 元素表：符号 → 元素。不可变快照（重载时整体替换，任务书 R12）。
 */
public final class ElementTable {

    public static final ElementTable EMPTY = new ElementTable(Map.of());

    private final Map<String, Element> bySymbol;

    private ElementTable(Map<String, Element> bySymbol) {
        this.bySymbol = Map.copyOf(bySymbol);
    }

    public static ElementTable of(Collection<Element> elements) {
        Map<String, Element> map = new TreeMap<>();
        for (Element element : elements) {
            map.put(element.symbol(), element);
        }
        return new ElementTable(map);
    }

    public Optional<Element> find(String symbol) {
        return Optional.ofNullable(bySymbol.get(symbol));
    }

    public Element require(String symbol) {
        Element element = bySymbol.get(symbol);
        if (element == null) {
            throw new IllegalArgumentException("unknown element symbol: " + symbol);
        }
        return element;
    }

    public boolean contains(String symbol) {
        return bySymbol.containsKey(symbol);
    }

    public int size() {
        return bySymbol.size();
    }

    public Map<String, Element> view() {
        return bySymbol;
    }
}