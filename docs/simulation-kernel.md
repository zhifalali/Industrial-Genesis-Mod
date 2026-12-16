# M2 单格更新内核（R2 + R18）

状态：**已实现并测试，版本 0.2.0**。代码在 `io.github.zhifalali.lib.sim`，不依赖 Forge 事件总线，也不直接挂区块或方块实体。

## 范围

M2 提供可被后续世界层直接调用的纯 Java 账本与协议：

- §17 配置化量纲 `UnitScale`：整格容量、1 mB、水位级数与每级 `u`、单位换算、派生热学量随 `unitScale` 变化；
- 单格三相 `PhaseCell`：同一溶剂下的液/固/气整数 `u`、权威带符号增量 `FluidDelta`、液→汽/液→固相变；
- R18 更新内核 `UpdateEngine`：脏格、偶数 tick 发包、奇数 tick 应用、每格方向位 `A`、按来源方向的批次收件箱、在途守恒；
- `UpdateSnapshot` + `SimulationNbtCodec`：深拷贝快照、NBT 往返、卸载重载在途包与脏标记恢复；
- R2 `SurfaceLeveler`：同水体成员向整数平均水位靠拢的纯整数计划器。

### 明确不属于 M2

- 不写世界：区块 capability、方块放置/破坏事件、跨区块边界标记、玩家视觉与渲染（M4 起）。
- 不实现 R17 多密度逐对交换、密度排序或 40 轮残差（M3）。
- 不实现 R4.1 潜热/沸点/危害物性、环境热交换（M5 及对应引擎里程碑）。
- `SurfaceLeveler` 不做连通体搜索、网络级联、定时调度或“向下游溢出”。这些是世界层的职责；M4 的 16×16 湖验收会在接入时调用同一个计划器。

## `UnitScale`：唯一量纲入口

`unitScale = S` 时：

| 量 | 公式（S=1 为默认） |
|---|---|
| 整格容量 | `216,000 · S³ u` |
| 1 mB | `216 · S³ u`（Forge 对接取整、余数逐格记账由后续接口做） |
| 水位级数 | `60 · S` 级 |
| 每级 `u` | `3,600 · S² u` |
| 1 u 的质量 | `1,000,000 / (216,000 · S³) g` |

- 温度仍为 `K`；JSON 用 °C 并在装载时换算。
- `Units` 的静态常量是 `S=1` 的兼容 facade；内部计算使用 `UnitScale`。
- `Config.UNIT_SCALE`（COMMON `engine.unitScale`）默认 `1`，接受 ≥1 的 int；不设人为上限，`S>=4` 时启动日志告警内存/算力开销，`UnitScale.of` 仍拒绝放不进 `long` 的极端值。`ZhifalaliLib.VERSION = "0.2.0"`。给定 `UnitScale` 的算术溢出用 `Math.*Exact` 拒绝，不静默回绕。

## 格与增量

`PhaseCell` 在某个非空溶剂 id 下保存 `FluidCell liquid/solid/gas`。所有量都是非负 `long u`，三相之和不得超过 `cellCapacity()`；溶剂 id 不得同时出现在任一份溶质表中。空格仍必须指定溶剂身份（由 `newCell`/`PhaseCell.empty` 给出）。

`FluidDelta` 是带符号的权威增量：`amount` 与各溶质 `u` 的绝对值之和须 ≤ `|amount|`；空增量被规范化为空。它用于收件箱与相变扣加，接收端只做加/减账，不重新按浓度推导，因此不会发生溶质漂移。`FluidCell.plus/minus` 用同一套校验。

`PhaseCell.phaseShift(Phase from, Phase to, long amount)`：

- 任意两个不同相之间都可调用；只把源相的纯溶剂额度搬到目标相，源相溶质不随相变移动，因此三相总 `u` 守恒；
- 迁移量大于源相的纯溶剂量（`amount - Σsolutes`）、两相相同、量为非正、参数非法或溢出则抛 `IllegalArgumentException`/`ArithmeticException`，不半途改账。

M2 只结算“按 `u` 的相变账”，不判断该物质在当前温度/分压下是否应该相变；触发条件属于后续热力学层。

## R18：两拍协议

### 状态

- `UnitScale scale`；`tick(long gameTick)` 由调用方传入世界 tick（测试可直接传确定拍号）。
- `TreeMap<CellPos, RuntimeCell>`，`RuntimeCell` 含 `PhaseCell`、`Inbox inbox`、`boolean direction`（A）、`boolean dirty`。
- 脏格集合与每个格的有序 `TreeMap<Direction, ArrayDeque<FluidDelta>>` 收件箱。方向枚举顺序固定为 `DOWN, UP, NORTH, SOUTH, WEST, EAST`，批次保持投递先后。

### 偶数 tick — 只处理脏格并发包

