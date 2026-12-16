package io.github.zhifalali.lib.sim;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 单格收件箱的不可变快照，用于持久化与重载（R18）。 */
public record InboxSnapshot(Map<Direction, List<FluidDelta>> batches) {

    public InboxSnapshot {
        Objects.requireNonNull(batches, "batches");
        EnumMap<Direction, List<FluidDelta>> copy = new EnumMap<>(Direction.class);
        for (Map.Entry<Direction, List<FluidDelta>> entry : batches.entrySet()) {
            Direction direction = Objects.requireNonNull(entry.getKey(), "direction");
            List<FluidDelta> list = List.copyOf(Objects.requireNonNull(entry.getValue(), "batches"));
            if (!list.isEmpty()) {
                copy.put(direction, list);
            }
        }
        batches = Collections.unmodifiableMap(copy);
    }

    public static InboxSnapshot empty() {
        return new InboxSnapshot(Map.of());
    }

    /** 某来源方向的原始批次；零增量从不入 inbox。 */
    public List<FluidDelta> batches(Direction sourceDirection) {
        return batches.getOrDefault(Objects.requireNonNull(sourceDirection, "direction"), List.of());
    }

    public boolean isEmpty() {
        return batches.isEmpty();
    }

    /** 全部来源合并后的净增量，用于一次应用；不改写各批的权威值。 */
    public FluidDelta total() {
        FluidDelta total = FluidDelta.ZERO;
        for (Direction direction : Direction.values()) {
            for (FluidDelta delta : batches(direction)) {
                total = total.plus(delta);
            }
        }
        return total;
    }
}
