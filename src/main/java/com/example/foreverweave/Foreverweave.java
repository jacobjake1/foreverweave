package com.example.foreverweave;

import com.example.foreverweave.bridge.FriendRegistry;
import com.example.foreverweave.bridge.GlobalTabSync;
import com.example.foreverweave.bridge.PortalSyncPayload;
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
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.level.storage.LevelResource;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Foreverweave implements ModInitializer {
	public static volatile boolean keepLocalServerAlive = false;
	private static final Map<UUID, Integer> PENDING_COOKIE_REQUESTS = new ConcurrentHashMap<>();
	private static volatile String lastCapturedE4mcDomain = "";

	@Override
	public void onInitialize() {
		PayloadTypeRegistry.clientboundPlay().register(PortalSyncPayload.TYPE, PortalSyncPayload.STREAM_CODEC);

		// Prevent Lithium chunk-section block counting collision when hosting + visiting simultaneously
		if (FabricLoader.getInstance().isModLoaded("lithium")) {
			try {
				Path lithiumCfg = FabricLoader.getInstance().getConfigDir().resolve("lithium.properties");
				String existing = Files.exists(lithiumCfg) ? Files.readString(lithiumCfg) : "";
				if (!existing.contains("mixin.world.chunk_ticking")) {
					Files.createDirectories(lithiumCfg.getParent());
					Files.writeString(
							lithiumCfg,
							existing + (existing.isEmpty() || existing.endsWith("\n") ? "" : "\n") + "mixin.world.chunk_ticking=false\n",
							StandardOpenOption.CREATE,
							StandardOpenOption.APPEND
					);
				}
			} catch (Exception ignored) {
			}
		}

		// Strictly match assigned e4mc subdomains (e.g. "word-word.ca.e4mc.link"), never bare relay hosts like "na.e4mc.link"
		Pattern e4mcPattern = Pattern.compile("([a-zA-Z0-9-]+\\.[a-z]{2}\\.e4mc\\.link)");
		Logger rootLogger = (Logger) LogManager.getRootLogger();
		AbstractAppender e4mcAppender = new AbstractAppender("ForeverweaveE4mcWatcher", null, null, false, Property.EMPTY_ARRAY) {
			@Override
			public void append(LogEvent event) {
				if (event == null || event.getMessage() == null) return;
				String msg = event.getMessage().getFormattedMessage();
				if (msg != null && (msg.contains("Domain assigned:") || msg.contains("Local game hosted on domain"))) {
					Matcher m = e4mcPattern.matcher(msg);
					if (m.find()) {
						String domain = m.group(1);
						if (!domain.equalsIgnoreCase(lastCapturedE4mcDomain)) {
							lastCapturedE4mcDomain = domain;
							RiftBridgeNetwork.setPublicHostOverride(domain, 25565);
						}
					}
				}
			}
		};
		e4mcAppender.start();
		rootLogger.addAppender(e4mcAppender);

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			if (server.getPort() > 0) {
				RiftBridgeNetwork.startBridge(server, server.getPort(), "DedicatedServer");
			}
		});

		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			lastCapturedE4mcDomain = "";
			RiftBridgeNetwork.stopBridge();
		});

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

				// Recover traveling inventory only if recovery file is strictly newer than the local world save
				Path recoveryFile = FabricLoader.getInstance().getConfigDir()
						.resolve("foreverweave")
						.resolve("recovery_" + player.getUUID() + ".dat");
				if (Files.exists(recoveryFile)) {
					try {
						byte[] recoveryBytes = Files.readAllBytes(recoveryFile);
						Files.deleteIfExists(recoveryFile);
						if (recoveryBytes.length > 0) {
							CompoundTag tag = NbtIo.readCompressed(new ByteArrayInputStream(recoveryBytes), NbtAccounter.unlimitedHeap());
							long savedAtMs = tag.getLongOr("SavedAtMs", 0L);

							Path localPlayerDat = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(player.getUUID() + ".dat");
							Path levelDat = server.getWorldPath(LevelResource.LEVEL_DATA_FILE);
							long worldLastSavedMs = 0L;
							if (Files.exists(localPlayerDat)) {
								worldLastSavedMs = Math.max(worldLastSavedMs, Files.getLastModifiedTime(localPlayerDat).toMillis());
							}
							if (Files.exists(levelDat)) {
								worldLastSavedMs = Math.max(worldLastSavedMs, Files.getLastModifiedTime(levelDat).toMillis());
							}

							if (savedAtMs > worldLastSavedMs && tag.contains("Slots")) {
								PENDING_COOKIE_REQUESTS.remove(player.getUUID());
								server.execute(() -> {
									TransferHandler.applyTravelCookie(player, recoveryBytes);
									player.sendSystemMessage(Component.literal("§a[Foreverweave] §fCrash recovery: restored your traveling inventory!"));
								});
							}
						}
					} catch (Exception ignored) {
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
			RiftBridgeNetwork.tickPortalSync(server);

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
