package com.openggf.editor.desktop;

import com.openggf.editor.ground.GroundSession;
import com.openggf.editor.ground.GroundSession.Mode;
import com.openggf.editor.ground.GroundSession.Reach;
import com.openggf.editor.ground.GroundShape;
import com.openggf.editor.sprite.SpriteStudioSession.Area;
import com.openggf.i18n.UiMessages;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static com.openggf.i18n.UiMessages.text;
import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

/** Paints and shapes the ground of a real project in the desktop studio, by mouse and by keyboard. Draws without a window. */
@EnabledOnOs(value = OS.LINUX, disabledReason = "Drawing without a window needs surfaceless EGL")
class TestGroundPage {
    private static final int LEFT = GLFW_MOUSE_BUTTON_LEFT, GRASS = 2 * 16 + 4;
    private StudioBench bench;

    @BeforeEach void open() { UiMessages.selectLanguage("en"); }

    @AfterEach void close() throws Exception { bench.close(); }

    private GroundSession paint(int worldX, int worldY) {
        if (bench == null) {
            bench = new StudioBench(StudioBench.ground(), 1280, 720, 1);
            bench.editLevel();
        }
        bench.workspace.paintGround(worldX, worldY, 0);
        bench.frames(4);
        return bench.workspace.ground();
    }

    private static int solid(GroundSession ground) {
        int pixels = 0;
        for (int y = 0; y < ground.height(); y++) for (int x = 0; x < ground.width(); x++) if (ground.profile(x / 16, y / 16).solid(x % 16, y % 16)) pixels++;
        return pixels;
    }

    @Test void theMousePaintsAPictureAndPutsDownAHill() {
        var ground = paint(400, StudioBench.SURFACE - 20);
        int x = ground.focusX(), y = ground.focusY();
        bench.click("paint" + GRASS);
        assertEquals(GRASS, ground.color());
        bench.stroke(LEFT, x, y - 10, x + 12, y - 10);
        assertEquals(GRASS, ground.pixel(x + 5, y - 10));
        int flat = solid(ground);

        bench.click("ground.shape");
        assertEquals(Mode.SHAPE, ground.mode());
        bench.click("piece-HILL");
        assertEquals(GroundShape.HILL, ground.piece());
        bench.stroke(LEFT, x, y + 12);
        int hill = solid(ground);
        assertTrue(hill > flat + 800, "The hill is solid: " + (hill - flat));
        assertTrue(ground.chosen());
        assertFalse(ground.passable(ground.chosenColumn(), ground.chosenRow()));
        bench.click("passable");
        assertTrue(ground.passable(ground.chosenColumn(), ground.chosenRow()));

        bench.click("edit.undo");
        bench.click("edit.undo");
        assertEquals(flat, solid(ground));
        assertEquals(GRASS, ground.pixel(x + 5, y - 10), "The picture from before is still there");
        bench.key(GLFW_KEY_Y, GLFW_MOD_CONTROL);
        assertEquals(hill, solid(ground));
        bench.click("sprite.save_project");
        assertEquals(1, bench.saves);

        // Every step is the level's own.
        bench.click("leave");
        assertFalse(bench.workspace.active());
        bench.controller.undo();
        assertEquals(flat, solid(paint(400, StudioBench.SURFACE - 20)));
    }

    @Test void theSurfaceFollowsTheMouse() {
        var ground = paint(700, StudioBench.SURFACE);
        bench.click("ground.shape");
        bench.click("ground.line");
        int x = ground.focusX(), y = ground.focusY(), flat = solid(ground);
        bench.stroke(LEFT, x - 30, y, x, y - 20, x + 30, y);
        assertTrue(solid(ground) > flat + 300, "Dragging the edge of the ground upwards makes a hill");
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        assertEquals(flat, solid(ground), "One drag is one thing to undo");
        bench.pointAt(x, y);
        bench.mouse(LEFT, true);
        bench.pointAt(x + 20, y - 20);
        bench.key(GLFW_KEY_ESCAPE, 0);
        bench.mouse(LEFT, false);
        assertEquals(flat, solid(ground), "Esc gives the stroke up");
        assertTrue(bench.workspace.active());
    }

