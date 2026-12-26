# 更新日志

版本号遵循 `0.x.y`：`0.1.0` = M0–M1 完成，`0.2.0` = M2 单格更新内核，`0.3.0` = M3–M4 沉降/视觉，`0.4.0` = M5 溶液，`0.5.0` = M6–M7 固体/熔融，`0.6.0` = M8 接口，`0.7.0` = M9 有机（Chemistry 可独立安装），`0.8.0` = M10–M11 海洋/群系，`0.9.0` = M12–M13 气体/爆炸，`1.0.0` = M14 全联测通过。

## [未发布] R31 渲染管线 · 缓存 BER、帧级批量提交与距离 LOD（2026-12-26，待用户构建验证）

- 修复 `client/FluidCellRenderer` 紫红缺图：`RenderType.entityTranslucent` 改用完整纹理路径 `IGVoxel.BASE_TEXTURE`（`zhifalali_lib:textures/fluid/ig_voxel.png`）；`IGVoxel.BASE_TEXTURE_ID`（`zhifalali_lib:fluid/ig_voxel`，无 `textures/` 与 `.png`）只用于 `IClientFluidTypeExtensions` 的图集 sprite 名。
- 新增 `render/FluidMeshCache`（按量纲+液位缓存 `FluidColumn.mesh`）、`render/InterfaceBandCache`（按高度+自由侧面掩码缓存 `InterfaceBand.band`）、`render/MeshCache<K>`（LRU，默认 4096 条 + 1,000,000 quad 总预算，`hits/misses/evictions/builds` 计数）。
- 重写 `client/FluidCellRenderer`：量纲/缓存实例只在配置变化时重建；每次 BE 渲染只取一次 `PoseStack.Pose` 与一次 `buffer.getBuffer(FLUID_TYPE)`；热路径不再构造 `FluidCell`、`Map.of` 或 `int[][]`；侧面/顶面按不透明邻格或同溶剂邻格液位剔除被完全遮住的面；界面带改走 `InterfaceBand.interfaceBand(double belowConcentration, double aboveConcentration, ...)` 新重载，直接使用 BE 浓度判定严格 `> 0.01` 阈值。
- 新增 `RenderCacheTest`（5 个纯 Java 用例）：60 次重复取网格只构建一次、界面带按 height/mask 缓存与掩码规范化、`MeshCache` LRU/quad 预算/非法参数、0.01 严格阈值、R31 流体大面 quad 上限（`1 + 4·bandCount`）。
- 实机反馈修正（用户 m02117）：液体不再不透明——`FluidCellRenderer` 在顶点色中对 `FluidAppearance.tint(...)` 套用半透明 alpha `0x99`（灰度贴图再乘后约 50% 不透明度），`RenderType.entityTranslucent` 正常混合。
- 1 u 可见：新增 `render/FluidRemainderCache`，把不足一整级（<`L² u`）的余量按 1 u = 1×1×1 px 小方块渲染在整级液柱上方；格内按 Chebyshev 距离由中心向外扩展，同材质共面 greedy 合并（任意余量 ≤11 quads，底面隐藏），按 `(level, remainder)` 缓存于 `MeshCache<Long>`；`FluidCellRenderer` 不再在 `level<=0` 时提前返回（1 u 也会画出 5 个 quad 的小方块）。整级主体仍是 `FluidColumn` 大面；顶面剔除改为只隐藏 `y = sideHeight` 的那个面（上方实心/同溶剂有整级流体时），未满格的格内顶面不受影响。
- 新增 `FluidRemainderCacheTest`（5 个纯 Java 用例）：1 u → 5 quads/顶面面积 1/无底面；余量层贴合 `level` 并取该高度明度档；B10/B20 全余量枚举顶面面积 = 占用像素数且 quads ≤11；B60 抽样同样 ≤11；缓存键包含 `level` 与余量并复用。
- 第二阶段：新增 `render/SectionCollector`（帧级收集可见非空格与界面带，按 `pass → sectionKey → level → remainder → freeMask → tint → 原索引` 稳定排序并预分配；`sectionKey` 用三轴坐标位打包，负坐标同样落在正确的 16³ section）；`addFluid/addInterfaceBand` 只登记参数，`clear()` 只归零长度；修复单条目排序时 `order` 未初始化的缺陷。
- 新增 `render/VertexWriter`、`render/VertexSink`、`render/FluidSubmitTarget`、`render/FluidBatchSubmitter` 与 `client/PoseVertexSink`：每格只做一次 `setCellOrigin`，按四角顶点直接写 position/UV/vertex color/packedLight/packedOverlay/normal（无装箱、无流、无 Map 分配）；支持水平遮挡裁边、顶面隐藏、整级流体与余量/界面带的 pass 分流。`FluidBatchSubmitter.submit` 每帧对同一 `RenderType` 只 `acquire`/`release` 一次，并在 `finally` 中 `collector.clear()` 与 `target.release()`。
- 新增 `client/FluidRenderBatch` 与 `client/ClientRenderEvents`：BER 只把可见格压入 `FluidRenderBatch.COLLECTOR`；客户端 `RenderLevelStageEvent` 的 `AFTER_SKY` 开始帧、`AFTER_TRIPWIRE_BLOCKS` 用一次 `endBatch` 提交半透明流体，`ClientTickEvent` 末帧守卫重置卡住的帧状态。收集/提交抛异常时 `disable` 并永久降级为缓存版 BER 立即写入（`renderImmediate`，共用同一份几何缓存与 `VertexWriter`）；同一帧只接受一个 `BufferSource`。
- 热路径继续去分配：`FluidRemainderCache` 增加 4096 槽原始 `long` 键直映快表（键 `(level << 32) | remainder`，未命中才回落 LRU 并回填）；`FluidAppearance.tint` 内联 HSB 转换并移除每格 `double[]` 分配；`FluidRenderBatch.fillState` 直接读取 BE 字段与缓存几何，不再构造 `FluidCell`/`Map.of`。
- 新增 `BatchSubmissionTest`（初版 7 个纯 Java 用例，LOD 重写后共 13 个）：整格 9 quads/36 顶点与顶点属性、首顶点侧面明度/UV/法线、顶面隐藏/侧面遮挡/余量/界面带、收集器排序与 group 数、section 边界（含负坐标）、256 格静止湖 60 帧不重建且每帧分配 ≤2 KB、1000 可见格 120 帧提交中位数 <1 ms。连同 `RenderCacheTest`（5）与 `FluidRemainderCacheTest`（5），第二阶段初版 R31 共新增 17 个用例。
- 按用户约束（m01685），本次**未运行** Gradle 构建/测试、**未提交** git；JDK 25 工具链、R31 新增用例（终版 28 个）与实机表现均待用户本机验证。Embeddium 专项验证仍待做。
- 距离 LOD（v2.8，用户 m02663 显示单位表；替代 v2.7 的 `5+S` 段/TIER 方案）：新增纯 Java `render/DistanceLod`，按相机到格中心欧氏距离（方块，含上界）分 8 档，每档给出一个显示单位在 x / y / z 轴上的边长（u）：前四档 ≤5 格 `(1,1,1)`、≤10 `(2,2,2)`、≤15 `(5,5,5)`、≤25 `(10,5,10)` 为固定 u 值，不乘 S；后四档 ≤35 `(10s,10s,10s)`、≤45 `(20s,10s,20s)`、≤60 `(20s,20s,20s)`、≤80 `(40s,40s,40s)` 按 `s=unitScale` 缩放，超过 80 格钳在最粗档。`band(double distanceSq)` 返回 0..7；`unitX/Y/Z(scale,band)` 前四档返回固定 u 值、后四档返回表中倍数 × `S`；`groupX/Y/Z` 仅在某轴显示单位大于格边长 `L=B·S` 时按该轴 1/2/4 格合并（`ceil(unit/L)`，例如默认 B=20,S=1 仅 80 格档合并 2×2×2，B=10,S=1 在 (20,10,20) 档合并 x/z 两轴）；`quantizedHeight(occupiedHeightPx,unitY)` 对非空流体把高度向上取整到显示单位的整数倍（“一单位不足显示一单位”，0 仍为 0）。`Config` 只保留 `render.lodEnabled`（默认 true），删除 `lodSegmentDistance`。
- 距离 LOD 接入：`SectionCollector` 增加 `groupXs/groupYs/groupZs` 与 `groupKey`（`lod→groupKey` 排序，`addFluidLod` 接收三轴组数），`FluidGeometryCache` 增加 `box(w,h,d)` 缓存；`FluidBatchSubmitter` 对连续同档、同三轴组数、同 `groupKey` 的粗粒度条目合并为覆盖整个显示单位的去重方盒（`box(groupX·L, groupY·L, groupZ·L)`，取首条 tint/光照/overlay/hideTop、忽略逐格遮挡，整组不完整也绘制完整单位），未合并的粗粒度单格画 `box(L, DistanceLod.quantizedHeight(occupied, unitY), L)`；精细档（≤5 格）保持整级液柱 + 1 u 余量 + 界面带。`FluidRenderBatch.applyLod` 用同一显示单位向上取整占用高度并做粗粒度邻格遮挡（同溶剂邻格按相同 `unitY` 向上取整后比较）。新增 `DistanceLodTest`（5 用例）并用 6 个新用例替换 `BatchSubmissionTest` 的 4 个旧 LOD 用例（7→13），R31 共 28 个用例、全仓 121 个；仍未由本会话运行构建/测试或提交 git。

