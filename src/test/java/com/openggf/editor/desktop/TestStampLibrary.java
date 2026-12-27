package com.openggf.editor.desktop;

import com.openggf.editor.EditorInputHandler.Action;
import com.openggf.editor.EditorSpawnEditMode;
import com.openggf.editor.project.EditorProjectWorkspace;
import com.openggf.editor.stamp.ReadyPieces;
import com.openggf.game.internal.ReadyMadePieces;
import com.openggf.game.session.EditorCursorState;
import com.openggf.game.sonic2.Sonic2GameModule;
import com.openggf.i18n.UiMessages;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_RIGHT;

/** Stamps in the desktop level editor: kept, chosen by picture and placed. */
@EnabledOnOs(OS.LINUX)
class TestStampLibrary {
    private StudioBench bench;

    @BeforeEach void openAProjectWithTwoStamps() {
        UiMessages.selectLanguage("en");
        bench = new StudioBench(StudioBench.ground(), 1280, 720, 1);
        bench.keepProject();
        bench.workspace.deactivate();
        bench.actions = action -> {
            if (action == Action.PLACE_STAMP) assertTrue(bench.chrome.showStamps());
            else if (action == Action.SAVE_STAMP) bench.controller.shelf().save();
            else fail(action.toString());
        };
        keep("Ledge", 256, StudioBench.SURFACE);
        keep("Wall", 512, StudioBench.SURFACE + 128);
        bench.frames(3);
    }

    @AfterEach void close() throws Exception { bench.close(); }

    private void keep(String name, int x, int y) {
        var controller = bench.controller;
        controller.setWorldCursor(new EditorCursorState(x, y));
        controller.beginRegionAtCursor();
        controller.finishRegionSelection();
        bench.document.setShelf(controller.shelf().contents().withStamp(controller.selectionAsStamp(name)));
        controller.clearRegionSelection();
    }

    @Test void anyStampCanBeChosenByItsPicture() {
        assertFalse(bench.shows("stamp-Ledge"));
        bench.actions.accept(Action.PLACE_STAMP);
        assertTrue(bench.shows("stamp-Wall"));
        bench.click("stamp-Ledge");
        var stamp = bench.controller.placingStamp();
        assertEquals("Ledge", stamp.name());
        bench.controller.setWorldCursor(new EditorCursorState(900, 128));
        bench.controller.commitPastePreview();
        assertEquals(1, bench.document.level().getMap().getValue(0, 7, 1), "The ledge stands where it was placed");
        assertSame(stamp, bench.controller.placingStamp(), "Another one hangs from the cursor");
        bench.click("stamp-Wall");
        assertEquals("Wall", bench.controller.placingStamp().name());
    }

    @Test void savingTheSelectionAsksForAName() {
        bench.controller.setWorldCursor(new EditorCursorState(256, StudioBench.SURFACE));
        bench.controller.beginRegionAtCursor();
        bench.controller.finishRegionSelection();
        bench.click("stamps");
        bench.click("save-stamp");
        assertTrue(bench.controller.projects().menu().isOpen());
    }

    @Test void theListStaysUntilAnotherWayOfWorkingIsChosen() {
        bench.click("stamps");
        assertTrue(bench.shows("stamp-Ledge"));
        bench.controller.setSpawnEditMode(EditorSpawnEditMode.OBJECTS);
        bench.frames(2);
        assertFalse(bench.shows("stamp-Ledge"));
        bench.click("stamps");
        assertTrue(bench.shows("stamp-Ledge"));
    }

    @Test void piecesOfTheGameStandBesideTheCreatorsOwn() throws Exception {
        assertFalse(bench.shows("ready-Hill"));
        var places = List.of(new ReadyMadePieces.Place(ReadyMadePieces.Kind.HILL, 0, 4, 3, 2, 2));
        var collector = new ReadyPieces.Collector(new Sonic2GameModule(), 2, places);
        collector.read(0, bench.document.level());
        teach(collector.pieces());
        bench.click("stamps");
        assertTrue(bench.shows("stamp-Wall"));
        bench.reach("ready-Hill", "stamp-Wall");
        bench.click("ready-Hill", GLFW_MOUSE_BUTTON_RIGHT);
        bench.frames(2);
        assertNull(bench.controller.placingStamp(), "The game's own pieces have nothing to rename or delete");
        bench.click("ready-Hill");
        assertEquals("Hill", bench.controller.placingStamp().name());
        assertEquals(1, bench.controller.shelf().act(bench.controller.placingStamp()));
        bench.controller.setWorldCursor(new EditorCursorState(900, 128));
        bench.controller.commitPastePreview();
        assertEquals(1, bench.document.level().getMap().getValue(0, 7, 1));
    }

    /** What a project learns from the game while it opens; there is no game here. */
    private void teach(ReadyPieces pieces) throws Exception {
        var made = Class.forName("com.openggf.editor.project.ZoneLessons").getDeclaredConstructors()[0];
        made.setAccessible(true);
        var field = EditorProjectWorkspace.class.getDeclaredField("lessons");
        field.setAccessible(true);
        field.set(bench.controller.projects(), made.newInstance(null, null, CompletableFuture.completedFuture(null), pieces));
    }
}
