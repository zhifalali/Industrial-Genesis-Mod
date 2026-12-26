package io.github.zhifalali.lib.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import io.github.zhifalali.lib.Config;
import io.github.zhifalali.lib.block.FluidCellBlockEntity;
import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.DistanceLod;
import io.github.zhifalali.lib.render.FluidAppearance;
import io.github.zhifalali.lib.render.FluidBatchSubmitter;
import io.github.zhifalali.lib.render.FluidColumn;
import io.github.zhifalali.lib.render.FluidGeometryCache;
import io.github.zhifalali.lib.render.FluidSubmitTarget;
import io.github.zhifalali.lib.render.GreedyMesher;
import io.github.zhifalali.lib.render.IGVoxel;
import io.github.zhifalali.lib.render.InterfaceBand;
import io.github.zhifalali.lib.render.SectionCollector;
import io.github.zhifalali.lib.render.VertexSink;
import io.github.zhifalali.lib.render.VertexWriter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.slf4j.Logger;

/**
 * R31 客户端帧级批处理入口：BER 只把可见非空格压入 {@link SectionCollector}，
 * 帧末在 {@code RenderLevelStageEvent.AFTER_TRIPWIRE_BLOCKS} 对同一个
 * {@link ClientFluidRenderTypes#FLUID} RenderType 只取一次缓冲、一次 {@code endBatch}，
 * 并以复用 {@link VertexWriter} 直接写顶点。
 * <p>热路径持有并复用：收集器数组、可变 {@link BlockPos} 探测坐标、几何缓存、姿态 sink；
 * 不创建 {@code BlockPos}、不装箱、不建 Map、不复制 quad 列表。几何只在缓存未命中时构建，
 * 静止的湖 60 帧内不会再次调用 {@link FluidColumn#mesh}。</p>
 * <p>任何一帧收集/提交抛异常，或提交阶段没有运行（例如被其它渲染器绕过），
 * 自动永久降级到缓存版 BER 立即渲染，不会把异常抛进渲染线程。</p>
 */
final class FluidRenderBatch {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** 整格流体顶点 alpha（0..255）：60% 不透明度。 */
    static final int FLUID_ALPHA = 0x99;

    private static final SectionCollector COLLECTOR = new SectionCollector(1024);
    private static final MinecraftSubmitTarget TARGET = new MinecraftSubmitTarget();
    private static final BlockPos.MutableBlockPos SCRATCH = new BlockPos.MutableBlockPos();
    private static final CellState STATE = new CellState();
    private static final Direction[] HORIZONTAL = {
            Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
    };

    private static FluidGeometryCache geometry;
    private static int cachedBaseSide = Integer.MIN_VALUE;
    private static int cachedScaleValue = Integer.MIN_VALUE;
    private static MultiBufferSource.BufferSource frameBuffer;
    private static boolean enabled = true;
    private static boolean flushedThisFrame = true;
    private static boolean failureLogged;

    private FluidRenderBatch() {
    }

    static boolean isEnabled() {
        return enabled;
    }

    /** 当前配置对应的几何缓存；只有配置中的 baseSide/scale 变化时才重建。 */
    static FluidGeometryCache geometry() {
        int baseSide = Config.UNIT_BASE_SIDE.get();
        int scaleValue = Math.max(1, Config.UNIT_SCALE.get());
        if (geometry == null || cachedBaseSide != baseSide || cachedScaleValue != scaleValue) {
            UnitScale scale = UnitScale.ofBase(baseSide, scaleValue);
            geometry = new FluidGeometryCache(scale);
            cachedBaseSide = baseSide;
            cachedScaleValue = scaleValue;
        }
        return geometry;
    }

    /** 每帧开始时清空收集器并记录本帧尚未提交。 */
    static void beginFrame() {
        if (!enabled) {
            COLLECTOR.clear();
            frameBuffer = null;
            flushedThisFrame = true;
            return;
        }
        if (!flushedThisFrame && COLLECTOR.size() > 0) {
            disable("previous frame was not flushed", null);
        }
        COLLECTOR.clear();
        frameBuffer = null;
        flushedThisFrame = false;
    }

    /** 客户端 tick 末尾的卡死保护：本帧收集了条目却没有跑到提交阶段时自动降级。 */
    static void guardStalledFrame() {
        if (enabled && COLLECTOR.size() > 0 && !flushedThisFrame) {
            disable("render stage flush did not run", null);
        }
    }

