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
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.solid.SolidComposition;
import io.github.zhifalali.lib.world.ForgeWorldManager;
import io.github.zhifalali.lib.world.ForgeWorldRuntime;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;

import java.util.Locale;

/** M4 命令：/zhifalali m4 cell/step/dump/lake/selftest；以及服务端启动自检钩子。 */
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
        var step = Commands.literal("step")
                .then(Commands.argument("ticks", LongArgumentType.longArg(1L, 100_000L))
                        .executes(M4Commands::step));
        var dump = Commands.literal("dump")
                .then(Commands.argument("x", IntegerArgumentType.integer())
                        .then(Commands.argument("y", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                        .executes(M4Commands::dump))));
        var lake = Commands.literal("lake")
                .then(Commands.argument("x", IntegerArgumentType.integer())
                        .then(Commands.argument("y", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                        .then(Commands.argument("size", IntegerArgumentType.integer(1, 32))
                                                .then(Commands.argument("amount", LongArgumentType.longArg(0L, maxAmount))
                                                        .executes(M4Commands::lake))))));
        dispatcher.register(Commands.literal("zhifalali")
                .then(Commands.literal("m4")
                        .then(cell)
                        .then(step)
                        .then(dump)
                        .then(lake)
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
        try {
            ForgeWorldManager.placeFluidCell(level, pos, amount, c, temperatureK, "water");
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new SimpleCommandExceptionType(Component.literal("[zhifalali][M4] " + e.getMessage())).create();
        }
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M4] cell %s amount=%d c=%.3f T=%.0fK light=%d",
                pos.toShortString(), amount, c, temperatureK, FluidAppearance.lightLevel(temperatureK))), true);
        return 1;
    }

    private static int step(CommandContext<CommandSourceStack> ctx) {
        long ticks = LongArgumentType.getLong(ctx, "ticks");
        ServerLevel level = ctx.getSource().getLevel();
        long gameTime = ForgeWorldManager.step(level, ticks);
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M4] stepped %d ticks (gameTime~%d) cells=%d total=%du lvlActive=%d",
                ticks, gameTime, rt.fluids().cellCount(), rt.fluids().totalVolume(),
                rt.fluids().levelActiveCount())), true);
        return 1;
    }

    private static int dump(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        int x = IntegerArgumentType.getInteger(ctx, "x");
        int y = IntegerArgumentType.getInteger(ctx, "y");
        int z = IntegerArgumentType.getInteger(ctx, "z");
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        CellPos pos = new CellPos(x, y, z);
        if (!rt.fluids().hasCell(pos)) {
            throw new SimpleCommandExceptionType(Component.literal(
                    "[zhifalali][M4] no runtime cell at " + x + "," + y + "," + z)).create();
        }
        FluidCell liquid = rt.fluids().liquid(pos);
        SolidComposition free = rt.solids().freeSolid(pos);
        long fixed = rt.solids().fixedSolid(pos).map(f -> f.voxelCount()).orElse(0);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M4] dump %d,%d,%d amount=%du solute=%du c=%.4f solvent=%s freeSolid=%du fixedVoxels=%d",
                x, y, z, liquid.amount(), liquid.soluteTotal(), rt.concentration(pos),
                rt.fluids().requireCell(pos).solventId(), free.total(), fixed)), false);
        return 1;
    }

    private static int lake(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        int x = IntegerArgumentType.getInteger(ctx, "x");
        int y = IntegerArgumentType.getInteger(ctx, "y");
        int z = IntegerArgumentType.getInteger(ctx, "z");
        int size = IntegerArgumentType.getInteger(ctx, "size");
        long amount = LongArgumentType.getLong(ctx, "amount");
        ServerLevel level = ctx.getSource().getLevel();
        int placed = 0;
        try {
            for (int dx = 0; dx < size; dx++) {
                for (int dz = 0; dz < size; dz++) {
                    long fill = ((dx + dz) & 1) == 0 ? 0L : amount;
                    ForgeWorldManager.placeFluidCell(level, new BlockPos(x + dx, y, z + dz),
                            fill, 0.0, 300.0, "water");
                    placed++;
                }
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new SimpleCommandExceptionType(Component.literal("[zhifalali][M4] lake failed after "
                    + placed + " cells: " + e.getMessage())).create();
        }
        final int placedFinal = placed;
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M4] lake %dx%d at %d,%d,%d placed=%d checker amount=%du; run /zhifalali m4 step 20 then /zhifalali m4 dump",
                size, size, x, y, z, placedFinal, amount)), true);
        return 1;
    }

    private static int selftest(CommandContext<CommandSourceStack> ctx) {
        boolean ok = M4SelfTest.run();
        ctx.getSource().sendSuccess(() -> Component.literal("[zhifalali][M4] selftest " + (ok ? "PASS" : "FAIL")), true);
        return ok ? 1 : 0;
    }

    public static void onServerStarted(ServerStartedEvent event) {
        String mode = System.getenv("ZHIFALALI_SELFTEST");
        if (mode == null || mode.isBlank()) {
            return;
        }
        String lower = mode.toLowerCase(Locale.ROOT);
        boolean runM4 = lower.contains("m4");
        boolean runM5 = lower.contains("m5");
        boolean runM6 = lower.contains("m6");
        if (!runM4 && !runM5 && !runM6) {
            return;
        }
        LOGGER.info("[zhifalali][selftest] server selftest requested via ZHIFALALI_SELFTEST={}", mode);
        boolean ok = true;
        if (runM4) {
            ok &= M4SelfTest.run();
        }
        if (runM5) {
            ok &= M5SelfTest.run();
        }
        if (runM6) {
            ok &= M6SelfTest.run();
        }
        LOGGER.info("[zhifalali][selftest] server selftest finished: {}; halting server", ok ? "PASS" : "FAIL");
        event.getServer().halt(false);
    }
}
