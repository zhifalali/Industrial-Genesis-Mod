package io.github.zhifalali.lib.sim;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.data.Phase;

import java.util.Map;
import java.util.Objects;

/**
 * 单格的三相总账（M2 的按 u 相变原语）。
 *
 * <p>三相共享一个整格容量；{@code solventId} 是这一格的溶剂身份。
 * 相变只移动该相的纯溶剂，溶质仍留在原相。这不是 R4.1 的温度/潜热
 * 热力学（属于 M5），只是单位精确、守恒的记账。</p>
 */
public final class PhaseCell {

    private final UnitScale scale;
    private final String solventId;
    private final FluidCell liquid;
    private final FluidCell solid;
    private final FluidCell gas;

    public PhaseCell(UnitScale scale, String solventId,
                     FluidCell liquid, FluidCell solid, FluidCell gas) {
        this.scale = Objects.requireNonNull(scale, "scale");
        this.solventId = requireSolventId(solventId);
        this.liquid = Objects.requireNonNull(liquid, "liquid");
        this.solid = Objects.requireNonNull(solid, "solid");
        this.gas = Objects.requireNonNull(gas, "gas");
        rejectSolventAsSolute(this.liquid, this.solventId);
        rejectSolventAsSolute(this.solid, this.solventId);
        rejectSolventAsSolute(this.gas, this.solventId);
        long total = Math.addExact(Math.addExact(liquid.amount(), solid.amount()), gas.amount());
        if (total > scale.cellCapacity()) {
            throw new IllegalArgumentException(
                    "cell total " + total + " exceeds capacity " + scale.cellCapacity());
        }
    }

    public static PhaseCell empty(UnitScale scale, String solventId) {
        FluidCell empty = FluidCell.empty();
        return new PhaseCell(scale, solventId, empty, empty, empty);
    }

    private static String requireSolventId(String solventId) {
        Objects.requireNonNull(solventId, "solventId");
        if (solventId.isBlank()) {
            throw new IllegalArgumentException("solventId must not be blank");
        }
        return solventId;
    }

    private static void rejectSolventAsSolute(FluidCell cell, String solventId) {
        if (cell.solutes().containsKey(solventId)) {
            throw new IllegalArgumentException("solvent must not also be listed as a solute: " + solventId);
        }
    }

    public UnitScale scale() {
        return scale;
    }

    public String solventId() {
        return solventId;
    }

    public FluidCell liquid() {
        return liquid;
    }

    public FluidCell solid() {
        return solid;
    }

    public FluidCell gas() {
        return gas;
    }

    public FluidCell phase(Phase phase) {
        return switch (Objects.requireNonNull(phase, "phase")) {
            case LIQUID -> liquid;
            case SOLID -> solid;
            case GAS -> gas;
        };
    }

    public long total() {
        return Math.addExact(Math.addExact(liquid.amount(), solid.amount()), gas.amount());
    }

    public long free() {
        return scale.cellCapacity() - total();
    }

    public PhaseCell withPhase(Phase phase, FluidCell contents) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(contents, "contents");
        return switch (phase) {
            case LIQUID -> new PhaseCell(scale, solventId, contents, solid, gas);
            case SOLID -> new PhaseCell(scale, solventId, liquid, contents, gas);
            case GAS -> new PhaseCell(scale, solventId, liquid, solid, contents);
        };
    }

    public PhaseCell withLiquid(FluidCell contents) {
        return withPhase(Phase.LIQUID, contents);
    }

    /** 对液相（收件箱应用）加带符号增量，仍校验整格容量与溶质守恒。 */
    public PhaseCell addLiquid(FluidDelta delta) {
        return withLiquid(liquid.plus(delta));
    }

    /**
     * 从 {@code from} 相向 {@code to} 相搬运 {@code units} u 的纯溶剂。
     * 溶质不随相变离开原相；总 u 严格不变。
     */
    public PhaseCell phaseShift(Phase from, Phase to, long units) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (from == to) {
            throw new IllegalArgumentException("phase shift requires two different phases");
        }
        if (units <= 0) {
            throw new IllegalArgumentException("phase shift units must be > 0, got " + units);
        }
        FluidCell source = phase(from);
        if (units > source.solventAmount()) {
            throw new IllegalArgumentException(
                    "cannot shift " + units + " u: only " + source.solventAmount()
                            + " u of solvent in " + from.jsonKey());
        }
        FluidCell target = phase(to);
        FluidCell newSource = source.plus(FluidDelta.volume(-units));
        FluidCell newTarget = target.plus(FluidDelta.volume(units));
        return withPhase(from, newSource).withPhase(to, newTarget);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PhaseCell other)) {
            return false;
        }
        return scale.equals(other.scale)
                && solventId.equals(other.solventId)
                && liquid.equals(other.liquid)
                && solid.equals(other.solid)
                && gas.equals(other.gas);
    }

    @Override
    public int hashCode() {
        return Objects.hash(scale, solventId, liquid, solid, gas);
    }

    @Override
    public String toString() {
        return "PhaseCell{solvent=" + solventId + ", liquid=" + liquid.amount()
                + ", solid=" + solid.amount() + ", gas=" + gas.amount()
                + ", solutes=" + liquid.solutes() + "}";
    }

    /** 仅用于测试/调试：确认该相的溶质表是权威且没有把溶剂列作溶质。 */
    public Map<String, Long> solutesOf(Phase phase) {
        return phase(phase).solutes();
    }
}
