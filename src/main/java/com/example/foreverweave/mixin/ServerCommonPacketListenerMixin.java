package com.example.foreverweave.mixin;

import com.example.foreverweave.portal.TransferHandler;
import net.minecraft.network.protocol.cookie.ServerboundCookieResponsePacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class ServerCommonPacketListenerMixin {

    @Inject(method = "handleCookieResponse", at = @At("HEAD"), cancellable = true)
    private void foreverweave$onCookieResponse(ServerboundCookieResponsePacket packet, CallbackInfo ci) {
        if (packet.key().equals(TransferHandler.TRAVEL_INV_COOKIE)) {
            if ((Object) this instanceof ServerGamePacketListenerImpl gameListener) {
                gameListener.getPlayer().level().getServer().execute(() ->
                        TransferHandler.applyTravelCookie(gameListener.getPlayer(), packet.payload())
                );
            }
            ci.cancel();
        }
    }
}
