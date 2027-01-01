package io.github.zhifalali.lib.solution;

import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.sim.FluidDelta;

import java.math.BigInteger;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * R3 溶液混合原语：同溶剂相邻两格按浓度差等体积交换溶液，溶质严格整数守恒。
 *
 * <p>一次交换搬运的体积为 {@code V = floor(k * min(u_i, u_j))}，两格各送出 V u
 * （其中溶质逐项向下取整，余量作为纯溶剂），净溶质转移近似
 * {@code V * (c_i - c_j) ≈ k * min(u_i, u_j) * (c_i - c_j)}。取整余量归最大的
 * 组分（纯溶剂），所以两格的总 u 不变、各溶质总量不变、浓度差单调缩小。</p>
 *
 * <p>不同溶剂不互溶：调用方必须先比较 {@code PhaseCell.solventId()}；本类只处理
 * 已经是同一溶剂的 {@link FluidCell}。</p>
 */
public final class SolutionMixer {

    /** 交换系数 k（附录 B：0.05）。 */
    public static final double DEFAULT_K = 0.05;
    /** R3 active set：邻格体积差阈值（u）。 */
    public static final long AMOUNT_DELTA_THRESHOLD = 1080L;
    /** R3 active set：浓度差阈值。 */
    public static final double CONCENTRATION_DELTA_THRESHOLD = 0.001D;
    /** R3 交换节拍：每 10 tick 一拍。 */
    public static final int EXCHANGE_INTERVAL_TICKS = 10;

    private SolutionMixer() {
    }

    /** 一次交换的结果；{@code volume} 为单侧送出的体积 u，没有交换时为 0。 */
    public record Exchange(FluidCell first, FluidCell second, long volume) {
    }

    /** 同溶剂两格按 k 交换一次；k 必须在 [0,1]，非法 k 抛 IAE。 */
    public static Exchange exchange(FluidCell first, FluidCell second, double k) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        if (!Double.isFinite(k) || k < 0.0D || k > 1.0D) {
            throw new IllegalArgumentException("k must be in [0,1], got " + k);
        }
        if (first.amount() == 0 || second.amount() == 0 || k == 0.0D
                || maxConcentrationDifference(first, second) == 0.0D) {
            return new Exchange(first, second, 0);
        }
        long volume = (long) Math.floor(k * Math.min(first.amount(), second.amount()));
        if (volume <= 0 || volume > first.amount() || volume > second.amount()) {
            return new Exchange(first, second, 0);
        }
        FluidDelta fromFirst = extract(first, volume);
        FluidDelta fromSecond = extract(second, volume);
        FluidCell newFirst = first.minus(fromFirst).plus(fromSecond);
        FluidCell newSecond = second.minus(fromSecond).plus(fromFirst);
        if (newFirst.equals(first) && newSecond.equals(second)) {
            // 取整后净流量为 0（差值已小于 1 个溶质原子）：视为没有交换，避免 active 永不收敛。
            return new Exchange(first, second, 0);
        }
        return new Exchange(newFirst, newSecond, volume);
    }

    /**
     * 从单格取出 {@code units} u：各溶质按比例向下取整，余量作为纯溶剂；
     * 结果直接可给 {@link FluidCell#minus(FluidDelta)} 或 {@link FluidCell#plus(FluidDelta)}。
     */
    public static FluidDelta extract(FluidCell source, long units) {
        Objects.requireNonNull(source, "source");
        if (units < 0 || units > source.amount()) {
            throw new IllegalArgumentException("invalid extract volume " + units + " from " + source.amount());
        }
        if (units == 0) {
            return FluidDelta.ZERO;
        }
        if (source.solutes().isEmpty()) {
            return FluidDelta.volume(units);
        }
        if (units == source.amount()) {
            return FluidDelta.of(units, source.solutes());
        }
        TreeMap<String, Long> extracted = new TreeMap<>();
        BigInteger total = BigInteger.valueOf(source.amount());
        BigInteger wanted = BigInteger.valueOf(units);
        for (Map.Entry<String, Long> entry : source.solutes().entrySet()) {
            long amount = BigInteger.valueOf(entry.getValue())
                    .multiply(wanted)
                    .divide(total)
                    .longValueExact();
            if (amount > 0) {
                extracted.put(entry.getKey(), amount);
            }
        }
        return FluidDelta.of(units, extracted);
    }

    /**
     * 两格各溶质浓度差的最大绝对值；任一格为空时按浓度 0 处理。
     * 不同溶剂不应传给本方法（由调用方先判断溶剂身份）。
     */
    public static double maxConcentrationDifference(FluidCell first, FluidCell second) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        double max = 0.0D;
        for (String id : unionKeys(first, second)) {
            double a = concentration(first, id);
            double b = concentration(second, id);
            double diff = Math.abs(a - b);
            if (diff > max) {
                max = diff;
            }
        }
        return max;
    }

    public static double concentration(FluidCell cell, String soluteId) {
        Objects.requireNonNull(cell, "cell");
        Objects.requireNonNull(soluteId, "soluteId");
        if (cell.amount() == 0) {
            return 0.0D;
        }
        return (double) cell.solute(soluteId) / (double) cell.amount();
    }

    private static java.util.Set<String> unionKeys(FluidCell first, FluidCell second) {
        java.util.TreeSet<String> keys = new java.util.TreeSet<>(first.solutes().keySet());
        keys.addAll(second.solutes().keySet());
        return keys;
    }
}