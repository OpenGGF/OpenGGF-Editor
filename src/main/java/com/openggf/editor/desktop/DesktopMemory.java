package com.openggf.editor.desktop;

import com.openggf.serialization.EngineMappers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/** What the desktop window remembers from one session to the next: where the panels are, and the folders files came from and went to. */
final class DesktopMemory {
    private static final Logger LOGGER = Logger.getLogger(DesktopMemory.class.getName());
    /** Goes up when the panels change so much that an old arrangement no longer fits them. */
    private static final int VERSION = 2;

    record Stored(int version, String layout, boolean gallery, boolean overview, Map<String, String> folders) { }

    private final Path file;
    private String layout = "";
    private boolean gallery = true, overview = true;
    private final Map<String, String> folders = new HashMap<>();

    /** {@code file} may be null, which keeps nothing. */
    DesktopMemory(Path file) {
        this.file = file;
        if (file == null || !Files.isRegularFile(file)) return;
        try {
            var stored = EngineMappers.json().readValue(Files.readAllBytes(file), Stored.class);
            if (stored == null || stored.version() != VERSION) return;
            if (stored.layout() != null) layout = stored.layout();
            gallery = stored.gallery();
            overview = stored.overview();
            if (stored.folders() != null) stored.folders().forEach((kind, folder) -> { if (folder != null) folders.put(kind, folder); });
        } catch (IOException | IllegalArgumentException unreadable) {
            LOGGER.log(Level.WARNING, "The desktop editor's window settings cannot be read; it starts with the usual ones", unreadable);
        }
    }

    /** Dear ImGui's own description of where the panels are; empty for the usual places. */
    String layout() { return layout; }

    void layout(String next) {
        if (next.equals(layout)) return;
        layout = next;
        save();
    }

    /** Whether the Sprite Studio shows its list of sprites. */
    boolean gallery() { return gallery; }

    void gallery(boolean shown) {
        if (shown == gallery) return;
        gallery = shown;
        save();
    }

    /** Whether the level editor shows the whole level beside the level view. */
    boolean overview() { return overview; }

    void overview(boolean shown) {
        if (shown == overview) return;
        overview = shown;
        save();
    }

    /** The folder files of a kind were in last, or null when there is none or it is gone. */
    Path folder(String kind) {
        String folder = folders.get(kind);
        if (folder == null) return null;
        try {
            Path path = Path.of(folder);
            return Files.isDirectory(path) ? path : null;
        } catch (InvalidPathException unusable) { return null; }
    }

    void folder(String kind, Path folder) {
        String named = folder.toAbsolutePath().normalize().toString();
        if (!named.equals(folders.put(kind, named))) save();
    }

    /** These are conveniences: a disk that refuses them must not stop anybody's work. */
    private void save() {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            Path written = Files.createTempFile(file.getParent(), "desktop", ".tmp");
            try {
                Files.write(written, EngineMappers.json().writeValueAsBytes(new Stored(VERSION, layout, gallery, overview, folders)));
                Files.move(written, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally { Files.deleteIfExists(written); }
        } catch (IOException unwritable) {
            LOGGER.log(Level.WARNING, "The desktop editor's window settings cannot be saved", unwritable);
        }
    }
}
