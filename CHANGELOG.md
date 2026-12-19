# 更新日志

版本号遵循 `0.x.y`：`0.1.0` = M0–M1 完成，`0.2.0` = M2 单格更新内核，`0.3.0` = M3–M4 沉降/视觉，`0.4.0` = M5 溶液，`0.5.0` = M6–M7 固体/熔融，`0.6.0` = M8 接口，`0.7.0` = M9 有机（Chemistry 可独立安装），`0.8.0` = M10–M11 海洋/群系，`0.9.0` = M12–M13 气体/爆炸，`1.0.0` = M14 全联测通过。

## [0.3.0] M3–M4 · 纯液体沉降、引擎契约与视觉（R17 / R1 / R5 / R15）— 2026-12-19

> 范围：M3 交付 R17 纯液体多密度逐对沉降纯 Java 计划器（0.2.0 时已随仓库提交，按 §1 版本策略并入 0.3.0）；M4 交付 R1 脏格链与 60 级离散量纲、R5 逐格 tint/发光/界面带、R15 级液体柱与 greedy 网格，以及 `zhifalali_lib` 的 Forge 方块/方块实体/BER/命令/无人值守自检接线。

### M3 新增（R17，历史记录）

- `sim/LiquidComposition`：不可变有序的 `组分 id → u` 非负整数账；忽略零量、精确总量求和、拒绝空/非法 id、负量/null。

- `sim/LiquidSettler`：R17 纯液体竖直沉降计划器。`plan(顶→底列, 密度表[, gravityScale])` 返回不可变 `Round(cells, exchanges, exchangedUnits)`，`changed()` 仅在存在交换时为真。纯液体阶段每组分独立作中轴；密度域 `D` 取整列实际出现密度的去重集合；逐边界读取轮首快照，对每个重/轻配对分别用十进制精确算术计算两侧份额并 `HALF_UP` **逐项先取整**，再取 `Δ=min(两侧份额)`、仅 `Δ>0` 记交换并逐项累加至两侧格净变化（等量交换、重侧失重得轻、轻侧得重失轻）；两侧同拍结算、不改入参；不做平均密度提前停止，不追加持有量 clamp，不用未出现的密度或旧原型的 guard；只有本轮所有配对 Δ 全 0 才零更新。若逐项按格叠加导致负余额则抛 `IllegalStateException` 拒绝出账，溢出以精确算术拒绝。

- `Config.GRAVITY_SCALE`（COMMON `engine.gravityScale`）：默认 `1.0`，范围 `[-1,1]`；`k_g<0` 重侧反向向上浮起，`k_g=0` 关闭，分数按 `|k_g|` 线性放慢。计划器三参重载可显式传值。

- `LiquidSettlerTest`（17）：四格 R1/R2 与逐项手算、逐项取整先于求和、整列密度域与去重、half-up、无平均密度停、40 轮残差/守恒、空/等密度、gravityScale 0/负/分数、真实密度水/重水/乙醇、3×3×3 单脉冲、组成不可变/非法输入/配置默认。

### M3 验收与修复

- 四格（单格 100 u，密度降序列 d4,d3,d2,d1，行顶→底）R1 = `[83,17,0,0]/[17,58,25,0]/[0,25,58,17]/[0,0,17,83]`；R2 = `[56,27,17,0]/[26,30,26,18]/[18,26,30,26]/[0,17,27,56]`。**任务书 v1.51 订正 R17/R2 中 d3/d2 的旧错位笔误**（与 v1.15 修订及逐项公式一致）。
- 40 轮：第 20 轮为 `[0,0,2,98]/[0,1,97,2]/[2,97,1,0]/[98,2,0,0]` 且仍交换，第 21 轮首次全零、持续稳定到第 40 轮（残差 2 u 重侧/2%，按自由扩散接受）；每轮每格总量 100 u、各组分全列总量 100 u、组成非负；保留 R3–R4 翻越。
- 3×3×3 单脉冲（R19 初态：27 格满格 216,000 u，纯 d1 中仅顶层中心为纯 d4；每拍 9 条竖直列同拍计划，无水平）：中心列 `D={1,4}`，第 1/2 拍各一次 216,000 u 全量交换逐层下降，第 3 拍起零更新；总计 2 个有变化轮、2 笔交换，逐拍每格 216,000 u 守恒，最终纯 d4 在底层中心、其余 8 列不变。R19 的“22 拍/202 次交换”属早期原型数据，不作为定稿 R17 的断言；R19 α=0.2 水平扩散仍为候选，未实现。

