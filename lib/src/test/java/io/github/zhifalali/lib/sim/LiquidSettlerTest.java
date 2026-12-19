package io.github.zhifalali.lib.sim;

import io.github.zhifalali.lib.Config;
import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.LiquidSettler.Round;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** R17 纯液体竖直沉降：手算样本、逐项取整、跨度/整列密度域、收敛、反向重力与守恒。 */
class LiquidSettlerTest {

    /** 四格样本的密度 d1..d4（比较只用相对大小，仍用 double 走实际配置路径）。 */
    private static final Map<String, Double> DENSITIES = Map.of(
            "d1", 1.0D, "d2", 2.0D, "d3", 3.0D, "d4", 4.0D);

    private static final LiquidComposition EMPTY = LiquidComposition.empty();

    /**
     * 四格测试数组沿用任务书的列序：每行 d4,d3,d2,d1（密度降序），行序顶 → 底。
     * 这只是展示顺序；内部组成始终按组分 id 保存，不把密度写进质量账。
     */
    private static List<LiquidComposition> columnByDensityDescending(long[][] rows) {
        List<LiquidComposition> result = new ArrayList<>(rows.length);
        for (long[] row : rows) {
            assertEquals(4, row.length, "sample row needs d4,d3,d2,d1");
            TreeMap<String, Long> amounts = new TreeMap<>();
            if (row[0] > 0) amounts.put("d4", row[0]);
            if (row[1] > 0) amounts.put("d3", row[1]);
            if (row[2] > 0) amounts.put("d2", row[2]);
            if (row[3] > 0) amounts.put("d1", row[3]);
            result.add(LiquidComposition.of(amounts));
        }
        return result;
    }

    private static long[][] matrixByDensityDescending(Round round) {
        long[][] result = new long[round.cells().size()][4];
        for (int i = 0; i < result.length; i++) {
            LiquidComposition cell = round.cells().get(i);
            result[i][0] = cell.amountOf("d4");
            result[i][1] = cell.amountOf("d3");
            result[i][2] = cell.amountOf("d2");
            result[i][3] = cell.amountOf("d1");
        }
        return result;
    }

    private static void assertMatrixByDensityDescending(long[][] expected, Round actual) {
        long[][] actualMatrix = matrixByDensityDescending(actual);
        assertEquals(expected.length, actualMatrix.length, "cell count");
        for (int i = 0; i < expected.length; i++) {
            assertArrayEquals(expected[i], actualMatrix[i], "row (top->bottom index) " + i);
        }
    }

    private static List<LiquidComposition> fourCellInitial() {
        // 顶格纯 d4，往下 d3、d2，底格纯 d1；重在上、轻在下。
        return columnByDensityDescending(new long[][]{
                {100, 0, 0, 0},
                {0, 100, 0, 0},
                {0, 0, 100, 0},
                {0, 0, 0, 100}
        });
    }

    private static Round fourCellRound(int roundNumber) {
        List<LiquidComposition> cells = fourCellInitial();
        Round round = null;
        for (int i = 0; i < roundNumber; i++) {
            round = LiquidSettler.plan(cells, DENSITIES);
            cells = round.cells();
        }
        return round;
    }

    @Test
    void fourCellRoundOneMatchesHandComputedR1() {
        List<LiquidComposition> initial = fourCellInitial();
        Round first = LiquidSettler.plan(initial, DENSITIES);

        assertMatrixByDensityDescending(new long[][]{
                {83, 17, 0, 0},
                {17, 58, 25, 0},
                {0, 25, 58, 17},
                {0, 0, 17, 83}
        }, first);
        assertTrue(first.changed());
        assertEquals(59L, first.exchangedUnits());
        assertEquals(3, first.exchanges().size());
        assertEquals(new LiquidSettler.Exchange(0, "d4", "d3", 17L, true), first.exchanges().get(0));
        assertEquals(new LiquidSettler.Exchange(1, "d3", "d2", 25L, true), first.exchanges().get(1));
        assertEquals(new LiquidSettler.Exchange(2, "d2", "d1", 17L, true), first.exchanges().get(2));
        assertEquals(initial, fourCellInitial(), "planner must not mutate input compositions");
    }

