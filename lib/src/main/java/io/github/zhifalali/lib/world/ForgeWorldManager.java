package io.github.zhifalali.lib.world;

import com.mojang.logging.LogUtils;
import io.github.zhifalali.lib.Config;
import io.github.zhifalali.lib.ModFluids;
import io.github.zhifalali.lib.data.DataLoader;
import io.github.zhifalali.lib.block.FluidCellBlock;
import io.github.zhifalali.lib.block.FluidCellBlockEntity;
import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.solid.MaterialTable;
import io.github.zhifalali.lib.solid.SolidComposition;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Forge 世界接线：按维度维护 {@link ForgeWorldRuntime}，服务端每 tick 推进流体扩散与固体沉降，
 * 把运行时格子同步到 {@link FluidCellBlockEntity}，关服/开服用 {@link FluidWorldData} 存档。
 * <p>自动 tick 只在运行时涉及的所有区块都已加载时才执行，避免为了模拟去强行加载未加载区块；
 * 世界方块屏障由当前 {@link ServerLevel} 的 {@code isSolidRender} 查询提供。</p>
 */
public final class ForgeWorldManager {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<ResourceKey<Level>, ForgeWorldRuntime> RUNTIMES = new LinkedHashMap<>();

    private ForgeWorldManager() {
    }

    public static ForgeWorldRuntime runtime(ServerLevel level) {
        return RUNTIMES.computeIfAbsent(level.dimension(), key -> {
            UnitScale scale = UnitScale.ofBase(Config.UNIT_BASE_SIDE.get(), Config.UNIT_SCALE.get());
            SolidView barriers = (x, y, z) -> {
                BlockPos pos = new BlockPos(x, y, z);
                BlockState state = level.getBlockState(pos);
                return state.isSolidRender(level, pos);
            };
            MaterialTable materials = MaterialTable.withOverrides(DataLoader.get().materialTemplates());
            return new ForgeWorldRuntime(scale, Config.TICK_BUDGET.get(), barriers, materials);
        });
    }

    public static ForgeWorldRuntime runtimeIfPresent(ServerLevel level) {
        return RUNTIMES.get(level.dimension());
    }

