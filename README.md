# zhifalali's Lib

 > Industrial Genesis 的流体引擎核心（`zhifalali_lib`）。离散水位、整数组分记账、单格相变、跨格更新协议、溶液/污染/水热力学账本与按基边长派生的离散视觉。

- Minecraft **1.20.1** / Forge **47.4.16**
- Java 17 源码（`--release 17`；任务书 v2.5 起 `build.gradle` 工具链为 JDK 25，Gradle 8.8 daemon 可用 JBR 21 运行）
- 许可证：MIT
 - 当前版本：**0.4.0**（M0–M5 已落盘；M6 全部纯 Java 内核 R16 固体两态 + R0 格内腔室 + §20 软硬/含水量/流化/软碎屑已落盘、Forge 世界接线已落盘，版本待 M6–M7 合并发布 0.5.0；另有 2026-12-26 的 R31 缓存 BER、帧级批量提交与距离 LOD 渲染管线；M6 新增 61 用例、全仓静态 222 用例；R31 渲染与 Embeddium 兼容已由用户实机确认正常，M5/M6（含世界接线）均待用户本机构建测试与提交）

## 这是什么

本仓库是 **Industrial Genesis 整合包**自研模组的工程骨架。按设计文档，模组拆成 5 个 jar + 1 个数据包，共享同一套数据契约：

| 显示名 | mod id | 职责 |
|---|---|---|
| **zhifalali's Lib** | `zhifalali_lib` | 引擎：`u` 量纲、相态/元素/物质数据、更新内核、世界层、视觉与 Forge 基础接线 |
| zhifalali's Fluid | `zhifalali_fluid` | 液相 + 气体 + 熔融/合金、海洋列场、群系预设 |
| zhifalali's Solid | `zhifalali_solid` | 固体两态、铸模、沉降堆积 |
| zhifalali's Chemistry | `zhifalali_chem` | 有机拼积木、实验室容器与反应 |
| zhifalali's Integrations | `zhifalali_compat` | GTCEu / Create / AE2 / Embeddium 软联动 |

规则：内容模块只依赖 lib，互不依赖；lib 不内嵌具体反应模板或群系表。当前其余模块仍是可独立构建的骨架。

核心约定：

