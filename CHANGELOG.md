# 更新日志

版本号遵循 `0.x.y`：`0.1.0` = M0–M1 完成，`0.2.0` = M2 单格更新内核，`0.3.0` = M3–M4 沉降/视觉，`0.4.0` = M5 溶液，`0.5.0` = M6–M7 固体/熔融，`0.6.0` = M8 接口，`0.7.0` = M9 有机（Chemistry 可独立安装），`0.8.0` = M10–M11 海洋/群系，`0.9.0` = M12–M13 气体/爆炸，`1.0.0` = M14 全联测通过。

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
