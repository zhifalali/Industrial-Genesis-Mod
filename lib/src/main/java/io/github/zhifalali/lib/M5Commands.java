package io.github.zhifalali.lib;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.solution.EnergyLedger;
import io.github.zhifalali.lib.solution.PollutionStore;
import io.github.zhifalali.lib.solution.SolutionField;
import io.github.zhifalali.lib.solution.SolutionMixer;
import io.github.zhifalali.lib.solution.WaterThermodynamics;
import io.github.zhifalali.lib.world.FluidWorld;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;

/** M5 命令：/zhifalali m5 selftest。启动自检钩子在 {@link M4Commands#onServerStarted} 统一处理 m4/m5。 */
public final class M5Commands {

    private M5Commands() {
    }

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("zhifalali")
                .then(Commands.literal("m5")
                        .then(Commands.literal("selftest").executes(M5Commands::selftest))));
    }

    private static int selftest(CommandContext<CommandSourceStack> ctx) {
        boolean ok = M5SelfTest.run();
        ctx.getSource().sendSuccess(() -> Component.literal("[zhifalali][M5] selftest " + (ok ? "PASS" : "FAIL")), true);
        return ok ? 1 : 0;
    }

    /** 供命令/调试输出当前 M5 默认常量的摘要（纯查询，无副作用）。 */
    public static String summary() {
        UnitScale scale = UnitScale.ofBase(Config.UNIT_BASE_SIDE.get(), Config.UNIT_SCALE.get());
        return "M5[scale=" + scale + ", mixK=" + Config.MIX_K.get()
                + ", settlement=" + Config.SETTLEMENT_INTERVAL.get()
                + ", exchange=" + Config.EXCHANGE_INTERVAL.get()
                + ", workFraction=" + Config.WORK_FRACTION.get()
                + ", defaults=" + SolutionMixer.DEFAULT_K + "/" + SolutionField.DEFAULT_SETTLEMENT_INTERVAL_TICKS
                + "/" + PollutionStore.DEFAULT_HALF_LIFE_MINUTES + "min/" + EnergyLedger.DEFAULT_WORK_FRACTION
                + "/" + WaterThermodynamics.DEFAULT_TEMPERATURE_K + "K]";
    }
}