### M4 新增（R1 / R5 / R15 + Forge 接线）

- `world/FluidWorld`：把 `UpdateEngine` 包成世界层。写入（`newCell/setLiquid/addLiquid/...`）后自动由脏格链维护水平活跃集；`tick(gameTick)` 顺序为 `activateDirty()` → 每 10 tick 调 `levelStep()`（4 连通、同溶剂、非固态屏障水体用 `SurfaceLeveler.plan` 每格 ≤1 级多轮齐平，齐平放在偶数拍 `engine.tick` 的 dispatch 之前，保证收件箱无在途、不会把在途量当缺失反复振荡）→ `engine.tick(gameTick)` → 再次收脏；零计划后活跃集移除，稳态空转。
- 注入/抽取：`inject(pos, solvent, delta)` 从目标格起按 DOWN/NORTH/SOUTH/WEST/EAST/UP 逐格填满空闲，剩余量继续 BFS 向下游级联（可新建同溶剂格），返回已注入量；`extract(pos, maxUnits)` 按比例取溶质、溶剂吸收取整余数；两者都经 `UpdateEngine.setLiquid` 记账并触发脏格链。
- 区块契约：`ChunkKey`（16×16）、`SolidView`、`snapshotChunk/unloadChunk/loadChunk`——`snapshotChunk` 导出该区块格快照（`SimulationNbtCodec` 格式 1 + `cx/cz`）；`unloadChunk` 先快照再从引擎移除并清活跃集；`loadChunk` 校验 key/量纲、只恢复尚不存在的格、只把区块边界格（localX/localZ ∈ {0,15}）重新标脏并入活跃集（“重载只重算边界”），重复加载返回 0。**注**：这是纯 Java NBT 契约，尚未挂到 Forge `LevelChunk` capability 或 `ChunkDataEvent`（见边界）。
- `render/FluidAppearance`：浓度 `c=Σsolutes/amount`、温度 `T`；`tint(base,c,T)` 以 HSB 提亮 + 降饱和表示变浅，再按温度向发光色混合；发光色 800K 暗红 `0xFF8B1A0A` → 1500K 橙白 `0xFFFFD8A8` → 2000K 亮黄 `0xFFFFFF66`；`lightLevel(T)`：<800K 为 0，800–1500K 线性 4→9，1500–2000K 线性 9→15，≥2000K 为 15。
- `render/IGVoxel`：每格为 60·S×60·S×60·S px 立方格（S=unitScale；1 级 = 1 px = `3,600·S² u`，高度 60·S 级，R15/§17）；每 10px 一档 ±3% 明度阶梯（底 1.03/0.97 交替，`bandCount=6·S`），由网格 quad 顶点色 `bandColor` 实现；贴图为单张 30×30 灰度基础图 `ig_voxel.png`（R5/§1），无渐变、由 tint 着色。
- `render/GreedyMesher`：只输出暴露面（相邻为空或材质不同的面），同材质共面按最大矩形 greedy 合并，`hiddenBoundaryMask` 可按面位隐藏外边界（如下游底面）；整块 60³ 仅 6 quads，带空腔壳体 12 quads，多分体/异材质界面正确，复杂 2×2×2 分体 48 quads（≤600/格）。
- `render/FluidColumn`：液位 1..(60·S) 级离散柱网格：侧面按每 10px 一档材质分成矩形 quad + 顶面 1 个 quad；level 0/1/30/60 分别得到 0/5/13/25 quads；`heightPx(units)=level(units)`，`meshForAmount` 直接按 `u` 取网格，不做任何平滑插值。
- `render/InterfaceBand`：仅当 `|c_below − c_above| > 0.01`（严格大于；NaN 不画）时画界面窄带；厚度 `min(2, level)` px，只保留 `freeSideMask` 指定的自由侧面（不画顶面、不画满格）；上方为空/空液位/浓度差 ≤0.01 返回 `null`。
- `render/ModelCache`：LRU（accessOrder `LinkedHashMap`），按 `(variantId, V hash)` 键缓存网格；容量 ≤0 抛 `IllegalArgumentException`。
- Forge 接线（`zhifalali_lib`）：
  - `ModFluids`：DeferredRegister 注册 FluidType/Fluid/Block/BlockEntityType；`zhifalali_lib:test_fluid`（`ForgeFlowingFluid.Source/Flowing`，slopeFindDistance 4、levelDecreasePerBlock 1、tickRate 5）与 `zhifalali_lib:fluid_cell`（`FluidCellBlock`，无碰撞无遮挡、`RenderShape.INVISIBLE`）。
  - `TintedFluidType extends FluidType`：`getLightLevel(FluidState, getter, pos)` / `getTemperature(...)` / `initializeClient(Consumer<IClientFluidTypeExtensions>)` 按格内 `FluidCellBlockEntity` 的浓度与温度返回值；客户端扩展提供按位置 `getTintColor` 与 `ig_voxel` 灰度基础贴图（无 BE 时回退水/0/300K）。
  - `block/FluidCellBlock`、`FluidCellBlockEntity`：BE 字段 `amountU`、`concentration`、`temperatureK`、`solventId`（默认 water/0/300K），NBT 键 `amount_u/concentration/temperature_k/solvent`，`getUpdateTag/handleUpdateTag/getUpdatePacket` 同步客户端，`getLightEmission` 按温度经 `FluidAppearance.lightLevel`。
  - `client/FluidCellRenderer`（BER）：读取 BE 的 `amountU/concentration/temperatureK`，`FluidColumn.mesh` 输出顶/侧面 quad，逐格 tint、侧面按材质档 `IGVoxel.bandColor` 着色；正上方同溶剂格浓度差 > 0.01 时叠加 `InterfaceBand` 窄带（`freeSideMask` 由水平四邻是否实心渲染判定）；`RenderType.entityTranslucent`，通过 `ClientEvents` 在 `EntityRenderersEvent.RegisterRenderers` 注册（Embeddium 兼容后备路线，未做 BakedModel 区块重烘）。
  - `M4Commands`：`/zhifalali m4 cell <x> <y> <z> <amount> [c] [T]` 在服务端放置 `fluid_cell` 并配置 BE；`/zhifalali m4 selftest` 运行 M4 自检；环境变量 `ZHIFALALI_SELFTEST` 含 `m4` 时 `ServerStartedEvent` 自动自检并 `server.halt(false)`，便于无人值守验证。
