package org.zhw.zskins;

import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.biome.BiomeManager;
import org.bukkit.craftbukkit.v1_20_R1.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.List;

/**
 * The only class that uses Minecraft internals: Spigot has no API to change a player's own skin.
 * Written with Mojang names; the build renames them to Spigot's, which Spigot, Paper and Arclight understand.
 * Main thread only.
 */
final class PlayerProfiles {

    private PlayerProfiles() {}

    /** A null value removes the skin. Nobody sees the change until {@link #refresh}, except during login. */
    static void setTextures(Player player, String value, String signature) {
        PropertyMap properties = ((CraftPlayer) player).getProfile().getProperties();
        properties.removeAll("textures");
        if (value != null) properties.put("textures", new Property("textures", value, signature));
    }

    /** Re-sends the player to everyone who sees them, and to themselves. */
    static void refresh(Plugin plugin, Player player) {
        for (Player viewer : plugin.getServer().getOnlinePlayers()) {
            if (viewer.equals(player) || !viewer.canSee(player)) continue;
            viewer.hidePlayer(plugin, player);
            viewer.showPlayer(plugin, player);
        }
        refreshSelf(player);
    }

    // Clients only read their own skin again when they respawn, so they get a respawn packet
    // for the world they are already in, followed by everything that packet resets.
    private static void refreshSelf(Player player) {
        if (!player.isDead()) player.leaveVehicle();
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        handle.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(handle.getUUID())));
        handle.connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(handle)));
        if (player.isDead()) return; // the respawn button will do it

        ServerLevel level = handle.serverLevel();
        handle.connection.send(new ClientboundRespawnPacket(level.dimensionTypeId(), level.dimension(),
                BiomeManager.obfuscateSeed(level.getSeed()), handle.gameMode.getGameModeForPlayer(),
                handle.gameMode.getPreviousGameModeForPlayer(), level.isDebug(), level.isFlat(),
                ClientboundRespawnPacket.KEEP_ALL_DATA, handle.getLastDeathLocation(), handle.getPortalCooldown()));
        handle.connection.teleport(handle.getX(), handle.getY(), handle.getZ(), handle.getYRot(), handle.getXRot());
        handle.onUpdateAbilities();
        PlayerList list = handle.server.getPlayerList();
        list.sendPlayerPermissionLevel(handle);
        list.sendLevelInfo(handle, level);
        list.sendAllPlayerInfo(handle); // inventory, health and held slot
        player.setExp(player.getExp()); // makes the server send the experience again
        for (MobEffectInstance effect : handle.getActiveEffects()) {
            handle.connection.send(new ClientboundUpdateMobEffectPacket(handle.getId(), effect));
        }
    }
}
