package io.github.zhifalali.lib.sim;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.data.Phase;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * 单格更新的确定内核：偶数 tick 计算/发包，奇数 tick 逐格合并 inbox（R18）。
 *
 * <p>偶数拍只有脏格发起；一拍内仅允许高液量向低液量排出一段（≤ 一级），
 * 所以一条相邻边同拍只可能有一个方向的包裹，不会双计。发送者立即扣账、
 * 接收者先写入 inbox（在途），下一奇数拍才应用到液相并标脏。单格每拍
 * 总流出预算为 {@link UnitScale#uPerLevel()}；每个包裹只跨一条边，到下一
 * 奇数拍才应用，因此波速不超过 1 格/2 tick。多个低邻格共享该预算。
 * 全局 tick 不存于状态；恢复后由调用方照常传入当前世界 tick。</p>
 *
 * <p>M2 是状态机/守恒内核，不在本类做渲染、世界区块挂载或温度反应。</p>
 */
public final class UpdateEngine {

    private final UnitScale scale;
    private final Map<CellPos, Runtime> cells = new HashMap<>();
    private final Set<CellPos> dirty = new LinkedHashSet<>();
    private final Set<CellPos> pendingApply = new LinkedHashSet<>();

    private static final class Runtime {
        final CellPos pos;
        PhaseCell contents;
        final Inbox inbox = new Inbox();
        boolean direction;
        /** 本拍拍初读数缓存（dispatch 内用 stamp 区分是否已记录）。 */
        long openingAmount;
        int openingStamp;
        /** 6 个方向的邻格坐标按需缓存，避免每拍重复分配 CellPos。 */
        final CellPos[] neighbors = new CellPos[6];

        Runtime(CellPos pos, PhaseCell contents) {
            this.pos = pos;
            this.contents = contents;
        }

        CellPos neighbor(Direction direction) {
            int i = direction.ordinal();
            CellPos n = neighbors[i];
            if (n == null) {
                n = pos.neighbor(direction);
                neighbors[i] = n;
            }
            return n;
        }
    }

    private int dispatchStamp;

    public UpdateEngine(UnitScale scale) {
        this.scale = Objects.requireNonNull(scale, "scale");
    }

    public UnitScale scale() {
        return scale;
    }

    /** 新建一个空的、该格溶剂固定的 cell，并按 R1 唤醒自己与已有邻格。 */
    public void newCell(CellPos pos, String solventId) {
        Objects.requireNonNull(pos, "pos");
        if (cells.containsKey(pos)) {
            throw new IllegalArgumentException("Cell already exists at " + pos);
        }
        cells.put(pos, new Runtime(pos, PhaseCell.empty(scale, solventId)));
        markDirtyWithNeighbors(pos);
    }

    /** 设置/替换相态总账；保留已有收件箱与方向位。 */
    public void putCell(CellPos pos, PhaseCell contents) {
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(contents, "contents");
        if (!contents.scale().equals(scale)) {
            throw new IllegalArgumentException("PhaseCell scale " + contents.scale() + " != engine scale " + scale);
        }
        Runtime runtime = cells.get(pos);
        if (runtime == null) {
            cells.put(pos, new Runtime(pos, contents));
        } else {
            runtime.contents = contents;
        }
        markDirtyWithNeighbors(pos);
    }

    public boolean hasCell(CellPos pos) {
        return cells.containsKey(pos);
    }

    /** 不存在返回 null（热路径用，避免 Optional 分配）。 */
    public PhaseCell cellOrNull(CellPos pos) {
        Runtime runtime = cells.get(Objects.requireNonNull(pos, "pos"));
        return runtime == null ? null : runtime.contents;
    }

    public int cellCount() {
        return cells.size();
    }

    /** 当前全部 cell 坐标的不可变副本（按插入顺序）。 */
    public Set<CellPos> positions() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(cells.keySet()));
    }

    /** 移除一个 cell（区块卸载用），同时清理 dirty 与待应用标记；返回移除前的快照记录。 */
    public Optional<UpdateSnapshot.CellSnapshot> removeCell(CellPos pos) {
        Objects.requireNonNull(pos, "pos");
        Runtime runtime = cells.get(pos);
        if (runtime == null) {
            return Optional.empty();
        }
        UpdateSnapshot.CellSnapshot snapshot = describe(pos, runtime);
        cells.remove(pos);
        dirty.remove(pos);
        pendingApply.remove(pos);
        return Optional.of(snapshot);
    }

    /** 以快照恢复单格；不额外标脏，按快照恢复 inbox/A/dirty；该格已存在则拒绝。 */
    public void putSnapshotCell(CellPos pos, UpdateSnapshot.CellSnapshot cell) {
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(cell, "cell");
        if (cells.containsKey(pos)) {
            throw new IllegalArgumentException("Cell already exists at " + pos);
        }
        Runtime runtime = runtimeFrom(pos, cell);
        cells.put(pos, runtime);
        if (cell.dirty()) {
            dirty.add(pos);
        }
        if (!runtime.inbox.isEmpty()) {
            pendingApply.add(pos);
        }
    }

    public PhaseCell requireCell(CellPos pos) {
        Runtime runtime = cells.get(Objects.requireNonNull(pos, "pos"));
        if (runtime == null) {
            throw new IllegalArgumentException("No cell at " + pos);
        }
        return runtime.contents;
    }

    public Optional<PhaseCell> cell(CellPos pos) {
        Runtime runtime = cells.get(Objects.requireNonNull(pos, "pos"));
        return runtime == null ? Optional.empty() : Optional.of(runtime.contents);
    }

    public FluidCell liquid(CellPos pos) {
        return requireCell(pos).liquid();
    }

    /** 外部改变液相：写权威新值，并唤醒该格与 6 个已有邻格。 */
    public void setLiquid(CellPos pos, FluidCell liquid) {
        Objects.requireNonNull(liquid, "liquid");
        Runtime runtime = runtime(pos);
        runtime.contents = runtime.contents.withLiquid(liquid);
        markDirtyWithNeighbors(pos);
    }

    /** 外部写入任意相；同样唤醒自己与 6 邻。 */
    public void setPhase(CellPos pos, Phase phase, FluidCell contents) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(contents, "contents");
        Runtime runtime = runtime(pos);
        runtime.contents = runtime.contents.withPhase(phase, contents);
        markDirtyWithNeighbors(pos);
    }

    /** 单格按 u 相变（纯溶剂搬运），总 u 不变并唤醒自己与 6 邻。 */
    public void phaseShift(CellPos pos, Phase from, Phase to, long units) {
        Runtime runtime = runtime(pos);
        runtime.contents = runtime.contents.phaseShift(from, to, units);
        markDirtyWithNeighbors(pos);
    }

    /** 外部给液相加带符号增量（仍不得越过容量或出现负量）。 */
    public void addLiquid(CellPos pos, FluidDelta delta) {
        Objects.requireNonNull(delta, "delta");
        if (delta.isEmpty()) {
            return;
        }
        Runtime runtime = runtime(pos);
        runtime.contents = runtime.contents.addLiquid(delta);
        markDirtyWithNeighbors(pos);
    }

    /** 只标该格（仍需该格存在）；不存在位置不写入幽灵脏标记。 */
    public void markDirty(CellPos pos) {
        if (cells.containsKey(Objects.requireNonNull(pos, "pos"))) {
            dirty.add(pos);
        }
    }

    /** 标该格与 6 个方向上已存在的相邻 cell。 */
    public void markDirtyWithNeighbors(CellPos pos) {
        Objects.requireNonNull(pos, "pos");
        if (!cells.containsKey(pos)) {
            return;
        }
        Runtime runtime = cells.get(pos);
        if (runtime == null) {
            return;
        }
        dirty.add(pos);
        for (Direction direction : Direction.values()) {
            if (cells.containsKey(runtime.neighbor(direction))) {
                dirty.add(runtime.neighbor(direction));
            }
        }
    }

    public boolean isDirty(CellPos pos) {
        return dirty.contains(Objects.requireNonNull(pos, "pos"));
    }

    public Set<CellPos> dirtyCells() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(dirty));
    }

    /** 只读遍历当前脏格（不复制集合）；回调内不得修改引擎。 */
    public void forEachDirty(java.util.function.Consumer<CellPos> action) {
        Objects.requireNonNull(action, "action");
        for (CellPos pos : dirty) {
            action.accept(pos);
        }
    }

    public InboxSnapshot inbox(CellPos pos) {
        return runtime(pos).inbox.snapshot();
    }

    public boolean hasPendingInbox(CellPos pos) {
        Runtime runtime = cells.get(Objects.requireNonNull(pos, "pos"));
        return runtime != null && !runtime.inbox.isEmpty();
    }

    /** 方向位 A：只在该格一拍内真实发出过至少一个非零包裹时翻转一次。 */
    public boolean directionBit(CellPos pos) {
        return runtime(pos).direction;
    }

    /**
     * 邻格（或测试）向该格投递权威增量：只入 inbox，不立即改变液相、不标 dirty。
     * {@code sourceDirection} 是来源相对接收格的方向。
     */
    public void enqueue(CellPos target, Direction sourceDirection, FluidDelta delta) {
        Objects.requireNonNull(delta, "delta");
        if (delta.isEmpty()) {
            return;
        }
        Runtime runtime = runtime(target);
        runtime.inbox.add(sourceDirection, delta);
        pendingApply.add(target);
    }

    /** 全局世界 tick：偶数计算/发包，奇数只处理收件箱。 */
    public void tick(long gameTick) {
        if ((gameTick & 1L) == 0L) {
            dispatch();
        } else {
            applyInboxes();
        }
    }

    private Runtime runtime(CellPos pos) {
        Runtime runtime = cells.get(Objects.requireNonNull(pos, "pos"));
        if (runtime == null) {
            throw new IllegalArgumentException("No cell at " + pos);
        }
        return runtime;
    }

    private void dispatch() {
        List<CellPos> work = new ArrayList<>(dirty);
        dirty.clear();
        if (work.isEmpty()) {
            return;
        }

        // 本拍所有比较用拍初读数；扣账则用发送者当前（本拍已扣过）的 live 值。
        // 拍初读数存在 Runtime 上用 stamp 标记，避免每拍为 7N 个邻格分配 HashMap/装箱。
        int stamp = ++dispatchStamp;
        if (stamp == 0) {
            stamp = ++dispatchStamp; // 溢出回绕后旧 stamp 不能与新 stamp 相等（旧值已被 0 覆盖）
            for (Runtime runtime : cells.values()) {
                runtime.openingStamp = 0;
            }
        }
        for (CellPos pos : work) {
            Runtime runtime = cells.get(pos);
            if (runtime != null && runtime.openingStamp != stamp) {
                runtime.openingAmount = runtime.contents.liquid().amount();
                runtime.openingStamp = stamp;
            }
        }
        for (CellPos pos : work) {
            Runtime runtime = cells.get(pos);
            if (runtime == null) {
                continue;
            }
            for (Direction direction : Direction.values()) {
                Runtime neighborRuntime = cells.get(runtime.neighbor(direction));
                if (neighborRuntime != null && neighborRuntime.openingStamp != stamp) {
                    neighborRuntime.openingAmount = neighborRuntime.contents.liquid().amount();
                    neighborRuntime.openingStamp = stamp;
                }
            }
        }

        for (CellPos pos : work) {
            Runtime sender = cells.get(pos);
            if (sender == null || sender.openingStamp != stamp) {
                continue;
            }
            long ownStart = sender.openingAmount;
            long remainingBudget = scale.uPerLevel();
            boolean sentAny = false;
            FluidCell senderLiquid = sender.contents.liquid();
            boolean pureSender = senderLiquid.solutes().isEmpty();
            long available = senderLiquid.amount();
            if (available <= 0) {
                continue;
            }

            Outgoing[] candidates = new Outgoing[6];
            int candidateCount = 0;
            for (Direction direction : Direction.values()) {
                CellPos neighborPos = sender.neighbor(direction);
                Runtime receiver = cells.get(neighborPos);
                if (receiver == null || receiver == sender) {
                    continue;
                }
                if (!receiver.contents.solventId().equals(sender.contents.solventId())) {
                    continue;
                }
                if (receiver.openingStamp != stamp || ownStart <= receiver.openingAmount) {
                    continue;
                }
                long want = (ownStart - receiver.openingAmount) / 2; // 差 1 u 不强动，避免来回颤动
                if (want > 0) {
                    candidates[candidateCount++] = new Outgoing(direction, neighborPos, receiver, want);
                }
            }

            // 同一拍有多个可流方向时按“缺额 + 预算”公平轮分，避免枚举方向靠前的邻格独吞预算。
            while (remainingBudget > 0 && candidateCount > 0 && available > 0) {
                int eligible = 0;
                for (int i = 0; i < candidateCount; i++) {
                    Outgoing outgoing = candidates[i];
                    if (outgoing.remainingWant > 0 && freeFor(outgoing.receiver) > 0) {
                        eligible++;
                    }
                }
                if (eligible == 0) {
                    break;
                }
                long fairShare = Math.max(1L, remainingBudget / eligible);
                boolean progressed = false;
                for (int i = 0; i < candidateCount; i++) {
                    if (remainingBudget <= 0 || available <= 0) {
                        break;
                    }
                    Outgoing outgoing = candidates[i];
                    if (outgoing.remainingWant <= 0) {
                        continue;
                    }
                    // 已入箱的在途增量会占接收格容量；先预留，防止奇数拍才溢出。
                    long free = freeFor(outgoing.receiver);
                    if (free <= 0) {
                        continue;
                    }
                    long send = Math.min(outgoing.remainingWant,
                            Math.min(free, Math.min(fairShare, remainingBudget)));
                    send = Math.min(send, available);
                    if (send <= 0) {
                        continue;
                    }

                    FluidDelta shipment;
                    if (pureSender) {
                        // 纯溶剂：发送方液相只在本格循环结束时写回一次，省掉每包一次 PhaseCell 复制。
                        shipment = FluidDelta.volume(send);
                        available -= send;
                    } else {
                        shipment = proportionalExtract(sender.contents.liquid(), send);
                        FluidCell after = sender.contents.liquid().minus(shipment);
                        sender.contents = sender.contents.withLiquid(after);
                        available = after.amount();
                    }
                    outgoing.receiver.inbox.add(outgoing.direction.opposite(), shipment); // 相对接收方的来源方向
                    pendingApply.add(outgoing.target);
                    outgoing.remainingWant -= send;
                    remainingBudget -= send;
                    sentAny = true;
                    progressed = true;
                }
                if (!progressed) {
                    break;
                }
            }

            if (sentAny) {
                if (pureSender) {
                    sender.contents = sender.contents.withLiquid(FluidCell.pure(available));
                }
                sender.direction = !sender.direction;
                dirty.add(pos); // 本格本拍数值变小了；仍有差值时下个偶数拍继续
            }
        }
    }

    private static final class Outgoing {
        final Direction direction;
        final CellPos target;
        final Runtime receiver;
        long remainingWant;

        Outgoing(Direction direction, CellPos target, Runtime receiver, long remainingWant) {
            this.direction = direction;
            this.target = target;
            this.receiver = receiver;
            this.remainingWant = remainingWant;
        }
    }

    private long freeFor(Runtime receiver) {
        long projected = Math.addExact(
                receiver.contents.total(), receiver.inbox.totalAmount());
        if (projected < 0) {
            // 已有逆向在途包会让该格入不敷出；先不向它追加正向包，等奇数拍报告原账问题。
            return 0;
        }
        return scale.cellCapacity() - projected;
    }

    private void applyInboxes() {
        List<CellPos> work = new ArrayList<>(pendingApply);
        for (int i = 0; i < work.size(); i++) {
            CellPos pos = work.get(i);
            Runtime runtime = cells.get(pos);
            if (runtime == null || runtime.inbox.isEmpty()) {
                pendingApply.remove(pos);
                continue;
            }
            FluidDelta total = runtime.inbox.total();
            if (total.isEmpty()) {
                runtime.inbox.clear();
                pendingApply.remove(pos);
                continue;
            }
            PhaseCell updated;
            try {
                updated = runtime.contents.addLiquid(total);
            } catch (RuntimeException failure) {
                // 保留本格与尚未处理的后续格：它们仍在 pendingApply 中，下一次奇数拍可继续。
                pendingApply.addAll(work.subList(i, work.size()));
                throw failure;
            }
            runtime.contents = updated;
            runtime.inbox.clear();
            dirty.add(pos);
            pendingApply.remove(pos);
        }
    }

    /**
     * 按发送方当前浓度取出 {@code volume} u：每个溶质向下取整，其余为纯溶剂。
     * 包是接收方直接使用的权威增量，不在接收端重新按浓度计算。
     */
    private static FluidDelta proportionalExtract(FluidCell source, long volume) {
        if (volume <= 0 || volume > source.amount()) {
            throw new IllegalArgumentException("invalid extract volume " + volume + " from " + source.amount());
        }
        if (source.solutes().isEmpty()) {
            return FluidDelta.volume(volume);
        }
        if (volume == source.amount()) {
            return new FluidDelta(volume, source.solutes());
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
        return new FluidDelta(volume, extracted);
    }

    /** 全格总 u，包含固/液/气三相与所有在途收件箱包裹。 */
    public long totalVolume() {
        long total = 0;
        for (Runtime runtime : cells.values()) {
            total = Math.addExact(total, runtime.contents.total());
            total = Math.addExact(total, runtime.inbox.total().amount());
        }
        return total;
    }

    /** 某溶质的总 u，同样包含在途包裹。 */
    public long totalSolute(String soluteId) {
        Objects.requireNonNull(soluteId, "soluteId");
        long total = 0;
        for (Runtime runtime : cells.values()) {
            for (Phase phase : Phase.values()) {
                total = Math.addExact(total, runtime.contents.phase(phase).solute(soluteId));
            }
            total = Math.addExact(total, runtime.inbox.total().solute(soluteId));
        }
        return total;
    }

    /** 深拷贝持久化状态；tick 不入快照。 */
    public UpdateSnapshot snapshot() {
        TreeMap<CellPos, UpdateSnapshot.CellSnapshot> copy = new TreeMap<>(UpdateSnapshot.CELL_ORDER);
        for (Map.Entry<CellPos, Runtime> entry : cells.entrySet()) {
            copy.put(entry.getKey(), describe(entry.getKey(), entry.getValue()));
        }
        return new UpdateSnapshot(UpdateSnapshot.FORMAT_VERSION, scale.baseSide(), scale.scale(), copy);
    }

    private UpdateSnapshot.CellSnapshot describe(CellPos pos, Runtime runtime) {
        PhaseCell contents = runtime.contents;
        return new UpdateSnapshot.CellSnapshot(
                contents.solventId(),
                contents.liquid(),
                contents.solid(),
                contents.gas(),
                runtime.inbox.snapshot(),
                runtime.direction,
                dirty.contains(pos));
    }

    private Runtime runtimeFrom(CellPos pos, UpdateSnapshot.CellSnapshot cell) {
        PhaseCell contents = new PhaseCell(
                scale, cell.solventId(), cell.liquid(), cell.solid(), cell.gas());
        Runtime runtime = new Runtime(pos, contents);
        runtime.direction = cell.direction();
        for (Direction direction : Direction.values()) {
            for (FluidDelta delta : cell.inbox().batches(direction)) {
                runtime.inbox.add(direction, delta);
            }
        }
        return runtime;
    }

    /** 从快照恢复：校验 scale/容量/溶质，恢复 dirty、A 与待应用 inbox。 */
    public static UpdateEngine restore(UpdateSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        UnitScale scale = UnitScale.ofBase(snapshot.unitBaseSide(), snapshot.unitScale());
        UpdateEngine engine = new UpdateEngine(scale);
        for (Map.Entry<CellPos, UpdateSnapshot.CellSnapshot> entry : snapshot.cells().entrySet()) {
            engine.putSnapshotCell(entry.getKey(), entry.getValue());
        }
        return engine;
    }
}