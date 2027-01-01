# 内容模块（zhifalali_*）

`zhifalali_lib` 之外的内容模块，按任务书 §1 的模块划分（5 jar + 1 数据包）：

| 工程 | mod id | 显示名 | 负责内容 | 依赖 |
|---|---|---|---|---|
| `lib/` | `zhifalali_lib` | zhifalali's Lib | 引擎 / 数据契约 / 命名 / 动态注册（R0、R2、R3、R4、R4.1、R4.2、R5、R12、R17、R18；M2 内核、M3 R17 计划器、M4 世界层/参数化离散视觉/Forge 接线、M5 `solution/` 溶液/污染/水热力学/能量账本纯 Java 内核已落盘；M6 `solid/`（R16 固体两态 + R0 格内腔室 + §20 软硬/含水量/流化/软碎屑）纯 Java 内核与 Forge 世界接线已落盘；R31 缓存 BER + SectionCollector/VertexWriter/帧级批提交 + 距离 LOD 已落盘——R31 渲染与 Embeddium 兼容已由用户实机确认正常，其余均待用户构建验证） | 无 |
| `fluid/` | `zhifalali_fluid` | zhifalali's Fluid | 液相 + 气体 + 熔融（R8/R9/R10/R14/R16） | `lib` |
| `solid/` | `zhifalali_solid` | zhifalali's Solid | 固体两态、铸模、沉降堆积（R16） | `lib` |
| `chem/` | `zhifalali_chem` | zhifalali's Chemistry | 有机拼积木、实验室、反应模板（R13） | `lib` |
| `compat/` | `zhifalali_compat` | zhifalali's Integrations | GTCEu / Create / AE2 / Embeddium 软联动 | 各模组 optional |

规则（任务书 §1）：

1. **内容模块只依赖 lib，互不依赖**；同一流体可出现两次，但 id 与数据以 lib 契约为准。
2. `zhifalali_compat` 放最后，全部 `optional`，不装照常运行。
3. 所有 `zhifalali_*` 与 lib 同版本号发布，保证 JSON 契约一致。

## 构建

多工程结构，根 `build.gradle` 用 `subprojects {}` 共享 ForgeGradle 配置，各模块只声明自己的 id 与依赖：

```
gradlew build --offline       # 产出 5 个同版本 jar
gradlew :lib:runClient        # 只有 lib 生成 run 配置
gradlew :lib:runServer        # 无头服务端（eula.txt 写 eula=true）
```

产物（0.4.0）：

```
lib/build/libs/zhifalali_lib-0.4.0.jar
fluid/build/libs/zhifalali_fluid-0.4.0.jar
solid/build/libs/zhifalali_solid-0.4.0.jar
chem/build/libs/zhifalali_chem-0.4.0.jar
compat/build/libs/zhifalali_compat-0.4.0.jar
```

注意：

- 4 个内容工程各自会跑一遍 ForgeGradle setup，**首次全量构建约 5 分钟**；MCP 产物缓存在 `GRADLE_USER_HOME`，之后再构建会快很多。
- 8 GB 内存的机器建议 `--max-workers=1`，`org.gradle.jvmargs` 保持 `-Xmx1800m`。
- 构建必须带 `--offline`（本机缓存已具备依赖）。

## 模块骨架

```
<module>/
├ build.gradle                                    # implementation project(':lib')
├ src/main/java/io/github/zhifalali/<module>/<Entry>.java   # @Mod 入口（空壳）
├ src/main/resources/META-INF/mods.toml           # 展开 ${mod_version}，依赖 zhifalali_lib
└ src/main/resources/assets/<mod_id>/lang/{en_us,zh_cn}.json
```

实现阶段按里程碑往各模块里填代码（v1.25 重排后）：M1 物质/三态/R0 记账、M2 单格内核、M3 沉降、M4 视觉在 `lib`；M5 溶液、M7 熔融、M10–M13 海洋/群系/气体/爆炸在 `fluid`；M6 固体在 `solid`；M9 有机在 `chem`；M8 接口在 `compat`；M14 跨模块。M7 的简单化学（盐水蒸发/锈蚀/燃烧）放 `fluid`。**现状注记（M5）**：为复用 `UnitScale`/`PhaseCell`/`FluidWorld` 的整数账，M5 的 R3/R4/R4.1/R4.2 纯 Java 内核当前落在 `lib/solution/`，`fluid` 仍只有独立 `@Mod` 空壳；后续 Forge 世界接线与 `fluid` 模块化迁移按里程碑推进。

