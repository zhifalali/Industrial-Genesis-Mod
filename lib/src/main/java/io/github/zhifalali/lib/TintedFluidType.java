package io.github.zhifalali.lib;

import io.github.zhifalali.lib.block.FluidCellBlockEntity;
import io.github.zhifalali.lib.render.FluidAppearance;
import io.github.zhifalali.lib.render.IGVoxel;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;
import net.minecraftforge.fluids.FluidType;
import org.joml.Vector3f;

import java.util.function.Consumer;

/**
 * R5：按所在格浓度 c 与温度 T 着色的自定义 FluidType。
 * 位置版 getLightLevel/getTemperature 由区块内的 FluidCellBlockEntity 提供；客户端扩展只提供逐格 tint 与贴图。
 */
public final class TintedFluidType extends FluidType {

    public TintedFluidType(Properties properties) {
        super(properties);
    }

    @Override
    public int getLightLevel(FluidState state, BlockAndTintGetter getter, net.minecraft.core.BlockPos pos) {
        FluidCellBlockEntity cell = cellAt(getter, pos);
        return cell == null ? 0 : FluidAppearance.lightLevel(cell.temperatureK());
    }

    @Override
    public int getTemperature(FluidState state, BlockAndTintGetter getter, net.minecraft.core.BlockPos pos) {
        FluidCellBlockEntity cell = cellAt(getter, pos);
        return cell == null ? (int) Math.round(FluidAppearance.DEFAULT_TEMPERATURE_K) : (int) Math.round(cell.temperatureK());
    }

    private static FluidCellBlockEntity cellAt(BlockAndTintGetter getter, net.minecraft.core.BlockPos pos) {
        if (getter instanceof Level level) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof FluidCellBlockEntity cell) {
                return cell;
            }
        }
        return null;
    }

    @Override
    public void initializeClient(Consumer<IClientFluidTypeExtensions> consumer) {
        consumer.accept(new IClientFluidTypeExtensions() {
            @Override
            public int getTintColor(FluidState state, BlockAndTintGetter getter, net.minecraft.core.BlockPos pos) {
                FluidCellBlockEntity cell = cellAt(getter, pos);
                if (cell == null) {
                    return FluidAppearance.tint(FluidAppearance.baseColor("water"), 0.0,
                            FluidAppearance.DEFAULT_TEMPERATURE_K);
                }
                return FluidAppearance.tint(FluidAppearance.baseColor(cell.solventId()),
                        cell.concentration(), cell.temperatureK());
            }

            @Override
            public ResourceLocation getStillTexture(FluidState state, BlockAndTintGetter getter,
                                                    net.minecraft.core.BlockPos pos) {
                return new ResourceLocation(IGVoxel.BASE_TEXTURE_ID);
            }

            @Override
            public ResourceLocation getFlowingTexture(FluidState state, BlockAndTintGetter getter,
                                                      net.minecraft.core.BlockPos pos) {
                return new ResourceLocation(IGVoxel.BASE_TEXTURE_ID);
            }

            @Override
            public int getTintColor() {
                return FluidAppearance.tint(FluidAppearance.baseColor("water"), 0.0,
                        FluidAppearance.DEFAULT_TEMPERATURE_K);
            }

            @Override
            public ResourceLocation getStillTexture() {
                return new ResourceLocation(IGVoxel.BASE_TEXTURE_ID);
            }

            @Override
            public ResourceLocation getFlowingTexture() {
                return new ResourceLocation(IGVoxel.BASE_TEXTURE_ID);
            }

            @Override
            public Vector3f modifyFogColor(Camera camera, float partialTick, ClientLevel level,
                                           int renderDistance, float darkenWorldAmount, Vector3f fluidFogColor) {
                int tint = getTintColor();
                return new Vector3f(((tint >> 16) & 0xFF) / 255.0F, ((tint >> 8) & 0xFF) / 255.0F,
                        (tint & 0xFF) / 255.0F);
            }
        });
    }
}