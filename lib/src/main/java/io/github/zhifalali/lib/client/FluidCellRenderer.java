package io.github.zhifalali.lib.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.zhifalali.lib.block.FluidCellBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/**
 * R15/R5/R31 流体格 BER：只作为入口把可见非空格压入帧级收集器
 * {@link FluidRenderBatch}，由客户端帧末对同一 RenderType 统一批量提交。
 * <p>当批处理不可用（收集/提交异常，或提交阶段被绕过）时自动降级：本类用同一份
 * 几何缓存与 {@link io.github.zhifalali.lib.render.VertexWriter} 立即写入当前 BER 的
 * PoseStack 局部坐标，视觉规则与批处理路径完全一致。</p>
 */
public class FluidCellRenderer implements BlockEntityRenderer<FluidCellBlockEntity> {

    private final PoseVertexSink immediateSink = new PoseVertexSink();
    private final FluidRenderBatch.CellState immediateState = new FluidRenderBatch.CellState();

    public FluidCellRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(FluidCellBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffer, int packedLight, int packedOverlay) {
        if (FluidRenderBatch.isEnabled()) {
            try {
                if (FluidRenderBatch.collect(be, buffer, packedLight, packedOverlay)) {
                    return;
                }
            } catch (Throwable t) {
                FluidRenderBatch.disable("collect failed", t);
            }
        }
        FluidRenderBatch.renderImmediate(be, poseStack, buffer, immediateSink, immediateState,
                packedLight, packedOverlay);
    }
}