截至 **2026-12-19**，版本 **0.3.0**（M3 与 M4 合并发布）：`lib` 包含配置化量纲（`unitBaseSide` B 与 `unitScale` S 共同派生：默认 B=20,S=1 → L=20 px、V=8,000 u、1 mB=8 u、20 级、400 u/级、阈值 160 u；B=10,S=2 数值同 B=20,S=1 但身份不同；`B=60,S=1` 为旧文参考口径）、M1 数据层、M2 更新内核、M3 R17 纯液体沉降计划器（`sim/LiquidComposition`、`sim/LiquidSettler` 与 `engine.gravityScale`），以及 M4 的世界层（`world/FluidWorld`：脏格链、4 连通水体 10 tick 齐平、注入溢出级联、抽取、分块 NBT 快照/卸载/只重标边界加载）、视觉层（`render/FluidAppearance`、`IGVoxel`、`GreedyMesher`、`FluidColumn`、`InterfaceBand`、`ModelCache`，几何为 `L×L×L` px、`L` 级、`bandCount=ceil(L/10)`）、Forge 接线（`ModFluids`、`TintedFluidType`、`block/`、`client/`、`/zhifalali m4 cell|selftest` 与 `ZHIFALALI_SELFTEST=m4` 无头自检）和单张 30×30 灰度基础贴图 `ig_voxel.png`。M2–M4 的边界、算法、验收与未接线项见 [simulation-kernel.md](simulation-kernel.md)。其余四个内容模块仍只有独立的 `@Mod` 空壳和构建配置，等各自里程碑填充。

**2026-12-26 未提交渲染管线（R31，待用户构建验证）**：`build.gradle` 工具链按任务书 v2.5 改为 JDK 25（源码仍 `--release 17`）；`client/FluidCellRenderer` 改为只把可见非空格压入 `FluidRenderBatch` 的 `SectionCollector`，由 `ClientRenderEvents` 在 `AFTER_SKY` 开始帧、`AFTER_TRIPWIRE_BLOCKS` 对半透明流体每帧一次 `endBatch` 提交；`VertexWriter`/`FluidSubmitTarget`/`FluidBatchSubmitter` 逐顶点直写全部属性并以 `finally` 保证清空与释放，异常时永久降级为缓存版 BER 立即写入。几何缓存 `FluidGeometryCache` 联合 `FluidMeshCache`/`InterfaceBandCache`/`FluidRemainderCache`/`MeshCache<K>`（LRU 4096 条 + 1,000,000 quad 预算），余量另有 4096 槽 `long` 键快表，`FluidAppearance.tint` 内联 HSB 转换；按用户实机反馈（m02117）保留半透明 alpha `0x99` 与 1 u 余量小方块（居中 greedy 合并 ≤11 quads）。新增 `render/DistanceLod`（v2.8→v2.11 显示单位表：6 档距离上界 10/25/35/45/60/80 格，显示单位前两档固定 (1,1,1)/(5,5,5) u（不乘 S），后四档 (10s,10s,10s)/(20s,10s,20s)/(20s,20s,20s)/(40s,40s,40s) u（`s=unitScale`），超过 80 格保持最粗；非空流体按显示单位向上取整，某轴单位超过格边长 `L` 时按该轴 1/2/4 格合并；粗粒度组去重为一个完整显示单位方盒，单格为 `box(L, 向上取整高度, L)`；精细档 ≤10 格保持整级液柱+1 u 余量+界面带）；`Config.render.lodEnabled`（默认 true，`lodSegmentDistance` 已删除）；`SectionCollector.addFluidLod` 按 `lod→groupKey` 排序，`FluidGeometryCache.box(w,h,d)` 缓存 LOD 方盒，`FluidBatchSubmitter` 合并提交，`FluidRenderBatch.applyLod` 用同一显示单位向上取整并做粗粒度遮挡。新增纯 Java `RenderCacheTest`（5）、`FluidRemainderCacheTest`（5）、`BatchSubmissionTest`（13）、`DistanceLodTest`（5），R31 共 28 用例、全仓预期 121；渲染与 Embeddium 兼容已由用户实机确认正常（m03011）；性能用例改为只计数 sink + 线程 CPU 时间测量后待用户重跑。按用户约束本次未运行构建/测试、未提交 git。

