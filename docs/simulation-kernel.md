# M2–M4 单格更新内核、纯液体沉降、世界层与视觉（R2 + R18 + R17 + R1 + R5 + R15）

状态：**M2、M3 与 M4 已实现并测试，版本 0.3.0**（按任务书 §1，M3–M4 合并发布）。M2/M3 代码在 `io.github.zhifalali.lib.sim`，不依赖 Forge 事件总线；M4 新增纯 Java 的 `world/`（把 `UpdateEngine` 包成世界层）与 `render/`（按 `L=B·S` 的离散视觉与 greedy 网格），并在 `lib` 的 Forge 侧接线方块/方块实体/BER/命令/自检。M3 的 `LiquidSettler` 仍是单拍纯 Java 计划器，尚未接入 `UpdateEngine` 的两拍传输或 `FluidWorld` 的竖直调度。**2026-12-26 未提交的 R31 第一步**：新增 `FluidMeshCache`、`InterfaceBandCache`、`MeshCache<K>`、`FluidRemainderCache` 与缓存版 `FluidCellRenderer`（修复紫红贴图路径、半透明 alpha 0x99、移除热路径分配、邻格面剔除、不足整级余量按 1u=1×1×1px 小方块渲染），新增 `RenderCacheTest` 与 `FluidRemainderCacheTest`；**2026-12-26 未提交的 R31 第二步**新增帧级收集/批量写入/提交（`SectionCollector`、`VertexWriter`、`FluidBatchSubmitter`、`FluidRenderBatch`）以及距离 LOD（`DistanceLod` 的 v2.8 8 档距离显示单位表、`Config.render.lodEnabled`、`SectionCollector.addFluidLod` 三轴组数、`FluidGeometryCache.box(w,h,d)`）；待用户本机构建/实机验证。

## 范围

M2 提供可被后续世界层直接调用的纯 Java 账本与协议，M3 补充 R17 纯液体竖直沉降计划器，M4 提供世界层、参数化离散视觉与 Forge 接线：

- §17 配置化量纲 `UnitScale`：基边长 `B=unitBaseSide`（默认 20，配置范围 10–60，10 的倍数）与倍率 `S=unitScale`（默认 1）共同派生整格容量 `V=(B·S)³ u`、1 mB `V/1000 u`、水位级数 `L=B·S`、每级 `L² u`、结算阈值 `V/50 u` 与热学量（按参考体积 216,000 u 反比）；
- 单格三相 `PhaseCell`：同一溶剂下的液/固/气整数 `u`、权威带符号增量 `FluidDelta`、液→汽/液→固相变；
- R18 更新内核 `UpdateEngine`：脏格、偶数 tick 发包、奇数 tick 应用、每格方向位 `A`、按来源方向的批次收件箱、在途守恒；
- `UpdateSnapshot` + `SimulationNbtCodec`：深拷贝快照、NBT 往返、卸载重载在途包与脏标记恢复；
- R2 `SurfaceLeveler`：同水体成员向整数平均水位靠拢的纯整数计划器；
- M3 `LiquidComposition` / `LiquidSettler`：纯液体多组分整数账、整列密度域、逐边界逐对同时结算的 R17 单拍计划器，以及 `gravityScale` 配置（默认 1.0，范围 [-1,1]）；
- M4 `world/FluidWorld`：脏格链、4 连通水体每 10 tick 多轮齐平、注入溢流级联、抽取、分块 NBT 快照/卸载/只重标边界加载、1000 活跃格性能基准；
- M4 `render/*`：`FluidAppearance`（浓度/温度 tint、发光色、`lightLevel`）、`IGVoxel`（级柱量与明度档）、`GreedyMesher`（暴露面 greedy 合并）、`FluidColumn`、`InterfaceBand`、`ModelCache`；R31 第一步另加 `FluidMeshCache`、`InterfaceBandCache`、`MeshCache<K>`、`FluidRemainderCache`（1u 余量小方块，待构建验证）；R31 第二步加 `SectionCollector`、`VertexWriter`、`FluidBatchSubmitter`、`FluidGeometryCache`、`DistanceLod`。
- M4 Forge 接线：`ModFluids`、`TintedFluidType`、`block/FluidCellBlock`、`block/FluidCellBlockEntity`、`client/FluidCellRenderer`、`client/ClientEvents`、`M4Commands`、`M4SelfTest` 与单张 30×30 灰度基础贴图 `ig_voxel.png`。

### 明确不属于 M2–M4 的部分

- 区块能力持久化（`LevelChunk` capability / `ChunkDataEvent` / `zhifalali:cells`）尚未挂到 Forge；`FluidWorld.snapshotChunk/unloadChunk/loadChunk` 是纯 Java NBT 契约。
- 方块放置/破坏事件驱动世界模拟、腔室/多分体世界方块与 R0 不规则格完整自由面渲染尚未接入；`FluidCellBlock` 目前是无碰撞的展示/测试载体，`FluidCellRenderer` 按整格级柱 + 余量 1u 小方块 + 上邻界面窄带渲染（批处理启用时由 `FluidRenderBatch` 收集、`ClientRenderEvents` 帧末一次提交；异常永久降级为缓存版 BER 立即写入；远距 LOD 已接入流体渲染）。
- M2 的 `UpdateEngine` 不做 R17 多密度逐对交换、密度排序或 40 轮残差；R17 的 `LiquidSettler` 未接入两拍发包路径或 `FluidWorld`。
- 不实现 R4.1 潜热/沸点/危害物性、环境热交换（M5 及对应引擎里程碑）；`TintedFluidType` 只按 BE 温度给光效与温度查询，不做热力学模拟。
- 渲染走 BER 收集 + 帧级批提交路线（同一份网格代码，异常降级为缓存 BER）；流体远距 LOD 已落盘（`DistanceLod`，8 档距离显示单位表），固体 LOD/BakedModel/区块重烘动态模型、Embeddium 专项验证与“可见面 greedy 合并 ≤600 quads/格”的世界方块实测留待后续。R31 的缓存命中 100% / 热路径 ≤2 KB/帧 / 同 RenderType 每帧一次提交 / 1000 可见格 <1 ms 尚未验收。

## `UnitScale`：唯一量纲入口

由 `B = unitBaseSide`（10 的倍数，配置范围 10–60，默认 **20**）与 `S = unitScale`（默认 1）共同派生，令 `L = B·S` px：