## [0.3.0] M3–M4 · 纯液体沉降、引擎契约与视觉（R17 / R1 / R5 / R15）— 2026-12-19

> 范围：M3 交付 R17 纯液体多密度逐对沉降纯 Java 计划器（0.2.0 时已随仓库提交，按 §1 版本策略并入 0.3.0）；M4 交付 R1 脏格链与离散量纲、R5 逐格 tint/发光/界面带、R15 液柱与 greedy 网格，以及 `zhifalali_lib` 的 Forge 方块/方块实体/BER/命令/无人值守自检接线。
>
> **v1.56 基边长参数化（2026-12-19）**：量纲改由 `B=unitBaseSide`（10 的倍数，配置 10–60，默认 **20**）与 `S=unitScale`（默认 1）共同派生，令 `L=B·S` px、`V=L³=(B·S)³ u`：容量 V、1 mB=V/1000、级数 L、每级 L² u、结算阈值 V/50、热学量按参考体积 216,000 u 反比。**默认 B=20,S=1**：20×20×20 px、8,000 u/格、8 u/mB、20 级、400 u/级、阈值 160 u、水 125 g/u、汽化 282.42 kJ/u、比热 523.8 J/(u·K)、熔化 41.85 kJ/u；`B=10,S=1`：10 px/1,000 u/1 u/10 级/100 u；`B=10,S=2`：数值同 B=20,S=1 但 `(B,S)` 身份不同（`equals` 与 NBT `base_side` 校验拒绝混载）；`B=60,S=1` 为正文旧值参考口径（216,000 u/216 u/60 级/3,600 u/级/4,320 u/4.63 g/10.46 kJ/u/19.4 J/(u·K)）。