    @Test
    void fourCellRoundTwoMatchesCorrectedHandMatrix() {
        // 按 R17 公式与逐项取整，R2 的第二行是 d4=26,d3=30,d2=26,d1=18，
        // 第三行是 d4=18,d3=26,d2=30,d1=26；d3/d2 与旧误写互换会破坏逐项手算与守恒路径。
        Round second = fourCellRound(2);
        assertMatrixByDensityDescending(new long[][]{
                {56, 27, 17, 0},
                {26, 30, 26, 18},
                {18, 26, 30, 26},
                {0, 17, 27, 56}
        }, second);
        assertTrue(second.changed());
        assertEquals(12, second.exchanges().size());
        // R2 第 2 格 d3=58−14+4−15−6+3=30，d2=25−13−4+15+6−3=26，d1=9+6+3=18。
        LiquidComposition secondCell = second.cells().get(1);
        assertEquals(30L, secondCell.amountOf("d3"));
        assertEquals(26L, secondCell.amountOf("d2"));
        assertEquals(18L, secondCell.amountOf("d1"));
    }

    @Test
    void perPairRoundingHappensBeforeSummation() {
        // R1 → R2，顶格 d4=83 对下格 d3=58、d2=25 两对分别 Δ=14、Δ=13。
        // 若先把未取整份额相加再四舍五入（或只在最后求和取整）会得到 26，不是逐项求和 27。
        List<LiquidComposition> afterR1 = fourCellRound(1).cells();
        Round second = LiquidSettler.plan(afterR1, DENSITIES);
        List<Long> d4Flows = second.exchanges().stream()
                .filter(e -> e.boundary() == 0 && e.heavyId().equals("d4"))
                .map(LiquidSettler.Exchange::units)
                .sorted()
                .toList();
        assertEquals(List.of(13L, 14L), d4Flows);
        assertEquals(27L, d4Flows.stream().mapToLong(Long::longValue).sum());
        assertEquals(56L, second.cells().get(0).amountOf("d4"), "83 - (14 + 13)");
        assertEquals(27L, second.cells().get(0).amountOf("d3"));
        assertEquals(17L, second.cells().get(0).amountOf("d2"));
    }

    @Test
    void densityDomainUsesWholeColumnNotAdjacentPair() {
        // 三格纯 d4/d3/d1：D={1,3,4}。上边界 d4→d3：share(d4)=round(100*1/4)=25，
        // share(d3)=round(100/3)=33，Δ=25；只看相邻两格 D={3,4} 会错得 Δ=100。
        List<LiquidComposition> column = columnByDensityDescending(new long[][]{
                {100, 0, 0, 0},
                {0, 100, 0, 0},
                {0, 0, 0, 100}
        });
        Round round = LiquidSettler.plan(column, DENSITIES);
        LiquidSettler.Exchange top = round.exchanges().stream()
                .filter(e -> e.boundary() == 0).findFirst().orElseThrow();
        assertEquals("d4", top.heavyId());
        assertEquals("d3", top.lightId());
        assertEquals(25L, top.units());
        assertEquals(1, round.exchanges().stream().filter(e -> e.boundary() == 0).count());
    }

    @Test
    void densityDomainIsSetSoEqualDensitiesCountOnce() {
        // D={1,2,3} 而不是多重集 {1,2,3,3}。顶格 rho2=100 对中格 rho1=100：
        // den(2)=|1-2|+0+|3-2|=2，share(重)=round(100/2)=50；
        // den(1)=|2-1|+|3-1|=3，share(轻)=round(100/3)=33，Δ=33。
        // 若把底部两个 rho=3 的组分各计一次，分母变大，会错得 Δ=25。
        Map<String, Double> densities = Map.of(
                "axis2", 2.0D, "light1", 1.0D, "heavy3a", 3.0D, "heavy3b", 3.0D);
        LiquidComposition bottom = LiquidComposition.of(new TreeMap<>(Map.of("heavy3a", 50L, "heavy3b", 50L)));
        List<LiquidComposition> column = List.of(
                LiquidComposition.of("axis2", 100),
                LiquidComposition.of("light1", 100),
                bottom);
        Round round = LiquidSettler.plan(column, densities);
        assertEquals(33L, round.cells().get(0).amountOf("light1"));
        assertEquals(67L, round.cells().get(0).amountOf("axis2"));
        assertEquals(33L, round.exchanges().get(0).units());
        assertEquals(1, round.exchanges().size());
    }

