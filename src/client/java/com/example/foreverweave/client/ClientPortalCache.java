package com.example.foreverweave.client;

import com.example.foreverweave.bridge.PresenceRelayClient;
import com.example.foreverweave.bridge.RiftBridgeNetwork;
import com.example.foreverweave.portal.RiftPortalData;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ClientPortalCache {
    public record HologramEntry(Vec3 topCenter, String target, int colorRgb, boolean online) {}

    private static final Map<BlockPos, Integer> PORTAL_WATER_COLORS = new ConcurrentHashMap<>();
    private static volatile List<HologramEntry> HOLOGRAMS = List.of();
    private static int remoteSyncTicks = 0;

    public static Integer getColorAt(BlockPos pos) {
        return PORTAL_WATER_COLORS.get(pos);
    }

    public static List<HologramEntry> getHolograms() {
        return HOLOGRAMS;
    }

    public static void tick(Minecraft client) {
        if (client.level == null) {
            PORTAL_WATER_COLORS.clear();
            HOLOGRAMS = List.of();
            remoteSyncTicks = 0;
            RiftPortalData.syncClientWaterBlocks(java.util.Set.of());
            return;
        }

        if (client.getSingleplayerServer() != null) {
            var dimKey = client.level.dimension();
            ServerLevel serverLevel = client.getSingleplayerServer().getLevel(dimKey);
            if (serverLevel != null) {
                Map<BlockPos, Integer> latest = new HashMap<>();
                List<HologramEntry> nextHolograms = new ArrayList<>();

                for (var entry : RiftPortalData.get(serverLevel).getPortals()) {
                    if (entry.waterBlocks().isEmpty()) continue;

                    double sumX = 0, maxY = Double.NEGATIVE_INFINITY, sumZ = 0;
                    for (BlockPos wp : entry.waterBlocks()) {
                        latest.put(wp.immutable(), entry.colorRgb());
                        sumX += wp.getX() + 0.5;
                        sumZ += wp.getZ() + 0.5;
                        if (wp.getY() + 1.0 > maxY) maxY = wp.getY() + 1.0;
                    }

                    int count = entry.waterBlocks().size();
                    Vec3 topCenter = new Vec3(sumX / count, maxY + 1.45, sumZ / count);
                    boolean online = entry.isLinked() && (
                            "home".equalsIgnoreCase(entry.target())
                                    || PresenceRelayClient.isPeerOnline(entry.target())
                                    || PresenceRelayClient.resolveAddress(entry.target()) != null
                    );

                    nextHolograms.add(new HologramEntry(topCenter, entry.target(), entry.colorRgb(), online));
                }

                HOLOGRAMS = nextHolograms;
                applyUpdates(client, latest);
            }
        } else if (client.getCurrentServer() != null) {
            if (remoteSyncTicks-- <= 0) {
                remoteSyncTicks = 40; // Sync every 2 seconds while visiting a friend
                String[] hp = client.getCurrentServer().ip.split(":");
                int port = hp.length == 2 ? Integer.parseInt(hp[1]) : 25565;
                String currentDim = client.level.dimension().identifier().toString();
                RiftBridgeNetwork.requestRemotePortals(hp[0], port, client.getUser().getName(), payload -> {
                    client.execute(() -> applyRemotePayload(client, currentDim, payload));
                });
            }
        }

        if (!PORTAL_WATER_COLORS.isEmpty() && client.player != null) {
            var rand = client.level.getRandom();
            for (var e : PORTAL_WATER_COLORS.entrySet()) {
                BlockPos wp = e.getKey();
                if (wp.distSqr(client.player.blockPosition()) > 576) continue;

                boolean facesNorthSouth = !PORTAL_WATER_COLORS.containsKey(wp.north()) && !PORTAL_WATER_COLORS.containsKey(wp.south());

                for (int i = 0; i < 2; i++) {
                    double targetX = wp.getX() + rand.nextDouble();
                    double targetY = wp.getY() + rand.nextDouble();
                    double targetZ = wp.getZ() + rand.nextDouble();
                    double xd = (rand.nextFloat() - 0.5f) * 0.5;
                    double yd = (rand.nextFloat() - 0.5f) * 0.5;
                    double zd = (rand.nextFloat() - 0.5f) * 0.5;
                    int dir = rand.nextInt(2) * 2 - 1;

                    if (facesNorthSouth) {
                        targetZ = wp.getZ() + 0.5 + 0.25 * dir;
                        zd = rand.nextFloat() * 2.0f * dir;
                    } else {
                        targetX = wp.getX() + 0.5 + 0.25 * dir;
                        xd = rand.nextFloat() * 2.0f * dir;
                    }

                    client.level.addParticle(ParticleTypes.PORTAL, targetX, targetY, targetZ, xd, yd, zd);
                }
            }
        }
    }

    private static void applyRemotePayload(Minecraft client, String currentDim, String payload) {
        if (client.level == null) return;
        Map<BlockPos, Integer> latest = new HashMap<>();
        List<HologramEntry> nextHolograms = new ArrayList<>();

        if (payload != null && !payload.isBlank()) {
            for (String portalStr : payload.split("\\^")) {
                String[] parts = portalStr.split("~", 5);
                if (parts.length < 5) continue;
                if (!parts[0].equals(currentDim)) continue;

                String target = parts[1];
                int colorRgb = Integer.parseInt(parts[2]);
                boolean online = "1".equals(parts[3]);

                double sumX = 0, maxY = Double.NEGATIVE_INFINITY, sumZ = 0;
                int count = 0;
                for (String coord : parts[4].split(";")) {
                    String[] xyz = coord.split(",");
                    if (xyz.length != 3) continue;
                    BlockPos wp = new BlockPos(Integer.parseInt(xyz[0]), Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2]));
                    latest.put(wp, colorRgb);
                    sumX += wp.getX() + 0.5;
                    sumZ += wp.getZ() + 0.5;
                    if (wp.getY() + 1.0 > maxY) maxY = wp.getY() + 1.0;
                    count++;
                }

                if (count > 0) {
                    nextHolograms.add(new HologramEntry(new Vec3(sumX / count, maxY + 1.45, sumZ / count), target, colorRgb, online));
                }
            }
        }

        HOLOGRAMS = nextHolograms;
        applyUpdates(client, latest);
    }

    private static void markBlockDirty(Minecraft client, BlockPos pos) {
        if (client.level != null) {
            BlockState state = client.level.getBlockState(pos);
            client.level.sendBlockUpdated(pos, state, state, 8);
        }
    }

    public static void applyUpdates(Minecraft client, Map<BlockPos, Integer> latest) {
        boolean changed = false;
        for (var e : latest.entrySet()) {
            BlockPos pos = e.getKey();
            Integer oldColor = PORTAL_WATER_COLORS.put(pos, e.getValue());
            if (oldColor == null || !oldColor.equals(e.getValue())) {
                markBlockDirty(client, pos);
                changed = true;
            }
        }

        var it = PORTAL_WATER_COLORS.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (!latest.containsKey(e.getKey())) {
                BlockPos pos = e.getKey();
                it.remove();
                markBlockDirty(client, pos);
                changed = true;
            }
        }

        if (changed) {
            RiftPortalData.syncClientWaterBlocks(PORTAL_WATER_COLORS.keySet());
        }
    }
}
