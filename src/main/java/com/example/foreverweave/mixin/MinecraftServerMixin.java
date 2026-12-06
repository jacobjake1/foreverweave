package com.example.foreverweave.mixin;

import com.example.foreverweave.Foreverweave;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {

    @Inject(method = "acceptsTransfers", at = @At("HEAD"), cancellable = true)
    private void foreverweave$allowTransfers(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(true);
    }

    @Inject(method = "usesAuthentication", at = @At("HEAD"), cancellable = true)
    private void foreverweave$allowDevOfflineJoin(CallbackInfoReturnable<Boolean> cir) {
        if (FabricLoader.getInstance().isDevelopmentEnvironment()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "halt", at = @At("HEAD"), cancellable = true)
    private void foreverweave$preventHaltWhileAway(boolean waitForServer, CallbackInfo ci) {
        if (Foreverweave.keepLocalServerAlive) {
            ci.cancel();
        }
    }
}
