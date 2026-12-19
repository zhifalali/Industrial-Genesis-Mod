package io.github.zhifalali.lib.sim;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * R18 收件箱/更新内核的 Minecraft NBT 编解码（纯数据适配，不直接挂区块）。
 *
 * <p>结构：{@code {format, base_side, unit_scale, cells:[{x,y,z,solvent,liquid,solid,gas,
 * inbox:{east:[{n,solutes},…],…},a,dirty}]}}。相/相内溶质表与 inbox 的方向名
 * 均稳定；不保存全局 tick。后续世界存档把 {@link #encode(UpdateSnapshot)}
 * 的 CompoundTag 放进 chunk 的 {@code zhifalali:cells} 即可异步重载。</p>
 */
public final class SimulationNbtCodec {

    private static final int TAG_COMPOUND = ListTag.TAG_COMPOUND;

    private SimulationNbtCodec() {
    }

    public static CompoundTag encode(UpdateSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        CompoundTag root = new CompoundTag();
        root.putInt("format", snapshot.formatVersion());
        root.putInt("base_side", snapshot.unitBaseSide());
        root.putInt("unit_scale", snapshot.unitScale());
        ListTag cells = new ListTag();
        for (Map.Entry<CellPos, UpdateSnapshot.CellSnapshot> entry : snapshot.cells().entrySet()) {
            CellPos pos = entry.getKey();
            UpdateSnapshot.CellSnapshot cell = entry.getValue();
            CompoundTag encoded = new CompoundTag();
            encoded.putInt("x", pos.x());
            encoded.putInt("y", pos.y());
            encoded.putInt("z", pos.z());
            encoded.putString("solvent", cell.solventId());
            encoded.put("liquid", encodeFluid(cell.liquid()));
            encoded.put("solid", encodeFluid(cell.solid()));
            encoded.put("gas", encodeFluid(cell.gas()));
            encoded.put("inbox", encodeInbox(cell.inbox()));
            encoded.putBoolean("a", cell.direction());
            encoded.putBoolean("dirty", cell.dirty());
            cells.add(encoded);
        }
        root.put("cells", cells);
        return root;
    }

    public static UpdateSnapshot decode(CompoundTag root) {
        Objects.requireNonNull(root, "root");
        int format = root.getInt("format");
        int baseSide = root.contains("base_side") ? root.getInt("base_side") : UpdateSnapshot.LEGACY_BASE_SIDE;
        int unitScale = root.getInt("unit_scale");
        ListTag cellsTag = root.getList("cells", TAG_COMPOUND);
        TreeMap<CellPos, UpdateSnapshot.CellSnapshot> cells = new TreeMap<>(UpdateSnapshot.CELL_ORDER);
        for (int i = 0; i < cellsTag.size(); i++) {
            CompoundTag encoded = cellsTag.getCompound(i);
            CellPos pos = new CellPos(encoded.getInt("x"), encoded.getInt("y"), encoded.getInt("z"));
            UpdateSnapshot.CellSnapshot cell = new UpdateSnapshot.CellSnapshot(
                    encoded.getString("solvent"),
                    decodeFluid(encoded.getCompound("liquid")),
                    decodeFluid(encoded.getCompound("solid")),
                    decodeFluid(encoded.getCompound("gas")),
                    decodeInbox(encoded.getCompound("inbox")),
                    encoded.getBoolean("a"),
                    encoded.getBoolean("dirty"));
            if (cells.put(pos, cell) != null) {
                throw new IllegalArgumentException("Duplicate cell in NBT: " + pos);
            }
        }
        return new UpdateSnapshot(format, baseSide, unitScale, cells);
    }

    private static CompoundTag encodeFluid(FluidCell cell) {
        CompoundTag tag = new CompoundTag();
        tag.putLong("n", cell.amount());
        CompoundTag solutes = new CompoundTag();
        for (Map.Entry<String, Long> entry : cell.solutes().entrySet()) {
            solutes.putLong(entry.getKey(), entry.getValue());
        }
        tag.put("solutes", solutes);
        return tag;
    }

    private static FluidCell decodeFluid(CompoundTag tag) {
        long amount = tag.getLong("n");
        CompoundTag solutesTag = tag.getCompound("solutes");
        TreeMap<String, Long> solutes = new TreeMap<>();
        for (String key : solutesTag.getAllKeys()) {
            long value = solutesTag.getLong(key);
            if (value != 0) {
                solutes.put(key, value);
            }
        }
        return new FluidCell(amount, solutes);
    }

    private static CompoundTag encodeInbox(InboxSnapshot inbox) {
        CompoundTag tag = new CompoundTag();
        for (Direction direction : Direction.values()) {
            List<FluidDelta> batches = inbox.batches(direction);
            if (batches.isEmpty()) {
                continue;
            }
            ListTag list = new ListTag();
            for (FluidDelta delta : batches) {
                CompoundTag encoded = new CompoundTag();
                encoded.putLong("n", delta.amount());
                CompoundTag solutes = new CompoundTag();
                for (Map.Entry<String, Long> entry : delta.solutes().entrySet()) {
                    solutes.putLong(entry.getKey(), entry.getValue());
                }
                encoded.put("solutes", solutes);
                list.add(encoded);
            }
            tag.put(direction.id(), list);
        }
        return tag;
    }

    private static InboxSnapshot decodeInbox(CompoundTag tag) {
        Map<Direction, List<FluidDelta>> batches = new java.util.EnumMap<>(Direction.class);
        for (Direction direction : Direction.values()) {
            if (!tag.contains(direction.id())) {
                continue;
            }
            ListTag list = tag.getList(direction.id(), TAG_COMPOUND);
            java.util.ArrayList<FluidDelta> decoded = new java.util.ArrayList<>(list.size());
            for (int i = 0; i < list.size(); i++) {
                CompoundTag encoded = list.getCompound(i);
                CompoundTag solutesTag = encoded.getCompound("solutes");
                TreeMap<String, Long> solutes = new TreeMap<>();
                for (String key : solutesTag.getAllKeys()) {
                    long value = solutesTag.getLong(key);
                    if (value != 0) {
                        solutes.put(key, value);
                    }
                }
                FluidDelta delta = new FluidDelta(encoded.getLong("n"), solutes);
                if (!delta.isEmpty()) {
                    decoded.add(delta);
                }
            }
            if (!decoded.isEmpty()) {
                batches.put(direction, decoded);
            }
        }
        return new InboxSnapshot(batches);
    }
}