git pushpackage com.example.foreverweave.client.mixin;

import com.example.foreverweave.client.ClientPortalCache;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BiomeColors.class)
public abstract class BiomeColorsMixin {

    @Inject(method = "getAverageWaterColor", at = @At("HEAD"), cancellable = true)
    private static void foreverweave$tintPortalWaterInVanillaAndSodium(BlockAndTintGetter level, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        Integer portalColor = ClientPortalCache.getColorAt(pos);
        if (portalColor != null) {
            cir.setReturnValue(portalColor);
        }
    }
}
