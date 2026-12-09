package com.example.foreverweave.portal;

import com.example.foreverweave.bridge.PresenceRelayClient;
import com.example.foreverweave.bridge.RiftSessionManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class RiftPortalManager {
    private static final Map<UUID, Long> PORTAL_COOLDOWN = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> BUCKET_LOCK_UNTIL = new ConcurrentHashMap<>();
    private static final Set<UUID> REJECTED_ITEMS = ConcurrentHashMap.newKeySet();
    public static volatile BlockPos lastHomePortalReturnPos = null;

    public static boolean isBucketLocked(UUID playerId) {
        return System.currentTimeMillis() < BUCKET_LOCK_UNTIL.getOrDefault(playerId, 0L);
    }

    public static void applyJoinCooldown(UUID playerId) {
        PORTAL_COOLDOWN.put(playerId, System.currentTimeMillis() + 5000L);
    }

    public static boolean isOwnerOfServer(MinecraftServer server, ServerPlayer player) {
        if (!server.isSingleplayer()) return false;
        var profile = server.getSingleplayerProfile();
        if (profile == null) return false;
        return profile.id().equals(player.getUUID())
                || profile.name().equalsIgnoreCase(player.getGameProfile().name());
    }

    public static void buildAetherPortal(ServerPlayer player, String target) {
        ServerLevel level = player.level();
        Direction facing = player.getDirection();
        Direction right = facing.getClockWise();
        BlockPos base = player.blockPosition().relative(facing, 3);
        List<BlockPos> waterBlocks = new ArrayList<>();

        for (int w = -1; w <= 2; w++) {
            for (int h = 0; h <= 4; h++) {
                BlockPos pos = base.relative(right, w).above(h);
                if (w == -1 || w == 2 || h == 0 || h == 4) {
                    level.setBlock(pos, Blocks.GLOWSTONE.defaultBlockState(), Block.UPDATE_ALL);
                } else {
                    waterBlocks.add(pos.immutable());
                }
            }
        }

        BlockPos anchor = waterBlocks.get(0);
        String cleanTarget = target == null ? "" : target.trim();
        RiftPortalData.get(level).addOrReplacePortal(cleanTarget, anchor, waterBlocks);

        for (BlockPos wp : waterBlocks) {
            level.setBlock(wp, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
        }

        level.playSound(null, anchor, SoundEvents.END_PORTAL_SPAWN, SoundSource.BLOCKS, 0.8f, 1.3f);
        player.sendSystemMessage(Component.literal("§b[Foreverweave] §fOpened Aether Rift Portal to §e" + cleanTarget + "§f!"));
    }

    public static void dialNearestPortal(ServerPlayer player, String newTarget) {
        ServerLevel level = player.level();
        RiftPortalData data = RiftPortalData.get(level);
        var nearest = data.findNearestPortal(player.blockPosition(), 10.0);
        if (nearest == null) {
            player.sendSystemMessage(Component.literal("§c[Foreverweave] Stand within 10 blocks of an Aether Rift Portal to dial it."));
            return;
        }
        data.addOrReplacePortal(newTarget, nearest.anchorPos(), nearest.waterBlocks());
        spawnColorShiftBurst(level, nearest.anchorPos(), nearest.waterBlocks(), RiftPortalData.computeColorForTarget(newTarget));
        player.sendSystemMessage(Component.literal("§b[Foreverweave] §fRe-dialed Aether Rift Portal to §e" + newTarget + "§f!"));
    }

    public static void removeNearestPortal(ServerPlayer player) {
        ServerLevel level = player.level();
        RiftPortalData data = RiftPortalData.get(level);
        var nearest = data.findNearestPortal(player.blockPosition(), 10.0);
        if (nearest == null) {
            player.sendSystemMessage(Component.literal("§c[Foreverweave] Stand within 10 blocks of an Aether Rift Portal to remove it."));
            return;
        }

        Set<BlockPos> waterSet = new HashSet<>(nearest.waterBlocks());
        Direction portalDir = Direction.EAST;
        for (BlockPos wp : nearest.waterBlocks()) {
            if (waterSet.contains(wp.north()) || waterSet.contains(wp.south())) {
                portalDir = Direction.SOUTH;
                break;
            }
        }

        BlockPos minWater = nearest.waterBlocks().get(0);
        for (BlockPos wp : nearest.waterBlocks()) {
            if (wp.getY() < minWater.getY() || (wp.getY() == minWater.getY() && (wp.getX() < minWater.getX() || wp.getZ() < minWater.getZ()))) {
                minWater = wp;
            }
        }

        data.removePortalAt(nearest.anchorPos());
        for (BlockPos wp : nearest.waterBlocks()) {
            if (level.getBlockState(wp).is(Blocks.WATER)) {
                level.setBlock(wp, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }

        for (int w = -1; w <= 2; w++) {
            for (int h = -1; h <= 3; h++) {
                if (w != -1 && w != 2 && h != -1 && h != 3) continue;
                BlockPos framePos = minWater.relative(portalDir, w).above(h);
                if (level.getBlockState(framePos).is(Blocks.GLOWSTONE)) {
                    level.setBlock(framePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        }

        level.playSound(null, nearest.anchorPos(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.8f, 1.0f);
        String label = nearest.isLinked() ? nearest.target() : "Unlinked";
        player.sendSystemMessage(Component.literal("§d[Foreverweave] §fRemoved the Aether Rift Portal (§e" + label + "§f)."));
    }

    public static InteractionResult onUseBlock(Player player, Level world, InteractionHand hand, BlockHitResult hit) {
        ItemStack stack = player.getItemInHand(hand);
        BlockPos clicked = hit.getBlockPos();
        if (stack.is(Items.WATER_BUCKET)) {
            System.out.println("[FW-DEBUG] onUseBlock side=" + (world.isClientSide() ? "CLIENT" : "SERVER")
                    + " clicked=" + world.getBlockState(clicked).getBlock()
                    + " face=" + hit.getDirection()
                    + " interior=" + detectGlowstoneInterior(world, clicked.relative(hit.getDirection())).size());
        }
        if (!stack.is(Items.WATER_BUCKET)) return InteractionResult.PASS;
        if (!world.getBlockState(clicked).is(Blocks.GLOWSTONE)) return InteractionResult.PASS;

        BlockPos interiorClicked = clicked.relative(hit.getDirection());
        List<BlockPos> waterBlocks = detectGlowstoneInterior(world, interiorClicked);
        if (waterBlocks.isEmpty()) return InteractionResult.PASS;

        BUCKET_LOCK_UNTIL.put(player.getUUID(), System.currentTimeMillis() + 500L);

        if (!(world instanceof ServerLevel level) || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.SUCCESS;
        }
        if (!level.getServer().isSingleplayer()) return InteractionResult.PASS;

        BlockPos anchor = waterBlocks.get(0);
        Component customName = stack.get(DataComponents.CUSTOM_NAME);
        String target = (customName != null && !customName.getString().isBlank()) ? customName.getString().trim() : "";

        RiftPortalData.get(level).addOrReplacePortal(target, anchor, waterBlocks);
        for (BlockPos wp : waterBlocks) {
            level.setBlock(wp, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
        }

        if (!serverPlayer.isCreative()) {
            serverPlayer.setItemInHand(hand, new ItemStack(Items.BUCKET));
        }

        level.playSound(null, anchor, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1.0f, 1.0f);
        level.playSound(null, anchor, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 0.7f, 1.5f);

        if (target.isEmpty()) {
            serverPlayer.sendSystemMessage(Component.literal("§b[Foreverweave] §fAether Rift ignited! Toss a §erenamed item §finto the water to dial a friend."), true);
        } else {
            serverPlayer.sendSystemMessage(Component.literal("§b[Foreverweave] §fIgnited Aether Rift Portal to §e" + target + "§f!"));
        }
        return InteractionResult.SUCCESS;
    }

    private static List<BlockPos> detectGlowstoneInterior(Level level, BlockPos clickedInterior) {
        for (Direction axis : new Direction[]{Direction.EAST, Direction.SOUTH}) {
            for (int wOffset = 0; wOffset <= 1; wOffset++) {
                for (int hOffset = 0; hOffset <= 2; hOffset++) {
                    BlockPos bottomLeft = clickedInterior.relative(axis, -wOffset).below(hOffset);
                    List<BlockPos> interior = new ArrayList<>();
                    boolean valid = true;

                    for (int w = 0; w <= 1 && valid; w++) {
                        for (int h = 0; h <= 2 && valid; h++) {
                            BlockPos p = bottomLeft.relative(axis, w).above(h);
                            if (!level.getBlockState(p).isAir() && !level.getBlockState(p).is(Blocks.WATER)) {
                                valid = false;
                            } else {
                                interior.add(p.immutable());
                            }
                        }
                    }
                    if (!valid) continue;

                    boolean hasTopBottom = level.getBlockState(bottomLeft.below()).is(Blocks.GLOWSTONE)
                            && level.getBlockState(bottomLeft.relative(axis, 1).below()).is(Blocks.GLOWSTONE)
                            && level.getBlockState(bottomLeft.above(3)).is(Blocks.GLOWSTONE)
                            && level.getBlockState(bottomLeft.relative(axis, 1).above(3)).is(Blocks.GLOWSTONE);

                    boolean hasPillars = true;
                    for (int h = 0; h <= 2; h++) {
                        if (!level.getBlockState(bottomLeft.relative(axis, -1).above(h)).is(Blocks.GLOWSTONE)
                                || !level.getBlockState(bottomLeft.relative(axis, 2).above(h)).is(Blocks.GLOWSTONE)) {
                            hasPillars = false;
                            break;
                        }
                    }

                    if (hasTopBottom && hasPillars) {
                        return interior;
                    }
                }
            }
        }
        return List.of();
    }

    public static void tickServer(MinecraftServer server) {
        long now = System.currentTimeMillis();
        for (ServerLevel level : server.getAllLevels()) {
            RiftPortalData data = RiftPortalData.get(level);
            if (data.getPortals().isEmpty()) continue;

            for (var portal : new ArrayList<>(data.getPortals())) {
                if (server.getTickCount() % 20 == 0) {
                    for (BlockPos wp : portal.waterBlocks()) {
                        if (level.isLoaded(wp) && !level.getBlockState(wp).is(Blocks.WATER)) {
                            System.out.println("[FW-DEBUG] Restoring missing water at " + wp + " (was " + level.getBlockState(wp).getBlock() + ")");
                            level.setBlock(wp, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
                        }
                    }
                }

                if (portal.isLinked() && server.getTickCount() % 4 == 0) {
                    DustParticleOptions dust = new DustParticleOptions(portal.colorRgb(), 1.15f);
                    for (BlockPos wp : portal.waterBlocks()) {
                        level.sendParticles(dust,
                                wp.getX() + 0.5, wp.getY() + 0.5, wp.getZ() + 0.5,
                                1, 0.28, 0.28, 0.28, 0.01);
                    }
                }

                for (BlockPos wp : portal.waterBlocks()) {
                    List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, new AABB(wp));
                    for (ItemEntity itemEntity : items) {
                        if (!itemEntity.isAlive() || REJECTED_ITEMS.contains(itemEntity.getUUID())) continue;
                        ItemStack stack = itemEntity.getItem();
                        Component customName = stack.get(DataComponents.CUSTOM_NAME);

                        if (customName == null || customName.getString().isBlank()) {
                            REJECTED_ITEMS.add(itemEntity.getUUID());
                            itemEntity.setDeltaMovement(0, 0.35, 0.25);
                            if (itemEntity.getOwner() instanceof ServerPlayer thrower) {
                                thrower.sendSystemMessage(Component.literal("§e[Foreverweave] Rename the item in an Anvil first to set a destination!"), true);
                            }
                            continue;
                        }

                        String newTarget = customName.getString().trim();
                        if (newTarget.equalsIgnoreCase(portal.target())) continue;

                        stack.shrink(1);
                        if (stack.isEmpty()) itemEntity.discard();

                        data.addOrReplacePortal(newTarget, portal.anchorPos(), portal.waterBlocks());
                        spawnColorShiftBurst(level, portal.anchorPos(), portal.waterBlocks(), RiftPortalData.computeColorForTarget(newTarget));

                        if (itemEntity.getOwner() instanceof ServerPlayer thrower) {
                            thrower.sendSystemMessage(Component.literal("§b[Foreverweave] §fThe Aether water shifted color and locked onto §e" + newTarget + "§f!"));
                        }
                        break;
                    }
                }
            }

            for (ServerPlayer player : new ArrayList<>(level.players())) {
                var entry = data.getPortalAt(player.blockPosition());
                if (entry == null) continue;

                long until = PORTAL_COOLDOWN.getOrDefault(player.getUUID(), 0L);
                if (now < until) continue;
                PORTAL_COOLDOWN.put(player.getUUID(), now + 5000L);

                if (!entry.isLinked()) {
                    player.sendSystemMessage(Component.literal("§b[Foreverweave] §fUnlinked Rift — throw a §erenamed item §fin to dial a friend!"), true);
                    continue;
                }

                handlePlayerEnteredPortal(server, player, entry);
            }
        }
    }

    private static void spawnColorShiftBurst(ServerLevel level, BlockPos anchor, List<BlockPos> waterBlocks, int colorRgb) {
        DustParticleOptions burstDust = new DustParticleOptions(colorRgb, 1.6f);
        for (BlockPos bp : waterBlocks) {
            level.sendParticles(burstDust,
                    bp.getX() + 0.5, bp.getY() + 0.5, bp.getZ() + 0.5,
                    10, 0.35, 0.35, 0.35, 0.05);
        }
        level.playSound(null, anchor, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0f, 1.35f);
        level.playSound(null, anchor, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.2f, 1.1f);
    }

    private static void handlePlayerEnteredPortal(MinecraftServer server, ServerPlayer player, RiftPortalData.PortalEntry entry) {
        String target = entry.target().trim();
        String playerName = player.getGameProfile().name();

        boolean isSelfOrHome = target.equalsIgnoreCase(playerName) || "home".equalsIgnoreCase(target);
        if ((server.isSingleplayer() && !isOwnerOfServer(server, player)) || isSelfOrHome) {
            if (isOwnerOfServer(server, player) && isSelfOrHome) {
                player.sendSystemMessage(Component.literal("§7[Foreverweave] You are already in your own home world!"));
                return;
            }
            player.sendSystemMessage(Component.literal("§b[Foreverweave] §fStepping back through the Aether Rift..."));
            TransferHandler.markRiftTransfer(player.getUUID());
            player.connection.disconnect(Component.literal("Returning through Aether Rift"));
            return;
        }

        lastHomePortalReturnPos = entry.anchorPos().relative(player.getDirection().getOpposite(), 3);

        if (target.contains(".") || target.contains(":")) {
            String[] hp = target.split(":", 2);
            int port = hp.length == 2 ? Integer.parseInt(hp[1]) : 25565;
            TransferHandler.transferPlayer(player, hp[0], port);
            return;
        }

        String endpoint = PresenceRelayClient.resolveAddress(target);
        if (endpoint == null || endpoint.isEmpty()) {
            endpoint = RiftSessionManager.getFriendEndpoint(target);
        }

        if (endpoint != null && endpoint.contains(":") && RiftSessionManager.isApprovedForSession(target)) {
            String[] hp = endpoint.split(":");
            TransferHandler.transferPlayer(player, hp[0], Integer.parseInt(hp[1]));
        } else if (RiftSessionManager.isApprovedForSession(target)) {
            PresenceRelayClient.sendToUsername(target, "HELLO", "PING");
            player.sendSystemMessage(Component.literal("§e[Foreverweave] §fSyncing Rift coordinates with §e" + target + "§f—step back in in 2 seconds!"));
        } else {
            PresenceRelayClient.sendToUsername(target, "REQUEST", "JOIN");
            player.sendSystemMessage(Component.literal("§6[Foreverweave] §fPortal dialed to §e" + target + "§f—sent Rift request, step back in once accepted!"));
        }
    }
}