| 量 | 公式 | 默认 B=20,S=1 | 参考 B=60,S=1 |
|---|---|---|---|
| 视觉边长 | `L = B·S` px | 20 px | 60 px |
| 整格容量 | `V = L³ = (B·S)³ u` | 8,000 u | 216,000 u |
| 1 mB | `V/1000 = L³/1000 u` | 8 u | 216 u |
| 水位级数 | `L` 级（每 px 一级） | 20 级 | 60 级 |
| 每级 `u` | `V/L = L² u` | 400 u | 3,600 u |
| 结算阈值 | `V/50 u` | 160 u | 4,320 u |
| 1 u 的质量 | `1,000,000 / V g` | 125 g | 4.63 g |
| 汽化潜热 | `10.46 · 216,000 / V kJ/u` | 282.42 kJ/u | 10.46 kJ/u |
| 比热 | `19.4 · 216,000 / V J/(u·K)` | 523.8 J/(u·K) | 19.4 J/(u·K) |
| 熔化潜热 | `1.55 · 216,000 / V kJ/u` | 41.85 kJ/u | 1.55 kJ/u |


- 其他组合：`B=10,S=1` → L=10、V=1,000 u、1 mB=1 u、10 级、100 u/级；`B=10,S=2` → L=20、V=8,000 u（数值与 B=20,S=1 相同但 `(B,S)` 身份不同，`equals`/`hashCode` 与 NBT `base_side` 校验区分，不能混载）；`B=20,S=2` → L=40、V=64,000 u。
- 温度仍为 `K`；JSON 用 °C 并在装载时换算。与 B/S 无关的量：每格水质量（恒 1,000 kg）、密度、每格能量（MJ/GJ）、温度、压力。
- `Units` 的静态常量是默认量纲（B=20,S=1）的兼容 facade；内部计算使用 `UnitScale`。
- `Config.UNIT_BASE_SIDE`（COMMON `engine.unitBaseSide`，默认 20，范围 10–60，须为 10 的倍数）与 `Config.UNIT_SCALE`（COMMON `engine.unitScale`，默认 1，接受 ≥1 的 int）；`UnitScale` 拒绝 `B<2` 或非 10 倍数、`S<1`，`L≥240`（B=20 时 S≥12、B=10 时 S≥24）时启动日志告警内存/算力开销，不设人为上限，并拒绝放不进 `long` 的极端值。`ZhifalaliLib.VERSION = "0.3.0"`。给定 `UnitScale` 的算术溢出用 `Math.*Exact` 拒绝，不静默回绕。

## 格与增量

`PhaseCell` 在某个非空溶剂 id 下保存 `FluidCell liquid/solid/gas`。所有量都是非负 `long u`，三相之和不得超过 `cellCapacity()`；溶剂 id 不得同时出现在任一份溶质表中。空格仍必须指定溶剂身份（由 `newCell`/`PhaseCell.empty` 给出）。

`FluidCell`/`FluidDelta` 的不可变溶质表在空时共享 `Collections.emptyMap()`，无溶质 `plus/minus` 走纯溶剂快路径（不新建 `TreeMap`）；非空仍为 `TreeMap` 有序的只读副本。

`FluidDelta` 是带符号的权威增量：`amount` 与各溶质 `u` 的绝对值之和须 ≤ `|amount|`；空增量被规范化为空。它用于收件箱与相变扣加，接收端只做加/减账，不重新按浓度推导，因此不会发生溶质漂移。`FluidCell.plus/minus` 用同一套校验。

`PhaseCell.phaseShift(Phase from, Phase to, long amount)`：

- 任意两个不同相之间都可调用；只把源相的纯溶剂额度搬到目标相，源相溶质不随相变移动，因此三相总 `u` 守恒；
- 迁移量大于源相的纯溶剂量（`amount - Σsolutes`）、两相相同、量为非正、参数非法或溢出则抛 `IllegalArgumentException`/`ArithmeticException`，不半途改账。

M2 只结算“按 `u` 的相变账”，不判断该物质在当前温度/分压下是否应该相变；触发条件属于后续热力学层。

## R18：两拍协议

### 状态

- `UnitScale scale`；`tick(long gameTick)` 由调用方传入世界 tick（测试可直接传确定拍号）。
- `HashMap<CellPos, Runtime>`（按坐标查询；需要确定顺序时用 `LinkedHashSet` 脏格插入序或 `CellPos` 排序）。`Runtime` 含 `PhaseCell contents`、`Inbox inbox`、`boolean direction`（A），并缓存本格 `pos` 与 6 个 `Direction` 邻格 `Runtime` 引用（`neighbor(Direction)`）以及拍初读数 `openingAmount/openingStamp`（`dispatchStamp`）用于性能。
- 脏格 `LinkedHashSet<CellPos>`（插入序）与 `pendingApply` 集合；每格 `Inbox` 内部按 6 个方向各持一个惰性 `ArrayList<FluidDelta>`（批次保持投递先后，`batchesView()` 只读）。方向枚举顺序固定为 `DOWN, UP, NORTH, SOUTH, WEST, EAST`。
- 新增只读/管理入口：`cellOrNull`、`forEachDirty`、`positions()`、`removeCell`、`putSnapshotCell`（恢复用，不标脏）。

### 偶数 tick — 只处理脏格并发包

1. 取当前脏格的有序快照，清空“本拍开始”的脏标记。
2. 对每个脏格（按脏格插入顺序）记录相邻格的初始 `u`。只有严格高于同溶剂邻格时才可能向该邻格发包；期望量为 `(ownStart - neighborStart) / 2`，因此高 1 u 不移动，避免来回颤动。
3. 候选邻格按方向枚举顺序排列，每格的需求封顶到本拍总预算 `uPerLevel`。多个低邻格共享发送者预算：每轮把剩余预算按“仍有需求且有容量的候选数”平分，每格最多取该轮份额与自身剩余需求；一轮后若仍有余额再分，直到预算耗尽或没有可发对象。只向实际低邻格发，不跨格。
4. 每笔包：发送者**立刻**扣除自己的液体（溶剂及溶质按发送份额成比例取整；纯溶剂发送者在循环末一次性写回，避免反复构造 `FluidCell`），接收者收件箱追加这笔来自发送方向的 `FluidDelta`；接收者不入稠密容器，直到奇数拍才应用。
5. 本拍真正发过至少一笔包的发送者，翻转自己的 `A`；只收到包、不发包的不翻转。未发包的脏格不翻转、也不发额外汇总包。
6. 发送者已经立即变化；接收者在下一奇数拍应用后标脏。因为发包必须“严格高于邻格”且由同一初始快照判定，一条边同一拍至多一个方向有包，相邻两格不会各自发起同一对交换。

预算单位：每格每拍总流出 ≤ `scale.uPerLevel()`（B=20,S=1 默认 400 u；B=60,S=1 参考 3,600 u；即 `L² u`）；每个包只跨一条相邻边，在下一奇数拍才应用，因此波速 ≤ 1 格 / 2 tick。由于每包带发送时确定的溶质份额，接收端只按包加减，溶剂与溶质在单格或整个系统内都守恒（含在途）。

