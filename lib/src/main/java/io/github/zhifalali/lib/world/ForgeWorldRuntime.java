package io.github.zhifalali.lib.world;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.solid.MaterialTable;
import io.github.zhifalali.lib.solid.SolidWorld;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 单个 ServerLevel 的流体+固体纯 Java 运行时：包住一个 FluidWorld 与共享同一批格子的
 * SolidWorld，提供世界命令/方块实体同步所需的读写、tick 与整维快照。
 * <p>不直接依赖 Minecraft 方块类，方便在测试和 Forge 世界接线之间复用。</p>
 */
public final class ForgeWorldRuntime {

    private final UnitScale scale;
    private final FluidWorld fluids;
    private final SolidWorld solids;
    private final MaterialTable materials;

    public ForgeWorldRuntime(UnitScale scale, int tickBudget, SolidView barriers) {
        this(scale, tickBudget, barriers, MaterialTable.defaults());
    }

    public ForgeWorldRuntime(UnitScale scale, int tickBudget, SolidView barriers, MaterialTable materials) {
        this.scale = Objects.requireNonNull(scale, "scale");
        Objects.requireNonNull(barriers, "barriers");
        this.materials = Objects.requireNonNull(materials, "materials");
        this.fluids = new FluidWorld(scale, tickBudget, barriers);
        this.solids = new SolidWorld(scale, fluids, barriers, SolidWorld.DEFAULT_SETTLE_INTERVAL,
                java.util.Map.of("sand", 1600.0D, "wood_chips", 300.0D, "gravel", 1800.0D, "dirt", 1500.0D),
                java.util.Map.of("water", 1000.0D, "brine", 1100.0D, "crude_oil", 900.0D),
                materials);
    }

    public MaterialTable materials() {
        return materials;
    }

    public UnitScale scale() {
        return scale;
    }

    public FluidWorld fluids() {
        return fluids;
    }

    public SolidWorld solids() {
        return solids;
    }

    /** 每 tick 同时推进流体两拍/齐平与固体沉降。 */
    public void tick(long gameTick) {
        fluids.tick(gameTick);
        solids.tick(gameTick);
    }

    /** 命令写入单个流体格：容量内钳位浓度，溶质记在保留 id {@code solute} 下。 */
    public void setFluid(CellPos pos, long amountU, double concentration, String solventId) {
        Objects.requireNonNull(pos, "pos");
        long capacity = scale.cellCapacity();
        if (amountU < 0L || amountU > capacity) {
            throw new IllegalArgumentException("amount must be in 0.." + capacity + ", got " + amountU);
        }
        String solvent = solventId == null || solventId.isBlank() ? "water" : solventId;
        if (!fluids.hasCell(pos)) {
            fluids.newCell(pos, solvent);
        } else if (!fluids.requireCell(pos).solventId().equals(solvent)) {
            throw new IllegalArgumentException("cell solvent mismatch at " + pos + ": "
                    + fluids.requireCell(pos).solventId() + " != " + solvent);
        }
        double clamped = Math.max(0.0, Math.min(1.0, concentration));
        long solute = Math.min(amountU, Math.max(0L, Math.round(clamped * (double) amountU)));
        fluids.setLiquid(pos, solute > 0L
                ? FluidCell.of(amountU, Map.of("solute", solute))
                : FluidCell.pure(amountU));
    }

    public double concentration(CellPos pos) {
        if (!fluids.hasCell(pos)) {
            return 0.0;
        }
        FluidCell liquid = fluids.liquid(pos);
        return liquid.amount() <= 0L ? 0.0 : liquid.soluteTotal() / (double) liquid.amount();
    }

    /** 导出整维所有已加载格（按区块汇总），格式为 {@code {chunks:[{cx,cz,data:{fluids,solids}}]}}。 */
    public CompoundTag snapshotAll() {
        Set<ChunkKey> keys = new HashSet<>();
        for (CellPos pos : fluids.positions()) {
            keys.add(ChunkKey.of(pos));
        }
        for (CellPos pos : solids.solidPositions()) {
            keys.add(ChunkKey.of(pos));
        }
        ListTag chunks = new ListTag();
        for (ChunkKey key : keys) {
            CompoundTag entry = new CompoundTag();
            entry.putInt("cx", key.cx());
            entry.putInt("cz", key.cz());
            entry.put("data", solids.snapshotChunk(key));
            chunks.add(entry);
        }
        CompoundTag out = new CompoundTag();
        out.put("chunks", chunks);
        return out;
    }

    /** 从 {@link #snapshotAll()} 的格式恢复；返回恢复的区块数。 */
    public int loadAll(CompoundTag dimensionTag) {
        if (dimensionTag == null || !dimensionTag.contains("chunks", Tag.TAG_LIST)) {
            return 0;
        }
        ListTag chunks = dimensionTag.getList("chunks", Tag.TAG_COMPOUND);
        int restored = 0;
        for (int i = 0; i < chunks.size(); i++) {
            CompoundTag entry = chunks.getCompound(i);
            ChunkKey key = new ChunkKey(entry.getInt("cx"), entry.getInt("cz"));
            CompoundTag data = entry.getCompound("data");
            if (data.isEmpty()) {
                continue;
            }
            solids.loadChunk(key, data);
            restored++;
        }
        return restored;
    }
}
