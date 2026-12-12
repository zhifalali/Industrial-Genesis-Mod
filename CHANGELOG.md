# 更新日志

版本号遵循 `0.x.y`：`0.1.0` = M0–M2 完成，`0.2.0` = M3 熔融，`0.3.0` = M5 海洋，`0.4.0` = M6 群系，`0.5.0` = M7 气体，`0.6.0` = M8 爆炸，`1.0.0` = M4+M9–M10 联测通过。

## [0.1.0] - 未发布

### 新增

- Forge 1.20.1-47.4.16 工程骨架（ForgeGradle 6.0、Gradle 8.8、Java 17 toolchain）
- `zhifalali_lib` 模组入口与 COMMON 配置（`cMax`、`decayHalfLife`、`tickBudget`、`embeddiumCompat`、`gasDiffusion`、`explosionScale`、`griefing`）
- `mods.toml` 声明 gtceu / create / ae2 软依赖（`mandatory=false`，缺失即降级）
- 资源命名空间 `zhifalali`，中英语言文件

### 未实现

- 流体引擎本体（R1/R2 水位、R17/R18 分层与更新协议）——M1/M2 里程碑
- 数据驱动的元素/物质/相态表（R12）