**2026-12-27 版本 0.4.0（M5 溶液与共存，待用户构建测试/提交）**：`gradle.properties` 与 `ZhifalaliLib.VERSION` 升为 `0.4.0`。M5 的纯 Java 内核落在 `lib` 的 `io.github.zhifalali.lib.solution`：`SolutionMixer`（R3 浓度差交换 `V=floor(k·min(u_i,u_j))`、`k=0.05`、按比例取整与整数守恒、抽取还原）、`SolutionField`（active-set、结算 3 tick/交换 10 tick、≤2048 格/拍、>128 格降频每 5 tick、同溶剂才交换、空集零工作与收敛）、`PollutionStore`（R4 原版水 chunk 污染、群系基线 0.03/0.003/0.02、`cMax=0.15`、按 `lastDecayTick` 时间差半衰期 30 min 衰减、NBT 重载不变）、`WaterThermodynamics` + `WaterCell`（R4.1 Clausius–Clapeyron 沸点、显热/潜热平台、0.1·u/tick 气化限速、参考 B60 216,000 u 显热 334 MJ/汽化 2.26 GJ/1 u 10.46 kJ）、`EnergyLedger`（R4.2 `E_src=E_work+E_heat+E_latentStored+E_rejected`、`workFraction=0.35`、每 10 tick 容差 5% 审计、超差降级只关地形破坏并保留蒸汽云）。配置新增 `solution.mixK`、`solution.settlementInterval`、`solution.exchangeInterval`、`solution.workFraction`；命令 `/zhifalali m5 selftest`，`ZHIFALALI_SELFTEST` 支持 `m4`/`m5` 统一依次自检后自动 halt（`M5SelfTest` 9 checks）。新增 6 个测试文件共 40 用例（`SolutionMixerTest` 8、`SolutionFieldTest` 8、`PollutionStoreTest` 8、`WaterThermodynamicsTest` 4、`WaterCellTest` 6、`EnergyLedgerTest` 6），全仓静态计数 161；按用户约束（m01685）本次未运行构建/测试、未提交 git。M5 尚未接入 Forge 世界 tick/区块 capability/渲染；物态表 JSON 通用相变引擎、盐析出、R10 蒸汽、R11 压力等仍属后续里程碑。

**2026-12-27 历史记录：M6 前两块（R16 固体两态 + R0 格内腔室；随后 §20 已补齐，见下条，待用户构建验证）**：按用户要求（m03527）先落盘 M6 的两块纯 Java 内核，位于 `lib/solid/`：`SolidComposition`（不可变有序组分账、最大余数拆分）、`VoxelMask`（边长 `L` 的三维位图、1 体素 = 1 u）、`FixedSolid`/`SolidState`（固定态与游离态两态、格总固体 ≤ V）、`ChamberLayout`（固定占用位图的 6 连通空腔划分，仅运行时缓存、不落盘）、`ChamberCell`（每腔容量 = 腔体素数，固定态变化时重算布局并按体素重叠+最大余数迁移旧腔液体，无空位/不足则拒绝）、`SolidWorld`（包装 `FluidWorld`：每 10 tick 一次整格跳变沉降，每堆每次 ≤1 格，重沉轻浮、无液受重力、默认不水平流动；进入有液格时不足空间由目标液体等量置换回流，保持格内固体+液体 ≤ V 与总量守恒；满格且本拍未动的游离固体自动固化为整格固定态，variant `solid`、300 K；`breakFixed` 回游离态；`snapshotChunk/unloadChunk/loadChunk` 将流体与固体放在同一 `CompoundTag` 的 `fluids`/`solids` 键下，加载先流体后固体、跳过区块外或已存在格并校验 mask side/容量）。新增 5 个测试文件共 37 用例（`SolidCompositionTest` 5、`VoxelMaskTest` 7、`ChamberLayoutTest` 7、`ChamberCellTest` 7、`SolidWorldTest` 11），全仓静态计数 198。**2026-12-27 追加世界接线（待用户构建/测试，m03862）**：`world/ForgeWorldRuntime`（单维度 `FluidWorld`+`SolidWorld` 包装、`setFluid`、整维 `snapshotAll/loadAll`）、`world/FluidWorldData`（`SavedData`，`zhifalali_world_runtime`）、`world/ForgeWorldManager`（按维度缓存运行时，`ServerTickEvent` END 自动推进并同步 BE、`ServerStarted/Stopping` 存取整维快照、屏障取 `ServerLevel.isSolidRender`）；`FluidCellBlockEntity` 增 `solid_free_u/solid_free_id/solid_fixed` 与 `setSolid`；`FluidCellRenderer` 叠加固体调试层；命令 `m4 cell/step/dump/lake` 与 `m6 solid|fixed|freeze|break|dump|settle`。**版本仍 0.4.0**（M6 目标 0.5.0 待 §20 完成后升）；该段之后已补齐 §20（见下一条 2026-12-27 M6 §20 记录）；仍剩多分体世界方块、`zhifalali:cells` 区块 capability、R17 两拍与 M5 世界 tick 接线；按用户约束（m01685）未运行构建/测试、未提交 git。