### M3 新增（R17，历史记录）

- `sim/LiquidComposition`：不可变有序的 `组分 id → u` 非负整数账；忽略零量、精确总量求和、拒绝空/非法 id、负量/null。

- `sim/LiquidSettler`：R17 纯液体竖直沉降计划器。`plan(顶→底列, 密度表[, gravityScale])` 返回不可变 `Round(cells, exchanges, exchangedUnits)`，`changed()` 仅在存在交换时为真。纯液体阶段每组分独立作中轴；密度域 `D` 取整列实际出现密度的去重集合；逐边界读取轮首快照，对每个重/轻配对分别用十进制精确算术计算两侧份额并 `HALF_UP` **逐项先取整**，再取 `Δ=min(两侧份额)`、仅 `Δ>0` 记交换并逐项累加至两侧格净变化（等量交换、重侧失重得轻、轻侧得重失轻）；两侧同拍结算、不改入参；不做平均密度提前停止，不追加持有量 clamp，不用未出现的密度或旧原型的 guard；只有本轮所有配对 Δ 全 0 才零更新。若逐项按格叠加导致负余额则抛 `IllegalStateException` 拒绝出账，溢出以精确算术拒绝。

- `Config.GRAVITY_SCALE`（COMMON `engine.gravityScale`）：默认 `1.0`，范围 `[-1,1]`；`k_g<0` 重侧反向向上浮起，`k_g=0` 关闭，分数按 `|k_g|` 线性放慢。计划器三参重载可显式传值。

