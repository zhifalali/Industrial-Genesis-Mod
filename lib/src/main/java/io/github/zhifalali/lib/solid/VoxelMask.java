package io.github.zhifalali.lib.solid;

import java.util.Arrays;
import java.util.Objects;

/**
 * R0 固定固体占用位图：每格 {@code L³} 个体素，index = (y·L + z)·L + x。
 *
 * <p>仅固定态固体建 mask；游离固体不建 mask、不切分腔室。位图按 long 打包，
 * 默认 B=20,S=1 时 8,000 bit = 125 个 long = 1,000 B。不可变，修改返回新对象。</p>
 */
public final class VoxelMask {

    private final int side;
    private final int volume;
    private final long[] words;

    private VoxelMask(int side, long[] words) {
        this.side = side;
        this.volume = volumeFor(side);
        if (words.length != wordCount(volume)) {
            throw new IllegalArgumentException("expected " + wordCount(volume) + " words for side "
                    + side + ", got " + words.length);
        }
        this.words = words;
    }

    public static int volumeFor(int side) {
        if (side <= 0) {
            throw new IllegalArgumentException("side must be >= 1, got " + side);
        }
        long volume = (long) side * (long) side * (long) side;
        if (volume > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("voxel volume exceeds int range: side=" + side);
        }
        return (int) volume;
    }

    private static int wordCount(int volume) {
        return (volume + 63) / 64;
    }

    public static int index(int side, int x, int y, int z) {
        checkCoord(side, x, y, z);
        return (y * side + z) * side + x;
    }

    private static void checkCoord(int side, int x, int y, int z) {
        if (x < 0 || x >= side || y < 0 || y >= side || z < 0 || z >= side) {
            throw new IllegalArgumentException("voxel out of bounds: (" + x + "," + y + "," + z
                    + ") for side " + side);
        }
    }

    public static VoxelMask empty(int side) {
        int volume = volumeFor(side);
        return new VoxelMask(side, new long[wordCount(volume)]);
    }

    public static VoxelMask full(int side) {
        int volume = volumeFor(side);
        long[] words = new long[wordCount(volume)];
        Arrays.fill(words, -1L);
        int used = volume % 64;
        if (used != 0) {
            words[words.length - 1] = (1L << used) - 1L;
        }
        return new VoxelMask(side, words);
    }

    public static Builder builder(int side) {
        return new Builder(side);
    }

    public static VoxelMask fromLongArray(int side, long[] words) {
        Objects.requireNonNull(words, "words");
        int volume = volumeFor(side);
        int expected = wordCount(volume);
        if (words.length != expected) {
            throw new IllegalArgumentException("expected " + expected + " words for side " + side
                    + ", got " + words.length);
        }
        long[] copy = words.clone();
        int used = volume % 64;
        if (used != 0) {
            long mask = (1L << used) - 1L;
            if ((copy[expected - 1] & ~mask) != 0L) {
                throw new IllegalArgumentException("unused high bits set in voxel mask");
            }
        }
        return new VoxelMask(side, copy);
    }

    public int side() {
        return side;
    }

    public int volume() {
        return volume;
    }

    public boolean isEmpty() {
        for (long word : words) {
            if (word != 0L) {
                return false;
            }
        }
        return true;
    }

    public int bitCount() {
        int count = 0;
        for (long word : words) {
            count += Long.bitCount(word);
        }
        return count;
    }

    public boolean get(int x, int y, int z) {
        return getAt(index(side, x, y, z));
    }

    public boolean getAt(int index) {
        if (index < 0 || index >= volume) {
            throw new IllegalArgumentException("voxel index out of bounds: " + index);
        }
        return (words[index >>> 6] & (1L << (index & 63))) != 0L;
    }

    public VoxelMask withSet(int x, int y, int z) {
        int idx = index(side, x, y, z);
        long[] copy = words.clone();
        copy[idx >>> 6] |= 1L << (idx & 63);
        return new VoxelMask(side, copy);
    }

    public VoxelMask withCleared(int x, int y, int z) {
        int idx = index(side, x, y, z);
        long[] copy = words.clone();
        copy[idx >>> 6] &= ~(1L << (idx & 63));
        return new VoxelMask(side, copy);
    }

    public long[] toLongArray() {
        return words.clone();
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof VoxelMask other
                && side == other.side && Arrays.equals(words, other.words));
    }

    @Override
    public int hashCode() {
        return 31 * side + Arrays.hashCode(words);
    }

    @Override
    public String toString() {
        return "VoxelMask[side=" + side + ", bits=" + bitCount() + "/" + volume + "]";
    }

    /** 可变构建器；{@link #build()} 时复制一份并校验。 */
    public static final class Builder {

        private final int side;
        private final int volume;
        private final long[] words;

        private Builder(int side) {
            this.side = side;
            this.volume = volumeFor(side);
            this.words = new long[wordCount(volume)];
        }

        public Builder set(int x, int y, int z) {
            int idx = index(side, x, y, z);
            words[idx >>> 6] |= 1L << (idx & 63);
            return this;
        }

        public Builder clear(int x, int y, int z) {
            int idx = index(side, x, y, z);
            words[idx >>> 6] &= ~(1L << (idx & 63));
            return this;
        }

        /** 填充半开区间 [x0,x1)×[y0,y1)×[z0,z1)。 */
        public Builder fillBox(int x0, int y0, int z0, int x1, int y1, int z1) {
            if (x0 < 0 || y0 < 0 || z0 < 0 || x1 > side || y1 > side || z1 > side
                    || x0 > x1 || y0 > y1 || z0 > z1) {
                throw new IllegalArgumentException("invalid fill box [" + x0 + "," + x1 + ")×["
                        + y0 + "," + y1 + ")×[" + z0 + "," + z1 + ") for side " + side);
            }
            for (int y = y0; y < y1; y++) {
                for (int z = z0; z < z1; z++) {
                    for (int x = x0; x < x1; x++) {
                        set(x, y, z);
                    }
                }
            }
            return this;
        }

        public VoxelMask build() {
            return new VoxelMask(side, words.clone());
        }
    }
}
