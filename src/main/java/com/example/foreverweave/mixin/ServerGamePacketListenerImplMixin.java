package com.example.foreverweave.mixin;

import com.example.foreverweave.portal.TransferHandler;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {

    @Shadow public ServerPlayer player;

    @WrapOperation(
            method = "onDisconnect",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"
            ),
            require = 0
    )
    private void foreverweave$customRiftLeaveOnDisconnect(PlayerList instance, Component message, boolean overlay, Operation<Void> original) {
        if (TransferHandler.consumeRiftTransfer(this.player.getUUID())) {
            original.call(instance, Component.literal("§5✦ " + this.player.getName().getString() + " §7vanished into a Rift."), overlay);
            return;
        }
        original.call(instance, message, overlay);
    }

    @WrapOperation(
            method = "removePlayerFromWorld",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"
            ),
            require = 0
    )
    private void foreverweave$customRiftLeaveOnRemove(PlayerList instance, Component message, boolean overlay, Operation<Void> original) {
        if (TransferHandler.consumeRiftTransfer(this.player.getUUID())) {
            original.call(instance, Component.literal("§5✦ " + this.player.getName().getString() + " §7vanished into a Rift."), overlay);
            return;
        }
        original.call(instance, message, overlay);
    }
}
