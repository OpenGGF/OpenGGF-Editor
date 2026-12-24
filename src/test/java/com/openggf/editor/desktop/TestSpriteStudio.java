package com.openggf.editor.desktop;

import com.openggf.editor.sprite.SpriteStudioPalettes;
import com.openggf.editor.sprite.SpriteStudioSession.Tool;
import com.openggf.i18n.UiMessages;
import com.openggf.level.objects.creation.CreationBehaviour;
import com.openggf.level.objects.creation.CreationDefinition.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

/** The desktop Sprite Studio by mouse and keyboard, on a real project and the engine's own session. Draws without a window. */
@EnabledOnOs(value = OS.LINUX, disabledReason = "Drawing without a window needs surfaceless EGL")
class TestSpriteStudio {
    private static final int LEFT = GLFW_MOUSE_BUTTON_LEFT, RIGHT = GLFW_MOUSE_BUTTON_RIGHT, MIDDLE = GLFW_MOUSE_BUTTON_MIDDLE;
    private StudioBench bench;

    @BeforeEach void open() {
        UiMessages.selectLanguage("en");
        bench = new StudioBench(StudioBench.project(), 1280, 720, 1);
    }

    @AfterEach void close() throws Exception {
        bench.close();
        UiMessages.selectLanguage("en");
    }

    private void start(String starter) { bench.click("starter-" + starter); }

    private List<Integer> steps() { return bench.session().animation().steps().stream().map(step -> step.frame()).toList(); }

    /** The middle of one of a strip's gaps, found from the cards on either side of it. */
    private float[] before(String card) { float[] at = bench.spot(card); return new float[] {at[0] - 25, at[1]}; }

    @Test void theMouseDrawsErasesPicksPansAndZooms() {
        bench.click("kind-SCENERY");
        bench.click("start");
        var session = bench.session();
        assertEquals(Tool.PENCIL, session.tool());
        bench.click("color5");
        bench.stroke(LEFT, 2, 3, 6, 3);
        assertEquals(5, session.pixel(2, 3));
        assertEquals(5, session.pixel(4, 3), "A quick stroke leaves no holes");
        bench.stroke(RIGHT, 4, 3);
        assertEquals(0, session.pixel(4, 3));

        bench.click("color9");
        bench.press(GLFW_KEY_LEFT_ALT, GLFW_MOD_ALT, GLFW_PRESS);
        bench.stroke(LEFT, 2, 3);
        bench.press(GLFW_KEY_LEFT_ALT, 0, GLFW_RELEASE);
        assertEquals(5, session.color(), "Alt picks the colour under the pointer");
        assertEquals(5, session.pixel(2, 3));

        long before = session.revision();
        float[] at = bench.chrome.spriteStudio().pixel(8, 8);
        bench.point(at[0], at[1]);
        bench.wheel(1);
        float[] zoomed = bench.chrome.spriteStudio().pixel(8, 8), next = bench.chrome.spriteStudio().pixel(9, 8);
        assertTrue(Math.abs(zoomed[0] - at[0]) < next[0] - zoomed[0], "The pixel under the pointer stays there");
        bench.mouse(MIDDLE, true);
        bench.point(at[0] + 40, at[1]);
        bench.mouse(MIDDLE, false);
        assertEquals(zoomed[0] + 40, bench.chrome.spriteStudio().pixel(8, 8)[0], 1.5);
        assertEquals(before, session.revision(), "Looking around is not an edit");
    }

    @Test void theEnginesShortcutsWorkAndTypingIsNotAShortcut() {
        start("snail");
        var session = bench.session();
        bench.key(GLFW_KEY_E, 0);
        assertEquals(Tool.ERASER, session.tool());
        bench.key(GLFW_KEY_3, 0);
        assertEquals(3, session.color());
        assertEquals(Tool.PENCIL, session.tool(), "Choosing a colour means to use it");
        int frames = session.creation().frames().size();
        bench.key(GLFW_KEY_D, 0);
        assertEquals(frames + 1, session.creation().frames().size());
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        assertEquals(frames, session.creation().frames().size());
        bench.key(GLFW_KEY_Y, GLFW_MOD_CONTROL);
        assertEquals(frames + 1, session.creation().frames().size());

        bench.key(GLFW_KEY_R, GLFW_MOD_CONTROL);
        bench.frames(2);
        bench.press(GLFW_KEY_E, 0, GLFW_PRESS);
        bench.type("e");
        bench.press(GLFW_KEY_E, 0, GLFW_RELEASE);
        bench.type("mil");
        bench.key(GLFW_KEY_ENTER, 0);
        assertEquals("emil", session.creation().name());
        assertEquals(Tool.PENCIL, session.tool(), "Letters of a name are not tools");
        bench.key(GLFW_KEY_R, GLFW_MOD_CONTROL);
        bench.type("other");
        bench.key(GLFW_KEY_ESCAPE, 0);
        bench.frames(2);
        assertEquals("emil", session.creation().name());
        bench.key(GLFW_KEY_B, 0);
        bench.key(GLFW_KEY_G, 0);
        assertEquals(Tool.FILL, session.tool(), "Keys are shortcuts again once the name is done");
    }

