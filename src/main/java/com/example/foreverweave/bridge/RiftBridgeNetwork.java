package com.example.foreverweave.bridge;

import com.example.foreverweave.portal.RiftPortalData;
import com.example.foreverweave.portal.TransferHandler;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public class RiftBridgeNetwork {
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "Foreverweave-Bridge");
        t.setDaemon(true);
        return t;
    });

    private static final Map<String, Long> ONLINE_CHIME_COOLDOWN = new ConcurrentHashMap<>();
    private static final Map<String, Long> RECENT_CHAT_HASHES = new ConcurrentHashMap<>();
    private static Consumer<Component> clientFallbackMessageHandler = null;
    private static ServerSocket bridgeSocket = null;
    private static int activeBridgePort = -1;
    private static String activeGameHost = "127.0.0.1";
    private static int activeGamePort = -1;
    private static MinecraftServer boundServer = null;
    private static String ownerName = "";

    public static String getOwnerName() {
        return ownerName;
    }

    public static void setClientFallbackMessageHandler(Consumer<Component> handler) {
        clientFallbackMessageHandler = handler;
    }

    private static void deliverToLocalOwner(Component msg) {
        if (boundServer == null) return;
        boundServer.execute(() -> {
            ServerPlayer ownerPlayer = null;
            for (ServerPlayer p : boundServer.getPlayerList().getPlayers()) {
                if (p.getGameProfile().name().equalsIgnoreCase(ownerName)) {
                    ownerPlayer = p;
                    break;
                }
            }
            if (ownerPlayer != null) {
                ownerPlayer.sendSystemMessage(msg);
            } else if (clientFallbackMessageHandler != null) {
                clientFallbackMessageHandler.accept(msg);
            }
        });
    }

    public static String getActiveGameAddress() {
        return activeGamePort > 0 ? (activeGameHost + ":" + activeGamePort) : "";
    }

    public static void setPublicHostOverride(String host, int port) {
        activeGameHost = host;
        activeGamePort = port;
        if (boundServer != null && !ownerName.isEmpty()) {
            PresenceRelayClient.start(boundServer, ownerName, getActiveGameAddress());
        }
    }

    public static synchronized void startBridge(MinecraftServer server, int gamePort, String ownerUsername) {
        boundServer = server;
        if (!activeGameHost.endsWith(".e4mc.link")) {
            activeGamePort = gamePort;
        }
        ownerName = ownerUsername;
        int desiredBridgePort = gamePort + 1;

        PresenceRelayClient.start(server, ownerUsername, getActiveGameAddress());

        if (bridgeSocket != null && !bridgeSocket.isClosed() && activeBridgePort == desiredBridgePort) {
            return;
        }
        stopBridgeSocketOnly();

        try {
            bridgeSocket = new ServerSocket(desiredBridgePort);
            activeBridgePort = desiredBridgePort;
            System.out.println("[Foreverweave] Live Rift Bridge listening on port " + activeBridgePort + " for " + ownerUsername);

            EXECUTOR.submit(() -> {
                while (bridgeSocket != null && !bridgeSocket.isClosed()) {
                    try {
                        Socket client = bridgeSocket.accept();
                        EXECUTOR.submit(() -> handleIncomingConnection(client));
                    } catch (Exception ignored) {
                    }
                }
            });
        } catch (Exception e) {
            System.err.println("[Foreverweave] Could not bind bridge socket: " + e.getMessage());
        }
    }

    private static synchronized void stopBridgeSocketOnly() {
        try {
            if (bridgeSocket != null && !bridgeSocket.isClosed()) {
                bridgeSocket.close();
            }
        } catch (Exception ignored) {
        }
        bridgeSocket = null;
        activeBridgePort = -1;
    }

    public static synchronized void stopBridge() {
        stopBridgeSocketOnly();
        activeGameHost = "127.0.0.1";
        activeGamePort = -1;
        PresenceRelayClient.stop();
        RiftSessionManager.clearSession();
        ONLINE_CHIME_COOLDOWN.clear();
        RECENT_CHAT_HASHES.clear();
    }

    private static void handleIncomingConnection(Socket socket) {
        try (socket;
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)) {
            String line = in.readLine();
            if (line == null) return;
            String[] parts = line.split("\\|", 4);
            if (parts.length < 4) return;
            if ("PORTAL_QUERY".equals(parts[0])) {
                out.println(serializeLocalPortals());
                return;
            }
            dispatchIncomingMessage(parts[0], parts[1], parts[2], parts[3]);
        } catch (Exception ignored) {
        }
    }

    private static int portalSyncTicker = 0;

    public static void tickPortalSync(MinecraftServer server) {
        if (server.getPlayerList().getPlayerCount() == 0) return;
        if (++portalSyncTicker < 40) return;
        portalSyncTicker = 0;

        String serialized = serializeLocalPortals();
        PortalSyncPayload packet = new PortalSyncPayload(serialized);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!server.isSingleplayer() || !player.getGameProfile().name().equalsIgnoreCase(ownerName)) {
                ServerPlayNetworking.send(player, packet);
            }
        }
    }

    private static String serializeLocalPortals() {
        if (boundServer == null) return "";
        StringBuilder sb = new StringBuilder();
        for (ServerLevel level : boundServer.getAllLevels()) {
            String dim = level.dimension().identifier().toString();
            for (var entry : RiftPortalData.get(level).getPortals()) {
                if (entry.waterBlocks().isEmpty()) continue;
                if (!sb.isEmpty()) sb.append("^");
                boolean online = entry.isLinked() && (
                        "home".equalsIgnoreCase(entry.target())
                                || PresenceRelayClient.isPeerOnline(entry.target())
                                || PresenceRelayClient.resolveAddress(entry.target()) != null
                );
                String safeTarget = entry.target() == null ? "" : entry.target().replace("~", "").replace("^", "").replace("|", "");
                sb.append(dim).append("~")
                        .append(safeTarget).append("~")
                        .append(entry.colorRgb()).append("~")
                        .append(online ? "1" : "0").append("~");
                for (int i = 0; i < entry.waterBlocks().size(); i++) {
                    BlockPos wp = entry.waterBlocks().get(i);
                    if (i > 0) sb.append(";");
                    sb.append(wp.getX()).append(",").append(wp.getY()).append(",").append(wp.getZ());
                }
            }
        }
        return sb.toString();
    }
    public static void requestRemotePortals(String targetGameHost, int targetGamePort, String senderName, Consumer<String> callback) {
        int targetBridgePort = targetGamePort + 1;
        String myGameAddr = getActiveGameAddress();
        EXECUTOR.submit(() -> {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(targetGameHost, targetBridgePort), 1000);
                socket.setSoTimeout(1000);
                try (PrintWriter out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
                     BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
                    out.println("PORTAL_QUERY|" + senderName + "|" + myGameAddr + "|ALL");
                    String response = in.readLine();
                    if (response != null) {
                        callback.accept(response);
                    }
                }
            } catch (Exception ignored) {
            }
        });
    }

    public static void dispatchIncomingMessage(String type, String sender, String replyGameAddr, String payload) {
        if (boundServer == null) return;
        boolean wasOffline = !PresenceRelayClient.isPeerOnline(sender);
        if (replyGameAddr != null && !replyGameAddr.isEmpty()) {
            PresenceRelayClient.registerPeer(sender, replyGameAddr);
        }

        switch (type) {
            case "HELLO" -> {
                if (wasOffline && FriendRegistry.isFriend(sender)) {
                    long now = System.currentTimeMillis();
                    long nextAllowed = ONLINE_CHIME_COOLDOWN.getOrDefault(sender.toLowerCase(), 0L);
                    if (now >= nextAllowed) {
                        ONLINE_CHIME_COOLDOWN.put(sender.toLowerCase(), now + 120_000L);
                        Component msg = Component.literal("§d✦ §e" + sender + " §fis now online in their world.");
                        deliverToLocalOwner(msg);
                        boundServer.execute(() -> {
                            for (ServerPlayer p : boundServer.getPlayerList().getPlayers()) {
                                p.level().playSound(null, p.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.45f, 1.4f);
                            }
                        });
                    }
                }
            }
            case "FRIEND_ADD", "FRIEND_ACCEPT" -> PresenceRelayClient.handleFriendPacket(type, sender, replyGameAddr);
            case "CHAT" -> {
                if (RiftSessionManager.isApprovedForSession(sender) || FriendRegistry.isFriend(sender)) {
                    String chatKey = sender.toLowerCase() + ":" + payload;
                    long now = System.currentTimeMillis();
                    Long lastSeen = RECENT_CHAT_HASHES.put(chatKey, now);
                    if (lastSeen != null && (now - lastSeen) < 5_000L) {
                        return;
                    }
                    Component msg = Component.literal("§d[Rift Chat] §b" + sender + "§f: " + payload);
                    deliverToLocalOwner(msg);
                }
            }
            case "ADVANCEMENT" -> {
                if (!FriendRegistry.isFriend(sender) && !RiftSessionManager.isApprovedForSession(sender)) return;
                String[] parts = payload.split("\\|", 2);
                String frame = parts.length == 2 ? parts[0] : "TASK";
                String title = parts.length == 2 ? parts[1] : payload;
                boolean isChallenge = "CHALLENGE".equalsIgnoreCase(frame);
                String color = isChallenge ? "§5" : "§a";

                Component msg = Component.literal("§d✦ §e" + sender + " §fhas made the advancement " + color + "[" + title + "]");
                deliverToLocalOwner(msg);
                boundServer.execute(() -> {
                    for (ServerPlayer p : boundServer.getPlayerList().getPlayers()) {
                        p.level().playSound(
                                null,
                                p.blockPosition(),
                                isChallenge ? SoundEvents.UI_TOAST_CHALLENGE_COMPLETE : SoundEvents.AMETHYST_BLOCK_CHIME,
                                SoundSource.PLAYERS,
                                isChallenge ? 0.8f : 0.6f,
                                1.0f
                        );
                    }
                });
            }
            case "BOSS" -> {
                if (!FriendRegistry.isFriend(sender) && !RiftSessionManager.isApprovedForSession(sender)) return;
                Component msg = Component.literal("§6⚔ §e" + sender + " §fslayed the §c" + payload + " §fin their world!");
                deliverToLocalOwner(msg);
                boundServer.execute(() -> {
                    for (ServerPlayer p : boundServer.getPlayerList().getPlayers()) {
                        p.level().playSound(null, p.blockPosition(), SoundEvents.END_PORTAL_SPAWN, SoundSource.PLAYERS, 0.5f, 1.0f);
                    }
                });
            }
            case "REQUEST" -> RiftSessionManager.handleIncomingJoinRequest(boundServer, sender, replyGameAddr);
            case "INVITE" -> {
                RiftSessionManager.approveFriendForSession(sender);
                Component joinBtn = Component.literal("§d§l[Join Rift]")
                        .withStyle(style -> style
                                .withClickEvent(new ClickEvent.RunCommand("/rift visit " + sender))
                                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Step through Rift into " + sender + "'s world")))
                        );
                Component msg = Component.literal("§6[Foreverweave] §e" + sender + " §finvited you to their world! ").append(joinBtn);
                deliverToLocalOwner(msg);
                boundServer.execute(() -> {
                    for (ServerPlayer p : boundServer.getPlayerList().getPlayers()) {
                        p.level().playSound(null, p.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.45f, 1.4f);
                    }
                });
            }
            case "APPROVE" -> {
                RiftSessionManager.approveFriendForSession(sender);
                String targetAddr = (replyGameAddr != null && replyGameAddr.contains(":") && !replyGameAddr.startsWith("127.0.0.1"))
                        ? replyGameAddr
                        : PresenceRelayClient.resolveAddress(sender);
                boundServer.execute(() -> {
                    for (ServerPlayer p : boundServer.getPlayerList().getPlayers()) {
                        p.sendSystemMessage(Component.literal("§a[Foreverweave] §e" + sender + " §aapproved your Rift request! Opening portal..."));
                        if (targetAddr != null && targetAddr.contains(":")) {
                            String[] hp = targetAddr.split(":");
                            TransferHandler.transferPlayer(p, hp[0], Integer.parseInt(hp[1]));
                        }
                    }
                });
            }
        }
    }

    public static void sendPacket(String targetGameHost, int targetGamePort, String type, String senderName, String payload) {
        int targetBridgePort = targetGamePort + 1;
        String myGameAddr = getActiveGameAddress();
        EXECUTOR.submit(() -> {
            try (Socket socket = new Socket(targetGameHost, targetBridgePort);
                 PrintWriter out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)) {
                out.println(type + "|" + senderName + "|" + myGameAddr + "|" + payload);
            } catch (Exception ignored) {
            }
        });
    }

    public static void sendApprovalResponse(String requesterGameAddr, String hostName, boolean approved) {
        if (!approved || requesterGameAddr == null || !requesterGameAddr.contains(":")) return;
        String[] hp = requesterGameAddr.split(":");
        sendPacket(hp[0], Integer.parseInt(hp[1]), "APPROVE", hostName, "OK");
    }

    public static void broadcastChatToApprovedFriends(String senderName, String message) {
        for (var entry : RiftSessionManager.getAllEndpoints().entrySet()) {
            String friend = entry.getKey();
            if (RiftSessionManager.isApprovedForSession(friend) || FriendRegistry.isFriend(friend)) {
                PresenceRelayClient.sendToUsername(friend, "CHAT", message);
            }
        }
    }
}