- `M4SelfTest`（日志前缀 `[zhifalali][M4]`）：R1 级数/脏格链（108,000 u→30 级；中心注水后后续 tick 仅中心与 6 邻进入脏/活跃集且收敛后清空）、R2 16×16 湖 20 tick 级差与总量守恒、1000 活跃格性能、R15 流体柱/网格（1/30/60 级与整块/空腔/分体≤600）、R5 tint/发光/界面带阈值、Forge BE NBT 往返与 `test_fluid` 注册检查。
- 贴图：`assets/zhifalali_lib/textures/fluid/ig_voxel.png`（30×30 灰度基础贴图，744 B，满足 R5 基础贴图 30×30 与 §1 贴图 ≤32×32）；明暗档 ±3% 在网格 quad 顶点色里按档实现（`IGVoxel.bandColor`），贴图无渐变。
- 测试（M4 新增 25，总 86）：`render/VoxelMeshTest`（9）、`render/FluidAppearanceTest`（6）、`world/FluidWorldTest`（10：含 16×16 湖 20 tick 级差/守恒、注入级联、抽取、unload/load 只重标边界、拒绝错 key/量纲、1000 活跃格性能）。

### M4 验收与口径

- 性能口径：共享低配机上墙钟被无关负载放大，故 perf 测试改用线程 CPU 时间（`ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime()`，不可用回退 nanoTime），由 `world/FluidWorldBench` 统一执行：6 个 40×25（偶空奇满、1000 活跃格）世界 × 20 tick 预热，再 12 个新世界 × 20 tick 测量求平均；独立实测 `avg=0.781 ms/tick`（墙钟 4.949 ms/tick），`total=108,000,000` 与期望一致，`activeCellsAfter=0`（活跃集收敛清空）。语义与算法未变、测试未跳过。
- R1 级数口径：任务书 R1 验收原文“两格 16,200/37,800 u 相邻→级差 24px”与 §17/`UnitScale` 冲突；按 §17 公式 `level(u)=floor(u / (3,600·S²))`，S=1 时 `level(16,200)=4`、`level(37,800)=10`，差 6 级 = 6 px。实现与测试（`R1-levels`）按 §17/`UnitScale` 为准，并在自检日志中记录旧 24px 数值被取代。
- R15 尺寸口径：R15 正文残留旧“顶面 30×30、侧面 30×60”表述，与 v1.47 已统一的 60×60×60 及 §17 `L=60·S` 冲突；实现按 R15/§17 当前口径：几何为 `60·S`×`60·S`×`60·S` px 立方格（横向 60·S px、高 60·S px、60·S 级、1 级 = 1 px；S=1 为 60×60×60 px），贴图取单张 30×30 灰度基础图 `ig_voxel.png`（R5 基础贴图 30×30、§1 ≤32×32），每 10px 一档 ±3% 明度由顶点色 `bandColor` 实现；一格容量仍由 UnitScale 决定（`216,000·S³ u`），碰撞/占位仍为 1 格。