1. 取当前脏格的有序快照，清空“本拍开始”的脏标记。
2. 对每个脏格（按脏格插入顺序）记录相邻格的初始 `u`。只有严格高于同溶剂邻格时才可能向该邻格发包；期望量为 `(ownStart - neighborStart) / 2`，因此高 1 u 不移动，避免来回颤动。
3. 候选邻格按方向枚举顺序排列，每格的需求封顶到本拍总预算 `uPerLevel`。多个低邻格共享发送者预算：每轮把剩余预算按“仍有需求且有容量的候选数”平分，每格最多取该轮份额与自身剩余需求；一轮后若仍有余额再分，直到预算耗尽或没有可发对象。只向实际低邻格发，不跨格。
4. 每笔包：发送者**立刻**扣除自己的液体（溶剂及溶质按发送份额成比例取整），接收者收件箱追加这笔来自发送方向的 `FluidDelta`；接收者不入稠密容器，直到奇数拍才应用。
5. 本拍真正发过至少一笔包的发送者，翻转自己的 `A`；只收到包、不发包的不翻转。未发包的脏格不翻转、也不发额外汇总包。
6. 发送者已经立即变化；接收者在下一奇数拍应用后标脏。因为发包必须“严格高于邻格”且由同一初始快照判定，一条边同一拍至多一个方向有包，相邻两格不会各自发起同一对交换。

预算单位：每格每拍总流出 ≤ `scale.uPerLevel()`（默认 3,600 u）；每个包只跨一条相邻边，在下一奇数拍才应用，因此波速 ≤ 1 格 / 2 tick。由于每包带发送时确定的溶质份额，接收端只按包加减，溶剂与溶质在单格或整个系统内都守恒（含在途）。

M2 的判据是**液位高低**，不是密度；多密度沉降与密度加权发送留给 M3，不在这个类里预埋未使用接口。

### 奇数 tick — 应用收件箱

- 不再计算新包。取分发改标后的 dirty 快照，逐格清空脏标记（应用失败时要保留待处理包）。
- 每格先把所有方向、所有批次的包按方向名顺序合并成一份 `FluidDelta`，检查本格加入后各相/溶质不为负且三相总量 ≤ 容量，然后一次性应用；成功后该格入队等待下一偶数拍。来源方向与批次都保留在 inbox 中，而不是只存“待收总数”。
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

该函数是纯计划器：不寻找 4 连通成员，不等价于 R18 的每 2 tick 单边协议；世界层每 10 tick 按同水体取成员调用它，并负责把缺/超容量向下游级联。单格每 10 tick 净值 ≤ 一级；M4 的 16×16 等量湖目标（20 tick 后级差 ≤1 级且总量不变）将在世界接线后的验收测试中覆盖。M2 单元测试已验证 16×16 等量平均、非整除余数顺序、不超一级、总量守恒、越界拒绝和输出不别名。

## 快照与 NBT

`UpdateEngine.snapshot()` 返回格式版本 1 的不可变 `UpdateSnapshot`：

- `formatVersion = 1`、`unitScale`；按 `CellPos` 排序的每格快照：溶剂、三相、inbox（来源方向 → 有序批次）、A、dirty。
- 不含全局 tick：调用方重载后决定恢复的 tick 奇偶。恢复时把 gameTick 注入引擎，批次在正确的奇数拍统一应用。
- 深拷贝：修改快照 list/solutes 不影响原引擎；`inbox` 返回也只读。

`SimulationNbtCodec.encode/decode` 的结构：

```
{ format:int, unit_scale:int, cells:[
    { x,y,z, solvent, liquid:{n:long, solutes:{id:long}},
      solid:{...}, gas:{...}, inbox:{north:[{n,solutes},...],...},
      a:byte, dirty:byte }
]}
```

- 快照格式版本只接受 1、`unitScale` 须 ≥1，重复坐标及负量等非法输入会被拒绝，不静默丢包；`restore` 要求快照的 `unitScale` 与引擎一致。`decode(encode(x))` 深等于 x（测试覆盖）。
- 这是纯 NBT 适配器，不直接读/写区块；后续世界层把该 CompoundTag 放进区块 `zhifalali:cells`，重载后恢复。

## 测试

`lib/src/test/java/io/github/zhifalali/lib/sim/`：

- `UnitScaleTest`：S=1 默认与历史 216,000/216/60/3,600 口径、S=2/3 容量与换算、热学派生量随 S 缩放。
- `CellPhaseTest`：三相容量、液→汽/固、潜热不参与但体积守恒、带符号溶质增量不漂移、非法相变原子失败。
- `UpdateEngineTest`：两拍相位、脏格门槛、方向/A 翻转、按方向批次、跨格 2 tick 波速、相邻不双计、守恒含在途、零增量不传播、容量与负账拒绝、某格应用失败时保留本格及后续待处理包、snapshot/NBT 深往返与恢复后正确帧应用。
- `SurfaceLevelerTest`：均衡、余数顺序、限幅、守恒、畸形输入。

运行：`.\gradlew.bat :lib:test --console=plain --offline`。

## 后续接点

- **M3**：在密度排序与多组分集合基础上实现 R17 重上轻下逐对交换；继续用同一收发两拍、原子结算和 inbox。
- **M4**：world/chunk 事件把脏格、边界、inbox 写入 snapshot/codec；每个水体每 10 tick 调 `SurfaceLeveler.plan`；渲染按 `Units.levels()` 做 60 级、不插值。
- **M5 起**：相变触发、热账、混合/溶液、压力/气体均由后续模块扩展 `PhaseCell`/`UpdateEngine` 账本，保持“接收端只加减、总账含在途”的不变量。