    /**
     * BER 入口：压入这一格的流体/界面带条目。
     *
     * @return true 表示已接管（或该格为空无需绘制）；false 表示当前无法批处理，调用方应立即降级渲染
     */
    static boolean collect(FluidCellBlockEntity be, MultiBufferSource buffer,
                           int packedLight, int packedOverlay) {
        if (!enabled) {
            return false;
        }
        if (!(buffer instanceof MultiBufferSource.BufferSource source)) {
            return false;
        }
        if (frameBuffer == null) {
            frameBuffer = source;
        } else if (frameBuffer != source) {
            return false;
        }
        FluidGeometryCache g = geometry();
        if (!fillState(be, g, STATE)) {
            return true;
        }
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        applyLod(be, g, STATE, camera.x, camera.y, camera.z);
        COLLECTOR.addFluidLod(STATE.x, STATE.y, STATE.z, STATE.lod,
                STATE.groupX, STATE.groupY, STATE.groupZ,
                STATE.level, STATE.remainder, STATE.tint, packedLight, packedOverlay,
                STATE.occludeWest, STATE.occludeEast, STATE.occludeNorth, STATE.occludeSouth,
                STATE.hideTop);
        if (STATE.hasBand) {
            COLLECTOR.addInterfaceBand(STATE.x, STATE.y, STATE.z, STATE.level, STATE.freeSideMask,
                    STATE.bandTint, packedLight, packedOverlay);
        }
        return true;
    }

    /**
     * 计算一格的全部渲染参数（不分配对象；结果写入可复用的 {@code out}）。
     * 批处理收集与降级立即渲染共用本方法，保证两条路径的遮挡/ tint / 界面带判定一致。
     *
     * @return false 表示该格为空（不足 1 u），不产生任何几何
     */
    static boolean fillState(FluidCellBlockEntity be, FluidGeometryCache g, CellState out) {
        UnitScale scale = g.scale();
        long clamped = scale.clamp(be.amountU());
        long perLevel = scale.uPerLevel();
        int level = Math.toIntExact(clamped / perLevel);
        long remainder = clamped - (long) level * perLevel;
        out.x = be.getBlockPos().getX();
        out.y = be.getBlockPos().getY();
        out.z = be.getBlockPos().getZ();
        out.level = level;
        out.remainder = remainder;
        out.lod = DistanceLod.BAND_FINE;
        out.groupX = 1;
        out.groupY = 1;
        out.groupZ = 1;
        out.occludeWest = 0;
        out.occludeEast = 0;
        out.occludeNorth = 0;
        out.occludeSouth = 0;
        out.freeSideMask = 0;
        out.hideTop = false;
        out.hasBand = false;
        out.bandTint = 0;
        if (level <= 0 && remainder <= 0) {
            return false;
        }
        out.tint = FluidAppearance.withAlpha(
                FluidAppearance.tint(FluidAppearance.baseColor(be.solventId()),
                        be.concentration(), be.temperatureK()),
                FLUID_ALPHA);
        Level world = be.getLevel();
        if (world == null) {
            return true;
        }
        int x = out.x;
        int y = out.y;
        int z = out.z;
        out.occludeWest = sideOcclusion(world, x - 1, y, z, be, g);
        out.occludeEast = sideOcclusion(world, x + 1, y, z, be, g);
        out.occludeNorth = sideOcclusion(world, x, y, z - 1, be, g);
        out.occludeSouth = sideOcclusion(world, x, y, z + 1, be, g);
        out.freeSideMask = freeSideMask(world, x, y, z);
        SCRATCH.set(x, y + 1, z);
        BlockState aboveState = world.getBlockState(SCRATCH);
        boolean hideTop = aboveState.isSolidRender(world, SCRATCH);
        FluidCellBlockEntity aboveFluid = null;
        if (world.getBlockEntity(SCRATCH) instanceof FluidCellBlockEntity above
                && above.solventId().equals(be.solventId())
                && FluidColumn.heightPx(scale, above.amountU()) > 0) {
            aboveFluid = above;
            hideTop = true;
        }
        out.hideTop = hideTop;
        if (level > 0 && aboveFluid != null
                && InterfaceBand.shouldDraw(be.concentration(), aboveFluid.concentration())) {
            out.hasBand = true;
            out.bandTint = IGVoxel.shade(out.tint, 1.06F);
        }
        return true;
    }

