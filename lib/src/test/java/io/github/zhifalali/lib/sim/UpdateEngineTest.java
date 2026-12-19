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
    private static final UnitScale[] SCALES = {
            UnitScale.ofBase(10, 1),
            UnitScale.ofBase(10, 2),
            UnitScale.ofBase(20, 1),
            UnitScale.ofBase(20, 2)
    };

    private static UpdateEngine engine(UnitScale scale, CellPos... positions) {
        UpdateEngine engine = new UpdateEngine(scale);
        for (CellPos position : positions) {
            engine.newCell(position, WATER);
        }
        return engine;
    }

    @Test
    void evenTickDispatchesAndOddTickAppliesOneHop() {
        for (UnitScale scale : SCALES) {
            long capacity = scale.cellCapacity();
            long step = scale.uPerLevel();
            UpdateEngine engine = engine(scale, A, B);
            engine.setLiquid(A, FluidCell.pure(capacity));
            engine.setLiquid(B, FluidCell.empty());

            engine.tick(0);
            assertEquals(capacity - step, engine.liquid(A).amount(), scale.toString());
            assertEquals(0, engine.liquid(B).amount(), scale.toString());
            assertEquals(List.of(FluidDelta.volume(step)), engine.inbox(B).batches(Direction.WEST), scale.toString());
            assertTrue(engine.inbox(A).isEmpty());
            assertTrue(engine.directionBit(A));
            assertFalse(engine.directionBit(B));
            assertTrue(engine.isDirty(A));
            assertFalse(engine.isDirty(B));
            assertEquals(capacity, engine.totalVolume());

            engine.tick(1);
            assertEquals(capacity - step, engine.liquid(A).amount());
            assertEquals(step, engine.liquid(B).amount());
            assertFalse(engine.hasPendingInbox(B));
            assertTrue(engine.isDirty(B));
            assertTrue(engine.isDirty(A));
            assertEquals(capacity, engine.totalVolume());

            engine.tick(2);
            assertEquals(capacity - 2 * step, engine.liquid(A).amount(), scale.toString());
            assertEquals(step, engine.liquid(B).amount());
            assertEquals(List.of(FluidDelta.volume(step)), engine.inbox(B).batches(Direction.WEST), scale.toString());
            assertEquals(capacity, engine.totalVolume());

            engine.tick(3);
            assertEquals(2 * step, engine.liquid(B).amount(), scale.toString());
            assertEquals(capacity, engine.totalVolume());
        }
    }

    @Test
    void twoCellsEqualiseWithoutDoubleCountingOrZeroPackets() {
        for (UnitScale scale : SCALES) {
            long step = scale.uPerLevel();
            long total = 3 * step;
            long half = step / 2;
            UpdateEngine engine = engine(scale, A, B);
            engine.setLiquid(A, FluidCell.pure(total));
            engine.setLiquid(B, FluidCell.empty());

            engine.tick(0);
            assertEquals(2 * step, engine.liquid(A).amount(), scale.toString());
            assertEquals(List.of(FluidDelta.volume(step)), engine.inbox(B).batches(Direction.WEST));
            assertTrue(engine.inbox(A).isEmpty());
            assertTrue(engine.directionBit(A));
            assertFalse(engine.directionBit(B));
            assertEquals(total, engine.totalVolume());

            engine.tick(1);
            assertEquals(step, engine.liquid(B).amount());
            assertEquals(total, engine.totalVolume());

            engine.tick(2);
            assertEquals(total - step - half, engine.liquid(A).amount(), scale.toString());
            assertEquals(List.of(FluidDelta.volume(half)), engine.inbox(B).batches(Direction.WEST));
            assertTrue(engine.inbox(A).isEmpty());
            assertFalse(engine.directionBit(A));
            assertEquals(total, engine.totalVolume());

            engine.tick(3);
            assertEquals(step + half, engine.liquid(B).amount(), scale.toString());
            assertEquals(total - step - half, engine.liquid(A).amount(), scale.toString());
            assertEquals(total, engine.totalVolume());

            engine.tick(4);
            assertEquals(total - step - half, engine.liquid(A).amount());
            assertEquals(total - step - half, engine.liquid(B).amount());
            assertTrue(engine.inbox(A).isEmpty());
            assertTrue(engine.inbox(B).isEmpty());
            assertTrue(engine.dirtyCells().isEmpty());
            assertEquals(total, engine.totalVolume());
        }
    }

    @Test
    void equalCellsDoNothingAndMissingOrDifferentSolventNeighboursAreIgnored() {
        for (UnitScale scale : SCALES) {
            long capacity = scale.cellCapacity();
            long half = capacity / 2;
            UpdateEngine equal = engine(scale, A);
            equal.setLiquid(A, FluidCell.pure(half));
            equal.tick(0);
            assertFalse(equal.directionBit(A));
            assertFalse(equal.isDirty(A));
            assertEquals(half, equal.totalVolume());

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
    }

    @Test
    void largerScaleUsesItsOwnLevelBudgetAndCapacity() {
        for (UnitScale scale : new UnitScale[]{UnitScale.of(2), UnitScale.ofBase(10, 2), UnitScale.ofBase(10, 3)}) {
            long capacity = scale.cellCapacity();
            long step = scale.uPerLevel();
            UpdateEngine engine = engine(scale, A, B);
            engine.setLiquid(A, FluidCell.pure(capacity));
            engine.setLiquid(B, FluidCell.empty());

            engine.tick(0);
            assertEquals(capacity - step, engine.liquid(A).amount(), scale.toString());
            assertEquals(List.of(FluidDelta.volume(step)), engine.inbox(B).batches(Direction.WEST));
            assertEquals(capacity, engine.totalVolume());

            engine.tick(1);
            assertEquals(step, engine.liquid(B).amount());
            assertEquals(capacity, engine.totalVolume());
        }
        UnitScale two = UnitScale.of(2);
        assertEquals(1_600, two.uPerLevel());
        assertEquals(64_000, two.cellCapacity());
    }

    @Test
    void shipmentCarriesSenderConcentrationAndReceiverAppliesItAuthoritatively() {
        for (UnitScale scale : SCALES) {
            long step = scale.uPerLevel();
            long total = 5 * step;
            UpdateEngine engine = engine(scale, A, B);
            engine.setLiquid(A, FluidCell.of(total, Map.of(SALT, step)));
            engine.setLiquid(B, FluidCell.empty());

            engine.tick(0);
            assertEquals(4 * step, engine.liquid(A).amount(), scale.toString());
            assertEquals(4 * step / 5, engine.liquid(A).solute(SALT), scale.toString());
            FluidDelta packageToB = engine.inbox(B).total();
            assertEquals(step, packageToB.amount());
            assertEquals(step / 5, packageToB.solute(SALT));
            assertEquals(step, engine.totalSolute(SALT));
            assertEquals(total, engine.totalVolume());

            engine.tick(1);
            assertEquals(step, engine.liquid(B).amount());
            assertEquals(step / 5, engine.liquid(B).solute(SALT));
            assertEquals(step, engine.totalSolute(SALT));
            assertEquals(total, engine.totalVolume());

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
    }

    @Test
    void signedAuthoritativePackagesCanAddOrRemoveAndKeepAuditTotalsInTransit() {
        for (UnitScale scale : SCALES) {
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
    }

    @Test
    void oppositeZeroSumPackagesClearWithoutDirtyingOrChangingThePhaseCell() {
        for (UnitScale scale : SCALES) {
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
    }

    @Test
    void waveTakesAtMostOneEdgePerTwoTicksAndNeverMintsVolume() {
        for (UnitScale scale : SCALES) {
            long cap = scale.cellCapacity();
            long step = scale.uPerLevel();
            CellPos[] chain = new CellPos[5];
            for (int x = 0; x < chain.length; x++) {
                chain[x] = new CellPos(x, 0, 0);
            }
            UpdateEngine engine = engine(scale, chain);
            engine.setLiquid(chain[2], FluidCell.pure(cap));

            engine.tick(0);
            assertEquals(step / 2, engine.inbox(chain[1]).total().amount(), scale.toString());
            assertEquals(step / 2, engine.inbox(chain[3]).total().amount());
            assertTrue(engine.inbox(chain[0]).isEmpty());
            assertTrue(engine.inbox(chain[4]).isEmpty());
            assertEquals(cap, engine.totalVolume());

            engine.tick(1);
            assertEquals(step / 2, engine.liquid(chain[1]).amount());
            assertEquals(step / 2, engine.liquid(chain[3]).amount());
            assertEquals(0, engine.liquid(chain[0]).amount());
            assertEquals(0, engine.liquid(chain[4]).amount());
            assertTrue(engine.inbox(chain[0]).isEmpty());
            assertTrue(engine.inbox(chain[4]).isEmpty());
            assertEquals(cap, engine.totalVolume());

            engine.tick(2);
            assertEquals(cap - 2 * step, engine.liquid(chain[2]).amount(), scale.toString());
            assertEquals(step / 4, engine.liquid(chain[1]).amount());
            assertEquals(step / 4, engine.liquid(chain[3]).amount());
            assertEquals(step / 2, engine.inbox(chain[1]).total().amount());
            assertEquals(step / 2, engine.inbox(chain[3]).total().amount());
            assertEquals(step / 4, engine.inbox(chain[0]).total().amount());
            assertEquals(step / 4, engine.inbox(chain[4]).total().amount());
            assertEquals(cap, engine.totalVolume());

            engine.tick(3);
            assertEquals(step / 4, engine.liquid(chain[0]).amount());
            assertEquals(step / 4, engine.liquid(chain[4]).amount());
            assertEquals(cap, engine.totalVolume());
        }
    }

    @Test
    void failedInboundApplicationKeepsThePackageAndTheAuditTotal() {
        for (UnitScale scale : SCALES) {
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
    }

    @Test
    void afterOneCellFailsOnOddTickTheFollowingPendingCellsStillApplyLater() {
        for (UnitScale scale : SCALES) {
            long capacity = scale.cellCapacity();
            long step = scale.uPerLevel();
            long small = 100;
            CellPos c = new CellPos(1, 0, 1);
            UpdateEngine engine = engine(scale, A, B, c);
            engine.setLiquid(B, FluidCell.pure(capacity));

            engine.enqueue(B, Direction.WEST, FluidDelta.volume(step));
            engine.enqueue(c, Direction.WEST, FluidDelta.volume(small));
            assertThrows(IllegalArgumentException.class, () -> engine.tick(1));
            assertTrue(engine.hasPendingInbox(B));
            assertTrue(engine.hasPendingInbox(c));
            assertEquals(0, engine.liquid(c).amount());

            // 只修复 B 的容量；C 的合法包不能因更早的 B 失败而失效。
            engine.setLiquid(B, FluidCell.pure(capacity - step));
            engine.tick(3);

            assertEquals(capacity, engine.liquid(B).amount(), scale.toString());
            assertEquals(small, engine.liquid(c).amount());
            assertFalse(engine.hasPendingInbox(B));
            assertFalse(engine.hasPendingInbox(c));
            assertEquals(capacity + small, engine.totalVolume());
        }
    }

    @Test
    void aReceiverWithNegativePendingBalanceDoesNotGetAnOverflowingPositiveShipment() {
        // 该用例保留旧 volume 口径（side=60，capacity=216,000，step=3,600），用 B=20、S=3 取得同一量纲。
        UnitScale scale = UnitScale.ofBase(20, 3);
        assertEquals(216_000, scale.cellCapacity());
        assertEquals(3_600, scale.uPerLevel());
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
        for (UnitScale scale : SCALES) {
            long capacity = scale.cellCapacity();
            long step = scale.uPerLevel();
            UpdateEngine engine = engine(scale, A);
            engine.setLiquid(A, FluidCell.pure(capacity));
            engine.tick(0);

            engine.phaseShift(A, Phase.LIQUID, Phase.SOLID, step);
            assertEquals(capacity - step, engine.liquid(A).amount(), scale.toString());
            assertEquals(step, engine.requireCell(A).solid().amount());
            assertTrue(engine.isDirty(A));
            assertEquals(capacity, engine.totalVolume());
            engine.tick(2);
            assertEquals(capacity, engine.totalVolume());
            assertFalse(engine.isDirty(A));
        }
    }

    @Test
    void snapshotsAreDeepAndRestoredEnginesContinueExactlyLikeTheOriginal() {
        for (UnitScale scale : SCALES) {
            long capacity = scale.cellCapacity();
            long step = scale.uPerLevel();
            UpdateEngine original = engine(scale, A, B);
            original.setLiquid(A, FluidCell.pure(capacity));
            original.setLiquid(B, FluidCell.empty());
            original.tick(0);

            UpdateSnapshot snapshot = original.snapshot();
            assertEquals(scale.baseSide(), snapshot.unitBaseSide());
            UpdateSnapshot independentCopy = original.snapshot();
            assertEquals(snapshot, independentCopy);
            CompoundTag encoded = SimulationNbtCodec.encode(snapshot);
            UpdateSnapshot decoded = SimulationNbtCodec.decode(encoded);
            assertEquals(snapshot, decoded);

            UpdateEngine restored = UpdateEngine.restore(decoded);
            assertEquals(scale, restored.scale());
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
            assertEquals(step, restored.liquid(B).amount(), scale.toString());
            assertEquals(capacity, restored.totalVolume());

            original.tick(2);
            restored.tick(2);
            assertEquals(original.snapshot(), restored.snapshot());
            original.tick(3);
            restored.tick(3);
            assertEquals(original.snapshot(), restored.snapshot());
            assertEquals(2 * step, restored.liquid(B).amount(), scale.toString());
            assertEquals(capacity, restored.totalVolume());
        }
    }

    @Test
    void nbtRoundTripsPhasesDirectionsAndSignedDeltas() {
        for (UnitScale scale : new UnitScale[]{UnitScale.of(2), UnitScale.ofBase(10, 2)}) {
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
}
