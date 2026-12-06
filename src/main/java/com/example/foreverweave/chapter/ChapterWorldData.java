package com.example.foreverweave.chapter;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.List;

public class ChapterWorldData extends SavedData {
    private static final Identifier DATA_NAME = Identifier.fromNamespaceAndPath("foreverweave", "chapters");
    private final List<ChapterRecord> chapters;

    public record ChapterRecord(int number, String name, BlockPos stashPos, long timestamp) {
        public static final Codec<ChapterRecord> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("number").forGetter(ChapterRecord::number),
                Codec.STRING.fieldOf("name").forGetter(ChapterRecord::name),
                BlockPos.CODEC.fieldOf("stashPos").forGetter(ChapterRecord::stashPos),
                Codec.LONG.fieldOf("timestamp").forGetter(ChapterRecord::timestamp)
        ).apply(instance, ChapterRecord::new));
    }

    public static final Codec<ChapterWorldData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ChapterRecord.CODEC.listOf().fieldOf("chapters").forGetter(data -> data.chapters)
    ).apply(instance, ChapterWorldData::new));

    public static final SavedDataType<ChapterWorldData> TYPE = new SavedDataType<>(
            DATA_NAME,
            ChapterWorldData::new,
            CODEC,
            null
    );

    public ChapterWorldData() {
        this.chapters = new ArrayList<>();
    }

    private ChapterWorldData(List<ChapterRecord> loadedChapters) {
        this.chapters = new ArrayList<>(loadedChapters);
    }

    public static ChapterWorldData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public void addChapter(String name, BlockPos stashPos) {
        int nextNum = chapters.size() + 1;
        chapters.add(new ChapterRecord(nextNum, name, stashPos, System.currentTimeMillis()));
        setDirty();
    }

    public List<ChapterRecord> getChapters() {
        return List.copyOf(chapters);
    }
}