    @Test
    void shareRoundsHalfUpPerPair() {
        // D={1,2,3}。顶格 rho2=5，中格 rho1=10，底格 rho3=100。
        // den(2)=|1-2|+|3-2|=2；share(顶)=round(5*1/2)=round(2.5)=3（half-up，非银行家舍入）。
        // den(1)=|2-1|+|3-1|=3；share(中)=round(10/3)=3；Δ=min(3,3)=3。
        Map<String, Double> densities = Map.of("rho2", 2.0D, "rho1", 1.0D, "rho3", 3.0D);
        List<LiquidComposition> column = List.of(
                LiquidComposition.of("rho2", 5),
                LiquidComposition.of("rho1", 10),
                LiquidComposition.of("rho3", 100));
        Round round = LiquidSettler.plan(column, densities);
        assertEquals(3L, round.exchanges().get(0).units());
        assertEquals(2L, round.cells().get(0).amountOf("rho2"));
        assertEquals(3L, round.cells().get(0).amountOf("rho1"));
        assertEquals(3L, round.cells().get(1).amountOf("rho2"));
        assertEquals(7L, round.cells().get(1).amountOf("rho1"));
        assertEquals(100L, round.cells().get(2).amountOf("rho3"), "底格没有可上浮的轻侧配对");
    }

    @Test
    void noAverageDensityEarlyStopWhenHeavyPairsStillMove() {
        // 上格平均密度 1.3 < 下格 1.5；若按平均密度判稳会提前停。
        // D={1,2,4}：上格 d4=10 分别对下格 d2=50、d1=50 交换 Δ=4、Δ=6，合计恰好 10。
        LiquidComposition upper = LiquidComposition.of(new TreeMap<>(Map.of("d4", 10L, "d1", 90L)));
        LiquidComposition lower = LiquidComposition.of(new TreeMap<>(Map.of("d2", 50L, "d1", 50L)));
        double upperAverage = (4.0D * 10 + 1.0D * 90) / 100.0D;
        double lowerAverage = (2.0D * 50 + 1.0D * 50) / 100.0D;
        assertTrue(upperAverage < lowerAverage);
        assertEquals(1.3D, upperAverage, 1e-12);
        assertEquals(1.5D, lowerAverage, 1e-12);

        Round round = LiquidSettler.plan(List.of(upper, lower), DENSITIES);
        assertTrue(round.changed(), "逐对仍有 Δ>0，不能因平均密度稳定而停");
        assertEquals(List.of(4L, 6L), round.exchanges().stream().map(LiquidSettler.Exchange::units).sorted().toList());
        assertEquals(0L, round.cells().get(0).amountOf("d4"));
        assertEquals(4L, round.cells().get(0).amountOf("d2"));
        assertEquals(96L, round.cells().get(0).amountOf("d1"));
        assertEquals(10L, round.cells().get(1).amountOf("d4"));
        assertEquals(46L, round.cells().get(1).amountOf("d2"));
        assertEquals(44L, round.cells().get(1).amountOf("d1"));
        assertEquals(100L, round.cells().get(0).total());
        assertEquals(100L, round.cells().get(1).total());
    }

