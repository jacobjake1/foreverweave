package com.example.foreverweave.client;

import com.example.foreverweave.Foreverweave;
import com.example.foreverweave.bridge.RiftBridgeNetwork;
import com.example.foreverweave.client.mixin.IntegratedServerAccessor;
import com.example.foreverweave.portal.TransferHandler;
import com.mojang.serialization.Codec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.TransferState;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.HttpUtil;
import net.minecraft.world.item.ItemStack;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class BackgroundHostManager {
    private static final Codec<List<ItemStack>> INVENTORY_CODEC = ItemStack.OPTIONAL_CODEC.listOf();

    private static IntegratedServer hostedServer = null;
    private static int hostedPort = -1;
    private static boolean detaching = false;
    private static byte[] cachedRemoteInventory = null;

    public static boolean isDetaching() { return detaching; }
    public static void setDetaching(boolean value) { detaching = value; }
    public static IntegratedServer getHostedServer() { return hostedServer; }
    public static int getHostedPort() { return hostedPort; }

    public static boolean hasBackgroundWorld() {
        return hostedServer != null && !hostedServer.isStopped() && hostedPort > 0;
    }

    public static boolean isAwayFromHome() {
        if (!hasBackgroundWorld()) return false;
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return true;
        ServerData currentServer = client.getCurrentServer();
        if (currentServer == null) return false;
        return !("127.0.0.1:" + hostedPort).equals(currentServer.ip);
    }

    public static void ensureLocalBridgeOpen(IntegratedServer server) {
        if (server == null) return;
        hostedServer = server;
        server.execute(() -> {
            if (!server.isPublished()) {
                int port = HttpUtil.getAvailablePort();
                if (server.publishServer(null, false, port)) {
                    hostedPort = port;
                }
            } else {
                hostedPort = server.getPort();
            }
            if (hostedPort > 0) {
                server.getPlayerList().setViewDistance(10);
                server.getPlayerList().setSimulationDistance(10);
                String myName = Minecraft.getInstance().getUser().getName();
                RiftBridgeNetwork.startBridge(server, hostedPort, myName);
                Minecraft client = Minecraft.getInstance();
                if (client.player != null) {
                    client.execute(() -> client.player.sendSystemMessage(
                            Component.literal("§8[Foreverweave] §7Rift Bridge online as §f" + myName)
                    ));
                }
            }
        });
    }

    public static void detachToBackground(IntegratedServer server) {
        ensureLocalBridgeOpen(server);
        Foreverweave.keepLocalServerAlive = true;

        server.execute(() -> {
            ((IntegratedServerAccessor) server).foreverweave$setUuid(null);
            server.getPlayerList().setViewDistance(10);
            server.getPlayerList().setSimulationDistance(10);
        });

        Minecraft client = Minecraft.getInstance();
        if (client.player != null) {
            client.player.sendSystemMessage(
                    Component.literal("§6[Foreverweave] §fYour home world is staying open in the background for friends.")
            );
        }
    }

    public static byte[] serializeClientInventory(Minecraft client) {
        if (client.player == null || client.level == null) return null;
        try {
            List<ItemStack> items = new ArrayList<>();
            for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) {
                items.add(client.player.getInventory().getItem(i).copy());
            }
            var ops = client.level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            Tag encoded = INVENTORY_CODEC.encodeStart(ops, items).getOrThrow();

            CompoundTag root = new CompoundTag();
            root.put("Items", encoded);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            NbtIo.writeCompressed(root, out);
            return out.toByteArray();
        } catch (Exception ignored) {
            return null;
        }
    }

    public static void snapshotRemoteInventory(Minecraft client) {
        if (!isAwayFromHome()) return;
        byte[] data = serializeClientInventory(client);
        if (data != null && data.length > 0) cachedRemoteInventory = data;
    }

    public static void returnToBackgroundWorld(Minecraft client) {
        if (!hasBackgroundWorld()) return;
        snapshotRemoteInventory(client);

        String address = "127.0.0.1:" + hostedPort;
        ServerData data = new ServerData("My Forever World", address, ServerData.Type.LAN);

        Map<Identifier, byte[]> returnCookies = new HashMap<>();
        if (cachedRemoteInventory != null && cachedRemoteInventory.length > 0) {
            returnCookies.put(TransferHandler.TRAVEL_INV_COOKIE, cachedRemoteInventory);
        }
        TransferState returnState = new TransferState(returnCookies, Map.of(), false);

        client.execute(() -> client.execute(() -> ConnectScreen.startConnecting(
                new TitleScreen(), client, ServerAddress.parseString(address), data, false, returnState
        )));
    }

    public static void onReturnedHome() {
        cachedRemoteInventory = null;
        Minecraft client = Minecraft.getInstance();
        if (hostedServer != null && client.player != null) {
            var uuid = client.player.getUUID();
            hostedServer.execute(() -> ((IntegratedServerAccessor) hostedServer).foreverweave$setUuid(uuid));
        }
    }

    public static void shutdownBackgroundServer() {
        Foreverweave.keepLocalServerAlive = false;
        detaching = false;
        cachedRemoteInventory = null;
        RiftBridgeNetwork.stopBridge();
        if (hostedServer != null && !hostedServer.isStopped()) hostedServer.halt(false);
        hostedServer = null;
        hostedPort = -1;
    }
}
