package org.zhw.zskins;

import com.google.gson.JsonObject;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.profile.PlayerProfile;
import org.bukkit.profile.PlayerTextures;
import org.zhw.zskins.MineSkinClient.Textures;
import org.zhw.zskins.SkinHistory.Entry;

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * /skins: 6-row menu. Rows 1-4 hold the player's saved skins as heads, row 6 holds the actions.
 * Data is read off the main thread; the inventory is built and opened on the player's thread.
 */
final class SkinMenu implements InventoryHolder {

    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault());

    private static final int SIZE = 54;
    private static final int SLOT_CURRENT = 45;
    private static final int SLOT_HELP = 47;
    private static final int SLOT_CLEAR = 49;
    private static final int SLOT_RELOAD = 51;
    private static final int SLOT_CLOSE = 53;

    private record Shown(Entry entry, Textures textures) {}

    private final ZSkins plugin;
    private final Inventory inventory;
    private final Map<Integer, String> hashBySlot = new HashMap<>();

    private SkinMenu(ZSkins plugin, Player player, List<Shown> shown, String currentHash) {
        this.plugin = plugin;
        Messages messages = plugin.messages();
        this.inventory = Bukkit.createInventory(this, SIZE, messages.item("menu.title"));

        for (int i = 0; i < shown.size() && i < SkinHistory.MAX_ENTRIES; i++) {
            Shown s = shown.get(i);
            hashBySlot.put(i, s.entry().hash());
            inventory.setItem(i, entryItem(messages, i + 1, s, s.entry().hash().equals(currentHash)));
        }
        if (shown.isEmpty()) inventory.setItem(22, item(Material.PAPER, messages.item("menu.empty.name"), messages.itemLines("menu.empty.lore")));

        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int slot = 36; slot < SIZE; slot++) inventory.setItem(slot, filler);

        ItemStack current = head(meta -> {
            meta.setOwningPlayer(player);
            meta.setDisplayName(messages.item("menu.current.name", "player", player.getName()));
            meta.setLore(messages.itemLines(currentHash != null ? "menu.current.with-skin" : "menu.current.without-skin"));
        });
        inventory.setItem(SLOT_CURRENT, current);
        inventory.setItem(SLOT_HELP, item(Material.BOOK, messages.item("menu.help.name"), messages.itemLines("menu.help.lore")));
        inventory.setItem(SLOT_CLEAR, item(Material.BARRIER, messages.item("menu.clear.name"), messages.itemLines("menu.clear.lore")));
        inventory.setItem(SLOT_RELOAD, item(Material.RECOVERY_COMPASS, messages.item("menu.reload.name"), messages.itemLines("menu.reload.lore")));
        inventory.setItem(SLOT_CLOSE, item(Material.DARK_OAK_DOOR, messages.item("menu.close.name"), List.of()));
    }

    static void open(ZSkins plugin, Player player) {
        String name = player.getName();
        plugin.skins().executor.execute(() -> {
            try {
                List<Shown> shown = new ArrayList<>();
                for (Entry entry : plugin.history().sorted(name)) {
                    Textures textures = plugin.skins().cached(entry.hash());
                    if (textures != null) shown.add(new Shown(entry, textures));
                }
                String currentHash = plugin.skins().currentHash(name);
                plugin.getServer().getScheduler().runTask(plugin, () -> player.openInventory(new SkinMenu(plugin, player, shown, currentHash).inventory));
            } catch (IOException e) {
                plugin.messages().send(player, e);
            }
        });
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    private void click(Player player, int slot, ClickType click) {
        String hash = hashBySlot.get(slot);
        if (hash != null) {
            if (click.isShiftClick()) {
                edit(player, history -> history.remove(player.getName(), hash), "menu.removed");
            } else if (click.isRightClick()) {
                plugin.skins().executor.execute(() -> {
                    try {
                        boolean favorite = plugin.history().toggleFavorite(player.getName(), hash);
                        plugin.messages().send(player, favorite ? "menu.favorite-added" : "menu.favorite-removed");
                        open(plugin, player);
                    } catch (IOException e) {
                        plugin.messages().send(player, e);
                    }
                });
            } else {
                player.closeInventory();
                plugin.changeSkin(player, player, true, "skin.applied", () -> plugin.skins().useFromHistory(player.getName(), hash));
            }
            return;
        }
        switch (slot) {
            case SLOT_HELP -> {
                player.closeInventory();
                plugin.messages().send(player, "help");
            }
            case SLOT_CLEAR -> {
                player.closeInventory();
                plugin.changeSkin(player, player, true, "skin.cleared", () -> {
                    plugin.skins().clear(player.getName());
                    return null;
                });
            }
            case SLOT_RELOAD -> {
                player.closeInventory();
                plugin.changeSkin(player, player, true, "skin.applied", () -> plugin.skins().reload(player.getName()));
            }
            case SLOT_CLOSE -> player.closeInventory();
            default -> { }
        }
    }

    private interface HistoryEdit {
        void run(SkinHistory history) throws IOException;
    }

    private void edit(Player player, HistoryEdit edit, String doneKey) {
        plugin.skins().executor.execute(() -> {
            try {
                edit.run(plugin.history());
                plugin.messages().send(player, doneKey);
                open(plugin, player);
            } catch (IOException e) {
                plugin.messages().send(player, e);
            }
        });
    }

    private static ItemStack entryItem(Messages messages, int number, Shown shown, boolean current) {
        Entry entry = shown.entry();
        PlayerProfile profile = Bukkit.createPlayerProfile(UUID.nameUUIDFromBytes(entry.hash().getBytes(StandardCharsets.UTF_8)), "skin");
        PlayerTextures textures = profile.getTextures();
        try {
            JsonObject skin = SkinService.skinOf(shown.textures());
            if (skin != null) textures.setSkin(new URL(skin.get("url").getAsString()));
        } catch (IOException | RuntimeException e) {
            // A damaged cache file only costs this head its picture, not the whole menu.
        }
        profile.setTextures(textures);

        List<String> lore = new ArrayList<>();
        if (current) lore.add(messages.item("menu.entry.current"));
        if (entry.favorite()) lore.add(messages.item("menu.entry.favorite"));
        lore.addAll(messages.itemLines("menu.entry.lore",
                "source", source(messages, entry.source()),
                "variant", messages.get("variant." + SkinService.variantOf(shown.textures())),
                "date", DATE.format(Instant.ofEpochMilli(entry.time()))));
        return head(meta -> {
            meta.setOwnerProfile(profile);
            meta.setDisplayName(messages.item("menu.entry.name", "number", number));
            meta.setLore(lore);
            if (current || entry.favorite()) {
                meta.addEnchant(Enchantment.LUCK, 1, true); // only for the glint
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            }
        });
    }

    /** "premium:Notch" → "premium Notch" in the player's language. */
    static Component source(Messages messages, String source) {
        if (source == null) return messages.get("source.unknown");
        int colon = source.indexOf(':');
        String type = colon < 0 ? source : source.substring(0, colon);
        String value = colon < 0 ? "" : source.substring(colon + 1);
        if (value.length() > 48) value = value.substring(0, 45) + "...";
        return switch (type) {
            case "premium", "link", "copy", "file" -> messages.get("source." + type, "value", value);
            default -> messages.get("source.unknown");
        };
    }

    private static ItemStack head(Consumer<SkullMeta> edit) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        edit.accept(meta);
        head.setItemMeta(meta);
        return head;
    }

    private static ItemStack item(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(name);
        meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }

    /** Cancels every click and drag inside the menu and forwards top-inventory clicks to it. */
    static final class Clicks implements Listener {

        @EventHandler(ignoreCancelled = true)
        public void onClick(InventoryClickEvent event) {
            if (!(event.getInventory().getHolder() instanceof SkinMenu menu)) return;
            event.setCancelled(true);
            if (event.getRawSlot() >= 0 && event.getRawSlot() < SIZE && event.getWhoClicked() instanceof Player player) {
                menu.click(player, event.getSlot(), event.getClick());
            }
        }

        @EventHandler(ignoreCancelled = true)
        public void onDrag(InventoryDragEvent event) {
            if (event.getInventory().getHolder() instanceof SkinMenu) event.setCancelled(true);
        }
    }
}
