package io.github.zhifalali.lib.sim;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.data.Phase;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateEngineTest {

    private static final String WATER = "zhifalali:water";
    private static final String OIL = "zhifalali:oil";
    private static final String SALT = "zhifalali:salt";
    private static final String SUGAR = "zhifalali:sugar";
    private static final CellPos A = new CellPos(0, 0, 0);
    private static final CellPos B = new CellPos(1, 0, 0);

    private static UpdateEngine engine(UnitScale scale, CellPos... positions) {
        UpdateEngine engine = new UpdateEngine(scale);
        for (CellPos position : positions) {
            engine.newCell(position, WATER);
        }
        return engine;
    }

    @Test
    void evenTickDispatchesAndOddTickAppliesOneHop() {
        UnitScale scale = UnitScale.DEFAULT;
        long capacity = scale.cellCapacity();
        UpdateEngine engine = engine(scale, A, B);
        engine.setLiquid(A, FluidCell.pure(capacity));
        engine.setLiquid(B, FluidCell.empty());

        engine.tick(0);
        assertEquals(capacity - 3_600, engine.liquid(A).amount());
        assertEquals(0, engine.liquid(B).amount());
        assertEquals(List.of(FluidDelta.volume(3_600)), engine.inbox(B).batches(Direction.WEST));
        assertTrue(engine.inbox(A).isEmpty());
        assertTrue(engine.directionBit(A));
        assertFalse(engine.directionBit(B));
        assertTrue(engine.isDirty(A));
        assertFalse(engine.isDirty(B));
        assertEquals(capacity, engine.totalVolume());

        engine.tick(1);
        assertEquals(capacity - 3_600, engine.liquid(A).amount());
        assertEquals(3_600, engine.liquid(B).amount());
        assertFalse(engine.hasPendingInbox(B));
        assertTrue(engine.isDirty(B));
        assertTrue(engine.isDirty(A));
        assertEquals(capacity, engine.totalVolume());

        engine.tick(2);
        assertEquals(capacity - 7_200, engine.liquid(A).amount());
        assertEquals(3_600, engine.liquid(B).amount());
        assertEquals(List.of(FluidDelta.volume(3_600)), engine.inbox(B).batches(Direction.WEST));
        assertEquals(capacity, engine.totalVolume());

        engine.tick(3);
        assertEquals(7_200, engine.liquid(B).amount());
        assertEquals(capacity, engine.totalVolume());
    }

    @Test
    void twoCellsEqualiseWithoutDoubleCountingOrZeroPackets() {
        UnitScale scale = UnitScale.DEFAULT;
        UpdateEngine engine = engine(scale, A, B);
        engine.setLiquid(A, FluidCell.pure(10_000));
        engine.setLiquid(B, FluidCell.empty());

        engine.tick(0);
        assertEquals(6_400, engine.liquid(A).amount());
        assertEquals(List.of(FluidDelta.volume(3_600)), engine.inbox(B).batches(Direction.WEST));
        assertTrue(engine.inbox(A).isEmpty());
        assertTrue(engine.directionBit(A));
        assertFalse(engine.directionBit(B));
        assertEquals(10_000, engine.totalVolume());

        engine.tick(1);
        assertEquals(3_600, engine.liquid(B).amount());
        assertEquals(10_000, engine.totalVolume());

        engine.tick(2);
        assertEquals(5_000, engine.liquid(A).amount());
        assertEquals(List.of(FluidDelta.volume(1_400)), engine.inbox(B).batches(Direction.WEST));
        assertTrue(engine.inbox(A).isEmpty());
        assertFalse(engine.directionBit(A));
        assertEquals(10_000, engine.totalVolume());

        engine.tick(3);
        assertEquals(5_000, engine.liquid(B).amount());
        assertEquals(10_000, engine.totalVolume());

        engine.tick(4);
        assertEquals(5_000, engine.liquid(A).amount());
        assertEquals(5_000, engine.liquid(B).amount());
        assertTrue(engine.inbox(A).isEmpty());
        assertTrue(engine.inbox(B).isEmpty());
        assertTrue(engine.dirtyCells().isEmpty());
        assertEquals(10_000, engine.totalVolume());
    }

    @Test
    void equalCellsDoNothingAndMissingOrDifferentSolventNeighboursAreIgnored() {
        UnitScale scale = UnitScale.DEFAULT;
        long capacity = scale.cellCapacity();
        UpdateEngine equal = engine(scale, A);
        equal.setLiquid(A, FluidCell.pure(5_000));
        equal.tick(0);
        assertFalse(equal.directionBit(A));
        assertFalse(equal.isDirty(A));
        assertEquals(5_000, equal.totalVolume());

        UpdateEngine isolated = engine(scale, A);
        isolated.setLiquid(A, FluidCell.pure(capacity));
        isolated.tick(0);
        assertEquals(capacity, isolated.liquid(A).amount());
        assertEquals(capacity, isolated.totalVolume());
        assertFalse(isolated.isDirty(A));
        assertFalse(isolated.directionBit(A));
        assertTrue(isolated.dirtyCells().isEmpty());
        assertTrue(isolated.inbox(A).isEmpty());

        UpdateEngine separated = engine(scale, A);
        separated.newCell(B, OIL);
        separated.setLiquid(A, FluidCell.pure(capacity));
        separated.tick(0);
        assertEquals(capacity, separated.liquid(A).amount());
        assertEquals(0, separated.liquid(B).amount());
        assertTrue(separated.inbox(B).isEmpty());
        assertFalse(separated.directionBit(A));
        assertEquals(capacity, separated.totalVolume());
    }

    @Test
    void largerScaleUsesItsOwnLevelBudgetAndCapacity() {
        UnitScale scale = UnitScale.of(2);
        long capacity = scale.cellCapacity();
        UpdateEngine engine = engine(scale, A, B);
        engine.setLiquid(A, FluidCell.pure(capacity));
        engine.setLiquid(B, FluidCell.empty());

        engine.tick(0);
        assertEquals(capacity - 14_400, engine.liquid(A).amount());
        assertEquals(List.of(FluidDelta.volume(14_400)), engine.inbox(B).batches(Direction.WEST));
        assertEquals(capacity, engine.totalVolume());

        engine.tick(1);
        assertEquals(14_400, engine.liquid(B).amount());
        assertEquals(capacity, engine.totalVolume());
    }

    @Test
    void shipmentCarriesSenderConcentrationAndReceiverAppliesItAuthoritatively() {
        UnitScale scale = UnitScale.DEFAULT;
        UpdateEngine engine = engine(scale, A, B);
        engine.setLiquid(A, FluidCell.of(10_000, Map.of(SALT, 2_000L)));
        engine.setLiquid(B, FluidCell.empty());

        engine.tick(0);
        assertEquals(6_400, engine.liquid(A).amount());
        assertEquals(1_280, engine.liquid(A).solute(SALT));
        FluidDelta packageToB = engine.inbox(B).total();
        assertEquals(3_600, packageToB.amount());
        assertEquals(720, packageToB.solute(SALT));
        assertEquals(2_000, engine.totalSolute(SALT));
        assertEquals(10_000, engine.totalVolume());

        engine.tick(1);
        assertEquals(3_600, engine.liquid(B).amount());
        assertEquals(720, engine.liquid(B).solute(SALT));
        assertEquals(2_000, engine.totalSolute(SALT));
        assertEquals(10_000, engine.totalVolume());

        UpdateEngine manual = engine(scale, A);
        manual.setLiquid(A, FluidCell.empty());
        manual.tick(0);
        manual.enqueue(A, Direction.WEST, new FluidDelta(100, Map.of(SALT, 30L)));
        manual.tick(1);
        assertEquals(100, manual.liquid(A).amount());
        assertEquals(30, manual.liquid(A).solute(SALT));
        assertEquals(30, manual.totalSolute(SALT));
        assertEquals(100, manual.totalVolume());
    }

    @Test
    void signedAuthoritativePackagesCanAddOrRemoveAndKeepAuditTotalsInTransit() {
        UnitScale scale = UnitScale.DEFAULT;
        UpdateEngine engine = engine(scale, A);
        engine.setLiquid(A, FluidCell.of(1_000, Map.of(SALT, 200L)));
        engine.tick(0);

        engine.enqueue(A, Direction.WEST, new FluidDelta(-300, Map.of(SALT, -60L)));
        assertEquals(700, engine.totalVolume());
        assertEquals(140, engine.totalSolute(SALT));
        assertTrue(engine.hasPendingInbox(A));
        assertEquals(1_000, engine.liquid(A).amount());
        engine.tick(1);
        assertEquals(700, engine.liquid(A).amount());
        assertEquals(140, engine.liquid(A).solute(SALT));
        assertEquals(560, engine.liquid(A).solventAmount());
        assertEquals(700, engine.totalVolume());
        assertEquals(140, engine.totalSolute(SALT));
    }

    @Test
    void oppositeZeroSumPackagesClearWithoutDirtyingOrChangingThePhaseCell() {
        UnitScale scale = UnitScale.DEFAULT;
        UpdateEngine engine = engine(scale, A);
        PhaseCell before = PhaseCell.empty(scale, WATER)
                .withLiquid(FluidCell.of(1_000, Map.of(SALT, 200L)));
        engine.putCell(A, before);
        engine.tick(0);
        assertFalse(engine.isDirty(A));

        engine.enqueue(A, Direction.WEST, new FluidDelta(100, Map.of(SALT, 10L)));
        engine.enqueue(A, Direction.EAST, new FluidDelta(-100, Map.of(SALT, -10L)));
        assertTrue(engine.hasPendingInbox(A));
        assertEquals(before, engine.requireCell(A));
        assertEquals(1_000, engine.totalVolume());
        assertEquals(200, engine.totalSolute(SALT));

        engine.tick(1);
        assertTrue(engine.inbox(A).isEmpty());
        assertFalse(engine.hasPendingInbox(A));
        assertFalse(engine.isDirty(A));
        assertEquals(before, engine.requireCell(A));
        assertEquals(1_000, engine.totalVolume());
        assertEquals(200, engine.totalSolute(SALT));
    }

    @Test
    void waveTakesAtMostOneEdgePerTwoTicksAndNeverMintsVolume() {
        UnitScale scale = UnitScale.DEFAULT;
        CellPos[] chain = new CellPos[5];
        for (int x = 0; x < chain.length; x++) {
            chain[x] = new CellPos(x, 0, 0);
        }
        UpdateEngine engine = engine(scale, chain);
        engine.setLiquid(chain[2], FluidCell.pure(scale.cellCapacity()));

        engine.tick(0);
        assertEquals(1800, engine.inbox(chain[1]).total().amount());
        assertEquals(1800, engine.inbox(chain[3]).total().amount());
        assertTrue(engine.inbox(chain[0]).isEmpty());
        assertTrue(engine.inbox(chain[4]).isEmpty());
        assertEquals(216_000, engine.totalVolume());

        engine.tick(1);
        assertEquals(1_800, engine.liquid(chain[1]).amount());
        assertEquals(1_800, engine.liquid(chain[3]).amount());
        assertEquals(0, engine.liquid(chain[0]).amount());
        assertEquals(0, engine.liquid(chain[4]).amount());
        assertTrue(engine.inbox(chain[0]).isEmpty());
        assertTrue(engine.inbox(chain[4]).isEmpty());
        assertEquals(216_000, engine.totalVolume());

        engine.tick(2);
        assertEquals(208_800, engine.liquid(chain[2]).amount());
        assertEquals(900, engine.liquid(chain[1]).amount());
        assertEquals(900, engine.liquid(chain[3]).amount());
        assertEquals(1_800, engine.inbox(chain[1]).total().amount());
        assertEquals(1_800, engine.inbox(chain[3]).total().amount());
        assertEquals(900, engine.inbox(chain[0]).total().amount());
        assertEquals(900, engine.inbox(chain[4]).total().amount());
        assertEquals(216_000, engine.totalVolume());

        engine.tick(3);
        assertEquals(900, engine.liquid(chain[0]).amount());
        assertEquals(900, engine.liquid(chain[4]).amount());
        assertEquals(216_000, engine.totalVolume());
    }

    @Test
    void failedInboundApplicationKeepsThePackageAndTheAuditTotal() {
        UnitScale scale = UnitScale.DEFAULT;
        long capacity = scale.cellCapacity();
        UpdateEngine engine = engine(scale, A);
        engine.setLiquid(A, FluidCell.pure(capacity));
        engine.tick(0);
        assertFalse(engine.isDirty(A));

        engine.enqueue(A, Direction.WEST, FluidDelta.volume(1));
        assertEquals(capacity + 1, engine.totalVolume());
        assertThrows(IllegalArgumentException.class, () -> engine.tick(1));
        assertTrue(engine.hasPendingInbox(A));
        assertEquals(1, engine.inbox(A).total().amount());
        assertEquals(capacity, engine.liquid(A).amount());
        assertEquals(capacity + 1, engine.totalVolume());
        assertFalse(engine.isDirty(A));
    }

    @Test
    void afterOneCellFailsOnOddTickTheFollowingPendingCellsStillApplyLater() {
        UnitScale scale = UnitScale.DEFAULT;
        long capacity = scale.cellCapacity();
        CellPos c = new CellPos(1, 0, 1);
        UpdateEngine engine = engine(scale, A, B, c);
        engine.setLiquid(B, FluidCell.pure(capacity));

        engine.enqueue(B, Direction.WEST, FluidDelta.volume(3_600));
        engine.enqueue(c, Direction.WEST, FluidDelta.volume(1_000));
        assertThrows(IllegalArgumentException.class, () -> engine.tick(1));
        assertTrue(engine.hasPendingInbox(B));
        assertTrue(engine.hasPendingInbox(c));
        assertEquals(0, engine.liquid(c).amount());

        // 只修复 B 的容量；C 的合法包不能因更早的 B 失败而失效。
        engine.setLiquid(B, FluidCell.pure(capacity - 3_600));
        engine.tick(3);

        assertEquals(capacity, engine.liquid(B).amount());
        assertEquals(1_000, engine.liquid(c).amount());
        assertFalse(engine.hasPendingInbox(B));
        assertFalse(engine.hasPendingInbox(c));
        assertEquals(capacity + 1_000, engine.totalVolume());
    }

    @Test
    void aReceiverWithNegativePendingBalanceDoesNotGetAnOverflowingPositiveShipment() {
        UnitScale scale = UnitScale.DEFAULT;
        UpdateEngine engine = engine(scale, A, B);
        engine.setLiquid(A, FluidCell.pure(10_000));
        engine.setLiquid(B, FluidCell.pure(1_000));
        for (long tick = 0; tick <= 4; tick++) {
            engine.tick(tick);
        }
        assertEquals(5_500, engine.liquid(A).amount());
        assertEquals(5_500, engine.liquid(B).amount());
        assertTrue(engine.dirtyCells().isEmpty());

        // 一个逆向包足以让 B 入不敷出：偶数拍不能把它当成“有更多空位”继续灌。
        engine.enqueue(B, Direction.WEST, new FluidDelta(-10_000, Map.of()));
        engine.setLiquid(A, FluidCell.pure(10_000)); // 同时唤醒 A 与 B
        engine.tick(6);
        assertEquals(10_000, engine.liquid(A).amount());
        assertEquals(-10_000, engine.inbox(B).total().amount());
        assertEquals(5_500, engine.totalVolume());

        assertThrows(IllegalArgumentException.class, () -> engine.tick(7));
        assertEquals(5_500, engine.liquid(B).amount());
        assertTrue(engine.hasPendingInbox(B));
        assertEquals(-10_000, engine.inbox(B).total().amount());
    }

    @Test
    void phaseShiftConservesTotalAndWakesTheCell() {
        UnitScale scale = UnitScale.DEFAULT;
        long capacity = scale.cellCapacity();
        UpdateEngine engine = engine(scale, A);
        engine.setLiquid(A, FluidCell.pure(capacity));
        engine.tick(0);

        engine.phaseShift(A, Phase.LIQUID, Phase.SOLID, 3_600);
        assertEquals(capacity - 3_600, engine.liquid(A).amount());
        assertEquals(3_600, engine.requireCell(A).solid().amount());
        assertTrue(engine.isDirty(A));
        assertEquals(capacity, engine.totalVolume());
        engine.tick(2);
        assertEquals(capacity, engine.totalVolume());
        assertFalse(engine.isDirty(A));
    }

    @Test
    void snapshotsAreDeepAndRestoredEnginesContinueExactlyLikeTheOriginal() {
        UnitScale scale = UnitScale.DEFAULT;
        long capacity = scale.cellCapacity();
        UpdateEngine original = engine(scale, A, B);
        original.setLiquid(A, FluidCell.pure(capacity));
        original.setLiquid(B, FluidCell.empty());
        original.tick(0);

        UpdateSnapshot snapshot = original.snapshot();
        UpdateSnapshot independentCopy = original.snapshot();
        assertEquals(snapshot, independentCopy);
        CompoundTag encoded = SimulationNbtCodec.encode(snapshot);
        UpdateSnapshot decoded = SimulationNbtCodec.decode(encoded);
        assertEquals(snapshot, decoded);

        UpdateEngine restored = UpdateEngine.restore(decoded);
        assertEquals(snapshot, restored.snapshot());
        assertEquals(original.totalVolume(), restored.totalVolume());
        assertEquals(original.directionBit(A), restored.directionBit(A));
        assertEquals(original.isDirty(A), restored.isDirty(A));
        assertEquals(original.inbox(B), restored.inbox(B));

        original.tick(1);
        restored.tick(1);
        assertEquals(original.snapshot(), restored.snapshot());
        assertNotEquals(snapshot, original.snapshot());
        assertEquals(snapshot, independentCopy);
        assertEquals(3_600, restored.liquid(B).amount());
        assertEquals(capacity, restored.totalVolume());

        original.tick(2);
        restored.tick(2);
        assertEquals(original.snapshot(), restored.snapshot());
        original.tick(3);
        restored.tick(3);
        assertEquals(original.snapshot(), restored.snapshot());
        assertEquals(7_200, restored.liquid(B).amount());
        assertEquals(capacity, restored.totalVolume());
    }

    @Test
    void nbtRoundTripsPhasesDirectionsAndSignedDeltas() {
        UnitScale scale = UnitScale.of(2);
        UpdateEngine engine = engine(scale, A);
        engine.setPhase(A, Phase.LIQUID, FluidCell.of(1_000, Map.of(SALT, 200L, SUGAR, 30L)));
        engine.setPhase(A, Phase.SOLID, FluidCell.of(200, Map.of(SALT, 10L)));
        engine.setPhase(A, Phase.GAS, FluidCell.pure(50));
        engine.enqueue(A, Direction.NORTH, new FluidDelta(100, Map.of(SALT, 5L, SUGAR, 2L)));
        engine.enqueue(A, Direction.WEST, new FluidDelta(-30, Map.of(SALT, -1L)));
        engine.enqueue(A, Direction.WEST, new FluidDelta(-20, Map.of(SUGAR, -2L)));

        UpdateSnapshot snapshot = engine.snapshot();
        UpdateSnapshot decoded = SimulationNbtCodec.decode(SimulationNbtCodec.encode(snapshot));
        assertEquals(snapshot, decoded);
        assertEquals(snapshot, engine.snapshot());
        assertEquals(Set.of(Direction.NORTH, Direction.WEST), decoded.cells().get(A).inbox().batches().keySet());
        assertEquals(2, decoded.cells().get(A).inbox().batches(Direction.WEST).size());
        assertEquals(-30, decoded.cells().get(A).inbox().batches(Direction.WEST).get(0).amount());

        UpdateEngine restored = UpdateEngine.restore(decoded);
        assertEquals(snapshot, restored.snapshot());
        engine.tick(1);
        restored.tick(1);
        assertEquals(engine.snapshot(), restored.snapshot());
        assertEquals(engine.totalVolume(), restored.totalVolume());
        assertEquals(engine.totalSolute(SALT), restored.totalSolute(SALT));
        assertEquals(engine.totalSolute(SUGAR), restored.totalSolute(SUGAR));
    }
}
