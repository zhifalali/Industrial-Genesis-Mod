package io.github.zhifalali.lib;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.zhifalali.lib.cell.Cell;
import io.github.zhifalali.lib.chem.Element;
import io.github.zhifalali.lib.chem.ElementTable;
import io.github.zhifalali.lib.chem.Formula;
import io.github.zhifalali.lib.data.DataLoader;
import io.github.zhifalali.lib.data.Phase;
import io.github.zhifalali.lib.data.Substance;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1 验收：元素表算 M、纯净物/异构体、三态表示、固液同格体积记账（任务书 §6 M1）。
 */
class M1DataLayerTest {

    private static final Element H = element(1, "H", iso(1, 0.999885, 1.007825), iso(2, 0.000115, 2.014102));
    private static final Element C = element(6, "C", iso(12, 0.9893, 12.0), iso(13, 0.0107, 13.003355));
    private static final Element N = element(7, "N", iso(14, 0.99636, 14.003074), iso(15, 0.00364, 15.000109));
    private static final Element O = element(8, "O", iso(16, 0.99757, 15.994915), iso(17, 0.00038, 16.999132), iso(18, 0.00205, 17.99916));
    private static final Element Na = element(11, "Na", iso(23, 1.0, 22.98977));
    private static final Element Cl = element(17, "Cl", iso(35, 0.7578, 34.968853), iso(37, 0.2422, 36.965903));
    private static final Element Ca = element(20, "Ca", iso(40, 0.96941, 39.962591), iso(44, 0.02086, 43.955482));
    private static final Element Fe = element(26, "Fe", iso(54, 0.05845, 53.939611), iso(56, 0.91754, 55.934938),
            iso(57, 0.02119, 56.935394), iso(58, 0.00282, 57.933276));

    private static final ElementTable TABLE = ElementTable.of(List.of(H, C, N, O, Na, Cl, Ca, Fe));
    private static final ResourceLocation WATER = new ResourceLocation("zhifalali:water");

    private static Element element(int number, String symbol, Element.Isotope... isotopes) {
        return new Element(number, symbol, List.of(isotopes));
    }

    private static Element.Isotope iso(int massNumber, double abundance, double mass) {
        return new Element.Isotope(massNumber, abundance, mass);
    }

    // ---------- 化学式与摩尔质量 ----------

    @Test
    void waterMolarMass() {
        Formula formula = Formula.parse("H2O");
        assertEquals(2, formula.counts().get("H"));
        assertEquals(1, formula.counts().get("O"));
        assertEquals(18.0153, formula.molarMass(TABLE), 0.01);
    }

    @Test
    void carbonDioxideMolarMass() {
        assertEquals(44.0095, Formula.parse("CO2").molarMass(TABLE), 0.05);
    }

    @Test
    void sodiumChlorideMolarMass() {
        assertEquals(58.4423, Formula.parse("NaCl").molarMass(TABLE), 0.05);
    }

    @Test
    void parenthesesAreSupported() {
        Formula formula = Formula.parse("Ca(OH)2");
        assertEquals(1, formula.counts().get("Ca"));
        assertEquals(2, formula.counts().get("O"));
        assertEquals(2, formula.counts().get("H"));
        assertEquals(74.09, formula.molarMass(TABLE), 0.05);
    }

    @Test
    void invalidFormulaIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> Formula.parse("H2O)"));
        assertThrows(IllegalArgumentException.class, () -> Formula.parse("2H2O"));
        assertThrows(IllegalArgumentException.class, () -> Formula.parse(""));
    }

    @Test
    void unknownElementIsReportedButNotFatal() {
        Formula formula = Formula.parse("Xx2O");
        assertEquals(List.of("Xx"), formula.unknownElements(TABLE));
        assertThrows(IllegalArgumentException.class, () -> formula.molarMass(TABLE));
    }

    // ---------- 固液同格体积记账（R0） ----------

    @Test
    void solidAndLiquidShareOneCell() {
        Cell cell = new Cell();
        assertEquals(20_000, cell.addLiquid(WATER, 20_000));
        assertEquals(10_000, cell.addSolid(WATER, 10_000));
        assertEquals(30_000, cell.total());
        assertEquals(24_000, cell.free());
        assertEquals(20_000, cell.liquidAmount(WATER));
        assertEquals(10_000, cell.solidAmount(WATER));
    }

    @Test
    void overflowIsClampedAndNeverExceedsCapacity() {
        Cell cell = new Cell();
        assertEquals(54_000, cell.addLiquid(WATER, 60_000));
        assertEquals(54_000, cell.total());
        assertEquals(0, cell.free());
        assertEquals(0, cell.addSolid(WATER, 1_000), "满格后不再接收固体");
        assertEquals(54_000, cell.total());
    }

    @Test
    void miningSolidFreesVolumeForLiquid() {
        Cell cell = new Cell();
        cell.addLiquid(WATER, 20_000);
        cell.addSolid(WATER, 10_000);
        assertEquals(10_000, cell.removeSolid(WATER, 10_000));
        assertEquals(20_000, cell.total());
        assertEquals(34_000, cell.addLiquid(WATER, 34_000));
        assertEquals(54_000, cell.total());
        assertTrue(cell.isFull());
    }

    @Test
    void removingMoreThanPresentReturnsWhatExisted() {
        Cell cell = new Cell();
        cell.addLiquid(WATER, 1_080);
        assertEquals(1_080, cell.removeLiquid(WATER, 54_000));
        assertTrue(cell.isEmpty());
    }

    // ---------- 物态 JSON ----------

    @Test
    void seedWaterJsonLoadsAllThreePhases() throws Exception {
        JsonObject json = readSeed("water.json");
        Substance water = DataLoader.parseSubstance(WATER, json);
        assertEquals(WATER, water.id());
        assertEquals("H2O", water.formulaText());
        assertTrue(water.hasPhase(Phase.SOLID));
        assertTrue(water.hasPhase(Phase.LIQUID));
        assertTrue(water.hasPhase(Phase.GAS));
        assertEquals(18.0153, water.molarMass(TABLE), 0.01);
        assertEquals(1000.0, water.phase(Phase.LIQUID).orElseThrow().density(), 0.001);
        assertFalse(water.phase(Phase.LIQUID).orElseThrow().densityModel() != null,
                "液相不应有 density_model");
    }

    @Test
    void organicSubstanceKeepsSmilesIdentity() throws Exception {
        Substance ethanol = DataLoader.parseSubstance(
                new ResourceLocation("zhifalali:ethanol"), readSeed("ethanol.json"));
        assertEquals("C2H6O", ethanol.formulaText());
        assertEquals("smiles", ethanol.structure().type());
        assertEquals("CCO", ethanol.structure().value());
        assertEquals(46.0688, ethanol.molarMass(TABLE), 0.05);
    }

    @Test
    void brokenSubstanceJsonThrows() {
        JsonObject json = JsonParser.parseString("{\"id\":\"zhifalali:broken\",\"phases\":{\"liquid\":{\"cp\":0}}}")
                .getAsJsonObject();
        assertThrows(IllegalArgumentException.class, () -> DataLoader.parseSubstance(new ResourceLocation("zhifalali:broken"), json));
    }

    private static JsonObject readSeed(String file) throws Exception {
        try (InputStream in = M1DataLayerTest.class.getResourceAsStream("/data/zhifalali/substances/" + file)) {
            if (in == null) {
                throw new IllegalStateException("missing test resource: " + file);
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}