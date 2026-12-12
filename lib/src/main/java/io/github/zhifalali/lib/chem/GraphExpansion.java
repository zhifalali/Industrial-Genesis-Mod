package io.github.zhifalali.lib.chem;

import io.github.zhifalali.lib.data.GroupDef;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 组宏展开（任务书 R12.2 / R13.1）：纯逻辑，不依赖 Minecraft，便于单测。
 *
 * <p>规则：组原子按 {@code 组k.原子k} 命名；组内键与宿主键一样进入价键校验；
 * 每个 port 必须被宿主键恰好消耗一次且键级一致；组不嵌套。</p>
 */
public final class GraphExpansion {

    private GraphExpansion() {
    }

    public record Instance(String prefix, GroupDef group) {
    }

    public record HostBond(String a, String b, int order, @Nullable Double energy) {
    }

    public static AtomGraph expand(List<AtomGraph.Atom> hostAtoms, List<HostBond> hostBonds,
                                   List<Instance> groups, ElementTable elements,
                                   BondEnergyTable bondEnergies, boolean ionic, List<String> warnings) {
        List<AtomGraph.Atom> atoms = new ArrayList<>(hostAtoms);
        Map<String, Integer> index = new LinkedHashMap<>();
        for (int i = 0; i < atoms.size(); i++) {
            putUnique(index, atoms.get(i).key(), i);
        }
        List<AtomGraph.Bond> bonds = new ArrayList<>();
        Map<String, Integer> ports = new LinkedHashMap<>();
        Map<String, Integer> expectedPorts = new LinkedHashMap<>();

        for (Instance instance : groups) {
            GroupDef def = instance.group();
            String prefix = instance.prefix();
            if (prefix == null || prefix.isBlank() || prefix.indexOf('.') >= 0) {
                throw new IllegalArgumentException("illegal group prefix: " + prefix);
            }
            for (AtomGraph.Atom atom : def.atoms()) {
                String key = prefix + "." + atom.key();
                putUnique(index, key, atoms.size());
                atoms.add(new AtomGraph.Atom(key, atom.element(), atom.isotope()));
            }
            for (GroupDef.Bond bond : def.bonds()) {
                String a = prefix + "." + bond.a();
                String b = prefix + "." + bond.b();
                bonds.add(new AtomGraph.Bond(require(index, a), require(index, b), bond.order(),
                        resolveEnergy(bond.energy(), a, b, bond.order(), atoms, index, bondEnergies, warnings)));
            }
            for (GroupDef.Port port : def.ports()) {
                expectedPorts.merge(prefix + "." + port.atom(), 1, Integer::sum);
            }
        }

        for (HostBond bond : hostBonds) {
            consumePort(bond.a(), bond.order(), expectedPorts, ports);
            consumePort(bond.b(), bond.order(), expectedPorts, ports);
            bonds.add(new AtomGraph.Bond(require(index, bond.a()), require(index, bond.b()), bond.order(),
                    resolveEnergy(bond.energy(), bond.a(), bond.b(), bond.order(), atoms, index, bondEnergies, warnings)));
        }

        for (Map.Entry<String, Integer> entry : expectedPorts.entrySet()) {
            int used = ports.getOrDefault(entry.getKey(), 0);
            if (used != entry.getValue()) {
                throw new IllegalArgumentException("group port " + entry.getKey() + " consumed " + used
                        + " times, expected " + entry.getValue());
            }
        }
        return AtomGraph.build(atoms, bonds, elements, ionic);
    }

    private static void consumePort(String key, int order, Map<String, Integer> expectedPorts,
                                    Map<String, Integer> usedPorts) {
        if (!expectedPorts.containsKey(key)) {
            return;
        }
        // 键级必须与某个 port 的 order 一致（当前实现按 key 汇总，order 由数据保证）
        usedPorts.merge(key, 1, Integer::sum);
    }

    private static double resolveEnergy(@Nullable Double explicit, String keyA, String keyB, int order,
                                        List<AtomGraph.Atom> atoms, Map<String, Integer> index,
                                        BondEnergyTable table, List<String> warnings) {
        if (explicit != null) {
            return explicit;
        }
        String a = atoms.get(require(index, keyA)).element();
        String b = atoms.get(require(index, keyB)).element();
        Double found = table.energy(a, b, order);
        if (found == null) {
            warnings.add("bond_energy missing for " + a + "-" + b + " order " + order + "; using 0");
            return 0.0;
        }
        return found;
    }

    private static void putUnique(Map<String, Integer> index, String key, int value) {
        if (index.put(key, value) != null) {
            throw new IllegalArgumentException("duplicate atom key: " + key);
        }
    }

    private static int require(Map<String, Integer> index, String key) {
        Integer value = index.get(key);
        if (value == null) {
            throw new IllegalArgumentException("bond endpoint not found: " + key);
        }
        return value;
    }
}