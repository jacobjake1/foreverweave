package com.example.foreverweave.client.mixin;

import com.example.foreverweave.client.BackgroundHostManager;
import com.example.foreverweave.client.ForeverweaveClient;
import com.example.foreverweave.portal.TransferHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.TransferState;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.Map;

@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class ClientCommonPacketListenerMixin {

    @Shadow @Final protected Minecraft minecraft;
    @Shadow @Final protected Map<Identifier, byte[]> serverCookies;

    @Inject(method = "handleTransfer", at = @At("HEAD"), cancellable = true)
    private void foreverweave$allowSingleplayerTransfer(ClientboundTransferPacket packet, CallbackInfo ci) {
        IntegratedServer localServer = this.minecraft.getSingleplayerServer();
        if (localServer != null && !BackgroundHostManager.isAwayFromHome()) {
            ci.cancel();

            String targetAddress = packet.host() + ":" + packet.port();
            ServerData serverData = new ServerData("Foreverweave Rift", targetAddress, ServerData.Type.OTHER);
            Map<Identifier, byte[]> cookiesCopy = new HashMap<>(this.serverCookies);

            this.minecraft.execute(() -> {
                byte[] freshInv = BackgroundHostManager.serializeClientInventory(this.minecraft);
                if (freshInv != null && freshInv.length > 0) {
                    cookiesCopy.put(TransferHandler.TRAVEL_INV_COOKIE, freshInv);
                }

                if (this.minecraft.player != null) {
                    var uuid = this.minecraft.player.getUUID();
                    TransferHandler.markRiftTransfer(uuid);
                    localServer.execute(() -> {
                        ServerPlayer sp = localServer.getPlayerList().getPlayer(uuid);
                        if (sp != null) {
                            sp.getInventory().clearContent();
                        }
                    });
                }

                BackgroundHostManager.detachToBackground(localServer);
                BackgroundHostManager.setDetaching(true);
                ForeverweaveClient.setTransferringOut(true);

                ((MinecraftClientAccessor) (Object) this.minecraft).foreverweave$setSingleplayerServer(null);

                if (this.minecraft.level != null) {
                    this.minecraft.level.disconnect(Component.literal("Entering Rift"));
                }
                this.minecraft.disconnectWithProgressScreen();
                BackgroundHostManager.setDetaching(false);

                TransferState transferState = new TransferState(cookiesCopy, Map.of(), false);
                ConnectScreen.startConnecting(
                        new TitleScreen(),
                        this.minecraft,
                        ServerAddress.parseString(targetAddress),
                        serverData,
                        false,
                        transferState
                );
            });
        }
    }
}
