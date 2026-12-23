package org.zhw.zskins;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.StringUtil;
import org.zhw.zskins.SkinService.Info;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Player: /skin [name or link [slim|classic]] | update | clear | help | menu  (alias /skins)
 * Admin:  /zskins set|update|clear|info|cooldown|reload
 */
final class SkinCommands implements TabExecutor {

    private static final List<String> PLAYER_ACTIONS = List.of("menu", "help", "update", "clear");
    private static final List<String> ADMIN_ACTIONS = List.of("set", "update", "clear", "info", "cooldown", "reload");

    private final ZSkins plugin;

    SkinCommands(ZSkins plugin) {
        this.plugin = plugin;
    }

    // The commands and their permissions are declared in plugin.yml.
    void register() {
        plugin.getCommand("skin").setExecutor(this);
        plugin.getCommand("zskins").setExecutor(this);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equals("skin") && sender instanceof Player player) {
            playerCommand(player, String.join(" ", args));
        } else if (sender.hasPermission(ZSkins.PERM_ADMIN)) { // the console has no skin: /skin shows it the admin help
            adminCommand(sender, command.getName().equals("skin") ? new String[0] : args);
        }
        return true;
    }

    private void playerCommand(Player player, String input) {
        switch (input) {
            case "", "menu" -> SkinMenu.open(plugin, player);
            case "help" -> plugin.messages().send(player, "help");
            case "update" -> plugin.changeSkin(player, player, true, "skin.applied", () -> plugin.skins().reload(player.getName()));
            case "clear" -> clear(player, player, true);
            default -> plugin.changeSkin(player, player, true, "skin.applied", () -> plugin.skins().set(player.getName(), input));
        }
    }

    private void adminCommand(CommandSender sender, String[] args) {
        String action = args.length == 0 ? "" : args[0];
        if (action.equals("reload") && args.length == 1) {
            plugin.reload();
            plugin.messages().send(sender, "admin.reloaded");
        } else if (action.equals("cooldown") && args.length == 2 && args[1].matches("\\d{1,9}")) {
            int seconds = Integer.parseInt(args[1]);
            plugin.getConfig().set("cooldown-seconds", seconds);
            plugin.saveConfig();
            plugin.messages().send(sender, "admin.cooldown-set", "seconds", seconds);
        } else if (action.equals("set") && args.length > 2) {
            Player target = target(sender, args[1]);
            if (target == null) return;
            String input = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
            plugin.changeSkin(sender, target, false, "skin.applied", () -> plugin.skins().set(target.getName(), input));
        } else if (List.of("update", "clear", "info").contains(action) && args.length == 2) {
            Player target = target(sender, args[1]);
            if (target == null) return;
            switch (action) {
                case "update" -> plugin.changeSkin(sender, target, false, "skin.applied", () -> plugin.skins().reload(target.getName()));
                case "clear" -> clear(sender, target, false);
                default -> info(sender, target);
            }
        } else {
            plugin.messages().send(sender, "admin-help");
        }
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

    /** An online player by name or selector (@p, @s...). Otherwise tells the sender why, in vanilla's words, and returns null. */
    private Player target(CommandSender sender, String text) {
        List<Entity> found;
        try {
            found = plugin.getServer().selectEntities(sender, text);
        } catch (IllegalArgumentException e) {
            found = List.of();
        }
        if (found.size() == 1 && found.get(0) instanceof Player player) return player;
        String error = found.size() > 1 ? "argument.player.toomany" : "argument.entity.notfound.player";
        sender.sendMessage(Component.translatable(error, NamedTextColor.RED));
        return null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> online = plugin.getServer().getOnlinePlayers().stream().map(Player::getName).toList();
        return suggest(command.getName().equals("zskins"), args, online);
    }

    /** Suggests actions, online players (to copy their skin) and the arms keyword once a link is typed. */
    static List<String> suggest(boolean admin, String[] args, List<String> online) {
        List<String> options = new ArrayList<>();
        int input = admin ? 2 : 0; // where <name or link> starts
        int last = args.length - 1;
        if (last == 0) options.addAll(admin ? ADMIN_ACTIONS : PLAYER_ACTIONS);
        if (admin && last == 1 && List.of("set", "update", "clear", "info").contains(args[0])) options.addAll(online);
        if (!admin || args[0].equals("set")) {
            if (last == input) {
                options.addAll(online);
                options.add("https://");
            } else if (last == input + 1 && (admin || !PLAYER_ACTIONS.contains(args[0]))) {
                options.addAll(List.of("slim", "classic"));
            }
        }
        return StringUtil.copyPartialMatches(args[last], options, new ArrayList<>());
    }
}
