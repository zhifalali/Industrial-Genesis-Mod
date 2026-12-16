package io.github.zhifalali.lib.sim;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 单格收件箱（R18）：按“相对接收方的来源方向”保存权威增量批次。
 * 全零增量不入箱；非零批保留来源与原始值，应用时再累加。
 */
public final class Inbox {

    private final EnumMap<Direction, List<FluidDelta>> batches = new EnumMap<>(Direction.class);

    public void add(Direction sourceDirection, FluidDelta delta) {
        Objects.requireNonNull(sourceDirection, "sourceDirection");
        Objects.requireNonNull(delta, "delta");
        if (delta.isEmpty()) {
            return;
        }
        batches.computeIfAbsent(sourceDirection, ignored -> new ArrayList<>()).add(delta);
    }

    public List<FluidDelta> batches(Direction sourceDirection) {
        Objects.requireNonNull(sourceDirection, "sourceDirection");
        List<FluidDelta> list = batches.get(sourceDirection);
        return list == null ? List.of() : List.copyOf(list);
    }

    /** 各方向已入箱批次的有序只读视图（仅非空方向）。 */
    public Map<Direction, List<FluidDelta>> batchesView() {
        return snapshot().batches();
    }

    public InboxSnapshot snapshot() {
        EnumMap<Direction, List<FluidDelta>> copy = new EnumMap<>(Direction.class);
        for (Map.Entry<Direction, List<FluidDelta>> entry : batches.entrySet()) {
            copy.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return new InboxSnapshot(copy);
    }

    public FluidDelta total() {
        FluidDelta total = FluidDelta.ZERO;
        for (Direction direction : Direction.values()) {
            for (FluidDelta delta : batches.getOrDefault(direction, List.of())) {
                total = total.plus(delta);
            }
        }
        return total;
    }

    public boolean isEmpty() {
        return batches.isEmpty();
    }

    public void clear() {
        batches.clear();
    }
}
