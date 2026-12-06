package com.example.foreverweave.bridge;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PresenceRelayClient {
    private static final String NTFY_BASE = "https://ntfy.sh/fw_";
    private static final Gson GSON = new Gson();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private static final Map<String, Long> LAST_SEEN_MS = new ConcurrentHashMap<>();
    private static ExecutorService ioExec = null;
    private static volatile boolean running = false;
    private static MinecraftServer activeServer = null;
    private static String localUsername = "";
    private static String localAddress = "";

    public static boolean isFriend(String u) { return FriendRegistry.isFriend(u); }
    public static String resolveAddress(String u) { return FriendRegistry.resolveAddress(u); }

    public static void registerPeer(String u, String a) {
        if (u != null && !u.isEmpty()) {
            LAST_SEEN_MS.put(u.toLowerCase(), System.currentTimeMillis());
        }
        FriendRegistry.registerPeer(u, a);
    }

    public static boolean isPeerOnline(String username) {
        if (username == null) return false;
        Long last = LAST_SEEN_MS.get(username.toLowerCase());
        return last != null && (System.currentTimeMillis() - last) < 90_000L;
    }

    public static void handleFriendPacket(String t, String s, String r) { FriendRegistry.handleFriendPacket(activeServer, t, s, r); }
    public static void acceptFriendAdd(String u) { FriendRegistry.acceptFriendAdd(u); }

    public static synchronized void start(MinecraftServer server, String username, String gameAddress) {
        FriendRegistry.load();
        activeServer = server;
        localUsername = username;
        localAddress = gameAddress;
        registerPeer(username, gameAddress);
        if (running) return;
        running = true;

        ioExec = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "Foreverweave-Relay");
            t.setDaemon(true);
            return t;
        });
        LanDiscovery.startListener(ioExec, username, gameAddress);
        startNtfyStreamListener();
        startPresenceHeartbeat();
    }

    public static synchronized void stop() {
        running = false;
        LanDiscovery.stop();
        if (ioExec != null) { ioExec.shutdownNow(); ioExec = null; }
        FriendRegistry.clearSessionDirectory();
        LAST_SEEN_MS.clear();
        activeServer = null;
    }

    private static void startPresenceHeartbeat() {
        ioExec.submit(() -> {
            while (running) {
                try {
                    for (String friend : FriendRegistry.getSavedFriends()) {
                        if (!friend.equalsIgnoreCase(localUsername)) {
                            sendToUsername(friend, "HELLO", "ONLINE");
                        }
                    }
                    Thread.sleep(25_000L);
                } catch (InterruptedException e) {
                    break;
                } catch (Exception ignored) {
                }
            }
        });
    }

    private static void startNtfyStreamListener() {
        ioExec.submit(() -> {
            String topicUrl = NTFY_BASE + localUsername.toLowerCase().replaceAll("[^a-z0-9_]", "_") + "/json";
            while (running) {
                try {
                    HttpRequest req = HttpRequest.newBuilder().uri(URI.create(topicUrl))
                            .header("User-Agent", "ForeverweaveMod/1.0").GET().build();
                    HttpResponse<java.io.InputStream> res = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(res.body(), StandardCharsets.UTF_8))) {
                        String line;
                        while (running && (line = reader.readLine()) != null) {
                            if (line.isBlank()) continue;
                            JsonObject ev = GSON.fromJson(line, JsonObject.class);
                            if (ev != null && ev.has("event") && "message".equals(ev.get("event").getAsString()) && ev.has("message")) {
                                JsonObject p = GSON.fromJson(ev.get("message").getAsString(), JsonObject.class);
                                if (p != null && p.has("type")) {
                                    RiftBridgeNetwork.dispatchIncomingMessage(
                                            p.get("type").getAsString(), p.get("from").getAsString(),
                                            p.get("replyAddr").getAsString(), p.get("payload").getAsString()
                                    );
                                }
                            }
                        }
                    }
                } catch (Exception e) {
                    try { Thread.sleep(3000); } catch (InterruptedException ignored) { break; }
                }
            }
        });
    }

    public static boolean sendToUsername(String targetUser, String type, String payload) {
        if (ioExec == null || ioExec.isShutdown()) {
            System.err.println("[Foreverweave] Cannot send: PresenceRelayClient not started yet!");
            return false;
        }
        ioExec.submit(() -> {
            try {
                String url = NTFY_BASE + targetUser.toLowerCase().replaceAll("[^a-z0-9_]", "_");
                JsonObject body = new JsonObject();
                body.addProperty("type", type);
                body.addProperty("from", localUsername);
                body.addProperty("replyAddr", localAddress);
                body.addProperty("payload", payload);
                HttpRequest req = HttpRequest.newBuilder().uri(URI.create(url))
                        .header("User-Agent", "ForeverweaveMod/1.0")
                        .header("X-Title", "fw")
                        .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body))).build();
                HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                if (!"HELLO".equals(type)) {
                    System.out.println("[Foreverweave] Sent " + type + " to " + url + " -> HTTP " + res.statusCode());
                }
            } catch (Exception e) {
                if (!"HELLO".equals(type)) {
                    System.err.println("[Foreverweave] ntfy send error: " + e.getMessage());
                }
            }
        });
        String addr = resolveAddress(targetUser);
        if (addr != null && addr.contains(":")) {
            String[] hp = addr.split(":");
            RiftBridgeNetwork.sendPacket(hp[0], Integer.parseInt(hp[1]), type, localUsername, payload);
        } else {
            LanDiscovery.queryAndSend(ioExec, localUsername, localAddress, targetUser, type, payload);
        }
        return true;
    }
}
