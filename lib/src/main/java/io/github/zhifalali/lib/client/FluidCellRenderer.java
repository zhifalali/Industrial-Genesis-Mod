package io.github.zhifalali.lib.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.zhifalali.lib.Config;
import io.github.zhifalali.lib.block.FluidCellBlockEntity;
import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.FluidColumn;
import io.github.zhifalali.lib.render.FluidGeometryCache;
import io.github.zhifalali.lib.render.VertexWriter;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/**
 * R15/R5/R31 流体格 BER：只作为入口把可见非空格压入帧级收集器
 * {@link FluidRenderBatch}，由客户端帧末对同一 RenderType 统一批量提交。
 * <p>当批处理不可用（收集/提交异常，或提交阶段被绕过）时自动降级：本类用同一份
 * 几何缓存与 {@link io.github.zhifalali.lib.render.VertexWriter} 立即写入当前 BER 的
 * PoseStack 局部坐标，视觉规则与批处理路径完全一致。</p>
 * <p>世界接线的固体调试层：游离固体按 u 高度画不透明柱，固定态画整格盒；
 * 它只服务命令测试的可视化，不改变 R16 内核账本。</p>
 */
public class FluidCellRenderer implements BlockEntityRenderer<FluidCellBlockEntity> {

    private final PoseVertexSink immediateSink = new PoseVertexSink();
    private final FluidRenderBatch.CellState immediateState = new FluidRenderBatch.CellState();
    private final PoseVertexSink solidSink = new PoseVertexSink();
    private UnitScale cachedScale;
    private FluidGeometryCache debugGeometry;

    public FluidCellRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(FluidCellBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffer, int packedLight, int packedOverlay) {
        if (FluidRenderBatch.isEnabled()) {
            try {
                if (FluidRenderBatch.collect(be, buffer, packedLight, packedOverlay)) {
                    renderSolid(be, poseStack, buffer, packedLight, packedOverlay);
                    return;
                }
            } catch (Throwable t) {
                FluidRenderBatch.disable("collect failed", t);
            }
        }
        FluidRenderBatch.renderImmediate(be, poseStack, buffer, immediateSink, immediateState,
                packedLight, packedOverlay);
        renderSolid(be, poseStack, buffer, packedLight, packedOverlay);
    }

    /** 世界接线的调试固体显示：游离固体按 u 高度画不透明柱，固定态画整格盒（灰度贴图+物质色）。 */
    private void renderSolid(FluidCellBlockEntity be, PoseStack poseStack, MultiBufferSource buffer,
                             int packedLight, int packedOverlay) {
        if (be.freeSolidU() <= 0L && !be.hasFixedSolid()) {
            return;
        }
        UnitScale scale = UnitScale.ofBase(Config.UNIT_BASE_SIDE.get(), Config.UNIT_SCALE.get());
        if (debugGeometry == null || !scale.equals(cachedScale)) {
            cachedScale = scale;
            debugGeometry = new FluidGeometryCache(scale);
        }
        int side = debugGeometry.side();
        int top = debugGeometry.topWidth();
        int height = be.hasFixedSolid()
                ? side
                : FluidColumn.heightPx(scale, Math.min(scale.cellCapacity(), be.freeSolidU()));
        if (height <= 0) {
            return;
        }
        int argb = solidColor(be.freeSolidId()) | 0xFF000000;
        RenderType type = RenderType.entityCutoutNoCull(ClientFluidRenderTypes.FLUID_TEXTURE);
        VertexConsumer consumer = buffer.getBuffer(type);
        solidSink.begin(consumer, poseStack.last());
        solidSink.setCellOrigin(0.0F, 0.0F, 0.0F, debugGeometry.pixelSize());
        VertexWriter.writeQuads(solidSink, debugGeometry.box(top, height, top), argb,
                packedLight, packedOverlay, top, height, 0, 0, 0, 0, false);
    }

    private static int solidColor(String substanceId) {
        return switch (substanceId == null ? "" : substanceId) {
            case "sand" -> 0xFFD9B36C;
            case "gravel" -> 0xFF9A9A9A;
            case "wood_chips", "wood" -> 0xFF9C7A45;
            case "dirt" -> 0xFF7A5A3A;
            case "stone" -> 0xFF8A8A8A;
            default -> 0xFFB0A090;
        };
    }
}