- `LiquidSettlerTest`（17）：四格 R1/R2 与逐项手算、逐项取整先于求和、整列密度域与去重、half-up、无平均密度停、40 轮残差/守恒、空/等密度、gravityScale 0/负/分数、真实密度水/重水/乙醇、3×3×3 单脉冲、组成不可变/非法输入/配置默认。

### M3 验收与修复

- 四格（单格 100 u，密度降序列 d4,d3,d2,d1，行顶→底）R1 = `[83,17,0,0]/[17,58,25,0]/[0,25,58,17]/[0,0,17,83]`；R2 = `[56,27,17,0]/[26,30,26,18]/[18,26,30,26]/[0,17,27,56]`。**任务书 v1.51 订正 R17/R2 中 d3/d2 的旧错位笔误**（与 v1.15 修订及逐项公式一致）。
- 40 轮：第 20 轮为 `[0,0,2,98]/[0,1,97,2]/[2,97,1,0]/[98,2,0,0]` 且仍交换，第 21 轮首次全零、持续稳定到第 40 轮（残差 2 u 重侧/2%，按自由扩散接受）；每轮每格总量 100 u、各组分全列总量 100 u、组成非负；保留 R3–R4 翻越。
- 3×3×3 单脉冲（R19 初态：27 格满格 216,000 u，纯 d1 中仅顶层中心为纯 d4；每拍 9 条竖直列同拍计划，无水平）：中心列 `D={1,4}`，第 1/2 拍各一次 216,000 u 全量交换逐层下降，第 3 拍起零更新；总计 2 个有变化轮、2 笔交换，逐拍每格 216,000 u 守恒，最终纯 d4 在底层中心、其余 8 列不变。R19 的“22 拍/202 次交换”属早期原型数据，不作为定稿 R17 的断言；R19 α=0.2 水平扩散仍为候选，未实现。

### M4 新增（R1 / R5 / R15 + Forge 接线）

