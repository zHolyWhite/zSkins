package org.zhw.offlineskins;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.zhw.offlineskins.MineSkinClient.Textures;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class OfflineSkins extends JavaPlugin implements Listener {

    private final Map<UUID, Long> lastChange = new ConcurrentHashMap<>();
    private final Set<UUID> pendingGeneration = ConcurrentHashMap.newKeySet();
    private final Set<UUID> withoutSkin = ConcurrentHashMap.newKeySet();
    private SkinService skins;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        skins = new SkinService(this, new MineSkinClient(userAgent(), () -> getConfig().getString("mineskin-api-key", "")));
        if (getConfig().getString("mineskin-api-key", "").isBlank()) {
            getLogger().warning("Sin mineskin-api-key: funciona, pero con menos skins por minuto. Consigue una en https://account.mineskin.org/keys");
        }
        getLogger().info("Skins en: " + skins.root().resolve("skins").toAbsolutePath());
        getServer().getPluginManager().registerEvents(this, this);
        registerCommands();
    }

    @Override
    public void onDisable() {
        if (skins != null) skins.executor.shutdownNow();
    }

    String userAgent() {
        return "OfflineSkins/" + getPluginMeta().getVersion();
    }

    // Se aplica antes de entrar: el jugador aparece ya con su skin y no hay que reenviarlo a nadie.
    @EventHandler(priority = EventPriority.HIGH)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        try {
            Textures textures = skins.load(event.getName(), false);
            if (textures != null) {
                PlayerProfile profile = event.getPlayerProfile();
                profile.setProperty(new ProfileProperty("textures", textures.value(), textures.signature()));
                event.setPlayerProfile(profile);
            } else if (skins.hasSkin(event.getName())) {
                pendingGeneration.add(event.getUniqueId()); // PNG nuevo sin firmar: se genera al entrar
            } else {
                withoutSkin.add(event.getUniqueId());
            }
        } catch (IOException e) {
            getLogger().warning("No se pudo cargar la skin de " + event.getName() + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (pendingGeneration.remove(player.getUniqueId())) changeSkin(player, player, null, false);
        if (withoutSkin.remove(player.getUniqueId())) help(player);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pendingGeneration.remove(event.getPlayer().getUniqueId());
        withoutSkin.remove(event.getPlayer().getUniqueId());
    }

    /** input == null: vuelve a leer skins/&lt;nombre&gt;.png. Si no, nombre premium o enlace que reemplaza la imagen. */
    private int changeSkin(CommandSender sender, Player target, String input, boolean checkCooldown) {
        UUID id = target.getUniqueId();
        if (checkCooldown && !sender.hasPermission("kzss.bypass.cooldown")) {
            long cooldownMs = getConfig().getLong("cooldown-seconds", 300) * 1000;
            long left = lastChange.getOrDefault(id, 0L) + cooldownMs - System.currentTimeMillis();
            if (left > 0) {
                send(sender, NamedTextColor.RED, "Espera " + (left / 1000 + 1) + "s para volver a cambiar tu skin.");
                return 0;
            }
            lastChange.put(id, System.currentTimeMillis());
        }
        send(sender, NamedTextColor.GRAY, "Procesando skin de " + target.getName() + "...");
        skins.executor.execute(() -> {
            try {
                Textures textures = input == null ? skins.load(target.getName(), true) : skins.set(target.getName(), input);
                if (textures == null) {
                    lastChange.remove(id);
                    send(sender, NamedTextColor.RED, target.getName() + " todavía no tiene skin guardada.");
                    help(sender);
                    return;
                }
                skins.apply(target, textures);
                send(sender, NamedTextColor.GREEN, "Skin de " + target.getName() + " actualizada.");
            } catch (IOException e) {
                lastChange.remove(id); // un error no debe costarle el cooldown al jugador
                send(sender, NamedTextColor.RED, e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        return Command.SINGLE_SUCCESS;
    }

    private void registerCommands() {
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            Commands commands = event.registrar();

            commands.register(Commands.literal("skin")
                    .requires(s -> s.getSender() instanceof Player && s.getSender().hasPermission("kzss.use"))
                    .executes(ctx -> {
                        help(ctx.getSource().getSender());
                        return Command.SINGLE_SUCCESS;
                    })
                    .then(Commands.literal("update").executes(ctx -> {
                        Player player = (Player) ctx.getSource().getSender();
                        return changeSkin(player, player, null, true);
                    }))
                    .then(Commands.argument("nombre o enlace", StringArgumentType.greedyString()).executes(ctx -> {
                        Player player = (Player) ctx.getSource().getSender();
                        return changeSkin(player, player, StringArgumentType.getString(ctx, "nombre o enlace"), true);
                    }))
                    .build(), "Cambia tu skin: /skin <nombre premium o enlace>");

            commands.register(Commands.literal("kzss")
                    .requires(s -> s.getSender().hasPermission("kzss.admin"))
                    .then(Commands.literal("update").then(Commands.argument("jugador", ArgumentTypes.player()).executes(ctx -> {
                        Player target = ctx.getArgument("jugador", PlayerSelectorArgumentResolver.class).resolve(ctx.getSource()).getFirst();
                        return changeSkin(ctx.getSource().getSender(), target, null, false);
                    })))
                    .then(Commands.literal("set").then(Commands.argument("jugador", ArgumentTypes.player())
                            .then(Commands.argument("nombre o enlace", StringArgumentType.greedyString()).executes(ctx -> {
                                Player target = ctx.getArgument("jugador", PlayerSelectorArgumentResolver.class).resolve(ctx.getSource()).getFirst();
                                return changeSkin(ctx.getSource().getSender(), target, StringArgumentType.getString(ctx, "nombre o enlace"), false);
                            }))))
                    .then(Commands.literal("cooldown").then(Commands.argument("segundos", IntegerArgumentType.integer(0)).executes(ctx -> {
                        int seconds = IntegerArgumentType.getInteger(ctx, "segundos");
                        getConfig().set("cooldown-seconds", seconds);
                        saveConfig();
                        send(ctx.getSource().getSender(), NamedTextColor.GREEN, "Cooldown de skins: " + seconds + "s (guardado en config.yml).");
                        return Command.SINGLE_SUCCESS;
                    })))
                    .then(Commands.literal("reload").executes(ctx -> {
                        reloadConfig();
                        send(ctx.getSource().getSender(), NamedTextColor.GREEN, "KZSSkins recargado.");
                        return Command.SINGLE_SUCCESS;
                    }))
                    .build(), "Administración de KZSSkins");
        });
    }

    private static void help(CommandSender sender) {
        send(sender, NamedTextColor.GOLD, "Ponte una skin con /skin <nombre o enlace>:");
        send(sender, NamedTextColor.YELLOW, " /skin Notch  → copia la skin de un jugador premium");
        send(sender, NamedTextColor.YELLOW, " /skin https://namemc.com/skin/...  → NameMC, Skindex o un .png directo");
        send(sender, NamedTextColor.YELLOW, " /skin update  → recarga la skin que un admin te dejó en el servidor");
    }

    // Texto plano a propósito: los mensajes de error externos no deben interpretarse como formato.
    private static void send(CommandSender sender, NamedTextColor color, String message) {
        sender.sendMessage(Component.text(message, color));
    }
}
