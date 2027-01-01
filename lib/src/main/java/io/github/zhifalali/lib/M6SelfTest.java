package io.github.zhifalali.lib;

import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.solid.FixedSolid;
import io.github.zhifalali.lib.solid.LiquidAttributes;
import io.github.zhifalali.lib.solid.MaterialTable;
import io.github.zhifalali.lib.solid.MaterialTemplate;
import io.github.zhifalali.lib.solid.MaterialTemplateJson;
import io.github.zhifalali.lib.solid.ScoopResult;
import io.github.zhifalali.lib.solid.SolidComposition;
import io.github.zhifalali.lib.solid.SolidWorld;
import io.github.zhifalali.lib.solid.ToolKind;
import io.github.zhifalali.lib.world.ChunkKey;
import io.github.zhifalali.lib.world.FluidWorld;
import io.github.zhifalali.lib.world.SolidView;
import net.minecraft.nbt.CompoundTag;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** M6 §20 无人值守自检：软硬/模板/吸湿账本/扩散蒸发/流化可逆/铲土/碎屑合并/区块持久化。 */
public final class M6SelfTest {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final UnitScale SCALE = UnitScale.ofBase(20, 1);
    private static final long CAP = SCALE.cellCapacity();
    private static final SolidView FLOOR = (x, y, z) -> y <= 0;

    private M6SelfTest() {
    }

    private static SolidWorld newWorld() {
        FluidWorld fluids = new FluidWorld(SCALE, 2048, FLOOR);
        return new SolidWorld(SCALE, fluids, FLOOR);
    }