    @Test
    void fortyRoundsConvergeToTwoPercentResidualAndConserveMass() {
        List<LiquidComposition> cells = fourCellInitial();
        for (int roundNumber = 1; roundNumber <= 40; roundNumber++) {
            Round round = LiquidSettler.plan(cells, DENSITIES);
            cells = round.cells();

            if (roundNumber == 3) {
                // R3–R4 翻越副作用保留：d4 越过中间格、d1 一步跨两格。
                assertMatrixByDensityDescending(new long[][]{
                        {26, 22, 34, 18},
                        {30, 22, 22, 26},
                        {26, 22, 22, 30},
                        {18, 34, 22, 26}
                }, round);
            } else if (roundNumber == 4) {
                assertMatrixByDensityDescending(new long[][]{
                        {0, 11, 45, 44},
                        {26, 22, 22, 30},
                        {30, 22, 22, 26},
                        {44, 45, 11, 0}
                }, round);
            } else if (roundNumber == 20) {
                assertMatrixByDensityDescending(new long[][]{
                        {0, 0, 2, 98},
                        {0, 1, 97, 2},
                        {2, 97, 1, 0},
                        {98, 2, 0, 0}
                }, round);
                assertTrue(round.changed(), "第 20 轮的微小份额仍需结算，不能按近似判稳");
            } else if (roundNumber >= 21) {
                assertFalse(round.changed(), "第 " + roundNumber + " 轮起全部配对 Δ=0");
                assertTrue(round.exchanges().isEmpty());
                assertEquals(0L, round.exchangedUnits());
            }

            // 每轮每格总量 100；每个组分全列总量 100；组成模型本身拒绝负量。
            assertEquals(4, cells.size());
            for (LiquidComposition cell : cells) {
                assertEquals(100L, cell.total(), "cell total at round " + roundNumber);
                for (String id : cell.amounts().keySet()) {
                    assertTrue(DENSITIES.containsKey(id) && cell.amountOf(id) > 0L);
                }
            }
            for (String id : DENSITIES.keySet()) {
                long total = 0L;
                for (LiquidComposition cell : cells) {
                    total = Math.addExact(total, cell.amountOf(id));
                }
                assertEquals(100L, total, id + " total at round " + roundNumber);
            }
        }
        Round stableCheck = LiquidSettler.plan(cells, DENSITIES);
        assertFalse(stableCheck.changed());
        assertMatrixByDensityDescending(new long[][]{
                {0, 0, 2, 98},
                {0, 1, 97, 2},
                {2, 97, 1, 0},
                {98, 2, 0, 0}
        }, stableCheck);
        // 40 轮残差：顶格 98 d1 / 2 d2，仅 2% 轻组分未沉到底，按任务书作为自由扩散接受。
        assertEquals(2L, cells.get(0).amountOf("d2"));
        assertEquals(98L, cells.get(0).amountOf("d1"));
    }

    @Test
    void stableEmptyOrEqualDensityColumnsProduceNoExchange() {
        List<LiquidComposition> alreadyLayered = columnByDensityDescending(new long[][]{
                {0, 0, 0, 100},
                {100, 0, 0, 0}
        });
        Round stable = LiquidSettler.plan(alreadyLayered, DENSITIES);
        assertFalse(stable.changed());
        assertEquals(0L, stable.exchangedUnits());
        assertTrue(stable.exchanges().isEmpty());
        assertEquals(alreadyLayered, stable.cells());

        Round single = LiquidSettler.plan(List.of(LiquidComposition.of("d4", 100)), DENSITIES);
        assertFalse(single.changed());
        assertEquals(List.of(LiquidComposition.of("d4", 100)), single.cells());

        Round none = LiquidSettler.plan(List.of(), DENSITIES);
        assertFalse(none.changed());
        assertTrue(none.cells().isEmpty());

        // 两个不同组分密度相同：不存在 ρh>ρl 的重/轻配对，不能交换。
        List<LiquidComposition> isoDense = List.of(
                LiquidComposition.of("oilA", 100), LiquidComposition.of("oilB", 100));
        Round equal = LiquidSettler.plan(isoDense, Map.of("oilA", 1000.0D, "oilB", 1000.0D));
        assertFalse(equal.changed());
        assertEquals(isoDense, equal.cells());
    }

