package com.openggf.editor.desktop;

import com.openggf.level.Block;
import com.openggf.level.Chunk;
import com.openggf.level.ChunkDesc;
import com.openggf.level.Level;
import com.openggf.level.Palette;
import com.openggf.level.Pattern;
import com.openggf.level.PatternDesc;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;

/**
 * RGBA thumbnails of the loaded level library for the editor chrome: every block, chunk and
 * pattern decoded on the CPU from the same descriptors, patterns and palettes the renderer
 * uses, then uploaded as three GL textures. Index 0 is transparent so the panel chooses the
 * backdrop. The content is compared a few times a second, and only the cells that changed are
 * drawn again, so painting in a large level stays smooth.
 */
final class EditorTileAtlas implements AutoCloseable {
    enum Kind { BLOCK, CHUNK, PATTERN }

    record Cell(long texture, float u0, float v0, float u1, float v1) {
    }

    private static final int CHUNK_PX = 16;
    private static final int PATTERN_PX = 8;
    private static final int MAX_BLOCK_THUMB = 128;
    private static final long SEED = 1469598103934665603L;

    private final Sheet blocks = new Sheet();
    private final Sheet chunks = new Sheet();
    private final Sheet patterns = new Sheet();
    private Level level;
    private long fingerprint = Long.MIN_VALUE;
    private int patternPaletteLine = -1;
    private int[][] chunkPixels = {};
    private int framesUntilCheck;

    /** Rebuilds textures when the level or its content changed. Requires a current GL context. */
    void refresh(Level current, int paletteLineForPatterns) {
        if (current == null) return;
        boolean levelChanged = current != level;
        if (!levelChanged && paletteLineForPatterns == patternPaletteLine && framesUntilCheck-- > 0) return;
        framesUntilCheck = 20;
        int[][] palettes = palettes(current);
        long colours = SEED;
        for (int[] line : palettes) for (int colour : line) colours = mix(colours, colour);
        long[] patternMarks = patternMarks(current), chunkMarks = chunkMarks(current, patternMarks, colours);
        long[] blockMarks = blockMarks(current, chunkMarks);
        level = current;
        patternPaletteLine = paletteLineForPatterns;
        fingerprint = mix(mix(mix(colours, all(patternMarks)), all(chunkMarks)), all(blockMarks));

        if (chunkPixels.length != chunkMarks.length) chunkPixels = new int[chunkMarks.length][];
        for (int i = 0; i < chunkMarks.length; i++)
            if (chunkPixels[i] == null || chunks.stale(i, chunkMarks)) chunkPixels[i] = chunkPixels(current, current.getChunk(i), palettes);
        chunks.upload(chunkMarks, CHUNK_PX, 64, (index, x, y) -> chunkPixels[index][y * CHUNK_PX + x]);

        int side = blockMarks.length > 0 ? current.getBlock(0).getGridSide() : 8;
        int blockPx = side * CHUNK_PX, thumb = Math.min(blockPx, MAX_BLOCK_THUMB), step = Math.max(1, blockPx / thumb);
        blocks.upload(blockMarks, thumb, Math.max(1, 2048 / thumb), (index, x, y) -> blockPixel(current.getBlock(index), x * step, y * step));

        int[] line = palettes[Math.floorMod(paletteLineForPatterns, palettes.length)];
        long lineMark = SEED;
        for (int colour : line) lineMark = mix(lineMark, colour);
        for (int i = 0; i < patternMarks.length; i++) patternMarks[i] = mix(patternMarks[i], lineMark);
        patterns.upload(patternMarks, PATTERN_PX, 64, (index, x, y) -> {
            int value = current.getPattern(index).getPixel(x, y) & 0x0F;
            return value == 0 ? 0 : line[value];
        });
    }

    /** Changes whenever the level's tiles, blocks or colours do. */
    long version() { return fingerprint; }

    int count(Kind kind) { return sheet(kind).count; }

    /** Pixel size of one cell in its sheet (blocks may be downsampled). */
    int cellPixels(Kind kind) { return sheet(kind).cell; }

