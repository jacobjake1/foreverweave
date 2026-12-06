package com.example.foreverweave.client;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public class PortalHologramHud {

    public static void render(GuiGraphicsExtractor graphics) {
        var holograms = ClientPortalCache.getHolograms();
        if (holograms.isEmpty()) return;

        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null) return;

        Camera camera = client.getEntityRenderDispatcher().camera;
        if (camera == null) return;

        Vec3 camPos = camera.position();
        Quaternionf invCamRot = new Quaternionf(camera.rotation()).conjugate();
        float fov = client.options.fov().get().floatValue();
        float halfHeight = graphics.guiHeight() / 2.0f;
        float halfWidth = graphics.guiWidth() / 2.0f;
        float focalLength = halfHeight / (float) Math.tan(Math.toRadians(fov * 0.5));
        Font font = client.font;

        for (ClientPortalCache.HologramEntry holo : holograms) {
            double distSq = holo.topCenter().distanceToSqr(camPos);
            if (distSq > 196.0) continue; // Within 14 blocks

            Vector3f rel = new Vector3f(
                    (float) (holo.topCenter().x - camPos.x),
                    (float) (holo.topCenter().y - camPos.y),
                    (float) (holo.topCenter().z - camPos.z)
            );
            invCamRot.transform(rel);

            if (rel.z >= -0.2f) continue;

            float depth = -rel.z;
            int screenX = Math.round(halfWidth + (rel.x / depth) * focalLength);
            int screenY = Math.round(halfHeight - (rel.y / depth) * focalLength);

            Component label;
            if (holo.target() == null || holo.target().isBlank()) {
                label = Component.literal("✦ Unlinked Rift — Toss a renamed item")
                        .withStyle(Style.EMPTY.withColor(0x38BDF8));
            } else {
                Component statusDot = holo.online()
                        ? Component.literal(" ● Online").withStyle(Style.EMPTY.withColor(0x4ADE80))
                        : Component.literal(" ○ Offline").withStyle(Style.EMPTY.withColor(0x94A3B8));
                label = Component.literal("✦ → " + holo.target())
                        .withStyle(Style.EMPTY.withColor(holo.colorRgb() & 0xFFFFFF))
                        .append(statusDot);
            }

            int textW = font.width(label);
            int x1 = screenX - textW / 2 - 4;
            int y1 = screenY - 3;
            int x2 = screenX + textW / 2 + 4;
            int y2 = screenY + font.lineHeight + 2;

            graphics.fill(x1, y1, x2, y2, 0x880B1020);
            graphics.centeredText(font, label, screenX, screenY, 0xFFFFFFFF);
        }
    }
}
