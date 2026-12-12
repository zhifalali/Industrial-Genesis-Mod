package io.github.zhifalali.lib;

import com.mojang.logging.LogUtils;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

/**
 * zhifalali's Lib —— 离散流体引擎入口。
 *
 * <p>本类只做骨架初始化：注册事件总线、装载 COMMON 配置、打印启动标记。
 * 具体引擎（<code>u</code> 单位、54,000 u/格、60 级渲染、分层协议）按
 * <code>IG-FLUID-MOD-TASK.md</code> 的 M1–M2 逐步落地。</p>
 */
@Mod(ZhifalaliLib.MOD_ID)
public final class ZhifalaliLib {

    /** mod id，必须与 gradle.properties 的 mod_id 一致。 */
    public static final String MOD_ID = "zhifalali_lib";

    /** 版本号与 gradle.properties 的 mod_version 同步维护。 */
    public static final String VERSION = "0.1.0";

    private static final Logger LOGGER = LogUtils.getLogger();

    public ZhifalaliLib() {
        final IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        modBus.addListener(this::commonSetup);
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, Config.SPEC);
        MinecraftForge.EVENT_BUS.register(this);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(() -> LOGGER.info(
                "[zhifalali][boot] {} {} loaded (cMax={}, tickBudget={}, gasDiffusion={})",
                MOD_ID, VERSION, Config.C_MAX.get(), Config.TICK_BUDGET.get(), Config.GAS_DIFFUSION.get()));
    }
}
