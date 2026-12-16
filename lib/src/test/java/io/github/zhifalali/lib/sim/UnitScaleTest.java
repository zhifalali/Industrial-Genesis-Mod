package io.github.zhifalali.lib.sim;

import io.github.zhifalali.lib.cell.Cell;
import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.core.Units;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnitScaleTest {

    @Test
    void defaultScaleDerivesEveryUnitFromS() {
        UnitScale s = UnitScale.DEFAULT;
        assertEquals(1, s.scale());
        assertEquals(60, s.sideLength());
        assertEquals(216_000, s.cellCapacity());
        assertEquals(216, s.uPerMb());
        assertEquals(60, s.levels());
        assertEquals(3_600, s.uPerLevel());
        assertEquals(4_320, s.drainThreshold());
        assertEquals(1_000_000.0 / 216_000.0, s.waterGramsPerU(), 1.0e-12);
        assertEquals(10_460.0, s.waterVaporizationKjPerU(), 1.0e-9);
        assertEquals(19.4, s.waterHeatCapacityJPerUK(), 1.0e-12);
        assertEquals(1_550.0, s.waterFusionKjPerU(), 1.0e-9);
        assertFalse(s.requiresHighScaleWarning());
    }

    @Test
    void scaleTwoAndFourApplyTheExpectedPowers() {
        UnitScale two = UnitScale.of(2);
        assertEquals(120, two.sideLength());
        assertEquals(1_728_000, two.cellCapacity());
        assertEquals(1_728, two.uPerMb());
        assertEquals(120, two.levels());
        assertEquals(14_400, two.uPerLevel());
        assertEquals(34_560, two.drainThreshold());
        assertEquals(1_000_000.0 / 1_728_000.0, two.waterGramsPerU(), 1.0e-12);
        assertEquals(1_307.5, two.waterVaporizationKjPerU(), 1.0e-9);
        assertEquals(2.425, two.waterHeatCapacityJPerUK(), 1.0e-12);
        assertEquals(193.75, two.waterFusionKjPerU(), 1.0e-9);
        assertFalse(two.requiresHighScaleWarning());

        UnitScale four = UnitScale.of(4);
        assertEquals(240, four.sideLength());
        assertEquals(13_824_000, four.cellCapacity());
        assertEquals(13_824, four.uPerMb());
        assertEquals(240, four.levels());
        assertEquals(57_600, four.uPerLevel());
        assertEquals(276_480, four.drainThreshold());
        assertEquals(10_460.0 / 64.0, four.waterVaporizationKjPerU(), 1.0e-9);
        assertTrue(four.requiresHighScaleWarning());
    }

    @Test
    void conversionsLevelsAndDrainingUseIntegerMath() {
        UnitScale s = UnitScale.DEFAULT;
        assertEquals(216_000, s.mbToU(1_000));
        assertEquals(0, s.uToMb(215));
        assertEquals(1, s.uToMb(216));
        assertEquals(0, s.level(-50));
        assertEquals(0, s.level(3_599));
        assertEquals(1, s.level(3_600));
        assertEquals(60, s.level(216_000));
        assertEquals(1.0F, s.renderHeight(216_000));
        assertTrue(s.drained(4_319));
        assertFalse(s.drained(4_320));
        assertThrows(IllegalArgumentException.class, () -> s.mbToU(-1));
        assertThrows(IllegalArgumentException.class, () -> s.uToMb(-1));
        assertThrows(ArithmeticException.class, () -> s.mbToU(Long.MAX_VALUE));
    }

    @Test
    void rejectsInvalidAndUnrepresentableScales() {
        assertThrows(IllegalArgumentException.class, () -> UnitScale.of(0));
        assertThrows(IllegalArgumentException.class, () -> UnitScale.of(-1));
        assertThrows(ArithmeticException.class, () -> UnitScale.of(40_000));
    }

    @Test
    void legacyDefaultUnitsAndCellUseTheNewCapacity() {
        assertEquals(216_000, Units.CELL_CAPACITY);
        assertEquals(216, Units.MB_TO_U);
        assertEquals(60, Units.RENDER_LEVELS);
        assertEquals(3_600, Units.U_PER_LEVEL);
        assertEquals(4_320, Units.DRAIN_THRESHOLD);
        assertEquals(216_000, Units.mbToU(1_000));
        assertEquals(59, Units.level(215_999));
        assertEquals(1.0F, Units.renderHeight(216_000));
        assertTrue(Units.drained(4_319));

        Cell cell = new Cell();
        ResourceLocation water = ResourceLocation.fromNamespaceAndPath("zhifalali", "water");
        assertEquals(216_000, cell.addLiquid(water, 300_000));
        assertEquals(216_000, cell.total());
        assertEquals(0, cell.free());
        assertEquals(0, cell.addLiquid(water, 1));
    }
}
