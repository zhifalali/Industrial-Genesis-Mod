# 更新日志

版本号遵循 `0.x.y`：`0.1.0` = M0–M1 完成，`0.2.0` = M2 单格更新内核，`0.3.0` = M3–M4 沉降/视觉，`0.4.0` = M5 溶液，`0.5.0` = M6–M7 固体/熔融，`0.6.0` = M8 接口，`0.7.0` = M9 有机（Chemistry 可独立安装），`0.8.0` = M10–M11 海洋/群系，`0.9.0` = M12–M13 气体/爆炸，`1.0.0` = M14 全联测通过。

## [未发布] M3 · 纯液体沉降（R17）— 2026-12-18

> 范围：R17 纯液体多密度逐对沉降的纯 Java 单拍计划器。按 §1 版本策略，0.3.0 在 M3–M4 合并发布，故本里程碑不单独升版，工程/产物保持 0.2.0。

### 新增

- `sim/LiquidComposition`：不可变有序的 `组分 id → u` 非负整数账；忽略零量、精确总量求和、拒绝空/非法 id、负量/null。
- `sim/LiquidSettler`：R17 纯液体竖直沉降计划器。`plan(顶→底列, 密度表[, gravityScale])` 返回不可变 `Round(cells, exchanges, exchangedUnits)`，`changed()` 仅在存在交换时为真。纯液体阶段每组分独立作中轴；密度域 `D` 取整列实际出现密度的去重集合；逐边界读取轮首快照，对每个重/轻配对分别用十进制精确算术计算两侧份额并 `HALF_UP` **逐项先取整**，再取 `Δ=min(两侧份额)`、仅 `Δ>0` 记交换并逐项累加至两侧格净变化（等量交换、重侧失重得轻、轻侧得重失轻）；两侧同拍结算、不改入参；不做平均密度提前停止，不追加持有量 clamp，不用未出现的密度或旧原型的 guard；只有本轮所有配对 Δ 全 0 才零更新。若逐项按格叠加导致负余额则抛 `IllegalStateException` 拒绝出账，溢出以精确算术拒绝。
- `Config.GRAVITY_SCALE`（COMMON `engine.gravityScale`）：默认 `1.0`，范围 `[-1,1]`；`k_g<0` 重侧反向向上浮起，`k_g=0` 关闭，分数按 `|k_g|` 线性放慢。计划器三参重载可显式传值。
- `LiquidSettlerTest`（17）：四格 R1/R2 与逐项手算、逐项取整先于求和、整列密度域与去重、half-up、无平均密度停、40 轮残差/守恒、空/等密度、gravityScale 0/负/分数、真实密度水/重水/乙醇、3×3×3 单脉冲、组成不可变/非法输入/配置默认。

### 验收与修复

- 四格（单格 100 u，密度降序列 d4,d3,d2,d1，行顶→底）R1 = `[83,17,0,0]/[17,58,25,0]/[0,25,58,17]/[0,0,17,83]`；R2 = `[56,27,17,0]/[26,30,26,18]/[18,26,30,26]/[0,17,27,56]`。**任务书 v1.51 订正 R17/R2 中 d3/d2 的旧错位笔误**（与 v1.15 修订及逐项公式一致）。
- 40 轮：第 20 轮为 `[0,0,2,98]/[0,1,97,2]/[2,97,1,0]/[98,2,0,0]` 且仍交换，第 21 轮首次全零、持续稳定到第 40 轮（残差 2 u 重侧/2%，按自由扩散接受）；每轮每格总量 100 u、各组分全列总量 100 u、组成非负；保留 R3–R4 翻越。
- 3×3×3 单脉冲（R19 初态：27 格满格 216,000 u，纯 d1 中仅顶层中心为纯 d4；每拍 9 条竖直列同拍计划，无水平）：中心列 `D={1,4}`，第 1/2 拍各一次 216,000 u 全量交换逐层下降，第 3 拍起零更新；总计 2 个有变化轮、2 笔交换，逐拍每格 216,000 u 守恒，最终纯 d4 在底层中心、其余 8 列不变。R19 的“22 拍/202 次交换”属早期原型数据，不作为定稿 R17 的断言；R19 α=0.2 水平扩散仍为候选，未实现。

### 构建与文档

- 离线 `.gradlew.bat clean build --console=plain --offline --max-workers=2` 通过（42 tasks，4m 7s）；JUnit **61 tests / 0 failures / 0 errors / 0 skipped**（新增 17，既有 44 无回归）。
- 五个 0.2.0 jar：lib **160,902 B**；fluid **2,846 B**；solid **2,854 B**；chem **2,843 B**；compat **2,867 B**，均 < 600 KB。
- 更新 [docs/simulation-kernel.md](docs/simulation-kernel.md)（M3 数据表示、逐对算法、验收数值与 R19 口径）、README（M3 状态、<600 KB 上限）、docs/modules.md 与任务书 §9（v1.51 同步 R2 笔误与本快照）。

### 明确边界

- `LiquidSettler` 是独立纯 Java 单拍计划器：**未接入** `UpdateEngine` 的 R18 两拍发包/有序 inbox、`PhaseCell/FluidCell` 的多溶剂组成、NBT 或世界腔室/方块事件/渲染；M2 类与协议行为未改动。上述接线归 M4/后续里程碑。

