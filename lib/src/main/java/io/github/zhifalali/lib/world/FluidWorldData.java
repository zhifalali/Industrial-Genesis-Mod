package io.github.zhifalali.lib.world;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 每维度世界运行时的存档数据：根下 {@code dimensions.<dimensionId>} 存
 * {@link ForgeWorldRuntime#snapshotAll()} 的区块快照。由 ForgeWorldManager 在关服时写入、
 * 开服时读取。
 */
public final class FluidWorldData extends SavedData {

    private static final String DATA_NAME = "zhifalali_world_runtime";

    private final CompoundTag root;

    public FluidWorldData() {
        this(new CompoundTag());
    }

    private FluidWorldData(CompoundTag root) {
        this.root = root;
        if (!root.contains("dimensions", Tag.TAG_COMPOUND)) {
            root.put("dimensions", new CompoundTag());
        }
    }

    public static FluidWorldData load(CompoundTag tag) {
        return new FluidWorldData(tag);
    }

    public static FluidWorldData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FluidWorldData::load, FluidWorldData::new, DATA_NAME);
    }

    public CompoundTag dimensions() {
        return root.getCompound("dimensions");
    }

    @Override
    @javax.annotation.Nonnull
    public CompoundTag save(CompoundTag tag) {
        tag.put("dimensions", root.getCompound("dimensions").copy());
        return tag;
    }
}
