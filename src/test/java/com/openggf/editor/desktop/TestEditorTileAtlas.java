package com.openggf.editor.desktop;

import com.openggf.level.ChunkDesc;
import com.openggf.level.PatternDesc;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.lwjgl.system.MemoryUtil;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.opengl.GL33.*;

/** The pictures of the library after an edit, against those of a library opened on the edited level. */
@EnabledOnOs(OS.LINUX)
class TestEditorTileAtlas {
    @Test void anEditIsDrawnIntoThePicturesThatShowIt() throws Exception {
        try (var screen = new Offscreen(16, 16); var kept = new EditorTileAtlas()) {
            var level = StudioBench.ground().level();
            settle(kept, level, 0);
            for (var kind : EditorTileAtlas.Kind.values()) assertTrue(kept.count(kind) > 1, kind + " has something to show");
            long version = kept.version();
            Runnable[] edits = {
                    () -> { var pattern = level.getPattern(1); pattern.setPixel(3, 2, (byte) (pattern.getPixel(3, 2) + 1 & 15)); },
                    () -> level.setPatternDescInChunk(1, 1, 0, new PatternDesc(1 | 0x800 | 0x2000)),
                    () -> level.setChunkInBlock(1, 0, 1, new ChunkDesc(1 | 0x400)),
                    () -> level.getPalette(0).getColor(5).r ^= (byte) 0xE0,
            };
            for (int i = 0; i < edits.length; i++) {
                edits[i].run();
                settle(kept, level, 0);
                assertNotEquals(version, version = kept.version(), "Edit " + i + " is noticed");
                sameAsNew(kept, level, 0, "Edit " + i);
            }
            settle(kept, level, 1);
            sameAsNew(kept, level, 1, "Another palette line");
        }
    }

    /** The level is looked at a few times a second. */
    private static void settle(EditorTileAtlas atlas, com.openggf.level.Level level, int line) {
        for (int frame = 0; frame < 30; frame++) atlas.refresh(level, line);
    }

    private static void sameAsNew(EditorTileAtlas kept, com.openggf.level.Level level, int line, String what) {
        try (var fresh = new EditorTileAtlas()) {
            fresh.refresh(level, line);
            for (var kind : EditorTileAtlas.Kind.values())
                assertArrayEquals(pixels(fresh, kind), pixels(kept, kind), what + ": " + kind);
        }
    }

    private static int[] pixels(EditorTileAtlas atlas, EditorTileAtlas.Kind kind) {
        glBindTexture(GL_TEXTURE_2D, (int) atlas.cell(kind, 0).texture());
        int size = glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH) * glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_HEIGHT);
        var buffer = MemoryUtil.memAllocInt(size);
        try {
            glGetTexImage(GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, buffer);
            int[] result = new int[size];
            buffer.get(result);
            return result;
        } finally { MemoryUtil.memFree(buffer); }
    }
}
