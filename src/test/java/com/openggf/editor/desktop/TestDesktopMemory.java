package com.openggf.editor.desktop;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class TestDesktopMemory {
    @TempDir Path folder;

    @Test void whatTheWindowRemembersIsThereNextTime() throws Exception {
        Path file = folder.resolve("hub/desktop.json"), pictures = Files.createDirectories(folder.resolve("pictures"));
        var memory = new DesktopMemory(file);
        assertEquals("", memory.layout());
        assertTrue(memory.gallery());
        memory.layout("[Window][###library]\nPos=0,72\n");
        memory.gallery(false);
        memory.folder("open:png", pictures);
        var next = new DesktopMemory(file);
        assertEquals("[Window][###library]\nPos=0,72\n", next.layout());
        assertFalse(next.gallery());
        assertEquals(pictures, next.folder("open:png"));
        Files.delete(pictures);
        assertNull(next.folder("open:png"), "A folder that is gone is no place to begin");
        try (var left = Files.list(file.getParent())) { assertEquals(1, left.count(), "Nothing half written stays behind"); }
    }

    @Test void aDamagedOrOlderFileIsTheUsualWindow() throws Exception {
        Path file = folder.resolve("desktop.json");
        for (String text : new String[] {"{", "[]", "{\"version\":0,\"layout\":\"old\"}", ""}) {
            Files.writeString(file, text);
            assertEquals("", new DesktopMemory(file).layout(), text);
        }
        var memory = new DesktopMemory(folder.resolve("desktop.json/cannot/be.json"));
        memory.layout("kept for this session");
        assertEquals("kept for this session", memory.layout());
    }
}