- `world/FluidWorld`：把 `UpdateEngine` 包成世界层。写入（`newCell/setLiquid/addLiquid/...`）后自动由脏格链维护水平活跃集；`tick(gameTick)` 顺序为 `activateDirty()` → 每 10 tick 调 `levelStep()`（4 连通、同溶剂、非固态屏障水体用 `SurfaceLeveler.plan` 每格 ≤1 级多轮齐平，齐平放在偶数拍 `engine.tick` 的 dispatch 之前，保证收件箱无在途、不会把在途量当缺失反复振荡）→ `engine.tick(gameTick)` → 再次收脏；零计划后活跃集移除，稳态空转。
- 注入/抽取：`inject(pos, solvent, delta)` 从目标格起按 DOWN/NORTH/SOUTH/WEST/EAST/UP 逐格填满空闲，剩余量继续 BFS 向下游级联（可新建同溶剂格），返回已注入量；`extract(pos, maxUnits)` 按比例取溶质、溶剂吸收取整余数；两者都经 `UpdateEngine.setLiquid` 记账并触发脏格链。
- 区块契约：`ChunkKey`（16×16）、`SolidView`、`snapshotChunk/unloadChunk/loadChunk`——`snapshotChunk` 导出该区块格快照（`SimulationNbtCodec` 格式 1 + `cx/cz`）；`unloadChunk` 先快照再从引擎移除并清活跃集；`loadChunk` 校验 key/量纲、只恢复尚不存在的格、只把区块边界格（localX/localZ ∈ {0,15}）重新标脏并入活跃集（“重载只重算边界”），重复加载返回 0。**注**：这是纯 Java NBT 契约，尚未挂到 Forge `LevelChunk` capability 或 `ChunkDataEvent`（见边界）。
- `render/FluidAppearance`：浓度 `c=Σsolutes/amount`、温度 `T`；`tint(base,c,T)` 以 HSB 提亮 + 降饱和表示变浅，再按温度向发光色混合；发光色 800K 暗红 `0xFF8B1A0A` → 1500K 橙白 `0xFFFFD8A8` → 2000K 亮黄 `0xFFFFFF66`；`lightLevel(T)`：<800K 为 0，800–1500K 线性 4→9，1500–2000K 线性 9→15，≥2000K 为 15。
- `render/IGVoxel`：几何 `L×L×L` px（L=B·S；默认 B=20,S=1 为 20×20×20，参考 B=60,S=1 为 60×60×60；1 级 = 1 px = `L² u`，高度 L 级，R15/§17）；每 10px 一档 ±3% 明度阶梯（底 1.03/0.97 交替，`bandCount=ceil(L/10)`：默认 2、参考 6），由网格 quad 顶点色 `bandColor` 实现；贴图为单张 30×30 灰度基础图 `ig_voxel.png`（R5/§1），无渐变、由 tint 着色。
- `render/GreedyMesher`：只输出暴露面（相邻为空或材质不同的面），同材质共面按最大矩形 greedy 合并，`hiddenBoundaryMask` 可按面位隐藏外边界（如下游底面）；整块 60³ 仅 6 quads，带空腔壳体 12 quads，多分体/异材质界面正确，复杂 2×2×2 分体 48 quads（≤600/格）。
- `render/FluidColumn`：液位 1..L 级离散柱网格：侧面按每 10px 一档材质分成矩形 quad + 顶面 1 个 quad，一般 quads=`4·ceil(level/10)+1`；参考 B=60,S=1 下 level 0/1/30/60 = 0/5/13/25 quads，默认 B=20,S=1 下 0/1/10/20 = 0/5/5/9 quads；`heightPx(units)=level(units)`，`meshForAmount` 直接按 `u` 取网格，不做任何平滑插值。
- `render/InterfaceBand`：仅当 `|c_below − c_above| > 0.01`（严格大于；NaN 不画）时画界面窄带；厚度 `min(2, level)` px，只保留 `freeSideMask` 指定的自由侧面（不画顶面、不画满格）；上方为空/空液位/浓度差 ≤0.01 返回 `null`。
- `render/ModelCache`：LRU（accessOrder `LinkedHashMap`），按 `(variantId, V hash)` 键缓存网格；容量 ≤0 抛 `IllegalArgumentException`。
- Forge 接线（`zhifalali_lib`）：
  - `ModFluids`：DeferredRegister 注册 FluidType/Fluid/Block/BlockEntityType；`zhifalali_lib:test_fluid`（`ForgeFlowingFluid.Source/Flowing`，slopeFindDistance 4、levelDecreasePerBlock 1、tickRate 5）与 `zhifalali_lib:fluid_cell`（`FluidCellBlock`，无碰撞无遮挡、`RenderShape.INVISIBLE`）。
  - `TintedFluidType extends FluidType`：`getLightLevel(FluidState, getter, pos)` / `getTemperature(...)` / `initializeClient(Consumer<IClientFluidTypeExtensions>)` 按格内 `FluidCellBlockEntity` 的浓度与温度返回值；客户端扩展提供按位置 `getTintColor` 与 `ig_voxel` 灰度基础贴图（无 BE 时回退水/0/300K）。
  - `block/FluidCellBlock`、`FluidCellBlockEntity`：BE 字段 `amountU`、`concentration`、`temperatureK`、`solventId`（默认 water/0/300K），NBT 键 `amount_u/concentration/temperature_k/solvent`，`getUpdateTag/handleUpdateTag/getUpdatePacket` 同步客户端，`getLightEmission` 按温度经 `FluidAppearance.lightLevel`。
  - `client/FluidCellRenderer`（BER）：读取 BE 的 `amountU/concentration/temperatureK`，`FluidColumn.mesh` 输出顶/侧面 quad，逐格 tint、侧面按材质档 `IGVoxel.bandColor` 着色；正上方同溶剂格浓度差 > 0.01 时叠加 `InterfaceBand` 窄带（`freeSideMask` 由水平四邻是否实心渲染判定）；`RenderType.entityTranslucent`，通过 `ClientEvents` 在 `EntityRenderersEvent.RegisterRenderers` 注册（Embeddium 兼容后备路线，未做 BakedModel 区块重烘）。
  - `M4Commands`：`/zhifalali m4 cell <x> <y> <z> <amount> [c] [T]` 在服务端放置 `fluid_cell` 并配置 BE；`/zhifalali m4 selftest` 运行 M4 自检；环境变量 `ZHIFALALI_SELFTEST` 含 `m4` 时 `ServerStartedEvent` 自动自检并 `server.halt(false)`，便于无人值守验证。
