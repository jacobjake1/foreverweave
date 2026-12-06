package com.example.foreverweave.mixin;

import com.example.foreverweave.portal.RiftPortalData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FlowingFluid.class)
public abstract class FlowingFluidMixin {

    @Inject(method = "spread", at = @At("HEAD"), cancellable = true)
    private void foreverweave$preventPortalWaterSpill(ServerLevel level, BlockPos pos, BlockState blockState, FluidState fluidState, CallbackInfo ci) {
        if (RiftPortalData.isProtectedWater(pos)) {
            ci.cancel();
        }
    }

    @Inject(method = "getHeight", at = @At("HEAD"), cancellable = true)
    private void foreverweave$fullBlockHeightForPortalWater(FluidState state, BlockGetter level, BlockPos pos, CallbackInfoReturnable<Float> cir) {
        if (RiftPortalData.isProtectedWater(pos)) {
            cir.setReturnValue(1.0f);
        }
    }
}