M2 的判据是**液位高低**，不是密度；多密度沉降由 M3 的 `LiquidSettler` 以独立纯计划器实现，尚未接入这个类的发包路径，因此 M2 的 14 项协议测试保持不变。

### 奇数 tick — 应用收件箱

- 不再计算新包。取分发改标后的 dirty 快照，逐格清空脏标记（应用失败时要保留待处理包）。
- 每格先把所有方向、所有批次的包按方向名顺序合并成一份 `FluidDelta`，检查本格加入后各相/溶质不为负且三相总量 ≤ 容量，然后一次性应用；成功后该格入队等待下一偶数拍。来源方向与批次都保留在 inbox 中（惰性列表，`clear()` 复用底层数组），而不是只存“待收总数”。
- 没有收件箱的脏格只清标记，不应用、不发包。空包不入队。偶数拍变化即脏；外加 `setLiquid`、`setSolid`、`setGas`、`setPhase`、`putCell`、`removeCell` 等入口会标自己/相邻格，`markDirty` 为显式入口。
- 若应用会造出负量或超容量，抛异常（带清楚原因），原包保留、不静默吞掉；其余已成功应用的格保持已结算。

### 外部注入通道

`enqueue(CellPos target, Direction sourceDirection, FluidDelta delta)` 可放入外部/测试包，同样走奇数拍合并应用、格式校验、重载保留；`setLiquid` 等世界修改则立即生效并标脏。`inbox(cell)` 返回只读视图（方向→不可修改批次表），`hasPendingInbox` 检查在途。不要用 `inbox` 修改状态；无公共批量导入接口。

## R2 `SurfaceLeveler`

输入是同一水体按固定成员顺序给出的 `long[] amounts`，返回同长度守恒位移：

1. 校验每个值 ∈ `[0, 容量]`，设总量 T、成员数 n；目标 `q=floor(T/n)`，余数 `r=T%n` 依次给前 r 个成员各 +1 u。
2. 每格 `desired = target - amount` 封顶 ∈ `[-一级, +一级]`；分出供给、需求。
3. 供给/需求较大的一侧按比例缩到较小的一侧，保证 `Σdelta=0`；余数按成员顺序各补 1 u（最多一次），不超任一成员原始配额。
4. 结果全部整数、不越界；空组返回空数组。调用方把 delta 加到原量上。

该函数是纯计划器：不寻找 4 连通成员，不等价于 R18 的每 2 tick 单边协议；M4 的 `FluidWorld` 每 10 tick 按同水体取成员调用它，并负责注入溢出向下游级联（`inject`）。单格每 10 tick 净值 ≤ 一级；16×16 等量湖目标（20 tick 后级差 ≤1 级且总量不变）已在 M4 的 `FluidWorldTest` 与 `M4SelfTest` 中覆盖。M2 单元测试已验证 16×16 等量平均、非整除余数顺序、不超一级、总量守恒、越界拒绝和输出不别名。

## M3：R17 纯液体逐对沉降

### 范围与数据表示

- 适用纯液体内各可流动组分的竖直再分层；不处理气体、游离固体、腔室几何、热力学触发或水平扩散。R19 的 `α=0.2` 水平交换只是未定稿原型，**没有**进入 M3。
- 纯液体阶段每个组分各自作为中轴：对每个组分分别取比它重、比它轻的配对并叠加到同一格净账。`LiquidComposition` 只保存非负的 `组分 id → u` 不可变有序表（零量忽略、总量用精确整数求和）；它不替代 `FluidCell/PhaseCell`，M3 未修改 M2 的三相类和 NBT 格式。
- 输入列顺序固定为**顶 → 底**；`densities` 给出整列出现过的每种组分的密度（有限非负数），只用于比较与加权，不把密度存进账本，也不对密度绝对值设人为上限。
- `Config.GRAVITY_SCALE`（COMMON `engine.gravityScale`）默认 `1.0`，范围 `[-1,1]`；计划器的三参重载可显式传入 `k_g`，非法/非有限值拒绝。

### 单拍算法

`LiquidSettler.plan(List<LiquidComposition> cellsTopToBottom, Map<String,Double> densities[, double gravityScale])` 返回不可变 `Round(cells, exchanges, exchangedUnits)`；`changed()` 即 `exchangedUnits > 0`。

1. 收集整列实际出现的所有密度为去重集合 `D`（四格样本 `{1,2,3,4}`；不能只看相邻两格，也不能把未出现密度用重复次数加权）。
2. 一轮只读轮首快照。正 `k_g` 时相邻 `(U上, D下)` 的上格是重侧、下格是轻侧；负 `k_g` 反向（重侧在下、向上浮），`k_g=0` 不交换。
3. 对重侧每个组分 `h` 与轻侧每个更轻组分 `l`（仅 `ρh > ρl`），令 `gap=ρh−ρl`、`speed=|k_g|`，分别计算两侧份额：

   `share(n, ρaxis) = round( speed · gap / Σ_{d∈D}|d−ρaxis| · n )`

   分母按 `ρaxis` 取整列域，且重、轻两侧各有自己的分母。`n` 是 `u` 整数；用十进制 `BigDecimal` 精确计算份额并用 `HALF_UP` 取整（非负值即四舍五入）。`Δ = min(share(n_h,ρh), share(n_l,ρl))`，仅 `Δ>0` 记入交换。
4. 每个有效配对独立向同一格的净变化表累加：重侧失 `Δ h` 得 `Δ l`，轻侧得 `Δ h` 失 `Δ l`；每边界独立且同时结算，不做平均密度提前停止，不追加持有量 clamp，所以保留 R3–R4 的越格翻越。
5. 对每个边界、每个重轻配对，先各自取整再按格求和，最后只生成新 `LiquidComposition`，不改入参。若逐项并发叠加使某格余额为负则抛 `IllegalStateException`（不静默截断）；整型溢出用精确算术拒绝。
6. 只有本拍所有边界的配对 `Δ` 全为 0 才返回空 `exchanges`、零 `exchangedUnits` 与原列；调用方逐拍循环，`!round.changed()` 即整轮零更新。计划器本身不绑定 tick、inbox、方块事件或世界；每格同时与上/下邻格的关系由整列所有相邻边界同拍取快照实现。

### 验收样本（密度降序列 d4,d3,d2,d1；行=顶 → 底；单格 100 u）

