package io.github.zhifalali.lib.client;

import io.github.zhifalali.lib.render.IGVoxel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

/** 客户端流体 RenderType 常量：整套批处理每次提交只取一次这一个 RenderType 的缓冲。 */
final class ClientFluidRenderTypes {

    /** RenderType 需要完整纹理路径（textures/...png）；BASE_TEXTURE_ID 只给 IClientFluidTypeExtensions。 */
    static final ResourceLocation FLUID_TEXTURE = new ResourceLocation(IGVoxel.BASE_TEXTURE);
    static final RenderType FLUID = RenderType.entityTranslucent(FLUID_TEXTURE);

    private ClientFluidRenderTypes() {
    }
}
