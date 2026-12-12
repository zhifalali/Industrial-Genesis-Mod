package io.github.zhifalali.lib.chem;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 原子图：物质的身份载体（任务书 R12.2 / v1.26）。
 *
 * <p>由顶层原子 {@code atoms:[{k, el, isotope?}]} 与键 {@code bonds:[{a, b, order, energy?}]} 构成。
 * {@code k} 只是书写名，哈希前丢弃；身份 = 规范化原子图哈希（元素 + 同位素 + 键环境）。
 * 同分异构体（乙醇 CCO / 二甲醚 COC）图不同，因此是两个物质，尽管化学式相同。</p>
 */
public final class AtomGraph {

    /** 书写原子：{@code key} 可省略，由加载器自动生成。 */
    public record Atom(String key, String element, @Nullable Integer isotope) {
    }

    /** 一条键；{@code energy} 单位 kJ/mol，缺省时由 {@link BondEnergyTable} 查表。 */
    public record Bond(int a, int b, int order, @Nullable Double energy) {

        public boolean connects(int atom) {
            return a == atom || b == atom;
        }
    }

    private final List<Atom> atoms;
    private final List<Bond> bonds;
    private final Map<String, Integer> keys;
    private final String canonicalHash;

    private AtomGraph(List<Atom> atoms, List<Bond> bonds, Map<String, Integer> keys) {
        this.atoms = List.copyOf(atoms);
        this.bonds = List.copyOf(bonds);
        this.keys = Map.copyOf(keys);
        this.canonicalHash = computeCanonicalHash();
    }

    /**
     * 构建并校验：键端点必须存在、同键不可自连、价键不得超过元素上限（{@code ionic} 时放宽）。
     *
     * @param ionic 离子化合物（NaCl 等）放宽价键校验
     */
    public static AtomGraph build(List<Atom> atoms, List<Bond> bonds, ElementTable elements, boolean ionic) {
        if (atoms.isEmpty()) {
            throw new IllegalArgumentException("graph has no atoms");
        }
        Map<String, Integer> keys = new LinkedHashMap<>();
        for (int i = 0; i < atoms.size(); i++) {
            Atom atom = atoms.get(i);
            if (atom.key() == null || atom.key().isBlank()) {
                throw new IllegalArgumentException("atom " + i + " has blank key");
            }
            if (keys.put(atom.key(), i) != null) {
                throw new IllegalArgumentException("duplicate atom key: " + atom.key());
            }
            elements.require(atom.element());
            if (atom.isotope() != null) {
                requireIsotope(elements.require(atom.element()), atom.isotope());
            }
        }
        for (Bond bond : bonds) {
            if (bond.a() < 0 || bond.a() >= atoms.size() || bond.b() < 0 || bond.b() >= atoms.size()) {
                throw new IllegalArgumentException("bond endpoint out of range: " + bond.a() + "->" + bond.b());
            }
            if (bond.a() == bond.b()) {
                throw new IllegalArgumentException("self bond at atom " + bond.a());
            }
            if (bond.order() < 1 || bond.order() > 3) {
                throw new IllegalArgumentException("unsupported bond order: " + bond.order());
            }
        }
        if (!ionic) {
            checkValence(atoms, bonds, elements);
        }
        return new AtomGraph(atoms, bonds, keys);
    }

    public List<Atom> atoms() {
        return atoms;
    }

    public List<Bond> bonds() {
        return bonds;
    }

    public int size() {
        return atoms.size();
    }

    @Nullable
    public Integer indexOf(String key) {
        return keys.get(key);
    }

    public Atom atom(int index) {
        return atoms.get(index);
    }

    /** 每个元素的总原子数（同位素合并，用于化学式校验）。 */
    public Map<String, Integer> elementCounts() {
        Map<String, Integer> counts = new TreeMap<>();
        for (Atom atom : atoms) {
            counts.merge(atom.element(), 1, Integer::sum);
        }
        return counts;
    }

