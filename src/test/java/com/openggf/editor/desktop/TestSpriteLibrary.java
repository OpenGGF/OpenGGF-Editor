package com.openggf.editor.desktop;

import com.openggf.editor.EditorCommandPalette.HostCommand;
import com.openggf.editor.EditorSpawnEditMode;
import com.openggf.editor.sprite.SpriteStudioStarters;
import com.openggf.i18n.UiMessages;
import com.openggf.level.objects.authored.AuthoredObjectProperties;
import com.openggf.level.objects.creation.CreationDefinition;
import com.openggf.platform.HostWindow;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

/** The project's own sprites in the level editor: pick, place, look at and open them. */
@EnabledOnOs(OS.LINUX)
class TestSpriteLibrary {
    private StudioBench bench;
    private String snail, gem;

    @BeforeEach void openAProjectWithTwoSprites() {
        UiMessages.selectLanguage("en");
        bench = new StudioBench(StudioBench.project(), 1280, 720, 1);
        snail = draw("snail");
        gem = draw("gem");
        bench.workspace.deactivate();
        bench.editLevel();
        bench.controller.setSpawnEditMode(EditorSpawnEditMode.OBJECTS);
        bench.frames(4);
    }

    @AfterEach void close() throws Exception { bench.close(); }

    private String draw(String starter) {
        CreationDefinition kind = SpriteStudioStarters.library().creations().stream().filter(each -> each.id().equals(starter)).findFirst().orElseThrow();
        return SpriteStudioStarters.create(bench.session(), kind).id();
    }

    @Test void aClickPicksTheSpriteAndTheLevelTakesIt() {
        bench.click("library-" + snail);
        assertEquals(snail, bench.controller.objectPalette().creationId());
        assertFalse(bench.workspace.active(), "One click does not leave the level");
        bench.controller.placeObjectSpawnAtCursor();
        var placed = bench.controller.selectedObjectSpawn();
        assertEquals(snail, assertInstanceOf(AuthoredObjectProperties.Creation.class, placed.authoredProperties()).creationId());
        assertEquals(List.of(snail), bench.document.level().getObjects().stream()
                .map(object -> ((AuthoredObjectProperties.Creation) object.authoredProperties()).creationId()).toList());
        bench.controller.undo();
        assertTrue(bench.document.level().getObjects().isEmpty(), "Placing is one step to undo");
    }

    @Test void twoClicksOpenItInTheStudio() {
        float[] at = bench.spot("library-" + snail);
        bench.point(at[0], at[1]);
        for (int click = 0; click < 2; click++) { bench.mouse(GLFW_MOUSE_BUTTON_LEFT, true); bench.mouse(GLFW_MOUSE_BUTTON_LEFT, false); }
        assertTrue(bench.workspace.active());
        assertEquals(snail, bench.session().creation().id());
    }

    @Test void aPlacedSpriteOpensFromTheInspector() {
        bench.controller.selectCreationBrush(snail);
        bench.controller.placeObjectSpawnAtCursor();
        bench.session().open(gem);
        bench.click("open");
        assertTrue(bench.workspace.active());
        assertEquals(snail, bench.session().creation().id());
    }

    /** The key that starts a playtest goes down in the editor and comes up in the game. */
    @Test void nothingStaysHeldWhileTheGameHasTheWindow() {
        bench.press(GLFW_KEY_TAB, GLFW_MOD_SHIFT, GLFW_PRESS);
        bench.mouse(GLFW_MOUSE_BUTTON_LEFT, true);
        assertTrue(imgui.ImGui.isKeyDown(imgui.flag.ImGuiKey.Tab) && imgui.ImGui.getIO().getKeyShift() && imgui.ImGui.isMouseDown(0));
        bench.chrome.setActive(false);
        bench.press(GLFW_KEY_TAB, GLFW_MOD_SHIFT, GLFW_RELEASE);
        bench.chrome.mouseButton(GLFW_MOUSE_BUTTON_LEFT, GLFW_RELEASE);
        bench.chrome.mouseMove(321, 123);
        bench.chrome.setActive(true);
        bench.frames(2);
        assertFalse(imgui.ImGui.isMousePosValid(), "A pointer that has not moved since points at nothing");
        bench.chrome.mouseMove(322, 123);
        bench.frames(2);
        assertFalse(imgui.ImGui.isKeyDown(imgui.flag.ImGuiKey.Tab));
        assertFalse(imgui.ImGui.getIO().getKeyShift());
        assertFalse(imgui.ImGui.isMouseDown(0));
        assertEquals(322, imgui.ImGui.getMousePosX());
    }