    /**
     * 距离 LOD：band0 沿用 fillState 的精细状态（整级液柱 + 余量 + 界面带）；
     * 粗粒度档按显示单位表（{@link DistanceLod}）把占用高度向上取整为一个显示单位，
     * 单轴显示单位大于格边长时合并相邻格，整组只显示一个完整显示单位盒。
     */
    private static void applyLod(FluidCellBlockEntity be, FluidGeometryCache g, CellState out,
                                 double camX, double camY, double camZ) {
        out.lod = DistanceLod.BAND_FINE;
        out.groupX = 1;
        out.groupY = 1;
        out.groupZ = 1;
        if (!Config.LOD_ENABLED.get()) {
            return;
        }
        double dx = out.x + 0.5D - camX;
        double dy = out.y + 0.5D - camY;
        double dz = out.z + 0.5D - camZ;
        int band = DistanceLod.band(dx * dx + dy * dy + dz * dz);
        if (band == DistanceLod.BAND_FINE) {
            return;
        }
        UnitScale scale = g.scale();
        int gx = DistanceLod.groupX(scale, band);
        int gy = DistanceLod.groupY(scale, band);
        int gz = DistanceLod.groupZ(scale, band);
        int occupied = out.level + (out.remainder > 0L ? 1 : 0);
        out.lod = band;
        out.groupX = gx;
        out.groupY = gy;
        out.groupZ = gz;
        out.remainder = 0L;
        out.hasBand = false;
        out.bandTint = 0;
        int cellSide = g.sideHeight();
        if (gx > 1 || gy > 1 || gz > 1) {
            // 整组只显示一个完整显示单位盒：高度为 gy 格（gy 至少为 1，单轴水平合并时即整格高度）。
            out.level = gy * cellSide;
            out.occludeWest = 0;
            out.occludeEast = 0;
            out.occludeNorth = 0;
            out.occludeSouth = 0;
            out.hideTop = false;
            return;
        }
        int unitY = DistanceLod.unitY(scale, band);
        int qh = DistanceLod.quantizedHeight(occupied, unitY);
        out.level = qh;
        out.occludeWest = 0;
        out.occludeEast = 0;
        out.occludeNorth = 0;
        out.occludeSouth = 0;
        out.hideTop = false;
        Level world = be.getLevel();
        if (world == null) {
            return;
        }
        out.occludeWest = coarseOcclusion(world, out.x - 1, out.y, out.z, be, scale, unitY, qh);
        out.occludeEast = coarseOcclusion(world, out.x + 1, out.y, out.z, be, scale, unitY, qh);
        out.occludeNorth = coarseOcclusion(world, out.x, out.y, out.z - 1, be, scale, unitY, qh);
        out.occludeSouth = coarseOcclusion(world, out.x, out.y, out.z + 1, be, scale, unitY, qh);
        SCRATCH.set(out.x, out.y + 1, out.z);
        boolean covered = world.getBlockState(SCRATCH).isSolidRender(world, SCRATCH);
        if (!covered && world.getBlockEntity(SCRATCH) instanceof FluidCellBlockEntity above
                && above.solventId().equals(be.solventId()) && above.amountU() > 0L) {
            covered = true;
        }
        out.hideTop = qh >= cellSide && covered;
    }

    /** 粗粒度单格盒的整面遮挡：邻格实心或同溶剂量化高度不低于本格高度时返回本格高度。 */
    private static int coarseOcclusion(Level world, int x, int y, int z,
                                      FluidCellBlockEntity self, UnitScale scale,
                                      int unitY, int selfHeight) {
        SCRATCH.set(x, y, z);
        if (world.getBlockState(SCRATCH).isSolidRender(world, SCRATCH)) {
            return selfHeight;
        }
        if (world.getBlockEntity(SCRATCH) instanceof FluidCellBlockEntity other
                && other.solventId().equals(self.solventId())) {
            long clamped = scale.clamp(other.amountU());
            long perLevel = scale.uPerLevel();
            long level = clamped / perLevel;
            int occupied = (int) Math.min(Integer.MAX_VALUE, level + (clamped % perLevel != 0L ? 1 : 0));
            int qh = DistanceLod.quantizedHeight(occupied, unitY);
            return qh >= selfHeight ? selfHeight : 0;
        }
        return 0;
    }

    /** 帧末批量提交：同一 RenderType 一次 getBuffer + 一次 endBatch。 */
    static void flush(RenderLevelStageEvent event) {
        if (!enabled) {
            COLLECTOR.clear();
            frameBuffer = null;
            flushedThisFrame = true;
            return;
        }
        int size = COLLECTOR.size();
        if (size == 0) {
            COLLECTOR.clear();
            frameBuffer = null;
            flushedThisFrame = true;
            return;
        }
        MultiBufferSource.BufferSource source = frameBuffer;
        if (source == null) {
            disable("no buffer source captured", null);
            COLLECTOR.clear();
            frameBuffer = null;
            flushedThisFrame = true;
            return;
        }
        try {
            FluidGeometryCache g = geometry();
            PoseStack.Pose pose = event.getPoseStack().last();
            var camera = event.getCamera().getPosition();
            TARGET.prepare(source, pose);
            FluidBatchSubmitter.submit(g, COLLECTOR, TARGET, camera.x, camera.y, camera.z);
            flushedThisFrame = true;
        } catch (Throwable t) {
            disable("flush failed", t);
        } finally {
            TARGET.clear();
            COLLECTOR.clear();
            frameBuffer = null;
            flushedThisFrame = true;
        }
    }

