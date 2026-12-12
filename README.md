# zhifalali's Lib

> Industrial Genesis 的流体引擎核心（`zhifalali_lib`）。离散 60 级水位、整数组分混合、熔融金属、气体相、数据驱动相态表。

- Minecraft **1.20.1** / Forge **47.4.16**
- Java 17（Gradle toolchain）
- 许可证：MIT
- 当前版本：**0.1.0**（M0 探针 / M1 沉降与调度内核阶段，尚未实现流体行为）

## 这是什么

本仓库是 **Industrial Genesis 整合包**自研模组的工程骨架。按设计文档，模组拆成 5 个 jar + 1 个数据包，共享同一套数据契约：

| 显示名 | mod id | 职责 |
|---|---|---|
| **zhifalali's Lib** | `zhifalali_lib` | 引擎：`u` 单位、chunk capability 存储、分层协议、相态表、渲染算法 |
| zhifalali's Fluid | `zhifalali_fluid` | 液相 + 气体 + 熔融/合金、海洋列场、群系预设 |
| zhifalali's Solid | `zhifalali_solid` | 固体两态、铸模、沉降堆积 |
| zhifalali's Chemistry | `zhifalali_chem` | 有机拼积木、实验室容器与反应 |
| zhifalali's Integrations | `zhifalali_compat` | GTCEu / Create / AE2 / Embeddium 软联动 |

规则：内容模块只依赖 lib，互不依赖；lib 不内嵌具体反应模板或群系表。当前仓库只搭建了 `zhifalali_lib` 的骨架，其余模块按里程碑逐个加入。

核心约定（摘自设计文档）：

- 1 整格 = **54,000 u**，整数运算，不出现浮点；
- 渲染 60 级离散，`900 u = 1 px`，不做平滑插值；
- 世界数据存 chunk capability（NBT 键 `zhifalali:cells`），只写非默认格；
- 所有跨格转移执行质量守恒断言（`debug` 配置开启时）。

## 目录

```
src/main/java/io/github/zhifalali/lib/
├ ZhifalaliLib.java    @Mod 入口：事件总线、COMMON 配置
└ Config.java          cMax / decayHalfLife / tickBudget / embeddiumCompat / gasDiffusion / explosionScale / griefing
src/main/resources/
├ META-INF/mods.toml   Forge 元数据（gtceu / create / ae2 为软依赖）
├ assets/zhifalali/lang/{en_us,zh_cn}.json
└ pack.mcmeta
```

## 构建

```powershell
# 需要 JDK 17（Gradle toolchain 会自动拉取）；本机可用 JBR 21 运行 Gradle
$env:JAVA_HOME = "G:\Desktop\Industrial Genesis\java\jbr"
.\gradlew.bat build
```

产物：`build/libs/zhifalali_lib-0.1.0.jar`，体积纪律要求 **< 300 KB**。

本地调试：

```powershell
.\gradlew.bat runClient
```

## 整合包侧

整合包只引用 jar，不带源码：

- `mods/zhifalali_lib-<ver>.jar`
- `config/zhifalali_lib-common.toml`（首次启动生成）

## 文档

设计文档与里程碑（M0–M13）见整合包仓库里的 `IG-FLUID-MOD-TASK.md`。

## 许可

MIT，见 [LICENSE](LICENSE)。
