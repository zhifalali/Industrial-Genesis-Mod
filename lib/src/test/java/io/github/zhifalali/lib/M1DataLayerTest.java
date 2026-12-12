package io.github.zhifalali.lib;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import io.github.zhifalali.lib.chem.AtomGraph;
import io.github.zhifalali.lib.chem.BondEnergyTable;
import io.github.zhifalali.lib.chem.Element;
import io.github.zhifalali.lib.chem.ElementTable;
import io.github.zhifalali.lib.chem.Formula;
import io.github.zhifalali.lib.chem.GraphExpansion;
import io.github.zhifalali.lib.data.ElementJson;
import io.github.zhifalali.lib.data.GroupDef;
import io.github.zhifalali.lib.data.IsotopeProfile;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** M1 数据层验收（任务书 M1）：元素、公式、原子图、组宏展开、键能表、同位素与守恒。 */
class M1DataLayerTest {

    private static ElementTable elements() {
        List<Element> list = new ArrayList<>();
        for (String symbol : List.of("H", "C", "N", "O", "Na", "Cl", "Ar", "Fe", "Cu", "Sn")) {
            String path = "/data/zhifalali/elements/" + symbol + ".json";
            try (var stream = M1DataLayerTest.class.getResourceAsStream(path)) {
                if (stream == null) {
                    throw new IllegalStateException("missing resource " + path);
                }
                JsonObject json = new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), JsonObject.class);
                list.add(ElementJson.read(json));
            } catch (Exception e) {
                throw new IllegalStateException("failed to load " + path, e);
            }
        }
        return ElementTable.of(list);
    }

    private static BondEnergyTable bondEnergies() {
        return BondEnergyTable.of(List.of(
                new BondEnergyTable.Entry("H", "H", 1, 436.0),
                new BondEnergyTable.Entry("O", "H", 1, 463.0),
                new BondEnergyTable.Entry("C", "H", 1, 413.0),
                new BondEnergyTable.Entry("C", "C", 1, 348.0),
                new BondEnergyTable.Entry("C", "O", 1, 358.0),
                new BondEnergyTable.Entry("C", "O", 2, 745.0),
                new BondEnergyTable.Entry("O", "O", 2, 498.0),
                new BondEnergyTable.Entry("N", "N", 3, 945.0)));
    }

    private static AtomGraph water(ElementTable table) {
        return AtomGraph.build(
                List.of(new AtomGraph.Atom("O", "O", null), new AtomGraph.Atom("H0", "H", null),
                        new AtomGraph.Atom("H1", "H", null)),
                List.of(new AtomGraph.Bond(1, 0, 1, null), new AtomGraph.Bond(2, 0, 1, null)), table, false);
    }

    private static AtomGraph heavyWater(ElementTable table) {
        return AtomGraph.build(
                List.of(new AtomGraph.Atom("O", "O", null), new AtomGraph.Atom("D0", "H", 2),
                        new AtomGraph.Atom("D1", "H", 2)),
                List.of(new AtomGraph.Bond(1, 0, 1, null), new AtomGraph.Bond(2, 0, 1, null)), table, false);
    }

    private static AtomGraph ethanol(ElementTable table) {
        List<AtomGraph.Atom> atoms = List.of(
                new AtomGraph.Atom("C0", "C", null), new AtomGraph.Atom("C1", "C", null),
                new AtomGraph.Atom("O0", "O", null),
                new AtomGraph.Atom("H0", "H", null), new AtomGraph.Atom("H1", "H", null), new AtomGraph.Atom("H2", "H", null),
                new AtomGraph.Atom("H3", "H", null), new AtomGraph.Atom("H4", "H", null), new AtomGraph.Atom("H5", "H", null));
        List<AtomGraph.Bond> bonds = List.of(
                new AtomGraph.Bond(0, 1, 1, null), new AtomGraph.Bond(0, 3, 1, null), new AtomGraph.Bond(0, 4, 1, null),
                new AtomGraph.Bond(0, 5, 1, null), new AtomGraph.Bond(1, 6, 1, null), new AtomGraph.Bond(1, 7, 1, null),
                new AtomGraph.Bond(1, 2, 1, null), new AtomGraph.Bond(2, 8, 1, null));
        return AtomGraph.build(atoms, bonds, table, false);
    }

    private static GroupDef methyl() {
        return new GroupDef("functional",
                List.of(new AtomGraph.Atom("C", "C", null), new AtomGraph.Atom("H0", "H", null),
                        new AtomGraph.Atom("H1", "H", null), new AtomGraph.Atom("H2", "H", null)),
                List.of(new GroupDef.Bond("C", "H0", 1, null), new GroupDef.Bond("C", "H1", 1, null),
                        new GroupDef.Bond("C", "H2", 1, null)),
                List.of(new GroupDef.Port("C", 1)));
    }

    private static GroupDef hydroxyl() {
        return new GroupDef("functional",
                List.of(new AtomGraph.Atom("O", "O", null), new AtomGraph.Atom("H", "H", null)),
                List.of(new GroupDef.Bond("O", "H", 1, null)),
                List.of(new GroupDef.Port("O", 1)));
    }

    @Test
    void elementsLoadWithMasses() {
        ElementTable table = elements();
        assertEquals(1, table.require("H").atomicNumber());
        assertTrue(table.require("H").atomicMass() > 1.0 && table.require("H").atomicMass() < 1.02);
        assertEquals(10, table.size());
    }

    @Test
    void waterMolarMassMatchesFormula() {
        ElementTable table = elements();
        AtomGraph graph = water(table);
        assertEquals(18.015, graph.molarMass(table), 0.02);
        assertEquals(Formula.parse("H2O").molarMass(table), graph.molarMass(table), 1e-9);
        assertEquals(Map.of("H", 2, "O", 1), graph.elementCounts());
    }

    @Test
    void heavyWaterIsADifferentSubstance() {
        ElementTable table = elements();
        AtomGraph light = water(table);
        AtomGraph heavy = heavyWater(table);
        assertNotEquals(light.canonicalHash(), heavy.canonicalHash());
        assertTrue(heavy.molarMass(table) > 20.0);
        assertEquals(Map.of("H", 2, "O", 1), heavy.elementCounts());
    }

    @Test
    void groupExpansionPreservesIdentity() {
        ElementTable table = elements();
        List<AtomGraph.Atom> hostAtoms = List.of(
                new AtomGraph.Atom("C0", "C", null), new AtomGraph.Atom("H0", "H", null), new AtomGraph.Atom("H1", "H", null));
        List<GraphExpansion.HostBond> hostBonds = List.of(
                new GraphExpansion.HostBond("C0", "H0", 1, null),
                new GraphExpansion.HostBond("C0", "H1", 1, null),
                new GraphExpansion.HostBond("C0", "me.C", 1, null),
                new GraphExpansion.HostBond("C0", "oh.O", 1, null));
        List<GraphExpansion.Instance> groups = List.of(
                new GraphExpansion.Instance("me", methyl()),
                new GraphExpansion.Instance("oh", hydroxyl()));
        List<String> warnings = new ArrayList<>();
        AtomGraph grouped = GraphExpansion.expand(hostAtoms, hostBonds, groups, table, bondEnergies(), false, warnings);
        AtomGraph flat = ethanol(table);
        assertEquals(flat.canonicalHash(), grouped.canonicalHash());
        assertEquals(flat.molarMass(table), grouped.molarMass(table), 1e-9);
        assertTrue(warnings.isEmpty(), "unexpected warnings: " + warnings);
    }

    @Test
    void isomersShareFormulaButNotIdentity() {
        ElementTable table = elements();
        AtomGraph ethanol = ethanol(table);
        List<AtomGraph.Atom> atoms = List.of(
                new AtomGraph.Atom("C0", "C", null), new AtomGraph.Atom("C1", "C", null),
                new AtomGraph.Atom("O0", "O", null),
                new AtomGraph.Atom("H0", "H", null), new AtomGraph.Atom("H1", "H", null), new AtomGraph.Atom("H2", "H", null),
                new AtomGraph.Atom("H3", "H", null), new AtomGraph.Atom("H4", "H", null), new AtomGraph.Atom("H5", "H", null));
        List<AtomGraph.Bond> bonds = List.of(
                new AtomGraph.Bond(0, 2, 1, null), new AtomGraph.Bond(2, 1, 1, null),
                new AtomGraph.Bond(0, 3, 1, null), new AtomGraph.Bond(0, 4, 1, null), new AtomGraph.Bond(0, 5, 1, null),
                new AtomGraph.Bond(1, 6, 1, null), new AtomGraph.Bond(1, 7, 1, null), new AtomGraph.Bond(1, 8, 1, null));
        AtomGraph ether = AtomGraph.build(atoms, bonds, table, false);
        assertEquals(ethanol.elementCounts(), ether.elementCounts());
        assertNotEquals(ethanol.canonicalHash(), ether.canonicalHash());
    }

    @Test
    void valenceOverflowIsRejected() {
        ElementTable table = elements();
        List<AtomGraph.Atom> atoms = List.of(
                new AtomGraph.Atom("C", "C", null), new AtomGraph.Atom("H0", "H", null), new AtomGraph.Atom("H1", "H", null),
                new AtomGraph.Atom("H2", "H", null), new AtomGraph.Atom("H3", "H", null), new AtomGraph.Atom("H4", "H", null));
        List<AtomGraph.Bond> bonds = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            bonds.add(new AtomGraph.Bond(0, i, 1, null));
        }
        assertThrows(IllegalArgumentException.class, () -> AtomGraph.build(atoms, bonds, table, false));
    }

    @Test
    void unconsumedGroupPortIsRejected() {
        ElementTable table = elements();
        List<AtomGraph.Atom> hostAtoms = List.of(new AtomGraph.Atom("C0", "C", null));
        List<GraphExpansion.HostBond> hostBonds = List.of(new GraphExpansion.HostBond("C0", "me.C", 1, null));
        List<GraphExpansion.Instance> groups = List.of(
                new GraphExpansion.Instance("me", methyl()),
                new GraphExpansion.Instance("oh", hydroxyl()));
        assertThrows(IllegalArgumentException.class,
                () -> GraphExpansion.expand(hostAtoms, hostBonds, groups, table, bondEnergies(), false, new ArrayList<>()));
    }

    @Test
    void missingBondEnergyWarnsAndFallsBackToZero() {
        ElementTable table = elements();
        List<AtomGraph.Atom> hostAtoms = List.of(
                new AtomGraph.Atom("O", "O", null), new AtomGraph.Atom("H0", "H", null), new AtomGraph.Atom("H1", "H", null));
        List<GraphExpansion.HostBond> hostBonds = List.of(
                new GraphExpansion.HostBond("H0", "O", 1, null), new GraphExpansion.HostBond("H1", "O", 1, null));
        List<String> warnings = new ArrayList<>();
        AtomGraph graph = GraphExpansion.expand(hostAtoms, hostBonds, List.of(), table, BondEnergyTable.EMPTY, false, warnings);
        assertEquals(3, graph.size());
        assertFalse(warnings.isEmpty());
        assertTrue(warnings.get(0).contains("bond_energy missing"));
    }

    @Test
    void isotopeProfileSplitsConservatively() {
        IsotopeProfile half = IsotopeProfile.of(Map.of("H", Map.of(1, 0.5, 2, 0.5)));
        Map<Integer, Integer> parts = half.split("H", 1, 10);
        int sum = parts.values().stream().mapToInt(Integer::intValue).sum();
        assertEquals(10, sum);
        assertEquals(5, parts.get(1));
        assertEquals(5, parts.get(2));
        assertEquals(IsotopeProfile.NATURAL, IsotopeProfile.merge(half, 10, IsotopeProfile.NATURAL, 10));
    }

    @Test
    void formulaRejectsGarbage() {
        assertThrows(IllegalArgumentException.class, () -> Formula.parse("H2O)"));
        assertEquals(Map.of("C", 2, "H", 6, "O", 1), Formula.parse("C2H6O").counts());
    }
}