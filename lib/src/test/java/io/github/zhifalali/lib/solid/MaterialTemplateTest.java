package io.github.zhifalali.lib.solid;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MaterialTemplateTest {

    @Test
    void defaultsSeparateSoftAndHardMaterials() {
        MaterialTable table = MaterialTable.defaults();
        assertTrue(table.template("dirt").isSoft());
        assertTrue(table.template("clay").isSoft());
        assertTrue(table.template("snow").isSoft());
        assertTrue(table.hardnessClass("sand") == HardnessClass.SOFT);
        assertTrue(table.hardnessClass("stone") == HardnessClass.HARD);
        assertTrue(table.hardnessClass("iron") == HardnessClass.HARD);
        assertFalse(table.template("stone").isFluidizable());
        assertTrue(table.template("gravel").isSoft());
        assertFalse(table.template("gravel").isFluidizable());
        assertEquals(HardnessClass.HARD, table.template("unregistered_material").hardnessClass());
        assertTrue(table.ids().containsAll(java.util.List.of("dirt", "clay", "sand", "gravel", "stone")));
    }

    @Test
    void jsonParsesMoistureAndFluidizeFields() {
        MaterialTemplate t = MaterialTemplateJson.read("clay", JsonParser.parseString(
                "{\"hardness_class\":\"soft\",\"capacity\":0.4,\"init\":0.05,\"diffuse\":0.01,"
                        + "\"diffuse_interval\":5,\"downward\":true,\"evap\":0.002,\"evap_interval\":10,"
                        + "\"merge_tolerance\":0.03,\"fluidize\":{\"threshold\":0.3,"
                        + "\"product\":\"clay_slurry\",\"fine_fraction\":0.9}}").getAsJsonObject());
        assertEquals("clay", t.id());
        assertEquals(HardnessClass.SOFT, t.hardnessClass());
        assertEquals(0.4D, t.capacity());
        assertEquals(0.05D, t.init());
        assertEquals(5, t.diffuseInterval());
        assertEquals(10, t.evapInterval());
        assertEquals(0.03D, t.mergeTolerance());
        assertTrue(t.isFluidizable());
        assertEquals("clay_slurry", t.product());
        assertEquals(0.9D, t.fineFraction());
        assertEquals(34L, t.scaled(0.85D, 40L));
    }

    @Test
    void jsonMissingOptionalFieldsFallsBackToHard() {
        MaterialTemplate t = MaterialTemplateJson.read("mystery",
                JsonParser.parseString("{\"hardness_class\":\"hard\"}").getAsJsonObject());
        assertEquals(HardnessClass.HARD, t.hardnessClass());
        assertEquals(0.0D, t.capacity());
        assertEquals(10, t.diffuseInterval());
        assertEquals(20, t.evapInterval());
        assertEquals(0.05D, t.mergeTolerance());
        assertFalse(t.isFluidizable());
    }

    @Test
    void invalidTemplatesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new MaterialTemplate("bad", HardnessClass.SOFT,
                0.1D, 0.2D, 0.0D, 10, true, 0.0D, 20, 0.05D, 0.0D, "", 0.0D));
        assertThrows(IllegalArgumentException.class, () -> new MaterialTemplate("bad", HardnessClass.HARD,
                0.1D, 0.0D, 0.0D, 10, true, 0.0D, 20, 0.05D, 0.0D, "", 0.0D));
        assertThrows(IllegalArgumentException.class, () -> new MaterialTemplate("bad", HardnessClass.SOFT,
                0.3D, 0.0D, 0.0D, 10, true, 0.0D, 20, 0.05D, 0.25D, "", 0.5D));
        assertThrows(IllegalArgumentException.class, () -> new MaterialTemplate("bad", HardnessClass.SOFT,
                0.3D, 0.0D, 0.0D, 0, true, 0.0D, 20, 0.05D, 0.0D, "", 0.0D));
        assertThrows(IllegalArgumentException.class, () -> HardnessClass.parse("rock"));
    }

    @Test
    void overridesReplaceSameIdAndKeepOtherDefaults() {
        MaterialTemplate custom = new MaterialTemplate("dirt", HardnessClass.SOFT, 0.5D, 0.05D,
                0.01D, 4, true, 0.0D, 20, 0.1D, 0.0D, "", 0.0D);
        MaterialTable table = MaterialTable.withOverrides(Map.of("dirt", custom));
        assertEquals(0.5D, table.template("dirt").capacity());
        assertEquals(0.40D, table.template("clay").capacity());
        assertEquals(0.0D, table.template("dirt").fluidizeThreshold());
        assertFalse(table.template("dirt").isFluidizable());
        assertSame(MaterialTable.defaults(), MaterialTable.withOverrides(Map.of()));
    }

    @Test
    void liquidAttributesKeepPositiveEntriesAndSubtractCleanly() {
        LiquidAttributes empty = LiquidAttributes.empty();
        assertTrue(empty.isEmpty());
        assertEquals(0L, empty.moisture());
        LiquidAttributes a = empty.plus(LiquidAttributes.MOISTURE, 100L).plus("brine", 20L);
        assertEquals(100L, a.moisture());
        assertEquals(20L, a.amountOf("brine"));
        assertEquals(120L, a.total());
        assertEquals(80L, a.minus(LiquidAttributes.MOISTURE, 20L).moisture());
        assertTrue(a.minus("brine", 20L).amountOf("brine") == 0L);
        assertThrows(IllegalArgumentException.class, () -> a.minus("brine", 21L));
        assertTrue(LiquidAttributes.of("water", 0L).isEmpty());
        assertEquals("moisture", LiquidAttributes.MOISTURE);
    }
}