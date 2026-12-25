package com.openggf.editor.desktop;

import com.openggf.editor.EditorInputHandler.Action;
import com.openggf.editor.EditorSpawnEditMode;
import com.openggf.editor.canvas.EditorReach;
import com.openggf.editor.terrain.GroundBrush;
import com.openggf.editor.welcome.EditorGuidedTour;
import com.openggf.game.session.EditorCursorState;
import com.openggf.i18n.UiMessages;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

/** The tools around the level, with the engine's own keys and mouse behind them: the whole level, the ground brush, and what is hidden or locked. */
@EnabledOnOs(OS.LINUX)
class TestLevelTools {
    private static final int MONITOR = 0x26;
    @TempDir Path home;
    private DesktopMemory memory;
    private StudioBench bench;

    @BeforeEach void openAProject() {
        UiMessages.selectLanguage("en");
        memory = new DesktopMemory(home.resolve("desktop.json"));
        bench = new StudioBench(StudioBench.ground(), 1280, 720, 1, true, memory);
        bench.keepProject(home);
        bench.workspace.deactivate();
        bench.frames(4);
        bench.controller.setSpawnEditMode(EditorSpawnEditMode.TILES);
        bench.live();
    }

    @AfterEach void close() throws Exception { bench.close(); }

    // ---------------------------------------------------------------- the whole level

    @Test void theViewGoesWhereTheWholeLevelIsPressed() {
        float[] middle = bench.spot("overview");
        // The level is 2048 by 768 pixels, and all of it is in the picture.
        bench.point(middle[0], middle[1]);
        bench.mouse(GLFW_MOUSE_BUTTON_LEFT, true);
        bench.frames(2);
        var frame = bench.controller.canvasView().frame();
        double wide = frame.width() / (double) frame.scale();
        assertEquals(1024 - wide / 2, bench.camera.getXCopy(), 8);
        int before = bench.camera.getXCopy();
        bench.point(middle[0] + 40, middle[1]);
        bench.frames(2);
        assertTrue(bench.camera.getXCopy() > before + 100, "It comes along with the pointer");
        int there = bench.camera.getXCopy();
        bench.frames(5);
        assertEquals(there, bench.camera.getXCopy(), 1, "And rests with it");
        bench.mouse(GLFW_MOUSE_BUTTON_LEFT, false);
        assertFalse(bench.controller.hasUndoHistory(), "Looking around changes nothing");
        bench.click("overview.start");
        assertEquals(64, bench.controller.worldCursor().x());
        assertEquals(64, bench.controller.worldCursor().y());
    }

    @Test void theWholeLevelGoesAwayAndComesBack() {
        assertTrue(bench.shows("overview"));
        bench.key(GLFW_KEY_W, 0);
        assertFalse(bench.shows("overview"));
        assertFalse(new DesktopMemory(home.resolve("desktop.json")).overview(), "The next session begins without it");
        bench.key(GLFW_KEY_W, 0);
        bench.frames(2);
        assertTrue(bench.shows("overview"));
        bench.click("menu-view");
        bench.click("show-overview");
        assertFalse(bench.shows("overview"));
        bench.key(GLFW_KEY_F, 0);
        assertTrue(bench.controller.canvasView().fullView());
        bench.key(GLFW_KEY_W, 0);
        bench.frames(2);
        assertTrue(bench.shows("overview"), "The panels come back with it");
        bench.key(GLFW_KEY_W, 0);
        bench.click("menu-view");
        bench.click("reset-layout");
        bench.frames(3);
        assertTrue(bench.shows("overview"), "The usual places have it");
    }

    // ---------------------------------------------------------------- ground

