package io.github.zhifalali.lib.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.zhifalali.lib.Config;
import io.github.zhifalali.lib.block.FluidCellBlockEntity;
import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.FluidAppearance;
import io.github.zhifalali.lib.render.FluidColumn;
import io.github.zhifalali.lib.render.GreedyMesher;
import io.github.zhifalali.lib.render.GreedyMesher.Quad;
import io.github.zhifalali.lib.render.IGVoxel;
import io.github.zhifalali.lib.render.InterfaceBand;
import io.github.zhifalali.lib.sim.FluidCell;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Map;

/**
 * R15/R5 客户端渲染：读取 FluidCellBlockEntity 的 u/c/T，按离散液柱网格绘制（L=B·S 级，1 级 = 1 px），
 * 逐格 tint；上方相邻格浓度差 &gt; 0.01 时在自由侧面补一条 2 px 窄界面带。
 */
public class FluidCellRenderer implements BlockEntityRenderer<FluidCellBlockEntity> {

    private static final ResourceLocation BASE_TEXTURE = new ResourceLocation(IGVoxel.BASE_TEXTURE_ID);
    private static final RenderType FLUID_TYPE = RenderType.entityTranslucent(BASE_TEXTURE);

    public FluidCellRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(FluidCellBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffer, int packedLight, int packedOverlay) {
        int baseSide = Config.UNIT_BASE_SIDE.get();
        int scaleValue = Math.max(1, Config.UNIT_SCALE.get());
        UnitScale scale = UnitScale.ofBase(baseSide, scaleValue);
        int side = Math.toIntExact(scale.sideLength());
        int topWidth = IGVoxel.topSizePx(scale);
        int level = FluidColumn.heightPx(scale, be.amountU());
        if (level <= 0) {
            return;
        }
        float px = 1.0F / (float) side;
        int tint = FluidAppearance.tint(FluidAppearance.baseColor(be.solventId()),
                be.concentration(), be.temperatureK());
        emit(FluidColumn.mesh(scale, level), poseStack, buffer, packedLight, packedOverlay, tint,
                topWidth, side, px);

        Level world = be.getLevel();
        if (world != null) {
            BlockPos pos = be.getBlockPos();
            BlockPos abovePos = pos.above();
            if (world.getBlockEntity(abovePos) instanceof FluidCellBlockEntity above
                    && above.solventId().equals(be.solventId())) {
                List<Quad> band = InterfaceBand.interfaceBand(cellOf(be), cellOf(above), scale, level,
                        freeSideMask(world, pos));
                if (band != null && !band.isEmpty()) {
                    int bandTint = IGVoxel.shade(tint, 1.06);
                    emit(band, poseStack, buffer, packedLight, packedOverlay, bandTint,
                            topWidth, side, px);
                }
            }
        }
    }

    private static int freeSideMask(Level level, BlockPos pos) {
        int mask = 0;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos neighbor = pos.relative(dir);
            if (!level.getBlockState(neighbor).isSolidRender(level, neighbor)) {
                int axis = dir.getStepX() != 0 ? 0 : 2;
                mask |= GreedyMesher.faceBit(axis, dir.getStepX() + dir.getStepZ() > 0 ? 1 : -1);
            }
        }
        return mask;
    }

    private static FluidCell cellOf(FluidCellBlockEntity be) {
        long amount = Math.max(0L, Math.round(be.amountU()));
        if (amount <= 0) {
            return FluidCell.empty();
        }
        long solute = Math.max(0L, Math.min(amount, Math.round(be.concentration() * amount)));
        return solute > 0 ? FluidCell.of(amount, Map.of("salt", solute)) : FluidCell.pure(amount);
    }

    private static void emit(List<Quad> quads, PoseStack poseStack, MultiBufferSource buffer,
                             int packedLight, int packedOverlay, int tint,
                             int topWidth, int sideHeight, float px) {
        PoseStack.Pose pose = poseStack.last();
        for (Quad q : quads) {
            // 顶面用统一 tint；侧面按每 10 级一档（quad 的 material 即档位）做 ±3% 明度阶梯。
            // 贴图只有一张 30×30 灰度基础图，档位明度在顶点色里实现，任意 S 都准确。
            int quadTint = q.axis() == 1 ? tint : IGVoxel.bandColor(tint, q.material());
            int alpha = (quadTint >>> 24) & 0xFF;
            int red = (quadTint >> 16) & 0xFF;
            int green = (quadTint >> 8) & 0xFF;
            int blue = quadTint & 0xFF;
            VertexConsumer vc = buffer.getBuffer(FLUID_TYPE);
            int u0 = q.u0();
            int v0 = q.v0();
            int u1 = u0 + q.width();
            int v1 = v0 + q.height();
            boolean standard = q.axis() == 2
                    || (q.axis() == 0 && q.sign() > 0)
                    || (q.axis() == 1 && q.sign() < 0);
            int[][] uv = standard
                    ? new int[][]{{u0, v0}, {u1, v0}, {u1, v1}, {u0, v1}}
                    : new int[][]{{u0, v0}, {u0, v1}, {u1, v1}, {u1, v0}};
            float nx = q.axis() == 0 ? q.sign() : 0.0F;
            float ny = q.axis() == 1 ? q.sign() : 0.0F;
            float nz = q.axis() == 2 ? q.sign() : 0.0F;
            for (int[] corner : uv) {
                int u = corner[0];
                int v = corner[1];
                float xPx;
                float yPx;
                float zPx;
                switch (q.axis()) {
                    case 0 -> {
                        xPx = q.plane();
                        yPx = u;
                        zPx = v;
                    }
                    case 1 -> {
                        xPx = u;
                        yPx = q.plane();
                        zPx = v;
                    }
                    default -> {
                        xPx = u;
                        yPx = v;
                        zPx = q.plane();
                    }
                }
                float tu;
                float tv;
                if (q.axis() == 1) {
                    tu = xPx / (float) topWidth;
                    tv = zPx / (float) topWidth;
                } else if (q.axis() == 0) {
                    tu = zPx / (float) topWidth;
                    tv = 1.0F - yPx / (float) sideHeight;
                } else {
                    tu = xPx / (float) topWidth;
                    tv = 1.0F - yPx / (float) sideHeight;
                }
                vc.vertex(pose.pose(), xPx * px, yPx * px, zPx * px)
                        .color(red, green, blue, alpha)
                        .uv(tu, tv)
                        .overlayCoords(packedOverlay)
                        .uv2(packedLight)
                        .normal(pose.normal(), nx, ny, nz)
                        .endVertex();
            }
        }
    }
}