    public static boolean run() {
        List<String> failures = new ArrayList<>();
        int[] checks = {0};
        long start = System.nanoTime();

        check("templates-and-hardness", failures, checks, () -> {
            MaterialTable table = MaterialTable.defaults();
            MaterialTemplate dirt = table.template("dirt");
            MaterialTemplate stone = table.template("stone");
            boolean ok = dirt.isSoft() && dirt.capacity() == 0.30D && dirt.init() == 0.02D
                    && dirt.isFluidizable() && "mud".equals(dirt.product()) && dirt.fineFraction() == 0.70D;
            ok &= !stone.isSoft() && stone.capacity() == 0.0D && !stone.isFluidizable();
            MaterialTemplate parsed = MaterialTemplateJson.read("clay", JsonParser.parseString(
                    "{\"hardness_class\":\"soft\",\"capacity\":0.4,\"init\":0.05,\"diffuse\":0.01,"
                            + "\"diffuse_interval\":5,\"downward\":true,\"evap\":0.002,\"evap_interval\":10,"
                            + "\"merge_tolerance\":0.03,\"fluidize\":{\"threshold\":0.3,\"product\":\"clay_slurry\",\"fine_fraction\":0.9}}")
                    .getAsJsonObject());
            ok &= parsed.isSoft() && parsed.capacity() == 0.40D && parsed.init() == 0.05D
                    && parsed.diffuseInterval() == 5 && "clay_slurry".equals(parsed.product());
            MaterialTable overridden = MaterialTable.withOverrides(Map.of("dirt",
                    new MaterialTemplate("dirt", io.github.zhifalali.lib.solid.HardnessClass.SOFT, 0.5D, 0.05D,
                            0.01D, 4, true, 0.0D, 20, 0.1D, 0.0D, "", 0.0D)));
            ok &= overridden.template("dirt").capacity() == 0.5D && overridden.template("clay").capacity() == 0.40D;
            LOGGER.info("[zhifalali][M6] templates dirtSoft={} cap={} stoneHard={} clayFromJson={} cap={}",
                    dirt.isSoft(), dirt.capacity(), !stone.isSoft(), parsed.id(), parsed.capacity());
            return ok;
        });

        check("absorb-ledger-and-overflow", failures, checks, () -> {
            SolidWorld w = newWorld();
            CellPos pos = new CellPos(2, 5, 2);
            long dry = CAP / 2;
            w.setFreeSolid(pos, SolidComposition.of("dirt", dry));
            long init = w.absorbed(pos).moisture();
            long capacity = w.moistureCapacity(pos);
            long rem1 = w.absorb(pos, LiquidAttributes.MOISTURE, capacity - init);
            long rem2 = w.absorb(pos, LiquidAttributes.MOISTURE, 100L);
            long free = w.fluids().liquid(pos).amount();
            long solid = w.totalSolid(pos);
            boolean ok = init == 80L && capacity == 1200L && rem1 == 0L && rem2 == 0L
                    && w.absorbed(pos).moisture() == capacity && free == 100L
                    && free + solid + w.absorbed(pos).total() == dry + init + 100L;
            CellPos hard = new CellPos(4, 5, 4);
            w.setFreeSolid(hard, SolidComposition.of("stone", dry));
            long rejected = w.absorb(hard, LiquidAttributes.MOISTURE, 100L);
            ok &= rejected == 100L && w.absorbed(hard).isEmpty();
            LOGGER.info("[zhifalali][M6] absorb dry={} init={} capacity={} moisture={} overflowLiquid={} hardRejected={}",
                    dry, init, capacity, w.absorbed(pos).moisture(), free, rejected);
            return ok;
        });

        check("squeeze-evaporate-and-cell-absorption", failures, checks, () -> {
            SolidWorld w = newWorld();
            CellPos pos = new CellPos(2, 5, 2);
            long dry = CAP / 2;
            w.setFreeSolid(pos, SolidComposition.of("clay", dry));
            long init = w.absorbed(pos).moisture();
            long extra = w.absorb(pos, LiquidAttributes.MOISTURE, 800L);
            long squeezed = w.squeeze(pos, 200L);
            long evaporated = w.evaporate(pos, 60L);
            long liquid = w.fluids().liquid(pos).amount();
            boolean ok = extra == 0L && squeezed == 200L && evaporated == 60L && liquid == 200L
                    && w.absorbedAmount(pos, LiquidAttributes.MOISTURE) == init + 800L - 260L
                    && dry + w.absorbed(pos).total() + liquid + w.moistureEvaporated() == dry + init + 800L;
            CellPos sandPos = new CellPos(8, 5, 8);
            w.setFreeSolid(sandPos, SolidComposition.of("sand", dry));
            w.fluids().setLiquid(sandPos, FluidCell.pure(1000L));
            long taken = w.absorbFromCell(sandPos, 700L);
            ok &= taken == 700L && w.fluids().liquid(sandPos).amount() == 300L
                    && w.absorbedAmount(sandPos, LiquidAttributes.MOISTURE) == 700L;
            LOGGER.info("[zhifalali][M6] squeeze={} evaporate={} liquid={} cellAbsorb={} sandLiquid={}",
                    squeezed, evaporated, liquid, taken, w.fluids().liquid(sandPos).amount());
            return ok;
        });

        check("template-diffusion-and-evaporation", failures, checks, () -> {
            SolidWorld w = newWorld();
            CellPos donor = new CellPos(2, 10, 2);
            CellPos below = new CellPos(2, 9, 2);
            w.setFreeSolid(donor, SolidComposition.of("dirt", CAP / 2));
            w.setFreeSolid(below, SolidComposition.of("dirt", CAP / 2));
            long rem = w.absorb(donor, LiquidAttributes.MOISTURE, 1120L);
            long moved = w.diffuseMoistureOnce();
            boolean ok = rem == 0L && moved == 80L && w.absorbed(donor).moisture() == 1120L
                    && w.absorbed(below).moisture() == 160L && w.moistureMoved() == 80L;
            SolidWorld e = newWorld();
            CellPos lone = new CellPos(2, 5, 2);
            e.setFreeSolid(lone, SolidComposition.of("dirt", CAP / 2));
            long ev = e.evaporateMoistureOnce();
            ok &= ev == 20L && e.absorbed(lone).moisture() == 60L;
            CellPos sandPos = new CellPos(8, 5, 8);
            e.setFreeSolid(sandPos, SolidComposition.of("sand", CAP / 2));
            e.fluids().setLiquid(sandPos, FluidCell.pure(1000L));
            long dryOut = e.evaporateFree(sandPos, 400L);
            ok &= dryOut == 400L && e.fluids().liquid(sandPos).amount() == 600L;
            LOGGER.info("[zhifalali][M6] diffuseMoved={} donorMoisture={} belowMoisture={} evap={} freeDry={}",
                    moved, w.absorbed(donor).moisture(), w.absorbed(below).moisture(), ev, dryOut);
            return ok;
        });

        check("fluidize-and-reversible-solidify", failures, checks, () -> {
            SolidWorld w = newWorld();
            CellPos pos = new CellPos(2, 5, 2);
            long dry = CAP / 2;
            w.setFreeSolid(pos, SolidComposition.of("dirt", dry));
            long absorbed = w.absorb(pos, LiquidAttributes.MOISTURE, 1000L);
            long fine = w.fluidize(pos);
            FluidCell liquid = w.fluids().liquid(pos);
            String solvent = w.fluids().requireCell(pos).solventId();
            long ledgerAfter = w.totalSolid(pos) + liquid.amount();
            boolean ok = absorbed == 0L && fine == 2800L && w.totalSolid(pos) == 1200L
                    && liquid.amount() == 3880L && liquid.solute("fine:dirt") == 2800L
                    && "mud".equals(solvent) && ledgerAfter == dry + 80L + 1000L;
            long blocked = w.solidify(pos);
            long dryOut = w.evaporateFree(pos, 500L);
            long back = w.solidify(pos);
            ok &= blocked == 0L && dryOut == 500L && back == 2800L
                    && w.totalSolid(pos) == dry && w.fluids().liquid(pos).amount() == 0L
                    && w.absorbed(pos).moisture() == 580L
                    && w.totalSolid(pos) + w.absorbed(pos).total() + w.fluids().liquid(pos).amount()
                    + w.moistureEvaporated() == dry + 80L + 1000L;
            LOGGER.info("[zhifalali][M6] fluidize fine={} solvent={} solidLeft={} liquid={} -> drySolvent={} solidifyBack={} solid={} moisture={}",
                    fine, solvent, 1200L, 3880L, dryOut, back, w.totalSolid(pos), w.absorbed(pos).moisture());
            return ok;
        });

        check("scoop-shovel-and-pickaxe", failures, checks, () -> {
            SolidWorld w = newWorld();
            CellPos pos = new CellPos(2, 5, 2);
            w.setFixedSolid(pos, FixedSolid.full(SCALE, SolidComposition.of("dirt", CAP), "fixed", 300.0D));
            ScoopResult shovel = w.scoop(pos, ToolKind.SHOVEL, 0L);
            ScoopResult pick = w.scoop(pos, ToolKind.PICKAXE, 0L);
            boolean ok = shovel.total() == 400L && shovel.fromFixed() == 400L && shovel.moistureU() == 8L
                    && pick.total() == 100L && pick.fromFixed() == 100L
                    && w.fixedSolid(pos).isPresent() && w.fixedSolid(pos).get().voxelCount() == 7500
                    && w.absorbedAmount(pos, LiquidAttributes.MOISTURE) == 150L;
            CellPos stonePos = new CellPos(4, 5, 4);
            w.setFixedSolid(stonePos, FixedSolid.full(SCALE, SolidComposition.of("stone", CAP), "fixed", 300.0D));
            ok &= w.scoop(stonePos, ToolKind.SHOVEL, 0L).total() == 0L;
            LOGGER.info("[zhifalali][M6] scoop shovel={} pick={} fixedLeft={} moistureLeft={}",
                    shovel.total(), pick.total(), w.fixedSolid(pos).get().voxelCount(),
                    w.absorbedAmount(pos, LiquidAttributes.MOISTURE));
            return ok;
        });

        check("soft-crumb-merge", failures, checks, () -> {
            SolidWorld w = newWorld();
            CellPos dest = new CellPos(2, 5, 2);
            CellPos src = new CellPos(2, 6, 2);
            w.setFreeSolid(dest, SolidComposition.of("dirt", 1000L));
            w.setFreeSolid(src, SolidComposition.of("dirt", 1000L));
            long merged = w.mergeSoftOnce();
            boolean ok = merged == 1000L && w.freeSolid(dest).amountOf("dirt") == 2000L
                    && w.freeSolid(src).isEmpty() && w.absorbed(dest).moisture() == 40L
                    && w.mergeSoftOnce() == 0L;
            CellPos dest2 = new CellPos(6, 5, 6);
            CellPos src2 = new CellPos(6, 6, 6);
            w.setFreeSolid(dest2, SolidComposition.of("dirt", 1000L));
            w.setFreeSolid(src2, SolidComposition.of("clay", 1000L));
            ok &= w.mergeSoftOnce() == 0L && w.freeSolid(src2).amountOf("clay") == 1000L;
            LOGGER.info("[zhifalali][M6] merge={} dest={} src={} destMoisture={} differentMaterialMerged={}",
                    merged, w.freeSolid(dest).total(), w.freeSolid(src).total(),
                    w.absorbed(dest).moisture(), w.freeSolid(src2).total());
            return ok;
        });

        check("chunk-absorbed-roundtrip", failures, checks, () -> {
            SolidWorld w = newWorld();
            CellPos pos = new CellPos(2, 5, 2);
            w.setFreeSolid(pos, SolidComposition.of("dirt", CAP / 2));
            w.absorb(pos, LiquidAttributes.MOISTURE, 1000L);
            ChunkKey key = ChunkKey.of(pos);
            CompoundTag tag = w.unloadChunk(key);
            boolean ok = !w.hasSolid(pos);
            SolidWorld restored = newWorld();
            int loaded = restored.loadChunk(key, tag);
            ok &= loaded >= 1 && restored.hasSolid(pos) && restored.totalSolid(pos) == CAP / 2
                    && restored.absorbed(pos).moisture() == 1080L;
            LOGGER.info("[zhifalali][M6] chunkUnloadLoad cells={} solid={} moisture={}",
                    loaded, restored.totalSolid(pos), restored.absorbed(pos).moisture());
            return ok;
        });

        check("hard-materials-are-inert", failures, checks, () -> {
            SolidWorld w = newWorld();
            CellPos pos = new CellPos(2, 5, 2);
            w.setFreeSolid(pos, SolidComposition.of("stone", CAP / 2));
            boolean ok = w.absorb(pos, LiquidAttributes.MOISTURE, 100L) == 100L
                    && w.absorbed(pos).isEmpty() && w.fluidize(pos) == 0L
                    && w.absorbFromCell(pos, 100L) == 0L;
            LOGGER.info("[zhifalali][M6] hard stone soft={} absorbed={} fluidize={}",
                    w.hasSoftSolid(pos), w.absorbed(pos).total(), w.fluidize(pos));
            return ok;
        });

        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        LOGGER.info("[zhifalali][M6] selftest {} ({} checks, {} failures, {} ms)",
                failures.isEmpty() ? "PASS" : "FAIL", checks[0], failures.size(), elapsedMs);
        if (!failures.isEmpty()) {
            LOGGER.error("[zhifalali][M6] failed checks: {}", failures);
        }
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
            LOGGER.error("[zhifalali][M6] check {} threw", name, t);
        }
    }
}