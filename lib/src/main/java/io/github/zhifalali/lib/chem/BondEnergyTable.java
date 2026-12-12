package io.github.zhifalali.lib.chem;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 默认键能表（{@code data/zhifalali/bond_energy.json}，任务书 R12.2）。
 *
 * <p>键能单位 kJ/mol。键端点无方向，查表时按元素符号字典序归一。</p>
 */
public final class BondEnergyTable {

    public static final BondEnergyTable EMPTY = new BondEnergyTable(Map.of());

    /** 一条标定记录。 */
    public record Entry(String a, String b, int order, double energy) {
    }

    private final Map<String, Double> energies;

    private BondEnergyTable(Map<String, Double> energies) {
        this.energies = Map.copyOf(energies);
    }

    public static BondEnergyTable of(List<Entry> entries) {
        Map<String, Double> map = new HashMap<>();
        for (Entry entry : entries) {
            map.put(key(entry.a(), entry.b(), entry.order()), entry.energy());
        }
        return new BondEnergyTable(map);
    }

    @Nullable
    public Double energy(String a, String b, int order) {
        return energies.get(key(a, b, order));
    }

    public int size() {
        return energies.size();
    }

    private static String key(String a, String b, int order) {
        return (a.compareTo(b) <= 0 ? a + "-" + b : b + "-" + a) + ":" + order;
    }
}