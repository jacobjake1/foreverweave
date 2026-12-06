package com.example.foreverweave.client.mixin;

import com.example.foreverweave.client.ClientPortalCache;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ColorResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RenderSectionRegion.class)
public abstract class RenderSectionRegionMixin {

    @Inject(method = "getBlockTint", at = @At("HEAD"), cancellable = true)
    private void foreverweave$tintPortalWaterInChunk(BlockPos pos, ColorResolver resolver, CallbackInfoReturnable<Integer> cir) {
        if (resolver == BiomeColors.WATER_COLOR_RESOLVER) {
            Integer customRgb = ClientPortalCache.getColorAt(pos);
            if (customRgb != null) {
                cir.setReturnValue(0xFF000000 | (customRgb & 0xFFFFFF));
            }
        }
    }
}
