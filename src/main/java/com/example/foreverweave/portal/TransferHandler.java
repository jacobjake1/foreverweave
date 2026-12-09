package com.example.foreverweave.portal;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundStoreCookiePacket;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;
import net.minecraft.network.protocol.cookie.ClientboundCookieRequestPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class TransferHandler {
    public static final Identifier TRAVEL_INV_COOKIE = Identifier.fromNamespaceAndPath("foreverweave", "travel_inventory");
    private static final Set<UUID> ACTIVE_RIFT_TRANSFERS = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Map<Integer, Tag>> VAULTED_MODDED_SLOTS = new ConcurrentHashMap<>();

    public static void markRiftTransfer(UUID uuid) {
        ACTIVE_RIFT_TRANSFERS.add(uuid);
    }

    public static boolean consumeRiftTransfer(UUID uuid) {
        return ACTIVE_RIFT_TRANSFERS.remove(uuid);
    }

    public static void transferPlayer(ServerPlayer player, String host, int port) {
        try {
            byte[] cookieBytes = serializeInventory(player);
            player.connection.send(new ClientboundStoreCookiePacket(TRAVEL_INV_COOKIE, cookieBytes));
            player.sendSystemMessage(Component.literal("§d[Foreverweave] §fStepping through the Rift..."));
            markRiftTransfer(player.getUUID());
            player.connection.send(new ClientboundTransferPacket(host, port));
        } catch (Exception e) {
            ACTIVE_RIFT_TRANSFERS.remove(player.getUUID());
            player.sendSystemMessage(Component.literal("§c[Foreverweave] Failed to open rift: " + e.getMessage()));
            e.printStackTrace();
        }
    }

    public static void requestTravelCookie(ServerPlayer player) {
        player.connection.send(new ClientboundCookieRequestPacket(TRAVEL_INV_COOKIE));
    }

    public static void applyTravelCookie(ServerPlayer player, byte[] payload) {
        if (payload == null || payload.length == 0) {
            return;
        }
        try {
            ByteArrayInputStream in = new ByteArrayInputStream(payload);
            CompoundTag root = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
            if (!root.contains("Slots")) return;

            var ops = player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            ListTag slotList = root.getListOrEmpty("Slots");
            int invSize = player.getInventory().getContainerSize();
            int skippedModded = 0;

            for (int i = 0; i < invSize; i++) {
                player.getInventory().setItem(i, ItemStack.EMPTY);
            }

            for (int i = 0; i < slotList.size(); i++) {
                CompoundTag entry = slotList.getCompoundOrEmpty(i);
                int slot = entry.getIntOr("Slot", -1);
                if (slot < 0 || slot >= invSize) continue;

                String itemIdStr = entry.getStringOr("ItemId", "");
                Identifier itemId = Identifier.tryParse(itemIdStr);
                if (itemId == null || !BuiltInRegistries.ITEM.containsKey(itemId)) {
                    skippedModded++;
                    continue;
                }

                Tag stackTag = entry.get("Stack");
                if (stackTag != null) {
                    ItemStack.OPTIONAL_CODEC.parse(ops, stackTag).result().ifPresent(stack ->
                            player.getInventory().setItem(slot, stack)
                    );
                }
            }

            // Restore any modded items that were safely vaulted in this home world before visiting a vanilla friend
            var srv = player.level().getServer();
            if (srv != null && RiftPortalManager.isOwnerOfServer(srv, player)) {
                Map<Integer, Tag> vaulted = VAULTED_MODDED_SLOTS.remove(player.getUUID());
                if (vaulted != null) {
                    for (var v : vaulted.entrySet()) {
                        int slot = v.getKey();
                        if (slot >= 0 && slot < invSize && player.getInventory().getItem(slot).isEmpty()) {
                            ItemStack.OPTIONAL_CODEC.parse(ops, v.getValue()).result().ifPresent(stack ->
                                    player.getInventory().setItem(slot, stack)
                            );
                        }
                    }
                }
            }

            player.containerMenu.broadcastChanges();
            if (skippedModded > 0) {
                player.sendSystemMessage(Component.literal("§d[Foreverweave] §fGear synced! (§e" + skippedModded + " §7modded item(s) safely vaulted at home)"));
            } else {
                player.sendSystemMessage(Component.literal("§d[Foreverweave] §fRift traversal complete! Traveling gear synced."));
            }

            player.connection.send(new ClientboundStoreCookiePacket(TRAVEL_INV_COOKIE, new byte[0]));
        } catch (Exception e) {
            player.sendSystemMessage(Component.literal("§c[Foreverweave] Warning: Could not restore rift inventory."));
            e.printStackTrace();
        }
    }

    private static byte[] serializeInventory(ServerPlayer player) throws Exception {
        var ops = player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        ListTag slotList = new ListTag();
        Map<Integer, Tag> moddedSnapshot = new ConcurrentHashMap<>();

        var srv = player.level().getServer();
        boolean isHomeHost = srv != null && RiftPortalManager.isOwnerOfServer(srv, player);

        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.isEmpty()) continue;

            Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
            Tag encoded = ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack.copy()).getOrThrow();

            if (isHomeHost && !"minecraft".equals(itemId.getNamespace())) {
                moddedSnapshot.put(i, encoded);
            }

            CompoundTag entry = new CompoundTag();
            entry.putInt("Slot", i);
            entry.putString("ItemId", itemId.toString());
            entry.put("Stack", encoded);
            slotList.add(entry);
        }

        if (isHomeHost && !moddedSnapshot.isEmpty()) {
            VAULTED_MODDED_SLOTS.put(player.getUUID(), moddedSnapshot);
        }

        CompoundTag root = new CompoundTag();
        root.put("Slots", slotList);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(root, out);
        return out.toByteArray();
    }
}
