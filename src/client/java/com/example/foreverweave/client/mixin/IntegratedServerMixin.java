package com.example.foreverweave.client.mixin;

import com.example.foreverweave.Foreverweave;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.server.IntegratedServer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(IntegratedServer.class)
public abstract class IntegratedServerMixin {

    @Inject(method = "halt", at = @At("HEAD"), cancellable = true)
    private void foreverweave$preventIntegratedHaltWhileAway(boolean waitForServer, CallbackInfo ci) {
        if (Foreverweave.keepLocalServerAlive) {
            ci.cancel();
        }
    }

    @WrapOperation(
            method = "tickServer",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/client/server/IntegratedServer;paused:Z",
                    opcode = Opcodes.PUTFIELD
            )
    )
    private void foreverweave$neverPauseWhileHostingInBackground(IntegratedServer instance, boolean value, Operation<Void> original) {
        if (Foreverweave.keepLocalServerAlive) {
            original.call(instance, false);
            return;
        }
        original.call(instance, value);
    }
}
