package org.zhw.offlineskins;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * Texts from plugins/OfflineSkins/lang/messages_&lt;language&gt;.yml in MiniMessage format.
 * Keys missing from an old file fall back to the copy bundled in the jar.
 */
final class Messages {

    static final List<String> BUNDLED = List.of("en", "es");
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final OfflineSkins plugin;
    private YamlConfiguration lang = new YamlConfiguration();

    Messages(OfflineSkins plugin) {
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

    /** For item names and lore: without this Minecraft shows them in italics. */
    Component item(String key, Object... placeholders) {
        return get(key, placeholders).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    List<Component> lines(String key, Object... placeholders) {
        TagResolver resolver = resolver(placeholders);
        return lang.getStringList(key).stream()
                .map(line -> MINI.deserialize(line, resolver).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE))
                .toList();
    }

    void send(CommandSender sender, String key, Object... placeholders) {
        if (lang.isList(key)) {
            lines(key, placeholders).forEach(sender::sendMessage);
        } else {
            sender.sendMessage(get(key, placeholders));
        }
    }

    void send(CommandSender sender, IOException error) {
        if (error instanceof SkinException skin) {
            send(sender, skin.key, skin.placeholders);
        } else {
            send(sender, "error.network", "error", String.valueOf(error.getMessage()));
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
