package com.example.foreverweave.client.mixin;

import com.example.foreverweave.client.ClientPortalCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.PortalParticle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PortalParticle.class)
public abstract class PortalParticleMixin extends SingleQuadParticle {

    protected PortalParticleMixin(ClientLevel level, double x, double y, double z, TextureAtlasSprite sprite) {
        super(level, x, y, z, sprite);
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void foreverweave$recolorPortalParticle(ClientLevel level, double x, double y, double z, double xd, double yd, double zd, TextureAtlasSprite sprite, CallbackInfo ci) {
        // PortalParticle starts at (x + xd, y + yd, z + zd) and pulls back to target (x, y, z)
        BlockPos targetPos = BlockPos.containing(x, y, z);
        Integer customRgb = ClientPortalCache.getColorAt(targetPos);
        if (customRgb != null) {
            float shade = this.random.nextFloat() * 0.35f + 0.65f;
            this.rCol = (((customRgb >> 16) & 0xFF) / 255.0f) * shade;
            this.gCol = (((customRgb >> 8) & 0xFF) / 255.0f) * shade;
            this.bCol = ((customRgb & 0xFF) / 255.0f) * shade;
        }
    }
}
