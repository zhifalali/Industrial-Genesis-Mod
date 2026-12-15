# 更新日志

版本号遵循 `0.x.y`：`0.1.0` = M0–M1 完成，`0.2.0` = M2 单格内核，`0.3.0` = M3–M4 沉降/视觉，`0.4.0` = M5 溶液，`0.5.0` = M6–M7 固体/熔融，`0.6.0` = M8 接口，`0.7.0` = M9 有机（Chemistry 可独立安装），`0.8.0` = M10–M11 海洋/群系，`0.9.0` = M12–M13 气体/爆炸，`1.0.0` = M14 全联测通过。

## [0.1.0] - 未发布

### 新增

- Forge 1.20.1-47.4.16 工程骨架（ForgeGradle 6.0、Gradle 8.8、Java 17 toolchain）
- `zhifalali_lib` 模组入口与 COMMON 配置（`cMax`、`decayHalfLife`、`tickBudget`、`embeddiumCompat`、`gasDiffusion`、`explosionScale`、`griefing`）
- `mods.toml` 声明 gtceu / create / ae2 软依赖（`mandatory=false`，缺失即降级）
- 资源命名空间 `zhifalali`，中英语言文件

### 未实现

- 流体引擎本体（R0 固液同格体积、R12 三态数据、R2/R18 单格内核、R1/R2 水位、R17 沉降）——M1–M4 里程碑
- 数据驱动的元素/物质/相态表（R12）

## [0.1.0] M1 · 物质与三态数据层 — 2026-12-13

- 新增 `core/Units`：54,000 u/格、900 u/级、1 mB = 54 u，全部整数换算
- 新增 `chem`：`Element`（同位素丰度加权平均质量）、`ElementTable`、`Formula`（括号递归下降解析 + 摩尔质量）
- 新增 `data`：`Phase`/`PhaseData`/`Substance`（三相物性、Antoine 饱和曲线、SMILES 身份串）、`SubstanceJson`/`ElementJson`、`SubstanceRegistry`、`DataLoader`（资源包加载 + 逐文件告警 + 服务端重载监听）
- 新增 `cell/Cell`：固液同格、`Σu ≤ 54,000` 不变量、部分接收/抽取
- 新增种子数据：**1–118 全部元素**（`atomic_mass` 必填、`isotopes` 可选，放射性标注 half_life/decay_to）+ 12 纯物质（water/iron/copper/tin/oxygen/nitrogen/argon/carbon_dioxide/sodium_chloride/ethanol/dimethyl_ether/carbon_graphite）
- 新增 JUnit5：`M1DataLayerTest`（摩尔质量、括号公式、未知元素告警、固液记账、种子 JSON 解析）
- 入口 `ZhifalaliLib` 注册 `AddReloadListenerEvent`，暴露 `ZhifalaliLib.snapshot()`
- 温度口径统一：数据文件（JSON）用 °C（与附录 C 一致），加载时由 `Units.celsiusToKelvin` 转 K 存入 `PhaseData`；Antoine 系数与其适用温区按原表 °C 域保存
