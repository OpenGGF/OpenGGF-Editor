package com.openggf.editor.desktop;

import com.openggf.editor.sprite.SpriteStudioBehaviours;
import com.openggf.editor.sprite.SpriteStudioPalettes;
import com.openggf.editor.sprite.SpriteStudioSession.Tool;
import com.openggf.i18n.UiMessages;
import com.openggf.level.objects.creation.CreationBehaviour;
import com.openggf.level.objects.creation.CreationSound;
import com.openggf.level.objects.creation.CreationSounds;
import com.openggf.level.objects.creation.CreationDefinition.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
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
        bench.press(GLFW_KEY_LEFT_ALT, 0, GLFW_PRESS);
        bench.stroke(LEFT, 2, 3);
        bench.press(GLFW_KEY_LEFT_ALT, GLFW_MOD_ALT, GLFW_RELEASE);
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

    /** Sets the red of the colour in hand by a click on its slider and returns the level that was meant. */
    private int red(int level) {
        float[] bar = bench.spot("channel0"), first = bench.spot("color0"), last = bench.spot("color7");
        float width = (last[0] - first[0]) * 8 / 7;
        bench.point(bar[0] - width / 2 + (level + .5f) * width / 8, bar[1]);
        bench.mouse(LEFT, true);
        bench.mouse(LEFT, false);
        return level;
    }

    @Test void coloursThatOtherSpritesHaveTooAreOnlyChangedAfterAnAnswer() {
        start("snail");
        var session = bench.session();
        String first = session.creation().id();
        bench.key(GLFW_KEY_J, GLFW_MOD_CONTROL);
        String second = session.creation().id();
        assertNotEquals(first, second);
        bench.click("color5");
        int[] before = session.colors();
        int now = SpriteStudioPalettes.level(before[5], 0), other = now < 4 ? 7 : 0;

        float[] bar = bench.spot("channel0");
        bench.drag(new float[] {bar[0] - 140, bar[1]}, bar[0] + 140, bar[1]);
        assertTrue(bench.shows("yes"), "The question comes with the press, before anything moves");
        assertArrayEquals(before, session.colors(), "and the rest of that drag does nothing");
        bench.click("close");
        red(other);
        assertArrayEquals(before, session.colors(), "Nothing changes before the answer");
        bench.click("close");
        assertArrayEquals(before, session.colors(), "Closing the question answers neither");
        assertEquals(session.library().find(first).palette(), session.creation().palette());

        red(other);
        bench.click("no");
        assertEquals(other, SpriteStudioPalettes.level(session.colors()[5], 0));
        assertNotEquals(session.library().find(first).palette(), session.creation().palette(), "Only this sprite has the new colour");
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        assertArrayEquals(before, session.colors(), "The answer and the change are one thing to undo");

        red(other);
        bench.click("yes");
        assertEquals(other, SpriteStudioPalettes.level(session.colors()[5], 0));
        assertEquals(session.library().find(first).palette(), session.creation().palette());
        red(now);
        assertFalse(bench.shows("yes"), "All of them was the answer, so it is not asked again");
        assertArrayEquals(before, session.colors());
        bench.drag(new float[] {bar[0] - 140, bar[1]}, bar[0] + 140, bar[1]);
        assertFalse(bench.shows("yes"));
        assertEquals(7, SpriteStudioPalettes.level(session.colors()[5], 0), "A slider moves freely after the answer");
    }

    @Test void escGivesUpWhatAHeldButtonIsDoing() {
        start("snail");
        var session = bench.session();
        var drawn = session.creation().frames().getFirst();
        bench.pointAt(2, 2);
        bench.mouse(LEFT, true);
        bench.pointAt(9, 9);
        bench.key(GLFW_KEY_ESCAPE, 0);
        bench.pointAt(12, 4);
        bench.mouse(LEFT, false);
        assertEquals(drawn, session.creation().frames().getFirst());
        bench.key(GLFW_KEY_G, 0);
        bench.pointAt(0, 0);
        bench.mouse(LEFT, true);
        assertNotEquals(drawn, session.creation().frames().getFirst());
        bench.key(GLFW_KEY_ESCAPE, 0);
        bench.mouse(LEFT, false);
        assertEquals(drawn, session.creation().frames().getFirst(), "A fill is taken back while its button is still down");

        bench.click("color5");
        int word = session.colors()[5];
        float[] bar = bench.spot("channel0");
        bench.point(bar[0] - 140, bar[1]);
        bench.mouse(LEFT, true);
        bench.point(bar[0] + 140, bar[1]);
        assertNotEquals(word, session.colors()[5]);
        bench.key(GLFW_KEY_ESCAPE, 0);
        assertEquals(word, session.colors()[5]);
        bench.point(bar[0] - 100, bar[1]);
        bench.mouse(LEFT, false);
        assertEquals(word, session.colors()[5], "The rest of the way does nothing");
        assertTrue(bench.workspace.active());
    }

    /** As a window on Linux reports it: the event of Shift itself carries the modifiers from before it. */
    @Test void shiftCountsWhileItIsHeldAndNoLonger() {
        start("snail");
        var session = bench.session();
        bench.key(GLFW_KEY_R, 0);
        bench.stroke(LEFT, 2, 3, 12, 6);
        var plain = session.creation();
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        bench.press(GLFW_KEY_LEFT_SHIFT, 0, GLFW_PRESS);
        bench.press(GLFW_KEY_RIGHT_SHIFT, GLFW_MOD_SHIFT, GLFW_PRESS);
        bench.press(GLFW_KEY_RIGHT_SHIFT, GLFW_MOD_SHIFT, GLFW_RELEASE);
        bench.stroke(LEFT, 2, 3, 12, 6);
        assertNotEquals(plain, session.creation(), "Shift makes it a square");
        bench.press(GLFW_KEY_LEFT_SHIFT, GLFW_MOD_SHIFT, GLFW_RELEASE);
        session.undo();
        bench.stroke(LEFT, 2, 3, 12, 6);
        assertEquals(plain, session.creation());
    }

    @Test void aDoubleClickOnTheNameStillLetsYouType() {
        start("snail");
        bench.click("rename");
        bench.frames(4);
        bench.mouse(LEFT, true);
        bench.mouse(LEFT, false);
        bench.type("Emil");
        bench.key(GLFW_KEY_ENTER, 0);
        assertEquals("Emil", bench.session().creation().name());
    }

    @Test void theButtonTakesTheNameAsItStands() {
        start("snail");
        bench.click("rename");
        bench.frames(4);
        bench.type("Emil");
        bench.click("accept");
        assertEquals("Emil", bench.session().creation().name());
    }

    @Test void nothingChangesOutOfSightOnTheBehaviourPage() {
        start("snail");
        var session = bench.session();
        int color = session.color();
        bench.key(GLFW_KEY_4, GLFW_MOD_SHIFT);
        bench.key(GLFW_KEY_7, 0);
        assertEquals(color, session.color());
        assertEquals(UiMessages.text("editor.sprite_studio.toast.no_picture"), bench.chrome.spriteStudio().said());
        var drawn = session.creation();
        bench.key(GLFW_KEY_T, 0);
        assertEquals(drawn, session.creation());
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

    @Test void aSoundIsHeardFirstAndTakenWithASecondStep() {
        start("snail");
        bench.key(GLFW_KEY_4, GLFW_MOD_SHIFT);
        bench.reach("sound-BEATEN_SOUND", "setting0.less");
        var before = bench.session().creation();
        bench.click("sound-BEATEN_SOUND");
        assertEquals(List.of(), bench.heard, "Opening the list plays nothing");
        bench.click("sound-BOOM");
        bench.click("sound-CHIME");
        assertEquals(List.of("BEATEN_SOUND BOOM", "BEATEN_SOUND CHIME"), bench.heard);
        assertEquals(before, bench.session().creation(), "Listening chooses nothing");
        bench.key(GLFW_KEY_ESCAPE, 0);
        bench.click("sound-BEATEN_SOUND");
        assertEquals(before, bench.session().creation());
        bench.click("sound-BOOM");
        bench.click("take-sound");
        assertEquals(CreationSound.BOOM, CreationSounds.chosen(bench.session().creation().behaviour(), CreationBehaviour.Option.BEATEN_SOUND));
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        assertEquals(before, bench.session().creation(), "One thing to undo");
    }

    @Test void theArrowsAndEnterChooseASoundToo() {
        start("snail");
        bench.key(GLFW_KEY_4, GLFW_MOD_SHIFT);
        bench.reach("sound-BEATEN_SOUND", "setting0.less");
        bench.click("sound-BEATEN_SOUND");
        for (int key : new int[] {GLFW_KEY_LEFT, GLFW_KEY_UP}) bench.key(key, 0);
        assertEquals(List.of(), bench.heard, "There is nothing before the first one");
        bench.key(GLFW_KEY_RIGHT, 0);
        bench.key(GLFW_KEY_DOWN, 0);
        bench.key(GLFW_KEY_SPACE, 0);
        var sounds = SpriteStudioBehaviours.sounds(bench.session().creation().behaviour(), CreationBehaviour.Option.BEATEN_SOUND);
        assertEquals(List.of("BEATEN_SOUND " + sounds.get(1), "BEATEN_SOUND " + sounds.get(4), "BEATEN_SOUND " + sounds.get(4)), bench.heard);
        bench.key(GLFW_KEY_ENTER, 0);
        assertEquals(sounds.get(4), CreationSounds.chosen(bench.session().creation().behaviour(), CreationBehaviour.Option.BEATEN_SOUND));
        assertTrue(bench.workspace.active());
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

    @Test void aSpriteThatStandsInTheLevelIsOnlyDeletedWhenTheCreatorSaysSo() {
        bench.document = StudioBench.ground();
        bench.frames(3);
        start("gem");
        String id = bench.session().creation().id();
        bench.editLevel();
        for (int i = 0; i < 2; i++) {
            bench.controller.selectCreationBrush(id);
            bench.controller.setWorldCursor(new com.openggf.game.session.EditorCursorState(100 + 40 * i, 100));
            bench.controller.placeObjectSpawnAtCursor();
        }
        assertEquals(2, bench.workspace.placed(id));
        bench.key(GLFW_KEY_DELETE, GLFW_MOD_CONTROL);
        bench.key(GLFW_KEY_ENTER, 0);
        assertNotNull(bench.session().library().find(id), "The first answer keeps it");
        bench.key(GLFW_KEY_DELETE, GLFW_MOD_CONTROL);
        bench.click("yes");
        assertNull(bench.session().library().find(id));
        assertEquals(0, bench.workspace.placed(id));
        assertTrue(bench.shows("starter-crate"), "Without a sprite the studio offers to start one");
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        assertEquals(2, bench.workspace.placed(id), "Undo puts it back where it stood");
        assertEquals(id, bench.session().creation().id());
        assertFalse(bench.shows("starter-crate"), "and shows it");

        // So do the other ways to lose a sprite that stands in the level.
        bench.key(GLFW_KEY_Y, GLFW_MOD_CONTROL);
        assertEquals(2, bench.workspace.placed(id));
        bench.click("yes");
        assertEquals(0, bench.workspace.placed(id));
        assertNull(bench.session().library().find(id));
        start("crate");
        String crate = bench.session().creation().id();
        bench.controller.selectCreationBrush(crate);
        bench.controller.placeObjectSpawnAtCursor();
        bench.key(GLFW_KEY_Z, GLFW_MOD_CONTROL);
        assertTrue(bench.shows("no"));
        bench.click("no");
        assertNotNull(bench.session().library().find(crate));
    }

    @Test void aSpriteThatIsThrownIsNamedBeforeItIsDeleted() {
        start("gem");
        String gem = bench.session().creation().id();
        bench.key(GLFW_KEY_N, GLFW_MOD_CONTROL);
        start("snail");
        String snail = bench.session().creation().id();
        bench.session().behaviour(SpriteStudioBehaviours.choose(bench.session().creation().behaviour(), SpriteStudioBehaviours.Choice.MAKER));
        bench.key(GLFW_KEY_4, GLFW_MOD_SHIFT);
        int setting = 0;
        while (!bench.shows("setting" + setting + "." + gem)) assertTrue(++setting < 12, "A maker lets a creator choose what it sends out by its picture");
        bench.click("setting" + setting + "." + gem);
        assertEquals(List.of(snail), bench.session().library().usersOf(gem).stream().map(user -> user.id()).toList());
        bench.click("sprite-" + gem);
        bench.key(GLFW_KEY_DELETE, GLFW_MOD_CONTROL);
        assertTrue(bench.shows("yes"));
        bench.click("yes");
        assertNull(bench.session().library().find(gem));
    }

    @Test void aPictureComesInFromAFileAndGoesOutAgain(@TempDir Path folder) throws Exception {
        start("gem");
        var gem = bench.session().creation();
        bench.key(GLFW_KEY_E, GLFW_MOD_CONTROL);
        bench.frames(2);
        Path file = folder.resolve("My gem.png");
        answer(file.toString());
        assertTrue(Files.isRegularFile(file));
        bench.key(GLFW_KEY_E, GLFW_MOD_CONTROL);
        bench.frames(2);
        answer(file.toString());
        assertTrue(bench.shows("accept"), "A file that is there is never written over");
        bench.key(GLFW_KEY_ESCAPE, 0);

        bench.key(GLFW_KEY_O, GLFW_MOD_CONTROL);
        bench.chrome.spriteStudio().sheets().imports().visit(folder);
        for (int i = 0; i < 200 && !bench.shows("file-My gem.png"); i++) Thread.sleep(10);
        bench.click("file-My gem.png");
        assertTrue(bench.shows("into"));
        bench.click("add");
        assertEquals(2, bench.session().library().creations().size());
        var copy = bench.session().creation();
        assertNotEquals(gem.id(), copy.id());
        assertEquals(gem.width(), copy.width());
        assertFalse(bench.shows("add"), "The sheet closes by itself");

        // A shared sprite, dropped onto the window.
        bench.key(GLFW_KEY_S, GLFW_MOD_CONTROL | GLFW_MOD_SHIFT);
        bench.frames(2);
        Path shared = folder.resolve("gem.ogfsprite");
        answer(shared.toString());
        assertTrue(Files.isRegularFile(shared));
        assertTrue(bench.workspace.drop(List.of(shared)));
        bench.frames(3);
        bench.click("add");
        assertEquals(3, bench.session().library().creations().size());

        // Something that is no picture is turned down in words, and the studio goes on.
        Path broken = Files.writeString(folder.resolve("broken.png"), "not a picture");
        assertTrue(bench.workspace.drop(List.of(broken)));
        bench.frames(3);
        assertFalse(bench.shows("add"));
        assertNotNull(bench.spot("tool.pencil"));
    }

    @Test void aFileThatAppearsAfterTheWindowClosedIsNotReplaced(@TempDir Path folder) throws Exception {
        start("gem");
        bench.files.available = true;
        Path file = Files.writeString(folder.resolve("gem.png"), "somebody else's gem");
        bench.key(GLFW_KEY_E, GLFW_MOD_CONTROL);
        bench.files.choose(file, false);
        bench.frames(3);
        assertEquals("somebody else's gem", Files.readString(file));
        Path free = folder.resolve("my gem.png");
        answer(free.toString());
        assertTrue(Files.isRegularFile(free), "The studio asks for another name");
        assertFalse(bench.shows("accept"));

        bench.key(GLFW_KEY_E, GLFW_MOD_CONTROL);
        bench.files.choose(file, true);
        bench.frames(3);
        assertArrayEquals(Files.readAllBytes(free), Files.readAllBytes(file), "The creator agreed to replace it");
    }

    /** Writes a line over the one that is in the sheet and accepts it. */
    private void answer(String line) {
        bench.key(GLFW_KEY_A, GLFW_MOD_CONTROL);
        bench.type(line);
        bench.key(GLFW_KEY_ENTER, 0);
        bench.frames(2);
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
