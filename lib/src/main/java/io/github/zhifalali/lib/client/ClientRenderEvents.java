package io.github.zhifalali.lib.client;

import io.github.zhifalali.lib.ZhifalaliLib;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * R31 客户端帧级批提交挂接：AFTER_SKY 开启本帧收集，AFTER_TRIPWIRE_BLOCKS（半透明阶段之后）
 * 一次性提交同一 RenderType 的所有流体格。客户端 tick 末尾做卡死保护：若上一帧收集到了
 * 条目但提交阶段没有跑，自动降级为缓存版 BER 立即渲染。
 */
@Mod.EventBusSubscriber(modid = ZhifalaliLib.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientRenderEvents {

    private ClientRenderEvents() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage == RenderLevelStageEvent.Stage.AFTER_SKY) {
            FluidRenderBatch.beginFrame();
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_TRIPWIRE_BLOCKS) {
            FluidRenderBatch.flush(event);
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            FluidRenderBatch.guardStalledFrame();
        }
    }
}