- `unitBaseSide = B`（默认 20，配置范围 10–60，须为 10 的倍数）与 `unitScale = S`（默认 1）：视觉边长 `L = B·S` px、整格容量 `V = L³ = (B·S)³ u`、`1 mB = V/1000 = (B·S)³/1000 u`、液面 `L` 级、每级 `L² u`、结算阈值 `V/50 u`；**默认（B=20,S=1）**：20×20×20 px、8,000 u/格、8 u/mB、20 级、400 u/级、阈值 160 u；`B=60,S=1` 为正文旧值的历史参考口径（216,000 u、216 u/mB、60 级、3,600 u/级）；`B=10,S=1` 为 10 px/1,000 u/1 u mB/10 级/100 u；`B=10,S=2` 与 `B=20,S=1` 数值相同但 `(B,S)` 身份不同，NBT 用 `base_side`+`unit_scale` 区分。所有量纲由 `core/UnitScale` 派生（任务书 §17）；
- 全部流体账用整数 `u`，不出现浮点；密度、能量、潜热等随 `B`/`S` 的派生量统一由 `UnitScale` 计算；
- JSON 物性温度用 °C，加载后转成 K，引擎内部用 K；
- R18 更新协议：偶数 tick 只处理脏格并发包，奇数 tick 合并收件箱；收件箱按来源方向和批次保存，每格方向位 `A` 独立，只在真实发出包裹时翻转；
- M2 的持久化合同是 `UpdateSnapshot` + `SimulationNbtCodec`（格式版本 1，不含全局 tick）；M4 在 `world/FluidWorld` 提供 `snapshotChunk/unloadChunk/loadChunk` 的分块 NBT 契约（尚未挂 Forge `LevelChunk` capability）；
- M3 R17：纯液体每组分独立作中轴，整列实际出现密度构成去重域 `D`，`gravityScale` 默认 1（范围 [-1,1]）；整数份额逐对先取整再求和，每边界同拍结算，仅整轮所有 Δ 全 0 才停止，不做平均密度提前停止；`LiquidSettler` 是独立单拍计划器，尚未接入两拍收发或世界层；
- M4 引擎契约：`world/FluidWorld` 的 tick 顺序为 `activateDirty()` → 每 10 tick（偶数拍 dispatch 前）`levelStep()` 由 `SurfaceLeveler` 对 4 连通同溶剂水体多轮齐平 → `engine.tick(gameTick)` → 再收脏；注入按 BFS 向下游溢出级联，抽取按比例取溶质；
- M4 视觉（R5/R15）：每格为 `L×L×L` px 立方格（`L=B·S`；默认 B=20,S=1 为 20×20×20 px，参考 B=60,S=1 为 60×60×60 px），按 `L` 级（1 级 = 1 px = `L² u`；默认 400 u、参考 3,600 u）垂直填充，不插值；每 10px 一档 ±3% 明度由顶点色实现（`bandCount=ceil(L/10)`，默认 2 档、参考 6 档）；贴图是单张 30×30 灰度基础图 `ig_voxel.png`（无渐变，由 tint 着色）；`FluidAppearance` 给出浓度/温度 tint、800/1500/2000K 发光色与 `lightLevel`；上方同溶剂且浓度差 > 0.01 时只画 2px 自由侧面界面窄带；网格由 `GreedyMesher` 合并暴露面。
- R31 渲染管线（缓存 BER + 帧级批量提交）：`FluidMeshCache` / `InterfaceBandCache` / `FluidRemainderCache` 缓存几何，`MeshCache<K>` 提供 LRU + quad 总预算，余量另走 4096 槽原始 `long` 键快表；`FluidCellRenderer` 用完整纹理路径 `IGVoxel.BASE_TEXTURE` 修复紫红缺图，顶点 alpha `0x99` 使液体半透明；不足一整级的余量按 1 u = 1×1×1 px 小方块居中 greedy 合并渲染（1 u 也可见），整级主体仍走 `FluidColumn` 大面。BER 只把可见格压入 `FluidRenderBatch` 的 `SectionCollector`，客户端帧事件在 `AFTER_TRIPWIRE_BLOCKS` 对半透明 `RenderType` 每帧一次 `endBatch`；`VertexWriter` + `FluidSubmitTarget`/`FluidBatchSubmitter` 逐顶点直写 position/UV/color/light/overlay/normal，热路径无装箱/流/Map 分配；收集或提交异常时永久降级为缓存版 BER 立即写入。远距 LOD（`render/DistanceLod`，`Config.render.lodEnabled` 默认 true）：按相机距离 6 档给出每轴显示单位（u）：前两档 ≤10 `(1,1,1)`、≤25 `(5,5,5)` 为固定 u 值（不乘 S）；后四档 ≤35 `(10s,10s,10s)`、≤45 `(20s,10s,20s)`、≤60 `(20s,20s,20s)`、≤80 `(40s,40s,40s)`（`s=unitScale`），超过 80 格保持最粗；非空流体不足一个显示单位也按一个显示单位向上取整显示；某轴显示单位大于格边长 `L` 时按该轴 1/2/4 格合并成一个完整显示单位的去重方盒；精细档（≤10 格）保持整级液柱 + 1 u 余量 + 界面带。渲染与 Embeddium 兼容已由用户实机确认正常（m03011）；R31 新增 28 个用例的构建/测试由用户本机执行。
- M5 溶液与共存（R3/R4/R4.1/R4.2）：`solution/SolutionMixer` 实现整数守恒的浓度差交换 `V=floor(k·min(u_i,u_j))`（默认 `k=0.05`，逐溶质按比例向下取整、余量为纯溶剂）与抽取；`solution/SolutionField` 实现 active-set 调度（结算每 3 tick 一拍、交换每 10 tick 一拍、每拍 ≤2048 格、距玩家 >128 格降频到每 5 tick、不同溶剂不互溶、空集零工作、收敛后 active 为空）；`solution/PollutionStore` 实现原版水 chunk 级污染（`c=pollution_u/u_cell` 钳 [c0,cMax]，海洋 0.03/河流 0.003/冻洋 0.02，半衰期 30 min 按 `lastDecayTick` 时间差一次衰减，NBT 保存 `cx/cz/u_cell/last_decay_tick/solutes`，重载数值不变）；`solution/WaterThermodynamics` 给出 Clausius–Clapeyron 沸点、显热/汽化/熔化能量、`0.1·u/tick` 气化限速与过冷保持；`solution/WaterCell` 为单格固/液/气 + 温度 + 潜热平台账本（`applyHeat` 返回 `HeatResult`，`inputJ=sensibleJ+latentJ+leftoverJ`）；`solution/EnergyLedger` 保证 `E_src=E_work+E_heat+E_latentStored+E_rejected`（默认 `workFraction=0.35`，每 10 tick 审计容差 5%，超差降级关闭地形破坏并保留蒸汽云）。配置 `solution.mixK=0.05`、`solution.settlementInterval=3`（2–5）、`solution.exchangeInterval=10`（1–200）、`solution.workFraction=0.35`（0–1）；`/zhifalali m5 selftest` 与 `ZHIFALALI_SELFTEST=m5` 提供 9 项无头自检。**M5 目前为纯 Java 内核与自检，尚未挂 Forge 世界 tick、区块 capability 或流体渲染；按用户约束（m01685）未运行构建/测试、未提交 git。**
- M6（R16 固体两态 + R0 格内腔室 + §20 软硬/液体属性，纯 Java `solid/`，待用户构建测试）：`SolidComposition` 守恒拆分（最大余数法），`VoxelMask` 是边长 `L` 的三维占用位图（1 体素 = 1 u），`FixedSolid`/`SolidState` 描述固定/游离两态，`ChamberLayout` 按 6 连通空腔划分腔室（仅运行时缓存、不落盘），`ChamberCell` 管理每腔液体并在一格内液体+固体 ≤ V 下迁移（最大余数法），`SolidWorld` 包装 `FluidWorld`：每 10 tick 整格跳变沉降（每堆每次 ≤1 格，重沉轻浮、无液受重力；进有液格时置换回流保持守恒），满格且本拍未动的游离固体自动固化为固定态（variant `solid`、300 K），`breakFixed` 回游离态；`snapshotChunk/unloadChunk/loadChunk` 把流体、固体与 §20 吸收账合并在同一 `CompoundTag`（键 `fluids`/`solids`/`absorbed`）。**§20（m04077）**：`HardnessClass`（HARD/SOFT）、`MaterialTemplate`/`MaterialTemplateJson`/`MaterialTable` 与 `data/zhifalali/templates/moisture/*.json` 12 个模板（dirt/clay/sand/gravel/snow/wood_chips/wood 软，stone/iron/copper/glass/ceramic 硬；硬无吸湿/流化参数，未收录按硬处理，数据包同名覆盖）；`LiquidAttributes` 单独记吸收液体（`moisture` 为含水量，与腔室自由液体两套账）；`SolidWorld` 新增 `absorb/absorbFromCell/squeeze/evaporate/evaporateFree/seepExcess/moistureTick/evaporateMoistureOnce/diffuseMoistureOnce/fluidize/solidify/phaseChangeOnce/scoop/mergeSoftOnce` 与 `ToolKind`/`ScoopResult`：超容渗出为自由液体、挤出失败回补、模板每 `diffuse_interval`/`evap_interval` 查表步进；`moisture ≤ threshold·dry` 不流化，超阈值把细粒（`fine_fraction`）化入流体通道为 `product`（空液格换溶剂，溶质键 `fine:<id>`，量=当前液+moisture+fine，扣 moisture），`solidify` 在溶剂 ≤ threshold·细粒总量时固化回软块并记回 moisture；软料铲土 SHOVEL 取 `side² u`/其他取 `layer/4` 并带走 moisture；`mergeSoftOnce` 按确定性邻格偏好、同模板、含水比差 ≤ `merge_tolerance` 且有空间合并。**世界接线（2026-12-27，待用户构建测试）**：`world/ForgeWorldRuntime`（单维度 `FluidWorld`+`SolidWorld`，`MaterialTable.withOverrides(DataLoader.get().materialTemplates())`）与 `world/ForgeWorldManager`（`ServerTickEvent` END 自动推进流体扩散/10 tick 齐平/固体沉降并同步 BE，所有运行区块未加载时跳过；`ServerStarted/Stopping` 读写整维 `FluidWorldData`（`SavedData`，`zhifalali_world_runtime`）；屏障取 `ServerLevel.isSolidRender`）；`FluidCellBlockEntity` 增 `solid_free_u/solid_free_id/solid_fixed`、`moisture_u` 与 `setSolid/setMoisture`；`FluidCellRenderer` 叠加游离固体柱/固定整盒调试层。命令：`m4 cell|step|dump|lake`，`m6 solid|fixed|freeze|break|dump|settle|absorb|moisture|evaporate|dry|squeeze|scoop|fluidize|solidify|merge|template|selftest`；`ZHIFALALI_SELFTEST` 支持 `m4`/`m5`/`m6`（`M6SelfTest` 9 checks）。**仍未做**：§20 真实方块碰撞/掉落（当前只在 SolidWorld + BE 摘要/调试渲染）；`squeeze/seepExcess/phaseChangeOnce` 向 `FluidWorld` 注入未计固定固体占位，极端可令液+固超 V，世界化时需限 `cap-solid-liquid`；多分体世界方块、`zhifalali:cells` 区块 capability、R17 两拍、M5 溶液/热力学世界 tick；未改版本号（仍 0.4.0），全仓静态 222 用例，按 m01685 未运行构建/测试、未提交 git。