    @Test void theStudioIsOneButtonAway() {
        bench.click("studio");
        assertTrue(bench.workspace.active());
    }

    @Test void aStockLevelHasTheButtonAndNoSprites() {
        bench.document = null;
        bench.frames(3);
        assertNotNull(bench.spot("studio"));
        assertThrows(AssertionError.class, () -> bench.spot("library-" + snail));
    }

    @Test void escClosesAnOpenMenuAndNothingElse() {
        bench.point(24, 12);
        bench.mouse(GLFW_MOUSE_BUTTON_LEFT, true);
        bench.mouse(GLFW_MOUSE_BUTTON_LEFT, false);
        assertFalse(bench.chrome.key(GLFW_KEY_ESCAPE, GLFW_PRESS, 0), "An open menu keeps the key to itself");
        bench.chrome.key(GLFW_KEY_ESCAPE, GLFW_RELEASE, 0);
        bench.frames(2);
        assertTrue(bench.chrome.key(GLFW_KEY_ESCAPE, GLFW_PRESS, 0), "The menu has closed, so the key is the level editor's");
        bench.chrome.key(GLFW_KEY_ESCAPE, GLFW_RELEASE, 0);
    }

    @Test void aSmallWindowGrowsOnceAndIsTheCreatorsAfterThat() {
        var asked = new java.util.ArrayList<String>();
        int[] size = {640, 448, 1100, 900};
        var window = new HostWindow() {
            public Size size() { return new Size(size[0], size[1]); }
            public Size framebufferSize() { return size(); }
            public Size availableSize() { return new Size(size[2], size[3]); }
            public boolean windowed() { return true; }
            public boolean maximized() { return false; }
            public void resize(int width, int height) { asked.add(width + "x" + height); }
            public void pollEvents() { }
            public void swapBuffers() { }
            public boolean shouldClose() { return false; }
            public void requestExit() { }
            public void close() { }
        };
        bench.chrome.makeRoom(window);
        assertEquals(List.of("1100x720"), asked, "No larger than the screen has room for");
        bench.chrome.makeRoom(window);
        assertEquals(1, asked.size());
    }

    @Test void aWindowThatGrowsStaysInTheMiddleAndOnTheScreen() {
        assertEquals(320, ImGuiEditorChrome.corner(640, 640, 0, 1280));
        assertEquals(10, ImGuiEditorChrome.corner(100, 640, 10, 1280), "Not past the left edge");
        assertEquals(1280, ImGuiEditorChrome.corner(1800, 640, 0, 1280), "Nor past the right one");
        assertEquals(30, ImGuiEditorChrome.corner(100, 640, 30, -200), "The title bar stays in reach on a small screen");
    }

    @Test void theMenuOffersNoWorkspaceItCannotShow() {
        var palette = com.openggf.editor.EditorCommandPalette.forController(bench.controller);
        palette.setWorkspaceCommands(List.of(new HostCommand(UiMessages.text("editor.host.route_tapes_workspace"), "", () -> fail("Nothing would open")),
                new HostCommand(UiMessages.text("editor.host.sprite_studio_workspace"), "", bench.workspace::activate)));
        assertEquals(List.of(UiMessages.text("editor.host.sprite_studio_workspace")),
                ImGuiEditorChrome.workspaces(palette).stream().map(HostCommand::label).toList());
    }
}
