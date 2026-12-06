package com.example.foreverweave.mixin;

import com.example.foreverweave.bridge.FriendRegistry;
import com.example.foreverweave.bridge.PresenceRelayClient;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PlayerAdvancements.class)
public abstract class PlayerAdvancementsMixin {

    @Shadow private ServerPlayer player;

    @WrapOperation(
            method = "award",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"
            ),
            require = 0
    )
    private void foreverweave$broadcastAdvancementToFriends(PlayerList instance, Component message, boolean overlay, Operation<Void> original) {
        original.call(instance, message, overlay);

        String senderName = this.player.getGameProfile().name();
        String frame = "TASK";
        String title = message.getString();

        if (message.getContents() instanceof TranslatableContents tc) {
            String key = tc.getKey();
            if (key.endsWith(".challenge")) {
                frame = "CHALLENGE";
            } else if (key.endsWith(".goal")) {
                frame = "GOAL";
            }
            Object[] args = tc.getArgs();
            if (args.length >= 2 && args[1] instanceof Component titleComp) {
                title = titleComp.getString();
            }
        }

        String payload = frame + "|" + title;
        for (String friend : FriendRegistry.getSavedFriends()) {
            if (!friend.equalsIgnoreCase(senderName)) {
                PresenceRelayClient.sendToUsername(friend, "ADVANCEMENT", payload);
            }
        }
    }
}