## 当前代码

```
lib/src/main/java/io/github/zhifalali/lib/
├ ZhifalaliLib.java / Config.java   @Mod 入口、COMMON 配置（unitBaseSide/unitScale/tickBudget 等）
├ ModFluids.java / TintedFluidType.java  Forge 流体/方块/方块实体注册与按格 tint/温度
├ M4Commands.java / M4SelfTest.java     /zhifalali m4 cell|selftest、无头自检
├ M5Commands.java / M5SelfTest.java     /zhifalali m5 selftest、溶液/共存无头自检
├ M6Commands.java / M6SelfTest.java     /zhifalali m6 固体/§20 命令、M6 无头自检
├ core/Units.java                   默认 B=20,S=1 便捷 facade
├ core/UnitScale.java               §17 配置化量纲与派生值
├ chem/ data/                       M1 原子图、组宏、元素/物质数据层
├ cell/Cell.java                    M1 默认量纲固液同格模型
├ block/                            FluidCellBlock、FluidCellBlockEntity（NBT/同步/发光）
├ client/                           FluidCellRenderer（BER）、ClientEvents、FluidRenderBatch、ClientRenderEvents、ClientFluidRenderTypes、PoseVertexSink（R31）
├ render/                           FluidAppearance、IGVoxel、GreedyMesher、FluidColumn、InterfaceBand、ModelCache、FluidMeshCache、InterfaceBandCache、MeshCache、FluidRemainderCache、FluidGeometryCache、SectionCollector、VertexSink、VertexWriter、FluidSubmitTarget、FluidBatchSubmitter、DistanceLod（R31）
├ world/                            FluidWorld、ChunkKey、SolidView、FluidWorldBench、ForgeWorldRuntime、ForgeWorldManager、FluidWorldData
├ solution/                         M5 溶液与共存：SolutionMixer、SolutionField、PollutionStore、WaterThermodynamics、WaterCell、EnergyLedger
├ solid/                            M6 R16 两态 + R0 腔室 + §20：SolidComposition、VoxelMask、FixedSolid、SolidState、ChamberLayout、ChamberCell、SolidWorld、HardnessClass、MaterialTemplate、MaterialTemplateJson、MaterialTable、LiquidAttributes、ToolKind、ScoopResult
└ sim/                              M2 单格更新内核 + M3 纯液体沉降
  ├ PhaseCell / FluidCell / FluidDelta   三相与带符号权威增量
  ├ Inbox / UpdateEngine                 两拍协议、方向位、在途守恒
  ├ UpdateSnapshot / SimulationNbtCodec 深拷贝快照与 NBT 往返
  ├ SurfaceLeveler                        R2 整数水面齐平计划器
  └ LiquidComposition / LiquidSettler     M3 R17 纯液逐对沉降计划器与 gravityScale
```

 M2–M6（含 §20）的范围、协议细节、R17/R3/R4/R4.1/R4.2 与 R16/R0/§20 算法/验收数据、世界层/渲染/Forge 接线与明确边界见 [docs/simulation-kernel.md](docs/simulation-kernel.md)。

