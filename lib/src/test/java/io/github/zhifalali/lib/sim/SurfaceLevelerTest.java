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
        for (UnitScale scale : UnitScaleTest.TEST_SCALES) {
            long step = scale.uPerLevel();
            long[] amounts = {step + 1, 0};
            long[] delta = SurfaceLeveler.plan(scale, amounts);
            assertArrayEquals(new long[]{-step / 2, step / 2}, delta, scale.toString());
            assertArrayEquals(new long[]{step / 2 + 1, step / 2}, add(amounts, delta), scale.toString());
            assertConservesAndRespectsBounds(scale, amounts);
        }
    }

    @Test
    void threeCellRemainderDoesNotCreateOrDestroyUnits() {
        for (UnitScale scale : UnitScaleTest.TEST_SCALES) {
            long[] delta = SurfaceLeveler.plan(scale, 100, 0, 0);
            assertArrayEquals(new long[]{-66, 33, 33}, delta, scale.toString());
            assertConservesAndRespectsBounds(scale, 100, 0, 0);
        }
    }

    @Test
    void fullCellSharingFourNeighboursIsCappedAtOneLevel() {
        for (UnitScale scale : UnitScaleTest.TEST_SCALES) {
            long cap = scale.cellCapacity();
            long step = scale.uPerLevel();
            long[] amounts = {cap, 0, 0, 0, 0};
            long[] delta = SurfaceLeveler.plan(scale, amounts);
            assertArrayEquals(new long[]{-step, step / 4, step / 4, step / 4, step / 4}, delta, scale.toString());
            assertConservesAndRespectsBounds(scale, amounts);
        }
    }

    @Test
    void scaledStepAndCapacityAreUsedForScaleTwo() {
        for (UnitScale scale : new UnitScale[]{UnitScale.of(2), UnitScale.ofBase(10, 2)}) {
            long cap = scale.cellCapacity();
            long step = scale.uPerLevel();
            long[] amounts = {cap, 0, 0, 0, 0};
            long[] delta = SurfaceLeveler.plan(scale, amounts);
            assertArrayEquals(new long[]{-step, step / 4, step / 4, step / 4, step / 4}, delta, scale.toString());
            assertConservesAndRespectsBounds(scale, amounts);
        }
        UnitScale two = UnitScale.of(2);
        assertEquals(1_600, two.uPerLevel());
        assertEquals(64_000, two.cellCapacity());
        assertArrayEquals(new long[]{-1_600, 400, 400, 400, 400},
                SurfaceLeveler.plan(two, 64_000, 0, 0, 0, 0));
    }

    @Test
    void emptyFullAndAlreadyFlatBodiesNeedNoMovement() {
        for (UnitScale scale : UnitScaleTest.TEST_SCALES) {
            long cap = scale.cellCapacity();
            assertArrayEquals(new long[0], SurfaceLeveler.plan(scale), scale.toString());
            assertArrayEquals(new long[]{0, 0, 0}, SurfaceLeveler.plan(scale, 0, 0, 0), scale.toString());
            assertArrayEquals(new long[]{0, 0, 0},
                    SurfaceLeveler.plan(scale, cap, cap, cap), scale.toString());
            assertConservesAndRespectsBounds(scale, cap, cap, cap);
        }
    }

    @Test
    void rejectsAmountsOutsideTheScaleCapacity() {
        for (UnitScale scale : UnitScaleTest.TEST_SCALES) {
            long cap = scale.cellCapacity();
            assertThrows(IllegalArgumentException.class, () -> SurfaceLeveler.plan(scale, -1), scale.toString());
            assertThrows(IllegalArgumentException.class, () -> SurfaceLeveler.plan(scale, cap + 1), scale.toString());
            assertThrows(NullPointerException.class, () -> SurfaceLeveler.plan(scale, (long[]) null));
        }
    }

    @Test
    void conservesAndRespectsBoundsAcrossRepresentativePatterns() {
        for (UnitScale scale : UnitScaleTest.TEST_SCALES) {
            long cap = scale.cellCapacity();
            long step = scale.uPerLevel();
            long[][] patterns = {
                    {0, cap},
                    {cap, cap, 0, 0},
                    {1, 0, 0, 0, 0},
                    {cap - 1, 1, 100, step, 0, cap},
                    {7, 7, 7, 7},
                    {0, 0, 0, cap / 2, cap / 2, 0, cap / 4}
            };
            for (long[] pattern : patterns) {
                assertConservesAndRespectsBounds(scale, pattern);
            }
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
