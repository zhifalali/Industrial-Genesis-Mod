package io.github.zhifalali.lib.data;

import com.google.gson.JsonObject;
import io.github.zhifalali.lib.chem.ElementTable;
import io.github.zhifalali.lib.chem.Formula;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 纯物质（任务书 R12 / 附录 C.2）。
 *
 * <p>物质只记录身份与物性：化学式用于由元素表算摩尔质量；有机物用 SMILES 字符串作身份，
 * 不解析结构；晶体可带晶格标记，仅作未来物性覆盖槽位。</p>
 */
public final class Substance {

    private final ResourceLocation id;
    private final String formulaText;
    @Nullable
    private final Formula formula;
    @Nullable
    private final Structure structure;
    private final Map<Phase, PhaseData> phases;
    @Nullable
    private final Saturation saturation;
    private final int[] glow;
    private final int color;
    @Nullable
    private final String gtMaterial;
    @Nullable
    private Double molarMass;

    public Substance(
            ResourceLocation id,
            @Nullable String formulaText,
            @Nullable Structure structure,
            Map<Phase, PhaseData> phases,
            @Nullable Saturation saturation,
            int[] glow,
            int color,
            @Nullable String gtMaterial) {
        if (phases.isEmpty()) {
            throw new IllegalArgumentException("substance " + id + " has no phase data");
        }
        this.id = id;
        this.formulaText = formulaText;
        this.formula = formulaText == null || formulaText.isBlank() ? null : Formula.parse(formulaText);
        this.structure = structure;
        this.phases = Collections.unmodifiableMap(new EnumMap<>(phases));
        this.saturation = saturation;
        this.glow = glow.length == 3 ? glow.clone() : new int[]{800, 1500, 2000};
        this.color = color;
        this.gtMaterial = gtMaterial;
    }

    public ResourceLocation id() {
        return id;
    }

    @Nullable
    public String formulaText() {
        return formulaText;
    }

    @Nullable
    public Formula formula() {
        return formula;
    }

    @Nullable
    public Structure structure() {
        return structure;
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

    /**
     * 摩尔质量 g/mol：由化学式 × 元素表算出（1 u = 1 g/mol）。
     *
     * @throws IllegalStateException    没有化学式
     * @throws IllegalArgumentException 元素表缺元素
     */
    public double molarMass(ElementTable elements) {
        if (formula == null) {
            throw new IllegalStateException("substance " + id + " has no formula; molar mass is undefined");
        }
        if (molarMass == null) {
            molarMass = formula.molarMass(elements);
        }
        return molarMass;
    }

    /** 化学式里元素表缺失的符号（加载期告警用）。 */
    public List<String> unknownElements(ElementTable elements) {
        return formula == null ? List.of() : formula.unknownElements(elements);
    }

    /** 有机物的身份串：只记录，不解析（任务书 R13）。 */
    public record Structure(String type, String value) {
    }

    /** 蒸气压曲线（附录 C.2 的 {@code saturation}，目前只支持 Antoine）。 */
    public record Saturation(String type, double a, double b, double c, double rangeMin, double rangeMax) {

        public static Saturation antoine(double a, double b, double c, double rangeMin, double rangeMax) {
            return new Saturation("antoine", a, b, c, rangeMin, rangeMax);
        }
    }

    /** 供加载器构造：从 JSON 里读到的原始片段，避免 Substance 直接依赖 Gson 细节。 */
    public static Substance fromJson(ResourceLocation id, JsonObject json) {
        return SubstanceJson.read(id, json);
    }
}