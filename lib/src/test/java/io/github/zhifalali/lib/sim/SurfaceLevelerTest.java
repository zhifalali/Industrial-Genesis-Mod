package io.github.zhifalali.lib.sim;

import io.github.zhifalali.lib.core.UnitScale;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SurfaceLevelerTest {

    private static void assertConservesAndRespectsBounds(UnitScale scale, long... amounts) {
        long[] before = Arrays.copyOf(amounts, amounts.length);
        long[] delta = SurfaceLeveler.plan(scale, amounts);
        assertEquals(0, Arrays.stream(delta).sum(), "delta sum");
        for (int i = 0; i < delta.length; i++) {
            assertEquals(before[i], amounts[i], "planner must not mutate input");
            long after = before[i] + delta[i];
            assertEquals(true, after >= 0 && after <= scale.cellCapacity(), "result bounds");
            assertEquals(true, Math.abs(delta[i]) <= scale.uPerLevel(), "one level per cell");
        }
    }

    @Test
    void balancesWithRoundedUpRemainderInMemberOrder() {
        UnitScale scale = UnitScale.DEFAULT;
        long[] amounts = {3_601, 0};
        long[] delta = SurfaceLeveler.plan(scale, amounts);
        assertArrayEquals(new long[]{-1_800, 1_800}, delta);
        assertArrayEquals(new long[]{1_801, 1_800}, add(amounts, delta));
        assertConservesAndRespectsBounds(scale, amounts);
    }

    @Test
    void threeCellRemainderDoesNotCreateOrDestroyUnits() {
        long[] delta = SurfaceLeveler.plan(UnitScale.DEFAULT, 100, 0, 0);
        assertArrayEquals(new long[]{-66, 33, 33}, delta);
        assertConservesAndRespectsBounds(UnitScale.DEFAULT, 100, 0, 0);
    }

    @Test
    void fullCellSharingFourNeighboursIsCappedAtOneLevel() {
        long[] delta = SurfaceLeveler.plan(UnitScale.DEFAULT, 216_000, 0, 0, 0, 0);
        assertArrayEquals(new long[]{-3_600, 900, 900, 900, 900}, delta);
        assertConservesAndRespectsBounds(UnitScale.DEFAULT, 216_000, 0, 0, 0, 0);
    }

    @Test
    void scaledStepAndCapacityAreUsedForScaleTwo() {
        UnitScale scale = UnitScale.of(2);
        long[] amounts = {1_728_000, 0, 0, 0, 0};
        long[] delta = SurfaceLeveler.plan(scale, amounts);
        assertArrayEquals(new long[]{-14_400, 3_600, 3_600, 3_600, 3_600}, delta);
        assertConservesAndRespectsBounds(scale, amounts);
    }

    @Test
    void emptyFullAndAlreadyFlatBodiesNeedNoMovement() {
        assertArrayEquals(new long[0], SurfaceLeveler.plan(UnitScale.DEFAULT));
        assertArrayEquals(new long[]{0, 0, 0}, SurfaceLeveler.plan(UnitScale.DEFAULT, 0, 0, 0));
        assertArrayEquals(new long[]{0, 0, 0}, SurfaceLeveler.plan(
                UnitScale.DEFAULT, 216_000, 216_000, 216_000));
        assertConservesAndRespectsBounds(UnitScale.DEFAULT, 216_000, 216_000, 216_000);
    }

    @Test
    void rejectsAmountsOutsideTheScaleCapacity() {
        assertThrows(IllegalArgumentException.class, () -> SurfaceLeveler.plan(UnitScale.DEFAULT, -1));
        assertThrows(IllegalArgumentException.class, () -> SurfaceLeveler.plan(UnitScale.DEFAULT, 216_001));
        assertThrows(NullPointerException.class, () -> SurfaceLeveler.plan(UnitScale.DEFAULT, (long[]) null));
    }

    @Test
    void conservesAndRespectsBoundsAcrossRepresentativePatterns() {
        UnitScale scale = UnitScale.DEFAULT;
        long[][] patterns = {
                {0, 216_000},
                {216_000, 216_000, 0, 0},
                {1, 0, 0, 0, 0},
                {215_999, 1, 100, 3_600, 0, 216_000},
                {7, 7, 7, 7},
                {0, 0, 0, 100_000, 100_000, 0, 50_000}
        };
        for (long[] pattern : patterns) {
            assertConservesAndRespectsBounds(scale, pattern);
        }
    }

    private static long[] add(long[] left, long[] right) {
        long[] result = new long[left.length];
        for (int i = 0; i < left.length; i++) {
            result[i] = left[i] + right[i];
        }
        return result;
    }
}