## 构建

```powershell
$env:JAVA_HOME = "H:\java\java25"
$env:GRADLE_USER_HOME = "G:\Desktop\Industrial Genesis\.gradle-home"
.\gradlew.bat clean build --console=plain --offline --max-workers=2
.\gradlew.bat :lib:test --console=plain --offline
```

必须带 `--offline`：本机缓存已具备全部依赖，在线模式会卡在 Maven 请求上。

工具链说明（任务书 v2.5 / R29）：`build.gradle` 的 Java toolchain 为 **25**（本机 `H:\java\java25`），主源码仍 `options.release=17`；Gradle 8.8 daemon 用 `JAVA_HOME` 指向的 JBR 21 即可。若 Gradle 报找不到 25，在 `gradle.properties` 加 `org.gradle.java.installations.paths=H:\\java\\java25`（属性文件里反斜杠需写成双反斜杠），或让 IDE 的 Gradle JVM / JDK 指向已配置的 25。

 产物为 5 个 jar：`lib/build/libs/zhifalali_lib-0.4.0.jar`、`fluid/…/zhifalali_fluid-0.4.0.jar`、`solid/…`、`chem/…`、`compat/…`；体积纪律要求 **`zhifalali_lib` ≤ 1 MB、其余每个 jar < 600 KB**，贴图总量 < 64 KB（任务书 §1，v2.10 起）。

