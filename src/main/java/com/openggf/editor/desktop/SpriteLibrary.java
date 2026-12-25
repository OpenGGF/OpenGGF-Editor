package com.openggf.editor.desktop;

import com.openggf.editor.LevelEditorController;
import com.openggf.editor.hud.SpriteStudioPictures.Icon;
import com.openggf.editor.sprite.SpriteStudioBehaviours;
import com.openggf.editor.sprite.SpriteStudioSession;
import com.openggf.editor.sprite.SpriteStudioText;
import com.openggf.editor.sprite.SpriteStudioWorkspace;
import com.openggf.i18n.UiMessages;
import com.openggf.level.objects.creation.CreationDefinition;
import imgui.ImGui;
import imgui.flag.ImGuiButtonFlags;
import imgui.flag.ImGuiMouseButton;
import imgui.flag.ImGuiStyleVar;

import java.util.List;
import java.util.function.Consumer;

import static com.openggf.i18n.UiMessages.text;

/** The project's own sprites in the level editor: in the object library and in the inspector. */
final class SpriteLibrary implements AutoCloseable {
    static final String KEY = "openggf:creation";

    private final StudioKit kit;
    private Consumer<Runnable> edits = Runnable::run;
    /** The brush the list last scrolled to. */
    private String revealed, clicked;

    SpriteLibrary(EditorChromeHost host) { kit = new StudioKit(host); }

    StudioKit kit() { return kit; }

    /** One editor tick; the pictures move on. */
    void tick() { kit.tick++; }

    void edits(Consumer<Runnable> dispatcher) { edits = kit.queue = dispatcher; }

    /** Moving pictures of the sprites, above the game's own objects. A click makes one the brush, two open it. */
    void draw(SpriteStudioWorkspace studio, LevelEditorController controller, String query) {
        if (studio == null) return;
        Ui ui = kit.ui();
        var session = studio.session();
        List<CreationDefinition> sprites = session == null ? List.of() : session.shown().creations().stream()
                .filter(sprite -> query.isEmpty() || sprite.name().toLowerCase(UiMessages.locale()).contains(query)).toList();
        if (!query.isEmpty() && sprites.isEmpty()) return;
        if (query.isEmpty()) {
            if (kit.wide("studio", Icon.PENCIL, text("editor.sprite_studio.title"), -1, false)) edits.accept(studio::activate);
            if (kit.wide("looks", Icon.LOOK, text("editor.sprite_studio.command.looks"), -1, false)) edits.accept(studio::activateLooks);
        }
        if (!sprites.isEmpty() && ui.collapsing(text("editor.sprite_studio.gallery"), true)) {
            kit.pictures().retainSprites(session);
            float gap = 8, room = ImGui.getContentRegionAvailX();
            int columns = Math.max(1, (int) ((room + gap) / 96)), at = 0;
            float w = (room - (columns - 1) * gap) / columns, words = kit.names(sprites.stream().map(CreationDefinition::name).toList(), w), h = Math.min(w, 96) + words;
            String brush = KEY.equals(controller.objectPalette().selectedObjectKey()) ? controller.objectPalette().creationId() : null;
            ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, gap, gap);
            for (var sprite : sprites) {
                if (at++ % columns != 0) ImGui.sameLine();
                tile(studio, session, controller, sprite, w, h, words, sprite.id().equals(brush));
            }
            ImGui.popStyleVar();
            if (brush != null && brush.equals(revealed)) clicked = null;
            revealed = brush;
        }
        ImGui.dummy(0, 4);
        ui.heading(text("editor.desktop.sprites.game_objects"), EditorChromeTheme.TEXT_DIM);
    }

    private void tile(SpriteStudioWorkspace studio, SpriteStudioSession session, LevelEditorController controller, CreationDefinition sprite,
                      float w, float h, float words, boolean chosen) {
        String id = sprite.id();
        ImGui.pushID(id);
        if (ImGui.invisibleButton("##sprite", w, h, ImGuiButtonFlags.MouseButtonLeft | ImGuiButtonFlags.MouseButtonRight)) {
            clicked = id;
            edits.accept(() -> controller.selectCreationBrush(id));
        }
        kit.mark("library-" + id);
        // One that was clicked stays where it is, or the second click of a double click would meet another one.
        if (chosen && !id.equals(revealed) && !id.equals(clicked)) ImGui.setScrollHereY();
        if (ImGui.isItemHovered() && ImGui.isMouseDoubleClicked(ImGuiMouseButton.Left)) edits.accept(() -> open(studio, id));
        if (ImGui.isItemVisible()) kit.tile(sprite, kit.pictures().sprite(session, sprite), sprite.name(), w, h, words, chosen);
        if (!ImGui.isPopupOpen("##about")) kit.ui().tooltip(sprite.name() + "\n" + behaviour(sprite) + "\n" + text("editor.desktop.sprites.library_tip"));
        if (ImGui.isItemClicked(ImGuiMouseButton.Right)) ImGui.openPopup("##about");
        if (ImGui.beginPopup("##about")) {
            kit.ui().popup();
            if (kit.ui().menuItem(text("editor.sprite_studio.command.place"), "")) edits.accept(() -> controller.selectCreationBrush(id));
            if (kit.ui().menuItem(text("editor.desktop.sprites.open"), "")) edits.accept(() -> open(studio, id));
            ImGui.endPopup();
        }
        ImGui.popID();
    }

    static String behaviour(CreationDefinition sprite) { return SpriteStudioText.behaviour(SpriteStudioBehaviours.of(sprite.behaviour())); }

    private static void open(SpriteStudioWorkspace studio, String id) {
        studio.activate();
        if (studio.session() != null) studio.open(id);
    }

    /** One of the project's sprites, or null. */
    static CreationDefinition find(SpriteStudioWorkspace studio, String id) {
        return studio == null || id == null || studio.session() == null ? null : studio.session().shown().find(id);
    }

    /** A sprite's moving picture with its name and what it does beside it, for the inspector. */
    void card(SpriteStudioWorkspace studio, CreationDefinition sprite) {
        float side = 72, width = ImGui.getContentRegionAvailX(), x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
        Ui ui = kit.ui();
        boolean mirrored = ui.mirrored();
        var list = ImGui.getWindowDrawList();
        float left = mirrored ? x + width - side : x;
        list.addRectFilled(left, y, left + side, y + side, StudioKit.TILE, 5);
        kit.moving(sprite, kit.pictures().sprite(studio.session(), sprite), left + 4, y + 4, side - 8, side - 8);
        float words = mirrored ? x : x + side + 12, room = width - side - 12;
        float name = ui.lines(list, words, y + 8, room, StudioKit.TEXT, sprite.name());
        float about = ui.lines(list, words, y + 11 + name, room, EditorChromeTheme.TEXT_DIM, behaviour(sprite));
        ImGui.dummy(width, Math.max(side, name + about + 16));
    }

    /** Opens the sprite of the object being looked at. */
    void openButton(SpriteStudioWorkspace studio, CreationDefinition sprite) {
        if (kit.wide("open", Icon.PENCIL, text("editor.desktop.sprites.open"), -1, false)) edits.accept(() -> open(studio, sprite.id()));
    }

    @Override public void close() { kit.close(); }
}
