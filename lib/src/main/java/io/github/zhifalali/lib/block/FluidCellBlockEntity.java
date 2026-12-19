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

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putLong("amount_u", amountU);
        tag.putDouble("concentration", concentration);
        tag.putDouble("temperature_k", temperatureK);
        tag.putString("solvent", solventId());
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
