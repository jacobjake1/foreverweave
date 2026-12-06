package com.example.foreverweave.bridge;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class RiftSessionManager {
    private static final Set<String> APPROVED_SESSION_FRIENDS = ConcurrentHashMap.newKeySet();
    private static final Map<String, String> SESSION_FRIEND_ENDPOINTS = new ConcurrentHashMap<>();

    public static void approveFriendForSession(String username) {
        APPROVED_SESSION_FRIENDS.add(username.toLowerCase());
    }

    public static void revokeFriend(String username) {
        APPROVED_SESSION_FRIENDS.remove(username.toLowerCase());
    }

    public static boolean isApprovedForSession(String username) {
        return APPROVED_SESSION_FRIENDS.contains(username.toLowerCase());
    }

    public static Set<String> getApprovedSessionFriends() {
        return Set.copyOf(APPROVED_SESSION_FRIENDS);
    }

    public static void registerFriendEndpoint(String username, String hostAndPort) {
        SESSION_FRIEND_ENDPOINTS.put(username.toLowerCase(), hostAndPort);
    }

    public static String getFriendEndpoint(String username) {
        return SESSION_FRIEND_ENDPOINTS.get(username.toLowerCase());
    }

    public static Map<String, String> getAllEndpoints() {
        return Map.copyOf(SESSION_FRIEND_ENDPOINTS);
    }

    public static void clearSession() {
        APPROVED_SESSION_FRIENDS.clear();
        SESSION_FRIEND_ENDPOINTS.clear();
    }

    public static void handleIncomingJoinRequest(MinecraftServer server, String requesterName, String requesterReplyAddress) {
        String key = requesterName.toLowerCase();
        if (requesterReplyAddress != null && !requesterReplyAddress.isEmpty()) {
            SESSION_FRIEND_ENDPOINTS.put(key, requesterReplyAddress);
        }

        if (APPROVED_SESSION_FRIENDS.contains(key)) {
            PresenceRelayClient.sendToUsername(requesterName, "APPROVE", "OK");
            return;
        }

        server.execute(() -> {
            Component acceptBtn = Component.literal("§a§l[Accept & Open Rift]")
                    .withStyle(style -> style
                            .withClickEvent(new ClickEvent.RunCommand("/rift accept " + requesterName))
                            .withHoverEvent(new HoverEvent.ShowText(Component.literal("Add " + requesterName + " as friend & open Rift for this session")))
                    );

            Component prompt = Component.literal("§6[Foreverweave] §e" + requesterName + " §fwants to open a Rift to your world! ")
                    .append(acceptBtn);

            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                player.sendSystemMessage(prompt);
            }
        });
    }
}
