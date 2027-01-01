package io.github.zhifalali.lib.solid;

import io.github.zhifalali.lib.core.UnitScale;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VoxelMaskTest {

    private static final UnitScale[] SCALES = {
            UnitScale.ofBase(10, 1),
            UnitScale.ofBase(10, 2),
            UnitScale.ofBase(20, 1),
            UnitScale.ofBase(20, 2),
            UnitScale.ofBase(60, 1)
    };

    @Test
    void sideVolumeAndWordCountFollowUnitScale() {
        for (UnitScale scale : SCALES) {
            int side = Math.toIntExact(scale.sideLength());
            int volume = Math.toIntExact(scale.cellCapacity());
            assertEquals(side * side * side, volume);
            VoxelMask empty = VoxelMask.empty(side);
            VoxelMask full = VoxelMask.full(side);
            assertEquals(volume, empty.volume());
            assertTrue(empty.isEmpty());
            assertEquals(0, empty.bitCount());
            assertEquals(volume, full.bitCount());
            assertFalse(full.isEmpty());
            assertEquals((volume + 63) / 64, full.toLongArray().length);
        }
    }

    @Test
    void defaultMaskUsesExactlyOneThousandBytes() {
        VoxelMask mask = VoxelMask.full(20);
        assertEquals(8000, mask.volume());
        assertEquals(125, mask.toLongArray().length);
        assertEquals(1000, mask.toLongArray().length * Long.BYTES);
    }

    @Test
    void builderSetsClearsAndFillsBox() {
        VoxelMask mask = VoxelMask.builder(20)
                .fillBox(2, 3, 4, 5, 7, 8)
                .build();
        assertEquals(3 * 4 * 4, mask.bitCount());
        assertTrue(mask.get(2, 3, 4));
        assertTrue(mask.get(4, 6, 7));
        assertFalse(mask.get(1, 3, 4));
        assertFalse(mask.get(5, 3, 4));
        assertFalse(mask.get(2, 7, 4));
        VoxelMask cleared = mask.withCleared(2, 3, 4);
        assertEquals(47, cleared.bitCount());
        assertFalse(cleared.get(2, 3, 4));
        assertTrue(mask.get(2, 3, 4));
        VoxelMask setAgain = cleared.withSet(2, 3, 4);
        assertEquals(mask, setAgain);
        assertEquals(mask, VoxelMask.builder(20).fillBox(2, 3, 4, 5, 7, 8).build());
    }

    @Test
    void indexAndBitAccessUseYThenZThenXOrder() {
        int side = 20;
        VoxelMask mask = VoxelMask.builder(side).set(1, 2, 3).build();
        int expectedIndex = (2 * side + 3) * side + 1;
        assertEquals(expectedIndex, VoxelMask.index(side, 1, 2, 3));
        assertTrue(mask.getAt(expectedIndex));
        assertEquals(1, mask.bitCount());
        assertFalse(mask.getAt(expectedIndex + 1));
    }

    @Test
    void longArrayRoundTripCopiesAndRejectsUnusedBits() {
        int side = 10;
        VoxelMask mask = VoxelMask.builder(side).set(0, 0, 0).set(9, 9, 9).set(4, 5, 6).build();
        long[] words = mask.toLongArray();
        VoxelMask decoded = VoxelMask.fromLongArray(side, words);
        assertEquals(mask, decoded);
        words[0] = 0L;
        assertEquals(3, mask.bitCount());

        assertThrows(IllegalArgumentException.class, () -> VoxelMask.fromLongArray(side, new long[1]));
        long[] malformed = mask.toLongArray();
        // side=10 → volume=1000, 最后一个 long 只有低 40 位有效，置最高位必须拒绝。
        malformed[malformed.length - 1] |= Long.MIN_VALUE;
        assertThrows(IllegalArgumentException.class, () -> VoxelMask.fromLongArray(side, malformed));
    }

    @Test
    void emptyFullAndClearedMasksRoundTrip() {
        for (int side : new int[]{10, 20, 60}) {
            VoxelMask empty = VoxelMask.empty(side);
            VoxelMask full = VoxelMask.full(side);
            assertEquals(empty, VoxelMask.fromLongArray(side, empty.toLongArray()));
            assertEquals(full, VoxelMask.fromLongArray(side, full.toLongArray()));
            assertNotSame(empty, VoxelMask.empty(side));
            assertEquals(full.bitCount() - 1, full.withCleared(0, 0, 0).bitCount());
            assertTrue(VoxelMask.builder(side).fillBox(0, 0, 0, 0, side, side).build().isEmpty());
        }
    }

    @Test
    void invalidArgumentsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> VoxelMask.empty(0));
        assertThrows(IllegalArgumentException.class, () -> VoxelMask.empty(-3));
        assertThrows(IllegalArgumentException.class, () -> VoxelMask.builder(20).set(-1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> VoxelMask.builder(20).set(0, 20, 0));
        assertThrows(IllegalArgumentException.class, () -> VoxelMask.builder(20).fillBox(0, 0, 0, 21, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> VoxelMask.builder(20).fillBox(5, 0, 0, 4, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> VoxelMask.full(20).get(20, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> VoxelMask.empty(20).getAt(-1));
        assertThrows(NullPointerException.class, () -> VoxelMask.fromLongArray(20, null));
    }
}