- `M4SelfTest`（日志前缀 `[zhifalali][M4]`）：对 B=10 与 B=20 各跑一组 R1 级数/脏格链（由量纲派生；默认 B=20：8,000 u→20 级、4,000 u→10 级、400 u 降 1 级；中心注水后仅中心与 6 邻进入脏/活跃集并收敛清空）、R2 16×16 湖 20 tick 级差与总量守恒、R15 流体柱/网格（整块/空腔/异材质分体/2×2×2 分体≤600 quads）、R5 tint/发光/界面带阈值；并跑默认量纲 1000 活跃格性能、Forge BE NBT 往返与 `test_fluid` 注册检查。
- 贴图：`assets/zhifalali_lib/textures/fluid/ig_voxel.png`（30×30 灰度基础贴图，744 B，满足 R5 基础贴图 30×30 与 §1 贴图 ≤32×32）；明暗档 ±3% 在网格 quad 顶点色里按档实现（`IGVoxel.bandColor`），贴图无渐变。
- 测试与构建（v1.56 参数化后重测）：**93 tests / 0 failures / 0 errors / 0 skipped**（M1 13、M2 36、M3 18、M4 26；新增 `UnitScale.of(10,2)` 等五量纲矩阵、`base_side` NBT 往返与跨身份拒绝、B=10/20 两基 R2 湖验收）；离线 `clean build --offline --max-workers=2` BUILD SUCCESSFUL，42 tasks，6m 31s；jar lib 226,394 B / fluid 2,847 B / solid 2,854 B / chem 2,846 B / compat 2,867 B。无头自检 PASS（12 checks，3201 ms；perf 0.846 ms/tick（墙钟 2.820 ms/tick，12×20 ticks），total=4,000,000；R1 B=10 1000→10 / B=20 8000→20；R2 gap 0u；R15 eightPart=48；R5 diff=8 light 4/9/15 bandQuads=4）。

### M4 验收与口径

- 性能口径：共享低配机上墙钟被无关负载放大，故 perf 测试改用线程 CPU 时间（`ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime()`，不可用回退 nanoTime），由 `world/FluidWorldBench` 统一执行：6 个 40×25（偶空奇满、1000 活跃格）世界 × 20 tick 预热，再 12 个新世界 × 20 tick 测量求平均；v1.56 参数化后无头自检实测 `avg=0.846 ms/tick`（墙钟 2.820 ms/tick，12×20 ticks），`total=4,000,000`（1000×8,000/2，默认 B=20,S=1）与期望一致，`activeCellsAfter=0`（活跃集收敛清空）；参数化前 B=60 参考记录为 `avg=0.781 ms/tick`（墙钟 4.949 ms/tick）、`total=108,000,000`。语义与算法未变、测试未跳过。
- R1 级数口径：任务书 R1 验收原文“两格 16,200/37,800 u 相邻→级差 24px”与 §17/`UnitScale` 冲突，且这两个数值只在 B=60,S=1 参考口径下不超容量；按 §17 公式 `level(u)=floor(u / (L²))`，B=60,S=1 时 `level(16,200)=4`、`level(37,800)=10`，差 6 级 = 6 px；默认 B=20,S=1 下用派生数值验收（8,000→20、4,000→10、400 降 1 级），自检日志注明旧 B=60 示例被 §17 公式取代。
- R15 尺寸口径：R15 正文残留旧“顶面 30×30、侧面 30×60”与旧的 60×60×60 单一口径；v1.56 起几何为 `L=B·S` 的 `L×L×L` px 立方格（默认 B=20,S=1 为 20×20×20 px；参考 B=60,S=1 为 60×60×60 px；横向 L px、高 L px、L 级、1 级 = 1 px），贴图取单张 30×30 灰度基础图 `ig_voxel.png`（R5 基础贴图 30×30、§1 ≤32×32），每 10px 一档 ±3% 明度由顶点色 `bandColor` 实现（`bandCount=ceil(L/10)`：默认 2、参考 6）；一格容量由 UnitScale 决定（默认 8,000 u，参考 216,000 u），碰撞/占位仍为 1 格。

### 构建与文档（0.3.0）

