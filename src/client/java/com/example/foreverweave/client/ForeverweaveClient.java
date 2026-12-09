package com.example.foreverweave.client;

import com.example.foreverweave.bridge.FriendRegistry;
import com.example.foreverweave.bridge.PortalSyncPayload;
import com.example.foreverweave.bridge.PresenceRelayClient;
import com.example.foreverweave.bridge.RiftBridgeNetwork;
import com.example.foreverweave.bridge.RiftChatState;
import com.example.foreverweave.bridge.RiftSessionManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.HashSet;
import java.util.Set;

public class ForeverweaveClient implements ClientModInitializer {
	private static boolean transferringOut = false;
	private static boolean returningHome = false;
	private static boolean lastScreenWasPause = false;
	private static int snapshotTickCounter = 0;
	private static int remoteHeartbeatCounter = 0;

	public static boolean isPauseScreenOpen() {
		return lastScreenWasPause;
	}

	public static void setTransferringOut(boolean value) {
		transferringOut = value;
	}

	private static boolean isFriendInSameWorld(Minecraft client, String friendUsername) {
		if (client.getConnection() == null) return false;
		for (var info : client.getConnection().getOnlinePlayers()) {
			if (info.getTabListDisplayName() != null) continue;
			if (info.getProfile().name().equalsIgnoreCase(friendUsername)) {
				return true;
			}
		}
		return false;
	}

	private static void triggerReturnHome(Minecraft client) {
		if (!BackgroundHostManager.hasBackgroundWorld() || !BackgroundHostManager.isAwayFromHome()) {
			if (client.player != null) {
				client.player.sendSystemMessage(Component.literal("§6[Foreverweave] §fYou are already in your own world!"));
			}
			return;
		}
		returningHome = true;
		BackgroundHostManager.snapshotRemoteInventory(client);
		if (client.getConnection() != null) {
			client.getConnection().getConnection().disconnect(Component.literal("Returning to home world"));
		}
		BackgroundHostManager.returnToBackgroundWorld(client);
	}

	@Override
	public void onInitializeClient() {
		HudElementRegistry.attachElementAfter(
				VanillaHudElements.CHAT,
				Identifier.fromNamespaceAndPath("foreverweave", "portal_holograms"),
				(graphics, tickCounter) -> PortalHologramHud.render(graphics)
		);

		ClientPlayNetworking.registerGlobalReceiver(PortalSyncPayload.TYPE, (payload, context) -> {
			Minecraft client = context.client();
			client.execute(() -> {
				if (client.level != null) {
					String currentDim = client.level.dimension().identifier().toString();
					ClientPortalCache.applyRemotePayload(client, currentDim, payload.serializedPortals());
				}
			});
		});

		RiftBridgeNetwork.setClientFallbackMessageHandler(component -> {
			Minecraft client = Minecraft.getInstance();
			client.execute(() -> {
				if (client.player != null) {
					client.player.sendSystemMessage(component);
				}
			});
		});

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			lastScreenWasPause = screen instanceof PauseScreen;
			if (screen instanceof PauseScreen) {
				ScreenEvents.remove(screen).register(removed -> {
					if (!transferringOut && !returningHome) {
						lastScreenWasPause = false;
					}
				});
			}
		});


		ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
			if (!RiftChatState.isRiftChatEnabled()) return true;

			Minecraft client = Minecraft.getInstance();
			if (client.player == null) return true;

			Set<String> allFriends = new HashSet<>(RiftSessionManager.getApprovedSessionFriends());
			allFriends.addAll(FriendRegistry.getSavedFriends());
			String myName = client.getUser().getName();

			boolean anyRemoteFriendOnline = false;
			for (String friend : allFriends) {
				if (friend.equalsIgnoreCase(myName)) continue;
				if (!isFriendInSameWorld(client, friend) && PresenceRelayClient.isPeerOnline(friend)) {
					anyRemoteFriendOnline = true;
					break;
				}
			}

			if (!anyRemoteFriendOnline) return true;

			for (String friend : allFriends) {
				if (friend.equalsIgnoreCase(myName)) continue;
				if (!isFriendInSameWorld(client, friend)) {
					PresenceRelayClient.sendToUsername(friend, "CHAT", message);
				}
			}

			Component formatted = Component.literal("§d[Rift Chat] §b" + myName + "§f: " + message);
			if (client.getSingleplayerServer() != null) {
				client.getSingleplayerServer().execute(() -> {
					for (var p : client.getSingleplayerServer().getPlayerList().getPlayers()) {
						p.sendSystemMessage(formatted);
					}
				});
			} else {
				client.player.sendSystemMessage(formatted);
				if (client.getCurrentServer() != null) {
					String[] hp = client.getCurrentServer().ip.split(":");
					int port = hp.length == 2 ? Integer.parseInt(hp[1]) : 25565;
					RiftBridgeNetwork.sendPacket(hp[0], port, "CHAT", myName, message);
				}
			}

			return false;
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			ClientPortalCache.tick(client);
			if (BackgroundHostManager.isAwayFromHome() && client.player != null && !HeadlessHostWindow.isSleepingInBackground()) {
				snapshotTickCounter++;
				if (snapshotTickCounter >= 600) {
					snapshotTickCounter = 0;
					BackgroundHostManager.snapshotRemoteInventory(client);
				}

				remoteHeartbeatCounter++;
				if (remoteHeartbeatCounter >= 500) {
					remoteHeartbeatCounter = 0;
					if (client.getCurrentServer() != null) {
						String[] hp = client.getCurrentServer().ip.split(":");
						int port = hp.length == 2 ? Integer.parseInt(hp[1]) : 25565;
						RiftBridgeNetwork.sendPacket(hp[0], port, "HELLO", client.getUser().getName(), "LINK");
					}
				}
			} else {
				snapshotTickCounter = 0;
				remoteHeartbeatCounter = 0;
			}
		});

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			transferringOut = false;
			returningHome = false;
			lastScreenWasPause = false;
			if (client.getSingleplayerServer() != null) {
				BackgroundHostManager.ensureLocalBridgeOpen(client.getSingleplayerServer());
			}
			if (BackgroundHostManager.isAwayFromHome() && client.getCurrentServer() != null) {
				String[] hp = client.getCurrentServer().ip.split(":");
				int port = hp.length == 2 ? Integer.parseInt(hp[1]) : 25565;
				String myName = client.getUser().getName();
				RiftBridgeNetwork.sendPacket(hp[0], port, "HELLO", myName, "LINK");
			} else if (!BackgroundHostManager.isAwayFromHome() && BackgroundHostManager.hasBackgroundWorld()) {
				BackgroundHostManager.onReturnedHome();
			}
		});

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			if (!BackgroundHostManager.hasBackgroundWorld() || HeadlessHostWindow.isSleepingInBackground()) return;

			if (lastScreenWasPause) {
				lastScreenWasPause = false;
				BackgroundHostManager.shutdownBackgroundServer();
				return;
			}

			if (!transferringOut && !returningHome) {
				BackgroundHostManager.returnToBackgroundWorld(client);
			}
		});

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			dispatcher.register(ClientCommands.literal("rifthome")
					.executes(ctx -> {
						triggerReturnHome(Minecraft.getInstance());
						return 1;
					})
			);

			dispatcher.register(ClientCommands.literal("riftsleep")
					.executes(ctx -> {
						Minecraft client = Minecraft.getInstance();
						client.execute(() -> HeadlessHostWindow.enterSleepMode(client));
						return 1;
					})
			);
		});
	}
}
