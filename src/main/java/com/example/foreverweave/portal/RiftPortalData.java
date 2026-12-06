package com.example.foreverweave.portal;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class RiftPortalData extends SavedData {
    public static final int UNLINKED_COLOR = 0x38BDF8;
    private static final Set<BlockPos> ALL_PORTAL_WATER_BLOCKS = ConcurrentHashMap.newKeySet();
    private static final Set<BlockPos> CLIENT_PORTAL_WATER_BLOCKS = ConcurrentHashMap.newKeySet();

    public record PortalEntry(String target, BlockPos anchorPos, List<BlockPos> waterBlocks, int colorRgb) {
        public static final Codec<PortalEntry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("target").forGetter(PortalEntry::target),
                BlockPos.CODEC.fieldOf("anchorPos").forGetter(PortalEntry::anchorPos),
                BlockPos.CODEC.listOf().fieldOf("waterBlocks").forGetter(PortalEntry::waterBlocks),
                Codec.INT.optionalFieldOf("colorRgb", UNLINKED_COLOR).forGetter(PortalEntry::colorRgb)
        ).apply(instance, PortalEntry::new));

        public boolean isLinked() {
            return target != null && !target.isBlank();
        }
    }

    public static int computeColorForTarget(String target) {
        if (target == null || target.isBlank()) return UNLINKED_COLOR;
        float hue = ((target.toLowerCase().hashCode() & 0xFFFF) / 65535.0f);
        return Color.HSBtoRGB(hue, 0.85f, 1.0f) & 0xFFFFFF;
    }

    public static void syncClientWaterBlocks(Collection<BlockPos> blocks) {
        CLIENT_PORTAL_WATER_BLOCKS.clear();
        CLIENT_PORTAL_WATER_BLOCKS.addAll(blocks);
    }

    public static final Codec<RiftPortalData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            PortalEntry.CODEC.listOf().optionalFieldOf("portals", List.of()).forGetter(d -> d.portals)
    ).apply(instance, RiftPortalData::new));

    public static final SavedDataType<RiftPortalData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("foreverweave", "portals"),
            () -> new RiftPortalData(List.of()),
            CODEC,
            DataFixTypes.LEVEL
    );

    private final List<PortalEntry> portals;

    public RiftPortalData(List<PortalEntry> portals) {
        this.portals = new ArrayList<>(portals);
        for (PortalEntry entry : this.portals) {
            ALL_PORTAL_WATER_BLOCKS.addAll(entry.waterBlocks());
        }
    }

    public static boolean isProtectedWater(BlockPos pos) {
        return ALL_PORTAL_WATER_BLOCKS.contains(pos) || CLIENT_PORTAL_WATER_BLOCKS.contains(pos);
    }

    public static RiftPortalData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    public List<PortalEntry> getPortals() {
        return portals;
    }

    public void addOrReplacePortal(String target, BlockPos anchorPos, List<BlockPos> waterBlocks) {
        String cleanTarget = target == null ? "" : target.trim();
        int color = computeColorForTarget(cleanTarget);
        portals.removeIf(p -> p.anchorPos().distSqr(anchorPos) <= 9);
        portals.add(new PortalEntry(cleanTarget, anchorPos.immutable(), List.copyOf(waterBlocks), color));
        ALL_PORTAL_WATER_BLOCKS.addAll(waterBlocks);
        setDirty();
    }

    public void removePortalAt(BlockPos pos) {
        portals.removeIf(p -> {
            if (p.waterBlocks().contains(pos) || p.anchorPos().equals(pos)) {
                ALL_PORTAL_WATER_BLOCKS.removeAll(p.waterBlocks());
                return true;
            }
            return false;
        });
        setDirty();
    }

    public PortalEntry getPortalAt(BlockPos pos) {
        for (PortalEntry entry : portals) {
            if (entry.waterBlocks().contains(pos)) {
                return entry;
            }
        }
        return null;
    }

    public PortalEntry findNearestPortal(BlockPos pos, double maxDist) {
        PortalEntry best = null;
        double bestSq = maxDist * maxDist;
        for (PortalEntry entry : portals) {
            double d = entry.anchorPos().distSqr(pos);
            if (d <= bestSq) {
                bestSq = d;
                best = entry;
            }
        }
        return best;
    }
}
