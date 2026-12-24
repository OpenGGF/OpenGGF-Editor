package com.openggf.editor.desktop;

import com.openggf.editor.project.EditorProjectDocument;
import com.openggf.editor.project.EditorProjectMetadata;
import com.openggf.editor.persistence.FullLevelExporter;
import com.openggf.game.GameId;
import com.openggf.game.GameServices;
import com.openggf.game.LevelLoadMode;
import com.openggf.i18n.UiMessages;
import com.openggf.level.MutableLevel;
import com.openggf.level.objects.creation.LookSet;
import com.openggf.tools.HeadlessGameBoot;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.lwjgl.glfw.GLFW.*;

/**
 * Draws over the game's own characters and objects in the desktop studio, with the real pictures.
 * Needs -Dsonic2.rom.path. With -Dopenggf.editor.studioPictures it also writes target/desktop-looks/*.png.
 */
class TestLooksPage {
    private static final Path OUTPUT = Path.of("target/desktop-looks");
    private static final int WIDTH = 1280, HEIGHT = 720;

    @Test void aLookIsChosenChangedComparedAndPutBack() throws Exception {
        String rom = System.getProperty("sonic2.rom.path", "");
        assumeTrue(!rom.isEmpty() && Files.isRegularFile(Path.of(rom)), "Needs the Sonic 2 ROM");
        UiMessages.selectLanguage("en");
        try (var boot = new HeadlessGameBoot(WIDTH, HEIGHT, 320, 224, 320, 224)) {
            boot.setBootToTitle(true);
            boot.boot(Path.of(rom), 0, 0);
            GameServices.level().loadZoneAndAct(0, 0, LevelLoadMode.PREVIEW_CAPTURE);
            var level = MutableLevel.snapshot(GameServices.level().getCurrentLevel());
            var document = EditorProjectDocument.create(new EditorProjectMetadata(GameId.S2, "Example", 0, 0, "desktop-looks", 64, 64,
                    level.getMinX(), level.getMaxX(), level.getMinY(), level.getMaxY(), new FullLevelExporter.ExportMusic.Stock(0x81), null), level);
            var module = GameServices.module();
            try (var bench = new StudioBench(document, WIDTH, HEIGHT, 1, false)) {
                bench.controller.attachLevel(document.level());
                bench.controller.configureSpawnEditing(module.createObjectRegistry(), module.getObjectPlacementEncoding());
                changeASonic(bench);
                fromTheLevel(bench);
            }
        }
    }

    private static void changeASonic(StudioBench bench) throws Exception {
        var document = bench.document;
        bench.key(GLFW_KEY_L, GLFW_MOD_CONTROL);
        bench.frames(60);
        picture(bench, "1-list");
        bench.click("look-playable:sonic");
        var look = bench.workspace.look();
        assertEquals("Sonic", look.title());
        var pose = bench.session().creation();
        assertFalse(bench.shows("frame.add"), "The poses are the game's");
        assertFalse(bench.shows("sprite.size"));
        bench.key(GLFW_KEY_P, 0);
        bench.click("color3");
        int x = pose.width() / 2, y = pose.height() / 2;
        bench.stroke(GLFW_MOUSE_BUTTON_LEFT, x - 6, y, x + 6, y);
        assertTrue(look.changed(bench.session().creation(), bench.session().frame()));
        bench.frames(3);
        picture(bench, "2-draw");
        LookSet drawn = document.looks();

        float[] at = bench.spot("original");
        bench.point(at[0], at[1]);
        bench.mouse(GLFW_MOUSE_BUTTON_LEFT, true);
        picture(bench, "3-original");
        assertEquals(drawn, document.looks(), "Looking is not a change");
        bench.mouse(GLFW_MOUSE_BUTTON_LEFT, false);

        assertTrue(bench.session().editColor(2, 0x0E0, "Green"));
        LookSet green = document.looks();
        bench.frames(2);
        picture(bench, "4-colours");
        bench.click("level-colors");
        assertEquals(drawn, document.looks());
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        assertEquals(green, document.looks());
        bench.click("look.restore");
        assertFalse(look.changed(bench.session().creation()));
        bench.key(GLFW_KEY_A, GLFW_MOD_CONTROL | GLFW_MOD_SHIFT);
        assertEquals(LookSet.EMPTY, document.looks());
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        assertEquals(green, document.looks());
        bench.key(GLFW_KEY_F1, 0);
        picture(bench, "5-help");
        bench.key(GLFW_KEY_ESCAPE, 0);

        bench.click("others");
        assertTrue(bench.shows("look-playable:sonic"));
        bench.key(GLFW_KEY_ESCAPE, 0);
        assertTrue(bench.workspace.active());
    }

    /** From a monitor that stands in the level straight to its pictures, and back to the project's own sprites. */
    private static void fromTheLevel(StudioBench bench) throws Exception {
        bench.workspace.deactivate();
        assertNull(bench.workspace.look(), "The level editor lists the project's own sprites again");
        var monitor = bench.document.level().getObjects().stream().filter(object -> object.objectId() == 0x26).findFirst().orElseThrow();
        bench.controller.setSpawnEditMode(com.openggf.editor.EditorSpawnEditMode.OBJECTS);
        bench.controller.setWorldCursor(new com.openggf.game.session.EditorCursorState(monitor.x(), monitor.y()));
        bench.controller.eyedropSpawnAtCursor();
        bench.frames(3);
        bench.click("look");
        assertTrue(bench.workspace.active());
        assertEquals("Monitor", bench.workspace.look().title());
        bench.frames(3);
        picture(bench, "6-monitor");
        bench.click("leave");
        assertFalse(bench.workspace.active());
    }

    private static void picture(StudioBench bench, String name) throws Exception {
        if (System.getProperty("openggf.editor.studioPictures", "").isEmpty()) return;
        for (int i = 0; i < 4; i++) { Thread.sleep(40); bench.frame(); }
        Offscreen.save(bench.picture(), OUTPUT.resolve(name + ".png"));
    }
}