### 构建与文档（0.3.0）

- 离线 `.gradlew.bat clean build --console=plain --offline --max-workers=2`：**BUILD SUCCESSFUL**，42 actionable tasks: 42 executed（全部执行），耗时 34m 14s（2026-12-19）。
- 五个 0.3.0 jar：`zhifalali_lib-0.3.0.jar` **224,532 B**、`zhifalali_fluid-0.3.0.jar` 2,848 B、`zhifalali_solid-0.3.0.jar` 2,854 B、`zhifalali_chem-0.3.0.jar` 2,846 B、`zhifalali_compat-0.3.0.jar` 2,868 B，均 < 600 KB；lib jar 资源含 `ig_voxel.png` 744 B。
- 测试：**86 tests / 0 failures / 0 errors / 0 skipped**（M1 13 + M2 31 + M3 17 + M4 25）。
- M4 无头自检（`:lib:runServer` + `ZHIFALALI_SELFTEST=m4`）：`:lib:runServer`（平世界 `selftest_flat`）+ `ZHIFALALI_SELFTEST=m4` 无人值守通过：`[zhifalali][boot] zhifalali_lib 0.3.0 loaded (...)`，随后日志 `[zhifalali][M4] server selftest requested via ZHIFALALI_SELFTEST=m4` → `R1 levels: 108000u->30 16200u->4 37800u->10 delta=6px (legacy 24px in R1 superseded by 7 formula)` → `R2 lake 16x16: level gap 0u (limit 3600u), total 27648000 (expected 27648000)` → `perf: 1000 active cells (0 after), avg 0.977 ms/tick over 12x20 ticks (wall 15.251 ms/tick, cpuTimed=true, limit 2.0 ms), total 108000000 (expected 108000000)` → `R15 mesher: cube=6 shell3x3=12 multiPart=12 eightPart=48 quads (limit 600)` → `R5 tint: c=0.05 0xFF3665D2 c=0.10 0xFF3E6BD4 maxChannelDiff=8 light(800/1500/2000)=4/9/15 bandQuads=4` → `forge roundtrip: block=zhifalali_lib:fluid_cell fluidType=zhifalali_lib:test_fluid amount=108000 c=0.05 T=900.0 light=5` → `selftest PASS (7 checks, 0 failures, 14188 ms)` → `server selftest finished: PASS; halting server`（`server.halt(false)` 自动退出、exit code 0；日志 `lib/run/logs/latest.log`，首次普通世界因机器高负载卡 Preparing spawn area 0% 已用平世界测试实例配置解决）。
- 更新了 `docs/simulation-kernel.md`（M4 世界层/渲染/Forge 接线与测试）、`README.md`、`docs/modules.md` 与任务书 §9。

### 明确边界（0.3.0）

- 渲染走 **BER 路线**（同一份 `GreedyMesher/FluidColumn` 网格代码的兜底提交）：尚未实现 BakedModel/区块重烘动态模型与 `Embeddium` 专项测试；R0 不规则格腔室的完整自由面投影与多分体世界方块尚未接入，`FluidCellRenderer` 目前只按整格柱 + 上邻界面窄带渲染。
- 区块持久化目前是纯 Java `FluidWorld.snapshotChunk/unloadChunk/loadChunk` NBT 契约，**未挂接** Forge `LevelChunk` capability / `ChunkDataEvent` / `AttachCapabilitiesEvent`；`zhifalali:cells` 等 Forge 层存档接线留待后续。
- `LiquidSettler`（R17）仍是独立纯 Java 计划器，未接入 `UpdateEngine` 的两拍发送/收件箱或 `FluidWorld` 竖直列调度；`FluidCellBlockEntity` 目前只承载单格 `amountU/concentration/temperatureK/solvent` 渲染与展示状态，世界模拟主体在 `FluidWorld` 纯 Java 层。
- `TintedFluidType` 的逐位置 tint/贴图依赖所查位置存在 `FluidCellBlockEntity`；普通流体格回退默认水色（R5 逐格 tint 已为方块实体路线就绪，尚未接管原版/Forge 全局流体渲染）。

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
