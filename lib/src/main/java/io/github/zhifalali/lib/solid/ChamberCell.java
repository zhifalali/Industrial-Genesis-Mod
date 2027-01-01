package io.github.zhifalali.lib.solid;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.LiquidComposition;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * R0 单格模型：固定固体占用位图决定腔室划分，每个腔室各有一份独立液体组成。
 *
 * <p>无固定固体时零成本退化：不建位图/腔室缓存，只有一个容量 L³ 的腔室 0。
 * 固定固体一旦存在，{@link ChamberLayout} 由位图现场 flood fill 并在本对象内缓存，
 * 位图改变时重新计算并做守恒的液体迁移：删板/挖洞只会合并旧腔（各组分直接相加）；
 * 加板把旧腔切成多腔时，按旧腔体素在各新腔中的剩余体素数比例（最大余数取整）拆分。</p>
 *
 * <p>不变量：每腔液体 ≤ 该腔自由体素数；整格 {@code 固体总量 + 液体总量 ≤ V}；
 * 腔室之间不交换液体，同一腔室内的多组分即按 u 整体混合。</p>
 */
public final class ChamberCell {

    private final UnitScale scale;
    private final SolidState solid;
    private final LiquidComposition[] liquids;
    private final ChamberLayout layout;
    private final long totalLiquid;

    private ChamberCell(UnitScale scale, SolidState solid, LiquidComposition[] liquids,
                        ChamberLayout layout) {
        this.scale = Objects.requireNonNull(scale, "scale");
        this.solid = Objects.requireNonNull(solid, "solid");
        if (!scale.equals(solid.scale())) {
            throw new IllegalArgumentException("solid state scale " + solid.scale() + " != " + scale);
        }
        this.layout = layout;
        if (liquids == null) {
            throw new NullPointerException("liquids");
        }
        this.liquids = liquids.clone();
        int count = chamberCountFor(layout);
        if (this.liquids.length != count) {
            throw new IllegalArgumentException("expected " + count + " chamber liquids, got "
                    + this.liquids.length);
        }
        long liquidSum = 0L;
        for (int i = 0; i < count; i++) {
            LiquidComposition liquid = Objects.requireNonNull(this.liquids[i], "liquid[" + i + "]");
            long capacity = capacityFor(layout, i);
            if (liquid.total() > capacity) {
                throw new IllegalArgumentException("chamber " + i + " liquid " + liquid.total()
                        + " exceeds capacity " + capacity);
            }
            liquidSum = Math.addExact(liquidSum, liquid.total());
        }
        if (Math.addExact(liquidSum, solid.total()) > scale.cellCapacity()) {
            throw new IllegalArgumentException("cell liquid+solid total "
                    + Math.addExact(liquidSum, solid.total()) + " exceeds capacity "
                    + scale.cellCapacity());
        }
        this.totalLiquid = liquidSum;
    }

    public static ChamberCell empty(UnitScale scale) {
        Objects.requireNonNull(scale, "scale");
        return new ChamberCell(scale, SolidState.empty(scale),
                new LiquidComposition[]{LiquidComposition.empty()}, null);
    }

    public UnitScale scale() {
        return scale;
    }

    public SolidState solidState() {
        return solid;
    }

    public SolidComposition freeSolid() {
        return solid.free();
    }

    public Optional<FixedSolid> fixedSolid() {
        return solid.fixed();
    }

    /** 当前固定固体占用位图；无固定固体时返回该边长的空位图。 */
    public VoxelMask occupancyMask() {
        return solid.fixed().map(FixedSolid::mask).orElseGet(() -> VoxelMask.empty(side()));
    }

    public Optional<ChamberLayout> layout() {
        return Optional.ofNullable(layout);
    }

    public int chamberCount() {
        return chamberCountFor(layout);
    }

    public long chamberCapacity(int chamberId) {
        checkChamber(chamberId);
        return capacityFor(layout, chamberId);
    }

    public LiquidComposition liquid(int chamberId) {
        checkChamber(chamberId);
        return liquids[chamberId];
    }

    public long totalLiquid() {
        return totalLiquid;
    }

    public long totalSolid() {
        return solid.total();
    }

    public long total() {
        return Math.addExact(totalLiquid, solid.total());
    }

    public long free() {
        return scale.cellCapacity() - total();
    }