    /** 在某格放置不可见流体格方块；已占用且不是流体格方块时拒绝。 */
    public static void ensureCellBlock(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof FluidCellBlock) {
            if (!(level.getBlockEntity(pos) instanceof FluidCellBlockEntity)) {
                level.setBlock(pos, ModFluids.FLUID_CELL_BLOCK.get().defaultBlockState(), 3);
            }
            return;
        }
        if (!state.isAir()) {
            throw new IllegalArgumentException("position occupied by " + state.getBlock() + " at "
                    + pos.toShortString());
        }
        level.setBlock(pos, ModFluids.FLUID_CELL_BLOCK.get().defaultBlockState(), 3);
        if (!(level.getBlockEntity(pos) instanceof FluidCellBlockEntity)) {
            throw new IllegalStateException("fluid cell block entity was not created at " + pos.toShortString());
        }
    }

    /** 命令/世界写入入口：创建运行时格子与方块实体，并写初始量/浓度/温度。 */
    public static void placeFluidCell(ServerLevel level, BlockPos pos, long amountU,
                                      double concentration, double temperatureK, String solventId) {
        ForgeWorldRuntime rt = runtime(level);
        CellPos cellPos = new CellPos(pos.getX(), pos.getY(), pos.getZ());
        ensureCellBlock(level, pos);
        String solvent = solventId == null || solventId.isBlank() ? "water" : solventId;
        rt.setFluid(cellPos, amountU, concentration, solvent);
        if (level.getBlockEntity(pos) instanceof FluidCellBlockEntity be) {
            be.setCell(amountU, Math.max(0.0, Math.min(1.0, concentration)), temperatureK, solvent);
        }
        syncCell(level, rt, cellPos);
    }

    /** 把单个运行时格子的液相、浓度和固体状态写回方块实体（温度保留 BE 当前值）。 */
    public static void syncCell(ServerLevel level, ForgeWorldRuntime rt, CellPos pos) {
        if (!level.hasChunk(pos.x() >> 4, pos.z() >> 4)) {
            return;
        }
        BlockPos blockPos = new BlockPos(pos.x(), pos.y(), pos.z());
        FluidCellBlockEntity be;
        if (level.getBlockEntity(blockPos) instanceof FluidCellBlockEntity existing) {
            be = existing;
        } else {
            BlockState state = level.getBlockState(blockPos);
            if (!state.isAir()) {
                return;
            }
            level.setBlock(blockPos, ModFluids.FLUID_CELL_BLOCK.get().defaultBlockState(), 3);
            if (!(level.getBlockEntity(blockPos) instanceof FluidCellBlockEntity created)) {
                return;
            }
            be = created;
        }

        FluidCell liquid = rt.fluids().hasCell(pos) ? rt.fluids().liquid(pos) : FluidCell.empty();
        String solvent = rt.fluids().hasCell(pos) ? rt.fluids().requireCell(pos).solventId() : "water";
        long amount = liquid.amount();
        double concentration = amount <= 0L ? 0.0 : liquid.soluteTotal() / (double) amount;
        long freeSolidU = 0L;
        String freeSolidId = "";
        boolean fixedSolid = false;
        if (rt.solids().hasSolid(pos)) {
            SolidComposition free = rt.solids().freeSolid(pos);
            freeSolidU = free.total();
            if (!free.amounts().isEmpty()) {
                freeSolidId = free.amounts().keySet().iterator().next();
            }
            fixedSolid = rt.solids().fixedSolid(pos).isPresent();
        }

        boolean fluidChanged = be.amountU() != amount
                || Math.abs(be.concentration() - concentration) > 1.0E-9
                || !be.solventId().equals(solvent);
        if (fluidChanged) {
            be.setCell(amount, concentration, be.temperatureK(), solvent);
        }
        if (be.freeSolidU() != freeSolidU || !be.freeSolidId().equals(freeSolidId)
                || be.hasFixedSolid() != fixedSolid) {
            be.setSolid(freeSolidU, freeSolidId, fixedSolid);
        }
        long moistureU = rt.solids().absorbed(pos).moisture();
        if (be.moistureU() != moistureU) {
            be.setMoisture(moistureU);
        }
    }

    public static void syncAll(ServerLevel level, ForgeWorldRuntime rt) {
        for (CellPos pos : rt.fluids().positions()) {
            syncCell(level, rt, pos);
        }
        for (CellPos pos : rt.solids().solidPositions()) {
            syncCell(level, rt, pos);
        }
    }

    private static boolean allChunksLoaded(ServerLevel level, ForgeWorldRuntime rt) {
        for (CellPos pos : rt.fluids().positions()) {
            if (!level.hasChunk(pos.x() >> 4, pos.z() >> 4)) {
                return false;
            }
        }
        for (CellPos pos : rt.solids().solidPositions()) {
            if (!level.hasChunk(pos.x() >> 4, pos.z() >> 4)) {
                return false;
            }
        }
        return true;
    }

    /** 供命令手动推进 n tick（gameTick 递增，保证偶数拍/10 tick 齐平节奏与自动 tick 一致）。 */
    public static long step(ServerLevel level, long ticks) {
        ForgeWorldRuntime rt = runtime(level);
        long gameTime = level.getGameTime();
        for (long i = 0; i < ticks; i++) {
            gameTime++;
            rt.tick(gameTime);
        }
        syncAll(level, rt);
        return gameTime;
    }

    public static void onServerStarted(ServerStartedEvent event) {
        for (ServerLevel level : event.getServer().getAllLevels()) {
            FluidWorldData data = FluidWorldData.get(level);
            String key = dimensionKey(level);
            CompoundTag dimTag = data.dimensions().getCompound(key);
            if (!dimTag.contains("chunks", Tag.TAG_LIST)) {
                continue;
            }
            ForgeWorldRuntime rt = runtime(level);
            int restored = rt.loadAll(dimTag);
            LOGGER.info("[zhifalali][world] restored {} chunk snapshot(s) for {}", restored, key);
        }
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        for (ServerLevel level : event.getServer().getAllLevels()) {
            ForgeWorldRuntime rt = RUNTIMES.get(level.dimension());
            if (rt == null) {
                continue;
            }
            FluidWorldData data = FluidWorldData.get(level);
            data.dimensions().put(dimensionKey(level), rt.snapshotAll());
            data.setDirty(true);
        }
        RUNTIMES.clear();
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        for (ServerLevel level : event.getServer().getAllLevels()) {
            ForgeWorldRuntime rt = RUNTIMES.get(level.dimension());
            if (rt == null) {
                continue;
            }
            if (rt.fluids().cellCount() == 0 && rt.solids().solidPositions().isEmpty()) {
                continue;
            }
            if (!allChunksLoaded(level, rt)) {
                continue;
            }
            rt.tick(level.getGameTime());
            syncAll(level, rt);
        }
    }

    private static String dimensionKey(ServerLevel level) {
        return level.dimension().location().toString();
    }
}