本地调试：

```powershell
.\gradlew.bat :lib:runClient --offline
.\gradlew.bat :lib:runServer --offline   # 需要 lib/run/eula.txt 为 eula=true
 $env:ZHIFALALI_SELFTEST = "m4"   # 或 "m5" / "m4,m5"；也可用 ZHIFALALI_SELFTEST=m5 只跑 M5
 .\gradlew.bat :lib:runServer --console=plain --offline   # 无头运行对应自检后自动 halt
```

 游戏内也可用 `/zhifalali m4 cell <x> <y> <z> <amount> [c] [T]` 放置测试流体格（查看按 `L=B·S` 的离散液柱/tint/发光/界面带；默认 B=20 即 20 级），`/zhifalali m4 selftest` 运行同一套自检（日志前缀 `[zhifalali][M4]`）；`/zhifalali m5 selftest` 运行 M5 溶液/污染/水热力学/能量账本自检（日志前缀 `[zhifalali][M5]`，B=20/60 各 5 项 + 全局 1 项 = 9 checks）。

## 整合包侧

整合包只引用 jar，不带源码：

- `mods/zhifalali_lib-<ver>.jar`
- `config/zhifalali_lib-common.toml`（首次启动生成）

## 文档

- [任务书](../IG-FLUID-MOD-TASK.md)：规格、里程碑与进度快照
 - [M2–M5 内核、协议、R17 纯液体沉降、R3/R4/R4.1/R4.2 溶液与共存、参数化离散视觉/Forge 接线与 R31 渲染缓存尝试](docs/simulation-kernel.md)
- [模块说明](docs/modules.md)
- [更新日志](CHANGELOG.md)

## 许可

MIT，见 [LICENSE](LICENSE)。
