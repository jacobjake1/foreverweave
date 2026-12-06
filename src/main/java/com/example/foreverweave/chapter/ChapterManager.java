package com.example.foreverweave.chapter;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelData;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class ChapterManager {
    private static final double MIN_BUBBLE_DISTANCE = 100_000.0;
    private static final double MIN_BUBBLE_DISTANCE_SQ = MIN_BUBBLE_DISTANCE * MIN_BUBBLE_DISTANCE;

    public static void startNewChapter(ServerPlayer player, String chapterName) {
        ServerLevel overworld = player.level().getServer().overworld();
        BlockPos oldPos = player.blockPosition();

        // 1. Collect all player items + Ender Chest items
        List<ItemStack> itemsToStash = new ArrayList<>();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty()) {
                itemsToStash.add(stack.copy());
                player.getInventory().setItem(i, ItemStack.EMPTY);
            }
        }
        for (int i = 0; i < player.getEnderChestInventory().getContainerSize(); i++) {
            ItemStack stack = player.getEnderChestInventory().getItem(i);
            if (!stack.isEmpty()) {
                itemsToStash.add(stack.copy());
                player.getEnderChestInventory().setItem(i, ItemStack.EMPTY);
            }
        }

        // 2. Spawn Time Capsule double chest at old base
        stashItemsInDoubleChest(overworld, oldPos, itemsToStash);

        // 3. Record old chapter coordinates
        ChapterWorldData data = ChapterWorldData.get(overworld);
        data.addChapter(chapterName, oldPos);
        List<ChapterWorldData.ChapterRecord> allChapters = data.getChapters();
        int newChapterNum = allChapters.size() + 1;

        // 4. Build exclusion list: World Spawn + EVERY past base
        List<BlockPos> exclusionPoints = new ArrayList<>();
        exclusionPoints.add(overworld.getRespawnData().pos());
        for (ChapterWorldData.ChapterRecord record : allChapters) {
            exclusionPoints.add(record.stashPos());
        }

        // 5. Find safe dry land outside every 100k bubble
        BlockPos safeSpawn = findSafeDistantLocation(overworld, oldPos, exclusionPoints, allChapters.size());

        // 6. Reset player state & teleport
        player.setExperienceLevels(0);
        player.setExperiencePoints(0);
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(5.0f);

        player.setRespawnPosition(
                new ServerPlayer.RespawnConfig(
                        LevelData.RespawnData.of(overworld.dimension(), safeSpawn, 0.0f, 0.0f),
                        true
                ),
                false
        );
        player.teleportTo(
                overworld,
                safeSpawn.getX() + 0.5,
                safeSpawn.getY(),
                safeSpawn.getZ() + 0.5,
                Set.of(),
                player.getYRot(),
                player.getXRot(),
                true
        );

        player.sendSystemMessage(Component.literal(
                "§6[Foreverweave] §fChapter " + newChapterNum + " begins at §a" + safeSpawn.toShortString()
                        + "§f! Previous gear stashed at §e" + oldPos.toShortString()
        ));
    }

    private static boolean isOutsideAllBubbles(int x, int z, List<BlockPos> exclusionPoints) {
        for (BlockPos point : exclusionPoints) {
            double dx = (double) x - point.getX();
            double dz = (double) z - point.getZ();
            if ((dx * dx + dz * dz) < MIN_BUBBLE_DISTANCE_SQ) {
                return false;
            }
        }
        return true;
    }

    private static BlockPos findSafeDistantLocation(ServerLevel level, BlockPos origin, List<BlockPos> exclusionPoints, int chapterCount) {
        RandomSource random = level.getRandom();
        double minJump = MIN_BUBBLE_DISTANCE + (chapterCount * 25_000.0);

        for (int attempt = 0; attempt < 60; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double distance = minJump + random.nextInt(50_000) + (attempt * 5_000.0);

            int targetX = origin.getX() + (int) (Math.cos(angle) * distance);
            int targetZ = origin.getZ() + (int) (Math.sin(angle) * distance);

            if (!isOutsideAllBubbles(targetX, targetZ, exclusionPoints)) {
                continue;
            }

            level.getChunk(targetX >> 4, targetZ >> 4);
            int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, targetX, targetZ);
            BlockPos candidate = new BlockPos(targetX, surfaceY, targetZ);

            Holder<Biome> biome = level.getBiome(candidate);
            boolean isWater = biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_DEEP_OCEAN) || biome.is(BiomeTags.IS_RIVER);

            if (!isWater && surfaceY > level.getSeaLevel()) {
                return candidate;
            }
        }

        double outAngle = Math.atan2(origin.getZ(), origin.getX());
        int fallbackX = origin.getX() + (int) (Math.cos(outAngle) * (minJump + 100_000));
        int fallbackZ = origin.getZ() + (int) (Math.sin(outAngle) * (minJump + 100_000));

        level.getChunk(fallbackX >> 4, fallbackZ >> 4);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, fallbackX, fallbackZ);
        return new BlockPos(fallbackX, Math.max(y, level.getSeaLevel() + 1), fallbackZ);
    }

    private static void stashItemsInDoubleChest(ServerLevel level, BlockPos pos, List<ItemStack> items) {
        BlockPos leftPos = pos;
        BlockPos rightPos = pos.east();

        BlockState leftState = Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, Direction.NORTH)
                .setValue(ChestBlock.TYPE, ChestType.LEFT);
        BlockState rightState = Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, Direction.NORTH)
                .setValue(ChestBlock.TYPE, ChestType.RIGHT);

        level.setBlock(leftPos, leftState, 3);
        level.setBlock(rightPos, rightState, 3);

        BlockEntity be = level.getBlockEntity(leftPos);
        if (be instanceof ChestBlockEntity) {
            Container container = ChestBlock.getContainer((ChestBlock) Blocks.CHEST, leftState, level, leftPos, true);
            if (container != null) {
                int slot = 0;
                for (ItemStack stack : items) {
                    if (slot >= container.getContainerSize()) {
                        ChestBlock.popResource(level, pos.above(), stack);
                    } else {
                        container.setItem(slot++, stack);
                    }
                }
            }
        }
    }
}
