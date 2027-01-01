package io.github.zhifalali.lib;

import com.mojang.logging.LogUtils;
import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.data.DataLoader;
import io.github.zhifalali.lib.world.ForgeWorldManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

import javax.annotation.Nullable;

/**
 * zhifalali's Lib —— 离散流体引擎入口。
 *
 * <p>本类负责骨架初始化：事件总线、COMMON 配置、启动标记，以及 M1 的元素表/物态表重载监听。</p>
 */
@Mod(ZhifalaliLib.MOD_ID)
public final class ZhifalaliLib {

    /** mod id，必须与 gradle.properties 的 mod_id 一致。 */
    public static final String MOD_ID = "zhifalali_lib";

    /** 版本号与 gradle.properties 的 mod_version 同步维护。 */
    public static final String VERSION = "0.4.0";

    private static final Logger LOGGER = LogUtils.getLogger();

    public ZhifalaliLib() {
        final IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        modBus.addListener(this::commonSetup);
        ModFluids.register(modBus);
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, Config.SPEC);
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.addListener(this::onAddReloadListeners);
        MinecraftForge.EVENT_BUS.addListener(M4Commands::onRegisterCommands);
        MinecraftForge.EVENT_BUS.addListener(M4Commands::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(M5Commands::onRegisterCommands);
        MinecraftForge.EVENT_BUS.addListener(M6Commands::onRegisterCommands);
        MinecraftForge.EVENT_BUS.addListener(ForgeWorldManager::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(ForgeWorldManager::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(ForgeWorldManager::onServerTick);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        var unitScale = UnitScale.ofBase(Config.UNIT_BASE_SIDE.get(), Config.UNIT_SCALE.get());
        if (unitScale.requiresHighScaleWarning()) {
            LOGGER.warn("[zhifalali][boot] base={} scale={} makes cell capacity {} u / side {} px; "
                            + "memory and tick cost will rise sharply (side >= {} px warning only)",
                    unitScale.baseSide(), unitScale.scale(), unitScale.cellCapacity(), unitScale.sideLength(),
                    UnitScale.HIGH_SCALE_WARNING_SIDE);
        }
        event.enqueueWork(() -> LOGGER.info(
                "[zhifalali][boot] {} {} loaded (unitBase={}, unitScale={}, capacity={}, cMax={}, tickBudget={}, gasDiffusion={})",
                MOD_ID, VERSION, unitScale.baseSide(), unitScale.scale(), unitScale.cellCapacity(),
                Config.C_MAX.get(), Config.TICK_BUDGET.get(), Config.GAS_DIFFUSION.get()));
    }

    private void onAddReloadListeners(final AddReloadListenerEvent event) {
        event.addListener(DataLoader.get());
    }

    /** 当前加载到的元素表/物态表快照（未加载时为空快照）。 */
    public static DataLoader.Snapshot snapshot() {
        return DataLoader.get().snapshot();
    }
}
