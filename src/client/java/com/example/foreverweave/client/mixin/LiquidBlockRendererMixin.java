package com.example.foreverweave.client.mixin;

import com.example.foreverweave.client.ClientPortalCache;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.Fluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FluidRenderer.class)
public abstract class LiquidBlockRendererMixin {

    private static boolean isPortalOrCornerNeighbor(BlockPos pos) {
        if (ClientPortalCache.getColorAt(pos) != null) return true;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                if (ClientPortalCache.getColorAt(pos.offset(dx, 0, dz)) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    @Inject(method = "calculateAverageHeight", at = @At("HEAD"), cancellable = true)
    private void foreverweave$flatTopWaterCeiling(BlockAndTintGetter level, Fluid fluid, float height, float heightNorth, float heightWest, BlockPos pos, CallbackInfoReturnable<Float> cir) {
        if (isPortalOrCornerNeighbor(pos)) {
            cir.setReturnValue(1.0f);
        }
    }
}
