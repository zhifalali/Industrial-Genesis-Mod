package io.github.zhifalali.lib;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.zhifalali.lib.chem.AtomGraph;
import io.github.zhifalali.lib.chem.BondEnergyTable;
import io.github.zhifalali.lib.chem.Element;
import io.github.zhifalali.lib.chem.ElementTable;
import io.github.zhifalali.lib.chem.Formula;
import io.github.zhifalali.lib.chem.GraphExpansion;
import io.github.zhifalali.lib.core.Units;
import io.github.zhifalali.lib.data.ElementJson;
import io.github.zhifalali.lib.data.GroupDef;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 种子数据体检：不依赖 Minecraft，直接用 Gson 读打包内的 JSON，
 * 复现 {@code SubstanceJson} 的原子图构建与公式比对，防止数据写错到运行时才发现。
 */
class SeedDataTest {

    private static final List<String> SUBSTANCES = List.of(
            "water", "heavy_water", "iron", "copper", "tin", "carbon_graphite", "sodium_chloride",
            "oxygen", "nitrogen", "argon", "carbon_dioxide", "ethanol", "dimethyl_ether",
            "test_alcohol", "test_grouped_ethanol");

    private final Gson gson = new Gson();

    private JsonObject readJson(String path) {
        try (var stream = SeedDataTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("missing resource " + path);
            }
            return gson.fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), JsonObject.class);
        } catch (Exception e) {
            throw new IllegalStateException("failed to read " + path, e);
        }
    }

    private ElementTable elements() {
        List<Element> list = new ArrayList<>();
        for (String symbol : List.of("H", "C", "N", "O", "Na", "Cl", "Ar", "Fe", "Cu", "Sn")) {
            list.add(ElementJson.read(readJson("/data/zhifalali/elements/" + symbol + ".json")));
        }
        return ElementTable.of(list);
    }

    private GroupDef group(String id) {
        JsonObject json = readJson("/data/zhifalali/groups/" + id + ".json");
        List<AtomGraph.Atom> atoms = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("atoms")) {
            JsonObject a = e.getAsJsonObject();
            atoms.add(new AtomGraph.Atom(a.get("k").getAsString(), a.get("el").getAsString(), null));
        }
        List<GroupDef.Bond> bonds = new ArrayList<>();
        if (json.has("bonds")) {
            for (JsonElement e : json.getAsJsonArray("bonds")) {
                JsonObject b = e.getAsJsonObject();
                bonds.add(new GroupDef.Bond(b.get("a").getAsString(), b.get("b").getAsString(), b.get("order").getAsInt(), null));
            }
        }
        List<GroupDef.Port> ports = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("ports")) {
            JsonObject p = e.getAsJsonObject();
            ports.add(new GroupDef.Port(p.get("atom").getAsString(), p.get("order").getAsInt()));
        }
        return new GroupDef(json.has("kind") ? json.get("kind").getAsString() : "functional", atoms, bonds, ports);
    }

    private BondEnergyTable bondEnergies() {
        JsonObject json = readJson("/data/zhifalali/bond_energy.json");
        List<BondEnergyTable.Entry> entries = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("bonds")) {
            JsonObject b = e.getAsJsonObject();
            entries.add(new BondEnergyTable.Entry(b.get("a").getAsString(), b.get("b").getAsString(),
                    b.get("order").getAsInt(), b.get("energy").getAsDouble()));
        }
        return BondEnergyTable.of(entries);
    }

    @Test
    void everySeedSubstanceBuildsAndMatchesFormula() {
        ElementTable elements = elements();
        BondEnergyTable energies = bondEnergies();
        for (String name : SUBSTANCES) {
            JsonObject json = readJson("/data/zhifalali/substances/" + name + ".json");
            String formula = json.get("formula").getAsString();
            List<AtomGraph.Atom> hostAtoms = new ArrayList<>();
            for (JsonElement e : json.getAsJsonArray("atoms")) {
                JsonObject a = e.getAsJsonObject();
                hostAtoms.add(new AtomGraph.Atom(a.get("k").getAsString(), a.get("el").getAsString(),
                        a.has("isotope") ? a.get("isotope").getAsInt() : null));
            }
            List<GraphExpansion.HostBond> hostBonds = new ArrayList<>();
            if (json.has("bonds")) {
                for (JsonElement e : json.getAsJsonArray("bonds")) {
                    JsonObject b = e.getAsJsonObject();
                    hostBonds.add(new GraphExpansion.HostBond(b.get("a").getAsString(), b.get("b").getAsString(),
                            b.get("order").getAsInt(), null));
                }
            }
            List<GraphExpansion.Instance> groups = new ArrayList<>();
            if (json.has("groups")) {
                for (JsonElement e : json.getAsJsonArray("groups")) {
                    JsonObject g = e.getAsJsonObject();
                    String type = g.get("t").getAsString();
                    groups.add(new GraphExpansion.Instance(g.get("k").getAsString(), group(type.substring(type.indexOf(':') + 1))));
                }
            }
            boolean ionic = json.has("ionic") && json.get("ionic").getAsBoolean();
            AtomGraph graph = GraphExpansion.expand(hostAtoms, hostBonds, groups, elements, energies, ionic, new ArrayList<>());
            String normalized = formula.replace("D", "H").replace("T", "H");
            assertEquals(Formula.parse(normalized).counts(), graph.elementCounts(), "formula mismatch for " + name);
        }
    }

    @Test
    void heavyWaterDeclaresTwoDeuterium() {
        ElementTable elements = elements();
        JsonObject json = readJson("/data/zhifalali/substances/heavy_water.json");
        List<AtomGraph.Atom> atoms = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("atoms")) {
            JsonObject a = e.getAsJsonObject();
            atoms.add(new AtomGraph.Atom(a.get("k").getAsString(), a.get("el").getAsString(),
                    a.has("isotope") ? a.get("isotope").getAsInt() : null));
        }
        assertEquals(2, atoms.stream().filter(a -> Integer.valueOf(2).equals(a.isotope())).count());
        long deuteriumMass = atoms.stream().filter(a -> Integer.valueOf(2).equals(a.isotope())).count();
        AtomGraph graph = AtomGraph.build(atoms, List.of(
                new AtomGraph.Bond(0, 2, 1, null), new AtomGraph.Bond(1, 2, 1, null)), elements, false);
        Map<String, Integer> counts = new LinkedHashMap<>(graph.elementCounts());
        assertEquals(Map.of("H", 2, "O", 1), counts);
        assertEquals(2, deuteriumMass);
    }

    @Test
    void dataFileTemperaturesAreCelsiusAndConversionIsKelvin() {
        assertEquals(273.15, Units.celsiusToKelvin(0.0), 1e-9);
        assertEquals(373.15, Units.celsiusToKelvin(100.0), 1e-9);
        assertEquals(1811.15, Units.celsiusToKelvin(1538.0), 1e-9);
        JsonObject water = readJson("/data/zhifalali/substances/water.json").getAsJsonObject("phases");
        assertEquals(0.0, water.getAsJsonObject("solid").getAsJsonObject("melting").get("t").getAsDouble(), 1e-9);
        assertEquals(100.0, water.getAsJsonObject("gas").getAsJsonObject("boiling").get("t").getAsDouble(), 1e-9);
    }
}