    /** 直接设置某腔室的液体；需满足腔室容量与整格容量。 */
    public ChamberCell withChamberLiquid(int chamberId, LiquidComposition liquid) {
        checkChamber(chamberId);
        Objects.requireNonNull(liquid, "liquid");
        LiquidComposition[] copy = liquids.clone();
        copy[chamberId] = liquid;
        return new ChamberCell(scale, solid, copy, layout);
    }

    /** 向指定腔室加入组分；腔室之间互不影响。 */
    public ChamberCell addLiquid(int chamberId, String componentId, long amount) {
        checkChamber(chamberId);
        LiquidComposition delta = LiquidComposition.of(componentId, amount);
        return withChamberLiquid(chamberId, combine(liquids[chamberId], delta));
    }

    public ChamberCell addLiquid(int chamberId, LiquidComposition delta) {
        checkChamber(chamberId);
        return withChamberLiquid(chamberId, combine(liquids[chamberId], Objects.requireNonNull(delta, "delta")));
    }

    public ChamberCell withFreeSolid(SolidComposition free) {
        Objects.requireNonNull(free, "free");
        return withSolidState(solid.withFree(free));
    }

    public ChamberCell withFixedSolid(FixedSolid fixed) {
        Objects.requireNonNull(fixed, "fixed");
        return withSolidState(solid.withFixed(fixed));
    }

    public ChamberCell withoutFixedSolid() {
        if (solid.fixedOrNull() == null) {
            return this;
        }
        return withSolidState(solid.withoutFixed());
    }

    /** 替换整份固体状态；固定 mask 未变时复用腔室缓存，变化时重算并迁移液体。 */
    public ChamberCell withSolidState(SolidState newState) {
        Objects.requireNonNull(newState, "newState");
        if (!newState.scale().equals(scale)) {
            throw new IllegalArgumentException("solid state scale " + newState.scale() + " != " + scale);
        }
        FixedSolid oldFixed = solid.fixedOrNull();
        FixedSolid newFixed = newState.fixedOrNull();
        boolean sameMask = (oldFixed == null && newFixed == null)
                || (oldFixed != null && newFixed != null && oldFixed.mask().equals(newFixed.mask()));
        if (sameMask) {
            return new ChamberCell(scale, newState, liquids, layout);
        }
        if (newFixed == null) {
            LiquidComposition merged = combineAll(liquids);
            return new ChamberCell(scale, newState, new LiquidComposition[]{merged}, null);
        }
        ChamberLayout newLayout = ChamberLayout.analyze(side(), newFixed.mask());
        int newCount = newLayout.chamberCount();
        if (totalLiquid == 0L) {
            return new ChamberCell(scale, newState, emptyLiquids(newCount), newLayout);
        }
        int oldCount = chamberCountFor(layout);
        Map<Integer, Map<Integer, Long>> weightsByOld = new HashMap<>();
        int volume = scale.cellCapacity() > Integer.MAX_VALUE ? -1 : (int) scale.cellCapacity();
        if (volume < 0) {
            throw new IllegalArgumentException("voxel volume exceeds int range: side=" + side());
        }
        for (int idx = 0; idx < volume; idx++) {
            int oldId = layout == null ? 0 : layout.chamberAtIndex(idx);
            if (oldId < 0 || oldId >= oldCount || liquids[oldId].isEmpty()) {
                continue;
            }
            int newId = newLayout.chamberAtIndex(idx);
            if (newId < 0) {
                continue;
            }
            weightsByOld.computeIfAbsent(oldId, k -> new TreeMap<>()).merge(newId, 1L, Long::sum);
        }
        List<TreeMap<String, Long>> accumulator = new ArrayList<>(newCount);
        for (int i = 0; i < newCount; i++) {
            accumulator.add(new TreeMap<>());
        }
        for (int oldId = 0; oldId < oldCount; oldId++) {
            LiquidComposition liquid = liquids[oldId];
            if (liquid.isEmpty()) {
                continue;
            }
            Map<Integer, Long> weights = weightsByOld.get(oldId);
            if (weights == null || weights.isEmpty()) {
                throw new IllegalArgumentException("fixed solid change leaves no free voxels for chamber "
                        + oldId + " holding " + liquid.total() + " u");
            }
            long totalWeight = 0L;
            for (long weight : weights.values()) {
                totalWeight = Math.addExact(totalWeight, weight);
            }
            if (liquid.total() > totalWeight) {
                throw new IllegalArgumentException("fixed solid change leaves " + totalWeight
                        + " free voxels for chamber " + oldId + " holding " + liquid.total() + " u");
            }
            for (Map.Entry<String, Long> component : liquid.amounts().entrySet()) {
                Map<Integer, Long> shares = allocate(component.getValue(), weights, totalWeight);
                for (Map.Entry<Integer, Long> share : shares.entrySet()) {
                    accumulator.get(share.getKey()).merge(component.getKey(), share.getValue(), Math::addExact);
                }
            }
        }
        LiquidComposition[] migrated = new LiquidComposition[newCount];
        for (int i = 0; i < newCount; i++) {
            migrated[i] = LiquidComposition.of(accumulator.get(i));
        }
        return new ChamberCell(scale, newState, migrated, newLayout);
    }

