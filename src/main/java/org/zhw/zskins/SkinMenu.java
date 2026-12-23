package org.zhw.zskins;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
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
import org.jetbrains.annotations.NotNull;
import org.zhw.zskins.MineSkinClient.Textures;
import org.zhw.zskins.SkinHistory.Entry;

import java.io.IOException;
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
        this.inventory = Bukkit.createInventory(this, SIZE, messages.get("menu.title"));

        for (int i = 0; i < shown.size() && i < SkinHistory.MAX_ENTRIES; i++) {
            Shown s = shown.get(i);
            hashBySlot.put(i, s.entry().hash());
            inventory.setItem(i, entryItem(messages, i + 1, s, s.entry().hash().equals(currentHash)));
        }
        if (shown.isEmpty()) inventory.setItem(22, item(Material.PAPER, messages.item("menu.empty.name"), messages.lines("menu.empty.lore")));

        ItemStack filler = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        filler.editMeta(meta -> meta.displayName(Component.text(" ")));
        for (int slot = 36; slot < SIZE; slot++) inventory.setItem(slot, filler);

        ItemStack current = head(player.getPlayerProfile());
        current.editMeta(meta -> {
            meta.displayName(messages.item("menu.current.name", "player", player.getName()));
            meta.lore(messages.lines(currentHash != null ? "menu.current.with-skin" : "menu.current.without-skin"));
        });
        inventory.setItem(SLOT_CURRENT, current);
        inventory.setItem(SLOT_HELP, item(Material.BOOK, messages.item("menu.help.name"), messages.lines("menu.help.lore")));
        inventory.setItem(SLOT_CLEAR, item(Material.BARRIER, messages.item("menu.clear.name"), messages.lines("menu.clear.lore")));
        inventory.setItem(SLOT_RELOAD, item(Material.RECOVERY_COMPASS, messages.item("menu.reload.name"), messages.lines("menu.reload.lore")));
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
                player.getScheduler().run(plugin, task -> player.openInventory(new SkinMenu(plugin, player, shown, currentHash).inventory), null);
            } catch (IOException e) {
                plugin.messages().send(player, e);
            }
        });
    }

    @Override
    public @NotNull Inventory getInventory() {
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
        PlayerProfile profile = Bukkit.createProfile(UUID.nameUUIDFromBytes(entry.hash().getBytes(StandardCharsets.UTF_8)), "skin");
        profile.setProperty(new ProfileProperty("textures", shown.textures().value(), shown.textures().signature()));
        ItemStack head = head(profile);

        List<Component> lore = new ArrayList<>();
        if (current) lore.add(messages.item("menu.entry.current"));
        if (entry.favorite()) lore.add(messages.item("menu.entry.favorite"));
        lore.addAll(messages.lines("menu.entry.lore",
                "source", source(messages, entry.source()),
                "variant", messages.get("variant." + SkinService.variantOf(shown.textures())),
                "date", DATE.format(Instant.ofEpochMilli(entry.time()))));
        head.editMeta(meta -> {
            meta.displayName(messages.item("menu.entry.name", "number", number));
            meta.lore(lore);
            if (current || entry.favorite()) {
                meta.addEnchant(Enchantment.LUCK, 1, true); // only for the glint
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            }
        });
        return head;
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

    private static ItemStack head(PlayerProfile profile) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        head.editMeta(SkullMeta.class, meta -> meta.setPlayerProfile(profile));
        return head;
    }

    private static ItemStack item(Material material, Component name, List<Component> lore) {
        ItemStack item = new ItemStack(material);
        item.editMeta((Consumer<ItemMeta>) meta -> {
            meta.displayName(name);
            meta.lore(lore);
        });
        return item;
    }

    /** Cancels every click and drag inside the menu and forwards top-inventory clicks to it. */
    static final class Clicks implements Listener {

        @EventHandler(ignoreCancelled = true)
        public void onClick(InventoryClickEvent event) {
            if (!(event.getInventory().getHolder(false) instanceof SkinMenu menu)) return;
            event.setCancelled(true);
            if (event.getClickedInventory() == menu.inventory && event.getWhoClicked() instanceof Player player) {
                menu.click(player, event.getSlot(), event.getClick());
            }
        }

        @EventHandler(ignoreCancelled = true)
        public void onDrag(InventoryDragEvent event) {
            if (event.getInventory().getHolder(false) instanceof SkinMenu) event.setCancelled(true);
        }
    }
}