- 初态：`[100,0,0,0]/[0,100,0,0]/[0,0,100,0]/[0,0,0,100]`，`D={1,2,3,4}`。
- **R1**：`[83,17,0,0]/[17,58,25,0]/[0,25,58,17]/[0,0,17,83]`；配对仅 `(边界0,d4→d3,17)`、`(边界1,d3→d2,25)`、`(边界2,d2→d1,17)`，共 59 u 的配对交换量。
- **R2**：`[56,27,17,0]/[26,30,26,18]/[18,26,30,26]/[0,17,27,56]`。逐项手算核对：`d3` 第二格 `58−14+4−15−6+3=30`、`d2` 第二格 `25−13−4+15+6−3=26`、`d1` 第二格 `9+6+3=18`；`d4` 首格失 27。**任务书 v1.50 的 R2 中间两行是旧的 d3/d2 错位笔误，v1.51 已订正为本矩阵**（v1.15 历史修订也确认过同一错位）。
- **40 轮收敛与守恒**：第 3 轮起出现翻越；R20 为 `[0,0,2,98]/[0,1,97,2]/[2,97,1,0]/[98,2,0,0]` 且本轮仍有交换；第 21 轮首次所有配对 Δ=0，此后直到 R40 不再变化（共 20 个有变化轮）。R20 起顶层仍含 2 u 的较轻组分 d2（2%），是逐项取整截断的自由扩散残差，按规范接受。每轮每格总量 100 u、每种组分全列总量 100 u、各格组成均非负。
- **3×3×3 单脉冲**：按 R19 旧原型初态（B=60,S=1 参考口径下 27 格满格 216,000 u；默认 B=20,S=1 时整格为 8,000 u，同一交换模式按容量成比例缩放），仅顶层中心格换成纯 d4（ρ=4），其余 26 格纯 d1（ρ=1）；每拍对 9 条竖直列同时用轮首快照执行计划器，不进行水平交换。该中心列的 `D={1,4}`，第 1 拍顶层 d4 与中层 d1 全量交换、第 2 拍 d4 与底层 d1 全量交换，第 3 拍起零更新；总计 2 个有变化轮、2 笔 Δ=216,000 u 交换。每拍每格仍为 216,000 u，d4 总量 216,000 u 且每轮只下降一层，最终纯 d4 位于底层中心，其他 8 列全程不变。

### 与 R19 旧验证数据的关系

R19 记录的“3×3×3 22 拍到零更新、202 次交换”来自早期 `sim_num.py` 原型（带均值 guard/clamp、固定密度域和不同的单格调度），不是定稿 R17 的验收断言；本实现没有为凑该数值引入未出现的 b/c 密度或旧停止条件。定稿 R17 下上述纯 d1/d4 脉冲的零更新时刻是第 3 拍，配对交换 2 次。R19 的 α 水平扩散实验仍为候选，M3 不做。`LiquidSettler` 目前是纯计划器，R18 两拍收发/收件箱的接线、世界腔室与渲染仍属后续工作；这不影响 M3 的算子与守恒验收。

## M4：世界层、视觉与 Forge 接线

### `world/FluidWorld`：引擎契约（R1/R2）

- 构造 `FluidWorld(UnitScale, int tickBudget)`；委托 `UpdateEngine`，维护水平活跃集（`HashSet<CellPos>`）和脏格链。
- 写入入口：`newCell/setLiquid/addLiquid/setPhase/...` 立即生效并把脏格链（dirty 格 + 其 6 邻）并入 `levelActive`；`tick(gameTick)` 顺序固定为：
  1. `activateDirty()`：把引擎当前脏格加入活跃集；
  2. 若 `gameTick % 10 == 0`：`levelStep()` —— 取活跃格按 `CellPos` 排序作种子，逐个 BFS 收集同溶剂、非 `SolidView.isSolid` 屏障、同 y 的 4 连通水平水体分量（仅已存在格），分量排序后调用 `SurfaceLeveler.plan(scale, amounts)`，把 `delta>0` 的格从 `delta<0` 的供给格按比例搬运（溶质按 `floor(entry*volume/amount)`，纯溶剂走快路径批量写回 `FluidCell.pure`）；零计划的分量从活跃集移除；分量超出剩余 `tickBudget` 时跳过并留在活跃集。**此步骤放在偶数拍 `engine.tick` 的 dispatch 之前**：上一奇数拍已应用完收件箱、无在途时齐平，避免把在途量当缺失反复振荡；且单格位移 ≤1 级。
  3. `engine.tick(gameTick)`：R18 两拍（偶数拍 dispatch / 奇数拍 applyInboxes）；
  4. `activateDirty()`：收脏进入下一轮活跃集。
- 注入 `inject(CellPos pos, String solvent, FluidDelta delta)`：目标格为 solid 抛异常；从目标起按 `DOWN, NORTH, SOUTH, WEST, EAST, UP` 顺序填满空闲（不存在则新建同溶剂格，异溶剂/solid 跳过），剩余量继续 BFS 向下游级联，返回已注入量；溶质按比例拆分、取整余数归入溶剂。
- 抽取 `extract(CellPos pos, long maxUnits)`：按 `min(maxUnits, liquid.amount)` 取整份液体，溶质按比例 floor、取整余数由溶剂吸收，调用 `setLiquid` 触发脏格链，返回抽取的 `FluidDelta`。
- 区块契约：`FluidWorld(UnitScale, int tickBudget, SolidView)`（另有无 `SolidView` 重载，默认 `SolidView.NONE`）；`ChunkKey(cx,cz)`（`of(CellPos)`、`contains`、`localX/localZ = floorMod 16`、`isBoundary` = localX/localZ ∈ {0,15}）；`snapshotChunk(key)` 用 `SimulationNbtCodec` 编码该 chunk 格并写 `cx/cz`（含 `base_side`、`unit_scale`）；`unloadChunk(key)` 先快照再从引擎移除并清活跃集，返回快照；`loadChunk(key, tag)` 校验 key/量纲/格式，只恢复尚不存在的格，只对 `isBoundary(pos)` 的格 `markDirty` 并入活跃集（“重载只重算边界”），随后收脏；重复加载返回 0。`SolidView` 是 `(x,y,z)->boolean` 的功能接口（`NONE` 常量）。

### `render/*`：离散视觉（`L=B·S` 级，R5/R15）

