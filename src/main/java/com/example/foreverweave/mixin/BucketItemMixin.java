package com.example.foreverweave.mixin;

import com.example.foreverweave.portal.RiftPortalManager;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BucketItem.class)
public abstract class BucketItemMixin {

    @Inject(method = "use", at = @At("HEAD"), cancellable = true)
    private void foreverweave$preventScoopingNewPortalWater(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (RiftPortalManager.isBucketLocked(player.getUUID())) {
            cir.setReturnValue(InteractionResult.SUCCESS);
        }
    }
}
