package io.github.zhifalali.lib.solution;

import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.Direction;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.sim.FluidDelta;
import io.github.zhifalali.lib.sim.PhaseCell;
import io.github.zhifalali.lib.world.FluidWorld;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * R3 溶液溶剂中的混合调度（active set）：只对脏格及其 6 邻做浓度差交换。
 *
 * <p>结算节拍：每 {@code settlementIntervalTicks}（默认 3，任务书 v1.11）收集一次脏格；
 * 每 {@code exchangeIntervalTicks}（默认 10，R3 公式）执行一次等体积交换。每 tick
 * 最多处理 {@link #tickBudget()} 格；距离玩家超过 {@link #FAR_DISTANCE_BLOCKS} 格的格在
 * 非 5 的倍数 tick 跳过（远距降频）。{@link #markDirty(CellPos)} 会把格及其 6 邻加入
 * 待检查集；不同溶剂的邻格永不交换（不互溶，只由 R6 处理分层）。</p>
 *
 * <p>本类不取代 {@link FluidWorld#tick(long)}：调用方先推动流体/液面，再调用
 * {@link #tick(long)} 做混合结算；没有待处理格时本类零工作。</p>
 */
public final class SolutionField {

    public static final double DEFAULT_K = SolutionMixer.DEFAULT_K;
    public static final int DEFAULT_SETTLEMENT_INTERVAL_TICKS = 3;
    public static final int DEFAULT_EXCHANGE_INTERVAL_TICKS = SolutionMixer.EXCHANGE_INTERVAL_TICKS;
    public static final double FAR_DISTANCE_BLOCKS = 128.0D;
    public static final int FAR_INTERVAL_TICKS = 5;

    private final FluidWorld world;
    private final double k;
    private final int settlementIntervalTicks;
    private final int exchangeIntervalTicks;
    private final int tickBudget;
    private final TreeSet<CellPos> active = new TreeSet<>(FluidWorld.POS_ORDER);
    private final TreeSet<CellPos> pending = new TreeSet<>(FluidWorld.POS_ORDER);

    private double playerX;
    private double playerY;
    private double playerZ;
    private long exchanges;
    private long processedCells;

    public SolutionField(FluidWorld world) {
        this(world, DEFAULT_K, DEFAULT_SETTLEMENT_INTERVAL_TICKS,
                DEFAULT_EXCHANGE_INTERVAL_TICKS, world.tickBudget());
    }

    public SolutionField(FluidWorld world, double k, int settlementIntervalTicks,
                         int exchangeIntervalTicks, int tickBudget) {
        this.world = Objects.requireNonNull(world, "world");
        if (!Double.isFinite(k) || k < 0.0D || k > 1.0D) {
            throw new IllegalArgumentException("k must be in [0,1], got " + k);
        }
        if (settlementIntervalTicks < 1) {
            throw new IllegalArgumentException("settlementIntervalTicks must be >= 1, got " + settlementIntervalTicks);
        }
        if (exchangeIntervalTicks < 1) {
            throw new IllegalArgumentException("exchangeIntervalTicks must be >= 1, got " + exchangeIntervalTicks);
        }
        if (tickBudget < 1) {
            throw new IllegalArgumentException("tickBudget must be >= 1, got " + tickBudget);
        }
        this.k = k;
        this.settlementIntervalTicks = settlementIntervalTicks;
        this.exchangeIntervalTicks = exchangeIntervalTicks;
        this.tickBudget = tickBudget;
    }

    public FluidWorld world() {
        return world;
    }

    public double k() {
        return k;
    }

    public int tickBudget() {
        return tickBudget;
    }

    public void setPlayerPosition(double x, double y, double z) {
        this.playerX = x;
        this.playerY = y;
        this.playerZ = z;
    }

    // ------------------------------------------------------------------ 写入入口

    public void setLiquid(CellPos pos, FluidCell liquid) {
        world.setLiquid(pos, liquid);
        markDirty(pos);
    }

    public long inject(CellPos pos, String solvent, FluidDelta delta) {
        long injected = world.inject(pos, solvent, delta);
        if (injected > 0) {
            markDirty(pos);
        }
        return injected;
    }

    public FluidDelta extract(CellPos pos, long maxUnits) {
        FluidDelta extracted = world.extract(pos, maxUnits);
        if (!extracted.isEmpty()) {
            markDirty(pos);
        }
        return extracted;
    }

    /** 标记 pos 及其 6 邻为待检查；不存在的格忽略。 */
    public void markDirty(CellPos pos) {
        Objects.requireNonNull(pos, "pos");
        if (world.hasCell(pos)) {
            pending.add(pos);
        }
        for (Direction direction : Direction.values()) {
            CellPos neighbor = pos.neighbor(direction);
            if (world.hasCell(neighbor)) {
                pending.add(neighbor);
            }
        }
    }

    /** 修改格子内容后调用：world 已标脏自己与 6 邻（R1 契约），同时加入混合队列。 */
    public void touch(CellPos pos) {
        markDirty(pos);
    }

    // ------------------------------------------------------------------ 调度

    /**
     * 推进混合结算，返回本次实际执行的交换对数。
     * 只有整 {@code settlementIntervalTicks} tick 收集脏格/邻格，整 {@code exchangeIntervalTicks}
     * tick 执行交换；两者都不满足的 tick 直接返回 0（零工作）。
     */
    public long tick(long gameTick) {
        boolean settleTick = Math.floorMod(gameTick, settlementIntervalTicks) == 0L;
        boolean exchangeTick = Math.floorMod(gameTick, exchangeIntervalTicks) == 0L;
        if (!settleTick && !exchangeTick) {
            return 0;
        }
        promotePending();
        if (!exchangeTick || active.isEmpty()) {
            return 0;
        }
        boolean farTickAllowed = Math.floorMod(gameTick, FAR_INTERVAL_TICKS) == 0L;
        long exchangesThisTick = 0;
        int budgetLeft = tickBudget;
        List<CellPos> snapshot = new ArrayList<>(active);
        for (CellPos pos : snapshot) {
            if (budgetLeft <= 0) {
                break;
            }
            PhaseCell self = cellOrNull(pos);
            if (self == null) {
                active.remove(pos);
                continue;
            }
            if (!farTickAllowed && isFar(pos)) {
                continue;
            }
            budgetLeft--;
            processedCells++;
            boolean changed = false;
            for (Direction direction : Direction.values()) {
                CellPos neighbor = pos.neighbor(direction);
                PhaseCell other = cellOrNull(neighbor);
                if (other == null || !other.solventId().equals(self.solventId())) {
                    continue;
                }
                // 两个都在 active 时只让排序在前的一格发起，避免同一对每拍交换两次。
                if (active.contains(neighbor) && FluidWorld.POS_ORDER.compare(pos, neighbor) > 0) {
                    continue;
                }
                FluidCell first = self.liquid();
                FluidCell second = other.liquid();
                if (first.amount() == 0 || second.amount() == 0) {
                    continue;
                }
                if (SolutionMixer.maxConcentrationDifference(first, second)
                        <= SolutionMixer.CONCENTRATION_DELTA_THRESHOLD) {
                    continue;
                }
                SolutionMixer.Exchange exchange = SolutionMixer.exchange(first, second, k);
                if (exchange.volume() <= 0) {
                    continue;
                }
                world.setLiquid(pos, exchange.first());
                world.setLiquid(neighbor, exchange.second());
                exchanges++;
                exchangesThisTick++;
                changed = true;
                self = exchange.first() == null ? self : world.requireCell(pos);
                pending.add(pos);
                pending.add(neighbor);
            }
            if (changed || needsMixing(pos)) {
                active.add(pos);
            } else {
                active.remove(pos);
            }
        }
        return exchangesThisTick;
    }

    private void promotePending() {
        if (pending.isEmpty()) {
            return;
        }
        for (CellPos pos : pending) {
            if (needsMixing(pos)) {
                active.add(pos);
            } else {
                active.remove(pos);
            }
        }
        pending.clear();
    }

    private PhaseCell cellOrNull(CellPos pos) {
        return world.cell(pos).orElse(null);
    }

    /** pos 是否有同溶剂邻格满足 active 条件（浓度差 > 0.001，或体积差 > 1080 且确有浓度差）。 */
    public boolean needsMixing(CellPos pos) {
        PhaseCell self = cellOrNull(pos);
        if (self == null || self.liquid().amount() == 0) {
            return false;
        }
        for (Direction direction : Direction.values()) {
            PhaseCell other = cellOrNull(pos.neighbor(direction));
            if (other == null || !other.solventId().equals(self.solventId())) {
                continue;
            }
            if (other.liquid().amount() == 0) {
                continue;
            }
            double concDiff = SolutionMixer.maxConcentrationDifference(self.liquid(), other.liquid());
            long amountDiff = Math.abs(self.liquid().amount() - other.liquid().amount());
            if (concDiff > SolutionMixer.CONCENTRATION_DELTA_THRESHOLD
                    || (amountDiff > SolutionMixer.AMOUNT_DELTA_THRESHOLD && concDiff > 0.0D)) {
                // 取整后净流量为 0 时不算可混合，active 才能收敛为空。
                if (SolutionMixer.exchange(self.liquid(), other.liquid(), k).volume() > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isFar(CellPos pos) {
        double dx = pos.x() + 0.5D - playerX;
        double dy = pos.y() + 0.5D - playerY;
        double dz = pos.z() + 0.5D - playerZ;
        return dx * dx + dy * dy + dz * dz > FAR_DISTANCE_BLOCKS * FAR_DISTANCE_BLOCKS;
    }

    // ------------------------------------------------------------------ 查询

    public int activeCount() {
        return active.size();
    }

    public int pendingCount() {
        return pending.size();
    }

    public Set<CellPos> activeCells() {
        return Collections.unmodifiableSet(new TreeSet<>(active));
    }

    public long exchanges() {
        return exchanges;
    }

    /** 累计实际处理的 active 格数（受 tickBudget 限制）。 */
    public long processedCells() {
        return processedCells;
    }

    public void clear() {
        active.clear();
        pending.clear();
    }
}