    /** 摩尔质量 g/mol：逐原子求和；钉住同位素时用该同位素精确质量。 */
    public double molarMass(ElementTable elements) {
        double sum = 0.0;
        for (Atom atom : atoms) {
            Element element = elements.require(atom.element());
            if (atom.isotope() == null) {
                sum += element.atomicMass();
            } else {
                sum += requireIsotope(element, atom.isotope()).mass();
            }
        }
        return sum;
    }

    /** 规范化哈希（十六进制），等价图给出同一值。 */
    public String canonicalHash() {
        return canonicalHash;
    }

    /** 某原子的键级总和。 */
    public int valence(int atom) {
        int sum = 0;
        for (Bond bond : bonds) {
            if (bond.connects(atom)) {
                sum += bond.order();
            }
        }
        return sum;
    }

    private static Element.Isotope requireIsotope(Element element, int massNumber) {
        for (Element.Isotope isotope : element.isotopes()) {
            if (isotope.massNumber() == massNumber) {
                return isotope;
            }
        }
        throw new IllegalArgumentException("element " + element.symbol() + " has no isotope " + massNumber);
    }

    private static void checkValence(List<Atom> atoms, List<Bond> bonds, ElementTable elements) {
        int[] valence = new int[atoms.size()];
        for (Bond bond : bonds) {
            valence[bond.a()] += bond.order();
            valence[bond.b()] += bond.order();
        }
        for (int i = 0; i < atoms.size(); i++) {
            int max = maxValence(atoms.get(i).element());
            if (valence[i] > max) {
                throw new IllegalArgumentException("valence overflow at " + atoms.get(i).key()
                        + " (" + atoms.get(i).element() + "): " + valence[i] + " > " + max);
            }
        }
    }

    /** 常见价键上限；未列出的元素按 8 处理（宽松，交给数据包自己保证）。 */
    private static int maxValence(String element) {
        return switch (element) {
            case "H", "F", "Cl", "Br", "I", "Na", "K", "Li" -> 1;
            case "O", "S", "Se" -> 2;
            case "N", "P" -> 3;
            case "C", "Si" -> 4;
            case "B", "Al" -> 3;
            default -> 8;
        };
    }

    /**
     * 规范化：WL 式标签细化（3 轮）后取「原子标签多重集 + 键三元组多重集」的 SHA-256。
     *
     * <p>限制：WL 不能区分所有正则图（如某些环状同分异构），M1 阶段可接受；
     * 真出现碰撞再加 Morgan/Weisfeiler-Lehman 全展开。</p>
     */
    private String computeCanonicalHash() {
        int n = atoms.size();
        String[] labels = new String[n];
        for (int i = 0; i < n; i++) {
            Atom atom = atoms.get(i);
            labels[i] = atom.element() + (atom.isotope() == null ? "" : "#" + atom.isotope());
        }
        for (int round = 0; round < 3; round++) {
            String[] next = new String[n];
            for (int i = 0; i < n; i++) {
                List<String> neighbors = new ArrayList<>();
                for (Bond bond : bonds) {
                    if (bond.a() == i) {
                        neighbors.add(bond.order() + ":" + labels[bond.b()]);
                    } else if (bond.b() == i) {
                        neighbors.add(bond.order() + ":" + labels[bond.a()]);
                    }
                }
                Collections.sort(neighbors);
                next[i] = sha256(labels[i] + "|" + String.join(",", neighbors));
            }
            labels = next;
        }
        List<String> atomLabels = new ArrayList<>(List.of(labels));
        Collections.sort(atomLabels);
        List<String> bondLabels = new ArrayList<>();
        for (Bond bond : bonds) {
            String left = labels[bond.a()];
            String right = labels[bond.b()];
            bondLabels.add((left.compareTo(right) <= 0 ? left + "-" + right : right + "-" + left) + ":" + bond.order());
        }
        Collections.sort(bondLabels);
        return sha256(String.join(";", atomLabels) + "|" + String.join(";", bondLabels));
    }

    private static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}