- `FluidAppearance`：`concentration(FluidCell/PhaseCell)`、`baseColor(solvent)`、`tint(base,c,T)`、`glowColor(T)`、`lightLevel(T)`。浓度 `c` 做 HSB 提亮 + 降饱和（`s_new = s·(1-0.85c)`，`v_new = v+(1-v)·0.85c`）；温度从 800K 到 2000K 向发光色线性混合（最大权重 0.55）。常量：`GLOW_800=0xFF8B1A0A` 暗红、`GLOW_1500=0xFFFFD8A8` 橙白、`GLOW_2000=0xFFFFFF66` 亮黄；`lightLevel`：<800K→0，800–1500K 线性 4→9，1500–2000K 线性 9→15，≥2000K→15。
- `IGVoxel`：按 `UnitScale` 派生，无固定像素常量：几何 `L×L×L` px（`L=B·S`；默认 B=20,S=1 为 20×20×20，参考 B=60,S=1 为 60×60×60）、`LEVELS_PER_BAND=10`、`BAND_BRIGHTNESS=0.03`；`topSizePx(scale)=L`、`sideWidthPx(scale)=L`、`sideHeightPx(scale)=L`、`bandCount(scale)=ceil(L/10)`（默认 2、参考 6）；`bandForHeight(y)=y/10`（负值拒绝）；明度档偶 1.03 / 奇 0.97 交替由网格 quad 顶点色实现（`shade(argb,factor)` 保留 alpha 四舍五入、`bandColor`）；贴图常量 `BASE_TEXTURE_PX=TOP_TEXTURE_PX=SIDE_TEXTURE_PX=30`、`BASE_TEXTURE="zhifalali_lib:textures/fluid/ig_voxel.png"`（RenderType 用的完整资源路径）、`BASE_TEXTURE_ID="zhifalali_lib:fluid/ig_voxel"`（仅 IClientFluidTypeExtensions 用的图集 sprite 名；单张 `ig_voxel.png` 30×30 灰度基础图，744 B，无渐变，由 tint 着色）。
- `GreedyMesher`：`VoxelVolume{sizeX,sizeY,sizeZ,materialAt(x,y,z)→材质 id 或 -1}`；`Quad(axis, sign, plane, u0, v0, width, height, material)`；`FACE_WEST=1, EAST=2, DOWN=4, UP=8, NORTH=16, SOUTH=32`，`SIDE_FACES=WEST|EAST|NORTH|SOUTH`；`faceBit(axis,sign)`。`mesh(volume[, hiddenBoundaryMask])` 只输出暴露面（一侧为实材、另一侧为空或不同材质），同材质共面 greedy 合并为最大矩形；外边界命中的 `hiddenBoundaryMask` 面位跳过（如流体底面）。整块 60³=6 quads，3×3×3 去中心壳体=12 quads，2×2×2 异材质分体=48 quads。
- `FluidColumn.mesh(UnitScale, int level)`：液位 0..L 级（`L=B·S`），`width=L`（截面 L×L 与方块顶面一致）；level=0 空；每 10px 一档侧面生成 West/East/North/South 4 个矩形 quad（底档材质 0 起，最后不足 10px 的档按实际高度），加 1 个顶面 quad（`plane=level`、`material=bandForHeight(level-1)`）；一般 quads = `4·ceil(level/10)+1`，level=1 恒为 5；参考 B=60,S=1 下 1/30/60 级 = 5/13/25（S=2 时 120 级 = 49）；默认 B=20,S=1 下 1/10/20 级 = 5/5/9（10/20 级各 2 档）。`heightPx(units)=level(units)`；`meshForAmount` 直接按 `UnitScale.level(units)` 取网格，无插值。
- `InterfaceBand`：`CONCENTRATION_DELTA=0.01`，`shouldDraw(below, above)` 当 `|below−above| > 0.01`（严格大于，NaN 为 false）；`band(scale, heightPx, freeSideMask)` 在 `y∈[height−min(2,height), height)` 画 2px 厚仅侧面（axis≠1）且 `freeSideMask` 命中的窄带（不画满格、不画顶面）；`interfaceBand(FluidCell below, FluidCell above, ...)` 在上方为空/量 ≤0/差不超阈值时返回 `null`；新增 `interfaceBand(double belowConcentration, double aboveConcentration, ...)` 直接按浓度判定（供 BE 渲染路径，不构造 FluidCell）。
- `ModelCache<K,V>`：按 `(variantId, V hash)` 的 LRU（`LinkedHashMap` accessOrder），容量 ≤0 拒绝，`get/put/size/clear`。
- R31 缓存：`FluidMeshCache` 按 `(scale, level)` 缓存 `FluidColumn.mesh`（数组表，`mesh(level)` 首访构建，60 次重复访问 `builds()==1`）；`InterfaceBandCache` 按 `(scale, heightPx 钳位, freeSideMask&SIDE_FACES)` 缓存 `InterfaceBand.band`（空几何也缓存）；`MeshCache<K>` 为 LRU（默认 4096 条、`DEFAULT_MAX_QUADS=1_000_000`，`put` 校验单条 ≤ maxQuads、`List.copyOf`、替换旧键、按条目/quad 总预算淘汰，暴露 `size/capacity/maxQuads/quadCount/hits/misses/evictions/clear`）。`FluidRemainderCache` 把不足一整级的余量（`u mod L²`）渲染为 y∈[level,level+1) 的 1 px 薄层：格内按 Chebyshev 距离由中心向外占用前 r 个像素，`GreedyMesher`（隐藏底面）生成，平移 y、材质取该高度明度档，按 `(level, remainder)` 缓存在 `MeshCache<Long>`，并在 LRU 前加 4096 槽原始 `long` 键直映快表（键 `((long)level<<32)|(r&0xFFFFFFFFL)`，命中零装箱，未命中才回填）；1 u = 5 quads（1 顶 + 4 侧），任意余量 ≤11 quads。`FluidGeometryCache` 按当前 `UnitScale` 组合以上三个缓存并提供 `column/remainder/band/pixelSize/builds`；构造时预建 `fullCube()`（满格 5 quads）、`simpleColumn(level)` 表（0..levels 的 5-quad 无底面方盒）与 `box(w,h,d)` 缓存（任意显示单位盒 5 quads，供远距 LOD 使用）。

### Forge 接线（`zhifalali_lib`）

