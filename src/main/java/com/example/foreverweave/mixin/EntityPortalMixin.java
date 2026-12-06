package com.example.foreverweave.mixin;

import com.example.foreverweave.portal.RiftPortalData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Portal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public abstract class EntityPortalMixin {

    @Inject(method = "setAsInsidePortal", at = @At("HEAD"), cancellable = true)
    private void foreverweave$preventVanillaNetherTeleport(Portal portal, BlockPos pos, CallbackInfo ci) {
        if (RiftPortalData.isProtectedWater(pos)) {
            ci.cancel();
        }
    }
}
