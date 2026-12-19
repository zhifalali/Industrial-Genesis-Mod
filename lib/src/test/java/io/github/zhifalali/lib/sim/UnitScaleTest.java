package io.github.zhifalali.lib.sim;

import io.github.zhifalali.lib.cell.Cell;
import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.core.Units;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnitScaleTest {

    /** 测试矩阵：两个基边长 10/20，以及 S=2；B=60 用作旧值回归对照。 */
    static final UnitScale[] TEST_SCALES = {
            UnitScale.ofBase(10, 1),
            UnitScale.ofBase(10, 2),
            UnitScale.ofBase(20, 1),
            UnitScale.ofBase(20, 2),
            UnitScale.ofBase(60, 1)
    };

    private static final double REFERENCE_VOLUME = 216_000.0;

    @Test
    void defaultScaleIsBaseTwentyScaleOne() {
        UnitScale s = UnitScale.DEFAULT;
        assertSame(s, UnitScale.of(1));
        assertSame(s, UnitScale.ofBase(20, 1));
        assertEquals(20, s.baseSide());
        assertEquals(20, UnitScale.DEFAULT_BASE_SIDE);
        assertEquals(1, s.scale());
        assertEquals(20, s.sideLength());
        assertEquals(8_000, s.cellCapacity());
        assertEquals(8, s.uPerMb());
        assertEquals(20, s.levels());
        assertEquals(400, s.uPerLevel());
        assertEquals(160, s.drainThreshold());
        assertEquals(1_000_000.0 / 8_000.0, s.waterGramsPerU(), 1.0e-12);
        assertEquals(10_460.0 * REFERENCE_VOLUME / 8_000.0, s.waterVaporizationKjPerU(), 1.0e-9);
        assertEquals(19.4 * REFERENCE_VOLUME / 8_000.0, s.waterHeatCapacityJPerUK(), 1.0e-12);
        assertEquals(1_550.0 * REFERENCE_VOLUME / 8_000.0, s.waterFusionKjPerU(), 1.0e-9);
        assertFalse(s.requiresHighScaleWarning());
    }

    @Test
    void everyScaleDerivesFromBaseAndScale() {
        for (UnitScale s : TEST_SCALES) {
            long side = (long) s.baseSide() * s.scale();
            long capacity = side * side * side;
            assertEquals(side, s.sideLength(), s.toString());
            assertEquals(side, s.levels(), s.toString());
            assertEquals(side * side, s.uPerLevel(), s.toString());
            assertEquals(capacity, s.cellCapacity(), s.toString());
            assertEquals(capacity / 1_000L, s.uPerMb(), s.toString());
            assertEquals(capacity / 50L, s.drainThreshold(), s.toString());
            assertEquals(1_000_000.0 / capacity, s.waterGramsPerU(), 1.0e-12, s.toString());
            assertEquals(10_460.0 * REFERENCE_VOLUME / capacity, s.waterVaporizationKjPerU(), 1.0e-9, s.toString());
            assertEquals(19.4 * REFERENCE_VOLUME / capacity, s.waterHeatCapacityJPerUK(), 1.0e-12, s.toString());
            assertEquals(1_550.0 * REFERENCE_VOLUME / capacity, s.waterFusionKjPerU(), 1.0e-9, s.toString());
            assertEquals(side >= UnitScale.HIGH_SCALE_WARNING_SIDE, s.requiresHighScaleWarning(), s.toString());
        }
    }

    @Test
    void baseTenDefaultsUseBaseSideInEveryFormula() {
        UnitScale ten = UnitScale.ofBase(10, 1);
        assertEquals(10, ten.baseSide());
        assertEquals(10, ten.sideLength());
        assertEquals(1_000, ten.cellCapacity());
        assertEquals(1, ten.uPerMb());
        assertEquals(10, ten.levels());
        assertEquals(100, ten.uPerLevel());
        assertEquals(20, ten.drainThreshold());
        assertEquals(1_000.0, ten.waterGramsPerU(), 1.0e-12);
        assertEquals(10_460.0 * 216.0, ten.waterVaporizationKjPerU(), 1.0e-9);
        assertEquals(19.4 * 216.0, ten.waterHeatCapacityJPerUK(), 1.0e-12);
        assertEquals(1_550.0 * 216.0, ten.waterFusionKjPerU(), 1.0e-9);
        assertFalse(ten.requiresHighScaleWarning());
    }

    @Test
    void baseTenScaleTwoHasSideTwentyButKeepsItsBaseIdentity() {
        UnitScale tenTwo = UnitScale.ofBase(10, 2);
        assertEquals(10, tenTwo.baseSide());
        assertEquals(2, tenTwo.scale());
        assertEquals(20, tenTwo.sideLength());
        assertEquals(8_000, tenTwo.cellCapacity());
        assertEquals(8, tenTwo.uPerMb());
        assertEquals(20, tenTwo.levels());
        assertEquals(400, tenTwo.uPerLevel());
        assertEquals(160, tenTwo.drainThreshold());
        // 数值与 B=20,S=1 相同，但 UnitScale 身份区分 (B,S)。
        assertEquals(UnitScale.DEFAULT.cellCapacity(), tenTwo.cellCapacity());
        assertNotEquals(UnitScale.DEFAULT, tenTwo);
        assertEquals(UnitScale.ofBase(10, 2), UnitScale.ofBase(10, 2));
        assertEquals(UnitScale.ofBase(10, 2).hashCode(), UnitScale.ofBase(10, 2).hashCode());
        assertNotEquals(UnitScale.ofBase(10, 2), UnitScale.ofBase(20, 1));
    }

    @Test
    void legacyBaseSixtyReproducesTheOldNumbers() {
        UnitScale legacy = UnitScale.ofBase(60, 1);
        assertEquals(60, legacy.sideLength());
        assertEquals(216_000, legacy.cellCapacity());
        assertEquals(216, legacy.uPerMb());
        assertEquals(60, legacy.levels());
        assertEquals(3_600, legacy.uPerLevel());
        assertEquals(4_320, legacy.drainThreshold());
        assertEquals(1_000_000.0 / 216_000.0, legacy.waterGramsPerU(), 1.0e-12);
        assertEquals(10_460.0, legacy.waterVaporizationKjPerU(), 1.0e-9);
        assertEquals(19.4, legacy.waterHeatCapacityJPerUK(), 1.0e-12);
        assertEquals(1_550.0, legacy.waterFusionKjPerU(), 1.0e-9);
    }

    @Test
    void scalesTwoAndFourApplyTheExpectedPowers() {
        UnitScale two = UnitScale.of(2);
        assertEquals(20, two.baseSide());
        assertEquals(40, two.sideLength());
        assertEquals(64_000, two.cellCapacity());
        assertEquals(64, two.uPerMb());
        assertEquals(40, two.levels());
        assertEquals(1_600, two.uPerLevel());
        assertEquals(1_280, two.drainThreshold());
        assertEquals(1_000_000.0 / 64_000.0, two.waterGramsPerU(), 1.0e-12);
        assertEquals(10_460.0 * REFERENCE_VOLUME / 64_000.0, two.waterVaporizationKjPerU(), 1.0e-9);
        assertFalse(two.requiresHighScaleWarning());

        UnitScale four = UnitScale.of(4);
        assertEquals(80, four.sideLength());
        assertEquals(512_000, four.cellCapacity());
        assertEquals(512, four.uPerMb());
        assertEquals(80, four.levels());
        assertEquals(6_400, four.uPerLevel());
        assertEquals(10_240, four.drainThreshold());
        assertFalse(four.requiresHighScaleWarning());
    }

    @Test
    void highScaleWarningStartsAtSide240() {
        assertTrue(UnitScale.ofBase(20, 12).requiresHighScaleWarning());
        assertEquals(240, UnitScale.ofBase(20, 12).sideLength());
        assertTrue(UnitScale.ofBase(10, 24).requiresHighScaleWarning());
        assertFalse(UnitScale.ofBase(20, 11).requiresHighScaleWarning());
        assertFalse(UnitScale.ofBase(10, 23).requiresHighScaleWarning());
    }

    @Test
    void conversionsLevelsAndDrainingUseIntegerMath() {
        for (UnitScale s : TEST_SCALES) {
            long capacity = s.cellCapacity();
            long step = s.uPerLevel();
            long uPerMb = s.uPerMb();
            assertEquals(capacity, s.mbToU(1_000), s.toString());
            assertEquals(uPerMb, s.mbToU(1));
            assertEquals(0, s.uToMb(uPerMb - 1), s.toString());
            assertEquals(1, s.uToMb(uPerMb), s.toString());
            assertEquals(999, s.uToMb(capacity - 1), s.toString());
            assertEquals(0, s.level(-50), s.toString());
            assertEquals(0, s.level(step - 1), s.toString());
            assertEquals(1, s.level(step), s.toString());
            assertEquals(s.levels(), s.level(capacity), s.toString());
            assertEquals(s.levels(), s.level(capacity + step), s.toString()); // level() 先 clamp 到 capacity
            assertEquals(1.0F, s.renderHeight(capacity), s.toString());
            assertEquals(0.5F, s.renderHeight(capacity / 2), s.toString());
            assertEquals(0.0F, s.renderHeight(step - 1), s.toString());
            assertTrue(s.drained(s.drainThreshold() - 1), s.toString());
            assertFalse(s.drained(s.drainThreshold()), s.toString());
            assertThrows(IllegalArgumentException.class, () -> s.mbToU(-1));
            assertThrows(IllegalArgumentException.class, () -> s.uToMb(-1));
            if (uPerMb == 1L) {
                // B=10,S=1：1 mB = 1 u，乘 1 不溢出
                assertEquals(Long.MAX_VALUE, s.mbToU(Long.MAX_VALUE));
            } else {
                assertThrows(ArithmeticException.class, () -> s.mbToU(Long.MAX_VALUE));
            }
        }
    }

    @Test
    void rejectsInvalidBaseAndScaleValues() {
        assertThrows(IllegalArgumentException.class, () -> UnitScale.of(0));
        assertThrows(IllegalArgumentException.class, () -> UnitScale.of(-1));
        assertThrows(IllegalArgumentException.class, () -> UnitScale.ofBase(0, 1));
        assertThrows(IllegalArgumentException.class, () -> UnitScale.ofBase(5, 1));
        assertThrows(IllegalArgumentException.class, () -> UnitScale.ofBase(15, 1));
        assertThrows(IllegalArgumentException.class, () -> UnitScale.ofBase(-10, 1));
        assertThrows(IllegalArgumentException.class, () -> UnitScale.ofBase(20, 0));
        // side=20*40,000=800,000，立方 5.12e17 仍可表示；再大才溢出。
        assertEquals(512_000_000_000_000_000L, UnitScale.of(40_000).cellCapacity());
        assertThrows(ArithmeticException.class, () -> UnitScale.ofBase(20, 200_000));
        assertThrows(ArithmeticException.class, () -> UnitScale.ofBase(10, 2_000_000));
    }

    @Test
    void unitsConstantsFollowTheDefaultScale() {
        assertEquals(UnitScale.DEFAULT.cellCapacity(), Units.CELL_CAPACITY);
        assertEquals(8_000, Units.CELL_CAPACITY);
        assertEquals(8, Units.MB_TO_U);
        assertEquals(20, Units.RENDER_LEVELS);
        assertEquals(400, Units.U_PER_LEVEL);
        assertEquals(160, Units.DRAIN_THRESHOLD);
        assertEquals(8_000, Units.mbToU(1_000));
        assertEquals(19, Units.level(7_999));
        assertEquals(1.0F, Units.renderHeight(8_000));
        assertTrue(Units.drained(159));
        assertFalse(Units.drained(160));

        Cell cell = new Cell();
        ResourceLocation water = ResourceLocation.fromNamespaceAndPath("zhifalali", "water");
        assertEquals(8_000, cell.addLiquid(water, 300_000));
        assertEquals(8_000, cell.total());
        assertEquals(0, cell.free());
        assertEquals(0, cell.addLiquid(water, 1));
    }
}