    Cell cell(Kind kind, int index) {
        Sheet sheet = sheet(kind);
        if (sheet.texture == 0 || index < 0 || index >= sheet.count) return null;
        int column = index % sheet.columns, row = index / sheet.columns;
        float u0 = column * sheet.cell / (float) sheet.width, v0 = row * sheet.cell / (float) sheet.height;
        return new Cell(sheet.texture, u0, v0, u0 + sheet.cell / (float) sheet.width, v0 + sheet.cell / (float) sheet.height);
    }

    private Sheet sheet(Kind kind) {
        return switch (kind) {
            case BLOCK -> blocks;
            case CHUNK -> chunks;
            case PATTERN -> patterns;
        };
    }

    private int blockPixel(Block block, int x, int y) {
        int cx = x / CHUNK_PX, cy = y / CHUNK_PX;
        if (cx >= block.getGridSide() || cy >= block.getGridSide()) return 0;
        ChunkDesc desc = block.getChunkDesc(cx, cy);
        int chunk = desc.getChunkIndex();
        if (chunk < 0 || chunk >= chunkPixels.length) return 0;
        int lx = x % CHUNK_PX, ly = y % CHUNK_PX;
        if (desc.getHFlip()) lx = CHUNK_PX - 1 - lx;
        if (desc.getVFlip()) ly = CHUNK_PX - 1 - ly;
        return chunkPixels[chunk][ly * CHUNK_PX + lx];
    }

    private static int[] chunkPixels(Level source, Chunk chunk, int[][] palettes) {
        int[] pixels = new int[CHUNK_PX * CHUNK_PX];
        int patternCount = source.getPatternCount();
        for (int py = 0; py < 2; py++) {
            for (int px = 0; px < 2; px++) {
                PatternDesc desc = chunk.getPatternDesc(px, py);
                int patternIndex = desc.getPatternIndex();
                if (patternIndex < 0 || patternIndex >= patternCount) continue;
                Pattern pattern = source.getPattern(patternIndex);
                int[] palette = palettes[Math.floorMod(desc.getPaletteIndex(), palettes.length)];
                for (int y = 0; y < PATTERN_PX; y++) {
                    for (int x = 0; x < PATTERN_PX; x++) {
                        int sx = desc.getHFlip() ? PATTERN_PX - 1 - x : x;
                        int sy = desc.getVFlip() ? PATTERN_PX - 1 - y : y;
                        int value = pattern.getPixel(sx, sy) & 0x0F;
                        if (value != 0) pixels[(py * PATTERN_PX + y) * CHUNK_PX + px * PATTERN_PX + x] = palette[value];
                    }
                }
            }
        }
        return pixels;
    }

    /** ABGR-packed (little-endian RGBA bytes) palette lines with an opaque alpha. */
    private static int[][] palettes(Level source) {
        int lines = Math.max(1, Math.min(4, source.getPaletteCount()));
        int[][] result = new int[lines][16];
        for (int line = 0; line < lines; line++) {
            Palette palette = source.getPalette(line);
            if (palette == null) continue;
            for (int i = 0; i < Math.min(16, palette.getColorCount()); i++) {
                Palette.Color color = palette.getColor(i);
                result[line][i] = 0xFF000000 | (color.b & 255) << 16 | (color.g & 255) << 8 | (color.r & 255);
            }
        }
        return result;
    }

    /** Opaque palette colour for UI swatches, packed as ImGui ABGR. */
    static int paletteColor(Level source, int line, int index) {
        if (source == null || line < 0 || line >= source.getPaletteCount()) return 0xFF000000;
        Palette palette = source.getPalette(line);
        if (palette == null || index < 0 || index >= palette.getColorCount()) return 0xFF000000;
        Palette.Color color = palette.getColor(index);
        return 0xFF000000 | (color.b & 255) << 16 | (color.g & 255) << 8 | (color.r & 255);
    }

    /** One number for the picture of each pattern; equal numbers mean the picture stayed the same. */
    private static long[] patternMarks(Level source) {
        long[] marks = new long[Math.min(source.getPatternCount(), 0x800)];
        for (int i = 0; i < marks.length; i++) {
            Pattern pattern = source.getPattern(i);
            long hash = SEED;
            for (int y = 0; y < PATTERN_PX; y++) {
                long row = 0;
                for (int x = 0; x < PATTERN_PX; x++) row = row << 4 | (pattern.getPixel(x, y) & 0x0F);
                hash = mix(hash, row);
            }
            marks[i] = hash;
        }
        return marks;
    }

