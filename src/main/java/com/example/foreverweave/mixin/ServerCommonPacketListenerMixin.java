package com.example.foreverweave.mixin;

import com.example.foreverweave.bridge.RiftBridgeNetwork;
import com.example.foreverweave.portal.TransferHandler;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.cookie.ServerboundCookieResponsePacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class ServerCommonPacketListenerMixin {

    @Unique
    private static final Pattern E4MC_DOMAIN_PATTERN = Pattern.compile("([a-zA-Z0-9.-]+\\.e4mc\\.link)");

    @Unique
    private static String lastDetectedE4mcDomain = "";

    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"))
    private void foreverweave$captureE4mcDomainFromSystemChatPacket(Packet<?> packet, CallbackInfo ci) {
        if (packet instanceof ClientboundSystemChatPacket chatPacket && chatPacket.content() != null) {
            String raw = chatPacket.content().getString();
            if (raw.contains(".e4mc.link")) {
                Matcher m = E4MC_DOMAIN_PATTERN.matcher(raw);
                if (m.find()) {
                    String domain = m.group(1);
                    if (!domain.equalsIgnoreCase(lastDetectedE4mcDomain)) {
                        lastDetectedE4mcDomain = domain;
                        RiftBridgeNetwork.setPublicHostOverride(domain, 25565);
                        System.out.println("[Foreverweave] Captured e4mc tunnel domain: " + domain);
                    }
                }
            }
        }
    }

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
