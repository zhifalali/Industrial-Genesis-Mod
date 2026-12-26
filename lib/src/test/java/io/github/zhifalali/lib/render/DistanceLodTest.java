package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.core.UnitScale;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DistanceLodTest {

    private static final UnitScale B20S1 = UnitScale.ofBase(20, 1);
    private static final UnitScale B10S1 = UnitScale.ofBase(10, 1);
    private static final UnitScale B10S2 = UnitScale.ofBase(10, 2);
    private static final UnitScale B20S2 = UnitScale.ofBase(20, 2);
    private static final UnitScale B60S1 = UnitScale.ofBase(60, 1);

    private static final double[] MAX = {5.0D, 10.0D, 15.0D, 25.0D, 35.0D, 45.0D, 60.0D, 80.0D};
    private static final int[] UX = {1, 2, 5, 10, 10, 20, 20, 40};
    private static final int[] UY = {1, 2, 5, 5, 10, 10, 20, 40};
    private static final int[] UZ = {1, 2, 5, 10, 10, 20, 20, 40};

    @Test
    void bandsFollowTheDistanceTableWithInclusiveUpperBounds() {
        assertEquals(8, DistanceLod.bandCount());
        assertEquals(0, DistanceLod.band(0.0D));
        for (int i = 0; i < MAX.length; i++) {
            assertEquals(i, DistanceLod.band(MAX[i] * MAX[i]), "band at inclusive max " + MAX[i]);
            assertEquals(MAX[i], DistanceLod.maxDistance(i), 0.0D);
            if (i > 0) {
                double justBeyond = (MAX[i - 1] + 1.0E-4D);
                assertEquals(i, DistanceLod.band(justBeyond * justBeyond),
                        "band just beyond " + MAX[i - 1]);
            }
        }
        assertEquals(7, DistanceLod.band(80.0001D * 80.0001D), "beyond 80 stays coarsest");
        assertEquals(7, DistanceLod.band(1.0E12D));
        assertEquals(0, DistanceLod.band(-4.0D));
        assertEquals(0, DistanceLod.band(Double.NaN));
    }

    @Test
    void firstFourBandsAreFixedUnitsAndRemainingBandsMultiplyScale() {
        UnitScale[] scales = {B20S1, B10S1, B10S2, B20S2, B60S1};
        for (UnitScale scale : scales) {
            int s = scale.scale();
            for (int band = 0; band < DistanceLod.BAND_COUNT; band++) {
                int multiplier = band < 4 ? 1 : s;
                assertEquals(UX[band] * multiplier, DistanceLod.unitX(scale, band),
                        "unitX " + scale + " band " + band);
                assertEquals(UY[band] * multiplier, DistanceLod.unitY(scale, band),
                        "unitY " + scale + " band " + band);
                assertEquals(UZ[band] * multiplier, DistanceLod.unitZ(scale, band),
                        "unitZ " + scale + " band " + band);
            }
        }
        // B=10,S=2：前四档仍是固定 u 值，不随 S 翻倍；后四档才乘 S。
        assertEquals(1, DistanceLod.unitX(B10S2, DistanceLod.BAND_FINE));
        assertEquals(2, DistanceLod.unitY(B10S2, DistanceLod.BAND_2));
        assertEquals(5, DistanceLod.unitZ(B10S2, DistanceLod.BAND_5));
        assertEquals(10, DistanceLod.unitX(B10S2, DistanceLod.BAND_10_5_10));
        assertEquals(5, DistanceLod.unitY(B10S2, DistanceLod.BAND_10_5_10));
        assertEquals(10, DistanceLod.unitZ(B10S2, DistanceLod.BAND_10_5_10));
        assertEquals(20, DistanceLod.unitX(B10S2, DistanceLod.BAND_10));
        assertEquals(20, DistanceLod.unitY(B10S2, DistanceLod.BAND_20_10_20));
        assertEquals(40, DistanceLod.unitX(B10S2, DistanceLod.BAND_20_10_20));
        assertEquals(80, DistanceLod.unitZ(B10S2, DistanceLod.BAND_40));
        // 默认 B=20,S=1 的具体数字：5 格内 (1,1,1)，45..60 格是 (20,10,20)/(20,20,20)，80 格以上 (40,40,40)。
        assertEquals(1, DistanceLod.unitY(B20S1, DistanceLod.BAND_FINE));
        assertEquals(2, DistanceLod.unitY(B20S1, DistanceLod.BAND_2));
        assertEquals(5, DistanceLod.unitY(B20S1, DistanceLod.BAND_5));
        assertEquals(5, DistanceLod.unitY(B20S1, DistanceLod.BAND_10_5_10));
        assertEquals(10, DistanceLod.unitY(B20S1, DistanceLod.BAND_10));
        assertEquals(10, DistanceLod.unitY(B20S1, DistanceLod.BAND_20_10_20));
        assertEquals(20, DistanceLod.unitY(B20S1, DistanceLod.BAND_20));
        assertEquals(40, DistanceLod.unitY(B20S1, DistanceLod.BAND_40));
        assertEquals(20, DistanceLod.unitX(B20S1, DistanceLod.BAND_20_10_20));
        assertEquals(20, DistanceLod.unitZ(B20S1, DistanceLod.BAND_20_10_20));
    }

    @Test
    void groupingHappensOnlyOnAxesWhoseDisplayUnitExceedsCellSide() {
        // 默认 B=20,S=1：L=20，只有 80 格档的 40u 大于边长，合并 2x2x2 格。
        for (int band = 0; band <= DistanceLod.BAND_20; band++) {
            assertEquals(1, DistanceLod.groupX(B20S1, band), "B20S1 band " + band);
            assertEquals(1, DistanceLod.groupY(B20S1, band));
            assertEquals(1, DistanceLod.groupZ(B20S1, band));
            assertFalse(DistanceLod.isGrouped(B20S1, band));
        }
        assertEquals(2, DistanceLod.groupX(B20S1, DistanceLod.BAND_40));
        assertEquals(2, DistanceLod.groupY(B20S1, DistanceLod.BAND_40));
        assertEquals(2, DistanceLod.groupZ(B20S1, DistanceLod.BAND_40));
        assertTrue(DistanceLod.isGrouped(B20S1, DistanceLod.BAND_40));

        // B=10,S=1：L=10，20u 档合并 2 格，40u 档合并 4 格；band5 只在 x/z 合并，y 不合并。
        assertEquals(1, DistanceLod.groupX(B10S1, DistanceLod.BAND_10_5_10));
        assertEquals(1, DistanceLod.groupY(B10S1, DistanceLod.BAND_10_5_10));
        assertEquals(2, DistanceLod.groupX(B10S1, DistanceLod.BAND_20_10_20));
        assertEquals(1, DistanceLod.groupY(B10S1, DistanceLod.BAND_20_10_20));
        assertEquals(2, DistanceLod.groupZ(B10S1, DistanceLod.BAND_20_10_20));
        assertTrue(DistanceLod.isGrouped(B10S1, DistanceLod.BAND_20_10_20));
        assertEquals(2, DistanceLod.groupX(B10S1, DistanceLod.BAND_20));
        assertEquals(2, DistanceLod.groupY(B10S1, DistanceLod.BAND_20));
        assertEquals(4, DistanceLod.groupX(B10S1, DistanceLod.BAND_40));
        assertEquals(4, DistanceLod.groupY(B10S1, DistanceLod.BAND_40));
        assertEquals(4, DistanceLod.groupZ(B10S1, DistanceLod.BAND_40));

        // B=10,S=2：L=20，显示单位随 S 翻倍，与 B=20,S=1 的合并模式一致。
        assertEquals(40, DistanceLod.unitX(B10S2, DistanceLod.BAND_20_10_20));
        assertEquals(20, DistanceLod.unitY(B10S2, DistanceLod.BAND_20_10_20));
        assertEquals(40, DistanceLod.unitZ(B10S2, DistanceLod.BAND_20_10_20));
        assertEquals(2, DistanceLod.groupX(B10S2, DistanceLod.BAND_20_10_20));
        assertEquals(1, DistanceLod.groupY(B10S2, DistanceLod.BAND_20_10_20));
        assertEquals(4, DistanceLod.groupX(B10S2, DistanceLod.BAND_40));

        // B=60,S=1：L=60，所有显示单位都不超过边长，最粗档也不合并。
        for (int band = 0; band < DistanceLod.BAND_COUNT; band++) {
            assertEquals(1, DistanceLod.groupX(B60S1, band));
            assertEquals(1, DistanceLod.groupY(B60S1, band));
            assertEquals(1, DistanceLod.groupZ(B60S1, band));
            assertFalse(DistanceLod.isGrouped(B60S1, band));
        }
    }

    @Test
    void quantizedHeightRoundsUpToWholeUnits() {
        assertEquals(0, DistanceLod.quantizedHeight(0, 5));
        assertEquals(0, DistanceLod.quantizedHeight(-3, 5));
        assertEquals(2, DistanceLod.quantizedHeight(1, 2));
        assertEquals(2, DistanceLod.quantizedHeight(2, 2));
        assertEquals(4, DistanceLod.quantizedHeight(3, 2));
        assertEquals(5, DistanceLod.quantizedHeight(1, 5));
        assertEquals(5, DistanceLod.quantizedHeight(5, 5));
        assertEquals(10, DistanceLod.quantizedHeight(6, 5));
        assertEquals(20, DistanceLod.quantizedHeight(1, 20));
        assertEquals(20, DistanceLod.quantizedHeight(20, 20));
        assertEquals(40, DistanceLod.quantizedHeight(21, 20));
        assertEquals(40, DistanceLod.quantizedHeight(21, 40));
        assertThrows(IllegalArgumentException.class, () -> DistanceLod.quantizedHeight(1, 0));
        assertThrows(IllegalArgumentException.class, () -> DistanceLod.quantizedHeight(1, -2));
    }

    @Test
    @SuppressWarnings("ConstantConditions")
    void invalidAndOutOfRangeInputsAreClampedOrRejected() {
        assertEquals(5.0D, DistanceLod.maxDistance(-10), 0.0D);
        assertEquals(80.0D, DistanceLod.maxDistance(999), 0.0D);
        assertThrows(NullPointerException.class, () -> DistanceLod.unitX(null, 0));
        assertThrows(NullPointerException.class, () -> DistanceLod.groupY(null, 0));
        assertThrows(IllegalArgumentException.class, () -> DistanceLod.unitY(B20S1, -1));
        assertThrows(IllegalArgumentException.class, () -> DistanceLod.unitZ(B20S1, DistanceLod.BAND_COUNT));
        assertThrows(IllegalArgumentException.class, () -> DistanceLod.groupX(B20S1, 8));
        assertThrows(IllegalArgumentException.class, () -> DistanceLod.isGrouped(B20S1, 9));
    }
}
