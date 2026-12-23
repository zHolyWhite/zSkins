package org.zhw.zskins;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.md_5.bungee.chat.ComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * Texts from plugins/zSkins/lang/messages_&lt;language&gt;.yml in MiniMessage format.
 * Keys missing from an old file fall back to the copy bundled in the jar.
 */
final class Messages {

    static final List<String> BUNDLED = List.of("en", "es");
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder().hexColors().useUnusualXRepeatedCharacterHexFormat().build();

    private final ZSkins plugin;
    private YamlConfiguration lang = new YamlConfiguration();

    Messages(ZSkins plugin) {
        this.plugin = plugin;
    }

    void load() {
        for (String code : BUNDLED) {
            String path = "lang/messages_" + code + ".yml";
            if (!new File(plugin.getDataFolder(), path).exists()) plugin.saveResource(path, false);
        }
        String code = plugin.getConfig().getString("language", "en").toLowerCase(Locale.ROOT);
        File file = new File(plugin.getDataFolder(), "lang/messages_" + code + ".yml");
        if (!file.exists()) {
            plugin.getLogger().warning("lang/messages_" + code + ".yml not found, using English");
            code = "en";
            file = new File(plugin.getDataFolder(), "lang/messages_en.yml");
        }
        lang = YamlConfiguration.loadConfiguration(file);

        String bundled = "lang/messages_" + (BUNDLED.contains(code) ? code : "en") + ".yml";
        try (InputStream in = plugin.getResource(bundled)) {
            if (in == null) return;
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                lang.setDefaults(YamlConfiguration.loadConfiguration(reader));
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Could not read " + bundled + ": " + e.getMessage());
        }
    }

    Component get(String key, Object... placeholders) {
        String raw = lang.getString(key);
        return MINI.deserialize(raw == null ? key : raw, resolver(placeholders));
    }

    /** For item names, lore and menu titles: Spigot only takes them as text with § codes. */
    String item(String key, Object... placeholders) {
        return LEGACY.serialize(get(key, placeholders));
    }

    List<String> itemLines(String key, Object... placeholders) {
        return lines(key, placeholders).stream().map(LEGACY::serialize).toList();
    }

    private List<Component> lines(String key, Object... placeholders) {
        TagResolver resolver = resolver(placeholders);
        return lang.getStringList(key).stream()
                .map(line -> MINI.deserialize(line, resolver))
                .toList();
    }

    void send(CommandSender sender, String key, Object... placeholders) {
        if (lang.isList(key)) {
            lines(key, placeholders).forEach(line -> send(sender, line));
        } else {
            send(sender, get(key, placeholders));
        }
    }

    void send(CommandSender sender, IOException error) {
        if (error instanceof SkinException skin) {
            send(sender, skin.key, skin.placeholders);
        } else {
            send(sender, "error.network", "error", String.valueOf(error.getMessage()));
        }
    }

    /** Players get real components (clickable links); the console only understands § codes. */
    private static void send(CommandSender sender, Component message) {
        if (sender instanceof Player player) {
            player.spigot().sendMessage(ComponentSerializer.parse(GsonComponentSerializer.gson().serialize(message)));
        } else {
            sender.sendMessage(LEGACY.serialize(message));
        }
    }

    // External values (names, links, MineSkin errors) are inserted unparsed so they can't inject formatting.
    private TagResolver resolver(Object[] placeholders) {
        TagResolver.Builder builder = TagResolver.builder()
                .resolver(Placeholder.parsed("prefix", lang.getString("prefix", "")));
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            String name = String.valueOf(placeholders[i]);
            Object value = placeholders[i + 1];
            builder.resolver(value instanceof Component component
                    ? Placeholder.component(name, component)
                    : Placeholder.unparsed(name, String.valueOf(value)));
        }
        return builder.build();
    }
}
