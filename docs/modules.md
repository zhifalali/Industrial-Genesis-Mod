# 内容模块（zhifalali_*）

`zhifalali_lib` 之外的内容模块，按任务书 §1 的模块划分（5 jar + 1 数据包）：

| 工程 | mod id | 显示名 | 负责内容 | 依赖 |
|---|---|---|---|---|
| `lib/` | `zhifalali_lib` | zhifalali's Lib | 引擎 / 数据契约 / 命名 / 动态注册（R0、R2、R5、R12、R17、R18；M2 内核、M3 R17 计划器、M4 世界层/参数化离散视觉/Forge 接线已落地；R31 缓存 BER + SectionCollector/VertexWriter/帧级批提交 + 距离 LOD 已落盘，待用户构建验证） | 无 |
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

产物（0.3.0）：

```
lib/build/libs/zhifalali_lib-0.3.0.jar
fluid/build/libs/zhifalali_fluid-0.3.0.jar
solid/build/libs/zhifalali_solid-0.3.0.jar
chem/build/libs/zhifalali_chem-0.3.0.jar
compat/build/libs/zhifalali_compat-0.3.0.jar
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

实现阶段按里程碑往各模块里填代码（v1.25 重排后）：M1 物质/三态/R0 记账、M2 单格内核、M3 沉降、M4 视觉在 `lib`；M5 溶液、M7 熔融、M10–M13 海洋/群系/气体/爆炸在 `fluid`；M6 固体在 `solid`；M9 有机在 `chem`；M8 接口在 `compat`；M14 跨模块。M7 的简单化学（盐水蒸发/锈蚀/燃烧）放 `fluid`。

截至 **2026-12-19**，版本 **0.3.0**（M3 与 M4 合并发布）：`lib` 包含配置化量纲（`unitBaseSide` B 与 `unitScale` S 共同派生：默认 B=20,S=1 → L=20 px、V=8,000 u、1 mB=8 u、20 级、400 u/级、阈值 160 u；B=10,S=2 数值同 B=20,S=1 但身份不同；`B=60,S=1` 为旧文参考口径）、M1 数据层、M2 更新内核、M3 R17 纯液体沉降计划器（`sim/LiquidComposition`、`sim/LiquidSettler` 与 `engine.gravityScale`），以及 M4 的世界层（`world/FluidWorld`：脏格链、4 连通水体 10 tick 齐平、注入溢出级联、抽取、分块 NBT 快照/卸载/只重标边界加载）、视觉层（`render/FluidAppearance`、`IGVoxel`、`GreedyMesher`、`FluidColumn`、`InterfaceBand`、`ModelCache`，几何为 `L×L×L` px、`L` 级、`bandCount=ceil(L/10)`）、Forge 接线（`ModFluids`、`TintedFluidType`、`block/`、`client/`、`/zhifalali m4 cell|selftest` 与 `ZHIFALALI_SELFTEST=m4` 无头自检）和单张 30×30 灰度基础贴图 `ig_voxel.png`。M2–M4 的边界、算法、验收与未接线项见 [simulation-kernel.md](simulation-kernel.md)。其余四个内容模块仍只有独立的 `@Mod` 空壳和构建配置，等各自里程碑填充。

**2026-12-26 未提交渲染管线（R31，待用户构建验证）**：`build.gradle` 工具链按任务书 v2.5 改为 JDK 25（源码仍 `--release 17`）；`client/FluidCellRenderer` 改为只把可见非空格压入 `FluidRenderBatch` 的 `SectionCollector`，由 `ClientRenderEvents` 在 `AFTER_SKY` 开始帧、`AFTER_TRIPWIRE_BLOCKS` 对半透明流体每帧一次 `endBatch` 提交；`VertexWriter`/`FluidSubmitTarget`/`FluidBatchSubmitter` 逐顶点直写全部属性并以 `finally` 保证清空与释放，异常时永久降级为缓存版 BER 立即写入。几何缓存 `FluidGeometryCache` 联合 `FluidMeshCache`/`InterfaceBandCache`/`FluidRemainderCache`/`MeshCache<K>`（LRU 4096 条 + 1,000,000 quad 预算），余量另有 4096 槽 `long` 键快表，`FluidAppearance.tint` 内联 HSB 转换；按用户实机反馈（m02117）保留半透明 alpha `0x99` 与 1 u 余量小方块（居中 greedy 合并 ≤11 quads）。新增 `render/DistanceLod`（v2.8 显示单位表：8 档距离上界 5/10/15/25/35/45/60/80 格，显示单位前四档固定 (1,1,1)/(2,2,2)/(5,5,5)/(10,5,10) u（不乘 S），后四档 (10s,10s,10s)/(20s,10s,20s)/(20s,20s,20s)/(40s,40s,40s) u（`s=unitScale`），超过 80 格保持最粗；非空流体按显示单位向上取整，某轴单位超过格边长 `L` 时按该轴 1/2/4 格合并；粗粒度组去重为一个完整显示单位方盒，单格为 `box(L, 向上取整高度, L)`；精细档 ≤5 格保持整级液柱+1 u 余量+界面带）；`Config.render.lodEnabled`（默认 true，`lodSegmentDistance` 已删除）；`SectionCollector.addFluidLod` 按 `lod→groupKey` 排序，`FluidGeometryCache.box(w,h,d)` 缓存 LOD 方盒，`FluidBatchSubmitter` 合并提交，`FluidRenderBatch.applyLod` 用同一显示单位向上取整并做粗粒度遮挡。新增纯 Java `RenderCacheTest`（5）、`FluidRemainderCacheTest`（5）、`BatchSubmissionTest`（13）、`DistanceLodTest`（5），R31 共 28 用例、全仓预期 121；按用户约束本次未运行构建/测试、未提交 git，Embeddium 专项验证仍待做。
