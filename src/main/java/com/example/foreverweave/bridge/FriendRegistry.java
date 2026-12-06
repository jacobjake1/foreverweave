package com.example.foreverweave.bridge;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class FriendRegistry {
    private static final Gson GSON = new Gson();
    private static final Map<String, String> SESSION_DIRECTORY = new ConcurrentHashMap<>();
    private static final Set<String> SAVED_FRIENDS = ConcurrentHashMap.newKeySet();
    private static final Set<String> PENDING_FRIEND_ADDS = ConcurrentHashMap.newKeySet();
    private static final Set<String> VISITED_THIS_WORLD = ConcurrentHashMap.newKeySet();

    public static void load() {
        try {
            Path file = Path.of("config", "foreverweave_friends.json");
            if (Files.exists(file)) {
                JsonArray arr = GSON.fromJson(Files.readString(file), JsonArray.class);
                if (arr != null) {
                    SAVED_FRIENDS.clear();
                    for (JsonElement el : arr) {
                        SAVED_FRIENDS.add(el.getAsString().toLowerCase());
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    public static void save() {
        try {
            Path dir = Path.of("config");
            Files.createDirectories(dir);
            JsonArray arr = new JsonArray();
            for (String f : SAVED_FRIENDS) arr.add(f);
            Files.writeString(dir.resolve("foreverweave_friends.json"), GSON.toJson(arr));
        } catch (Exception ignored) {
        }
    }

    public static Set<String> getSavedFriends() {
        return Collections.unmodifiableSet(SAVED_FRIENDS);
    }

    public static boolean isFriend(String username) {
        return SAVED_FRIENDS.contains(username.toLowerCase());
    }

    public static void addFriendDirect(String username) {
        if (username == null || username.isBlank()) return;
        String key = username.toLowerCase();
        PENDING_FRIEND_ADDS.remove(key);
        SAVED_FRIENDS.add(key);
        save();
        PresenceRelayClient.sendToUsername(username, "FRIEND_ADD", "OK");
    }

    public static boolean removeFriend(MinecraftServer server, String username) {
        if (username == null || username.isBlank()) return false;
        String key = username.toLowerCase();
        boolean removed = SAVED_FRIENDS.remove(key);
        PENDING_FRIEND_ADDS.remove(key);
        RiftSessionManager.revokeFriend(key);
        if (removed) {
            save();
        }
        if (server != null) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (p.getGameProfile().name().equalsIgnoreCase(username)) {
                    p.connection.disconnect(Component.literal("§c[Foreverweave] Your Rift access to this world was removed."));
                    break;
                }
            }
        }
        return removed;
    }

    public static boolean markFirstVisitIfNew(String username) {
        return VISITED_THIS_WORLD.add(username.toLowerCase());
    }

    public static void registerPeer(String username, String address) {
        if (username == null || address == null || address.isEmpty()) return;
        SESSION_DIRECTORY.put(username.toLowerCase(), address);
        RiftSessionManager.registerFriendEndpoint(username, address);
    }

    public static String resolveAddress(String username) {
        String addr = SESSION_DIRECTORY.get(username.toLowerCase());
        return addr != null ? addr : RiftSessionManager.getFriendEndpoint(username);
    }

    public static void clearSessionDirectory() {
        SESSION_DIRECTORY.clear();
    }

    public static void handleFriendPacket(MinecraftServer server, String type, String sender, String replyAddr) {
        if (server == null) return;
        registerPeer(sender, replyAddr);

        if ("FRIEND_ADD".equals(type)) {
            if (SAVED_FRIENDS.contains(sender.toLowerCase())) {
                PresenceRelayClient.sendToUsername(sender, "FRIEND_ACCEPT", "OK");
                return;
            }
            PENDING_FRIEND_ADDS.add(sender.toLowerCase());
            server.execute(() -> {
                Component acceptBtn = Component.literal("§a§l[Accept Friend]")
                        .withStyle(s -> s.withClickEvent(new ClickEvent.RunCommand("/friend add " + sender))
                                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Add " + sender + " to your Foreverweave friends"))));
                Component prompt = Component.literal("§6[Foreverweave] §e" + sender + " §fsent you a friend request! ").append(acceptBtn);
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    p.sendSystemMessage(prompt);
                }
            });
        } else if ("FRIEND_ACCEPT".equals(type)) {
            SAVED_FRIENDS.add(sender.toLowerCase());
            PENDING_FRIEND_ADDS.remove(sender.toLowerCase());
            save();
            server.execute(() -> {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    p.sendSystemMessage(Component.literal("§a[Foreverweave] §e" + sender + " §ais now your Foreverweave friend!"));
                }
            });
        }
    }

    public static void acceptFriendAdd(String username) {
        String key = username.toLowerCase();
        PENDING_FRIEND_ADDS.remove(key);
        SAVED_FRIENDS.add(key);
        save();
        PresenceRelayClient.sendToUsername(username, "FRIEND_ACCEPT", "OK");
    }
}
