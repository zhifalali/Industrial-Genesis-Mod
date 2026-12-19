package io.github.zhifalali.lib.sim;

import io.github.zhifalali.lib.core.UnitScale;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Objects;

/**
 * R2 的纯整数水面齐平计划器：对一个同水体（4 邻接成员，由世界层选出）
 * 每 10 tick 生成一次位移计划，每格单次净位移不超过一级
 * {@link UnitScale#uPerLevel()}。
 *
 * <p>平均水位 q=floor(Σ/n)，余数 r 按成员顺序先补前 r 格（各 +1 u），
 * 接着每格计划向目标靠拢并封顶到一级。供给/需求较大的一侧再按比例
 * 缩到可配平的总量，保证 Σdelta=0、结果不越 [0,容量]。世界层接线、
 * 连通体选择和实际网络级联在 M4 使用此计划器。</p>
 */
public final class SurfaceLeveler {

    private SurfaceLeveler() {
    }

    /** 返回与 amounts 同长的有序 delta；调用方随后做 amounts[i]+=delta[i]。 */
    public static long[] plan(UnitScale scale, long... amounts) {
        Objects.requireNonNull(scale, "scale");
        Objects.requireNonNull(amounts, "amounts");
        int n = amounts.length;
        if (n == 0) {
            return new long[0];
        }
        long capacity = scale.cellCapacity();
        long total = 0;
        for (long amount : amounts) {
            if (amount < 0 || amount > capacity) {
                throw new IllegalArgumentException("amount " + amount + " outside [0, " + capacity + "]");
            }
            total = Math.addExact(total, amount);
        }

        long q = total / n;
        int remainder = (int) (total % n);
        long step = scale.uPerLevel();
        long[] positive = new long[n];
        long[] negative = new long[n]; // 存供给的绝对值，最后取负
        long demand = 0;
        long supply = 0;
        for (int i = 0; i < n; i++) {
            long target = q + (i < remainder ? 1L : 0L);
            long desired = target - amounts[i];
            if (desired > step) {
                desired = step;
            } else if (desired < -step) {
                desired = -step;
            }
            if (desired > 0) {
                positive[i] = desired;
                demand = Math.addExact(demand, desired);
            } else if (desired < 0) {
                negative[i] = -desired;
                supply = Math.addExact(supply, -desired);
            }
        }

        long moved = Math.min(supply, demand);
        if (supply > demand) {
            negative = scaleShares(negative, supply, moved);
        } else if (demand > supply) {
            positive = scaleShares(positive, demand, moved);
        }

        long[] delta = new long[n];
        long sum = 0;
        for (int i = 0; i < n; i++) {
            delta[i] = positive[i] - negative[i];
            sum = Math.addExact(sum, delta[i]);
        }
        if (sum != 0) {
            throw new IllegalStateException("SurfaceLeveler plan is not conservative: " + sum);
        }
        return delta;
    }

    /** 把正数份额按比例缩到 targetTotal；余数按成员顺序补，每格至多 1。 */
    private static long[] scaleShares(long[] shares, long currentTotal, long targetTotal) {
        if (targetTotal < 0 || targetTotal > currentTotal || currentTotal <= 0) {
            throw new IllegalArgumentException("invalid scaling " + currentTotal + " -> " + targetTotal);
        }
        if (targetTotal == currentTotal) {
            return Arrays.copyOf(shares, shares.length);
        }
        long[] scaled = new long[shares.length];
        if (targetTotal == 0) {
            return scaled;
        }
        long allocated = 0;
        for (int i = 0; i < shares.length; i++) {
            if (shares[i] == 0) {
                continue;
            }
            scaled[i] = scaleShare(shares[i], targetTotal, currentTotal);
            allocated = Math.addExact(allocated, scaled[i]);
        }
        long remainder = targetTotal - allocated;
        for (int i = 0; i < scaled.length && remainder > 0; i++) {
            if (shares[i] > 0 && scaled[i] < shares[i]) {
                scaled[i]++;
                remainder--;
            }
        }
        if (remainder != 0) {
            throw new IllegalStateException("Could not allocate remainder " + remainder);
        }
        return scaled;
    }

    /** 计算 floor(share * targetTotal / currentTotal)；仅在乘法溢出时退回 BigInteger。 */
    private static long scaleShare(long share, long targetTotal, long currentTotal) {
        if (share <= Long.MAX_VALUE / targetTotal) {
            return (share * targetTotal) / currentTotal;
        }
        return BigInteger.valueOf(share).multiply(BigInteger.valueOf(targetTotal))
                .divide(BigInteger.valueOf(currentTotal)).longValueExact();
    }
}
