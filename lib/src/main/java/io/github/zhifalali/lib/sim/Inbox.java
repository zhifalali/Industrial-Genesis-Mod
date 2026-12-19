package io.github.zhifalali.lib.sim;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * 单格收件箱（R18）：按“相对接收方的来源方向”保存权威增量批次。
 * 全零增量不入箱；非零批保留来源与原始值，应用时再累加。
 *
 * <p>内部按 6 个方向惰性持有 {@link ArrayList}，{@link #clear()} 只清空列表并保留底层数组，
 * 避免每拍为每个方向重新分配列表对象；对外视图与原先的 EnumMap 语义一致。</p>
 */
public final class Inbox {

    private static final int DIRECTIONS = Direction.values().length;

    @SuppressWarnings("unchecked")
    private final List<FluidDelta>[] batches = new List[DIRECTIONS];
    private int batchCount;

    public void add(Direction sourceDirection, FluidDelta delta) {
        Objects.requireNonNull(sourceDirection, "sourceDirection");
        Objects.requireNonNull(delta, "delta");
        if (delta.isEmpty()) {
            return;
        }
        int index = sourceDirection.ordinal();
        List<FluidDelta> list = batches[index];
        if (list == null) {
            list = new ArrayList<>(4);
            batches[index] = list;
        }
        list.add(delta);
        batchCount++;
    }

    public List<FluidDelta> batches(Direction sourceDirection) {
        Objects.requireNonNull(sourceDirection, "sourceDirection");
        List<FluidDelta> list = batches[sourceDirection.ordinal()];
        if (list == null || list.isEmpty()) {
            return List.of();
        }
        return List.copyOf(list);
    }

    /** 各方向已入箱批次的有序只读视图（仅非空方向）。 */
    public Map<Direction, List<FluidDelta>> batchesView() {
        return snapshot().batches();
    }

    public InboxSnapshot snapshot() {
        EnumMap<Direction, List<FluidDelta>> copy = new EnumMap<>(Direction.class);
        for (Direction direction : Direction.values()) {
            List<FluidDelta> list = batches[direction.ordinal()];
            if (list != null && !list.isEmpty()) {
                copy.put(direction, List.copyOf(list));
            }
        }
        return new InboxSnapshot(copy);
    }

    public FluidDelta total() {
        long amount = 0;
        TreeMap<String, Long> solutes = null;
        for (List<FluidDelta> list : batches) {
            if (list == null) {
                continue;
            }
            for (int i = 0, n = list.size(); i < n; i++) {
                FluidDelta delta = list.get(i);
                amount = Math.addExact(amount, delta.amount());
                for (Map.Entry<String, Long> entry : delta.solutes().entrySet()) {
                    if (solutes == null) {
                        solutes = new TreeMap<>();
                    }
                    long value = Math.addExact(solutes.getOrDefault(entry.getKey(), 0L), entry.getValue());
                    if (value == 0) {
                        solutes.remove(entry.getKey());
                    } else {
                        solutes.put(entry.getKey(), value);
                    }
                }
            }
        }
        return solutes == null || solutes.isEmpty()
                ? FluidDelta.volume(amount)
                : new FluidDelta(amount, solutes);
    }

    /** 收件箱在途总体积（只读金额，避免构造合并增量）。 */
    public long totalAmount() {
        long amount = 0;
        for (List<FluidDelta> list : batches) {
            if (list == null) {
                continue;
            }
            for (int i = 0, n = list.size(); i < n; i++) {
                amount = Math.addExact(amount, list.get(i).amount());
            }
        }
        return amount;
    }

    public boolean isEmpty() {
        return batchCount == 0;
    }

    public void clear() {
        if (batchCount == 0) {
            return;
        }
        for (List<FluidDelta> list : batches) {
            if (list != null) {
                list.clear();
            }
        }
        batchCount = 0;
    }
}