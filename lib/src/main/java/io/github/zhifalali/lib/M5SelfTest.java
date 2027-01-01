package io.github.zhifalali.lib;

import com.mojang.logging.LogUtils;
import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.sim.FluidDelta;
import io.github.zhifalali.lib.solution.EnergyLedger;
import io.github.zhifalali.lib.solution.PollutionStore;
import io.github.zhifalali.lib.solution.SolutionField;
import io.github.zhifalali.lib.solution.SolutionMixer;
import io.github.zhifalali.lib.solution.WaterCell;
import io.github.zhifalali.lib.solution.WaterThermodynamics;
import io.github.zhifalali.lib.world.ChunkKey;
import io.github.zhifalali.lib.world.FluidWorld;
import net.minecraft.nbt.CompoundTag;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** M5 无人值守自检：R3（盐交换/往返守恒）+ R4（原版水污染）+ R4.1（水热力学）+ R4.2（能量账本）。 */
public final class M5SelfTest {

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final int[] TESTED_BASES = {20, 60};

    private M5SelfTest() {
    }

    public static boolean run() {
        List<String> failures = new ArrayList<>();
        int[] checks = {0};
        long start = System.nanoTime();

        for (int base : TESTED_BASES) {
            UnitScale scale = UnitScale.ofBase(base, 1);
            String suffix = "[B=" + base + "]";

            check("R3-brine-roundtrip" + suffix, failures, checks, () -> {
                long cap = scale.cellCapacity();
                long initialSalt = cap / 10;
                FluidWorld world = new FluidWorld(scale, 2048);
                CellPos pos = new CellPos(0, 0, 0);
                world.newCell(pos, "water");
                FluidCell brine = FluidCell.of(cap, Map.of("salt", initialSalt));
                world.setLiquid(pos, brine);
                boolean ok = true;
                double maxError = 0.0D;
                for (int i = 0; i < 100; i++) {
                    FluidDelta extracted = world.extract(pos, cap / 2);
                    FluidCell remaining = world.liquid(pos);
                    double before = (double) initialSalt / (double) cap;
                    double after = SolutionMixer.concentration(remaining, "salt");
                    maxError = Math.max(maxError, Math.abs(after - before) / before);
                    long injected = world.inject(pos, "water", extracted);
                    ok &= extracted.amount() == cap / 2;
                    ok &= injected == extracted.amount();
                    ok &= world.totalSolute("salt") == initialSalt;
                    ok &= world.totalVolume() == cap;
                    ok &= world.liquid(pos).equals(brine);
                }
                LOGGER.info("[zhifalali][M5] R3 roundtrip {}: cap={}u salt={} maxConcentrationError={} (>100 cycles) salt={} total={}",
                        suffix, cap, initialSalt, maxError, world.totalSolute("salt"), world.totalVolume());
                return ok && maxError < 0.02D;
            });

            check("R3-mix-and-convergence" + suffix, failures, checks, () -> {
                long cap = scale.cellCapacity();
                FluidWorld world = new FluidWorld(scale, 2048);
                SolutionField field = new SolutionField(world);
                CellPos a = new CellPos(0, 0, 0);
                CellPos b = new CellPos(1, 0, 0);
                world.newCell(a, "water");
                world.newCell(b, "water");
                long initialSalt = cap / 10;
                field.setLiquid(a, FluidCell.of(cap, Map.of("salt", initialSalt)));
                field.setLiquid(b, FluidCell.pure(cap));
                long beforeGap = Math.abs(world.liquid(a).solute("salt") - world.liquid(b).solute("salt"));
                boolean ok = field.tick(3) == 0 && field.activeCount() == 2;
                long exchanged = field.tick(10);
                long afterGap = Math.abs(world.liquid(a).solute("salt") - world.liquid(b).solute("salt"));
                ok &= exchanged == 1;
                ok &= afterGap < beforeGap;
                ok &= world.totalSolute("salt") == initialSalt;
                ok &= world.totalVolume() == 2 * cap;
                for (int i = 2; i <= 500; i++) {
                    field.tick(i * 10L);
                }
                ok &= field.activeCount() == 0;
                ok &= world.totalSolute("salt") == initialSalt;
                long residual = Math.abs(world.liquid(a).solute("salt") - world.liquid(b).solute("salt"));
                LOGGER.info("[zhifalali][M5] R3 mix {}: cap={} gap {}->{} residual={} exchanges={} active={}",
                        suffix, cap, beforeGap, afterGap, residual, field.exchanges(), field.activeCount());
                return ok && residual < 20L;
            });

            check("R4-ocean-pollution-roundtrip" + suffix, failures, checks, () -> {
                long cap = scale.cellCapacity();
                PollutionStore store = new PollutionStore(scale);
                ChunkKey key = new ChunkKey(0, 0);
                store.addPollution(key, "salt", cap * 0.1D);
                long mb1000 = scale.mbToU(1000);
                double removed = store.drain(key, "salt", mb1000, "ocean", 0.15D);
                double afterDrain = store.concentration(key, "salt", "ocean", 0.15D);
                store.addPollution(key, "salt", removed);
                double restored = store.concentration(key, "salt", "ocean", 0.15D);
                CompoundTag tag = store.unloadChunk(key);
                PollutionStore loaded = new PollutionStore(scale);
                loaded.loadChunk(key, tag);
                double reloaded = loaded.pollutionU(key, "salt");
                LOGGER.info("[zhifalali][M5] R4 pollution {}: cap={}u 1000mB={}u removed={} c_afterDrain={} c_restored={} reloaded={}",
                        suffix, cap, mb1000, removed, afterDrain, restored, reloaded);
                return mb1000 == cap
                        && Math.abs(removed - cap * 0.1D) < 1.0E-6
                        && Math.abs(afterDrain - PollutionStore.OCEAN_C0) < 1.0E-9
                        && Math.abs(restored - 0.1D) < 1.0E-9
                        && Math.abs(reloaded - cap * 0.1D) < 1.0E-6;
            });

            check("R4.1-water-heat-and-vaporization" + suffix, failures, checks, () -> {
                long cap = scale.cellCapacity();
                double sensible = WaterThermodynamics.sensibleHeatJ(cap, 293.15D, 373.15D, scale);
                double vapor = WaterThermodynamics.vaporizationJ(cap, scale);
                WaterCell cell = WaterCell.liquid(cap, 293.15D);
                cell.applyHeat(sensible, scale);
                boolean atBoil = Math.abs(cell.temperatureK() - WaterThermodynamics.BOILING_POINT_K) < 1.0E-6;
                WaterCell.HeatResult result = cell.applyHeat(vapor, scale);
                boolean ok = atBoil
                        && cell.liquidUnits() == 0
                        && cell.gasUnits() == cap
                        && result.vaporizedUnits() == cap
                        && WaterThermodynamics.maxVaporizationUnitsPerTick(cap) == cap / 10
                        && Math.abs(sensible - 334.0E6D) / 334.0E6D < 0.05D
                        && Math.abs(vapor - 2.26E9D) / 2.26E9D < 0.05D
                        && Math.abs(WaterThermodynamics.vaporizationJ(1, scale)
                                - scale.waterVaporizationKjPerU() * 1000.0D) < 1.0E-6;
                LOGGER.info("[zhifalali][M5] R4.1 water {}: cap={}u sensible20to100={}J vapor={}J 1uVap={}J/s 10%/tick={}u phase={}",
                        suffix, cap, sensible, vapor, scale.waterVaporizationKjPerU() * 1000.0D,
                        WaterThermodynamics.maxVaporizationUnitsPerTick(cap), result.phase());
                return ok;
            });
        }

        check("R4.2-energy-ledger", failures, checks, () -> {
            EnergyLedger ledger = new EnergyLedger();
            ledger.recordSource(1000.0D);
            ledger.storeLatent(600.0D);
            double work = ledger.divideLatentToWork();
            ledger.recordHeat(400.0D);
            boolean ok = Math.abs(work - 210.0D) < 1.0E-9
                    && Math.abs(ledger.latentStoredJ() - 390.0D) < 1.0E-9
                    && Math.abs(ledger.balanceError()) < 1.0E-12
                    && !ledger.audit();
            EnergyLedger bad = new EnergyLedger();
            bad.recordSource(1000.0D);
            bad.recordHeat(940.0D);
            boolean degraded = bad.audit();
            ok &= degraded && !bad.terrainDamageAllowed() && bad.steamCloudAllowed();
            LOGGER.info("[zhifalali][M5] R4.2 ledger: work={} storedLatent={} error={} audit={} degraded={}",
                    work, ledger.latentStoredJ(), ledger.balanceError(), ledger.audit(), degraded);
            return ok;
        });

        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        for (String failure : failures) {
            LOGGER.error("[zhifalali][M5] FAIL {}", failure);
        }
        LOGGER.info("[zhifalali][M5] selftest {} ({} checks, {} failures, {} ms)",
                failures.isEmpty() ? "PASS" : "FAIL", checks[0], failures.size(), elapsedMs);
        return failures.isEmpty();
    }

    private static void check(String name, List<String> failures, int[] checks, BooleanSupplier body) {
        checks[0]++;
        try {
            if (!body.getAsBoolean()) {
                failures.add(name);
            }
        } catch (Throwable t) {
            failures.add(name + " threw " + t);
            LOGGER.error("[zhifalali][M5] check {} threw", name, t);
        }
    }
}