- `ModFluids`：DeferredRegister 注册 `FluidType`（`ForgeRegistries.Keys.FLUID_TYPES`）、`Fluid`、`Block`、`BlockEntityType`；`TEST_FLUID_TYPE`（`TintedFluidType`，density 1000、viscosity 1000、temperature 300，`fluid.zhifalali_lib.test_fluid`）、`TEST_FLUID`（`ForgeFlowingFluid.Source`）、`TEST_FLUID_FLOWING`（`.Flowing`），properties: `(TEST_FLUID_TYPE, TEST_FLUID, TEST_FLUID_FLOWING).slopeFindDistance(4).levelDecreasePerBlock(1).tickRate(5)`；`FLUID_CELL_BLOCK`（`FluidCellBlock`，`zhifalali_lib:fluid_cell`，strength(-1, 3.6M)、noCollission/noOcclusion/noLootTable、`RenderShape.INVISIBLE`、`getShape=Shapes.block()`、`getLightEmission` 读 BE 温度经 `FluidAppearance.lightLevel`）；`FLUID_CELL_BE`（`BlockEntityType.Builder.of(FluidCellBlockEntity::new, FLUID_CELL_BLOCK.get()).build(null)`）。
- `TintedFluidType`：`getLightLevel(FluidState, BlockAndTintGetter, BlockPos)`、`getTemperature(...)`：`getter instanceof Level level` 且 `level.getBlockEntity(pos) instanceof FluidCellBlockEntity` 时取 `FluidAppearance.lightLevel(be.temperatureK())` / 四舍五入的 `temperatureK`；否则 0 / 300K。`initializeClient(Consumer<IClientFluidTypeExtensions>)` 提供匿名客户端扩展：位置版 `getTintColor(FluidState, getter, pos)` 用 BE 的 `solventId/concentration/temperatureK` 经 `FluidAppearance.tint(baseColor, c, T)`；位置版 `getStillTexture/getFlowingTexture` 返回 `zhifalali_lib:fluid/ig_voxel`；无参版回退水/300K 与 base texture；`modifyFogColor` 使用 tint。
- `block/FluidCellBlockEntity`：字段 `amountU`、`concentration`、`temperatureK`（默认 300）、`solventId`（默认 water，null/空回退）；`setCell(amountU, c, T, solvent)` 钳位并 `setChanged()` + 服务端 `sendBlockUpdated(pos, state, state, 3)`；NBT `saveAdditional/load` 键 `amount_u`、`concentration`、`temperature_k`、`solvent`；`getUpdateTag/handleUpdateTag/getUpdatePacket` 同步客户端。
- `client/FluidCellRenderer`（`BlockEntityRenderer<FluidCellBlockEntity>`，R31）：`render` 只有两条路径——批处理启用时调用 `FluidRenderBatch.collect(be, buffer, packedLight, packedOverlay)` 并直接返回（收集成功即已登记，不入缓冲区）；抛异常时 `FluidRenderBatch.disable("collect failed", t)`，随后降级为 `FluidRenderBatch.renderImmediate(be, poseStack, buffer, immediateSink, immediateState, packedLight, packedOverlay)`，与批处理共用同一份几何缓存、`fillState` 与 `VertexWriter`，视觉规则一致。`FluidRenderBatch.fillState` 不分配：`clamped=scale.clamp(be.amountU())`、`level=clamped/uPerLevel`、`remainder=clamped-level*uPerLevel`；`tint=withAlpha(FluidAppearance.tint(baseColor(solvent), c, T), 0x99)`；`hideTop` 由上方实心或同溶剂有整级液位决定，侧面遮挡取水平四邻 `isSolidRender`（隐藏整面）或同溶剂 BE 的液位高度（裁掉被覆盖的下段）；上方同溶剂 BE 有液位且 `InterfaceBand.shouldDraw` 时再以 `shade(tint,1.06)` 登记界面带。`BlockPos.west()/east()/north()/south()/above()` 仍每帧分配，属于后续零分配位置迭代工作。
- R31 收集与写入（`render/SectionCollector`、`VertexWriter`、`VertexSink`、`FluidSubmitTarget`、`FluidBatchSubmitter`、`client/PoseVertexSink`）：`SectionCollector` 预分配容量，`addFluid/addInterfaceBand` 只登记（`freeMask=freeSideMask&SIDE_FACES`），`sort()` 按 `pass → sectionKey → level → remainder → freeMask → tint → 原索引` 稳定排序（单条目也初始化 order；`sortedEntry(position)` 越界 IOOBE、未排序 ISE）；`sectionKey` 为 `((cx&0x1FFFFFL)<<42)|((cy&0x1FFFFFL)<<21)|(cz&0x1FFFFFL)`（`cx=x>>4` 等，负坐标同样正确）。`VertexWriter.writeQuads` 按 quad 轴/符号决定四角绕序与法线、`standard=axis==2||(axis==0&&sign>0)||(axis==1&&sign<0)`；顶面统一 tint，侧面按 `IGVoxel.bandColor(tint, material)`；`hideTop` 只跳 `axis==1 && sign>0 && plane==sideHeight`；侧面 `yTop<=occlude` 整条跳过。`FluidBatchSubmitter.submit` 先 `collector.sort()`，`fluid` pass 写 `column(level)` 并在 `remainder>0` 时写 `remainder(level,remainder)`，`band` pass 写 `band(level,freeSideMask)`；每帧只 `acquire`/`release` 一次，`finally` 清理收集器与释放 target，热路径无装箱/流/Map 新对象。远距 LOD（`DistanceLod`，v2.8 显示单位表）：按相机到格中心欧氏距离（含上界）分 8 档：≤5 格 `(1,1,1)`、≤10 `(2,2,2)`、≤15 `(5,5,5)`、≤25 `(10,5,10)`（固定 u 值，不乘 S）、≤35 `(10s,10s,10s)`、≤45 `(20s,10s,20s)`、≤60 `(20s,20s,20s)`、≤80 `(40s,40s,40s)` u（`s=unitScale`），超过 80 格保持最粗档；`band(double distanceSq)` 返回 0..7，`unitX/Y/Z(scale,band)` 前四档返回固定 u 值、后四档为表中倍数 × `S`，`groupX/Y/Z` 仅在某轴显示单位大于格边长 `L=B·S` 时按该轴 `ceil(unit/L)` 合并（1/2/4 格），`quantizedHeight(occupiedHeightPx,unitY)` 对非空流体把高度向上取整到显示单位的整数倍（“一单位不足显示一单位”，0 仍为 0）。`SectionCollector.addFluidLod(x,y,z,lod,groupX,groupY,groupZ,level,remainder,tint,packedLight,packedOverlay,occludeW/E/N/S,hideTop)` 记录 `lod/groupX/groupY/groupZ/groupKey`（精细档强制 1,1,1、groupKey=0），`sort()` 在 `sectionKey` 后依次比较 `lod`、`groupKey`、再按旧字段稳定排序。`FluidBatchSubmitter` 对连续同 `lod`、同三轴组数、同 `groupKey` 的粗粒度条目去重为一个覆盖整个显示单位的方盒 `geometry.box(groupX·L, groupY·L, groupZ·L)`（取首条 tint/光照/overlay/hideTop，忽略逐格遮挡；组不完整也绘制完整显示单位，不重复绘制成员格）；未合并的粗粒度单格画 `box(L, quantizedHeight(occupiedPx, unitY), L)` 并按逐格遮挡/顶面隐藏剔除；精细档（≤5 格）保持整级液柱 + 1 u 余量 + 界面带。`FluidRenderBatch.applyLod` 按相机距离选档，`occupied = level + (remainder>0?1:0)`（在清余量前计算），非合并档把 `level` 置为向上取整高度并用 `coarseOcclusion` 以同一 `unitY` 量化同溶剂邻格高度做侧面遮挡，`hideTop` 仅在向上取整后高度 ≥ 格边长且上方被实心/同溶剂覆盖时为 true。`Config.render.lodEnabled` 默认 true（`lodSegmentDistance` 已删除）。
- R31 帧级批提交与降级（`client/FluidRenderBatch`、`client/ClientRenderEvents`、`client/ClientFluidRenderTypes`）：`FluidRenderBatch` 持有 1024 容量的 `COLLECTOR`、`TARGET` 与按配置重建的 `FluidGeometryCache`；`beginFrame` 复位帧状态，`collect` 要求 `buffer instanceof BufferSource` 且同一帧只接受一个 `BufferSource`，登记后返回 true；`renderImmediate` 用 `PoseVertexSink` 把同一 quad 写入当前 BER 的 `VertexConsumer`。`flush` 在帧末用 `event.getPoseStack().last()` 与相机位置作为原点调用提交器，一次 `endBatch`；任何 `Throwable` 都永久 `enabled=false` 并只告警一次。`ClientRenderEvents` 注册在 `MinecraftForge.EVENT_BUS`（`Dist.CLIENT`）：`AFTER_SKY` → `beginFrame`，`AFTER_TRIPWIRE_BLOCKS` → `flush`，`ClientTickEvent` END → `guardStalledFrame` 防止卡帧状态跨帧残留。
- `client/ClientEvents`：`@Mod.EventBusSubscriber(modid=ZhifalaliLib.MOD_ID, bus=MOD, value=Dist.CLIENT)` 在 `EntityRenderersEvent.RegisterRenderers` 注册 `FluidCellRenderer`。
- `M4Commands`：`/zhifalali m4 cell <x> <y> <z> <amount> [c] [T]`（amount 上限为当前配置 `UnitScale.ofBase(UNIT_BASE_SIDE, UNIT_SCALE).cellCapacity()`，c∈[0,1]、T∈[0,10000]）在 `ServerLevel` 放置 `fluid_cell` 并 `setCell`（solvent water），日志 `[zhifalali][M4] cell ... light=...`；`/zhifalali m4 selftest` 调用 `M4SelfTest.run()`；`ServerStartedEvent` 中环境变量 `ZHIFALALI_SELFTEST` 非空且含 `m4` 时自动运行 selftest 并 `event.getServer().halt(false)`。
- `M4SelfTest`（日志前缀 `[zhifalali][M4]`，`check(name, failures, checks, BooleanSupplier)` 捕获异常）：对 **B=10 与 B=20**（S=1）各跑一组：R1-levels（由量纲派生 full→levels、cap/2→levels/2、oneLevel→1、cap-uPerLevel→levels-1，并在日志注明旧 60 基示例 108000/16200/37800 被 §17 公式取代）、R1-dirty-chain（16×16 空湖静止后中心注水 cap/2，后续 tick 仅中心与邻居入脏/活跃集并最终清空）、R2-lake-16x16-20ticks（棋盘 0/满 cap 湖 20 tick 后级差 ≤uPerLevel 且 `engine().totalVolume()` 守恒）、R15-fluid-column-and-mesher（level 0/1/满级与逐级 quads=4·ceil(level/10)+1、1 顶面无底面、整块 6、3³ 去中心 12、异材质 4×3×3=12、2×2×2 八分体 48 ≤600）、R5-tint-glow-interface（c 0.05 vs 0.10 通道差 ≥4、800/1500/2000K 光级 4/9/15、0.05/0.06 不画、0.05/0.0601 画、band 4 quad 且只侧面、bandForHeight(levels-1)）以及默认量纲 1000 活跃格性能与 forge-be-nbt-roundtrip（BE `setCell(cap/2, 0.05, 900, "water")` save/load 字段一致且 `TEST_FLUID/TEST_FLUID_FLOWING` 已注册）；结尾 `[zhifalali][M4] selftest PASS|FAIL (N checks, F failures, X ms)`。

