package io.github.zhifalali.lib.sim;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * R17 纯液体竖直沉降的纯整数计划器（M3）。
 *
 * <p>输入是一列顶 → 底的组成向量。每个组分在纯液体中各自作为中轴 s：对上格中
 * 每个比它重的组分（及下格中每个比它轻的组分）逐对计算份额；结果等价于 R17/R19
 * 的“上格重组分 h × 下格轻组分 l”配对。所有份额先逐项四舍五入，再逐项累加。</p>
 *
 * <p><b>守恒/结算：</b>每对交换等量 h 与 l；一个边界两侧同时按轮首快照结算，
 * 多条边界读同一份旧值，结果最后合并。不按平均密度提前停，不做 Δ≤持有量的额外
 * 截断；只有整轮没有任何 Δ&gt;0 才返回 {@link Round#changed()} == false。</p>
 *
 * <p><b>密度域 D：</b>D 是整列中出现过的组分的密度集合（同密度只计一次，
 * 不看相邻两格、也不看倍数），分母 {@code Σ|d−ρs|} 对 h 用 ρh、对 l 用 ρl。</p>
 *
 * <p><b>重力系数：</b>{@code gravityScale} 默认 1；0 关闭；正数重下沉，负数反向
 * （重上浮），0&lt;|kg|&lt;1 线性放慢，交换量先乘 |kg| 再 half-up。本类只做一拍
 * 规划，不绑定 tick、inbox、方块或世界；R18 两拍收发与世界接线留给后续里程碑。</p>
 */
public final class LiquidSettler {

    private LiquidSettler() {
    }

    /** 默认重力系数 1.0。 */
    public static Round plan(List<LiquidComposition> cellsTopToBottom, Map<String, Double> densities) {
        return plan(cellsTopToBottom, densities, 1.0D);
    }

    /**
     * 以顶 → 底顺序规划一轮 R17 交换；不修改入参，返回新组成与实际发生的交换列表。
     *
     * @param cellsTopToBottom 同一沉降体的顶 → 底各格组成
     * @param densities        组分 id → 液相密度（kg/m³，有限且非负）；缺项拒绝
     * @param gravityScale     R17 重力系数 k_g ∈ [−1, 1]
     */
    public static Round plan(List<LiquidComposition> cellsTopToBottom,
                             Map<String, Double> densities,
                             double gravityScale) {
        Objects.requireNonNull(cellsTopToBottom, "cellsTopToBottom");
        Objects.requireNonNull(densities, "densities");
        if (!Double.isFinite(gravityScale) || gravityScale < -1.0D || gravityScale > 1.0D) {
            throw new IllegalArgumentException("gravityScale must be finite and in [-1, 1]: " + gravityScale);
        }
        List<LiquidComposition> original = List.copyOf(cellsTopToBottom);

        // 整列密度域与密度解析一次完成；未出现组分的密度不参与。
        TreeSet<BigDecimal> domain = new TreeSet<>();
        Map<String, BigDecimal> rhoById = new HashMap<>();
        for (LiquidComposition cell : original) {
            for (String id : cell.amounts().keySet()) {
                if (!rhoById.containsKey(id)) {
                    Double density = densities.get(id);
                    if (density == null) {
                        throw new IllegalArgumentException("missing liquid density for " + id);
                    }
                    if (!Double.isFinite(density) || density < 0.0D) {
                        throw new IllegalArgumentException("invalid liquid density for " + id + ": " + density);
                    }
                    BigDecimal rho = BigDecimal.valueOf(density).stripTrailingZeros();
                    rhoById.put(id, rho);
                    domain.add(rho);
                }
            }
        }

        if (original.size() < 2 || gravityScale == 0.0D || domain.isEmpty()) {
            return new Round(original, List.of(), 0L);
        }

        List<Map<String, Long>> net = new ArrayList<>(original.size());
        for (int i = 0; i < original.size(); i++) {
            net.add(new TreeMap<>());
        }
        Map<String, BigDecimal> denominatorByAxis = new HashMap<>();
        List<Exchange> exchanges = new ArrayList<>();
        long exchangedUnits = 0L;
        boolean heavyMovesDown = gravityScale > 0.0D;
        BigDecimal speed = BigDecimal.valueOf(Math.abs(gravityScale));

        int boundaryCount = original.size() - 1;
        for (int boundary = 0; boundary < boundaryCount; boundary++) {
            LiquidComposition upper = original.get(boundary);
            LiquidComposition lower = original.get(boundary + 1);
            // 正 kg：上格是待下沉的重侧；负 kg：下格的重侧反向浮上来。
            LiquidComposition heavySide = heavyMovesDown ? upper : lower;
            LiquidComposition lightSide = heavyMovesDown ? lower : upper;
            if (heavySide.isEmpty() || lightSide.isEmpty()) {
                continue;
            }
            for (Map.Entry<String, Long> heavy : heavySide.amounts().entrySet()) {
                String heavyId = heavy.getKey();
                long heavyAmount = heavy.getValue();
                BigDecimal rhoH = rhoById.get(heavyId);
                for (Map.Entry<String, Long> light : lightSide.amounts().entrySet()) {
                    String lightId = light.getKey();
                    BigDecimal rhoL = rhoById.get(lightId);
                    if (rhoH.compareTo(rhoL) <= 0) {
                        continue; // 等密度或颠倒的“重/轻”不构成 R17 交换对。
                    }
                    BigDecimal gap = rhoH.subtract(rhoL);
                    // 只有真实的重/轻配对才求分母：域里单一密度（或等密度组分）没有重侧，自然无交换。
                    BigDecimal denH = denominator(rhoH, domain, denominatorByAxis);
                    BigDecimal denL = denominator(rhoL, domain, denominatorByAxis);
                    long shareHeavy = share(heavyAmount, gap, speed, denH);
                    long shareLight = share(light.getValue(), gap, speed, denL);
                    long delta = Math.min(shareHeavy, shareLight);
                    if (delta <= 0L) {
                        continue; // 逐项取整截断；不追加持有量截断或平均密度判断。
                    }
                    exchanges.add(new Exchange(boundary, heavyId, lightId, delta, heavyMovesDown));
                    exchangedUnits = Math.addExact(exchangedUnits, delta);
                    int heavyCell = heavyMovesDown ? boundary : boundary + 1;
                    int lightCell = heavyMovesDown ? boundary + 1 : boundary;
                    // 重侧失 h 得 l；轻侧得 h 失 l；读的是轮首快照，写进净变化账。
                    add(net.get(heavyCell), heavyId, -delta);
                    add(net.get(heavyCell), lightId, delta);
                    add(net.get(lightCell), heavyId, delta);
                    add(net.get(lightCell), lightId, -delta);
                }
            }
        }

        if (exchanges.isEmpty()) {
            return new Round(original, List.of(), 0L);
        }
        List<LiquidComposition> settled = new ArrayList<>(original.size());
        for (int i = 0; i < original.size(); i++) {
            TreeMap<String, Long> next = new TreeMap<>(original.get(i).amounts());
            for (Map.Entry<String, Long> change : net.get(i).entrySet()) {
                if (change.getValue() == 0L) {
                    continue;
                }
                String id = change.getKey();
                long updated = Math.addExact(next.getOrDefault(id, 0L), change.getValue());
                if (updated < 0L) {
                    // R17 不追加“单次 Δ≤持有量”截断；逐项取整并发叠加后若透支，拒绝出账。
                    throw new IllegalStateException("R17 pairwise rounding overdrew " + id
                            + " in cell " + i + ": " + updated);
                }
                if (updated == 0L) {
                    next.remove(id);
                } else {
                    next.put(id, updated);
                }
            }
            settled.add(LiquidComposition.of(next));
        }
        return new Round(settled, exchanges, exchangedUnits);
    }

    private static BigDecimal denominator(BigDecimal axis, TreeSet<BigDecimal> domain,
                                          Map<String, BigDecimal> cache) {
        String key = axis.toPlainString();
        BigDecimal cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal density : domain) {
            sum = sum.add(axis.subtract(density).abs());
        }
        if (sum.signum() <= 0) {
            throw new IllegalStateException("R17 density axis has a zero denominator: " + axis);
        }
        cache.put(key, sum);
        return sum;
    }

    private static long share(long amount, BigDecimal gap, BigDecimal speed, BigDecimal denominator) {
        // BigDecimal 的 HALF_UP 对非负数即四舍五入；不用 double，避免大整数/精确 0.5 丢失。
        return BigDecimal.valueOf(amount)
                .multiply(gap)
                .multiply(speed)
                .divide(denominator, 0, RoundingMode.HALF_UP)
                .longValueExact();
    }

    private static void add(Map<String, Long> changes, String id, long delta) {
        changes.put(id, Math.addExact(changes.getOrDefault(id, 0L), delta));
    }

    /** 一次实际发生的逐对交换；{@code boundary} 为上格下标（下格为 +1）。 */
    public record Exchange(int boundary, String heavyId, String lightId, long units, boolean heavyMovesDown) {
        public Exchange {
            if (boundary < 0) {
                throw new IllegalArgumentException("boundary must be >= 0: " + boundary);
            }
            if (heavyId == null || heavyId.isBlank() || lightId == null || lightId.isBlank()) {
                throw new IllegalArgumentException("exchange component ids must not be blank");
            }
            if (units <= 0L) {
                throw new IllegalArgumentException("exchange units must be > 0: " + units);
            }
        }
    }

    /** 一轮 R17 规划结果：新组成顶→底、按结算顺序列出的实际交换、交换量之和。 */
    public record Round(List<LiquidComposition> cells, List<Exchange> exchanges, long exchangedUnits) {
        public Round {
            cells = List.copyOf(cells);
            exchanges = List.copyOf(exchanges);
            long total = 0L;
            for (Exchange exchange : exchanges) {
                total = Math.addExact(total, exchange.units());
            }
            if (total != exchangedUnits || exchangedUnits < 0L) {
                throw new IllegalArgumentException("exchangedUnits does not match exchange list");
            }
        }

        /** 本轮是否有任一配对 Δ&gt;0；false 才代表整轮零更新。 */
        public boolean changed() {
            return exchangedUnits > 0L;
        }
    }
}
