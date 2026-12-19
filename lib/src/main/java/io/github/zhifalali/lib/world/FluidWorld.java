package io.github.zhifalali.lib.world;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.Direction;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.sim.FluidDelta;
import io.github.zhifalali.lib.sim.PhaseCell;
import io.github.zhifalali.lib.sim.SimulationNbtCodec;
import io.github.zhifalali.lib.sim.SurfaceLeveler;
import io.github.zhifalali.lib.sim.UpdateEngine;
import io.github.zhifalali.lib.sim.UpdateSnapshot;
import net.minecraft.nbt.CompoundTag;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * M4 世界层：把 {@link UpdateEngine} 与 R2 区域水面齐平接到同一个纯 Java 契约上。
 *
 * <p>同水体 = 同一 y 平面上的 4 连通、同溶剂、非固态方块阻隔的已有 cell 集合。
 * 每 {@link #LEVEL_INTERVAL} tick 对齐一次；单次 {@link SurfaceLeveler} 计划对每格位移
 * 不超过 1 级（{@link UnitScale#uPerLevel()}），同一事件内迭代到收敛，保证
 * 20 tick 内 16×16 湖级差 ≤ 1 级。每个 cell 的液体变动仍走 {@link UpdateEngine#setLiquid}
 * 并标脏自己与 6 邻（R1 事件驱动）。</p>
 *
 * <p>本类不依赖 Forge 世界类，区块数据用 {@link #snapshotChunk}/{@link #unloadChunk}/
 * {@link #loadChunk} 以 NBT 契约交换，便于单测与后续 capability 接线。</p>
 */
public final class FluidWorld {

    public static final int LEVEL_INTERVAL = 10;
    /** 每次 10-tick 事件内最多迭代的 SurfaceLeveler 轮数（B·S 级最坏情况需 B·S 轮）。 */
    public static final int MAX_LEVEL_PASSES = 64;

    public static final Comparator<CellPos> POS_ORDER = Comparator
            .comparingInt(CellPos::x)
            .thenComparingInt(CellPos::y)
            .thenComparingInt(CellPos::z);

    private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private static final Direction[] INJECT_ORDER = {
            Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP};

    private final UnitScale scale;
    private final int tickBudget;
    private final SolidView solids;
    private final UpdateEngine engine;
    private final Set<CellPos> levelActive = new HashSet<>();

    private long levelEvents;
    private long levelComponents;
    private long levelPasses;
    private long levelCellsMoved;
    private long injectedUnits;
    private long extractedUnits;
    private long deferredComponents;

    public FluidWorld(UnitScale scale, int tickBudget, SolidView solids) {
        this.scale = Objects.requireNonNull(scale, "scale");
        if (tickBudget < 1) {
            throw new IllegalArgumentException("tickBudget must be >= 1, got " + tickBudget);
        }
        this.tickBudget = tickBudget;
        this.solids = Objects.requireNonNull(solids, "solids");
        this.engine = new UpdateEngine(scale);
    }

    public FluidWorld(UnitScale scale, int tickBudget) {
        this(scale, tickBudget, SolidView.NONE);
    }

    public UnitScale scale() {
        return scale;
    }

    public int tickBudget() {
        return tickBudget;
    }

    public SolidView solids() {
        return solids;
    }

    public UpdateEngine engine() {
        return engine;
    }

    // ------------------------------------------------------------------ 写入入口

    public void newCell(CellPos pos, String solventId) {
        engine.newCell(pos, solventId);
        levelActive.add(Objects.requireNonNull(pos, "pos"));
        activateDirty();
    }

    public void putCell(CellPos pos, PhaseCell contents) {
        engine.putCell(pos, contents);
        levelActive.add(Objects.requireNonNull(pos, "pos"));
        activateDirty();
    }

    public void setLiquid(CellPos pos, FluidCell liquid) {
        engine.setLiquid(pos, liquid);
        levelActive.add(Objects.requireNonNull(pos, "pos"));
        activateDirty();
    }

    public void addLiquid(CellPos pos, FluidDelta delta) {
        engine.addLiquid(pos, delta);
        levelActive.add(Objects.requireNonNull(pos, "pos"));
        activateDirty();
    }

    public void setPhase(CellPos pos, io.github.zhifalali.lib.data.Phase phase, FluidCell contents) {
        engine.setPhase(pos, phase, contents);
        levelActive.add(Objects.requireNonNull(pos, "pos"));
        activateDirty();
    }

    public void markDirty(CellPos pos) {
        engine.markDirty(pos);
        levelActive.add(Objects.requireNonNull(pos, "pos"));
    }

    public void markDirtyWithNeighbors(CellPos pos) {
        engine.markDirtyWithNeighbors(pos);
        activateDirty();
    }

    // ------------------------------------------------------------------ 查询

    public boolean hasCell(CellPos pos) {
        return engine.hasCell(pos);
    }

    public int cellCount() {
        return engine.cellCount();
    }

    public Set<CellPos> positions() {
        return engine.positions();
    }

    public PhaseCell requireCell(CellPos pos) {
        return engine.requireCell(pos);
    }

    public Optional<PhaseCell> cell(CellPos pos) {
        return engine.cell(pos);
    }

    public FluidCell liquid(CellPos pos) {
        return engine.liquid(pos);
    }

    public Set<CellPos> levelActiveCells() {
        TreeSet<CellPos> sorted = new TreeSet<>(POS_ORDER);
        sorted.addAll(levelActive);
        return java.util.Collections.unmodifiableSet(sorted);
    }

    public int levelActiveCount() {
        return levelActive.size();
    }

    public long levelEvents() {
        return levelEvents;
    }

    public long levelComponents() {
        return levelComponents;
    }

    public long levelPasses() {
        return levelPasses;
    }

    public long levelCellsMoved() {
        return levelCellsMoved;
    }

    public long deferredComponents() {
        return deferredComponents;
    }

    public long injectedUnits() {
        return injectedUnits;
    }

    public long extractedUnits() {
        return extractedUnits;
    }

    public long totalVolume() {
        return engine.totalVolume();
    }

    public long totalSolute(String soluteId) {
        return engine.totalSolute(soluteId);
    }

    // ------------------------------------------------------------------ tick

    /**
     * 世界 tick：每 10 tick 先做一次区域齐平（此时上一奇数拍已把 inbox 全部落到液相，无在途量，
     * 齐平结果不会被旧的 dispatch 基线覆盖），再走内核两拍协议，最后把脏格并入活跃集。
     */
    public void tick(long gameTick) {
        activateDirty();
        if (Math.floorMod(gameTick, LEVEL_INTERVAL) == 0L) {
            levelStep();
        }
        engine.tick(gameTick);
        activateDirty();
    }

    private void activateDirty() {
        engine.forEachDirty(levelActive::add);
    }

    // ------------------------------------------------------------------ R2 齐平

    private void levelStep() {
        if (levelActive.isEmpty()) {
            return;
        }
        levelEvents++;
        int remainingBudget = tickBudget;
        Set<CellPos> visited = new HashSet<>();
        List<CellPos> seeds = new ArrayList<>(levelActive);
        seeds.sort(POS_ORDER);
        for (CellPos seed : seeds) {
            if (remainingBudget <= 0) {
                break;
            }
            if (!levelActive.contains(seed)) {
                continue;
            }
            PhaseCell seedCell = engine.cellOrNull(seed);
            if (seedCell == null) {
                levelActive.remove(seed);
                continue;
            }
            if (visited.contains(seed)) {
                continue;
            }
            if (solids.isSolid(seed.x(), seed.y(), seed.z())) {
                visited.add(seed);
                levelActive.remove(seed);
                continue;
            }
            String solvent = seedCell.solventId();
            List<CellPos> component = new ArrayList<>();
            ArrayDeque<CellPos> queue = new ArrayDeque<>();
            queue.add(seed);
            visited.add(seed);
            boolean complete = true;
            while (!queue.isEmpty()) {
                CellPos cur = queue.poll();
                if (component.size() >= remainingBudget) {
                    complete = false;
                    break;
                }
                component.add(cur);
                for (Direction direction : HORIZONTAL) {
                    CellPos next = cur.neighbor(direction);
                    if (visited.contains(next)) {
                        continue;
                    }
                    PhaseCell nextCell = engine.cellOrNull(next);
                    if (nextCell == null) {
                        continue;
                    }
                    if (solids.isSolid(next.x(), next.y(), next.z())
                            || !nextCell.solventId().equals(solvent)) {
                        visited.add(next);
                        continue;
                    }
                    visited.add(next);
                    queue.add(next);
                }
            }
            if (!complete) {
                deferredComponents++;
                break; // 保留活跃集，下一次 10-tick 事件继续
            }
            remainingBudget -= component.size();
            levelComponents++;
            if (!component.isEmpty()) {
                component.sort(POS_ORDER);
                levelComponent(component);
            }
        }
    }

    private void levelComponent(List<CellPos> positions) {
        int n = positions.size();
        FluidCell[] liquids = new FluidCell[n];
        boolean pure = true;
        for (int i = 0; i < n; i++) {
            PhaseCell phaseCell = engine.cellOrNull(positions.get(i));
            if (phaseCell == null) {
                throw new IllegalStateException("cell vanished during level step: " + positions.get(i));
            }
            liquids[i] = phaseCell.liquid();
            if (!liquids[i].solutes().isEmpty()) {
                pure = false;
            }
        }
        boolean[] changed = new boolean[n];
        boolean changedAny;
        long[] amounts = new long[n];
        if (pure) {
            // 纯溶剂快路径：整轮齐平只在 long[] 上搬运，不创建 FluidCell/FluidDelta 对象，
            // 收敛后再一次性写回引擎（每 pass 1000 格从 ~8 ms 降到 ~0.03 ms）。
            for (int i = 0; i < n; i++) {
                amounts[i] = liquids[i].amount();
            }
            changedAny = levelPassesPure(amounts, changed);
            if (changedAny) {
                for (int i = 0; i < n; i++) {
                    if (changed[i]) {
                        engine.setLiquid(positions.get(i), FluidCell.pure(amounts[i]));
                        levelCellsMoved++;
                    }
                }
            } else {
                levelActive.removeAll(positions);
            }
            return;
        }
        changedAny = false;
        for (int pass = 0; pass < MAX_LEVEL_PASSES; pass++) {
            for (int i = 0; i < n; i++) {
                amounts[i] = liquids[i].amount();
            }
            long[] delta = SurfaceLeveler.plan(scale, amounts);
            boolean nonzero = false;
            for (int i = 0; i < n; i++) {
                if (delta[i] != 0) {
                    nonzero = true;
                    changed[i] = true;
                }
            }
            if (!nonzero) {
                break;
            }
            levelPasses++;
            movedOnePass(liquids, delta);
            changedAny = true;
        }
        if (changedAny) {
            for (int i = 0; i < n; i++) {
                if (changed[i]) {
                    engine.setLiquid(positions.get(i), liquids[i]);
                    levelCellsMoved++;
                }
            }
        } else {
            levelActive.removeAll(positions);
        }
    }

    /** 纯溶剂整轮收敛：直接改 {@code amounts}，返回是否有搬动。 */
    private boolean levelPassesPure(long[] amounts, boolean[] changed) {
        int n = amounts.length;
        boolean changedAny = false;
        for (int pass = 0; pass < MAX_LEVEL_PASSES; pass++) {
            long[] delta = SurfaceLeveler.plan(scale, amounts);
            long[] donors = new long[n];
            boolean nonzero = false;
            for (int i = 0; i < n; i++) {
                if (delta[i] < 0) {
                    donors[i] = -delta[i];
                }
                if (delta[i] != 0) {
                    nonzero = true;
                    changed[i] = true;
                }
            }
            if (!nonzero) {
                break;
            }
            levelPasses++;
            int donorCursor = 0;
            for (int i = 0; i < n; i++) {
                long need = delta[i];
                if (need <= 0) {
                    continue;
                }
                while (need > 0) {
                    while (donorCursor < n && donors[donorCursor] <= 0) {
                        donorCursor++;
                    }
                    if (donorCursor >= n) {
                        break;
                    }
                    int j = donorCursor;
                    long take = Math.min(need, Math.min(donors[j], amounts[j]));
                    if (take <= 0) {
                        donors[j] = 0;
                        continue;
                    }
                    amounts[j] -= take;
                    amounts[i] += take;
                    donors[j] -= take;
                    need -= take;
                }
                if (need != 0) {
                    throw new IllegalStateException("SurfaceLeveler plan could not be funded at index " + i
                            + " missing " + need);
                }
            }
            changedAny = true;
        }
        return changedAny;
    }

    private static void movedOnePass(FluidCell[] liquids, long[] delta) {
        int n = liquids.length;
        long[] donors = new long[n];
        for (int i = 0; i < n; i++) {
            if (delta[i] < 0) {
                donors[i] = -delta[i];
            }
        }
        int donorCursor = 0;
        for (int i = 0; i < n; i++) {
            if (delta[i] <= 0) {
                continue;
            }
            long need = delta[i];
            while (need > 0) {
                while (donorCursor < n && donors[donorCursor] <= 0) {
                    donorCursor++;
                }
                if (donorCursor >= n) {
                    break;
                }
                int j = donorCursor;
                long take = Math.min(need, donors[j]);
                take = Math.min(take, liquids[j].amount());
                if (take <= 0) {
                    donors[j] = 0;
                    continue;
                }
                FluidDelta part = partial(liquids[j], take);
                liquids[j] = liquids[j].minus(part);
                liquids[i] = liquids[i].plus(part);
                donors[j] -= take;
                need -= take;
            }
            if (need != 0) {
                throw new IllegalStateException("SurfaceLeveler plan could not be funded at index " + i
                        + " missing " + need);
            }
        }
    }

    /** 从 source 取出 volume u：溶质逐项向下取整，余数作为纯溶剂。 */
    private static FluidDelta partial(FluidCell source, long volume) {
        if (volume <= 0 || volume > source.amount()) {
            throw new IllegalArgumentException("invalid extract volume " + volume + " from " + source.amount());
        }
        if (source.solutes().isEmpty()) {
            return FluidDelta.volume(volume);
        }
        if (volume == source.amount()) {
            return FluidDelta.of(volume, source.solutes());
        }
        TreeMap<String, Long> extracted = new TreeMap<>();
        BigInteger total = BigInteger.valueOf(source.amount());
        BigInteger wanted = BigInteger.valueOf(volume);
        for (Map.Entry<String, Long> entry : source.solutes().entrySet()) {
            long amount = BigInteger.valueOf(entry.getValue())
                    .multiply(wanted)
                    .divide(total)
                    .longValueExact();
            if (amount > 0) {
                extracted.put(entry.getKey(), amount);
            }
        }
        return FluidDelta.of(volume, extracted);
    }

    // ------------------------------------------------------------------ 注入 / 抽取

    /**
     * 从 {@code pos} 起按 下游优先（DOWN, NORTH, SOUTH, WEST, EAST, UP）BFS 注入流体；
     * 当前格满后级联到后续空格/新格，异溶剂或固态格跳过。返回实际注入量（u）。
     * 目标格为固态时抛 {@link IllegalArgumentException}。
     */
    public long inject(CellPos pos, String solvent, FluidDelta delta) {
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(solvent, "solvent");
        Objects.requireNonNull(delta, "delta");
        if (solvent.isEmpty()) {
            throw new IllegalArgumentException("solvent must not be empty");
        }
        if (delta.amount() <= 0) {
            if (delta.amount() < 0) {
                throw new IllegalArgumentException("inject amount must be >= 0");
            }
            return 0;
        }
        if (solids.isSolid(pos.x(), pos.y(), pos.z())) {
            throw new IllegalArgumentException("cannot inject into solid at " + pos);
        }
        if (engine.hasCell(pos) && !engine.requireCell(pos).solventId().equals(solvent)) {
            throw new IllegalArgumentException("solvent mismatch at " + pos
                    + ": cell is " + engine.requireCell(pos).solventId() + ", inject is " + solvent);
        }
        FluidDelta remaining = delta;
        long injected = 0;
        Set<CellPos> visited = new HashSet<>();
        ArrayDeque<CellPos> queue = new ArrayDeque<>();
        queue.add(pos);
        visited.add(pos);
        while (!queue.isEmpty() && remaining.amount() > 0) {
            CellPos cur = queue.poll();
            if (!solids.isSolid(cur.x(), cur.y(), cur.z())) {
                boolean usable;
                if (!engine.hasCell(cur)) {
                    newCell(cur, solvent);
                    usable = true;
                } else {
                    usable = engine.requireCell(cur).solventId().equals(solvent);
                }
                if (usable) {
                    PhaseCell contents = engine.requireCell(cur);
                    long free = contents.free();
                    long put = Math.min(free, remaining.amount());
                    if (put > 0) {
                        FluidDelta part = partialOfDelta(remaining, put);
                        engine.addLiquid(cur, part);
                        injected += put;
                        remaining = remaining.plus(part.negate());
                        levelActive.add(cur);
                    }
                }
                for (Direction direction : INJECT_ORDER) {
                    CellPos next = cur.neighbor(direction);
                    if (visited.add(next)) {
                        queue.add(next);
                    }
                }
            }
        }
        injectedUnits += injected;
        activateDirty();
        return injected;
    }

    /** 按比例拆分 delta 的前 volume 份（与 partial 同规则）。 */
    private static FluidDelta partialOfDelta(FluidDelta delta, long volume) {
        if (volume >= delta.amount()) {
            return delta;
        }
        if (delta.solutes().isEmpty()) {
            return FluidDelta.volume(volume);
        }
        long remainder = delta.amount() - volume;
        TreeMap<String, Long> kept = new TreeMap<>();
        TreeMap<String, Long> taken = new TreeMap<>();
        BigInteger total = BigInteger.valueOf(delta.amount());
        BigInteger wanted = BigInteger.valueOf(volume);
        for (Map.Entry<String, Long> entry : delta.solutes().entrySet()) {
            long take = BigInteger.valueOf(entry.getValue())
                    .multiply(wanted)
                    .divide(total)
                    .longValueExact();
            if (take > 0) {
                taken.put(entry.getKey(), take);
            }
            long leave = entry.getValue() - take;
            if (leave > 0) {
                kept.put(entry.getKey(), leave);
            }
        }
        if (delta.amount() != remainder + volume) {
            throw new IllegalStateException("split volume mismatch");
        }
        return FluidDelta.of(volume, taken);
    }

    /** 从单格抽取最多 {@code maxUnits} u；溶质按比例向下取整，失去的整数部分留在原格。 */
    public FluidDelta extract(CellPos pos, long maxUnits) {
        Objects.requireNonNull(pos, "pos");
        if (maxUnits < 0) {
            throw new IllegalArgumentException("maxUnits must be >= 0");
        }
        PhaseCell contents = engine.requireCell(pos);
        FluidCell liquid = contents.liquid();
        if (maxUnits == 0 || liquid.amount() == 0) {
            return FluidDelta.ZERO;
        }
        long take = Math.min(maxUnits, liquid.amount());
        FluidDelta part = partial(liquid, take);
        engine.setLiquid(pos, liquid.minus(part));
        extractedUnits += take;
        levelActive.add(pos);
        activateDirty();
        return part;
    }

    // ------------------------------------------------------------------ 区块持久化

    /** 导出该区块内全部 cell 的状态（含 dirty/A/inbox）为 NBT；格式为 SimulationNbtCodec + cx/cz。 */
    public CompoundTag snapshotChunk(ChunkKey key) {
        Objects.requireNonNull(key, "key");
        UpdateSnapshot whole = engine.snapshot();
        TreeMap<CellPos, UpdateSnapshot.CellSnapshot> selected = new TreeMap<>(UpdateSnapshot.CELL_ORDER);
        for (Map.Entry<CellPos, UpdateSnapshot.CellSnapshot> entry : whole.cells().entrySet()) {
            if (key.contains(entry.getKey())) {
                selected.put(entry.getKey(), entry.getValue());
            }
        }
        UpdateSnapshot chunkSnapshot = new UpdateSnapshot(
                UpdateSnapshot.FORMAT_VERSION, scale.baseSide(), scale.scale(), selected);
        CompoundTag tag = SimulationNbtCodec.encode(chunkSnapshot);
        tag.putInt("cx", key.cx());
        tag.putInt("cz", key.cz());
        return tag;
    }

    /** 区块卸载：返回快照并从引擎移除该区块全部 cell（连同活跃集）。 */
    public CompoundTag unloadChunk(ChunkKey key) {
        Objects.requireNonNull(key, "key");
        CompoundTag tag = snapshotChunk(key);
        List<CellPos> toRemove = new ArrayList<>();
        for (CellPos pos : engine.positions()) {
            if (key.contains(pos)) {
                toRemove.add(pos);
            }
        }
        for (CellPos pos : toRemove) {
            engine.removeCell(pos);
            levelActive.remove(pos);
        }
        return tag;
    }

    /**
     * 区块加载：恢复快照中的 cell；不额外标脏，但把边界列（局部 x/z 为 0 或 15）的已加载格
     * 重新标脏并加入活跃集（跨区块边界重算）。返回恢复的 cell 数。
     */
    public int loadChunk(ChunkKey key, CompoundTag tag) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(tag, "tag");
        if (tag.contains("cx") && tag.getInt("cx") != key.cx()) {
            throw new IllegalArgumentException("chunk cx mismatch: " + tag.getInt("cx") + " != " + key.cx());
        }
        if (tag.contains("cz") && tag.getInt("cz") != key.cz()) {
            throw new IllegalArgumentException("chunk cz mismatch: " + tag.getInt("cz") + " != " + key.cz());
        }
        UpdateSnapshot snapshot = SimulationNbtCodec.decode(tag);
        if (snapshot.unitScale() != scale.scale() || snapshot.unitBaseSide() != scale.baseSide()) {
            throw new IllegalArgumentException("chunk unit scale (B=" + snapshot.unitBaseSide() + ", S=" + snapshot.unitScale()
                    + ") != (B=" + scale.baseSide() + ", S=" + scale.scale() + ")");
        }
        int restored = 0;
        for (Map.Entry<CellPos, UpdateSnapshot.CellSnapshot> entry : snapshot.cells().entrySet()) {
            CellPos pos = entry.getKey();
            if (!key.contains(pos)) {
                continue;
            }
            if (!engine.hasCell(pos)) {
                engine.putSnapshotCell(pos, entry.getValue());
                restored++;
            }
        }
        for (CellPos pos : engine.positions()) {
            if (key.contains(pos) && key.isBoundary(pos)) {
                engine.markDirty(pos);
                levelActive.add(pos);
            }
        }
        activateDirty();
        return restored;
    }
}