    /** 降级路径的立即渲染：复用同一几何缓存与 VertexWriter，在 BER 自己的 PoseStack 局部坐标写入。 */
    static void renderImmediate(FluidCellBlockEntity be, PoseStack poseStack, MultiBufferSource buffer,
                                PoseVertexSink sink, CellState state,
                                int packedLight, int packedOverlay) {
        FluidGeometryCache g = geometry();
        if (!fillState(be, g, state)) {
            return;
        }
        VertexConsumer vc = buffer.getBuffer(ClientFluidRenderTypes.FLUID);
        sink.begin(vc, poseStack.last());
        sink.setCellOrigin(0.0F, 0.0F, 0.0F, g.pixelSize());
        int topWidth = g.topWidth();
        int sideHeight = g.sideHeight();
        VertexWriter.writeQuads(sink, g.column(state.level), state.tint, packedLight, packedOverlay,
                topWidth, sideHeight,
                state.occludeWest, state.occludeEast, state.occludeNorth, state.occludeSouth,
                state.hideTop);
        if (state.remainder > 0) {
            VertexWriter.writeQuads(sink, g.remainder(state.level, state.remainder),
                    state.tint, packedLight, packedOverlay, topWidth, sideHeight,
                    state.occludeWest, state.occludeEast, state.occludeNorth, state.occludeSouth,
                    state.hideTop);
        }
        if (state.hasBand) {
            VertexWriter.writeQuads(sink, g.band(state.level, state.freeSideMask),
                    state.bandTint, packedLight, packedOverlay, topWidth, sideHeight,
                    0, 0, 0, 0, false);
        }
    }

    /** 客户端适配器：acquire 只取一次缓冲并绑定姿态，release 只提交一次同一 RenderType。 */
    private static final class MinecraftSubmitTarget implements FluidSubmitTarget {
        private final PoseVertexSink sink = new PoseVertexSink();
        private MultiBufferSource.BufferSource source;
        private PoseStack.Pose pose;

        void prepare(MultiBufferSource.BufferSource source, PoseStack.Pose pose) {
            this.source = source;
            this.pose = pose;
        }

        void clear() {
            this.source = null;
            this.pose = null;
        }

        @Override
        public VertexSink acquire() {
            VertexConsumer vc = source.getBuffer(ClientFluidRenderTypes.FLUID);
            sink.begin(vc, pose);
            return sink;
        }

        @Override
        public void release() {
            source.endBatch(ClientFluidRenderTypes.FLUID);
        }
    }

    /** 邻格为不透明方块时整面被遮；邻格为同溶剂流体时只遮住其整级液位以下的部分。 */
    private static int sideOcclusion(Level world, int x, int y, int z,
                                     FluidCellBlockEntity self, FluidGeometryCache g) {
        SCRATCH.set(x, y, z);
        if (world.getBlockState(SCRATCH).isSolidRender(world, SCRATCH)) {
            return g.side();
        }
        if (world.getBlockEntity(SCRATCH) instanceof FluidCellBlockEntity other
                && other.solventId().equals(self.solventId())) {
            return FluidColumn.heightPx(g.scale(), other.amountU());
        }
        return 0;
    }

    /** 水平四向中不透明的邻格对应的自由侧面位图（用于界面带只画自由面）。 */
    private static int freeSideMask(Level world, int x, int y, int z) {
        int mask = 0;
        for (int i = 0; i < HORIZONTAL.length; i++) {
            Direction dir = HORIZONTAL[i];
            SCRATCH.set(x + dir.getStepX(), y, z + dir.getStepZ());
            if (!world.getBlockState(SCRATCH).isSolidRender(world, SCRATCH)) {
                int axis = dir.getStepX() != 0 ? 0 : 2;
                mask |= GreedyMesher.faceBit(axis, dir.getStepX() + dir.getStepZ() > 0 ? 1 : -1);
            }
        }
        return mask;
    }

    static void disable(String reason, Throwable error) {
        enabled = false;
        COLLECTOR.clear();
        frameBuffer = null;
        if (!failureLogged) {
            failureLogged = true;
            if (error != null) {
                LOGGER.warn("[zhifalali][R31] batched fluid rendering disabled ({}); "
                        + "falling back to cached BER rendering", reason, error);
            } else {
                LOGGER.warn("[zhifalali][R31] batched fluid rendering disabled ({}); "
                        + "falling back to cached BER rendering", reason);
            }
        }
    }

    /** 一格渲染参数的可复用容器（只在渲染线程单线程使用，不跨帧持有语义）。 */
    static final class CellState {
        int x;
        int y;
        int z;
        int level;
        long remainder;
        int lod;
        int groupX;
        int groupY;
        int groupZ;
        int tint;
        int occludeWest;
        int occludeEast;
        int occludeNorth;
        int occludeSouth;
        int freeSideMask;
        boolean hideTop;
        boolean hasBand;
        int bandTint;

        CellState() {
        }
    }
}
