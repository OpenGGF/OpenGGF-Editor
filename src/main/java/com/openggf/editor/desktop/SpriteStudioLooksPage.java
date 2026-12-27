package com.openggf.editor.desktop;

import com.openggf.editor.hud.SpriteStudioPictures.Strip;
import com.openggf.editor.sprite.SpriteStudioWorkspace;
import com.openggf.i18n.UiMessages;
import com.openggf.level.objects.creation.CreationDefinition;
import imgui.ImGui;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiStyleVar;
import imgui.type.ImString;

import java.util.List;
import java.util.Locale;

import static com.openggf.i18n.UiMessages.text;

/** Every character and object of the game whose look can change, with a gold corner on those that have. */
final class SpriteStudioLooksPage {
    private final StudioKit kit;
    private final SpriteStudioShell shell;
    private final ImString filter = new ImString(64);
    private Ui ui;

    SpriteStudioLooksPage(StudioKit kit, SpriteStudioShell shell) {
        this.kit = kit;
        this.shell = shell;
    }

    /** Reads one more look from the game, so the list is there at once and fills up as you look. */
    void update() {
        var workspace = shell.workspace();
        for (var each : workspace.lookables()) if (!workspace.read(each.key())) { workspace.look(each.key()); return; }
    }

    void draw(float x, float y, float width, float height) {
        ui = kit.ui();
        if (kit.page("##spriteLooks", x, y, width, height)) {
            List<SpriteStudioWorkspace.Lookable> things = shell.workspace().lookables();
            if (things.isEmpty()) ui.centredLines(ImGui.getWindowDrawList(), x + width / 2, y + height / 3, Math.min(520, width - 40), StudioKit.TEXT, text("editor.sprite_studio.looks.none"));
            else list(things);
        }
        ImGui.end();
    }

    private void list(List<SpriteStudioWorkspace.Lookable> things) {
        ui.dimParagraph(text("editor.sprite_studio.looks.intro"));
        ImGui.setNextItemWidth(Math.min(340, ImGui.getContentRegionAvailX()));
        ui.search("##looksFilter", filter, text("editor.desktop.sprites.find_look"), 0);
        String query = filter.get().strip().toLowerCase(UiMessages.locale());
        var found = things.stream().filter(thing -> query.isEmpty() || thing.name().toLowerCase(UiMessages.locale()).contains(query)
                || thing.key().toLowerCase(Locale.ROOT).contains(query)).toList();
        ImGui.pushStyleColor(ImGuiCol.ChildBg, 0);
        if (ImGui.beginChild("##looks", 0, 0, false)) {
            if (found.isEmpty()) ui.dimParagraph(text("editor.desktop.nothing_matches", java.util.Map.of("text", filter.get())));
            float gap = 10, room = ImGui.getContentRegionAvailX();
            int columns = Math.max(2, (int) ((room + gap) / 146)), lines = 1;
            float w = (float) Math.floor((room - (columns - 1) * gap) / columns);
            for (var thing : found) lines = Math.max(lines, Math.min(3, ui.wrap(thing.name(), w - 12).size()));
            float words = lines * ui.linePitch() + 8;
            var changed = shell.workspace().changedLooks();
            for (boolean characters : new boolean[] {true, false}) {
                var section = found.stream().filter(thing -> thing.character() == characters).toList();
                if (section.isEmpty()) continue;
                ui.heading(characters ? text("editor.sprite_studio.looks.characters") : text("editor.sprite_studio.looks.objects"), EditorChromeTheme.TEXT_DIM);
                ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, gap, gap);
                for (int i = 0; i < section.size(); i++) {
                    if (i % columns != 0) ImGui.sameLine();
                    card(section.get(i), w, 104 + words, words, changed.contains(section.get(i).key()));
                }
                ImGui.popStyleVar();
                ImGui.dummy(0, 4);
            }
        }
        ImGui.endChild();
        ImGui.popStyleColor();
    }

    private void card(SpriteStudioWorkspace.Lookable thing, float w, float h, float words, boolean changed) {
        if (ImGui.invisibleButton("##" + thing.key(), w, h)) kit.queue.accept(() -> shell.openLook(thing.key()));
        kit.mark("look-" + thing.key());
        if (!ImGui.isItemVisible()) return;
        boolean hot = ImGui.isItemHovered();
        float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
        var list = ImGui.getWindowDrawList();
        StudioKit.plate(list, x, y, w, h, false, hot);
        list.addRectFilled(x + 4, y + 4, x + w - 4, y + h - words, StudioKit.TILE, 3);
        Strip strip = strip(thing.key());
        if (strip != null) kit.thumbnail(list, strip, 0, x + 8, y + 8, w - 16, h - words - 12, 3, 1);
        if (changed) StudioKit.corner(list, x + w - 4, y + 4);
        if (hot) list.addRect(x, y, x + w, y + h, EditorChromeTheme.ACCENT, 5);
        float height = ui.wrap(thing.name(), w - 12).size() * ui.linePitch() - 4;
        ui.centredLines(list, x + w / 2, y + h - (words + height) / 2, w - 12, hot ? StudioKit.TEXT : EditorChromeTheme.TEXT_DIM, thing.name());
    }

    /** What a character or object is like now; null until it has been read. */
    private Strip strip(String key) {
        var workspace = shell.workspace();
        if (!workspace.read(key)) return null;
        var look = workspace.look(key);
        var picture = look.pictures().getFirst();
        return kit.pictures().strip("subject-" + key, picture, picture.usesCustomPalette()
                ? look.library().palettes().get(picture.palette() - CreationDefinition.CUSTOM_PALETTE).colors() : shell.session().colors(picture.palette()));
    }
}
