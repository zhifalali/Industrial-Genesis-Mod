package io.github.zhifalali.lib;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.logging.LogUtils;
import io.github.zhifalali.lib.block.FluidCellBlockEntity;
import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.render.FluidAppearance;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;

import java.util.Locale;

/** M4 命令：/zhifalali m4 cell 与 /zhifalali m4 selftest；以及服务端启动自检钩子。 */
public final class M4Commands {

    private static final Logger LOGGER = LogUtils.getLogger();

    private M4Commands() {
    }

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        var withT = Commands.argument("T", DoubleArgumentType.doubleArg(0.0, 10_000.0))
                .executes(ctx -> place(ctx,
                        DoubleArgumentType.getDouble(ctx, "c"),
                        DoubleArgumentType.getDouble(ctx, "T")));
        var withC = Commands.argument("c", DoubleArgumentType.doubleArg(0.0, 1.0))
                .executes(ctx -> place(ctx, DoubleArgumentType.getDouble(ctx, "c"), 300.0))
                .then(withT);
        long maxAmount = UnitScale.ofBase(Config.UNIT_BASE_SIDE.get(), Config.UNIT_SCALE.get()).cellCapacity();
        var withAmount = Commands.argument("amount", LongArgumentType.longArg(0L, maxAmount))
                .executes(ctx -> place(ctx, 0.0, 300.0))
                .then(withC);
        var cell = Commands.literal("cell")
                .then(Commands.argument("x", IntegerArgumentType.integer())
                        .then(Commands.argument("y", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                        .then(withAmount))));
        dispatcher.register(Commands.literal("zhifalali")
                .then(Commands.literal("m4")
                        .then(cell)
                        .then(Commands.literal("selftest").executes(M4Commands::selftest))));
    }

    private static int place(CommandContext<CommandSourceStack> ctx, double c, double temperatureK)
            throws CommandSyntaxException {
        int x = IntegerArgumentType.getInteger(ctx, "x");
        int y = IntegerArgumentType.getInteger(ctx, "y");
        int z = IntegerArgumentType.getInteger(ctx, "z");
        long amount = LongArgumentType.getLong(ctx, "amount");
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = new BlockPos(x, y, z);
        level.setBlockAndUpdate(pos, ModFluids.FLUID_CELL_BLOCK.get().defaultBlockState());
        if (!(level.getBlockEntity(pos) instanceof FluidCellBlockEntity cell)) {
            throw new SimpleCommandExceptionType(Component.literal("[zhifalali][M4] 无法在 " + pos.toShortString()
                    + " 放置流体格方块实体")).create();
        }
        cell.setCell(amount, c, temperatureK, "water");
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M4] cell %s amount=%d c=%.3f T=%.0fK light=%d",
                pos.toShortString(), amount, c, temperatureK, FluidAppearance.lightLevel(temperatureK))), true);
        return 1;
    }

    private static int selftest(CommandContext<CommandSourceStack> ctx) {
        boolean ok = M4SelfTest.run();
        ctx.getSource().sendSuccess(() -> Component.literal("[zhifalali][M4] selftest " + (ok ? "PASS" : "FAIL")), true);
        return ok ? 1 : 0;
    }

    public static void onServerStarted(ServerStartedEvent event) {
        String mode = System.getenv("ZHIFALALI_SELFTEST");
        if (mode == null || !mode.toLowerCase(Locale.ROOT).contains("m4")) {
            return;
        }
        LOGGER.info("[zhifalali][M4] server selftest requested via ZHIFALALI_SELFTEST={}", mode);
        boolean ok = M4SelfTest.run();
        LOGGER.info("[zhifalali][M4] server selftest finished: {}; halting server", ok ? "PASS" : "FAIL");
        event.getServer().halt(false);
    }
}