**2026-12-27 M6 §20 软/硬、液体属性、流化与软碎屑（待用户构建测试/提交，m04077）**：按用户要求补齐 M6 剩余 §20——`lib/solid/` 新增 `HardnessClass`（HARD/SOFT）、`MaterialTemplate`/`MaterialTemplateJson`/`MaterialTable` 与 `data/zhifalali/templates/moisture/*.json` 12 个模板（dirt/clay/sand/gravel/snow/wood_chips/wood 软，stone/iron/copper/glass/ceramic 硬；未收录按硬处理，数据包同名覆盖；硬材料禁止吸湿容量/流化阈值，可流化需 product 非空且 fineFraction>0）、`LiquidAttributes`（`moisture` 等吸收账，与腔室自由液体两套账）、`ToolKind`/`ScoopResult`；`SolidWorld` 新增 `absorb/absorbFromCell/squeeze/evaporate/evaporateFree/seepExcess/moistureTick/evaporateMoistureOnce/diffuseMoistureOnce/fluidize/solidify/phaseChangeOnce/scoop/mergeSoftOnce` 及模板/含水量查询：超容渗出为自由液体、挤出失败回补、模板按 `diffuse_interval`/`evap_interval` 查表步进（无逐 tick 解方程）、`moisture > threshold·dry` 流化为 `product` 悬浮液（空液格换溶剂，溶质键 `fine:<id>`，量=当前液+moisture+fine，扣 moisture）、`solidify` 在溶剂 ≤ threshold·细粒总量时固化回软块并记回 moisture、铲土 SHOVEL 取一层 `side² u`/其他工具取 `layer/4` 并按比例带走 moisture、`mergeSoftOnce` 按确定性邻里偏好 + 同模板 + 含水比差 ≤ `merge_tolerance` + 目标空间合并；`snapshotChunk/loadChunk` 增 `absorbed` 吸收账往返。命令 `/zhifalali m6` 扩展 `absorb|moisture|evaporate|dry|squeeze|scoop|fluidize|solidify|merge|template|selftest`；`M6SelfTest`（`[zhifalali][M6]`）9 checks；`ZHIFALALI_SELFTEST` 支持 `m6` 并在自检后自动 halt；`FluidCellBlockEntity` 增 `moisture_u`/`setMoisture`，`ForgeWorldRuntime` 用数据包模板构造 `SolidWorld`。新增 4 测试文件 24 用例（`MaterialTemplateTest` 6、`MoistureLedgerTest` 7、`FluidizeTest` 6、`SoftMaterialTest` 5），M6 共 9 文件 61 用例、全仓静态 222（121+40+61）。**边界**：§20 仍只在 `SolidWorld` + BE 摘要/调试渲染，不是真实方块碰撞/掉落；`squeeze/seepExcess/phaseChangeOnce` 经 `FluidWorld` 注入时未计固定固体占位，极端可令液体+固体超 V（测试未覆盖），世界化时应限 `cap-solid-liquid`；多分体世界方块、`zhifalali:cells` 区块 capability、R17 两拍与 M5 世界 tick 仍未做；版本仍 0.4.0（M6–M7 合并 0.5.0）；按用户约束（m01685）未运行构建/测试、未提交 git。
