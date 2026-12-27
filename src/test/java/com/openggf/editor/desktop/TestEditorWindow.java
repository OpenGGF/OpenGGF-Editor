package com.openggf.editor.desktop;

import com.openggf.editor.EditorCommandPalette;
import com.openggf.editor.EditorFocusRegion;
import com.openggf.editor.EditorInputHandler.Action;
import com.openggf.editor.EditorPictures;
import com.openggf.editor.EditorSpawnEditMode;
import com.openggf.editor.FileDialogs;
import com.openggf.editor.welcome.EditorGuidedTour;
import com.openggf.editor.welcome.EditorGuidedTour.Step;
import com.openggf.game.session.EditorCursorState;
import com.openggf.i18n.UiMessages;
import imgui.ImGui;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

/** The level editor's window around the level: the tour, the panels and their places, and what waits for something else. */
@EnabledOnOs(OS.LINUX)
class TestEditorWindow {
    @TempDir Path home;
    private DesktopMemory memory;
    private StudioBench bench;
    private EditorGuidedTour tour;

    @BeforeEach void openAProject() {
        UiMessages.selectLanguage("en");
        memory = new DesktopMemory(home.resolve("desktop.json"));
        start();
    }

    private void start() {
        bench = new StudioBench(StudioBench.ground(), 1280, 720, 1, true, memory);
        tour = bench.keepProject(home).tour();
        bench.workspace.deactivate();
        bench.frames(4);
    }

    @AfterEach void close() throws Exception { bench.close(); }

    // ---------------------------------------------------------------- the tour

    @Test void theTourPointsAtWhatEachStepIsAbout() {
        assertFalse(bench.shows("tour.skip"), "It only starts with a project of one's own");
        tour.replay();
        bench.frames(2);
        assertTrue(bench.shows("tour.skip"));
        assertFalse(bench.shows("tour.back"), "There is nothing before the first step");
        bench.click("tour.skip");
        assertEquals(Step.PAINT_GROUND, tour.currentStep());
        assertEquals(TourCard.Spot.LIBRARY, TourCard.spot(Step.PAINT_GROUND, true, false));
        assertEquals(TourCard.Spot.TERRAIN, TourCard.spot(Step.PAINT_GROUND, false, true));
        assertEquals(TourCard.Spot.OBJECTS, TourCard.spot(Step.PLACE_ENEMY, true, false));
        bench.click("tour.back");
        assertEquals(Step.MOVE_VIEW, tour.currentStep());
        for (var step : Step.values()) {
            assertEquals(step, tour.currentStep());
            assertTrue(gold() > 200, () -> step + " has its card and what it points with");
            bench.key(GLFW_KEY_RIGHT, GLFW_MOD_ALT);
        }
        assertTrue(tour.isCompleted());
        bench.frames(2);
        assertFalse(bench.shows("tour.skip"));
    }

    @Test void theTourGoesAwayAndComesBackFromHelp() {
        tour.replay();
        bench.key(GLFW_KEY_RIGHT, GLFW_MOD_ALT);
        var cursor = bench.controller.worldCursor();
        bench.key(GLFW_KEY_LEFT, GLFW_MOD_ALT);
        assertEquals(Step.MOVE_VIEW, tour.currentStep());
        assertEquals(cursor, bench.controller.worldCursor(), "These arrows are the tour's");
        bench.key(GLFW_KEY_RIGHT, GLFW_MOD_ALT);
        bench.click("tour.hide");
        assertTrue(tour.isPaused());
        assertFalse(bench.shows("tour.skip"));
        bench.key(GLFW_KEY_RIGHT, GLFW_MOD_ALT);
        assertTrue(tour.isPaused(), "A tour that is away has no keys");
        bench.click("menu-help");
        bench.click("tour.replay");
        assertEquals(Step.MOVE_VIEW, tour.currentStep());
        assertTrue(bench.shows("tour.skip"));
    }

    @Test void theStepAboutSpritesGoesAlongToTheStudio() {
        tour.replay();
        while (tour.currentStep() != Step.DRAW_SPRITE) tour.skipStep();
        bench.workspace.activate();
        bench.frames(3);
        assertTrue(bench.shows("tour.skip"));
        bench.key(GLFW_KEY_RIGHT, GLFW_MOD_ALT);
        assertEquals(Step.PLAYTEST, tour.currentStep());
        assertFalse(bench.shows("tour.skip"), "The rest is about the level");
        bench.workspace.deactivate();
        bench.frames(2);
        assertTrue(bench.shows("tour.skip"));
    }

    // ---------------------------------------------------------------- panels

    @Test void thePanelsStayWhereTheyWerePutUntilTheyAreReset() throws Exception {
        float before = canvasLeft();
        // The edge between the library and the level.
        bench.drag(new float[] {before - 1, 400}, before + 119, 400);
        bench.frames(3);
        float after = canvasLeft();
        assertEquals(before + 120, after, 4);
        bench.close();
        memory = new DesktopMemory(home.resolve("desktop.json"));
        start();
        assertEquals(after, canvasLeft(), 1, "The next session begins as the last one ended");
        bench.click("menu-view");
        bench.click("reset-layout");
        bench.frames(3);
        assertEquals(before, canvasLeft(), 1);
    }