- 离线 `.gradlew.bat clean build --console=plain --offline --max-workers=2`：**BUILD SUCCESSFUL**，42 actionable tasks: 42 executed（全部执行），耗时 **6m 31s**（2026-12-19，v1.56 参数化后重测；参数化前旧记录为 34m 14s）。
- 五个 0.3.0 jar：`zhifalali_lib-0.3.0.jar` **226,394 B**、`zhifalali_fluid-0.3.0.jar` 2,847 B、`zhifalali_solid-0.3.0.jar` 2,854 B、`zhifalali_chem-0.3.0.jar` 2,846 B、`zhifalali_compat-0.3.0.jar` 2,867 B，均 < 600 KB；lib jar 资源含 `ig_voxel.png` 744 B。
- 测试：**93 tests / 0 failures / 0 errors / 0 skipped**（M1 13 + M2 36 + M3 18 + M4 26）。
- M4 无头自检（`:lib:runServer` + `ZHIFALALI_SELFTEST=m4`）：平世界 `selftest_flat` 无人值守通过（**12 checks / 0 failures / 3201 ms**，exit 0，`server.halt(false)` 自动退出）：`R1 levels [B=10]: full=1000u->10 cap/2=500u->5 oneLevel=100u->1 drop=1`、`R2 lake 16x16 [B=10]: level gap 0u (limit 100u), total 128000`、`R15 mesher [B=10]: side=10 levels=10 cube=6 shell3x3=12 multiPart=12 eightPart=48`、`R5 tint [B=10]: c=0.05 0xFF3665D2 c=0.10 0xFF3E6BD4 maxChannelDiff=8 light=4/9/15 bandQuads=4 bandForTop=0`；B=20 对应 8000→20、4000→10、400 降 1 级、gap 0u (limit 400u)、total 1024000、side=20 levels=20、bandForTop=1；`perf: 1000 active cells (0 after), avg 0.846 ms/tick over 12x20 ticks (wall 2.820 ms/tick, cpuTimed=true, limit 2.0 ms), total 4000000`；`forge roundtrip: block=zhifalali_lib:fluid_cell fluidType=zhifalali_lib:test_fluid amount=4000 c=0.05 T=900.0 light=5`；`selftest PASS (12 checks, 0 failures, 3201 ms)`。
- 更新了 `docs/simulation-kernel.md`（M4 世界层/渲染/Forge 接线与测试）、`README.md`、`docs/modules.md` 与任务书 §9。

### 明确边界（0.3.0）

- 渲染走 **BER 路线**（同一份 `GreedyMesher/FluidColumn` 网格代码的兜底提交）：尚未实现 BakedModel/区块重烘动态模型与 `Embeddium` 专项测试；R0 不规则格腔室的完整自由面投影与多分体世界方块尚未接入，`FluidCellRenderer` 目前只按整格柱 + 上邻界面窄带渲染。
- 区块持久化目前是纯 Java `FluidWorld.snapshotChunk/unloadChunk/loadChunk` NBT 契约，**未挂接** Forge `LevelChunk` capability / `ChunkDataEvent` / `AttachCapabilitiesEvent`；`zhifalali:cells` 等 Forge 层存档接线留待后续。
- `LiquidSettler`（R17）仍是独立纯 Java 计划器，未接入 `UpdateEngine` 的两拍发送/收件箱或 `FluidWorld` 竖直列调度；`FluidCellBlockEntity` 目前只承载单格 `amountU/concentration/temperatureK/solvent` 渲染与展示状态，世界模拟主体在 `FluidWorld` 纯 Java 层。
- `TintedFluidType` 的逐位置 tint/贴图依赖所查位置存在 `FluidCellBlockEntity`；普通流体格回退默认水色（R5 逐格 tint 已为方块实体路线就绪，尚未接管原版/Forge 全局流体渲染）。

## [0.2.0] M2 · 单格更新内核 — 2026-12-17

### 新增

- `core/UnitScale`：按任务书 §17（v1.56）配置化量纲——`B=unitBaseSide`（配置 10–60，默认 20，10 的倍数）与 `S=unitScale`（默认 1）派生 `L=B·S`、`V=L³=(B·S)³ u`、1 mB `V/1000 u`、级数 L、每级 `L² u`、结算阈值 `V/50 u`，单位质量/汽化热/比热/熔化热按参考体积 216,000 u 反比；COMMON `engine.unitBaseSide` 默认 20、`engine.unitScale` 默认 1，`L>=240` 时启动日志告警。`Units` 保留默认量纲（B=20,S=1）的静态兼容入口，`Cell` 改走 `UnitScale`。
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
