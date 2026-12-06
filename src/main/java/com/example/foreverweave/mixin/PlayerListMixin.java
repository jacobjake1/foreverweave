package com.example.foreverweave.mixin;

import com.example.foreverweave.bridge.FriendRegistry;
import com.example.foreverweave.bridge.RiftBridgeNetwork;
import com.example.foreverweave.bridge.RiftSessionManager;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.net.SocketAddress;

@Mixin(PlayerList.class)
public abstract class PlayerListMixin {

    @Shadow @Final private MinecraftServer server;

    private boolean isWorldOwner(String username) {
        if (this.server.getSingleplayerProfile() != null
                && this.server.getSingleplayerProfile().name().equalsIgnoreCase(username)) {
            return true;
        }
        String bridgeOwner = RiftBridgeNetwork.getOwnerName();
        return bridgeOwner != null && !bridgeOwner.isEmpty() && bridgeOwner.equalsIgnoreCase(username);
    }

    @Inject(method = "canPlayerLogin", at = @At("HEAD"), cancellable = true)
    private void foreverweave$enforceFriendWhitelist(SocketAddress address, NameAndId nameAndId, CallbackInfoReturnable<Component> cir) {
        String username = nameAndId.name();

        if (isWorldOwner(username)) {
            return;
        }

        boolean allowed = FriendRegistry.isFriend(username) || RiftSessionManager.isApprovedForSession(username);
        if (!allowed) {
            cir.setReturnValue(Component.literal("§d[Foreverweave] §cYou must be added or approved via Rift before entering this world."));
        }
    }

    @Inject(method = "broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V", at = @At("HEAD"), cancellable = true)
    private void foreverweave$replaceVanillaJoinAndLeaveMessages(Component message, boolean overlay, CallbackInfo ci) {
        if (!this.server.isSingleplayer()) return;
        if (!(message.getContents() instanceof TranslatableContents tc)) return;

        String key = tc.getKey();
        Object[] args = tc.getArgs();
        String rawName = (args.length > 0 && args[0] instanceof Component c) ? c.getString() : (args.length > 0 ? String.valueOf(args[0]) : "");
        String playerName = rawName.replaceAll("§.", "").trim();
        if (playerName.isEmpty()) return;

        if ("multiplayer.player.joined".equals(key) || "multiplayer.player.joined.renamed".equals(key)) {
            ci.cancel();
            if (!isWorldOwner(playerName)) {
                PlayerList self = (PlayerList) (Object) this;
                self.broadcastSystemMessage(Component.literal("§d✦ " + playerName + " §femerged from a Rift."), false);
                ServerPlayer joined = self.getPlayerByName(playerName);
                if (joined != null) {
                    joined.level().playSound(null, joined.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.7f, 1.1f);
                }
            }
        } else if ("multiplayer.player.left".equals(key)) {
            ci.cancel();
            if (!isWorldOwner(playerName)) {
                PlayerList self = (PlayerList) (Object) this;
                self.broadcastSystemMessage(Component.literal("§5✦ " + playerName + " §7vanished into a Rift."), false);
            }
        }
    }
}
