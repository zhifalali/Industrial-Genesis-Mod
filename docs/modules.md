# 内容模块（zhifalali_*）

`zhifalali_lib` 之外的内容模块，按任务书 §1 的模块划分（5 jar + 1 数据包）：

| 工程 | mod id | 显示名 | 负责内容 | 依赖 |
|---|---|---|---|---|
| `lib/` | `zhifalali_lib` | zhifalali's Lib | 引擎 / 数据契约 / 命名 / 动态注册（R0、R2、R5、R12、R17、R18；M2 内核与 M3 R17 计划器已落地） | 无 |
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
```

产物：

```
lib/build/libs/zhifalali_lib-0.2.0.jar
fluid/build/libs/zhifalali_fluid-0.2.0.jar
solid/build/libs/zhifalali_solid-0.2.0.jar
chem/build/libs/zhifalali_chem-0.2.0.jar
compat/build/libs/zhifalali_compat-0.2.0.jar
```

注意：

- 4 个内容工程各自会跑一遍 ForgeGradle setup，**首次全量构建约 5 分钟**；MCP 产物缓存在 `GRADLE_USER_HOME`，之后再构建会快很多。
- 8 GB 内存的机器建议 `--max-workers=1`，`org.gradle.jvmargs` 保持 `-Xmx1800m`。

## 模块骨架

```
<module>/
├ build.gradle                                    # implementation project(':lib')
├ src/main/java/io/github/zhifalali/<module>/<Entry>.java   # @Mod 入口（空壳）
├ src/main/resources/META-INF/mods.toml           # 展开 ${mod_version}，依赖 zhifalali_lib
└ src/main/resources/assets/<mod_id>/lang/{en_us,zh_cn}.json
```

实现阶段按里程碑往各模块里填代码（v1.25 重排后）：M1 物质/三态/R0 记账、M2 单格内核、M3 沉降、M4 视觉在 `lib`；M5 溶液、M7 熔融、M10–M13 海洋/群系/气体/爆炸在 `fluid`；M6 固体在 `solid`；M9 有机在 `chem`；M8 接口在 `compat`；M14 跨模块。M7 的简单化学（盐水蒸发/锈蚀/燃烧）放 `fluid`。

截至 **2026-12-18**，`lib` 已包含配置化量纲、M1 数据层、纯 Java 的 M2 更新内核，以及 M3 的 R17 纯液体逐对沉降计划器（`LiquidComposition` / `LiquidSettler` 与 `engine.gravityScale` 配置，位于 `io.github.zhifalali.lib.sim`）；M2/M3 的边界、算法与验收见 [simulation-kernel.md](simulation-kernel.md)。M3 已通过离线单测与全量构建，发包/世界接线仍未实现。按任务书 §1 的版本策略，M3–M4 合并升 0.3.0，因此工程与文档当前版本仍为 0.2.0。其余四个内容模块仍只有独立的 `@Mod` 空壳和构建配置，等各自里程碑填充。