### 性能口径（1000 活跃格）

`world/FluidWorldBench`（测试与自检共用）：`SIDE_X=40`、`SIDE_Z=25`（偶空奇满 1000 活跃格）、`TICKS=20`、`TICK_BUDGET=2048`、`DEFAULT_WARMUP_WORLDS=6`、`DEFAULT_MEASURED_WORLDS=12`。先 6 个世界×20 tick 预热，再 12 个新世界×20 tick 测量取平均；计时用线程 CPU 时间 `ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime()`（不可用回退 nanoTime），以剔除共享低配机上无关负载/被调度线程抢占造成的墙钟放大。实测平均 **0.846 ms/tick**（本次无头自检，< 2.0 ms 门槛；旧 B=60 参考口径为 0.781 ms/tick），最后世界 `totalVolume()==1000×8,000/2=4,000,000`（默认 B=20,S=1）、活跃格收敛后为 0。

## 快照与 NBT

`UpdateEngine.snapshot()` 返回格式版本 1 的不可变 `UpdateSnapshot`：

- `formatVersion = 1`、`unitBaseSide`（`base_side`）、`unitScale`；按 `CellPos` 排序的每格快照：溶剂、三相、inbox（来源方向 → 有序批次）、A、dirty。
- 不含全局 tick：调用方重载后决定恢复的 tick 奇偶。恢复时把 gameTick 注入引擎，批次在正确的奇数拍统一应用。
- 深拷贝：修改快照 list/solutes 不影响原引擎；`inbox` 返回也只读。

`SimulationNbtCodec.encode/decode` 的结构：

```
{ format:int, base_side:int, unit_scale:int, cells:[
    { x,y,z, solvent, liquid:{n:long, solutes:{id:long}},
      solid:{...}, gas:{...}, inbox:{north:[{n,solutes},...],...},
      a:byte, dirty:byte }
]}
```

- 快照格式版本只接受 1、`unitScale` 须 ≥1、`base_side` 为合法基边长（缺省 `base_side` 视为旧版 60），重复坐标及负量等非法输入会被拒绝，不静默丢包；`restore` 要求快照的 `(unitBaseSide, unitScale)` 与引擎一致。`decode(encode(x))` 深等于 x（测试覆盖）。
- 这是纯 NBT 适配器，不直接读/写区块；M4 的 `FluidWorld.snapshotChunk/unloadChunk/loadChunk` 在更外层复用它并附加 `cx/cz`（仍是纯 Java 契约）；把该 CompoundTag 挂到 Forge 区块 capability / `zhifalali:cells` 的接线尚未实现。

## 测试

`lib/src/test/java/io/github/zhifalali/lib/`（既有 93 tests + R31 新增 28 tests = 121；按用户约束本次未运行）：

