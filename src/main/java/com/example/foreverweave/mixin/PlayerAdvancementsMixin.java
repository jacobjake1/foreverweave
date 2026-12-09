package com.example.foreverweave.mixin;

import com.example.foreverweave.bridge.FriendRegistry;
import com.example.foreverweave.bridge.PresenceRelayClient;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerAdvancements.class)
public abstract class PlayerAdvancementsMixin {

    @Shadow private ServerPlayer player;

    @Shadow public abstract AdvancementProgress getOrStartProgress(AdvancementHolder advancement);

    @Inject(method = "award", at = @At("RETURN"))
    private void foreverweave$broadcastAdvancementToFriends(AdvancementHolder advancement, String criterionKey, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue()) return;
        if (!this.getOrStartProgress(advancement).isDone()) return;

        advancement.value().display().ifPresent(display -> {
            String senderName = this.player.getGameProfile().name();
            String frame = "TASK";
            if (display.type() == AdvancementType.CHALLENGE) {
                frame = "CHALLENGE";
            } else if (display.type() == AdvancementType.GOAL) {
                frame = "GOAL";
            }

            String title = display.title().getString();
            String payload = frame + "|" + title;

            for (String friend : FriendRegistry.getSavedFriends()) {
                if (!friend.equalsIgnoreCase(senderName)) {
                    PresenceRelayClient.sendToUsername(friend, "ADVANCEMENT", payload);
                }
            }
        });
    }
}
