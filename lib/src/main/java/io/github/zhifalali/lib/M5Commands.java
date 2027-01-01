package io.github.zhifalali.lib;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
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
}
