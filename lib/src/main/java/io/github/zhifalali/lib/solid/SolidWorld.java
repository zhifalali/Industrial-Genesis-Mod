package io.github.zhifalali.lib.solid;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.Direction;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.sim.FluidDelta;
import io.github.zhifalali.lib.sim.PhaseCell;
import io.github.zhifalali.lib.world.ChunkKey;
import io.github.zhifalali.lib.world.FluidWorld;
import io.github.zhifalali.lib.world.SolidView;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * R16 固体两态世界层（纯 Java，可包装现有 {@link FluidWorld}）：
 *
 * <ul>
 *   <li><b>固定态</b>：{@link FixedSolid} 冻结粘合，不参与每 tick 沉降；
 *       挖掉时通过 {@link #breakFixed(CellPos)} 等量回到游离态。</li>
 *   <li><b>游离态</b>：{@link SolidComposition} 存在格内，不建 mask、不切分腔室；
 *       每 {@link #settleInterval()} tick 做一次整格跳变沉降（每堆每次最多移动一格）：
 *       密度大于液体向下沉（沙 1600 / 水 1000），小于液体向上浮（木屑 300），
 *       无液体时受重力向下；默认不水平流动。</li>
 *   <li>固体进入有液体的目标格时，不足空间由目标液体按量回流到源格（置换），
 *       保持每格 {@code 固体+液体 ≤ V}、液体总量/溶质总量与固体各组分守恒。</li>
 *   <li>满格（{@code free.total() == V}）且本拍没有移动的游离固体自动固化为整格
 *       {@link FixedSolid#full}；冻住后的固定态不再移动。</li>
 * </ul>
 *
 * <p>本类只负责固体沉降与固化，不驱动 {@link FluidWorld#tick(long)}（液体网络及其
 * 两拍协议由 FluidWorld 自己负责；若外部直接改写含固体的液体量，需自行保证不超过剩余容量）。
 * 区块持久化把流体的 NBT 与固体 NBT 合并在一个 CompoundTag 中（键 {@code fluids}/{@code solids}），
 * 卸载/重载后游离/固定组成、mask、变体、温度与液体数值保持不变。</p>
 */
public final class SolidWorld {

    public static final int DEFAULT_SETTLE_INTERVAL = 10;
    public static final String FIXED_VARIANT_ID = "solid";
    public static final double DEFAULT_TEMPERATURE_K = 300.0D;

    private static final Map<String, Double> DEFAULT_SOLID_DENSITIES = Map.of(
            "sand", 1600.0D,
            "wood_chips", 300.0D,
            "gravel", 1800.0D,
            "dirt", 1500.0D);
    private static final Map<String, Double> DEFAULT_LIQUID_DENSITIES = Map.of(
            "water", 1000.0D,
            "brine", 1100.0D,
            "crude_oil", 900.0D);

    private static final Comparator<CellPos> DOWN_ORDER = Comparator
            .comparingInt(CellPos::y)
            .thenComparingInt(CellPos::x)
            .thenComparingInt(CellPos::z);
    private static final Comparator<CellPos> UP_ORDER = Comparator
            .comparingInt(CellPos::y).reversed()
            .thenComparingInt(CellPos::x)
            .thenComparingInt(CellPos::z);

    private final UnitScale scale;
    private final FluidWorld fluids;
    private final SolidView barriers;
    private final int settleInterval;
    private final Map<String, Double> solidDensities;
    private final Map<String, Double> liquidDensities;
    private final Map<CellPos, SolidState> solids = new HashMap<>();
    /** §20.3 吸收液体账本，与 FluidWorld 中的自由液体分开记（两套账）。 */
    private final Map<CellPos, LiquidAttributes> absorbed = new HashMap<>();
    private final MaterialTable materials;

    private long settleEvents;
    private long solidMoves;
    private long freezes;
    private long tickCount;
    private long moistureMoved;
    private long moistureEvaporated;
    private long moistureSeeped;
    private long fluidizedCount;
    private long solidifiedCount;
    private long mergedUnits;

    public SolidWorld(UnitScale scale, FluidWorld fluids, SolidView barriers) {
        this(scale, fluids, barriers, DEFAULT_SETTLE_INTERVAL, DEFAULT_SOLID_DENSITIES, DEFAULT_LIQUID_DENSITIES,
                MaterialTable.defaults());
    }

    public SolidWorld(UnitScale scale, FluidWorld fluids, SolidView barriers, int settleInterval) {
        this(scale, fluids, barriers, settleInterval, DEFAULT_SOLID_DENSITIES, DEFAULT_LIQUID_DENSITIES,
                MaterialTable.defaults());
    }

    public SolidWorld(UnitScale scale, FluidWorld fluids, SolidView barriers, int settleInterval,
                      Map<String, Double> solidDensities, Map<String, Double> liquidDensities) {
        this(scale, fluids, barriers, settleInterval, solidDensities, liquidDensities, MaterialTable.defaults());
    }

    public SolidWorld(UnitScale scale, FluidWorld fluids, SolidView barriers, int settleInterval,
                      Map<String, Double> solidDensities, Map<String, Double> liquidDensities,
                      MaterialTable materials) {
        this.scale = Objects.requireNonNull(scale, "scale");
        this.fluids = Objects.requireNonNull(fluids, "fluids");
        if (!scale.equals(fluids.scale())) {
            throw new IllegalArgumentException("unit scale " + scale + " != fluids scale " + fluids.scale());
        }
        this.barriers = Objects.requireNonNull(barriers, "barriers");
        if (settleInterval < 1) {
            throw new IllegalArgumentException("settleInterval must be >= 1, got " + settleInterval);
        }
        this.settleInterval = settleInterval;
        this.solidDensities = copyDensities(solidDensities, "solidDensities");
        this.liquidDensities = copyDensities(liquidDensities, "liquidDensities");
        this.materials = Objects.requireNonNull(materials, "materials");
    }

    public MaterialTable materials() {
        return materials;
    }

    public long moistureMoved() {
        return moistureMoved;
    }

    public long moistureEvaporated() {
        return moistureEvaporated;
    }

    public long moistureSeeped() {
        return moistureSeeped;
    }

    public long fluidizedCount() {
        return fluidizedCount;
    }

    public long solidifiedCount() {
        return solidifiedCount;
    }

    public long mergedUnits() {
        return mergedUnits;
    }

    /** 单格吸收液体属性（不含 R0 腔室自由液体）。 */
    public LiquidAttributes absorbed(CellPos pos) {
        LiquidAttributes attributes = absorbed.get(Objects.requireNonNull(pos, "pos"));
        return attributes == null ? LiquidAttributes.empty() : attributes;
    }

    public long absorbedAmount(CellPos pos, String fluidId) {
        return absorbed(pos).amountOf(fluidId);
    }

    private static Map<String, Double> copyDensities(Map<String, Double> source, String name) {
        Objects.requireNonNull(source, name);
        Map<String, Double> copy = new HashMap<>();
        for (Map.Entry<String, Double> entry : source.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), name + " key");
            Double value = Objects.requireNonNull(entry.getValue(), name + " value for " + key);
            if (!Double.isFinite(value) || value <= 0.0D) {
                throw new IllegalArgumentException(name + " density for " + key + " must be finite and > 0");
            }
            copy.put(key, value);
        }
        return Collections.unmodifiableMap(copy);
    }

    public UnitScale scale() {
        return scale;
    }

    public FluidWorld fluids() {
        return fluids;
    }

    public SolidView barriers() {
        return barriers;
    }

    public int settleInterval() {
        return settleInterval;
    }

    /** §20 每 tick 附加：模板查表吸湿扩散/蒸发，再做流化/固化判定；原有沉降节拍不变。 */
    public boolean hasSoftSolid(CellPos pos) {
        return dominantSoft(pos) != null;
    }

    /** 单格主导软材料模板（按固体组成中数量最大者，同量按 id 字典序）；无软固体返回 null。 */
    public MaterialTemplate dominantSoft(CellPos pos) {
        SolidState state = solids.get(Objects.requireNonNull(pos, "pos"));
        if (state == null || state.isEmpty()) {
            return null;
        }
        SolidComposition total = state.free().plus(state.fixedComposition());
        MaterialTemplate best = null;
        long bestAmount = 0L;
        for (Map.Entry<String, Long> entry : total.amounts().entrySet()) {
            MaterialTemplate template = materials.template(entry.getKey());
            if (!template.isSoft()) {
                continue;
            }
            long amount = entry.getValue();
            if (amount > bestAmount || (amount == bestAmount && best != null
                    && entry.getKey().compareTo(best.id()) < 0)) {
                best = template;
                bestAmount = amount;
            }
        }
        return best;
    }

    /** 当前软固体干重 u（未扣流化细粒）。 */
    public long softDryTotal(CellPos pos) {
        MaterialTemplate template = dominantSoft(pos);
        if (template == null) {
            return 0L;
        }
        SolidState state = solids.get(pos);
        return state == null ? 0L : state.total();
    }

    /** 模板含水量容量：capacity × 干软固体 u（四舍五入）。 */
    public long moistureCapacity(CellPos pos) {
        MaterialTemplate template = dominantSoft(pos);
        return template == null ? 0L : template.scaled(template.capacity(), softDryTotal(pos));
    }

    /** 含水量比：吸收的 moisture u / 干软固体 u；没有干固体返回 0。 */
    public double moistureRatio(CellPos pos) {
        long dry = softDryTotal(pos);
        return dry <= 0L ? 0.0D : absorbed(pos).moisture() / (double) dry;
    }

    public long settleEvents() {
        return settleEvents;
    }

    public long solidMoves() {
        return solidMoves;
    }

    public long freezes() {
        return freezes;
    }

    public long tickCount() {
        return tickCount;
    }

    // ------------------------------------------------------------------ 查询

    public boolean hasSolid(CellPos pos) {
        Objects.requireNonNull(pos, "pos");
        SolidState state = solids.get(pos);
        return state != null && !state.isEmpty();
    }

    public Optional<SolidState> solid(CellPos pos) {
        Objects.requireNonNull(pos, "pos");
        return Optional.ofNullable(solids.get(pos));
    }

    public SolidComposition freeSolid(CellPos pos) {
        SolidState state = solids.get(Objects.requireNonNull(pos, "pos"));
        return state == null ? SolidComposition.empty() : state.free();
    }

    public Optional<FixedSolid> fixedSolid(CellPos pos) {
        SolidState state = solids.get(Objects.requireNonNull(pos, "pos"));
        return state == null ? Optional.empty() : state.fixed();
    }

    public long totalSolid(CellPos pos) {
        SolidState state = solids.get(Objects.requireNonNull(pos, "pos"));
        return state == null ? 0L : state.total();
    }

    public Set<CellPos> solidPositions() {
        return Collections.unmodifiableSet(new HashSet<>(solids.keySet()));
    }

    // ------------------------------------------------------------------ 写入

    /** 确保该格在流体世界存在（空液体格也可作为固体落脚点）；已存在则校验溶剂一致。 */
    public void ensureCell(CellPos pos, String solventId) {
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(solventId, "solventId");
        if (fluids.hasCell(pos)) {
            String existing = fluids.requireCell(pos).solventId();
            if (!existing.equals(solventId)) {
                throw new IllegalArgumentException("cell solvent mismatch at " + pos + ": " + existing
                        + " != " + solventId);
            }
            return;
        }
        fluids.newCell(pos, solventId);
    }

    public void setFreeSolid(CellPos pos, SolidComposition free) {
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(free, "free");
        SolidState current = solids.getOrDefault(pos, SolidState.empty(scale));
        SolidState next = current.withFree(free);
        long liquid = fluids.hasCell(pos) ? fluids.liquid(pos).amount() : 0L;
        checkFluidCapacity(pos, next.total(), liquid);
        if (next.total() > 0L && !fluids.hasCell(pos)) {
            fluids.newCell(pos, "water");
        }
        putState(pos, next);
        if (next.isEmpty()) {
            absorbed.remove(pos);
        } else if (next.total() > current.total()) {
            ensureInitialMoisture(pos);
        }
    }

    public void addFreeSolid(CellPos pos, String substanceId, long units) {
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(substanceId, "substanceId");
        if (units < 0L) {
            throw new IllegalArgumentException("units must be >= 0, got " + units);
        }
        if (units == 0L) {
            return;
        }
        SolidComposition current = freeSolid(pos);
        setFreeSolid(pos, current.plus(SolidComposition.of(substanceId, units)));
    }

    public void setFixedSolid(CellPos pos, FixedSolid fixed) {
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(fixed, "fixed");
        SolidState current = solids.getOrDefault(pos, SolidState.empty(scale));
        SolidState next = current.withFixed(fixed);
        long liquid = fluids.hasCell(pos) ? fluids.liquid(pos).amount() : 0L;
        checkFluidCapacity(pos, next.total(), liquid);
        if (!fluids.hasCell(pos)) {
            fluids.newCell(pos, "water");
        }
        putState(pos, next);
        if (next.total() >= current.total()) {
            ensureInitialMoisture(pos);
        }
    }

    private void ensureInitialMoisture(CellPos pos) {
        if (absorbed.containsKey(pos)) {
            return;
        }
        MaterialTemplate template = dominantSoft(pos);
        if (template == null || template.init() <= 0.0) {
            return;
        }
        long init = template.scaled(template.init(), softDryTotal(pos));
        if (init > 0L) {
            absorbed.put(pos, LiquidAttributes.of(LiquidAttributes.MOISTURE, init));
        }
    }

    /**
     * 把满格游离固体冻结为固定态（等价于 {@code FixedSolid.full}）。
     * 不满足“无固定态且游离总量 == V”时拒绝。
     */
    public FixedSolid freeze(CellPos pos, String variantId, double temperatureK) {
        Objects.requireNonNull(pos, "pos");
        SolidState current = solids.get(pos);
        if (current == null || current.freeTotal() == 0L) {
            throw new IllegalArgumentException("no free solid to freeze at " + pos);
        }
        if (current.fixedOrNull() != null) {
            throw new IllegalArgumentException("cell already has a fixed solid at " + pos);
        }
        FixedSolid fixed = FixedSolid.full(scale, current.free(), variantId, temperatureK);
        if (!fluids.hasCell(pos)) {
            fluids.newCell(pos, "water");
        }
        long liquid = fluids.liquid(pos).amount();
        checkFluidCapacity(pos, fixed.composition().total(), liquid);
        SolidState next = SolidState.of(scale, SolidComposition.empty(), fixed);
        putState(pos, next);
        freezes++;
        return fixed;
    }

    public FixedSolid freeze(CellPos pos) {
        return freeze(pos, FIXED_VARIANT_ID, DEFAULT_TEMPERATURE_K);
    }

    /** 挖掉固定态：移除固定 mask 并把等量组成放回游离态，返回被挖出的组成（没有则空）。 */
    public SolidComposition breakFixed(CellPos pos) {
        Objects.requireNonNull(pos, "pos");
        SolidState current = solids.get(pos);
        if (current == null) {
            return SolidComposition.empty();
        }
        FixedSolid fixed = current.fixedOrNull();
        if (fixed == null) {
            return SolidComposition.empty();
        }
        SolidComposition mined = fixed.composition();
        SolidState next = current.withoutFixed().withFree(current.free().plus(mined));
        putState(pos, next);
        return mined;
    }

    private void checkFluidCapacity(CellPos pos, long solidTotal, long liquidTotal) {
        long total = Math.addExact(solidTotal, liquidTotal);
        if (total > scale.cellCapacity()) {
            throw new IllegalArgumentException("solid+liquid at " + pos + " = " + total
                    + " exceeds capacity " + scale.cellCapacity());
        }
    }

    private void putState(CellPos pos, SolidState state) {
        if (state.isEmpty()) {
            solids.remove(pos);
        } else {
            solids.put(pos, state);
        }
    }

    // ------------------------------------------------------------------ tick 与沉降

    /**
     * 世界 tick：每 {@link #settleInterval()} tick 触发一次固体沉降；液体世界由调用方单独 tick。
     */
    public void tick(long gameTick) {
        tickCount++;
        if (Math.floorMod(gameTick, settleInterval) == 0L) {
            settleOnce();
        }
        moistureTick(gameTick);
        phaseChangeOnce();
    }

    /** 立即执行一拍固体沉降（不受 settleInterval 门控）；返回本拍实际迁移的固体堆数。 */
    public int settleOnce() {
        settleEvents++;
        Set<CellPos> changed = new HashSet<>();
        int moved = settleMoves(changed);
        freezeResting(changed);
        return moved;
    }

    private int settleMoves(Set<CellPos> changed) {
        List<CellPos> down = new ArrayList<>();
        List<CellPos> up = new ArrayList<>();
        for (Map.Entry<CellPos, SolidState> entry : solids.entrySet()) {
            SolidState state = entry.getValue();
            if (state.free().isEmpty()) {
                continue;
            }
            Direction preferred = preferredDirection(entry.getKey(), state);
            if (preferred == Direction.DOWN) {
                down.add(entry.getKey());
            } else if (preferred == Direction.UP) {
                up.add(entry.getKey());
            }
        }
        down.sort(DOWN_ORDER);
        up.sort(UP_ORDER);
        int moved = 0;
        for (CellPos pos : down) {
            SolidState state = solids.get(pos);
            if (state != null && !state.free().isEmpty() && preferredDirection(pos, state) == Direction.DOWN
                    && tryMove(pos, state, Direction.DOWN, changed)) {
                moved++;
            }
        }
        for (CellPos pos : up) {
            SolidState state = solids.get(pos);
            if (state != null && !state.free().isEmpty() && preferredDirection(pos, state) == Direction.UP
                    && tryMove(pos, state, Direction.UP, changed)) {
                moved++;
            }
        }
        return moved;
    }

    private Direction preferredDirection(CellPos pos, SolidState state) {
        SolidComposition free = state.free();
        if (free.isEmpty()) {
            return null;
        }
        double solidDensity = mixtureDensity(free);
        double liquidDensity = 0.0D;
        FluidCell currentLiquid = fluids.hasCell(pos) ? fluids.liquid(pos) : FluidCell.empty();
        if (currentLiquid.amount() > 0L) {
            liquidDensity = liquidDensity(fluids.requireCell(pos).solventId());
        } else {
            CellPos below = pos.neighbor(Direction.DOWN);
            FluidCell belowLiquid = fluids.hasCell(below) ? fluids.liquid(below) : FluidCell.empty();
            if (belowLiquid.amount() > 0L) {
                liquidDensity = liquidDensity(fluids.requireCell(below).solventId());
            } else {
                CellPos above = pos.neighbor(Direction.UP);
                FluidCell aboveLiquid = fluids.hasCell(above) ? fluids.liquid(above) : FluidCell.empty();
                if (aboveLiquid.amount() > 0L) {
                    liquidDensity = liquidDensity(fluids.requireCell(above).solventId());
                }
            }
        }
        if (liquidDensity > 0.0D) {
            double difference = solidDensity - liquidDensity;
            if (difference > 1.0E-9D) {
                return Direction.DOWN;
            }
            if (difference < -1.0E-9D) {
                return Direction.UP;
            }
            return null;
        }
        return Direction.DOWN;
    }

    private double mixtureDensity(SolidComposition composition) {
        long total = composition.total();
        if (total == 0L) {
            return 0.0D;
        }
        double weighted = 0.0D;
        for (Map.Entry<String, Long> entry : composition.amounts().entrySet()) {
            weighted += solidDensities.getOrDefault(entry.getKey(), 1600.0D) * (double) entry.getValue();
        }
        return weighted / (double) total;
    }

    private double liquidDensity(String solventId) {
        return liquidDensities.getOrDefault(solventId, 1000.0D);
    }

    private boolean tryMove(CellPos pos, SolidState state, Direction direction, Set<CellPos> changed) {
        CellPos target = pos.neighbor(direction);
        if (barriers.isSolid(target.x(), target.y(), target.z())) {
            return false;
        }
        boolean targetExists = fluids.hasCell(target);
        FluidCell targetLiquid = targetExists ? fluids.liquid(target) : FluidCell.empty();
        if (direction == Direction.UP) {
            // 轻质固体只在目标格本身还有液体时上浮，到达液面（上方为空气）即停住。
            if (!targetExists || targetLiquid.amount() <= 0L) {
                return false;
            }
        }
        SolidState targetSolid = solids.getOrDefault(target, SolidState.empty(scale));
        long room = scale.cellCapacity() - targetSolid.total();
        SolidComposition free = state.free();
        long available = free.total();
        long moveAmount = Math.min(available, room);
        if (moveAmount <= 0L) {
            return false;
        }
        long targetFreeBefore = scale.cellCapacity() - targetSolid.total() - targetLiquid.amount();
        if (targetFreeBefore < 0L) {
            throw new IllegalStateException("target cell overfilled at " + target);
        }
        long displace = Math.max(0L, moveAmount - targetFreeBefore);
        FluidCell sourceLiquid = fluids.hasCell(pos) ? fluids.liquid(pos) : FluidCell.empty();
        if (displace > 0L) {
            if (!fluids.hasCell(pos) || !targetExists) {
                return false;
            }
            String sourceSolvent = fluids.requireCell(pos).solventId();
            String targetSolvent = fluids.requireCell(target).solventId();
            if (!sourceSolvent.equals(targetSolvent) || targetLiquid.amount() < displace) {
                return false;
            }
        }
        SolidComposition part = moveAmount >= available ? free : free.take(moveAmount);
        SolidComposition newSourceFree = free.minus(part);
        SolidState newSourceState = state.withFree(newSourceFree);
        SolidState newTargetState = targetSolid.withFree(targetSolid.free().plus(part));

        FluidDelta movedLiquid = FluidDelta.ZERO;
        FluidCell newSourceLiquid = sourceLiquid;
        FluidCell newTargetLiquid = targetLiquid;
        if (displace > 0L) {
            movedLiquid = removeVolume(targetLiquid, displace);
            newTargetLiquid = targetLiquid.minus(movedLiquid);
            newSourceLiquid = sourceLiquid.plus(movedLiquid);
        }
        checkFluidCapacity(pos, newSourceState.total(), newSourceLiquid.amount());
        checkFluidCapacity(target, newTargetState.total(), newTargetLiquid.amount());

        if (!targetExists) {
            String solvent = fluids.hasCell(pos) ? fluids.requireCell(pos).solventId() : "water";
            fluids.newCell(target, solvent);
        }
        if (displace > 0L) {
            fluids.setLiquid(target, newTargetLiquid);
            fluids.setLiquid(pos, newSourceLiquid);
        }
        transferAbsorbedWithSolid(pos, target, part.total(), state.total());
        putState(pos, newSourceState);
        putState(target, newTargetState);
        changed.add(pos);
        changed.add(target);
        solidMoves++;
        return true;
    }

    /** 从 source 液体取出 volume u：溶质按比例向下取整，余量全由溶剂承担；只有溶剂不足时才从剩余溶质中补足。 */
    private static FluidDelta removeVolume(FluidCell source, long volume) {
        if (volume <= 0L || volume > source.amount()) {
            throw new IllegalArgumentException("invalid remove volume " + volume + " from " + source.amount());
        }
        if (volume == source.amount()) {
            return FluidDelta.of(volume, source.solutes());
        }
        if (source.solutes().isEmpty()) {
            return FluidDelta.volume(volume);
        }
        TreeMap<String, Long> taken = new TreeMap<>();
        BigInteger total = BigInteger.valueOf(source.amount());
        BigInteger wanted = BigInteger.valueOf(volume);
        long takenSum = 0L;
        for (Map.Entry<String, Long> entry : source.solutes().entrySet()) {
            long share = BigInteger.valueOf(entry.getValue()).multiply(wanted)
                    .divide(total).longValueExact();
            if (share > 0L) {
                taken.put(entry.getKey(), share);
                takenSum += share;
            }
        }
        long solventRemoved = volume - takenSum;
        if (solventRemoved > source.solventAmount()) {
            long deficit = solventRemoved - source.solventAmount();
            long extraTaken = 0L;
            for (Map.Entry<String, Long> entry : source.solutes().entrySet()) {
                if (deficit <= 0L) {
                    break;
                }
                long have = taken.getOrDefault(entry.getKey(), 0L);
                long extra = Math.min(deficit, entry.getValue() - have);
                if (extra > 0L) {
                    taken.put(entry.getKey(), have + extra);
                    extraTaken += extra;
                    deficit -= extra;
                }
            }
            solventRemoved -= extraTaken;
        }
        if (solventRemoved > source.solventAmount()) {
            throw new IllegalStateException("liquid displacement exceeded solvent at source");
        }
        return FluidDelta.of(volume, taken);
    }

    /** 固体移动时把吸收液体按移动比例一起带走（两套账仍守恒）。 */
    private void transferAbsorbedWithSolid(CellPos source, CellPos target, long movedSolid, long sourceSolidBefore) {
        LiquidAttributes attributes = absorbed.get(source);
        if (attributes == null || attributes.isEmpty() || sourceSolidBefore <= 0L || movedSolid <= 0L) {
            return;
        }
        LiquidAttributes remaining = attributes;
        LiquidAttributes moving = LiquidAttributes.empty();
        if (movedSolid >= sourceSolidBefore) {
            moving = attributes;
            remaining = LiquidAttributes.empty();
        } else {
            for (Map.Entry<String, Long> entry : attributes.amounts().entrySet()) {
                double share = (double) entry.getValue() * (double) movedSolid / (double) sourceSolidBefore;
                long moved = Math.min(entry.getValue(), Math.round(share));
                if (moved > 0L) {
                    remaining = remaining.minus(entry.getKey(), moved);
                    moving = moving.plus(entry.getKey(), moved);
                }
            }
        }
        if (moving.isEmpty()) {
            return;
        }
        if (remaining.isEmpty()) {
            absorbed.remove(source);
        } else {
            absorbed.put(source, remaining);
        }
        LiquidAttributes targetAttributes = absorbed.getOrDefault(target, LiquidAttributes.empty());
        for (Map.Entry<String, Long> entry : moving.amounts().entrySet()) {
            targetAttributes = targetAttributes.plus(entry.getKey(), entry.getValue());
        }
        absorbed.put(target, targetAttributes);
    }

    private void freezeResting(Set<CellPos> changed) {
        List<CellPos> frozen = new ArrayList<>();
        for (Map.Entry<CellPos, SolidState> entry : solids.entrySet()) {
            SolidState state = entry.getValue();
            if (state.fixedOrNull() == null && state.freeTotal() == scale.cellCapacity()
                    && !changed.contains(entry.getKey())) {
                frozen.add(entry.getKey());
            }
        }
        for (CellPos pos : frozen) {
            SolidState state = solids.get(pos);
            if (state == null || state.freeTotal() != scale.cellCapacity()) {
                continue;
            }
            FixedSolid fixed = FixedSolid.full(scale, state.free(), FIXED_VARIANT_ID, DEFAULT_TEMPERATURE_K);
            putState(pos, SolidState.of(scale, SolidComposition.empty(), fixed));
            freezes++;
        }
    }

    // ------------------------------------------------------------------ §20 液体属性 / 模板结算 / 软料 / 流化

    private static final Direction[] DOWN_PREF = {
            Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP
    };
    private static final Direction[] ISO_PREF = {
            Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.DOWN, Direction.UP
    };
    private static final String FINE_PREFIX = "fine:";

    private List<CellPos> solidOrder() {
        List<CellPos> positions = new ArrayList<>(solids.keySet());
        positions.sort(DOWN_ORDER);
        return positions;
    }

    private List<CellPos> fluidOrder() {
        List<CellPos> positions = new ArrayList<>(fluids.positions());
        positions.sort(DOWN_ORDER);
        return positions;
    }

    private void addAbsorbed(CellPos pos, String fluidId, long units) {
        if (units <= 0L) {
            return;
        }
        LiquidAttributes current = absorbed.getOrDefault(pos, LiquidAttributes.empty());
        absorbed.put(pos, current.plus(fluidId, units));
    }

    private void subtractAbsorbed(CellPos pos, String fluidId, long units) {
        if (units <= 0L) {
            return;
        }
        LiquidAttributes next = absorbed(pos).minus(fluidId, units);
        if (next.isEmpty()) {
            absorbed.remove(pos);
        } else {
            absorbed.put(pos, next);
        }
    }

    /**
     * §20.3 吸收液体：只收进“被固体吸收”的账本，容量按模板 capacity × 干软固体 u 查表；
     * 超过容量的部分先渗出成同格/级联自由液体（moisture 映射为 water 溶剂）。
     * 返回最终仍无法安放的 u（通常为 0）；未吸收部分不会凭空消失。
     */
    public long absorb(CellPos pos, String fluidId, long units) {
        Objects.requireNonNull(pos, "pos");
        if (fluidId == null || fluidId.isBlank()) {
            throw new IllegalArgumentException("fluidId must not be blank");
        }
        if (units < 0L) {
            throw new IllegalArgumentException("units must be >= 0, got " + units);
        }
        if (units == 0L) {
            return 0L;
        }
        MaterialTemplate template = dominantSoft(pos);
        if (template == null) {
            return units;
        }
        long capacity = moistureCapacity(pos);
        long room = Math.max(0L, capacity - absorbed(pos).total());
        long accepted = Math.min(units, room);
        if (accepted > 0L) {
            addAbsorbed(pos, fluidId, accepted);
        }
        long overflow = units - accepted;
        long seeped = seepOut(pos, fluidId, overflow);
        moistureSeeped += seeped;
        return overflow - seeped;
    }

    /** 把同格自由液体的纯溶剂抽一部分进吸收账本（总守恒：自由液体 -take，吸收 +take）。 */
    public long absorbFromCell(CellPos pos, long maxUnits) {
        Objects.requireNonNull(pos, "pos");
        if (maxUnits <= 0L) {
            return 0L;
        }
        if (dominantSoft(pos) == null) {
            return 0L;
        }
        long room = Math.max(0L, moistureCapacity(pos) - absorbed(pos).total());
        if (room <= 0L || !fluids.hasCell(pos)) {
            return 0L;
        }
        FluidCell liquid = fluids.liquid(pos);
        String solvent = fluids.requireCell(pos).solventId();
        String fluidId = "water".equals(solvent) ? LiquidAttributes.MOISTURE : solvent;
        long take = Math.min(Math.min(maxUnits, room), liquid.solventAmount());
        if (take <= 0L) {
            return 0L;
        }
        fluids.setLiquid(pos, liquid.minus(FluidDelta.volume(take)));
        addAbsorbed(pos, fluidId, take);
        return take;
    }

    /** 把吸收液体通过 FluidWorld 注入通道渗出为自由液体（同格优先，满则向下游级联）；返回渗出的 u。 */
    private long seepOut(CellPos pos, String fluidId, long units) {
        if (units <= 0L) {
            return 0L;
        }
        String solvent = LiquidAttributes.MOISTURE.equals(fluidId) ? "water" : fluidId;
        if (fluids.hasCell(pos) && !fluids.requireCell(pos).solventId().equals(solvent)) {
            return 0L;
        }
        try {
            return fluids.inject(pos, solvent, FluidDelta.volume(units));
        } catch (IllegalArgumentException e) {
            return 0L;
        }
    }

    /** 受压挤出：把最多 units 的吸收 moisture 挤回自由液体，返回实际挤出量。 */
    public long squeeze(CellPos pos, long units) {
        Objects.requireNonNull(pos, "pos");
        if (units < 0L) {
            throw new IllegalArgumentException("units must be >= 0, got " + units);
        }
        long moisture = absorbedAmount(pos, LiquidAttributes.MOISTURE);
        long take = Math.min(units, moisture);
        if (take <= 0L) {
            return 0L;
        }
        subtractAbsorbed(pos, LiquidAttributes.MOISTURE, take);
        long injected = seepOut(pos, LiquidAttributes.MOISTURE, take);
        if (injected < take) {
            addAbsorbed(pos, LiquidAttributes.MOISTURE, take - injected);
        }
        moistureSeeped += injected;
        return injected;
    }

    /** 加热蒸发：移除吸收 moisture，返回蒸发量（由调用方计入气体/水汽层，本类只负责固体内账本扣减）。 */
    public long evaporate(CellPos pos, long units) {
        Objects.requireNonNull(pos, "pos");
        if (units < 0L) {
            throw new IllegalArgumentException("units must be >= 0, got " + units);
        }
        long moisture = absorbedAmount(pos, LiquidAttributes.MOISTURE);
        long take = Math.min(units, moisture);
        if (take <= 0L) {
            return 0L;
        }
        subtractAbsorbed(pos, LiquidAttributes.MOISTURE, take);
        moistureEvaporated += take;
        return take;
    }

    /** 只蒸发自由液体里的纯溶剂（用于悬浮液脱水/固化测试），返回蒸发掉的溶剂 u。 */
    public long evaporateFree(CellPos pos, long units) {
        Objects.requireNonNull(pos, "pos");
        if (units <= 0L || !fluids.hasCell(pos)) {
            return 0L;
        }
        FluidCell liquid = fluids.liquid(pos);
        long take = Math.min(units, liquid.solventAmount());
        if (take <= 0L) {
            return 0L;
        }
        fluids.setLiquid(pos, liquid.minus(FluidDelta.volume(take)));
        moistureEvaporated += take;
        return take;
    }

    /** 把超过模板容量的吸收液体渗成自由液体（只对软固体），返回渗出量。 */
    public long seepExcess(CellPos pos) {
        Objects.requireNonNull(pos, "pos");
        MaterialTemplate template = dominantSoft(pos);
        if (template == null || absorbed(pos).isEmpty()) {
            return 0L;
        }
        long excess = absorbed(pos).total() - moistureCapacity(pos);
        if (excess <= 0L) {
            return 0L;
        }
        long seeped = 0L;
        for (Map.Entry<String, Long> entry : absorbed(pos).amounts().entrySet()) {
            if (excess <= 0L) {
                break;
            }
            long tryAmount = Math.min(excess, entry.getValue());
            long got = seepOut(pos, entry.getKey(), tryAmount);
            if (got > 0L) {
                subtractAbsorbed(pos, entry.getKey(), got);
                seeped += got;
                excess -= got;
            }
        }
        moistureSeeped += seeped;
        return seeped;
    }

    private long evaporateOne(CellPos pos) {
        MaterialTemplate template = dominantSoft(pos);
        if (template == null || template.evap() <= 0.0) {
            return 0L;
        }
        long dry = softDryTotal(pos);
        long moisture = absorbedAmount(pos, LiquidAttributes.MOISTURE);
        if (dry <= 0L || moisture <= 0L) {
            return 0L;
        }
        long want = Math.max(1L, template.scaled(template.evap(), dry));
        return evaporate(pos, want);
    }

    private long diffuseOne(CellPos pos, long step) {
        MaterialTemplate template = dominantSoft(pos);
        long dry = softDryTotal(pos);
        long moisture = absorbedAmount(pos, LiquidAttributes.MOISTURE);
        if (template == null || dry <= 0L || moisture <= 0L || step <= 0L) {
            return 0L;
        }
        double ratio = moisture / (double) dry;
        Direction[] order = template.downward() ? DOWN_PREF : ISO_PREF;
        for (Direction direction : order) {
            CellPos neighbor = pos.neighbor(direction);
            MaterialTemplate neighborTemplate = dominantSoft(neighbor);
            if (neighborTemplate == null) {
                continue;
            }
            long neighborDry = softDryTotal(neighbor);
            long neighborMoisture = absorbedAmount(neighbor, LiquidAttributes.MOISTURE);
            long room = Math.max(0L, moistureCapacity(neighbor) - absorbed(neighbor).total());
            if (neighborDry <= 0L || room <= 0L) {
                continue;
            }
            double neighborRatio = neighborMoisture / (double) neighborDry;
            if (ratio <= neighborRatio + 1.0E-12) {
                continue;
            }
            long move = Math.min(step, Math.min(moisture, room));
            if (move <= 0L) {
                continue;
            }
            subtractAbsorbed(pos, LiquidAttributes.MOISTURE, move);
            addAbsorbed(neighbor, LiquidAttributes.MOISTURE, move);
            moistureMoved += move;
            return move;
        }
        return 0L;
    }

    /** 模板查表结算一拍：只对到达 interval 的软材料做蒸发/扩散（每格一次查表，不是解方程）。 */
    public long moistureTick(long gameTick) {
        long changed = 0L;
        for (CellPos pos : solidOrder()) {
            MaterialTemplate template = dominantSoft(pos);
            if (template == null) {
                continue;
            }
            if (template.evap() > 0.0 && Math.floorMod(gameTick, template.evapInterval()) == 0L) {
                changed += evaporateOne(pos);
            }
            if (template.diffuse() > 0.0 && Math.floorMod(gameTick, template.diffuseInterval()) == 0L) {
                long step = Math.max(1L, template.scaled(template.diffuse(), softDryTotal(pos)));
                changed += diffuseOne(pos, step);
            }
        }
        return changed;
    }

    /** 测试/命令用：立刻对所有软固体做一拍模板蒸发（不看 interval）。 */
    public long evaporateMoistureOnce() {
        long total = 0L;
        for (CellPos pos : solidOrder()) {
            total += evaporateOne(pos);
        }
        return total;
    }

    /** 测试/命令用：立刻对所有软固体做一拍模板扩散（不看 interval），返回移动量。 */
    public long diffuseMoistureOnce() {
        long total = 0L;
        for (CellPos pos : solidOrder()) {
            MaterialTemplate template = dominantSoft(pos);
            if (template == null || template.diffuse() <= 0.0) {
                continue;
            }
            long step = Math.max(1L, template.scaled(template.diffuse(), softDryTotal(pos)));
            total += diffuseOne(pos, step);
        }
        return total;
    }

    // ------------------------------------------------------------------ 流化 / 固化

    /** 清掉固定 mask 最表层（y 从高到低）的 count 个体素，保持 mask.bitCount == 组成 total。 */
    private static VoxelMask clearTopVoxels(VoxelMask mask, int count) {
        VoxelMask out = mask;
        int side = mask.side();
        int left = count;
        for (int y = side - 1; y >= 0 && left > 0; y--) {
            for (int z = 0; z < side && left > 0; z++) {
                for (int x = 0; x < side && left > 0; x++) {
                    if (out.get(x, y, z)) {
                        out = out.withCleared(x, y, z);
                        left--;
                    }
                }
            }
        }
        if (left > 0) {
            throw new IllegalStateException("fixed mask has fewer voxels than requested: missing " + left);
        }
        return out;
    }

    /** 从该格固定态（优先）与游离态中移除 fineWanted u 细粒软固体，返回移除的组成。 */
    private SolidComposition removeFine(CellPos pos, long fineWanted, SolidState state) {
        SolidComposition removed = SolidComposition.empty();
        long left = fineWanted;
        SolidState next = state;
        FixedSolid fixed = next.fixedOrNull();
        if (fixed != null && left > 0L) {
            long take = Math.min(left, fixed.composition().total());
            if (take > 0L) {
                SolidComposition part = fixed.composition().take(take);
                VoxelMask newMask = clearTopVoxels(fixed.mask(), Math.toIntExact(take));
                SolidComposition remaining = fixed.composition().minus(part);
                FixedSolid newFixed = newMask.bitCount() == 0 ? null
                        : new FixedSolid(newMask, remaining, fixed.variantId(), fixed.temperatureK());
                next = next.withFixed(newFixed);
                removed = removed.plus(part);
                left -= take;
            }
        }
        if (left > 0L && !next.free().isEmpty()) {
            long take = Math.min(left, next.free().total());
            SolidComposition part = next.free().take(take);
            next = next.withFree(next.free().minus(part));
            removed = removed.plus(part);
            left -= take;
        }
        putState(pos, next);
        return removed;
    }

    /**
     * §20.6 流化：含水率（吸收 moisture / 干软固体）严格超过模板 fluidize_at 时，
     * 把细粒部分（fine_fraction）从固体账转入液体账：悬浮液 = 原自由液体 + 吸收液 + 细颗粒（溶质键 fine:<id>）。
     * 粗颗粒留在固体账；总账（自由液 + 固体 + 吸收液）严格守恒。返回流化的细粒固体 u；不满足返回 0。
     */
    public long fluidize(CellPos pos) {
        Objects.requireNonNull(pos, "pos");
        SolidState state = solids.get(pos);
        MaterialTemplate template = dominantSoft(pos);
        if (state == null || template == null || !template.isFluidizable()) {
            return 0L;
        }
        long dry = state.total();
        long moisture = absorbedAmount(pos, LiquidAttributes.MOISTURE);
        if (dry <= 0L || moisture <= 0L || moisture <= template.fluidizeThreshold() * (double) dry) {
            return 0L;
        }
        long fineWanted = Math.min(dry, (long) Math.floor(template.fineFraction() * (double) dry));
        if (fineWanted <= 0L) {
            return 0L;
        }
        SolidComposition fine = removeFine(pos, fineWanted, state);
        if (fine.isEmpty()) {
            return 0L;
        }
        String solvent;
        if (fluids.hasCell(pos)) {
            PhaseCell existingCell = fluids.requireCell(pos);
            if (existingCell.liquid().amount() == 0L && existingCell.liquid().solutes().isEmpty()) {
                // 空自由液体格：流化产物用模板的 product 作为溶剂（如土 → mud）。
                solvent = template.product();
                if (!existingCell.solventId().equals(solvent)) {
                    fluids.putCell(pos, new PhaseCell(scale, solvent, existingCell.liquid(),
                            existingCell.solid(), existingCell.gas()));
                }
            } else {
                solvent = existingCell.solventId();
            }
        } else {
            solvent = template.product();
            fluids.newCell(pos, solvent);
        }
        FluidCell current = fluids.liquid(pos);
        TreeMap<String, Long> solutes = new TreeMap<>(current.solutes());
        for (Map.Entry<String, Long> entry : fine.amounts().entrySet()) {
            String key = FINE_PREFIX + entry.getKey();
            solutes.merge(key, entry.getValue(), Math::addExact);
        }
        long amount = Math.addExact(Math.addExact(current.amount(), moisture), fine.total());
        FluidCell suspension = FluidCell.of(amount, solutes);
        fluids.setLiquid(pos, suspension);
        subtractAbsorbed(pos, LiquidAttributes.MOISTURE, moisture);
        fluidizedCount++;
        return fine.total();
    }

    /**
     * §20.6 固化：液体账里带 fine:<id> 细颗粒，且 溶剂 u / 细颗粒 u <= fluidize_at 时，
     * 把细颗粒转回软固体、把不超过模板容量的溶剂转回吸收 moisture，其余自由液体保留；逐位守恒。
     */
    public long solidify(CellPos pos) {
        Objects.requireNonNull(pos, "pos");
        if (!fluids.hasCell(pos)) {
            return 0L;
        }
        FluidCell liquid = fluids.liquid(pos);
        SolidComposition fine = SolidComposition.empty();
        for (Map.Entry<String, Long> entry : liquid.solutes().entrySet()) {
            if (entry.getKey().startsWith(FINE_PREFIX)) {
                String substance = entry.getKey().substring(FINE_PREFIX.length());
                fine = fine.plus(SolidComposition.of(substance, entry.getValue()));
            }
        }
        long fineTotal = fine.total();
        if (fineTotal <= 0L) {
            return 0L;
        }
        MaterialTemplate template = materials.template(fine.amounts().keySet().iterator().next());
        if (!template.isFluidizable()) {
            return 0L;
        }
        long solvent = liquid.solventAmount();
        if (solvent > template.fluidizeThreshold() * (double) fineTotal) {
            return 0L;
        }
        long absorb = Math.min(solvent, template.scaled(template.capacity(), fineTotal));
        FluidDelta removed = FluidDelta.of(fineTotal + absorb, fineAmountMap(fine));
        fluids.setLiquid(pos, liquid.minus(removed));
        SolidState current = solids.getOrDefault(pos, SolidState.empty(scale));
        putState(pos, current.withFree(current.free().plus(fine)));
        if (absorb > 0L) {
            // 凝固回软方块时只带入从自由液体转出的溶剂，不额外注入模板 init，保证两套账守恒。
            addAbsorbed(pos, LiquidAttributes.MOISTURE, absorb);
        }
        solidifiedCount++;
        return fineTotal;
    }

    private static Map<String, Long> fineAmountMap(SolidComposition fine) {
        TreeMap<String, Long> map = new TreeMap<>();
        for (Map.Entry<String, Long> entry : fine.amounts().entrySet()) {
            map.put(FINE_PREFIX + entry.getKey(), entry.getValue());
        }
        return map;
    }

    /** 一拍相态判定：先渗出超容量吸收液，再流化超阈值软固体，再对可固化悬浮液做固化。 */
    public long phaseChangeOnce() {
        long changed = 0L;
        for (CellPos pos : solidOrder()) {
            seepExcess(pos);
            changed += fluidize(pos);
        }
        for (CellPos pos : fluidOrder()) {
            changed += solidify(pos);
        }
        return changed;
    }

    // ------------------------------------------------------------------ 软料铲土 / 粘连合并

    private SolidComposition takeFixedTop(CellPos pos, SolidState state, int count) {
        FixedSolid fixed = state.fixedOrNull();
        if (fixed == null || count <= 0 || fixed.composition().total() == 0L) {
            return SolidComposition.empty();
        }
        long take = Math.min(count, fixed.composition().total());
        SolidComposition part = fixed.composition().take(take);
        VoxelMask newMask = clearTopVoxels(fixed.mask(), Math.toIntExact(take));
        SolidComposition remaining = fixed.composition().minus(part);
        FixedSolid newFixed = newMask.bitCount() == 0 ? null
                : new FixedSolid(newMask, remaining, fixed.variantId(), fixed.temperatureK());
        putState(pos, state.withFixed(newFixed));
        return part;
    }

    /**
     * §20.1/20.2 软方块铲土：锹每次最多取最表层 1 层（side² u）；镐/手/其他每次最多 1/4 层。
     * 先削固定态最顶层体素，再从游离软料取；产出以碎屑组成返回（进 bulk），吸收 moisture 按比例随碎屑带走。
     * 对硬方块或非软材料无效（返回空）。
     */
    public ScoopResult scoop(CellPos pos, ToolKind tool, long units) {
        Objects.requireNonNull(pos, "pos");
        ToolKind kind = tool == null ? ToolKind.HAND : tool;
        if (units < 0L) {
            throw new IllegalArgumentException("units must be >= 0, got " + units);
        }
        SolidState state = solids.get(pos);
        MaterialTemplate template = dominantSoft(pos);
        if (state == null || template == null) {
            return ScoopResult.empty();
        }
        long side = scale.sideLength();
        long layer = Math.max(1L, side * side);
        long limit = kind == ToolKind.SHOVEL ? layer : Math.max(1L, layer / 4L);
        long want = units <= 0L ? limit : Math.min(units, limit);
        if (want <= 0L) {
            return ScoopResult.empty();
        }
        long dryBefore = state.total();
        long moistureBefore = absorbedAmount(pos, LiquidAttributes.MOISTURE);
        SolidComposition fromFixed = takeFixedTop(pos, state, Math.toIntExact(Math.min(want, Integer.MAX_VALUE)));
        state = solids.getOrDefault(pos, SolidState.empty(scale));
        long left = want - fromFixed.total();
        SolidComposition fromFree = SolidComposition.empty();
        if (left > 0L && !state.free().isEmpty()) {
            long take = Math.min(left, state.free().total());
            fromFree = state.free().take(take);
            putState(pos, state.withFree(state.free().minus(fromFree)));
        }
        SolidComposition crumbs = fromFixed.plus(fromFree);
        long removed = crumbs.total();
        long moistureOut = 0L;
        if (removed > 0L && dryBefore > 0L && moistureBefore > 0L) {
            moistureOut = removed >= dryBefore ? moistureBefore
                    : Math.min(moistureBefore, Math.round((double) moistureBefore * (double) removed / (double) dryBefore));
            subtractAbsorbed(pos, LiquidAttributes.MOISTURE, moistureOut);
        }
        return new ScoopResult(crumbs, fromFixed.total(), fromFree.total(), moistureOut);
    }

    /**
     * §20.2 软碎屑粘连合并：按固定顺序扫描相邻格，同模板、含水量比差 <= mergeTolerance 时，
     * 把后序格（DOWN_ORDER 较大）的游离软碎屑并入前序格，吸收液体按比例一起移动；确定性、无随机。
     * 返回合并移动的固体 u。
     */
    public long mergeSoftOnce() {
        long merged = 0L;
        for (CellPos destPos : solidOrder()) {
            SolidState dest = solids.get(destPos);
            if (dest == null || dest.free().isEmpty()) {
                continue;
            }
            MaterialTemplate destTemplate = dominantSoft(destPos);
            if (destTemplate == null) {
                continue;
            }
            for (Direction direction : DOWN_PREF) {
                CellPos srcPos = destPos.neighbor(direction);
                if (DOWN_ORDER.compare(srcPos, destPos) <= 0) {
                    continue;
                }
                SolidState src = solids.get(srcPos);
                if (src == null || src.free().isEmpty()) {
                    continue;
                }
                MaterialTemplate srcTemplate = dominantSoft(srcPos);
                if (srcTemplate == null || !srcTemplate.id().equals(destTemplate.id())) {
                    continue;
                }
                long destDry = softDryTotal(destPos);
                long srcDry = softDryTotal(srcPos);
                if (destDry <= 0L || srcDry <= 0L) {
                    continue;
                }
                if (Math.abs(moistureRatio(destPos) - moistureRatio(srcPos)) > destTemplate.mergeTolerance() + 1.0E-12) {
                    continue;
                }
                SolidState freshDest = solids.get(destPos);
                if (freshDest == null) {
                    break;
                }
                long destLiquid = fluids.hasCell(destPos) ? fluids.liquid(destPos).amount() : 0L;
                long room = scale.cellCapacity() - freshDest.total() - destLiquid;
                if (room <= 0L) {
                    continue;
                }
                long move = Math.min(src.free().total(), room);
                if (move <= 0L) {
                    continue;
                }
                SolidComposition part = move >= src.free().total() ? src.free() : src.free().take(move);
                SolidState newSrc = src.withFree(src.free().minus(part));
                SolidState newDest = freshDest.withFree(freshDest.free().plus(part));
                transferAbsorbedWithSolid(srcPos, destPos, part.total(), src.total());
                putState(srcPos, newSrc);
                putState(destPos, newDest);
                merged += part.total();
                mergedUnits += part.total();
                dest = newDest;
            }
        }
        return merged;
    }

    // ------------------------------------------------------------------ 区块持久化

    /** 导出该区块的流体与固体快照（不修改世界）。 */
    public CompoundTag snapshotChunk(ChunkKey key) {
        Objects.requireNonNull(key, "key");
        CompoundTag tag = new CompoundTag();
        tag.put("fluids", fluids.snapshotChunk(key));
        tag.put("solids", encodeSolids(key));
        tag.put("absorbed", encodeAbsorbed(key));
        return tag;
    }

    /** 卸载区块：导出快照并从流体世界与固体表移除该区块全部格。 */
    public CompoundTag unloadChunk(ChunkKey key) {
        Objects.requireNonNull(key, "key");
        CompoundTag tag = new CompoundTag();
        tag.put("fluids", fluids.unloadChunk(key));
        tag.put("solids", encodeSolids(key));
        tag.put("absorbed", encodeAbsorbed(key));
        List<CellPos> remove = new ArrayList<>();
        for (CellPos pos : solids.keySet()) {
            if (key.contains(pos)) {
                remove.add(pos);
            }
        }
        for (CellPos pos : remove) {
            solids.remove(pos);
        }
        absorbed.keySet().removeIf(key::contains);
        return tag;
    }

    /** 加载区块：恢复流体与固体，返回恢复的固体格数。 */
    public int loadChunk(ChunkKey key, CompoundTag tag) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(tag, "tag");
        CompoundTag fluidsTag = tag.getCompound("fluids");
        fluids.loadChunk(key, fluidsTag);
        ListTag list = tag.getList("solids", Tag.TAG_COMPOUND);
        int restored = 0;
        for (int i = 0; i < list.size(); i++) {
            CompoundTag cellTag = list.getCompound(i);
            CellPos pos = new CellPos(cellTag.getInt("x"), cellTag.getInt("y"), cellTag.getInt("z"));
            if (!key.contains(pos) || solids.containsKey(pos)) {
                continue;
            }
            SolidComposition free = decodeComposition(cellTag.getCompound("free"));
            FixedSolid fixed = null;
            if (cellTag.getBoolean("has_fixed")) {
                int maskSide = cellTag.getInt("mask_side");
                if (maskSide != scale.sideLength()) {
                    throw new IllegalArgumentException("chunk solid mask side " + maskSide
                            + " != unit scale side " + scale.sideLength());
                }
                VoxelMask mask = VoxelMask.fromLongArray(maskSide, cellTag.getLongArray("mask"));
                SolidComposition fixedComposition = decodeComposition(cellTag.getCompound("fixed"));
                fixed = new FixedSolid(mask, fixedComposition, cellTag.getString("variant"),
                        cellTag.getDouble("temperature"));
            }
            SolidState state = SolidState.of(scale, free, fixed);
            if (!fluids.hasCell(pos)) {
                fluids.newCell(pos, "water");
            }
            long liquid = fluids.liquid(pos).amount();
            checkFluidCapacity(pos, state.total(), liquid);
            putState(pos, state);
            restored++;
        }
        ListTag absorbedList = tag.getList("absorbed", Tag.TAG_COMPOUND);
        for (int i = 0; i < absorbedList.size(); i++) {
            CompoundTag cellTag = absorbedList.getCompound(i);
            CellPos pos = new CellPos(cellTag.getInt("x"), cellTag.getInt("y"), cellTag.getInt("z"));
            if (!key.contains(pos) || !solids.containsKey(pos)) {
                continue;
            }
            CompoundTag amountsTag = cellTag.getCompound("amounts");
            TreeMap<String, Long> amounts = new TreeMap<>();
            for (String fluidId : amountsTag.getAllKeys()) {
                long amount = amountsTag.getLong(fluidId);
                if (amount < 0L) {
                    throw new IllegalArgumentException("negative absorbed amount for " + fluidId + ": " + amount);
                }
                if (amount > 0L) {
                    amounts.put(fluidId, amount);
                }
            }
            if (!amounts.isEmpty()) {
                absorbed.put(pos, new LiquidAttributes(amounts));
            }
        }
        return restored;
    }

    private ListTag encodeAbsorbed(ChunkKey key) {
        ListTag list = new ListTag();
        List<CellPos> positions = new ArrayList<>(absorbed.keySet());
        positions.sort(Comparator.comparingInt(CellPos::x).thenComparingInt(CellPos::y).thenComparingInt(CellPos::z));
        for (CellPos pos : positions) {
            if (!key.contains(pos)) {
                continue;
            }
            LiquidAttributes attributes = absorbed.get(pos);
            if (attributes == null || attributes.isEmpty() || !solids.containsKey(pos)) {
                continue;
            }
            CompoundTag cellTag = new CompoundTag();
            cellTag.putInt("x", pos.x());
            cellTag.putInt("y", pos.y());
            cellTag.putInt("z", pos.z());
            CompoundTag amountsTag = new CompoundTag();
            for (Map.Entry<String, Long> entry : attributes.amounts().entrySet()) {
                amountsTag.putLong(entry.getKey(), entry.getValue());
            }
            cellTag.put("amounts", amountsTag);
            list.add(cellTag);
        }
        return list;
    }

    private ListTag encodeSolids(ChunkKey key) {
        ListTag list = new ListTag();
        List<CellPos> positions = new ArrayList<>();
        for (CellPos pos : solids.keySet()) {
            if (key.contains(pos)) {
                positions.add(pos);
            }
        }
        positions.sort(Comparator.comparingInt(CellPos::x).thenComparingInt(CellPos::y).thenComparingInt(CellPos::z));
        for (CellPos pos : positions) {
            SolidState state = solids.get(pos);
            if (state == null || state.isEmpty()) {
                continue;
            }
            CompoundTag cellTag = new CompoundTag();
            cellTag.putInt("x", pos.x());
            cellTag.putInt("y", pos.y());
            cellTag.putInt("z", pos.z());
            cellTag.put("free", encodeComposition(state.free()));
            FixedSolid fixed = state.fixedOrNull();
            cellTag.putBoolean("has_fixed", fixed != null);
            if (fixed != null) {
                cellTag.putInt("mask_side", fixed.mask().side());
                cellTag.putLongArray("mask", fixed.mask().toLongArray());
                cellTag.put("fixed", encodeComposition(fixed.composition()));
                cellTag.putString("variant", fixed.variantId());
                cellTag.putDouble("temperature", fixed.temperatureK());
            }
            list.add(cellTag);
        }
        return list;
    }

    private static CompoundTag encodeComposition(SolidComposition composition) {
        CompoundTag tag = new CompoundTag();
        for (Map.Entry<String, Long> entry : composition.amounts().entrySet()) {
            tag.putLong(entry.getKey(), entry.getValue());
        }
        return tag;
    }

    private static SolidComposition decodeComposition(CompoundTag tag) {
        TreeMap<String, Long> amounts = new TreeMap<>();
        for (String key : tag.getAllKeys()) {
            long amount = tag.getLong(key);
            if (amount < 0L) {
                throw new IllegalArgumentException("negative solid amount for " + key + ": " + amount);
            }
            if (amount > 0L) {
                amounts.put(key, amount);
            }
        }
        return SolidComposition.of(amounts);
    }
}