    @Test void aMarkedPieceIsCopiedMovedAndPutDownAlsoIntoASprite() {
        var ground = paint(400, StudioBench.SURFACE + 20);
        int x = ground.focusX(), y = ground.focusY();
        bench.click("edit.copy");
        assertEquals(text("editor.sprite_studio.ground.refusal.nothing_marked"), bench.chrome.spriteStudio().said());
        bench.click("paint" + GRASS);
        bench.stroke(LEFT, x, y, x + 6, y);
        bench.click("tool.select");
        bench.stroke(LEFT, x, y, x + 6, y + 3);
        assertEquals(new Area(x, y, 7, 4), ground.carriedArea());
        bench.click("edit.copy");
        bench.pointAt(x + 3, y - 60);
        bench.key(GLFW_KEY_V, GLFW_MOD_CONTROL);
        assertTrue(ground.floating());
        assertEquals(GRASS, ground.pixel(x + 3, y - 62), "It hangs under the pointer");
        bench.key(GLFW_KEY_DOWN, 0);
        assertEquals(y - 61, ground.carriedArea().y());
        bench.drag(at(x + 3, y - 60), at(x + 23, y - 60));
        assertTrue(ground.floating(), "It can be dragged until it is put down");
        assertEquals(x + 20, ground.carriedArea().x());
        bench.key(GLFW_KEY_ENTER, 0);
        assertFalse(ground.floating());
        assertNull(ground.carriedArea());
        assertEquals(GRASS, ground.pixel(x + 23, y - 61));
        assertEquals(0, ground.pixel(x + 3, y - 62));
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        assertEquals(0, ground.pixel(x + 23, y - 61), "A pasted piece is one thing to undo");
        assertEquals(GRASS, ground.pixel(x + 3, y), "and what was painted before stays");

        bench.stroke(LEFT, x, y, x + 6, y + 3);
        assertNotNull(ground.carriedArea());
        bench.key(GLFW_KEY_ESCAPE, 0);
        assertNull(ground.carriedArea());
        assertTrue(bench.workspace.active());

        // What was copied here can go into a sprite.
        bench.click("leave");
        bench.workspace.activate();
        bench.frames(4);
        bench.click("starter-snail");
        bench.key(GLFW_KEY_V, GLFW_MOD_CONTROL);
        assertTrue(bench.session().floating());
        assertEquals(7, bench.session().carriedArea().width());
    }

    private float[] at(int x, int y) { return bench.chrome.spriteStudio().pixel(x, y); }

    @Test void theKeyboardPutsPiecesDownAndSetsHowFarAnEditReaches() {
        var ground = paint(400, StudioBench.SURFACE - 8);
        bench.key(GLFW_KEY_2, GLFW_MOD_SHIFT);
        bench.key(GLFW_KEY_3, 0);
        assertEquals(GroundShape.STEEP, ground.piece());
        int flat = solid(ground);
        bench.key(GLFW_KEY_RIGHT, 0);
        bench.key(GLFW_KEY_ENTER, 0);
        assertTrue(solid(ground) > flat);
        bench.click("everywhere");
        assertEquals(Reach.EVERYWHERE, ground.reach());
        bench.key(GLFW_KEY_A, 0);
        assertEquals(Reach.HERE, ground.reach());

        int origin = ground.originX();
        for (int i = 0; i < 60; i++) bench.key(GLFW_KEY_RIGHT, 0);
        assertTrue(ground.originX() > origin, "The level moves along under the cursor");
        for (int i = 0; i < 3; i++) bench.key(GLFW_KEY_ESCAPE, 0);
        assertTrue(bench.workspace.active());
    }

    @Test void withoutAProjectTheStudioMakesOneAndGoesOnAtTheSameSpot() {
        bench = new StudioBench(null, 1280, 720, 1);
        bench.offered = StudioBench.ground();
        bench.workspace.paintGround(300, 340, 0);
        bench.frames(2);
        bench.click("project");
        bench.frames(3);
        var ground = bench.workspace.ground();
        assertEquals(300, ground.originX() + ground.focusX());
        assertEquals(340, ground.originY() + ground.focusY());
        assertTrue(bench.shows("ground.shape"));
    }
}