    @Test
    void gravityScaleZeroDisablesLayering() {
        List<LiquidComposition> initial = fourCellInitial();
        Round round = LiquidSettler.plan(initial, DENSITIES, 0.0D);
        assertFalse(round.changed());
        assertEquals(0L, round.exchangedUnits());
        assertTrue(round.exchanges().isEmpty());
        assertEquals(initial, round.cells());
    }

    @Test
    void gravityScaleNegativeReversesAndFractionScalesLinearly() {
        Map<String, Double> densities = Map.of("light", 1.0D, "heavy", 4.0D);
        List<LiquidComposition> stableNormal = List.of(
                LiquidComposition.of("light", 100), LiquidComposition.of("heavy", 100));

        // kg=-1：重侧在下也反向浮上；交换量用 |kg|=1。D={1,4}，两个分母均为 3，份额 100。
        Round flip = LiquidSettler.plan(stableNormal, densities, -1.0D);
        assertTrue(flip.changed());
        assertEquals(new LiquidSettler.Exchange(0, "heavy", "light", 100L, false), flip.exchanges().get(0));
        assertEquals(100L, flip.cells().get(0).amountOf("heavy"));
        assertEquals(0L, flip.cells().get(0).amountOf("light"));
        assertEquals(100L, flip.cells().get(1).amountOf("light"));
        assertEquals(0L, flip.cells().get(1).amountOf("heavy"));

        // kg=-0.5：重上浮量 round(0.5*100)=50，线性放慢。
        Round half = LiquidSettler.plan(stableNormal, densities, -0.5D);
        assertEquals(new LiquidSettler.Exchange(0, "heavy", "light", 50L, false), half.exchanges().get(0));
        assertEquals(50L, half.cells().get(0).amountOf("heavy"));
        assertEquals(50L, half.cells().get(0).amountOf("light"));
        assertEquals(50L, half.cells().get(1).amountOf("heavy"));
        assertEquals(50L, half.cells().get(1).amountOf("light"));
        assertEquals(100L, half.cells().get(0).total());
        assertEquals(100L, half.cells().get(1).total());

        // kg=+0.5：正常方向但每轮只换一半。
        List<LiquidComposition> unstableNormal = List.of(
                LiquidComposition.of("heavy", 100), LiquidComposition.of("light", 100));
        Round slow = LiquidSettler.plan(unstableNormal, densities, 0.5D);
        assertEquals(new LiquidSettler.Exchange(0, "heavy", "light", 50L, true), slow.exchanges().get(0));
        assertEquals(50L, slow.cells().get(0).amountOf("heavy"));
        assertEquals(50L, slow.cells().get(1).amountOf("heavy"));

        // kg=-1 时已经是轻上重下的排列稳定，不再交换。
        Round settled = LiquidSettler.plan(stableNormal, densities, 1.0D);
        assertFalse(settled.changed());
    }

    @Test
    void twoLayerRealDensitiesSwapFullAtCapacity() {
        // 该用例的解析期望按 216,000 u 的整格写出；LiquidSettler 本身与量纲无关。
        long capacity = 216_000L;
        String water = "zhifalali:water";
        String heavyWater = "zhifalali:heavy_water";
        Map<String, Double> densities = Map.of(water, 1000.0D, heavyWater, 1105.0D);
        List<LiquidComposition> column = List.of(
                LiquidComposition.of(heavyWater, capacity),
                LiquidComposition.of(water, capacity));

        Round round = LiquidSettler.plan(column, densities);
        assertTrue(round.changed());
        assertEquals(1, round.exchanges().size());
        assertEquals(heavyWater, round.exchanges().get(0).heavyId());
        assertEquals(capacity, round.exchanges().get(0).units());
        assertEquals(capacity, round.exchangedUnits());
        assertEquals(LiquidComposition.of(water, capacity), round.cells().get(0));
        assertEquals(LiquidComposition.of(heavyWater, capacity), round.cells().get(1));
        assertEquals(water, round.cells().get(0).amounts().keySet().iterator().next());
        assertEquals(heavyWater, round.cells().get(1).amounts().keySet().iterator().next());
        assertEquals(2L * capacity, round.cells().stream().mapToLong(LiquidComposition::total).sum());

        Round again = LiquidSettler.plan(round.cells(), densities);
        assertFalse(again.changed());
        assertEquals(round.cells(), again.cells());
    }

