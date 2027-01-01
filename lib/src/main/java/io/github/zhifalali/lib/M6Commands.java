package io.github.zhifalali.lib;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.CellPos;
import io.github.zhifalali.lib.sim.FluidCell;
import io.github.zhifalali.lib.solid.FixedSolid;
import io.github.zhifalali.lib.solid.LiquidAttributes;
import io.github.zhifalali.lib.solid.MaterialTemplate;
import io.github.zhifalali.lib.solid.ScoopResult;
import io.github.zhifalali.lib.solid.SolidComposition;
import io.github.zhifalali.lib.solid.ToolKind;
import io.github.zhifalali.lib.world.ForgeWorldManager;
import io.github.zhifalali.lib.world.ForgeWorldRuntime;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.RegisterCommandsEvent;

import java.util.Locale;

/** M6 世界接线命令：在 Forge 世界里放置游离/固定固体并推进/查询 SolidWorld。 */
public final class M6Commands {

    private M6Commands() {
    }

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        long maxUnits = UnitScale.ofBase(Config.UNIT_BASE_SIDE.get(), Config.UNIT_SCALE.get()).cellCapacity();
        var solid = Commands.literal("solid")
                .then(Commands.argument("x", IntegerArgumentType.integer())
                        .then(Commands.argument("y", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                        .then(Commands.argument("substance", StringArgumentType.word())
                                                .then(Commands.argument("units", LongArgumentType.longArg(1L, maxUnits))
                                                        .executes(M6Commands::solid))))));
        var fixed = Commands.literal("fixed")
                .then(Commands.argument("x", IntegerArgumentType.integer())
                        .then(Commands.argument("y", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                        .then(Commands.argument("substance", StringArgumentType.word())
                                                .executes(M6Commands::fixed)))));
        var freeze = Commands.literal("freeze")
                .then(Commands.argument("x", IntegerArgumentType.integer())
                        .then(Commands.argument("y", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                        .executes(M6Commands::freeze))));
        var breakFixed = Commands.literal("break")
                .then(Commands.argument("x", IntegerArgumentType.integer())
                        .then(Commands.argument("y", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                        .executes(M6Commands::breakFixed))));
        var dump = Commands.literal("dump")
                .then(Commands.argument("x", IntegerArgumentType.integer())
                        .then(Commands.argument("y", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                        .executes(M6Commands::dump))));
        var absorb = posArg("absorb", "fluidId", "units", M6Commands::absorb);
        var moisture = posOnly("moisture", M6Commands::moisture);
        var evaporate = posArgSimple("evaporate", "units", M6Commands::evaporate);
        var dry = posArgSimple("dry", "units", M6Commands::dry);
        var squeeze = posArgSimple("squeeze", "units", M6Commands::squeeze);
        var scoop = posArg("scoop", "units", "tool", M6Commands::scoop);
        var fluidize = posOnly("fluidize", M6Commands::fluidize);
        var solidify = posOnly("solidify", M6Commands::solidify);
        var template = Commands.literal("template")
                .then(Commands.argument("id", StringArgumentType.word()).executes(M6Commands::template));
        dispatcher.register(Commands.literal("zhifalali")
                .then(Commands.literal("m6")
                        .then(solid)
                        .then(fixed)
                        .then(freeze)
                        .then(breakFixed)
                        .then(dump)
                        .then(absorb)
                        .then(moisture)
                        .then(evaporate)
                        .then(dry)
                        .then(squeeze)
                        .then(scoop)
                        .then(fluidize)
                        .then(solidify)
                        .then(Commands.literal("merge").executes(M6Commands::merge))
                        .then(template)
                        .then(Commands.literal("selftest").executes(M6Commands::selftest))
                        .then(Commands.literal("settle").executes(M6Commands::settle))));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> posOnly(
            String name, com.mojang.brigadier.Command<CommandSourceStack> command) {
        return Commands.literal(name)
                .then(Commands.argument("x", IntegerArgumentType.integer())
                        .then(Commands.argument("y", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                        .executes(command))));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> posArg(
            String name, String arg1, String arg2, com.mojang.brigadier.Command<CommandSourceStack> command) {
        return Commands.literal(name)
                .then(Commands.argument("x", IntegerArgumentType.integer())
                        .then(Commands.argument("y", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                        .then(Commands.argument(arg1, StringArgumentType.word())
                                                .then(Commands.argument(arg2, StringArgumentType.word())
                                                        .executes(command))))));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> posArgSimple(
            String name, String arg, com.mojang.brigadier.Command<CommandSourceStack> command) {
        return Commands.literal(name)
                .then(Commands.argument("x", IntegerArgumentType.integer())
                        .then(Commands.argument("y", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                        .then(Commands.argument(arg, StringArgumentType.word())
                                                .executes(command)))));
    }

    private static int solid(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        BlockPos pos = pos(ctx);
        String substance = StringArgumentType.getString(ctx, "substance");
        long units = LongArgumentType.getLong(ctx, "units");
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        CellPos cp = cellPos(pos);
        try {
            ForgeWorldManager.ensureCellBlock(level, pos);
            rt.solids().ensureCell(cp, "water");
            rt.solids().addFreeSolid(cp, substance, units);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw fail(e);
        }
        ForgeWorldManager.syncCell(level, rt, cp);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M6] solid %s +%du %s freeTotal=%du liquid=%du",
                pos.toShortString(), units, substance, rt.solids().freeSolid(cp).total(),
                rt.fluids().liquid(cp).amount())), true);
        return 1;
    }

    private static int fixed(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        BlockPos pos = pos(ctx);
        String substance = StringArgumentType.getString(ctx, "substance");
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        CellPos cp = cellPos(pos);
        long cap = rt.scale().cellCapacity();
        try {
            ForgeWorldManager.ensureCellBlock(level, pos);
            rt.solids().ensureCell(cp, "water");
            if (rt.fluids().liquid(cp).amount() > 0L) {
                throw new IllegalArgumentException("fixed solid needs an empty cell (liquid="
                        + rt.fluids().liquid(cp).amount() + "u)");
            }
            rt.solids().setFixedSolid(cp, FixedSolid.full(rt.scale(),
                    SolidComposition.of(substance, cap), "fixed", 300.0));
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw fail(e);
        }
        ForgeWorldManager.syncCell(level, rt, cp);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M6] fixed %s %du %s", pos.toShortString(), cap, substance)), true);
        return 1;
    }

    private static int freeze(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        BlockPos pos = pos(ctx);
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        CellPos cp = cellPos(pos);
        try {
            rt.solids().freeze(cp, "fixed", 300.0);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw fail(e);
        }
        ForgeWorldManager.syncCell(level, rt, cp);
        ctx.getSource().sendSuccess(() -> Component.literal("[zhifalali][M6] frozen "
                + pos.toShortString() + " voxels=" + rt.solids().totalSolid(cp)), true);
        return 1;
    }

    private static int breakFixed(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        BlockPos pos = pos(ctx);
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        CellPos cp = cellPos(pos);
        SolidComposition mined = rt.solids().breakFixed(cp);
        ForgeWorldManager.syncCell(level, rt, cp);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M6] break %s mined=%du freeNow=%du",
                pos.toShortString(), mined.total(), rt.solids().freeSolid(cp).total())), true);
        return 1;
    }

    private static int settle(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        int moved = rt.solids().settleOnce();
        ForgeWorldManager.syncAll(level, rt);
        ctx.getSource().sendSuccess(() -> Component.literal("[zhifalali][M6] settle moved "
                + moved + " pile(s), totalMoves=" + rt.solids().solidMoves()), true);
        return 1;
    }

    private static int dump(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        BlockPos pos = pos(ctx);
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        CellPos cp = cellPos(pos);
        FluidCell liquid = rt.fluids().hasCell(cp) ? rt.fluids().liquid(cp) : FluidCell.empty();
        SolidComposition free = rt.solids().freeSolid(cp);
        int fixedVoxels = rt.solids().fixedSolid(cp).map(FixedSolid::voxelCount).orElse(0);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M6] dump %s liquid=%du c=%.4f freeSolid=%du fixedVoxels=%d solidPositions=%d",
                pos.toShortString(), liquid.amount(), rt.concentration(cp), free.total(),
                fixedVoxels, rt.solids().solidPositions().size())), false);
        return 1;
    }

    private static int absorb(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        BlockPos pos = pos(ctx);
        String fluidId = StringArgumentType.getString(ctx, "fluidId");
        long units = parseLong(ctx, "units");
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        CellPos cp = cellPos(pos);
        long remaining = rt.solids().absorb(cp, fluidId, units);
        ForgeWorldManager.syncCell(level, rt, cp);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M6] absorb %s %s +%du -> moisture=%du/%du remaining=%du liquid=%du",
                pos.toShortString(), fluidId, units, rt.solids().absorbed(cp).total(),
                rt.solids().moistureCapacity(cp), remaining, rt.fluids().liquid(cp).amount())), true);
        return 1;
    }

    private static int moisture(CommandContext<CommandSourceStack> ctx) {
        BlockPos pos = pos(ctx);
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        CellPos cp = cellPos(pos);
        long absorbed = rt.solids().absorbed(cp).total();
        long capacity = rt.solids().moistureCapacity(cp);
        MaterialTemplate template = rt.solids().dominantSoft(cp);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M6] moisture %s absorbed=%du capacity=%du ratio=%.4f soft=%s moistureBE=%du",
                pos.toShortString(), absorbed, capacity, rt.solids().moistureRatio(cp),
                template == null ? "none" : template.id(), rt.solids().absorbedAmount(cp, LiquidAttributes.MOISTURE))),
                false);
        return 1;
    }

    private static int evaporate(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        BlockPos pos = pos(ctx);
        long units = parseLong(ctx, "units");
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        CellPos cp = cellPos(pos);
        long removed = rt.solids().evaporate(cp, units);
        ForgeWorldManager.syncCell(level, rt, cp);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M6] evaporate %s removed=%du left=%du evaporatedTotal=%du",
                pos.toShortString(), removed, rt.solids().absorbed(cp).total(), rt.solids().moistureEvaporated())),
                true);
        return 1;
    }

    private static int dry(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        BlockPos pos = pos(ctx);
        long units = parseLong(ctx, "units");
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        CellPos cp = cellPos(pos);
        long removed = rt.solids().evaporateFree(cp, units);
        ForgeWorldManager.syncCell(level, rt, cp);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M6] dry %s solventRemoved=%du liquidLeft=%du",
                pos.toShortString(), removed, rt.fluids().liquid(cp).amount())), true);
        return 1;
    }

    private static int squeeze(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        BlockPos pos = pos(ctx);
        long units = parseLong(ctx, "units");
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        CellPos cp = cellPos(pos);
        long squeezed = rt.solids().squeeze(cp, units);
        ForgeWorldManager.syncCell(level, rt, cp);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M6] squeeze %s squeezed=%du moistureLeft=%du liquid=%du",
                pos.toShortString(), squeezed, rt.solids().absorbedAmount(cp, LiquidAttributes.MOISTURE),
                rt.fluids().liquid(cp).amount())), true);
        return 1;
    }

    private static int scoop(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        BlockPos pos = pos(ctx);
        long units = parseLong(ctx, "units");
        ToolKind tool = ToolKind.parse(StringArgumentType.getString(ctx, "tool"));
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        CellPos cp = cellPos(pos);
        ScoopResult result = rt.solids().scoop(cp, tool, units);
        ForgeWorldManager.syncCell(level, rt, cp);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M6] scoop %s tool=%s crumbs=%du (fixed=%du free=%du) moisture=%du freeSolidNow=%du",
                pos.toShortString(), tool, result.total(), result.fromFixed(), result.fromFree(),
                result.moistureU(), rt.solids().freeSolid(cp).total())), true);
        return 1;
    }

    private static int fluidize(CommandContext<CommandSourceStack> ctx) {
        BlockPos pos = pos(ctx);
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        CellPos cp = cellPos(pos);
        long fine = rt.solids().fluidize(cp);
        ForgeWorldManager.syncCell(level, rt, cp);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M6] fluidize %s fine=%du solidLeft=%du liquid=%du solvent=%s",
                pos.toShortString(), fine, rt.solids().totalSolid(cp), rt.fluids().liquid(cp).amount(),
                rt.fluids().hasCell(cp) ? rt.fluids().requireCell(cp).solventId() : "none")), true);
        return 1;
    }

    private static int solidify(CommandContext<CommandSourceStack> ctx) {
        BlockPos pos = pos(ctx);
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        CellPos cp = cellPos(pos);
        long back = rt.solids().solidify(cp);
        ForgeWorldManager.syncCell(level, rt, cp);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M6] solidify %s fineBack=%du solid=%du liquid=%du absorbed=%du",
                pos.toShortString(), back, rt.solids().totalSolid(cp), rt.fluids().liquid(cp).amount(),
                rt.solids().absorbed(cp).total())), true);
        return 1;
    }

    private static int merge(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        ForgeWorldRuntime rt = ForgeWorldManager.runtime(level);
        long merged = rt.solids().mergeSoftOnce();
        ForgeWorldManager.syncAll(level, rt);
        ctx.getSource().sendSuccess(() -> Component.literal("[zhifalali][M6] merge moved " + merged
                + "u totalMerged=" + rt.solids().mergedUnits()), true);
        return 1;
    }

    private static int template(CommandContext<CommandSourceStack> ctx) {
        String id = StringArgumentType.getString(ctx, "id");
        ServerLevel level = ctx.getSource().getLevel();
        MaterialTemplate template = ForgeWorldManager.runtime(level).materials().template(id);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[zhifalali][M6] template %s class=%s cap=%.3f init=%.3f diffuse=%.3f/%d evap=%.3f/%d tol=%.3f fluidize=%s threshold=%.3f product=%s fine=%.2f",
                template.id(), template.hardnessClass(), template.capacity(), template.init(),
                template.diffuse(), template.diffuseInterval(), template.evap(), template.evapInterval(),
                template.mergeTolerance(), template.isFluidizable(), template.fluidizeThreshold(),
                template.product(), template.fineFraction())), false);
        return 1;
    }

    private static int selftest(CommandContext<CommandSourceStack> ctx) {
        boolean ok = M6SelfTest.run();
        ctx.getSource().sendSuccess(() -> Component.literal("[zhifalali][M6] selftest " + (ok ? "PASS" : "FAIL")), true);
        return ok ? 1 : 0;
    }

    private static long parseLong(CommandContext<CommandSourceStack> ctx, String name) throws CommandSyntaxException {
        String raw = StringArgumentType.getString(ctx, name);
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw new SimpleCommandExceptionType(Component.literal("[zhifalali][M6] " + name
                    + " must be an integer, got " + raw)).create();
        }
    }

    private static BlockPos pos(CommandContext<CommandSourceStack> ctx) {
        return new BlockPos(IntegerArgumentType.getInteger(ctx, "x"),
                IntegerArgumentType.getInteger(ctx, "y"),
                IntegerArgumentType.getInteger(ctx, "z"));
    }

    private static CellPos cellPos(BlockPos pos) {
        return new CellPos(pos.getX(), pos.getY(), pos.getZ());
    }

    private static CommandSyntaxException fail(Exception e) {
        return new SimpleCommandExceptionType(Component.literal("[zhifalali][M6] " + e.getMessage())).create();
    }
}
