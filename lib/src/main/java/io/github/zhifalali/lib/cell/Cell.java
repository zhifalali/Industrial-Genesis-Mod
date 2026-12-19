package io.github.zhifalali.lib.cell;

import io.github.zhifalali.lib.core.Units;
import net.minecraft.resources.ResourceLocation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 单格流体内容（任务书 R0 v1.25 定稿）：液体与固体同处一格，各占 u。
 *
 * <p>一格总体积恒为 {@link Units#CELL_CAPACITY}（默认量纲 B=20,S=1 为 8,000 u；B=60,S=1 参考口径为 216,000 u），
 * {@code Σ液体u + Σ固体u ≤ 容量}，
 * 余量即空气/未占用。所有加减都按整数 u 结算，任何操作后不变量恒成立。</p>
 */
public final class Cell {

    private final Map<ResourceLocation, Integer> liquid = new LinkedHashMap<>();
    private final Map<ResourceLocation, Integer> solid = new LinkedHashMap<>();

    public int liquidAmount(ResourceLocation id) {
        return liquid.getOrDefault(id, 0);
    }

    public int solidAmount(ResourceLocation id) {
        return solid.getOrDefault(id, 0);
    }

    public int liquidTotal() {
        int total = 0;
        for (int amount : liquid.values()) {
            total += amount;
        }
        return total;
    }

    public int solidTotal() {
        int total = 0;
        for (int amount : solid.values()) {
            total += amount;
        }
        return total;
    }

    /** 固 + 液的总占用。 */
    public int total() {
        return liquidTotal() + solidTotal();
    }

    /** 剩余可灌入体积。 */
    public int free() {
        return Units.CELL_CAPACITY - total();
    }

    public boolean isEmpty() {
        return liquid.isEmpty() && solid.isEmpty();
    }

    public boolean isFull() {
        return free() <= 0;
    }

    /**
     * 灌入液体：超出剩余体积时部分接收。
     *
     * @return 实际接收的 u（0 表示拒收）
     */
    public int addLiquid(ResourceLocation id, int amount) {
        int accepted = accept(amount);
        if (accepted > 0) {
            liquid.merge(id, accepted, Integer::sum);
        }
        checkInvariant();
        return accepted;
    }

    /** 灌入固体（游离态占位或固定态），规则同 {@link #addLiquid}。 */
    public int addSolid(ResourceLocation id, int amount) {
        int accepted = accept(amount);
        if (accepted > 0) {
            solid.merge(id, accepted, Integer::sum);
        }
        checkInvariant();
        return accepted;
    }

    /** 抽取液体；返回实际抽走量，抽空则移除条目。 */
    public int removeLiquid(ResourceLocation id, int amount) {
        int removed = remove(liquid, id, amount);
        checkInvariant();
        return removed;
    }

    /** 抽取固体；返回实际挖出量。 */
    public int removeSolid(ResourceLocation id, int amount) {
        int removed = remove(solid, id, amount);
        checkInvariant();
        return removed;
    }

    /** 只读视图（按插入顺序，便于渲染/同步稳定）。 */
    public Map<ResourceLocation, Integer> liquidView() {
        return Collections.unmodifiableMap(liquid);
    }

    public Map<ResourceLocation, Integer> solidView() {
        return Collections.unmodifiableMap(solid);
    }

    /** 组分总览：液体 + 固体合并计数（同 id 相加）。 */
    public Map<ResourceLocation, Integer> combinedView() {
        Map<ResourceLocation, Integer> combined = new LinkedHashMap<>(solid);
        liquid.forEach((id, amount) -> combined.merge(id, amount, Integer::sum));
        return Collections.unmodifiableMap(combined);
    }

    private int accept(int amount) {
        if (amount <= 0) {
            return 0;
        }
        return Math.min(amount, free());
    }

    private static int remove(Map<ResourceLocation, Integer> map, ResourceLocation id, int amount) {
        if (amount <= 0) {
            return 0;
        }
        int current = map.getOrDefault(id, 0);
        int removed = Math.min(current, amount);
        if (removed == 0) {
            return 0;
        }
        if (removed == current) {
            map.remove(id);
        } else {
            map.put(id, current - removed);
        }
        return removed;
    }

    /** 不变量：无负数、无零值、总量不超容量（默认量纲 B=20,S=1 为 8,000 u）。 */
    private void checkInvariant() {
        int total = 0;
        for (int amount : liquid.values()) {
            if (amount <= 0) {
                throw new IllegalStateException("illegal liquid amount " + amount);
            }
            total += amount;
        }
        for (int amount : solid.values()) {
            if (amount <= 0) {
                throw new IllegalStateException("illegal solid amount " + amount);
            }
            total += amount;
        }
        if (total > Units.CELL_CAPACITY) {
            throw new IllegalStateException("cell overflow: " + total + " > " + Units.CELL_CAPACITY);
        }
    }
}