    @Test
    void twoLayerSwapsFullAtBothBaseCapacities() {
        String water = "zhifalali:water";
        String heavyWater = "zhifalali:heavy_water";
        Map<String, Double> densities = Map.of(water, 1000.0D, heavyWater, 1105.0D);
        for (UnitScale scale : new UnitScale[]{UnitScale.ofBase(10, 1), UnitScale.ofBase(20, 1), UnitScale.of(2)}) {
            long capacity = scale.cellCapacity();
            List<LiquidComposition> column = List.of(
                    LiquidComposition.of(heavyWater, capacity),
                    LiquidComposition.of(water, capacity));
            Round round = LiquidSettler.plan(column, densities);
            assertTrue(round.changed(), scale.toString());
            assertEquals(1, round.exchanges().size(), scale.toString());
            assertEquals(capacity, round.exchanges().get(0).units(), scale.toString());
            assertEquals(LiquidComposition.of(water, capacity), round.cells().get(0), scale.toString());
            assertEquals(LiquidComposition.of(heavyWater, capacity), round.cells().get(1), scale.toString());
        }
    }

    @Test
    void realDensityThreeLayerSettlesAndConservesEveryComponent() {
        long capacity = 216_000L;
        String ethanol = "zhifalali:ethanol";
        String water = "zhifalali:water";
        String heavyWater = "zhifalali:heavy_water";
        Map<String, Double> densities = Map.of(
                ethanol, 789.0D, water, 1000.0D, heavyWater, 1105.0D);
        List<LiquidComposition> column = List.of(
                LiquidComposition.of(heavyWater, capacity),
                LiquidComposition.of(water, capacity),
                LiquidComposition.of(ethanol, capacity));

        // D={789,1000,1105}。
        // 上边界 rho1105→rho1000：分母 105+316=421，重侧份额 round(216000*105/421)=53872；
        // 下边界 rho1000→rho789：轻侧份额 round(216000*211/527)=86482，为重下边界实际 Δ。
        Round round = LiquidSettler.plan(column, densities);
        assertTrue(round.changed());
        assertEquals(2, round.exchanges().size());
        assertEquals(53_872L, round.exchanges().get(0).units());
        assertEquals(86_482L, round.exchanges().get(1).units());
        assertEquals(140_354L, round.exchangedUnits());

        List<LiquidComposition> cells = round.cells();
        assertEquals(LiquidComposition.of(new TreeMap<>(Map.of(heavyWater, 162_128L, water, 53_872L))), cells.get(0));
        assertEquals(LiquidComposition.of(new TreeMap<>(Map.of(
                heavyWater, 53_872L, water, 75_646L, ethanol, 86_482L))), cells.get(1));
        assertEquals(LiquidComposition.of(new TreeMap<>(Map.of(water, 86_482L, ethanol, 129_518L))), cells.get(2));
        for (LiquidComposition cell : cells) {
            assertEquals(capacity, cell.total(), "cell total");
        }
        for (String id : List.of(ethanol, water, heavyWater)) {
            long total = cells.stream().mapToLong(cell -> cell.amountOf(id)).sum();
            assertEquals(capacity, total, id + " total after one round");
        }
    }

