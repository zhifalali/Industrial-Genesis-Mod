package io.github.zhifalali.lib.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.zhifalali.lib.chem.AtomGraph;
import io.github.zhifalali.lib.chem.BondEnergyTable;
import io.github.zhifalali.lib.chem.ElementTable;
import io.github.zhifalali.lib.chem.Formula;
import io.github.zhifalali.lib.chem.GraphExpansion;
import io.github.zhifalali.lib.core.Units;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@code substances/<id>.json} 解析（任务书 R12.2 / R13.1）。
 *
 * <p>物质 = 原子图：宿主原子 {@code atoms} + 宿主键 {@code bonds} + 组宏 {@code groups}。
 * 组宏展开交给 {@link GraphExpansion}（纯逻辑、可单测）。数据文件里的温度沿用任务书附录的 °C；加载时统一 +273.15 转成 K 存入 {@link PhaseData}（引擎内部一律 K）。</p>
 */
public final class SubstanceJson {

    private SubstanceJson() {
    }

    public static Substance read(ResourceLocation id, JsonObject json, ElementTable elements,
                                 GroupRegistry groups, BondEnergyTable bondEnergies, List<String> warnings) {
        String formula = requireString(json, "formula");
        boolean ionic = json.has("ionic") && json.get("ionic").getAsBoolean();
        String smiles = json.has("smiles") ? json.get("smiles").getAsString() : null;
        Substance.Lattice lattice = null;
        if (json.has("lattice")) {
            JsonObject latticeJson = json.getAsJsonObject("lattice");
            lattice = new Substance.Lattice(requireString(latticeJson, "type"), requireString(latticeJson, "value"));
        }

        List<AtomGraph.Atom> hostAtoms = new ArrayList<>();
        for (JsonElement element : requireArray(json, "atoms")) {
            JsonObject atom = element.getAsJsonObject();
            hostAtoms.add(new AtomGraph.Atom(requireString(atom, "k"), requireString(atom, "el"),
                    atom.has("isotope") && !atom.get("isotope").isJsonNull() ? atom.get("isotope").getAsInt() : null));
        }
        List<GraphExpansion.HostBond> hostBonds = new ArrayList<>();
        JsonArray bondsJson = json.getAsJsonArray("bonds");
        if (bondsJson != null) {
            for (JsonElement element : bondsJson) {
                JsonObject bond = element.getAsJsonObject();
                hostBonds.add(new GraphExpansion.HostBond(requireString(bond, "a"), requireString(bond, "b"),
                        bond.get("order").getAsInt(),
                        bond.has("energy") ? bond.get("energy").getAsDouble() : null));
            }
        }
        List<GraphExpansion.Instance> instances = new ArrayList<>();
        JsonArray groupsJson = json.getAsJsonArray("groups");
        if (groupsJson != null) {
            for (JsonElement element : groupsJson) {
                JsonObject group = element.getAsJsonObject();
                GroupDef def = groups.find(new ResourceLocation(requireString(group, "t"))).orElse(null);
                if (def == null) {
                    throw new IllegalArgumentException("unknown group " + group.get("t").getAsString());
                }
                instances.add(new GraphExpansion.Instance(requireString(group, "k"), def));
            }
        }

        AtomGraph graph = GraphExpansion.expand(hostAtoms, hostBonds, instances, elements, bondEnergies, ionic, warnings);
        verifyFormula(id, formula, graph);

        Map<Phase, PhaseData> phases = new EnumMap<>(Phase.class);
        JsonObject phasesJson = requireObject(json, "phases");
        for (Map.Entry<String, JsonElement> entry : phasesJson.entrySet()) {
            Phase phase = Phase.fromJsonKey(entry.getKey());
            phases.put(phase, readPhase(entry.getKey(), entry.getValue().getAsJsonObject()));
        }
        if (phases.isEmpty()) {
            throw new IllegalArgumentException("substance " + id + " has no phase data");
        }

        // 饱和蒸气压：Antoine 常数表惯用 °C 域（log10 P = A - B/(C + t°C)），此处原样保存 a/b/c 与适用温区；
        // 引擎按 K 计算时应代入 (T_K - 273.15)，勿把 a/b/c/range 当 K 用。
        Substance.Saturation saturation = null;
        if (json.has("saturation")) {
            JsonObject antoine = requireObject(json.getAsJsonObject("saturation"), "antoine");
            saturation = Substance.Saturation.antoine(
                    antoine.get("a").getAsDouble(), antoine.get("b").getAsDouble(), antoine.get("c").getAsDouble(),
                    antoine.has("min") ? antoine.get("min").getAsDouble() : -273.15,
                    antoine.has("max") ? antoine.get("max").getAsDouble() : 1.0E9);
        }
        int[] glow = readGlow(json);
        int color = json.has("color") ? json.get("color").getAsInt() : 0xFFFFFF;
        String gtMaterial = json.has("gt_material") ? json.get("gt_material").getAsString() : null;

        return new Substance(id, graph, formula, smiles, lattice, ionic, phases, saturation, glow, color, gtMaterial);
    }

