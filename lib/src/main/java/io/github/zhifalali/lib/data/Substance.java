package io.github.zhifalali.lib.data;

import io.github.zhifalali.lib.chem.AtomGraph;
import io.github.zhifalali.lib.chem.ElementTable;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/**
 * 纯物质（任务书 R12.2，v1.26 起以原子图为身份）。
 *
 * <p>物质 = 原子图 + 三相物性。{@code formula} 只是可校验缓存；身份以
 * {@link AtomGraph#canonicalHash()} 为准，因此同分异构体（乙醇/二甲醚）是不同物质。</p>
 */
public final class Substance {

    private final ResourceLocation id;
    private final AtomGraph graph;
    @Nullable
    private final String formulaCache;
    @Nullable
    private final String smiles;
    @Nullable
    private final Lattice lattice;
    private final boolean ionic;
    private final Map<Phase, PhaseData> phases;
    @Nullable
    private final Saturation saturation;
    private final int[] glow;
    private final int color;
    @Nullable
    private final String gtMaterial;

    public Substance(ResourceLocation id, AtomGraph graph, @Nullable String formulaCache, @Nullable String smiles,
                     @Nullable Lattice lattice, boolean ionic, Map<Phase, PhaseData> phases,
                     @Nullable Saturation saturation, int[] glow, int color, @Nullable String gtMaterial) {
        if (phases.isEmpty()) {
            throw new IllegalArgumentException("substance " + id + " has no phase data");
        }
        this.id = id;
        this.graph = graph;
        this.formulaCache = formulaCache;
        this.smiles = smiles;
        this.lattice = lattice;
        this.ionic = ionic;
        this.phases = Collections.unmodifiableMap(new EnumMap<>(phases));
        this.saturation = saturation;
        this.glow = glow.length == 3 ? glow.clone() : new int[]{800, 1500, 2000};
        this.color = color;
        this.gtMaterial = gtMaterial;
    }

    public ResourceLocation id() {
        return id;
    }

    public AtomGraph graph() {
        return graph;
    }

    /** 身份：规范化原子图哈希。 */
    public String identity() {
        return graph.canonicalHash();
    }

    @Nullable
    public String formulaCache() {
        return formulaCache;
    }

    @Nullable
    public String smiles() {
        return smiles;
    }

    @Nullable
    public Lattice lattice() {
        return lattice;
    }

    public boolean ionic() {
        return ionic;
    }

    public Map<Phase, PhaseData> phases() {
        return phases;
    }

    public Optional<PhaseData> phase(Phase phase) {
        return Optional.ofNullable(phases.get(phase));
    }

    public boolean hasPhase(Phase phase) {
        return phases.containsKey(phase);
    }

    @Nullable
    public Saturation saturation() {
        return saturation;
    }

    public int[] glow() {
        return glow.clone();
    }

    public int color() {
        return color;
    }

    @Nullable
    public String gtMaterial() {
        return gtMaterial;
    }

    /** 摩尔质量 g/mol：由原子图逐原子求和（同位素钉住则用精确质量）。 */
    public double molarMass(ElementTable elements) {
        return graph.molarMass(elements);
    }

    /** 同素异形体/晶格标签（diamond / graphite / amorphous），只作身份区分。 */
    public record Lattice(String type, String value) {
    }

    /** 蒸气压曲线（目前只支持 Antoine）。 */
    public record Saturation(String type, double a, double b, double c, double rangeMin, double rangeMax) {

        public static Saturation antoine(double a, double b, double c, double rangeMin, double rangeMax) {
            return new Saturation("antoine", a, b, c, rangeMin, rangeMax);
        }
    }
}