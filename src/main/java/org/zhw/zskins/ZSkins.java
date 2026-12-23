package org.zhw.zskins;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.zhw.zskins.MineSkinClient.Textures;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Plugin entry point: loads the config, wires the other classes together, applies skins when players
 * log in (from the signature cache, before they spawn) and runs every skin change with its cooldown.
 */
public final class ZSkins extends JavaPlugin implements Listener {

    static final String PERM_USE = "zskins.use";
    static final String PERM_ADMIN = "zskins.admin";
    static final String PERM_BYPASS = "zskins.bypass.cooldown";

    /** A skin change that runs off the main thread. Returning null removes the skin. */
    interface SkinAction {
        Textures run() throws IOException, InterruptedException;
    }

    private final Map<UUID, Long> lastChange = new ConcurrentHashMap<>();
    private final Map<UUID, Textures> loaded = new ConcurrentHashMap<>();
    private final Set<UUID> pendingGeneration = ConcurrentHashMap.newKeySet();
    private final Set<UUID> withoutSkin = ConcurrentHashMap.newKeySet();
    private Messages messages;
    private SkinHistory history;
    private SkinService skins;
    private UpdateChecker updates;

    @Override
    public void onEnable() {
        migrateLegacyFolder();
        saveDefaultConfig();
        getConfig().options().copyDefaults(true); // adds keys from newer versions to an old config.yml
        saveConfig();

        messages = new Messages(this);
        messages.load();
        history = new SkinHistory(() -> skins.root(), () -> getConfig().getInt("history-size", 18), getLogger());
        skins = new SkinService(this, new MineSkinClient(userAgent(), () -> getConfig().getString("mineskin-api-key", "")), history);
        updates = new UpdateChecker(this);
        updates.check();

        if (getConfig().getString("mineskin-api-key", "").isBlank()) {
            getLogger().info("No mineskin-api-key set: links work, but MineSkin allows fewer skins per minute. Get one at https://account.mineskin.org/keys");
        }
        getLogger().info("Skins folder: " + skins.root().resolve("skins").toAbsolutePath());

        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(new SkinMenu.Clicks(), this);
        new SkinCommands(this).register();
    }

    @Override
    public void onDisable() {
        if (skins != null) skins.executor.shutdownNow();
    }

    void reload() {
        reloadConfig();
        messages.load();
        updates.check();
    }

    Messages messages() {
        return messages;
    }

    SkinHistory history() {
        return history;
    }

    SkinService skins() {
        return skins;
    }

    String userAgent() {
        return "zSkins/" + getDescription().getVersion() + " (+https://modrinth.com/plugin/" + UpdateChecker.PROJECT + ")";
    }

    long cooldownLeft(UUID id) {
        long cooldownMs = getConfig().getLong("cooldown-seconds", 300) * 1000;
        return lastChange.getOrDefault(id, 0L) + cooldownMs - System.currentTimeMillis();
    }

    /**
     * Runs a skin change off the main thread and applies the result.
     * The cooldown is only spent when the change works: a typo shouldn't cost the player a 5-minute wait.
     */
    void changeSkin(CommandSender sender, Player target, boolean checkCooldown, String successKey, SkinAction action) {
        UUID id = target.getUniqueId();
        if (checkCooldown && !sender.hasPermission(PERM_BYPASS)) {
            long left = cooldownLeft(id);
            if (left > 0) {
                messages.send(sender, "skin.cooldown", "seconds", left / 1000 + 1);
                return;
            }
            lastChange.put(id, System.currentTimeMillis());
        }
        messages.send(sender, "skin.processing", "player", target.getName());
        skins.executor.execute(() -> {
            try {
                Textures textures = action.run();
                skins.apply(target, textures);
                messages.send(sender, successKey, "player", target.getName());
                if (sender != target) messages.send(target, successKey, "player", target.getName());
            } catch (IOException e) {
                if (checkCooldown) lastChange.remove(id);
                messages.send(sender, e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    // Reads the skin off the main thread; onLogin puts it on.
    @EventHandler(priority = EventPriority.HIGH)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        try {
            Textures textures = skins.load(event.getName(), false);
            if (textures != null) {
                loaded.put(event.getUniqueId(), textures);
            } else if (skins.hasSkin(event.getName())) {
                pendingGeneration.add(event.getUniqueId()); // new PNG left by an admin: signed after joining
            } else {
                withoutSkin.add(event.getUniqueId());
            }
        } catch (IOException e) {
            getLogger().warning("Could not load " + event.getName() + "'s skin: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // Applied before the player spawns: they join already wearing it and nobody needs a refresh.
    @EventHandler(priority = EventPriority.HIGH)
    public void onLogin(PlayerLoginEvent event) {
        Textures textures = loaded.remove(event.getPlayer().getUniqueId());
        if (textures != null) PlayerProfiles.setTextures(event.getPlayer(), textures.value(), textures.signature());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (pendingGeneration.remove(id)) {
            changeSkin(player, player, false, "skin.applied", () -> skins.reload(player.getName()));
        }
        if (withoutSkin.remove(id) && getConfig().getBoolean("join-hint", true)) messages.send(player, "skin.join-hint");
        updates.notify(player);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pendingGeneration.remove(event.getPlayer().getUniqueId());
        withoutSkin.remove(event.getPlayer().getUniqueId());
    }

    /** Earlier names of the plugin: their folder is moved here so servers keep their skins. */
    private void migrateLegacyFolder() {
        Path target = getDataFolder().toPath();
        for (String legacyName : List.of("OfflineSkins", "KZSSkins")) {
            Path legacy = target.resolveSibling(legacyName);
            if (!Files.isDirectory(legacy) || Files.exists(target)) continue;
            try {
                Files.move(legacy, target);
                getLogger().info("Moved plugins/" + legacyName + " to plugins/zSkins");
            } catch (IOException e) {
                getLogger().warning("Could not move plugins/" + legacyName + ": " + e.getMessage());
            }
        }
    }
}