    private static long[] chunkMarks(Level source, long[] patterns, long colours) {
        long[] marks = new long[source.getChunkCount()];
        for (int i = 0; i < marks.length; i++) {
            Chunk chunk = source.getChunk(i);
            long hash = colours;
            for (int y = 0; y < 2; y++) for (int x = 0; x < 2; x++) {
                PatternDesc desc = chunk.getPatternDesc(x, y);
                int pattern = desc.getPatternIndex();
                hash = mix(mix(hash, desc.get()), pattern >= 0 && pattern < patterns.length ? patterns[pattern] : 0);
            }
            marks[i] = hash;
        }
        return marks;
    }

    private static long[] blockMarks(Level source, long[] chunks) {
        long[] marks = new long[source.getBlockCount()];
        for (int i = 0; i < marks.length; i++) {
            Block block = source.getBlock(i);
            int side = block.getGridSide();
            long hash = mix(SEED, side);
            for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) {
                ChunkDesc desc = block.getChunkDesc(x, y);
                int chunk = desc.getChunkIndex();
                hash = mix(mix(hash, desc.get()), chunk >= 0 && chunk < chunks.length ? chunks[chunk] : 0);
            }
            marks[i] = hash;
        }
        return marks;
    }

    private static long all(long[] marks) {
        long hash = mix(SEED, marks.length);
        for (long mark : marks) hash = mix(hash, mark);
        return hash;
    }

    private static long mix(long hash, long value) {
        return (hash ^ value) * 1099511628211L;
    }

    @Override
    public void close() {
        blocks.delete();
        chunks.delete();
        patterns.delete();
        chunkPixels = new int[0][];
        level = null;
    }

    @FunctionalInterface
    private interface PixelSource {
        int pixel(int index, int x, int y);
    }

    private static final class Sheet {
        int texture;
        int count;
        int cell;
        int columns;
        int width;
        int height;
        /** What each cell showed when it was last drawn. */
        private long[] drawn = {};

        boolean stale(int index, long[] marks) { return texture == 0 || drawn.length != marks.length || drawn[index] != marks[index]; }

        /** Draws every cell of a new sheet, and afterwards only those whose mark is another. */
        void upload(long[] marks, int cellPx, int maxColumns, PixelSource source) {
            boolean fresh = texture == 0 || drawn.length != marks.length || cell != cellPx;
            if (!fresh && java.util.Arrays.equals(drawn, marks)) return;
            if (fresh) {
                count = marks.length;
                cell = cellPx;
                columns = Math.max(1, Math.min(maxColumns, count));
                width = columns * cellPx;
                height = Math.max(1, (count + columns - 1) / columns) * cellPx;
            }
            ByteBuffer pixels = MemoryUtil.memCalloc(fresh ? width * height : cellPx * cellPx, 4);
            try {
                if (texture == 0) texture = glGenTextures();
                glBindTexture(GL_TEXTURE_2D, texture);
                glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
                var ints = pixels.asIntBuffer();
                for (int index = 0; index < count; index++) {
                    if (!fresh && drawn[index] == marks[index]) continue;
                    int ox = index % columns * cellPx, oy = index / columns * cellPx;
                    int first = fresh ? oy * width + ox : 0, row = fresh ? width : cellPx;
                    for (int y = 0; y < cellPx; y++) for (int x = 0; x < cellPx; x++) ints.put(first + y * row + x, source.pixel(index, x, y));
                    if (!fresh) glTexSubImage2D(GL_TEXTURE_2D, 0, ox, oy, cellPx, cellPx, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
                }
                if (fresh) {
                    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
                    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
                    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
                    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
                    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
                }
                glBindTexture(GL_TEXTURE_2D, 0);
            } finally {
                MemoryUtil.memFree(pixels);
            }
            drawn = marks;
        }

        void delete() {
            if (texture != 0) glDeleteTextures(texture);
            texture = 0;
            count = 0;
            drawn = new long[0];
        }
    }
}