    private static LiquidComposition[] emptyLiquids(int count) {
        LiquidComposition[] result = new LiquidComposition[count];
        Arrays.fill(result, LiquidComposition.empty());
        return result;
    }

    private static LiquidComposition combine(LiquidComposition first, LiquidComposition second) {
        if (second.isEmpty()) {
            return first;
        }
        if (first.isEmpty()) {
            return second;
        }
        TreeMap<String, Long> merged = new TreeMap<>(first.amounts());
        for (Map.Entry<String, Long> entry : second.amounts().entrySet()) {
            merged.merge(entry.getKey(), entry.getValue(), Math::addExact);
        }
        return LiquidComposition.of(merged);
    }

    private static LiquidComposition combineAll(LiquidComposition[] liquids) {
        TreeMap<String, Long> merged = new TreeMap<>();
        for (LiquidComposition liquid : liquids) {
            for (Map.Entry<String, Long> entry : liquid.amounts().entrySet()) {
                merged.merge(entry.getKey(), entry.getValue(), Math::addExact);
            }
        }
        return LiquidComposition.of(merged);
    }

    /** 单组分按权重最大余数拆分；返回每个新腔的整数 u，合计恰为 amount。 */
    private static Map<Integer, Long> allocate(long amount, Map<Integer, Long> weights, long totalWeight) {
        TreeMap<Integer, Long> result = new TreeMap<>();
        List<Remainder> remainders = new ArrayList<>();
        BigInteger totalBig = BigInteger.valueOf(totalWeight);
        BigInteger amountBig = BigInteger.valueOf(amount);
        long assigned = 0L;
        for (Map.Entry<Integer, Long> entry : weights.entrySet()) {
            BigInteger product = BigInteger.valueOf(entry.getValue()).multiply(amountBig);
            long floor = product.divide(totalBig).longValueExact();
            long remainder = product.remainder(totalBig).longValueExact();
            if (floor > 0) {
                result.put(entry.getKey(), floor);
                assigned += floor;
            }
            if (remainder > 0) {
                remainders.add(new Remainder(entry.getKey(), remainder));
            }
        }
        remainders.sort(Comparator.comparingLong(Remainder::remainder).reversed()
                .thenComparingInt(Remainder::chamberId));
        long left = amount - assigned;
        for (Remainder rem : remainders) {
            if (left <= 0) {
                break;
            }
            long weight = weights.get(rem.chamberId());
            long have = result.getOrDefault(rem.chamberId(), 0L);
            if (have < weight) {
                result.put(rem.chamberId(), have + 1L);
                left--;
            }
        }
        if (left != 0) {
            throw new IllegalStateException("chamber liquid migration lost " + left + " u");
        }
        return result;
    }

    private record Remainder(int chamberId, long remainder) {
    }

    private int side() {
        return Math.toIntExact(scale.sideLength());
    }

    private static int chamberCountFor(ChamberLayout layout) {
        return layout == null ? 1 : layout.chamberCount();
    }

    private long capacityFor(ChamberLayout layout, int chamberId) {
        return layout == null ? scale.cellCapacity() : layout.chamberVolume(chamberId);
    }

    private void checkChamber(int chamberId) {
        if (chamberId < 0 || chamberId >= chamberCount()) {
            throw new IllegalArgumentException("chamber id out of range: " + chamberId
                    + " (count " + chamberCount() + ")");
        }
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof ChamberCell other
                && scale.equals(other.scale) && solid.equals(other.solid)
                && Arrays.equals(liquids, other.liquids));
    }

    @Override
    public int hashCode() {
        return 31 * Objects.hash(scale, solid) + Arrays.hashCode(liquids);
    }

    @Override
    public String toString() {
        return "ChamberCell[solid=" + solid + ", chambers=" + chamberCount()
                + ", liquid=" + totalLiquid + ", capacity=" + scale.cellCapacity() + "]";
    }
}