    @Test void groundIsDrawnWithTheToolbarsBrush() {
        var brush = bench.controller.groundBrush();
        bench.click("ground-brush");
        assertTrue(brush.active(), bench.controller.statusText());
        int size = brush.size();
        bench.click(size < GroundBrush.LARGEST ? "ground-size.more" : "ground-size.less");
        assertEquals(size < GroundBrush.LARGEST ? size + 1 : size - 1, brush.size());
        bench.controller.setWorldCursor(new EditorCursorState(640, 300));
        bench.frames(3);
        var before = map();
        bench.drag(bench.place(600, 300), bench.place(760, 300));
        bench.frames(2);
        assertNotEquals(before, map(), "There is ground where there was none");
        assertTrue(brush.active(), "It stays in hand");
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        assertEquals(before, map(), "One stroke, one step back");
        bench.click("ground-done");
        assertFalse(brush.active());
        assertFalse(bench.shows("ground-done"));
        bench.key(GLFW_KEY_G, 0);
        assertTrue(bench.shows("ground-done"), "The key does the same");
        bench.controller.selectBlock(1);
        bench.frames(2);
        assertFalse(brush.active(), "A block from the library is in hand instead");
    }

    private String map() {
        var map = bench.document.level().getMap();
        var cells = new StringBuilder();
        for (int y = 0; y < map.getHeight(); y++) for (int x = 0; x < map.getWidth(); x++) cells.append(map.getValue(0, x, y)).append(',');
        return cells.toString();
    }

    // ---------------------------------------------------------------- hiding and locking

    private void monitor(int x, int y) {
        var controller = bench.controller;
        controller.setSpawnEditMode(EditorSpawnEditMode.OBJECTS);
        controller.objectPalette().setObjectId(MONITOR);
        controller.setWorldCursor(new EditorCursorState(x, y));
        controller.placeSpawnAtCursor();
        bench.frames(2);
    }

    @Test void whatIsLockedSaysSoUntilItIsBroughtBack() {
        monitor(700, 300);
        var reach = bench.controller.reach();
        assertFalse(bench.shows("limits"));
        bench.click("lock");
        assertEquals(1, reach.lockedCount());
        assertFalse(bench.shows("lock"), "A locked thing is no longer in hand");
        float[] at = bench.place(700, 300);
        bench.point(at[0], at[1]);
        bench.mouse(GLFW_MOUSE_BUTTON_RIGHT, true);
        bench.mouse(GLFW_MOUSE_BUTTON_RIGHT, false);
        assertTrue(bench.controller.placementSelection().isEmpty(), "Nor does a click take hold of it");
        bench.click("limits");
        assertEquals(0, reach.lockedCount());
        assertFalse(bench.shows("limits"));
    }

    @Test void whatIsHiddenIsStillInTheLevel() {
        monitor(700, 300);
        var reach = bench.controller.reach();
        bench.click("menu-view");
        bench.click("shown-OBJECTS");
        assertFalse(reach.shows(EditorReach.Kind.OBJECTS));
        assertEquals(1, bench.document.level().getObjects().size());
        assertTrue(bench.shows("limits"));
        bench.key(GLFW_KEY_L, GLFW_MOD_CONTROL | GLFW_MOD_SHIFT);
        assertTrue(reach.shows(EditorReach.Kind.OBJECTS));
        assertFalse(bench.shows("limits"));
    }

    // ---------------------------------------------------------------- words and copies

    @Test void theTourSaysWhatItPointsAt() {
        var tour = bench.controller.projects().tour();
        String sprite = TourCard.words(tour, EditorGuidedTour.Step.DRAW_SPRITE, false);
        assertTrue(sprite.contains(UiMessages.text("editor.desktop.workspaces")), sprite);
        assertFalse(sprite.contains("F1"), sprite);
        assertFalse(TourCard.words(tour, EditorGuidedTour.Step.SHARE_LEVEL, false).contains("F1"));
        assertTrue(TourCard.words(tour, EditorGuidedTour.Step.PLACE_ENEMY, false).contains(UiMessages.text("editor.editor_hud.objects_2z9is")));
    }

    @Test void aCopyOfTheWorkWaitsForTheBrush() {
        assertFalse(bench.chrome.ownsWelcomeTick(), "In the level view the engine looks after the copies");
        assertFalse(bench.chrome.isStroking());
        bench.editor.handleAction(Action.TOGGLE_GROUND_BRUSH);
        bench.controller.setWorldCursor(new EditorCursorState(640, 300));
        bench.controller.groundBrush().press(false);
        assertTrue(bench.chrome.isStroking());
        bench.controller.groundBrush().cancel();
        bench.workspace.activate();
        assertTrue(bench.chrome.ownsWelcomeTick(), "Elsewhere the window does, without a word about each");
        bench.workspace.deactivate();
    }
}