    /** {@code formula} 只是缓存：与原子图的元素计数比对，D/T 归一为 H。 */
    private static void verifyFormula(ResourceLocation id, String formula, AtomGraph graph) {
        String normalized = formula.replace("D", "H").replace("T", "H");
        Map<String, Integer> expected;
        try {
            expected = Formula.parse(normalized).counts();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("substance " + id + " has unparsable formula " + formula + ": "
                    + e.getMessage(), e);
        }
        Map<String, Integer> actual = graph.elementCounts();
        if (!expected.equals(actual)) {
            throw new IllegalArgumentException("substance " + id + " formula " + formula + " declares " + expected
                    + " but graph has " + actual);
        }
    }

    private static int[] readGlow(JsonObject json) {
        if (!json.has("glow")) {
            return new int[]{800, 1500, 2000};
        }
        JsonArray array = json.getAsJsonArray("glow");
        int[] glow = new int[array.size()];
        for (int i = 0; i < array.size(); i++) {
            glow[i] = array.get(i).getAsInt();
        }
        return glow;
    }

    private static PhaseData readPhase(String phaseKey, JsonObject json) {
        if (!json.has("density")) {
            throw new IllegalArgumentException("phase " + phaseKey + " without density");
        }
        double density = json.get("density").getAsDouble();
        double cp = json.has("cp") ? json.get("cp").getAsDouble() : 1.0;
        if (!(cp > 0)) {
            throw new IllegalArgumentException("phase " + phaseKey + " has cp <= 0");
        }
        Double meltingT = null;
        Double meltingL = null;
        if (json.has("melting")) {
            JsonObject m = json.getAsJsonObject("melting");
            meltingT = Units.celsiusToKelvin(m.get("t").getAsDouble());
            meltingL = m.has("latent") ? m.get("latent").getAsDouble() : 0.0;
        }
        Double boilingT = null;
        Double boilingL = null;
        if (json.has("boiling")) {
            JsonObject b = json.getAsJsonObject("boiling");
            boilingT = Units.celsiusToKelvin(b.get("t").getAsDouble());
            boilingL = b.has("latent") ? b.get("latent").getAsDouble() : 0.0;
        }
        String densityModel = json.has("density_model")
                ? json.get("density_model").getAsString().toLowerCase(Locale.ROOT) : null;
        return new PhaseData(density, cp, meltingT, meltingL, boilingT, boilingL, densityModel);
    }

    private static JsonArray requireArray(JsonObject json, String key) {
        JsonArray array = json.getAsJsonArray(key);
        if (array == null) {
            throw new IllegalArgumentException("missing array: " + key);
        }
        return array;
    }

    private static JsonObject requireObject(JsonObject json, String key) {
        JsonObject object = json.getAsJsonObject(key);
        if (object == null) {
            throw new IllegalArgumentException("missing object: " + key);
        }
        return object;
    }

    private static String requireString(JsonObject json, String key) {
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("missing string: " + key);
        }
        return element.getAsString();
    }
}