## [0.2.0] M2 · 单格更新内核 — 2026-12-17

### 新增

- `core/UnitScale`：按任务书 §17 配置化量纲——容量 `216,000·S³ u`、1 mB `216·S³ u`、`60·S` 级、每级 `3,600·S² u`，单位质量/汽化热/比热/熔化热等派生量随 `S` 计算；COMMON `engine.unitScale` 默认 1、不设硬上限，`S>=4` 时启动日志告警。`Units` 保留默认量纲的静态兼容入口，`Cell` 改走 `UnitScale`。
- `sim/PhaseCell`、`FluidCell`、`FluidDelta`：单格三相整数组分账；互斥的溶剂/溶质 id；带符号的权威增量；纯溶剂按 `u` 的相变原语（源相溶质不迁移，总 `u` 守恒）。只做记账，不含温度/潜热触发条件。
- `sim/UpdateEngine`：R18 两拍协议，偶数 tick 只处理脏格并发包、奇数 tick 合并应用收件箱；每格独立方向位 `A` 只在真实发包时翻转；按方向保存有序批次；高液位向同溶剂低邻格发包，每格每拍总预算 `uPerLevel`、多个低邻格公平轮分；发送者即扣、下一奇数拍应用，波速 ≤1 格/2 tick；相邻不双计，总账含在途。
- `sim/UpdateSnapshot`、`SimulationNbtCodec`：深拷贝不可变快照（三相、方向/批次 inbox、A、dirty、unitScale，不含全局 tick）；NBT 格式版本 1 的 `encode/decode`，恢复后按世界拍号继续处理在途包。`restore` 校验量纲。
- `sim/SurfaceLeveler`：R2 纯整数水面齐平计划器——目标为 `floor(total/n)`、余数按成员顺序补前 `r` 格，每格净位移 ≤一级，供给/需求按比例配平，`Σdelta=0` 且不越界。世界层选 4 连通水体、每 10 tick 调用一次并做下游级联；该接线留到 M4。

### 修复与测试

- 更新内核发包前的可用容量计入该格已有在途；逆向在途使投影余额为负时拒绝再追加正向包，奇数拍按原账报告并可保留待处理包，避免静默丢账。
- 奇数拍应用某格收件箱失败时保留本格及后续尚未处理格的待应用标记，下一次奇数拍可继续应用合法包，不因更早的非法包丢包。
- 新增 `UnitScaleTest`（5）、`CellPhaseTest`（5）、`SurfaceLevelerTest`（7）、`UpdateEngineTest`（14），JUnit 合计 **44**（含既有 M1 的 13）。离线 `.\gradlew.bat clean build --console=plain --offline --max-workers=2` 通过：44 tests、0 failures、0 errors、0 skipped。
- 五个 0.2.0 jar 均构建成功：lib 150,810 B；fluid 2,846 B；solid 2,853 B；chem 2,845 B；compat 2,867 B（均 <300 KB）。0.1.0 的旧产物由 `clean` 清除，发放时只带 0.2.0。

### 文档

- 新增 [docs/simulation-kernel.md](docs/simulation-kernel.md)：M2 范围、两拍协议、整数水面计划器、NBT 结构、测试与后续接点。
- README、docs/modules.md 与本任务书 §9 同步为 0.2.0；README 改为当前离线构建与量纲说明。

### 明确边界

- M2 是纯 Java 内核：未挂接区块 capability/事件/方块/渲染，未实现 R17 多密度沉降、R4.1 热力学、M4 的 16×16 湖与性能验收；这些由后续里程碑按任务书 §6 完成。

## [0.1.0] M0–M1 · 骨架与数据层 — 2026-12-13

- Forge 1.20.1-47.4.16 多工程骨架（ForgeGradle 6、Gradle 8.8、Java toolchain 21 + `--release 17`），`lib` / `fluid` / `solid` / `chem` / `compat` 五 jar 与整合包侧数据契约。
- `zhifalali_lib` 入口与 COMMON 配置；`mods.toml` 以 `${mod_version}` 展开，声明 GTCEU/Create/AE2 为可选依赖。
- `core/Units` 默认量纲：216,000 u/格、3,600 u/级、216 u/mB（任务书 v1.47 全文统一后的数值）；JSON 温度用 °C，`celsiusToKelvin` 加载时转 K，引擎内部用 K。
- `chem`：元素表与同位素、化学式解析与摩尔质量、原子图（原子/键、规范哈希、价键校验）、键能与组宏展开。
- `data`：三相物性、Antoine 饱和曲线、元素/物质/组/键能 JSON 加载与注册表；中英语言文件与流体标签。
- 种子资源：**1–118 全部元素**、**15 条物质 JSON**、2 个组宏（methyl、hydroxyl）、键能表；4 张流体贴图、3 个流体标签等资源。
- `cell/Cell` 固液同格整数体积模型、`log/Log`。
- JUnit：`M1DataLayerTest`（10）、`SeedDataTest`（3），离线 `:lib:test` 全部通过。
