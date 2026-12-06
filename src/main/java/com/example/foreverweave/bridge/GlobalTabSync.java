package com.example.foreverweave.bridge;

import com.example.foreverweave.mixin.PlayerInfoUpdatePacketAccessor;
import com.mojang.authlib.GameProfile;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class GlobalTabSync {
    private static final Map<UUID, Set<UUID>> SENT_VIRTUAL_ENTRIES = new HashMap<>();

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;

        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) return;

        String hostName = "Server";
        if (server.isSingleplayer() && server.getSingleplayerProfile() != null) {
            hostName = server.getSingleplayerProfile().name();
        }

        Map<String, String> onlineEndpoints = RiftSessionManager.getAllEndpoints();
        Set<String> savedFriends = FriendRegistry.getSavedFriends();

        Set<String> allFriendNames = new HashSet<>();
        for (String name : onlineEndpoints.keySet()) allFriendNames.add(name.toLowerCase());
        for (String name : savedFriends) allFriendNames.add(name.toLowerCase());

        Set<String> realNamesInWorld = new HashSet<>();
        for (ServerPlayer p : players) {
            realNamesInWorld.add(p.getGameProfile().name().toLowerCase());
        }

        for (ServerPlayer viewer : players) {
            String viewerName = viewer.getGameProfile().name();
            String viewerKey = viewerName.toLowerCase();
            boolean isViewerHost = server.isSingleplayer() && hostName.equalsIgnoreCase(viewerName);

            Component worldLabel = isViewerHost
                    ? Component.literal("§aYour Home World §7(" + viewerName + ")")
                    : Component.literal("§e" + hostName + "'s World §7(Visiting)");

            // Count anyone else currently in this world + any friend online remotely via relay
            Set<String> onlinePeers = new HashSet<>();
            for (String real : realNamesInWorld) {
                if (!real.equals(viewerKey)) {
                    onlinePeers.add(real);
                }
            }
            for (String f : allFriendNames) {
                if (!f.equals(viewerKey) && PresenceRelayClient.isPeerOnline(f)) {
                    onlinePeers.add(f);
                }
            }

            Component header = Component.literal("§d✦ Foreverweave ✦\n§fCurrent World: ").append(worldLabel).append(Component.literal("\n"));
            Component footer = Component.literal("\n§7Linked Friends Online: §b" + onlinePeers.size() + " §8• §7Use §f/rift <friend> §7to visit");
            viewer.connection.send(new ClientboundTabListPacket(header, footer));

            Set<UUID> desiredVirtualIds = new HashSet<>();
            List<ClientboundPlayerInfoUpdatePacket.Entry> entriesToAddOrUpdate = new ArrayList<>();

            // Top banner row (listOrder = 100 so it stays at the top)
            UUID statusUuid = UUID.nameUUIDFromBytes("foreverweave_tab:network_status".getBytes(StandardCharsets.UTF_8));
            desiredVirtualIds.add(statusUuid);
            entriesToAddOrUpdate.add(new ClientboundPlayerInfoUpdatePacket.Entry(
                    statusUuid,
                    new GameProfile(statusUuid, "Foreverweave"),
                    true,
                    0,
                    GameType.SPECTATOR,
                    Component.literal("§d✦ Weave Network §8[§aActive§8]"),
                    false,
                    100,
                    null
            ));

            for (String friendKey : allFriendNames) {
                if (realNamesInWorld.contains(friendKey)) continue;

                UUID virtualUuid = UUID.nameUUIDFromBytes(("foreverweave_tab:" + friendKey).getBytes(StandardCharsets.UTF_8));
                desiredVirtualIds.add(virtualUuid);

                boolean isOnline = PresenceRelayClient.isPeerOnline(friendKey);
                String displayUsername = capitalize(friendKey);
                Component displayName = isOnline
                        ? Component.literal("§a● §f" + displayUsername + " §7[Rift Online]")
                        : Component.literal("§8○ §7" + displayUsername + " [Offline]");

                int latency = isOnline ? 25 : -1;
                int listOrder = isOnline ? 50 : -100;

                GameProfile fakeProfile = new GameProfile(virtualUuid, displayUsername);
                entriesToAddOrUpdate.add(new ClientboundPlayerInfoUpdatePacket.Entry(
                        virtualUuid,
                        fakeProfile,
                        true,
                        latency,
                        GameType.SURVIVAL,
                        displayName,
                        false,
                        listOrder,
                        null
                ));
            }

            Set<UUID> previouslySent = SENT_VIRTUAL_ENTRIES.computeIfAbsent(viewer.getUUID(), k -> new HashSet<>());

            List<UUID> toRemove = new ArrayList<>();
            for (UUID oldId : previouslySent) {
                if (!desiredVirtualIds.contains(oldId)) {
                    toRemove.add(oldId);
                }
            }
            if (!toRemove.isEmpty()) {
                viewer.connection.send(new ClientboundPlayerInfoRemovePacket(toRemove));
                toRemove.forEach(previouslySent::remove);
            }

            if (!entriesToAddOrUpdate.isEmpty()) {
                EnumSet<ClientboundPlayerInfoUpdatePacket.Action> actions = EnumSet.of(
                        ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER,
                        ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LISTED,
                        ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LATENCY,
                        ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME,
                        ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LIST_ORDER
                );
                ClientboundPlayerInfoUpdatePacket packet = new ClientboundPlayerInfoUpdatePacket(actions, List.of());
                ((PlayerInfoUpdatePacketAccessor) packet).setEntries(entriesToAddOrUpdate);
                viewer.connection.send(packet);
                previouslySent.addAll(desiredVirtualIds);
            }
        }
    }

    public static void clearViewer(UUID viewerId) {
        SENT_VIRTUAL_ENTRIES.remove(viewerId);
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
