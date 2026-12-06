package com.example.foreverweave;

import com.example.foreverweave.bridge.FriendRegistry;
import com.example.foreverweave.bridge.GlobalTabSync;
import com.example.foreverweave.bridge.PresenceRelayClient;
import com.example.foreverweave.bridge.RiftBridgeNetwork;
import com.example.foreverweave.bridge.RiftCommands;
import com.example.foreverweave.chapter.ChapterManager;
import com.example.foreverweave.chapter.ChapterWorldData;
import com.example.foreverweave.portal.RiftPortalManager;
import com.example.foreverweave.portal.TransferHandler;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Foreverweave implements ModInitializer {
	public static volatile boolean keepLocalServerAlive = false;
	private static final Map<UUID, Integer> PENDING_COOKIE_REQUESTS = new ConcurrentHashMap<>();

	@Override
	public void onInitialize() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			if (server.getPort() > 0) {
				RiftBridgeNetwork.startBridge(server, server.getPort(), "DedicatedServer");
			}
		});

		ServerLifecycleEvents.SERVER_STOPPING.register(server -> RiftBridgeNetwork.stopBridge());

		UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
			return RiftPortalManager.onUseBlock(player, world, hand, hitResult);
		});

		ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
			if (!(entity instanceof EnderDragon) && !(entity instanceof WitherBoss)) return;
			String bossName = (entity instanceof EnderDragon) ? "Ender Dragon" : "Wither";
			String killerName = null;
			var srv = entity.level().getServer();
			if (damageSource.getEntity() instanceof ServerPlayer sp) {
				killerName = sp.getGameProfile().name();
			} else if (srv != null && srv.isSingleplayer() && srv.getSingleplayerProfile() != null) {
				killerName = srv.getSingleplayerProfile().name();
			}
			if (killerName != null) {
				for (String friend : FriendRegistry.getSavedFriends()) {
					if (!friend.equalsIgnoreCase(killerName)) {
						PresenceRelayClient.sendToUsername(friend, "BOSS", bossName);
					}
				}
			}
		});

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayer player = handler.getPlayer();
			PENDING_COOKIE_REQUESTS.put(player.getUUID(), 5);
			RiftPortalManager.applyJoinCooldown(player.getUUID());

			boolean owner = RiftPortalManager.isOwnerOfServer(server, player);
			if (owner) {
				String name = player.getGameProfile().name();
				String addr = RiftBridgeNetwork.getActiveGameAddress();
				PresenceRelayClient.start(server, name, addr);
			} else if (server.isSingleplayer()) {
				Path playerDataFile = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(player.getUUID() + ".dat");
				if (!Files.exists(playerDataFile)) {
					ServerPlayer host = null;
					for (ServerPlayer p : server.getPlayerList().getPlayers()) {
						if (RiftPortalManager.isOwnerOfServer(server, p)) {
							host = p;
							break;
						}
					}
					if (host != null) {
						final ServerPlayer targetHost = host;
						server.execute(() -> player.teleportTo(
								targetHost.level(),
								targetHost.getX() + 1.5,
								targetHost.getY(),
								targetHost.getZ() + 1.5,
								Set.of(),
								targetHost.getYRot(),
								targetHost.getXRot(),
								false
						));
					}
				}
			}

			if (owner && RiftPortalManager.lastHomePortalReturnPos != null) {
				BlockPos ret = RiftPortalManager.lastHomePortalReturnPos;
				RiftPortalManager.lastHomePortalReturnPos = null;
				server.execute(() -> player.teleportTo(
						player.level(), ret.getX() + 0.5, ret.getY(), ret.getZ() + 0.5,
						Set.of(), player.getYRot(), player.getXRot(), false
				));
			}
		});

		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			GlobalTabSync.clearViewer(handler.getPlayer().getUUID());
		});

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			RiftPortalManager.tickServer(server);
			GlobalTabSync.tick(server);

			if (PENDING_COOKIE_REQUESTS.isEmpty()) return;
			Iterator<Map.Entry<UUID, Integer>> it = PENDING_COOKIE_REQUESTS.entrySet().iterator();
			while (it.hasNext()) {
				var entry = it.next();
				int ticksLeft = entry.getValue() - 1;
				if (ticksLeft <= 0) {
					it.remove();
					ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
					if (player != null) {
						TransferHandler.requestTravelCookie(player);
					}
				} else {
					entry.setValue(ticksLeft);
				}
			}
		});

		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
			RiftCommands.register(dispatcher);

			dispatcher.register(Commands.literal("newchapter")
					.executes(ctx -> {
						ServerPlayer player = ctx.getSource().getPlayerOrException();
						if (!RiftPortalManager.isOwnerOfServer(ctx.getSource().getServer(), player)) {
							player.sendSystemMessage(Component.literal("§c[Foreverweave] You can only start a new chapter in your own home world!"));
							return 1;
						}
						ChapterManager.startNewChapter(player, "Unnamed Chapter");
						return 1;
					})
					.then(Commands.argument("name", StringArgumentType.greedyString())
							.executes(ctx -> {
								ServerPlayer player = ctx.getSource().getPlayerOrException();
								if (!RiftPortalManager.isOwnerOfServer(ctx.getSource().getServer(), player)) {
									player.sendSystemMessage(Component.literal("§c[Foreverweave] You can only start a new chapter in your own home world!"));
									return 1;
								}
								ChapterManager.startNewChapter(player, StringArgumentType.getString(ctx, "name"));
								return 1;
							})
					)
			);

			dispatcher.register(Commands.literal("chapters")
					.executes(ctx -> {
						ServerPlayer player = ctx.getSource().getPlayerOrException();
						if (!RiftPortalManager.isOwnerOfServer(ctx.getSource().getServer(), player)) {
							player.sendSystemMessage(Component.literal("§c[Foreverweave] Chapter history is only available in your own home world."));
							return 1;
						}
						var list = ChapterWorldData.get(player.level()).getChapters();
						if (list.isEmpty()) {
							player.sendSystemMessage(Component.literal("§7No past chapters recorded yet."));
						} else {
							player.sendSystemMessage(Component.literal("§6=== Past Chapters ==="));
							for (var c : list) {
								player.sendSystemMessage(Component.literal("§e#" + c.number() + " (" + c.name() + "): §f" + c.stashPos().toShortString()));
							}
						}
						return 1;
					})
			);
		});
	}
}
