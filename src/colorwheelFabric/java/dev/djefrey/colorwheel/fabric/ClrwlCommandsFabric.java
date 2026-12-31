package dev.djefrey.colorwheel.fabric;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import dev.djefrey.colorwheel.compile.ClrwlIndirectPrograms;
import dev.djefrey.colorwheel.engine.uniform.ClrwlFrameUniforms;
import dev.djefrey.colorwheel.engine.uniform.ClrwlGbuffersPassUniforms;
import dev.djefrey.colorwheel.engine.uniform.ClrwlShadowPassUniforms;
import dev.djefrey.colorwheel.engine.uniform.DebugMode;
import dev.djefrey.colorwheel.indirect.ClrwlIndirectDrawManager;
//? if >=26.1 {
/*import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
*///?} else {
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
//?}
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.network.chat.Component;

public class ClrwlCommandsFabric
{
    public static void registerClientCommands(CommandDispatcher<FabricClientCommandSource> dispatcher, CommandBuildContext buildContext)
    {
        LiteralArgumentBuilder<FabricClientCommandSource> command = literal("colorwheel");

        var debug = literal("debug");

        debug.then(literal("shader")
                .then(argument("mode", DebugMode.CommandArgument.INSTANCE)
                        .executes(ctx ->
                        {
                            DebugMode mode = ctx.getArgument("mode", DebugMode.class);
                            ClrwlFrameUniforms.debugMode(mode);
                            return Command.SINGLE_SUCCESS;
                        })));

        debug.then(literal("frustum")
                .then(literal("capture")
                        .executes(ctx ->
                        {
                            ClrwlGbuffersPassUniforms.captureFrustum();
                            ClrwlShadowPassUniforms.captureFrustum();
                            return Command.SINGLE_SUCCESS;
                        }))
                .then(literal("unpause")
                        .executes(ctx ->
                        {
                            ClrwlGbuffersPassUniforms.unpauseFrustum();
                            ClrwlShadowPassUniforms.unpauseFrustum();
                            return Command.SINGLE_SUCCESS;
                        })));
        
        debug.then(literal("cull")
                .then(literal("two_pass")
                        .then(literal("on")
                                .executes(ctx ->
                                {
                                    ClrwlIndirectDrawManager.toggleTwoPassCull(true);
                                    return Command.SINGLE_SUCCESS;
                                }))
                        .then(literal("off")
                                .executes(ctx ->
                                {
                                    ClrwlIndirectDrawManager.toggleTwoPassCull(false);
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(literal("late")
                        .then(literal("on")
                                .executes(ctx ->
                                {
                                    ClrwlIndirectDrawManager.toggleLateCull(true);
                                    return Command.SINGLE_SUCCESS;
                                }))
                        .then(literal("off")
                                .executes(ctx ->
                                {
                                    ClrwlIndirectDrawManager.toggleLateCull(false);
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(literal("shadow_debug")
                        .then(literal("on")
                                .executes(ctx ->
                                {
                                    ClrwlIndirectDrawManager.toggleShadowCullDebug(true);
                                    return Command.SINGLE_SUCCESS;
                                }))
                        .then(literal("off")
                                .executes(ctx ->
                                {
                                    ClrwlIndirectDrawManager.toggleShadowCullDebug(false);
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(literal("subgroup_ballot")
                        .then(literal("on")
                                .executes(ctx ->
                                {
                                    ClrwlIndirectPrograms.toggleSubgroupBallot(true);
                                    return Command.SINGLE_SUCCESS;
                                }))
                        .then(literal("off")
                                .executes(ctx ->
                                {
                                    ClrwlIndirectPrograms.toggleSubgroupBallot(false);
                                    return Command.SINGLE_SUCCESS;
                                }))));

        command.then(debug);

        command.then(literal("alertIncompatiblePack")
                .executes(ctx ->
                {
                    if (ClrwlConfigFabric.INSTANCE.alertIncompatiblePack)
                    {
                        ctx.getSource().sendFeedback(Component.translatable("command.colorwheel.alert_incompatible_pack.get.on"));
                    }
                    else
                    {
                        ctx.getSource().sendFeedback(Component.translatable("command.colorwheel.alert_incompatible_pack.get.off"));
                    }

                    return Command.SINGLE_SUCCESS;
                })
                .then(literal("on")
                        .executes(ctx ->
                        {
                            ClrwlConfigFabric.INSTANCE.alertIncompatiblePack = true;
                            ClrwlConfigFabric.INSTANCE.save();
                            ctx.getSource().sendFeedback(Component.translatable("command.colorwheel.alert_incompatible_pack.set.on"));

                            return Command.SINGLE_SUCCESS;
                        }))
                .then(literal("off")
                        .executes(ctx ->
                        {
                            ClrwlConfigFabric.INSTANCE.alertIncompatiblePack = false;
                            ClrwlConfigFabric.INSTANCE.save();
                            ctx.getSource().sendFeedback(Component.translatable("command.colorwheel.alert_incompatible_pack.set.off"));

                            return Command.SINGLE_SUCCESS;
                        })));

        command.then(literal("alertBrokenPack")
                .executes(ctx ->
                {
                    if (ClrwlConfigFabric.INSTANCE.alertBrokenPack)
                    {
                        ctx.getSource().sendFeedback(Component.translatable("command.colorwheel.alert_broken_pack.get.on"));
                    }
                    else
                    {
                        ctx.getSource().sendFeedback(Component.translatable("command.colorwheel.alert_broken_pack.get.off"));
                    }

                    return Command.SINGLE_SUCCESS;
                })
                .then(literal("on")
                        .executes(ctx ->
                        {
                            ClrwlConfigFabric.INSTANCE.alertBrokenPack = true;
                            ClrwlConfigFabric.INSTANCE.save();
                            ctx.getSource().sendFeedback(Component.translatable("command.colorwheel.alert_broken_pack.set.on"));

                            return Command.SINGLE_SUCCESS;
                        }))
                .then(literal("off")
                        .executes(ctx ->
                        {
                            ClrwlConfigFabric.INSTANCE.alertBrokenPack = false;
                            ClrwlConfigFabric.INSTANCE.save();
                            ctx.getSource().sendFeedback(Component.translatable("command.colorwheel.alert_broken_pack.set.off"));

                            return Command.SINGLE_SUCCESS;
                        })));

        dispatcher.register(command);
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> literal(String name)
    {
        //? if >=26.1 {
        /*return ClientCommands.literal(name);
        *///?} else {
        return ClientCommandManager.literal(name);
        //?}
    }

    private static <T> RequiredArgumentBuilder<FabricClientCommandSource, T> argument(String name, ArgumentType<T> type)
    {
        //? if >=26.1 {
        /*return ClientCommands.argument(name, type);
        *///?} else {
        return ClientCommandManager.argument(name, type);
        //?}
    }
}