- `M1DataLayerTest`（10）与 `SeedDataTest`（3）：M1 数据层与种子资源。
- `sim/UnitScaleTest`（10）：默认 B=20,S=1（8000/8/20 级/400/160/125 g/282.42/523.8/41.85）与 B=10,S=1（1000/1/10 级/100/1000 g）、五个量纲矩阵 {ofBase(10,1),ofBase(10,2),ofBase(20,1),ofBase(20,2),ofBase(60,1)} 的全部公式、B=10,S=2 与 B=20,S=1 同值不同身份、B=60,S=1 历史参考数字、S=2/S=4 幂次、L≥240 告警边界、整数换算与溢出拒绝、`Units` 默认 facade。
- `sim/CellPhaseTest`（5）：三相容量、液→汽/固、潜热不参与但体积守恒、带符号溶质增量不漂移、非法相变原子失败。
- `sim/UpdateEngineTest`（14）：按 `TEST_SCALES` 派生期望，覆盖 NBT `base_side` 保存/往返；两拍相位、脏格门槛、方向/A 翻转、按方向批次、跨格 2 tick 波速、相邻不双计、守恒含在途、零增量不传播、容量与负账拒绝、某格应用失败时保留本格及后续待处理包、snapshot/NBT 深往返与恢复后正确帧应用。
- `sim/SurfaceLevelerTest`（7）：均衡、余数顺序、限幅、守恒、畸形输入。
- `sim/LiquidSettlerTest`（18）：四格 R1/R2 与手算逐项一致、逐项先取整后求和、整列密度域去重、half-up 份额取整、无平均密度提前停止、40 轮残差 2% 稳定与逐组分守恒、空/等密度列零交换、`gravityScale` 为 0/负/分数、真实密度水/重水/乙醇、3×3×3 单脉冲逐层沉降/全组分守恒、组成规范化及不可变、非法输入拒绝、配置默认值。
- `render/VoxelMeshTest`（10，M4）：`GreedyMesher` 整块 3×3×3 壳/异材质分体/2×2×2 分体/hidden mask；`FluidColumn` 五个量纲矩阵逐级 quads 与顶面/无底面、B=20 示例（4000→10 级等）、`heightPx/meshForAmount` 不插值；`InterfaceBand` 阈值/窄带厚度与宽度/自由面掩码/空输入；`ModelCache` 容量非法与 LRU 淘汰。
- `render/FluidAppearanceTest`（6，M4）：浓度/tint 单调与通道差（0.05 vs 0.10）、亮度与饱和度单调、`lightLevel` 阈值与单调性、发光色 800/1500/2000K、界面阈值、IGVoxel 规格随量纲派生（默认 20、B=10 为 10、B=10,S=2 为 20、B=60 参考 60；bandCount=ceil(L/10)）。
- `world/FluidWorldTest`（10，M4）：多量纲（B=10,S=1 / B=10,S=2 / B=20,S=1 / B=20,S=2）下 R2 16×16 湖 20 tick 级差 ≤1 级且 `engine().totalVolume()` 守恒、引擎格移除/快照恢复、注入下游级联守恒、跳过异溶剂与 solid、抽取部分溶质守恒、区块 unload/load 只重标边界并保留脏格、拒绝错 key/量纲/基边长身份、重复加载、1000 活跃格 tick < 2 ms（FluidWorldBench CPU 口径）。
- `render/RenderCacheTest`（5，R31）：几何缓存 60 次复用只构建一次、界面带按 height/mask 缓存与掩码规范化、`MeshCache` LRU/quad 预算/非法参数、0.01 严格阈值、R31 流体大面 quad 上限。
- `render/FluidRemainderCacheTest`（5，R31）：1 u 余量 5 quads/顶面 1 px²/无底面、贴合 level 与明度档、B10/B20 全余量枚举与 B60 抽样 ≤11 quads、缓存键含 level 与 remainder、非法参数。
- `render/BatchSubmissionTest`（13，R31）：整格 9 quads/36 顶点与顶点属性、首顶点侧面明度/UV/法线、顶面隐藏/侧面遮挡/余量/界面带、收集器排序与分组、section 键边界含负坐标、256 格静止湖 60 帧零重建且每帧分配 ≤2 KB、1000 可见格 120 帧提交中位数 <1 ms；6 个 LOD 用例：精细档经 `addFluidLod` 保留余量几何、粗粒度档把占用高度向上取整到整显示单位（1→2/3→5/6→10 等 px）、三轴组盒去重为 5 quads 且忽略组内 level/遮挡差异、各向异性单位只合并超长轴（B10 band5 合并 x/z）、粗粒度单格遮挡剔除、按 `lod→groupKey` 排序。
- `render/DistanceLodTest`（5，R31）：8 档距离上界含边界/越界钳最粗/负与 NaN 归精细、前四档固定 u 值不乘 `S`、后四档 = 表值 × `S`（5 个量纲矩阵）、仅显示单位超过格边长 `L` 的轴合并（B20/B10/B10S2/B60）、`quantizedHeight` 向上取整与非法 `unitY` 拒绝、非法/越界参数钳位或拒绝。

运行：`.\gradlew.bat :lib:test --console=plain --offline`。

## 后续接点

- **R17 接线**：`LiquidSettler.plan` 已可用于任何按顶到底给出的纯液列；尚未映射到 R18 的脏格/方向批次收件箱与 `FluidWorld` 竖直列调度；M2 的 14 项行为保持原样。
- **Forge 区块持久化**：把 `FluidWorld.snapshotChunk/unloadChunk/loadChunk` 挂到 `LevelChunk` capability 或 `ChunkDataEvent`，键名 `zhifalali:cells`，只写非默认格；世界方块/事件（放置、破坏、爆炸）驱动 `inject/setLiquid/markDirty`。
- **渲染升级**：R31 的 `SectionCollector`/`VertexWriter`/`FluidBatchSubmitter`/帧级批提交与流体距离 LOD（`DistanceLod`）已落盘，待用户构建后实测 60 帧分配、1000 可见格 <1 ms、与旧 BER 画面一致、LOD 过渡与 Embeddium 兼容；BakedModel/区块重烘的动态模型（从 BE 读 parts/液面/腔室）、R0 不规则格自由面投影、Embeddium 无崩溃/无丢面/无 Z-fighting 实机验收、固体 LOD 与可见面 greedy 合并 ≤600 quads/格的世界方块实测仍属后续。
- **M5 起**：相变触发、热账、混合/溶液、压力/气体均由后续模块扩展 `PhaseCell`/`UpdateEngine` 账本，保持“接收端只加减、总账含在途”的不变量；R4.1 热力学/潜热触发不属于 M4。