    @Test void thePanelsOfTheStudioAreKeptBesideThoseOfTheLevel() throws Exception {
        float before = canvasLeft();
        bench.drag(new float[] {before - 1, 400}, before + 119, 400);
        bench.workspace.activate();
        bench.frames(4);
        bench.click("starter-gem");
        bench.frames(3);
        float[] pencil = bench.spot("tool.pencil");
        bench.drag(new float[] {pencil[0] - 27, 300}, pencil[0] + 53, 300);
        bench.frames(3);
        float[] moved = bench.spot("tool.pencil");
        assertEquals(pencil[0] + 80, moved[0], 6);
        bench.close();
        memory = new DesktopMemory(home.resolve("desktop.json"));
        start();
        assertEquals(before + 120, canvasLeft(), 4);
        bench.workspace.activate();
        bench.frames(4);
        bench.click("starter-gem");
        bench.frames(3);
        assertEquals(moved[0], bench.spot("tool.pencil")[0], 1);
    }

    private float canvasLeft() { return bench.chrome.levelEditor().canvas().x(); }

    @Test void theLevelFillsTheRoomBetweenThePanelsAtWholePixels() {
        var frame = bench.controller.canvasView().frame();
        var room = bench.chrome.levelEditor().canvas();
        assertEquals(room.x(), frame.x(), 1);
        assertEquals(room.width(), frame.width(), 1);
        assertEquals(room.height() - EditorChromeShell.CAPTION, frame.height(), 1);
        assertEquals(2, frame.scale());
        bench.controller.canvasView().toggleFullView();
        bench.frames(3);
        var alone = bench.controller.canvasView().frame();
        assertEquals(1280, alone.width());
        assertTrue(alone.height() > 690);
        assertFalse(bench.shows("redo"), "Only the menus are left");
        assertTrue(bench.shows("menu-help"));
        tour.replay();
        assertFalse(bench.shows("tour.skip"), "There is nothing to point at");
        bench.controller.canvasView().toggleFullView();
        bench.frames(3);
        assertEquals(frame, bench.controller.canvasView().frame());
        assertTrue(bench.shows("tour.skip"));

        var twice = ImGuiEditorChrome.levelFrame(new EditorChromeShell.Area(100, 50, 640, 500), 20, 2, 2, 1440);
        assertEquals(200, twice.x());
        assertEquals(1280, twice.width());
        assertEquals(960, twice.height());
        assertEquals(4, twice.scale());
        var narrower = ImGuiEditorChrome.levelFrame(new EditorChromeShell.Area(260, 50, 480, 500), 20, 2, 2, 1440);
        assertEquals(4, narrower.scale(), "A wider panel leaves the level as large as it was");
        assertEquals(1, ImGuiEditorChrome.levelFrame(new EditorChromeShell.Area(260, 50, 100, 500), 20, 2, 2, 1440).scale());
    }

    @Test void redoIsOnlyOfferedWhenThereIsSomethingToRedo() {
        int[] redone = {0};
        bench.actions = action -> { if (action == Action.REDO) { redone[0]++; bench.controller.redo(); } };
        bench.click("redo");
        assertEquals(0, redone[0]);
        bench.controller.setSpawnEditMode(EditorSpawnEditMode.TILES);
        bench.controller.focusRegion(EditorFocusRegion.WORLD_CANVAS);
        bench.controller.selectBlock(1);
        bench.controller.setWorldCursor(new EditorCursorState(300, 100));
        bench.controller.applyPrimaryAction();
        assertTrue(bench.controller.hasUndoHistory());
        bench.controller.undo();
        bench.click("redo");
        assertEquals(1, redone[0]);
        bench.click("redo");
        assertEquals(1, redone[0]);
    }

    @Test void theListOfCommandsFollowsWhatIsTyped() {
        var done = new ArrayList<Action>();
        bench.actions = done::add;
        String undo = EditorCommandPalette.descriptor(Action.UNDO).label(), redo = EditorCommandPalette.descriptor(Action.REDO).label();
        bench.key(GLFW_KEY_F1, 0);
        bench.frames(2);
        assertTrue(bench.shows("command-" + undo) && bench.shows("command-" + redo));
        bench.type(redo.toLowerCase(java.util.Locale.ROOT));
        assertTrue(bench.shows("command-" + redo));
        assertFalse(bench.shows("command-" + undo));
        bench.key(GLFW_KEY_ENTER, 0);
        bench.frames(2);
        assertEquals(List.of(Action.REDO), done);
        assertFalse(bench.shows("command-" + redo), "The list has done its work");
    }

