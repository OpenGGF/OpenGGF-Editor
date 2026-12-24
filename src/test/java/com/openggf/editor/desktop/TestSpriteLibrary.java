package com.openggf.editor.desktop;

import com.openggf.editor.EditorCommandPalette.HostCommand;
import com.openggf.editor.EditorSpawnEditMode;
import com.openggf.editor.sprite.SpriteStudioStarters;
import com.openggf.i18n.UiMessages;
import com.openggf.level.objects.authored.AuthoredObjectProperties;
import com.openggf.level.objects.creation.CreationDefinition;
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

    @Test void theMenuOffersNoWorkspaceItCannotShow() {
        var palette = com.openggf.editor.EditorCommandPalette.forController(bench.controller);
        palette.setWorkspaceCommands(List.of(new HostCommand(UiMessages.text("editor.host.route_tapes_workspace"), "", () -> fail("Nothing would open")),
                new HostCommand(UiMessages.text("editor.host.sprite_studio_workspace"), "", bench.workspace::activate)));
        assertEquals(List.of(UiMessages.text("editor.host.sprite_studio_workspace")),
                ImGuiEditorChrome.workspaces(palette).stream().map(HostCommand::label).toList());
    }
}
