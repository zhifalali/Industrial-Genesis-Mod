package io.github.zhifalali.lib.block;

import io.github.zhifalali.lib.ModFluids;
import io.github.zhifalali.lib.render.FluidAppearance;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** 单个流体格的状态：u 量、浓度 c、温度 T 与溶剂 id（由命令/引擎同步，存档可恢复）。 */
public class FluidCellBlockEntity extends BlockEntity {

    private long amountU;
    private double concentration;
    private double temperatureK = FluidAppearance.DEFAULT_TEMPERATURE_K;
    private String solventId = "water";
    private long freeSolidU;
    private String freeSolidId = "";
    private boolean fixedSolid;
    private long moistureU;

    public FluidCellBlockEntity(BlockPos pos, BlockState state) {
        super(ModFluids.FLUID_CELL_BE.get(), pos, state);
    }

    public long amountU() {
        return amountU;
    }

    public double concentration() {
        return concentration;
    }

    public double temperatureK() {
        return temperatureK;
    }

    public String solventId() {
        return solventId == null || solventId.isEmpty() ? "water" : solventId;
    }

    public long freeSolidU() {
        return freeSolidU;
    }

    public String freeSolidId() {
        return freeSolidId == null ? "" : freeSolidId;
    }

    public boolean hasFixedSolid() {
        return fixedSolid;
    }

    /** §20.3 固体吸收的 moisture u（与 amountU 自由液体分开显示/存档）。 */
    public long moistureU() {
        return moistureU;
    }

    public void setMoisture(long moistureU) {
        this.moistureU = Math.max(0L, moistureU);
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    public void setCell(long amountU, double concentration, double temperatureK, String solventId) {
        this.amountU = Math.max(0L, amountU);
        this.concentration = Math.max(0.0, Math.min(1.0, concentration));
        this.temperatureK = Math.max(1.0, temperatureK);
        this.solventId = solventId == null || solventId.isEmpty() ? "water" : solventId;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    /** 世界接线同步的固体调试摘要：游离固体 u / 首个物质 id / 是否存在固定态。 */
    public void setSolid(long freeSolidU, String freeSolidId, boolean fixedSolid) {
        this.freeSolidU = Math.max(0L, freeSolidU);
        this.freeSolidId = freeSolidId == null ? "" : freeSolidId;
        this.fixedSolid = fixedSolid;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putLong("amount_u", amountU);
        tag.putDouble("concentration", concentration);
        tag.putDouble("temperature_k", temperatureK);
        tag.putString("solvent", solventId());
        tag.putLong("solid_free_u", freeSolidU);
        tag.putString("solid_free_id", freeSolidId());
        tag.putBoolean("solid_fixed", fixedSolid);
        tag.putLong("moisture_u", moistureU);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        if (tag.contains("amount_u")) {
            amountU = Math.max(0L, tag.getLong("amount_u"));
        }
        if (tag.contains("concentration")) {
            concentration = Math.max(0.0, Math.min(1.0, tag.getDouble("concentration")));
        }
        if (tag.contains("temperature_k")) {
            temperatureK = Math.max(1.0, tag.getDouble("temperature_k"));
        }
        if (tag.contains("solvent")) {
            solventId = tag.getString("solvent");
        }
        if (tag.contains("solid_free_u")) {
            freeSolidU = Math.max(0L, tag.getLong("solid_free_u"));
        }
        if (tag.contains("solid_free_id")) {
            freeSolidId = tag.getString("solid_free_id");
        }
        if (tag.contains("solid_fixed")) {
            fixedSolid = tag.getBoolean("solid_fixed");
        }
        if (tag.contains("moisture_u")) {
            moistureU = Math.max(0L, tag.getLong("moisture_u"));
        }
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag);
        return tag;
    }

    @Override
    public void handleUpdateTag(CompoundTag tag) {
        load(tag);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
