package io.github.zhifalali.lib.world;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.FluidCell;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

/**
 * R1 验收「1000 活跃格 tick &lt; 2 ms」的共享测量口径（JUnit 与 M4 selftest 共用）。
 *
 * <p>先用 {@value #DEFAULT_WARMUP_WORLDS} 个同形 40×25 棋盘世界各跑完整 20 tick 作预热
 * （触发 JIT 编译、让堆稳定），再对 {@value #DEFAULT_MEASURED_WORLDS} 个新世界各跑完整
 * 20 tick（含第 10、20 tick 的区域齐平，不剔除任何一拍），把全部被测量世界的耗时合计后
 * 除以总 tick 数（{@value #DEFAULT_MEASURED_WORLDS}×{@value #TICKS}）得到平均 ms/tick。</p>
 *
 * <p>默认用 {@link ThreadMXBean#getCurrentThreadCpuTime()} 计当前线程的 CPU 时间：它只算
 * 引擎在本线程的真实工作量，剔除 OS 抢占调度（共享/低配机器上墙钟会被无关进程放大数十倍）
 * 与并发 GC/JIT 线程的干扰；合计多个世界也平滑了 Windows 线程 CPU 计时约 15.6 ms 的量化
 * 粒度。当前 JVM 不支持线程 CPU 计时时退回 {@link System#nanoTime()} 墙钟。</p>
 */
public final class FluidWorldBench {
    public static final int SIDE_X = 40;
    public static final int SIDE_Z = 25;
    public static final int TICKS = 20;
    public static final int TICK_BUDGET = 2048;
    public static final int DEFAULT_WARMUP_WORLDS = 6;
    public static final int DEFAULT_MEASURED_WORLDS = 12;

    private FluidWorldBench() {
    }

    /** 一次测量的结果；{@code avgMsPerTick} 是验收口径（CPU 时间，或不可用时的墙钟）。 */
    public record Result(int activeCells, double avgMsPerTick, double wallAvgMsPerTick, double[] perWorldAvgMs,
                         long totalVolume, long expectedVolume, int activeCellsAfter, boolean cpuTimed) {
    }

    /** 构造 40×25（恰好 1000 格）棋盘：偶格空、奇格满水。 */
    public static FluidWorld buildWorld(UnitScale scale, int tickBudget) {
        long cap = scale.cellCapacity();
        FluidWorld world = new FluidWorld(scale, tickBudget);
        for (int x = 0; x < SIDE_X; x++) {
            for (int z = 0; z < SIDE_Z; z++) {
                CellPos p = new CellPos(x, 0, z);
                world.newCell(p, "water");
                world.setLiquid(p, FluidCell.pure(((x + z) % 2 == 0) ? 0 : cap));
            }
        }
        return world;
    }

    public static Result measureSteadyTick() {
        return measureSteadyTick(DEFAULT_WARMUP_WORLDS, DEFAULT_MEASURED_WORLDS);
    }

    public static Result measureSteadyTick(int warmupWorlds, int measuredWorlds) {
        if (measuredWorlds < 1) {
            throw new IllegalArgumentException("measuredWorlds must be >= 1");
        }
        UnitScale scale = UnitScale.DEFAULT;
        long cap = scale.cellCapacity();
        ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        boolean cpuTimed = threads.isCurrentThreadCpuTimeSupported();
        if (cpuTimed && !threads.isThreadCpuTimeEnabled()) {
            try {
                threads.setThreadCpuTimeEnabled(true);
            } catch (UnsupportedOperationException | SecurityException e) {
                cpuTimed = false;
            }
        }
        for (int w = 0; w < warmupWorlds; w++) {
            FluidWorld warmup = buildWorld(scale, TICK_BUDGET);
            for (long tick = 1; tick <= TICKS; tick++) {
                warmup.tick(tick);
            }
        }
        double[] perWorld = new double[measuredWorlds];
        double totalMs = 0.0;
        double totalWallMs = 0.0;
        int activeCells = 0;
        FluidWorld last = null;
        for (int w = 0; w < measuredWorlds; w++) {
            FluidWorld world = buildWorld(scale, TICK_BUDGET);
            if (w == 0) {
                activeCells = world.levelActiveCount();
            }
            long wallStart = System.nanoTime();
            long cpuStart = cpuTimed ? threads.getCurrentThreadCpuTime() : -1L;
            for (long tick = 1; tick <= TICKS; tick++) {
                world.tick(tick);
            }
            long cpuEnd = cpuTimed ? threads.getCurrentThreadCpuTime() : -1L;
            long wallEnd = System.nanoTime();
            double worldMs;
            if (cpuTimed && cpuStart >= 0 && cpuEnd >= cpuStart) {
                worldMs = (cpuEnd - cpuStart) / 1e6;
            } else {
                worldMs = (wallEnd - wallStart) / 1e6;
            }
            perWorld[w] = worldMs / TICKS;
            totalMs += worldMs;
            totalWallMs += (wallEnd - wallStart) / 1e6;
            last = world;
        }
        long total = 0;
        for (CellPos p : last.positions()) {
            total += last.liquid(p).amount();
        }
        long expected = 1000L * cap / 2;
        int ticks = measuredWorlds * TICKS;
        return new Result(activeCells, totalMs / ticks, totalWallMs / ticks, perWorld,
                total, expected, last.levelActiveCount(), cpuTimed);
    }
}
