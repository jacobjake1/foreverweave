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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PresenceRelayClient {
    private static final String NTFY_BASE = "https://ntfy.sh" + "/fw_";
    private static final String PIPING_BASE = "https://ppng.io" + "/fw_";
    private static final Gson GSON = new Gson();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private static final Map<String, Long> LAST_SEEN_MS = new ConcurrentHashMap<>();
    private static final Set<String> SEEN_EVENT_IDS = ConcurrentHashMap.newKeySet();
    private static ExecutorService ioExec = null;
    private static volatile boolean running = false;
    private static volatile long ntfyCooldownUntil = 0L;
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
        return last != null && (System.currentTimeMillis() - last) < 720_000L;
    }

    public static void handleFriendPacket(String t, String s, String r) { FriendRegistry.handleFriendPacket(activeServer, t, s, r); }
    public static void acceptFriendAdd(String u) { FriendRegistry.acceptFriendAdd(u); }

    public static synchronized void start(MinecraftServer server, String username, String gameAddress) {
        FriendRegistry.load();
        boolean addressChanged = gameAddress != null && !gameAddress.isEmpty() && !gameAddress.equalsIgnoreCase(localAddress);
        activeServer = server;
        localUsername = username;
        localAddress = gameAddress;
        registerPeer(username, gameAddress);
        if (running) {
            if (addressChanged && !gameAddress.startsWith("127.0.0.1")) {
                for (String friend : FriendRegistry.getSavedFriends()) {
                    if (!friend.equalsIgnoreCase(localUsername)) {
                        sendToUsername(friend, "HELLO", "ONLINE");
                    }
                }
            }
            return;
        }
        running = true;

        ioExec = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "Foreverweave-Relay");
            t.setDaemon(true);
            return t;
        });
        LanDiscovery.startListener(ioExec, username, gameAddress);
        startNtfyStreamListener();
        startPipingStreamListener();
        startPresenceHeartbeat();
    }

    public static synchronized void stop() {
        running = false;
        LanDiscovery.stop();
        if (ioExec != null) { ioExec.shutdownNow(); ioExec = null; }
        FriendRegistry.clearSessionDirectory();
        LAST_SEEN_MS.clear();
        SEEN_EVENT_IDS.clear();
        activeServer = null;
        localAddress = "";
    }
    private static void startPresenceHeartbeat() {
        ioExec.submit(() -> {
            while (running) {
                try {
                    Thread.sleep(300_000L);
                    if (!running) break;
                    for (String friend : FriendRegistry.getSavedFriends()) {
                        if (!friend.equalsIgnoreCase(localUsername)) {
                            sendToUsername(friend, "HELLO", "ONLINE");
                        }
                    }
                } catch (InterruptedException e) {
                    break;
                } catch (Exception ignored) {
                }
            }
        });
    }

    private static void handleRawPacketJson(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) return;
        JsonObject p = GSON.fromJson(rawJson, JsonObject.class);
        if (p == null || !p.has("type")) return;
        String id = p.has("id") ? p.get("id").getAsString() : "";
        if (!id.isEmpty() && !SEEN_EVENT_IDS.add(id)) return;

        RiftBridgeNetwork.dispatchIncomingMessage(
                p.get("type").getAsString(),
                p.get("from").getAsString(),
                p.get("replyAddr").getAsString(),
                p.get("payload").getAsString()
        );
    }

    private static void startNtfyStreamListener() {
        ioExec.submit(() -> {
            String topicUrl = NTFY_BASE + localUsername.toLowerCase().replaceAll("[^a-z0-9_]", "_") + "/json";
            while (running) {
                try {
                    HttpRequest req = HttpRequest.newBuilder().uri(URI.create(topicUrl))
                            .header("User-Agent", "ForeverweaveMod/1.0").GET().build();
                    HttpResponse<java.io.InputStream> res = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
                    if (res.statusCode() == 429) {
                        Thread.sleep(60_000L);
                        continue;
                    }
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(res.body(), StandardCharsets.UTF_8))) {
                        String line;
                        while (running && (line = reader.readLine()) != null) {
                            if (line.isBlank()) continue;
                            JsonObject ev = GSON.fromJson(line, JsonObject.class);
                            if (ev != null && ev.has("event") && "message".equals(ev.get("event").getAsString()) && ev.has("message")) {
                                handleRawPacketJson(ev.get("message").getAsString());
                            }
                        }
                    }
                } catch (Exception e) {
                    try { Thread.sleep(10_000L); } catch (InterruptedException ignored) { break; }
                }
            }
        });
    }

    private static void startPipingStreamListener() {
        ioExec.submit(() -> {
            String topicUrl = PIPING_BASE + localUsername.toLowerCase().replaceAll("[^a-z0-9_]", "_");
            while (running) {
                try {
                    HttpRequest req = HttpRequest.newBuilder().uri(URI.create(topicUrl))
                            .header("User-Agent", "ForeverweaveMod/1.0")
                            .timeout(Duration.ofSeconds(45))
                            .GET().build();
                    HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                    if (res.statusCode() >= 200 && res.statusCode() < 300) {
                        handleRawPacketJson(res.body());
                    }
                } catch (Exception e) {
                    try { Thread.sleep(2_000L); } catch (InterruptedException ignored) { break; }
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
            String cleanTarget = targetUser.toLowerCase().replaceAll("[^a-z0-9_]", "_");
            JsonObject body = new JsonObject();
            body.addProperty("id", UUID.randomUUID().toString());
            body.addProperty("type", type);
            body.addProperty("from", localUsername);
            body.addProperty("replyAddr", localAddress);
            body.addProperty("payload", payload);
            String json = GSON.toJson(body);

            boolean delivered = false;
            if (System.currentTimeMillis() >= ntfyCooldownUntil) {
                try {
                    String url = NTFY_BASE + cleanTarget;
                    HttpRequest req = HttpRequest.newBuilder().uri(URI.create(url))
                            .header("User-Agent", "ForeverweaveMod/1.0")
                            .header("X-Title", "fw")
                            .POST(HttpRequest.BodyPublishers.ofString(json)).build();
                    int code = HTTP.send(req, HttpResponse.BodyHandlers.ofString()).statusCode();
                    if (code == 429) {
                        ntfyCooldownUntil = System.currentTimeMillis() + 900_000L;
                    } else if (code >= 200 && code < 300) {
                        delivered = true;
                        if (!"HELLO".equals(type)) {
                            System.out.println("[Foreverweave] Sent " + type + " via ntfy -> HTTP " + code);
                        }
                    }
                } catch (Exception ignored) {
                }
            }

            if (!delivered) {
                try {
                    String fallbackUrl = PIPING_BASE + cleanTarget;
                    HttpRequest req = HttpRequest.newBuilder().uri(URI.create(fallbackUrl))
                            .header("User-Agent", "ForeverweaveMod/1.0")
                            .timeout(Duration.ofSeconds(15))
                            .PUT(HttpRequest.BodyPublishers.ofString(json)).build();
                    int code = HTTP.send(req, HttpResponse.BodyHandlers.ofString()).statusCode();
                    if (!"HELLO".equals(type)) {
                        System.out.println("[Foreverweave] Sent " + type + " via failover ppng.io -> HTTP " + code);
                    }
                } catch (Exception e) {
                    if (!"HELLO".equals(type)) {
                        System.err.println("[Foreverweave] Failover relay error: " + e.getMessage());
                    }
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
