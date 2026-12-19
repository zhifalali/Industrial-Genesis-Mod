package io.github.zhifalali.lib.client;

import io.github.zhifalali.lib.ModFluids;
import io.github.zhifalali.lib.ZhifalaliLib;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 客户端渲染器注册（仅客户端加载）。 */
@Mod.EventBusSubscriber(modid = ZhifalaliLib.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientEvents {

    private ClientEvents() {
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModFluids.FLUID_CELL_BE.get(), FluidCellRenderer::new);
    }
}
