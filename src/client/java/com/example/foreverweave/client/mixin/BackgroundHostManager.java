package com.example.foreverweave.client;

import com.example.foreverweave.Foreverweave;
import com.example.foreverweave.bridge.RiftBridgeNetwork;
import com.example.foreverweave.client.mixin.IntegratedServerAccessor;
import com.example.foreverweave.portal.TransferHandler;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.TransferState;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.HttpUtil;
import net.minecraft.world.item.ItemStack;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class BackgroundHostManager {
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

    private static Path getRecoveryPath(UUID playerUuid) {
        return FabricLoader.getInstance().getConfigDir()
                .resolve("foreverweave")
                .resolve("recovery_" + playerUuid + ".dat");
    }

    public static void clearCrashRecovery(UUID playerUuid) {
        if (playerUuid == null) return;
        try {
            Path recoveryFile = getRecoveryPath(playerUuid);
            Files.deleteIfExists(recoveryFile);
            Files.deleteIfExists(recoveryFile.resolveSibling(recoveryFile.getFileName() + ".tmp"));
        } catch (Exception ignored) {
        }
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

        Minecraft client = Minecraft.getInstance();
        snapshotRemoteInventory(client);

        server.execute(() -> {
            ((IntegratedServerAccessor) server).foreverweave$setUuid(null);
            server.getPlayerList().setViewDistance(10);
            server.getPlayerList().setSimulationDistance(10);
        });

        if (client.player != null) {
            client.player.sendSystemMessage(
                    Component.literal("§6[Foreverweave] §fYour home world is staying open in the background for friends.")
            );
        }
    }

    public static byte[] serializeClientInventory(Minecraft client) {
        if (client.player == null || client.level == null) return null;
        try {
            var ops = client.level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            ListTag slotList = new ListTag();

            for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) {
                ItemStack stack = client.player.getInventory().getItem(i);
                if (stack.isEmpty()) continue;

                Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
                Tag encoded = ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack.copy()).getOrThrow();

                CompoundTag entry = new CompoundTag();
                entry.putInt("Slot", i);
                entry.putString("ItemId", itemId.toString());
                entry.put("Stack", encoded);
                slotList.add(entry);
            }

            CompoundTag root = new CompoundTag();
            root.putLong("SavedAtMs", System.currentTimeMillis());
            root.put("Slots", slotList);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            NbtIo.writeCompressed(root, out);
            return out.toByteArray();
        } catch (Exception ignored) {
            return null;
        }
    }

    public static void snapshotRemoteInventory(Minecraft client) {
        if (!isAwayFromHome() && !detaching) return;
        if (client.player == null) return;
        byte[] data = serializeClientInventory(client);
        if (data != null && data.length > 0) {
            cachedRemoteInventory = data;
            try {
                Path recoveryFile = getRecoveryPath(client.player.getUUID());
                Files.createDirectories(recoveryFile.getParent());
                Path tmpFile = recoveryFile.resolveSibling(recoveryFile.getFileName() + ".tmp");
                Files.write(tmpFile, data);
                Files.move(tmpFile, recoveryFile, StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception ignored) {
            }
        }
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
        if (client.player != null) {
            clearCrashRecovery(client.player.getUUID());
        }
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