    @Test
    void threeByThreeByThreeSinglePointPulseSettlesVerticallyAndConservesMass() {
        // 3×3×3 初态（同 R19 早期原型的单点脉冲）：27 格全满 216,000 u，26 格纯 a(ρ=1)，
        // 顶层中心 (x=1,z=1) 纯 d(ρ=4)。纯竖直：每拍对 9 条顶→底竖列同时规划再合并结果。
        long capacity = 216_000L;
        Map<String, Double> densities = Map.of("a", 1.0D, "d", 4.0D);
        LiquidComposition pureA = LiquidComposition.of("a", capacity);
        LiquidComposition pureD = LiquidComposition.of("d", capacity);
        LiquidComposition[][][] grid = new LiquidComposition[3][3][3];
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                for (int depth = 0; depth < 3; depth++) {
                    // depth 0=顶层，1=中层，2=底层。
                    grid[x][z][depth] = pureA;
                }
            }
        }
        grid[1][1][0] = pureD;

        List<LiquidSettler.Exchange> allExchanges = new ArrayList<>();
        long allExchangedUnits = 0L;
        int nonzeroRounds = 0;
        for (int roundNumber = 1; roundNumber <= 10; roundNumber++) {
            LiquidComposition[][][] next = new LiquidComposition[3][3][3];
            int exchangesThisRound = 0;
            long unitsThisRound = 0L;
            for (int x = 0; x < 3; x++) {
                for (int z = 0; z < 3; z++) {
                    List<LiquidComposition> column = List.of(
                            grid[x][z][0], grid[x][z][1], grid[x][z][2]);
                    Round round = LiquidSettler.plan(column, densities);
                    for (int depth = 0; depth < 3; depth++) {
                        next[x][z][depth] = round.cells().get(depth);
                    }
                    exchangesThisRound += round.exchanges().size();
                    unitsThisRound = Math.addExact(unitsThisRound, round.exchangedUnits());
                    allExchanges.addAll(round.exchanges());
                }
            }
            grid = next;
            allExchangedUnits = Math.addExact(allExchangedUnits, unitsThisRound);

            // D={a,d}={1,4}；两密度等量份额为整格，完整交换一对纯组分。
            // 第 1 拍 d：顶层中心 → 中层中心；第 2 拍 d：中层中心 → 底层中心；第 3 拍起零更新。
            int expectedDDepth = roundNumber == 1 ? 1 : 2;
            boolean expectChange = roundNumber <= 2;
            if (expectChange) {
                nonzeroRounds++;
                assertEquals(1, exchangesThisRound, "only the centre column moves at round " + roundNumber);
                assertEquals(capacity, unitsThisRound);
                assertTrue(grid[1][1][expectedDDepth].amountOf("d") == capacity);
            } else {
                assertEquals(0, exchangesThisRound, "round " + roundNumber + " must be a zero-update round");
                assertEquals(0L, unitsThisRound);
                assertTrue(grid[1][1][2].amountOf("d") == capacity);
            }

            long totalA = 0L;
            long totalD = 0L;
            int dCells = 0;
            for (int x = 0; x < 3; x++) {
                for (int z = 0; z < 3; z++) {
                    for (int depth = 0; depth < 3; depth++) {
                        LiquidComposition cell = grid[x][z][depth];
                        assertEquals(capacity, cell.total(), "each cell stays full at round " + roundNumber);
                        long a = cell.amountOf("a");
                        long d = cell.amountOf("d");
                        assertTrue(a >= 0L && d >= 0L && a + d == capacity);
                        totalA = Math.addExact(totalA, a);
                        totalD = Math.addExact(totalD, d);
                        if (d > 0L) {
                            dCells++;
                            assertEquals(1, x, "no horizontal transport");
                            assertEquals(1, z, "no horizontal transport");
                            assertEquals(expectedDDepth, depth, "d only advances downward one cell per round");
                            assertEquals(capacity, d, "invariant: one pure d cell");
                        }
                    }
                }
            }
            assertEquals(1, dCells);
            assertEquals(26L * capacity, totalA, "component a conserved at round " + roundNumber);
            assertEquals(capacity, totalD, "component d conserved at round " + roundNumber);
            assertEquals(27L * capacity, Math.addExact(totalA, totalD), "world total conserved");
            assertTrue(grid[0][0][0] == pureA || grid[0][0][0].equals(pureA), "untouched columns remain pure a");
            if (roundNumber == 1) {
                assertEquals(pureA, grid[1][1][0], "top centre after one round");
                assertEquals(pureD, grid[1][1][1], "d moved to middle centre");
                assertEquals(pureA, grid[1][1][2]);
            } else if (roundNumber == 2) {
                assertEquals(pureA, grid[1][1][0]);
                assertEquals(pureA, grid[1][1][1]);
                assertEquals(pureD, grid[1][1][2], "d reached bottom centre");
            }
        }
        assertEquals(2, nonzeroRounds, "pulse settles in two rounds, third round is zero-update");
        assertEquals(2, allExchanges.size(), "two actual pairwise exchanges, one per moving round");
        assertEquals(2L * capacity, allExchangedUnits);
        assertEquals(1, allExchanges.stream().filter(e -> e.boundary() == 0 && e.units() == capacity).count());
        assertEquals(1, allExchanges.stream().filter(e -> e.boundary() == 1 && e.units() == capacity).count());
        for (LiquidSettler.Exchange exchange : allExchanges) {
            assertEquals("d", exchange.heavyId());
            assertEquals("a", exchange.lightId());
            assertTrue(exchange.heavyMovesDown());
            assertEquals(capacity, exchange.units());
        }
    }

    @Test
    void compositionNormalizesZeroAndIsImmutable() {
        HashMap<String, Long> mutable = new HashMap<>();
        mutable.put("beta", 2L);
        mutable.put("alpha", 3L);
        mutable.put("zero", 0L);
        LiquidComposition composition = LiquidComposition.of(mutable);
        mutable.put("gamma", 100L);

        assertEquals(List.of("alpha", "beta"), new ArrayList<>(composition.amounts().keySet()));
        assertEquals(Map.of("alpha", 3L, "beta", 2L), composition.amounts());
        assertEquals(5L, composition.total());
        assertEquals(3L, composition.amountOf("alpha"));
        assertEquals(0L, composition.amountOf("zero"));
        assertEquals(0L, composition.amountOf("missing"));
        assertFalse(composition.isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> composition.amounts().put("x", 1L));
        assertEquals(EMPTY, LiquidComposition.of("zero", 0));
        assertTrue(LiquidComposition.of("zero", 0).isEmpty());
        assertTrue(EMPTY.total() == 0L && EMPTY.amounts().isEmpty());
    }

    @Test
    void invalidInputsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> LiquidComposition.of("d1", -1L));
        assertThrows(IllegalArgumentException.class, () -> LiquidComposition.of(" ", 1L));
        assertThrows(NullPointerException.class, () -> LiquidComposition.of(null, 1L));
        HashMap<String, Long> negative = new HashMap<>();
        negative.put("d1", -2L);
        assertThrows(IllegalArgumentException.class, () -> LiquidComposition.of(negative));
        HashMap<String, Long> nullAmount = new HashMap<>();
        nullAmount.put("d1", null);
        assertThrows(NullPointerException.class, () -> LiquidComposition.of(nullAmount));
        assertThrows(NullPointerException.class, () -> LiquidComposition.empty().amountOf(null));

        List<LiquidComposition> column = columnByDensityDescending(new long[][]{
                {100, 0, 0, 0},
                {0, 0, 0, 100}
        });
        for (double badGravity : new double[]{1.0001D, -1.0001D, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class,
                    () -> LiquidSettler.plan(column, DENSITIES, badGravity),
                    "gravityScale=" + badGravity);
        }
        assertThrows(IllegalArgumentException.class,
                () -> LiquidSettler.plan(column, Map.of("d4", 4.0D), 1.0D), "missing d1 density");
        for (double badDensity : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -1.0D}) {
            Map<String, Double> badDensities = new HashMap<>(DENSITIES);
            badDensities.put("d1", badDensity);
            assertThrows(IllegalArgumentException.class,
                    () -> LiquidSettler.plan(column, badDensities, 1.0D), "density=" + badDensity);
        }
        assertThrows(IllegalArgumentException.class,
                () -> new LiquidSettler.Exchange(-1, "d4", "d1", 1L, true));
        assertThrows(IllegalArgumentException.class,
                () -> new LiquidSettler.Exchange(0, "d4", "d1", 0L, true));
        assertThrows(NullPointerException.class, () -> LiquidSettler.plan(null, DENSITIES));
    }

    @Test
    void gravityScaleConfigDefaultsToOne() {
        assertEquals(1.0D, Config.GRAVITY_SCALE.getDefault());
    }
}