    @Test void aCommandThatIsRefusedSaysWhyAndTheEditorStaysOpen() {
        bench.actions = action -> { throw new IllegalStateException("Open a project first"); };
        bench.key(GLFW_KEY_F1, 0);
        bench.frames(2);
        bench.type(EditorCommandPalette.descriptor(Action.REDO).label());
        bench.key(GLFW_KEY_ENTER, 0);
        bench.frames(2);
        assertEquals("Open a project first", bench.controller.statusText());
    }

    @Test void theStudioSaysWhatTheStatusBarWouldHaveSaid() {
        bench.controller.setStatus("Long ago");
        bench.workspace.activate();
        bench.frames(3);
        assertEquals("", bench.chrome.spriteStudio().said(), "That was before");
        bench.controller.setStatus("Saved Hill");
        bench.frames(2);
        assertEquals("Saved Hill", bench.chrome.spriteStudio().said());
    }

    @Test void theKeyOnTheGroundButtonOpensTheGround() {
        var opened = new ArrayList<String>();
        bench.controller.pictures().joinGround(new EditorPictures.GroundPainter() {
            public void at(int x, int y, int layer) { opened.add(x + "," + y); }
            public void block(int block, int x, int y, int layer) { opened.add("block " + block); }
        });
        bench.controller.setWorldCursor(new EditorCursorState(300, 100));
        bench.key(GLFW_KEY_D, GLFW_MOD_CONTROL);
        assertEquals(List.of(), opened, "With Ctrl it is another command");
        bench.key(GLFW_KEY_D, 0);
        assertEquals(List.of("300,100"), opened);
    }

    // ---------------------------------------------------------------- the pointer, waiting and faults

    @Test void aPointerThatOnlyLiesThereExplainsNothing() {
        float[] redo = bench.spot("redo");
        bench.point(redo[0], redo[1]);
        bench.frames(3);
        BufferedImage explained = bench.picture();
        bench.chrome.setActive(false);
        bench.frames(3);
        assertFalse(ImGui.isAnyItemHovered());
        BufferedImage plain = bench.picture();
        assertTrue(differences(explained, plain) > 200, "The words about a button are gone");
        assertFalse(bench.chrome.mouseButton(GLFW_MOUSE_BUTTON_LEFT, GLFW_PRESS), "Nobody knows yet what this press is on, so the level does not get it");
        bench.frames(2);
        assertTrue(ImGui.isAnyItemHovered());
        bench.chrome.mouseButton(GLFW_MOUSE_BUTTON_LEFT, GLFW_RELEASE);
        bench.frames(2);
    }

    @Test void theEditorWaitsForAFileWindow() {
        bench.files.available = true;
        BufferedImage before = bench.picture();
        assertTrue(bench.files.open(FileDialogs.Request.at(FileDialogs.Kind.OPEN, home, false, "", java.util.List.of()), new FileDialogs.Answer() {
            @Override public void chosen(Path path, boolean replace) { }
            @Override public void none(FileDialogs.None why) { }
        }));
        bench.frames(2);
        assertTrue(differences(before, bench.picture()) > 1280 * 720 / 2, "It is dimmed and says why");
        assertFalse(bench.chrome.mouseButton(GLFW_MOUSE_BUTTON_LEFT, GLFW_PRESS));
        assertFalse(bench.chrome.key(GLFW_KEY_Z, GLFW_PRESS, GLFW_MOD_CONTROL));
        assertTrue(bench.chrome.key(GLFW_KEY_ESCAPE, GLFW_PRESS, 0), "Esc goes back");
        assertTrue(bench.chrome.key(GLFW_KEY_Z, GLFW_RELEASE, 0));
        bench.files.leave();
        bench.frames(2);
        assertEquals(0, differences(before, bench.picture()));
    }

    @Test void aMistakeWhileDrawingLeavesTheWindowUsable() {
        var broken = new IllegalStateException("half way through a panel");
        var failure = assertThrows(IllegalStateException.class, () -> {
            bench.chrome.levelEditor().sprites().kit().seen = new java.util.HashMap<>() {
                @Override public float[] put(String key, float[] value) { throw broken; }
            };
            bench.frame();
        });
        assertSame(broken, failure);
        bench.chrome.levelEditor().sprites().kit().seen = bench.chrome.spriteStudio().kit.seen;
        bench.frames(3);
        assertTrue(bench.shows("redo"));
    }

    /** Pixels in the tour's own colour. */
    private int gold() {
        bench.frames(3);
        var picture = bench.picture();
        int found = 0;
        for (int y = 0; y < picture.getHeight(); y++) for (int x = 0; x < picture.getWidth(); x++) {
            int rgb = picture.getRGB(x, y), red = rgb >> 16 & 255, green = rgb >> 8 & 255, blue = rgb & 255;
            if (red > 150 && Math.abs(green - red * .78) < 14 && Math.abs(blue - red * .27) < 24) found++;
        }
        return found;
    }

    private static int differences(BufferedImage one, BufferedImage other) {
        int found = 0;
        for (int y = 0; y < one.getHeight(); y++) for (int x = 0; x < one.getWidth(); x++) if (one.getRGB(x, y) != other.getRGB(x, y)) found++;
        return found;
    }
}
