package io.github.zhifalali.lib.solution;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.world.ChunkKey;
import io.github.zhifalali.lib.world.FluidWorld;
import net.minecraft.nbt.CompoundTag;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * R4 原版水共存的 chunk 级污染账本。
 *
 * <p>原版水格不存格级溶解数据；每个区块只保存 {@code Map<SoluteId, pollution_u>}（溶质质量，u）。
 * 浓度按 {@code c = clamp(pollution_u / u_cell, c0, cMax)} 计算，{@code c0} 来自群系
 * （海洋 0.03、河流 0.003、冻洋 0.02），{@code cMax} 默认 0.15。抽取原版水时溶质按
 * {@code waterUnits * c} 从 pollution 中扣除（double 记账）；边界交换只由自定义液体一侧发起，
 * 自定义液体侧的整数 u 转账由 {@link FluidWorld} 负责，避免双方重复扣账。</p>
 *
 * <p>污染按半衰期衰减，但不在每 tick 循环：只在 {@link #decay(ChunkKey, long, double)} 时
 * 用 {@code lastDecayTick} 与当前 tick 的差值一次乘 {@code 0.5^(Δt / halfLifeTicks)}。</p>
 */
public final class PollutionStore {

    public static final double OCEAN_C0 = 0.03D;
    public static final double RIVER_C0 = 0.003D;
    public static final double FROZEN_OCEAN_C0 = 0.02D;
    public static final double DEFAULT_C_MAX = 0.15D;
    public static final double DEFAULT_HALF_LIFE_MINUTES = 30.0D;
    public static final int TICKS_PER_MINUTE = 1200;

    private static final class ChunkPollution {
        final TreeMap<String, Double> solutes = new TreeMap<>();
        long lastDecayTick = Long.MIN_VALUE;
    }

    private final double uCell;
    private final Map<ChunkKey, ChunkPollution> chunks = new HashMap<>();

    /** @param uCell 换算浓度用的参考水量（u），通常为 {@link UnitScale#cellCapacity()}。 */
    public PollutionStore(double uCell) {
        if (!Double.isFinite(uCell) || uCell <= 0.0D) {
            throw new IllegalArgumentException("uCell must be finite and > 0, got " + uCell);
        }
        this.uCell = uCell;
    }

    public PollutionStore(UnitScale scale) {
        this(Objects.requireNonNull(scale, "scale").cellCapacity());
    }

    public double uCell() {
        return uCell;
    }

    /** 群系基准浓度 c0；未知群系返回 0。 */
    public static double baselineC0(String biomeId) {
        Objects.requireNonNull(biomeId, "biomeId");
        String id = biomeId.toLowerCase(Locale.ROOT);
        int colon = id.indexOf(':');
        if (colon >= 0) {
            id = id.substring(colon + 1);
        }
        if (id.equals("ocean") || id.equals("deep_ocean") || id.equals("warm_ocean")
                || id.equals("lukewarm_ocean") || id.equals("deep_lukewarm_ocean")) {
            return OCEAN_C0;
        }
        if (id.equals("frozen_ocean") || id.equals("deep_frozen_ocean")) {
            return FROZEN_OCEAN_C0;
        }
        if (id.equals("river") || id.equals("frozen_river")) {
            return RIVER_C0;
        }
        return 0.0D;
    }

    private static ChunkPollution dataOrNull(Map<ChunkKey, ChunkPollution> chunks, ChunkKey key) {
        return chunks.get(Objects.requireNonNull(key, "key"));
    }

    private ChunkPollution dataOrCreate(ChunkKey key) {
        Objects.requireNonNull(key, "key");
        return chunks.computeIfAbsent(key, ignored -> new ChunkPollution());
    }

    public double pollutionU(ChunkKey key, String soluteId) {
        Objects.requireNonNull(soluteId, "soluteId");
        ChunkPollution data = dataOrNull(chunks, key);
        if (data == null) {
            return 0.0D;
        }
        return data.solutes.getOrDefault(soluteId, 0.0D);
    }

    public void addPollution(ChunkKey key, String soluteId, double deltaU) {
        Objects.requireNonNull(soluteId, "soluteId");
        if (!Double.isFinite(deltaU)) {
            throw new IllegalArgumentException("deltaU must be finite, got " + deltaU);
        }
        if (soluteId.isBlank()) {
            throw new IllegalArgumentException("soluteId must not be blank");
        }
        if (Math.abs(deltaU) < 1.0E-12D) {
            return;
        }
        ChunkPollution data = dataOrCreate(key);
        double value = data.solutes.getOrDefault(soluteId, 0.0D) + deltaU;
        if (Math.abs(value) < 1.0E-12D) {
            data.solutes.remove(soluteId);
        } else {
            data.solutes.put(soluteId, value);
        }
    }

    /** c = clamp(pollution_u / uCell, c0, cMax)；c0<0 或 cMax<c0 时抛 IAE。 */
    public double concentration(ChunkKey key, String soluteId, double biomeC0, double cMax) {
        if (!Double.isFinite(biomeC0) || biomeC0 < 0.0D) {
            throw new IllegalArgumentException("biomeC0 must be >= 0, got " + biomeC0);
        }
        if (!Double.isFinite(cMax) || cMax < biomeC0) {
            throw new IllegalArgumentException("cMax must be >= biomeC0, got " + cMax);
        }
        double raw = pollutionU(key, soluteId) / uCell;
        if (raw < biomeC0) {
            return biomeC0;
        }
        return Math.min(raw, cMax);
    }

    public double concentration(ChunkKey key, String soluteId, String biomeId, double cMax) {
        return concentration(key, soluteId, baselineC0(biomeId), cMax);
    }

    /**
     * 从该区块的原版水抽取 {@code waterUnits} u：按当前浓度扣除污染质量，返回扣掉的溶质 u。
     * 只改变 pollution 一侧；调用方把返回值交给自定义液体侧的整数记账。
     */
    public double drain(ChunkKey key, String soluteId, long waterUnits, double biomeC0, double cMax) {
        if (waterUnits < 0) {
            throw new IllegalArgumentException("waterUnits must be >= 0, got " + waterUnits);
        }
        if (waterUnits == 0) {
            return 0.0D;
        }
        double removed = waterUnits * concentration(key, soluteId, biomeC0, cMax);
        addPollution(key, soluteId, -removed);
        return removed;
    }

    public double drain(ChunkKey key, String soluteId, long waterUnits, String biomeId, double cMax) {
        return drain(key, soluteId, waterUnits, baselineC0(biomeId), cMax);
    }

    /**
     * 按半衰期做一次时间差衰减（不逐 tick 循环）。首次调用只记录 lastDecayTick，
     * 之后每次用 (gameTick - lastDecayTick) 计算因子。halfLifeMinutes<=0 抛 IAE。
     */
    public void decay(ChunkKey key, long gameTick, double halfLifeMinutes) {
        Objects.requireNonNull(key, "key");
        if (!Double.isFinite(halfLifeMinutes) || halfLifeMinutes <= 0.0D) {
            throw new IllegalArgumentException("halfLifeMinutes must be finite and > 0, got " + halfLifeMinutes);
        }
        ChunkPollution data = dataOrNull(chunks, key);
        if (data == null) {
            return;
        }
        if (data.lastDecayTick == Long.MIN_VALUE) {
            data.lastDecayTick = gameTick;
            return;
        }
        long delta = gameTick - data.lastDecayTick;
        if (delta <= 0L) {
            return;
        }
        data.lastDecayTick = gameTick;
        double halfLifeTicks = halfLifeMinutes * TICKS_PER_MINUTE;
        double factor = Math.pow(0.5D, (double) delta / halfLifeTicks);
        for (Map.Entry<String, Double> entry : data.solutes.entrySet()) {
            entry.setValue(entry.getValue() * factor);
        }
    }

    public long lastDecayTick(ChunkKey key) {
        ChunkPollution data = dataOrNull(chunks, key);
        return data == null ? Long.MIN_VALUE : data.lastDecayTick;
    }

    public Set<ChunkKey> chunks() {
        return java.util.Collections.unmodifiableSet(new java.util.HashSet<>(chunks.keySet()));
    }

    public boolean hasChunk(ChunkKey key) {
        return chunks.containsKey(key);
    }

    // ------------------------------------------------------------------ NBT

    public CompoundTag snapshotChunk(ChunkKey key) {
        Objects.requireNonNull(key, "key");
        CompoundTag tag = new CompoundTag();
        tag.putInt("cx", key.cx());
        tag.putInt("cz", key.cz());
        tag.putDouble("u_cell", uCell);
        ChunkPollution data = dataOrNull(chunks, key);
        long last = data == null ? Long.MIN_VALUE : data.lastDecayTick;
        tag.putLong("last_decay_tick", last);
        CompoundTag solutes = new CompoundTag();
        if (data != null) {
            for (Map.Entry<String, Double> entry : data.solutes.entrySet()) {
                solutes.putDouble(entry.getKey(), entry.getValue());
            }
        }
        tag.put("solutes", solutes);
        return tag;
    }

    /** 区块卸载：先导出 NBT 再移除内存账本。 */
    public CompoundTag unloadChunk(ChunkKey key) {
        Objects.requireNonNull(key, "key");
        CompoundTag tag = snapshotChunk(key);
        chunks.remove(key);
        return tag;
    }

    /** 区块加载：恢复 solutes 与 lastDecayTick；cx/cz 不匹配或 u_cell 不匹配抛 IAE。 */
    public void loadChunk(ChunkKey key, CompoundTag tag) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(tag, "tag");
        if (tag.contains("cx") && tag.getInt("cx") != key.cx()) {
            throw new IllegalArgumentException("chunk cx mismatch: " + tag.getInt("cx") + " != " + key.cx());
        }
        if (tag.contains("cz") && tag.getInt("cz") != key.cz()) {
            throw new IllegalArgumentException("chunk cz mismatch: " + tag.getInt("cz") + " != " + key.cz());
        }
        if (tag.contains("u_cell")) {
            double stored = tag.getDouble("u_cell");
            if (Math.abs(stored - uCell) > 1.0E-9D) {
                throw new IllegalArgumentException("pollution u_cell mismatch: " + stored + " != " + uCell);
            }
        }
        ChunkPollution data = new ChunkPollution();
        data.lastDecayTick = tag.contains("last_decay_tick") ? tag.getLong("last_decay_tick") : Long.MIN_VALUE;
        CompoundTag solutes = tag.getCompound("solutes");
        for (String id : solutes.getAllKeys()) {
            double value = solutes.getDouble(id);
            if (Math.abs(value) >= 1.0E-12D) {
                data.solutes.put(id, value);
            }
        }
        chunks.put(key, data);
    }
}
