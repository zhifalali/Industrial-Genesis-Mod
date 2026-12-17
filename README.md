# zhifalali's Lib

> Industrial Genesis 的流体引擎核心（`zhifalali_lib`）。离散水位、整数组分记账、单格相变与跨格更新协议。

- Minecraft **1.20.1** / Forge **47.4.16**
- Java 17（Gradle toolchain 21，`--release 17`）
- 许可证：MIT
- 当前版本：**0.2.0**（M0–M3 完成：M2 单格更新内核与 M3 R17 纯液体沉降计划器已实现；版本号按任务书 §1 在 M4 后统一升 0.3.0，世界挂载与视觉尚未接入）

## 这是什么

本仓库是 **Industrial Genesis 整合包**自研模组的工程骨架。按设计文档，模组拆成 5 个 jar + 1 个数据包，共享同一套数据契约：

| 显示名 | mod id | 职责 |
|---|---|---|
| **zhifalali's Lib** | `zhifalali_lib` | 引擎：`u` 量纲、相态/元素/物质数据、更新内核、后续存储与渲染 |
| zhifalali's Fluid | `zhifalali_fluid` | 液相 + 气体 + 熔融/合金、海洋列场、群系预设 |
| zhifalali's Solid | `zhifalali_solid` | 固体两态、铸模、沉降堆积 |
| zhifalali's Chemistry | `zhifalali_chem` | 有机拼积木、实验室容器与反应 |
| zhifalali's Integrations | `zhifalali_compat` | GTCEu / Create / AE2 / Embeddium 软联动 |

规则：内容模块只依赖 lib，互不依赖；lib 不内嵌具体反应模板或群系表。当前其余模块仍是可独立构建的骨架。

核心约定：

- `unitScale = S`（默认 1）：整格容量 **216,000·S³ u**，1 mB = **216·S³ u**，液面 **60·S 级**、每级 **3,600·S² u**；默认量纲即 216,000 u/格、216 u/mB、60 级、3,600 u/级；
- 全部流体账用整数 `u`，不出现浮点；密度、能量、潜热等随 `S` 的派生量统一由 `UnitScale` 计算；
- JSON 物性温度用 °C，加载后转成 K，引擎内部用 K；
- R18 更新协议：偶数 tick 只处理脏格并发包，奇数 tick 合并收件箱；收件箱按来源方向和批次保存，每格方向位 `A` 独立，只在真实发出包裹时翻转；
- M2 的持久化合同是 `UpdateSnapshot` + `SimulationNbtCodec`（格式版本 1，不含全局 tick）；真正挂到区块 capability 属于后续世界层；
- M3 R17：纯液体每组分独立作中轴，整列实际出现密度构成去重域 `D`，`gravityScale` 默认 1（范围 [-1,1]）；整数份额逐对先取整再求和，每边界同拍结算，仅整轮所有 Δ 全 0 才停止，不做平均密度提前停止；`LiquidSettler` 是独立单拍计划器，尚未接入两拍收发或世界层。

## 当前代码

```
lib/src/main/java/io/github/zhifalali/lib/
├ ZhifalaliLib.java / Config.java   @Mod 入口、COMMON 配置（含 unitScale）
├ core/Units.java                   S=1 便捷 facade
├ core/UnitScale.java               §17 配置化量纲与派生值
├ chem/ data/                       M1 原子图、组宏、元素/物质数据层
├ cell/Cell.java                    M1 默认量纲固液同格模型
└ sim/                              M2 单格更新内核 + M3 纯液体沉降
  ├ PhaseCell / FluidCell / FluidDelta   三相与带符号权威增量
  ├ Inbox / UpdateEngine                 两拍协议、方向位、在途守恒
  ├ UpdateSnapshot / SimulationNbtCodec 深拷贝快照与 NBT 往返
  ├ SurfaceLeveler                        R2 整数水面齐平计划器
  └ LiquidComposition / LiquidSettler     M3 R17 纯液逐对沉降计划器与 gravityScale
```

M2 的范围、协议细节、M3 的 R17 算法/验收数据与明确边界见 [docs/simulation-kernel.md](docs/simulation-kernel.md)。

## 构建

```powershell
$env:JAVA_HOME = "G:\Desktop\Industrial Genesis\java\jbr"
$env:GRADLE_USER_HOME = "G:\Desktop\Industrial Genesis\.gradle-home"
.\gradlew.bat build --console=plain --offline --max-workers=2
.\gradlew.bat :lib:test --console=plain --offline
```

必须带 `--offline`：本机缓存已具备全部依赖，在线模式会卡在 Maven 请求上。

产物为 5 个 jar：`lib/build/libs/zhifalali_lib-0.2.0.jar`、`fluid/…/zhifalali_fluid-0.2.0.jar`、`solid/…`、`chem/…`、`compat/…`；体积纪律要求 **每个 jar < 600 KB**（任务书 v1.50）。

本地调试：

```powershell
.\gradlew.bat :lib:runClient --offline
```

## 整合包侧

整合包只引用 jar，不带源码：

- `mods/zhifalali_lib-<ver>.jar`
- `config/zhifalali_lib-common.toml`（首次启动生成）

## 文档

- [任务书](../IG-FLUID-MOD-TASK.md)：规格、里程碑与进度快照
- [M2–M3 内核、协议与 R17 纯液体沉降](docs/simulation-kernel.md)
- [模块说明](docs/modules.md)
- [更新日志](CHANGELOG.md)

## 许可

MIT，见 [LICENSE](LICENSE)。