    @Test void theArrowsMoveACursorThatDraws() {
        bench.click("kind-SCENERY");
        bench.click("start");
        var session = bench.session();
        bench.point(2, 700);
        bench.key(GLFW_KEY_RIGHT, 0);
        var creation = session.creation();
        int x = creation.width() / 2 + 1, y = creation.height() / 2;
        bench.key(GLFW_KEY_ENTER, 0);
        assertEquals(session.color(), session.pixel(x, y));
    }

    @Test void draggingReordersStepsAndFramesAndAddsAFrameToTheAnimation() {
        start("snail");
        bench.click("role-" + Role.MOVE);
        var session = bench.session();
        assertEquals(List.of(0, 1, 2), steps());
        bench.drag(bench.spot("step0"), after("step2"));
        assertEquals(List.of(1, 2, 0), steps());
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        assertEquals(List.of(0, 1, 2), steps(), "One drag is one thing to undo");

        bench.drag(bench.spot("frame4"), before("step1"));
        assertEquals(List.of(0, 4, 1, 2), steps());
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        assertEquals(List.of(0, 1, 2), steps());

        var first = session.creation().frames().getFirst();
        bench.drag(bench.spot("frame0"), after("frame1"));
        assertEquals(first, session.creation().frames().get(1));
        assertEquals(List.of(0, 1, 2), steps(), "An animation that plays the strip in order still does");
    }

    private float[] after(String card) { float[] at = bench.spot(card); return new float[] {at[0] + 26, at[1]}; }

    @Test void aSliderOrATimeDragIsOneThingToUndo() {
        start("snail");
        var session = bench.session();
        bench.click("color5");
        int word = session.colors()[5], level = SpriteStudioPalettes.level(word, 0);
        float[] bar = bench.spot("channel0");
        bench.drag(new float[] {bar[0] - 140, bar[1]}, bar[0] + 140, bar[1]);
        assertEquals(7, SpriteStudioPalettes.level(session.colors()[5], 0));
        assertNotEquals(7, level);
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        assertEquals(word, session.colors()[5]);

        int time = session.animation().steps().get(1).duration();
        float[] at = bench.spot("time1");
        bench.drag(at, at[0] + 60, at[1]);
        assertTrue(session.animation().steps().get(1).duration() > time);
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        assertEquals(time, session.animation().steps().get(1).duration());
    }

    @Test void behavioursArePickedAndSetOnTheirPage() {
        start("snail");
        bench.key(GLFW_KEY_4, GLFW_MOD_SHIFT);
        bench.click("choice-TALKER");
        assertInstanceOf(CreationBehaviour.Talker.class, bench.session().creation().behaviour());
        bench.click("hitbox");
        assertEquals(Tool.HITBOX, bench.session().tool());
        bench.click("fit");
        assertTrue(bench.session().canUndo());
    }

    @Test void escStepsBackAndNeverLeavesTheStudioByItself() {
        start("snail");
        bench.click("palettes");
        bench.key(GLFW_KEY_ESCAPE, 0);
        bench.frames(2);
        bench.chrome.spriteStudio().kit.seen.clear();
        bench.frame();
        assertFalse(bench.chrome.spriteStudio().kit.seen.containsKey("keep"), "Esc closes the list of colours");
        bench.key(GLFW_KEY_N, GLFW_MOD_CONTROL);
        assertNotNull(bench.spot("starter-gem"));
        bench.key(GLFW_KEY_ESCAPE, 0);
        assertNotNull(bench.spot("tool.pencil"));
        for (int i = 0; i < 3; i++) bench.key(GLFW_KEY_ESCAPE, 0);
        assertTrue(bench.workspace.active());
        bench.click("leave");
        assertFalse(bench.workspace.active());
    }

    @Test void aFinishedSpriteGoesStraightToTheLevelsBrush() {
        start("gem");
        String id = bench.session().creation().id();
        bench.stroke(LEFT, 3, 3);
        bench.key(GLFW_KEY_ENTER, GLFW_MOD_CONTROL);
        assertEquals(id, bench.brush);
        assertFalse(bench.workspace.active());
        assertEquals(id, bench.document.creations().creations().getFirst().id(), "The sprite is in the project");
    }

    @Test void withoutAProjectTheStudioOffersToMakeOne() {
        bench.document = null;
        bench.frames(2);
        bench.click("project");
        assertTrue(bench.askedForProject);
    }

    @Test void everyLanguageDrawsEveryPageWhileTheStudioStaysOpen() {
        start("snail");
        for (var language : UiMessages.languages()) {
            UiMessages.selectLanguage(language.tag());
            bench.key(GLFW_KEY_1, GLFW_MOD_SHIFT);
            assertNotNull(bench.spot("tool.pencil"), language.tag());
            bench.key(GLFW_KEY_4, GLFW_MOD_SHIFT);
            assertNotNull(bench.spot("choice-WALK"), language.tag());
            bench.key(GLFW_KEY_F1, 0);
            bench.key(GLFW_KEY_ESCAPE, 0);
        }
    }
}
