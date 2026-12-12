# 内容模块骨架（zhifalali_*）

本目录存放 `zhifalali_lib` 之外的内容模块。按任务书 §1 的模块划分（5 jar + 1 数据包）预置骨架：

| 目录 | mod id | 显示名 | 负责人 | 依赖 |
|---|---|---|---|---|
| `fluid/` | `zhifalali_fluid` | zhifalali's Fluid | 流体内容（R8/R9/R10/R14/R16） | 仅 `zhifalali_lib` |
| `solid/` | `zhifalali_solid` | zhifalali's Solid | 固体两态、铸模、沉降（R16） | 仅 `zhifalali_lib` |
| `chem/` | `zhifalali_chem` | zhifalali's Chemistry | 有机拼积木、反应模板（R13） | 仅 `zhifalali_lib` |
| `compat/` | `zhifalali_compat` | zhifalali's Integrations | GTCEu / Create / AE2 / Embeddium 软联动 | 各模组 optional |

规则（来自任务书 §1）：

1. **内容模块只依赖 lib，互不依赖**；同一流体允许出现在两个模块，但 id 与数据以 lib 契约为准。
2. `zhifalali_compat` 放最后，全部 `optional`，不装照常运行。
3. 所有 `zhifalali_*` 与 lib 同版本号发布，保证 JSON 契约一致。

## 当前状态

骨架已就位，每个模块含：

```
<module>/
├ src/main/java/io/github/zhifalali/<module>/<Entry>.java   # @Mod 入口，空壳
├ src/main/resources/META-INF/mods.toml                      # 声明依赖 zhifalali_lib
└ src/main/resources/assets/<mod_id>/lang/{en_us,zh_cn}.json
```

**尚未接入 Gradle 构建**：当前根工程只产出 `zhifalali_lib-0.1.0.jar`。

## 接入构建的两种方案

**方案 A（推荐）**：改成 Gradle 多工程。

```
settings.gradle          include 'lib', 'fluid', 'solid', 'chem', 'compat'
build.gradle（根）        subprojects { apply forge 插件；minecraft{} 共用配置 }
lib/build.gradle          archivesName = 'zhifalali_lib'
fluid/build.gradle        archivesName = 'zhifalali_fluid'
                          compileOnly project(':lib') / runtimeOnly project(':lib')
```

代价：`zhifalali_lib/` 现有 `src/` 要移到 `lib/src/`；ForgeGradle 会在每个子工程各跑一遍 setup，构建时间与内存占用约 ×5。

**方案 B（省资源）**：单工程多 sourceSet，用多个 `Jar` 任务分别出包，编译期用 `compileClasspath += sourceSets.lib.output` 关联 lib。代价：每个自定义 jar 需要单独挂 reobf，配置更绕。

建议先用 A，等 M1 内核落地、模块内容真正开始分叉时再迁移。
