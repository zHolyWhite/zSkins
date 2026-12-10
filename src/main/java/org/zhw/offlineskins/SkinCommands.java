package org.zhw.offlineskins;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.zhw.offlineskins.SkinService.Info;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * Player: /skin [name or link [slim|classic]] | update | clear | help | menu  (alias /skins)
 * Admin:  /offlineskins set|update|clear|info|cooldown|reload  (alias /oskins)
 */
final class SkinCommands {

    private static final String INPUT = "name or link";

    private final OfflineSkins plugin;

    SkinCommands(OfflineSkins plugin) {
        this.plugin = plugin;
    }

    void register() {
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            event.registrar().register(playerCommand(), "Change your skin: /skin <premium name or link>", List.of("skins"));
            event.registrar().register(adminCommand(), "OfflineSkins administration", List.of("oskins"));
        });
    }

    private LiteralCommandNode<CommandSourceStack> playerCommand() {
        return Commands.literal("skin")
                .requires(s -> s.getSender() instanceof Player && s.getSender().hasPermission(OfflineSkins.PERM_USE))
                .executes(ctx -> openMenu(player(ctx)))
                .then(Commands.literal("menu").executes(ctx -> openMenu(player(ctx))))
                .then(Commands.literal("help").executes(ctx -> {
                    plugin.messages().send(ctx.getSource().getSender(), "help");
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("update").executes(ctx -> {
                    Player player = player(ctx);
                    plugin.changeSkin(player, player, true, "skin.applied", () -> plugin.skins().reload(player.getName()));
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("clear").executes(ctx -> {
                    Player player = player(ctx);
                    clear(player, player, true);
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.argument(INPUT, StringArgumentType.greedyString())
                        .suggests(this::suggestInput)
                        .executes(ctx -> {
                            Player player = player(ctx);
                            String input = StringArgumentType.getString(ctx, INPUT);
                            plugin.changeSkin(player, player, true, "skin.applied", () -> plugin.skins().set(player.getName(), input));
                            return Command.SINGLE_SUCCESS;
                        }))
                .build();
    }

    private LiteralCommandNode<CommandSourceStack> adminCommand() {
        return Commands.literal("offlineskins")
                .requires(s -> s.getSender().hasPermission(OfflineSkins.PERM_ADMIN))
                .executes(ctx -> {
                    plugin.messages().send(ctx.getSource().getSender(), "admin-help");
                    return Command.SINGLE_SUCCESS;
                })
                .then(Commands.literal("set").then(Commands.argument("player", ArgumentTypes.player())
                        .then(Commands.argument(INPUT, StringArgumentType.greedyString())
                                .suggests(this::suggestInput)
                                .executes(ctx -> {
                                    Player target = target(ctx);
                                    String input = StringArgumentType.getString(ctx, INPUT);
                                    plugin.changeSkin(ctx.getSource().getSender(), target, false, "skin.applied", () -> plugin.skins().set(target.getName(), input));
                                    return Command.SINGLE_SUCCESS;
                                }))))
                .then(Commands.literal("update").then(Commands.argument("player", ArgumentTypes.player()).executes(ctx -> {
                    Player target = target(ctx);
                    plugin.changeSkin(ctx.getSource().getSender(), target, false, "skin.applied", () -> plugin.skins().reload(target.getName()));
                    return Command.SINGLE_SUCCESS;
                })))
                .then(Commands.literal("clear").then(Commands.argument("player", ArgumentTypes.player()).executes(ctx -> {
                    clear(ctx.getSource().getSender(), target(ctx), false);
                    return Command.SINGLE_SUCCESS;
                })))
                .then(Commands.literal("info").then(Commands.argument("player", ArgumentTypes.player()).executes(ctx -> {
                    info(ctx.getSource().getSender(), target(ctx));
                    return Command.SINGLE_SUCCESS;
                })))
                .then(Commands.literal("cooldown").then(Commands.argument("seconds", IntegerArgumentType.integer(0)).executes(ctx -> {
                    int seconds = IntegerArgumentType.getInteger(ctx, "seconds");
                    plugin.getConfig().set("cooldown-seconds", seconds);
                    plugin.saveConfig();
                    plugin.messages().send(ctx.getSource().getSender(), "admin.cooldown-set", "seconds", seconds);
                    return Command.SINGLE_SUCCESS;
                })))
                .then(Commands.literal("reload").executes(ctx -> {
                    plugin.reload();
                    plugin.messages().send(ctx.getSource().getSender(), "admin.reloaded");
                    return Command.SINGLE_SUCCESS;
                }))
                .build();
    }

    private int openMenu(Player player) {
        SkinMenu.open(plugin, player);
        return Command.SINGLE_SUCCESS;
    }

    private void clear(CommandSender sender, Player target, boolean checkCooldown) {
        plugin.changeSkin(sender, target, checkCooldown, "skin.cleared", () -> {
            plugin.skins().clear(target.getName());
            return null;
        });
    }

    private void info(CommandSender sender, Player target) {
        plugin.skins().executor.execute(() -> {
            try {
                Messages messages = plugin.messages();
                Info info = plugin.skins().info(target.getName());
                long cooldown = plugin.cooldownLeft(target.getUniqueId());
                messages.send(sender, "admin.info",
                        "player", target.getName(),
                        "file", messages.get(info.hasFile() ? "admin.answer-yes" : "admin.answer-no"),
                        "variant", info.variant() == null ? messages.get("admin.unknown") : messages.get("variant." + info.variant()),
                        "source", info.last() == null ? messages.get("admin.unknown") : SkinMenu.source(messages, info.last().source()),
                        "date", info.last() == null ? messages.get("admin.unknown") : SkinMenu.DATE.format(Instant.ofEpochMilli(info.last().time())),
                        "cooldown", cooldown > 0 ? (cooldown / 1000 + 1) + "s" : messages.get("admin.ready"));
            } catch (IOException e) {
                plugin.messages().send(sender, e);
            }
        });
    }

    /** Suggests online players (to copy their skin) and the arms keyword once a link is typed. */
    private CompletableFuture<Suggestions> suggestInput(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        String typed = builder.getRemaining();
        String lower = typed.toLowerCase(Locale.ROOT);
        if (!typed.contains(" ")) {
            for (Player online : plugin.getServer().getOnlinePlayers()) {
                if (online.getName().toLowerCase(Locale.ROOT).startsWith(lower)) builder.suggest(online.getName());
            }
            if ("https://".startsWith(lower)) builder.suggest("https://");
        } else if (typed.indexOf(' ') == typed.lastIndexOf(' ')) {
            String first = typed.substring(0, typed.indexOf(' ') + 1);
            for (String variant : List.of("slim", "classic")) {
                if ((first + variant).toLowerCase(Locale.ROOT).startsWith(lower)) builder.suggest(first + variant);
            }
        }
        return builder.buildFuture();
    }

    private static Player player(CommandContext<CommandSourceStack> ctx) {
        return (Player) ctx.getSource().getSender();
    }

    private static Player target(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        return ctx.getArgument("player", PlayerSelectorArgumentResolver.class).resolve(ctx.getSource()).getFirst();
    }
}
