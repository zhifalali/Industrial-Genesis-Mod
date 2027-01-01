package io.github.zhifalali.lib.solid;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SolidCompositionTest {

    @Test
    void zeroQuantitiesAreOmittedAndAmountsAreSorted() {
        SolidComposition composition = SolidComposition.of(Map.of("sand", 120L, "stone", 0L, "gravel", 30L));
        assertEquals(150L, composition.total());
        assertEquals(120L, composition.amountOf("sand"));
        assertEquals(30L, composition.amountOf("gravel"));
        assertEquals(0L, composition.amountOf("stone"));
        assertFalse(composition.amounts().containsKey("stone"));
        assertEquals(java.util.List.of("gravel", "sand"), java.util.List.copyOf(composition.amounts().keySet()));
        assertTrue(SolidComposition.of("sand", 0L).isEmpty());
        assertEquals(SolidComposition.empty(), SolidComposition.of("sand", 0L));
    }

    @Test
    void plusAndMinusConserveEachComponent() {
        SolidComposition first = SolidComposition.of(Map.of("sand", 500L, "gravel", 100L));
        SolidComposition second = SolidComposition.of(Map.of("sand", 200L, "stone", 50L));
        SolidComposition sum = first.plus(second);
        assertEquals(700L, sum.amountOf("sand"));
        assertEquals(100L, sum.amountOf("gravel"));
        assertEquals(50L, sum.amountOf("stone"));
        assertEquals(850L, sum.total());
        SolidComposition back = sum.minus(second);
        assertEquals(first, back);
        assertEquals(SolidComposition.empty(), first.minus(first));
        assertThrows(IllegalArgumentException.class, () -> first.minus(second));
    }

    @Test
    void takeSplitsMultiComponentCompositionByLargestRemainder() {
        SolidComposition all = SolidComposition.of(Map.of("a", 2L, "b", 1L, "c", 1L));
        SolidComposition two = all.take(2L);
        assertEquals(2L, two.total());
        SolidComposition rest = all.minus(two);
        assertEquals(all.total(), two.total() + rest.total());
        for (String id : all.amounts().keySet()) {
            assertEquals(all.amountOf(id), two.amountOf(id) + rest.amountOf(id));
        }
        // 按比例向下取整共得 a=1、b=0、c=0（共 1 u），还差 1 u：最大余数相同按字典序补，b 得 1。
        assertEquals(1L, two.amountOf("a"));
        assertEquals(1L, two.amountOf("b"));
        assertEquals(0L, two.amountOf("c"));
    }

    @Test
    void takeHandlesBoundsAndConservesTotalForEveryPrefix() {
        SolidComposition all = SolidComposition.of(Map.of("sand", 700L, "salt", 30L, "wood_chips", 270L));
        long total = all.total();
        assertEquals(total, all.take(total).total());
        assertEquals(all, all.take(total));
        assertEquals(all, all.take(total + 100L));
        assertTrue(all.take(0L).isEmpty());
        for (long units = 0L; units <= total; units += 37L) {
            SolidComposition part = all.take(units);
            assertEquals(units, part.total());
            SolidComposition rest = all.minus(part);
            assertEquals(total, part.total() + rest.total());
            for (String id : all.amounts().keySet()) {
                assertEquals(all.amountOf(id), part.amountOf(id) + rest.amountOf(id));
            }
        }
    }

    @Test
    void invalidArgumentsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> SolidComposition.of("sand", -1L));
        assertThrows(IllegalArgumentException.class, () -> SolidComposition.of(" ", 1L));
        Map<String, Long> negative = new HashMap<>();
        negative.put("sand", -5L);
        assertThrows(IllegalArgumentException.class, () -> SolidComposition.of(negative));
        assertThrows(NullPointerException.class, () -> SolidComposition.of("sand", 1L).amountOf(null));
        assertThrows(IllegalArgumentException.class, () -> SolidComposition.of("sand", 1L).take(-1L));
    }
}
