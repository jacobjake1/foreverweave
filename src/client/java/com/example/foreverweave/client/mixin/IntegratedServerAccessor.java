package com.example.foreverweave.client.mixin;

import net.minecraft.client.server.IntegratedServer;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.UUID;

@Mixin(IntegratedServer.class)
public interface IntegratedServerAccessor {
    @Accessor("uuid")
    void foreverweave$setUuid(@Nullable UUID uuid);
}
