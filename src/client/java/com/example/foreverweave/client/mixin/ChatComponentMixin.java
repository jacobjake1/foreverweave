package com.example.foreverweave.client.mixin;

import com.example.foreverweave.client.BackgroundHostManager;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {

    @Inject(method = "clearMessages", at = @At("HEAD"), cancellable = true)
    private void foreverweave$keepChatHistoryDuringRiftSession(boolean clearSentMsgHistory, CallbackInfo ci) {
        if (BackgroundHostManager.hasBackgroundWorld()) {
            ci.cancel();
        }
    }
}
