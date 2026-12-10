package org.zhw.offlineskins;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import org.bukkit.entity.Player;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Asks Modrinth for the newest version built for this server's Minecraft version
 * (1.21.1 and 26.3 are separate lines) and tells admins when they join.
 */
final class UpdateChecker {

    static final String PROJECT = "offline-skins";

    private final OfflineSkins plugin;
    private volatile String latest;

    UpdateChecker(OfflineSkins plugin) {
        this.plugin = plugin;
    }

    void check() {
        if (!plugin.getConfig().getBoolean("update-checker", true)) {
            latest = null;
            return;
        }
        String current = plugin.getPluginMeta().getVersion();
        String gameVersions = URLEncoder.encode("[\"" + plugin.getServer().getMinecraftVersion() + "\"]", StandardCharsets.UTF_8);
        plugin.skins().executor.execute(() -> {
            try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()) {
                HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.modrinth.com/v2/project/" + PROJECT + "/version?game_versions=" + gameVersions))
                        .timeout(Duration.ofSeconds(15))
                        .header("User-Agent", plugin.userAgent())
                        .GET().build();
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200) return; // not published yet, or Modrinth is down
                JsonArray versions = JsonParser.parseString(response.body()).getAsJsonArray();
                if (versions.isEmpty()) return;
                String newest = versions.get(0).getAsJsonObject().get("version_number").getAsString();
                if (isNewer(newest, current)) {
                    latest = newest;
                    plugin.getLogger().warning("OfflineSkins " + newest + " is available (you have " + current + "): https://modrinth.com/plugin/" + PROJECT);
                }
            } catch (Exception e) {
                plugin.getLogger().fine("Update check failed: " + e.getMessage());
            }
        });
    }

    void notify(Player player) {
        String version = latest;
        if (version != null && player.hasPermission(OfflineSkins.PERM_ADMIN)) {
            plugin.messages().send(player, "update.available", "version", version, "current", plugin.getPluginMeta().getVersion());
        }
    }

    /**
     * Compares the plugin part of two versions ("1.10.0" > "1.9.2").
     * Anything after '-' or '+' ("-beta", "+1.21.1") is ignored.
     */
    static boolean isNewer(String candidate, String current) {
        String[] a = candidate.replaceFirst("[-+].*", "").split("[^0-9]+"), b = current.replaceFirst("[-+].*", "").split("[^0-9]+");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length && !a[i].isEmpty() ? Integer.parseInt(a[i]) : 0;
            int y = i < b.length && !b[i].isEmpty() ? Integer.parseInt(b[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }
}
