package com.example.foreverweave.client.mixin;

import com.example.foreverweave.Foreverweave;
import com.example.foreverweave.client.BackgroundHostManager;
import com.example.foreverweave.client.ForeverweaveClient;
import com.example.foreverweave.client.HeadlessHostWindow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MinecraftClientMixin {

    @Shadow @Nullable private IntegratedServer singleplayerServer;

    @Inject(method = "getSingleplayerServer", at = @At("HEAD"), cancellable = true)
    private void foreverweave$exposeBackgroundServerOnlyWhenNeeded(CallbackInfoReturnable<IntegratedServer> cir) {
        if (this.singleplayerServer == null && BackgroundHostManager.hasBackgroundWorld() && !BackgroundHostManager.isDetaching()) {
            if ((!BackgroundHostManager.isAwayFromHome() && !HeadlessHostWindow.isSleepingInBackground())
                    || ForeverweaveClient.isPauseScreenOpen()) {
                cir.setReturnValue(BackgroundHostManager.getHostedServer());
            }
        }
    }

    @Inject(method = "stop", at = @At("HEAD"))
    private void foreverweave$shutdownBackgroundOnExit(CallbackInfo ci) {
        Foreverweave.keepLocalServerAlive = false;
        BackgroundHostManager.shutdownBackgroundServer();
    }
}
