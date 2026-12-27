package com.openggf.editor.desktop;

import com.openggf.editor.LevelEditorController;
import com.openggf.editor.hud.EditorStampPictures;
import com.openggf.editor.hud.SpriteStudioPictures.Icon;
import com.openggf.editor.render.EditorObjectPreviewCache;
import com.openggf.editor.stamp.Stamp;
import com.openggf.i18n.UiMessages;
import com.openggf.level.Level;
import imgui.ImDrawList;
import imgui.ImGui;
import imgui.flag.ImGuiButtonFlags;
import imgui.flag.ImGuiMouseButton;
import imgui.flag.ImGuiStyleVar;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.openggf.i18n.UiMessages.text;

/** The project's stamps and good pieces of the game's own acts as pictures: a click hangs one from the cursor, a right click renames or deletes a stamp. */
final class StampLibrary implements AutoCloseable {
    private final StudioKit kit;
    private final EditorStampPictures pictures = new EditorStampPictures();
    private Consumer<Runnable> edits = Runnable::run;

    StampLibrary(StudioKit kit) { this.kit = kit; }

    void edits(Consumer<Runnable> dispatcher) { edits = dispatcher; }

    /** Lets go of pictures of another level or of tiles that have changed; once a frame, whether or not the list is on show. */
    void refresh(Level level, long art) { if (level != null) pictures.refresh(level, art); }

    void draw(LevelEditorController controller, EditorObjectPreviewCache objects, String query, Runnable save) {
        Ui ui = kit.ui();
        var shelf = controller.shelf();
        var all = shelf.contents().stamps();
        ready(controller);
        if (kit.wide("save-stamp", Icon.ADD, text("editor.canvas.action.save_stamp"), -1, false)) edits.accept(save);
        ui.tooltip(StudioKit.withKey(text("editor.canvas.action.save_stamp"), "K"));
        ui.dimParagraph(text(!all.isEmpty() ? "editor.desktop.stamps_help" : shelf.keepsStamps() ? "editor.canvas.error.no_stamps" : "editor.canvas.error.stamps_need_project"));
        if (all.isEmpty() && ready.isEmpty()) return;
        if (ImGui.beginChild("##stamps", 0, 0, false)) {
            var own = matching(all, query);
            var pieces = matching(ready, query);
            if (own.isEmpty() && pieces.isEmpty()) ui.dimParagraph(text("editor.desktop.nothing_matches", Map.of("text", query)));
            // With both kinds on show each says what it is; the newest stamp is what a creator most likely wants next.
            if (!own.isEmpty() && !ready.isEmpty()) ui.heading(text("editor.ground.library.my_stamps"), EditorChromeTheme.TEXT_DIM);
            tiles(controller, objects, own.reversed());
            if (!own.isEmpty() && !pieces.isEmpty()) ImGui.spacing();
            if (!pieces.isEmpty()) ui.heading(text("editor.ground.library.ready_made"), EditorChromeTheme.TEXT_DIM);
            tiles(controller, objects, pieces);
        }
        ImGui.endChild();
    }

    private List<Stamp> ready = List.of();
    private Object level;
    private long steps = -1, language = -1;

    /** Which of the game's pieces fit is asked again after every edit, as they need the game's own art. */
    private void ready(LevelEditorController controller) {
        if (level == controller.currentLevel() && steps == controller.historyRevision() && language == UiMessages.revision()) return;
        level = controller.currentLevel();
        steps = controller.historyRevision();
        language = UiMessages.revision();
        ready = controller.shelf().ready();
    }

    private static List<Stamp> matching(List<Stamp> stamps, String query) {
        return stamps.stream().filter(stamp -> query.isEmpty() || stamp.name().toLowerCase(UiMessages.locale()).contains(query)).toList();
    }

    private void tiles(LevelEditorController controller, EditorObjectPreviewCache objects, List<Stamp> stamps) {
        if (stamps.isEmpty()) return;
        float gap = 8, room = ImGui.getContentRegionAvailX();
        int columns = Math.max(1, (int) ((room + gap) / 138)), at = 0;
        float w = (room - (columns - 1) * gap) / columns, words = kit.names(stamps.stream().map(Stamp::name).toList(), w), h = Math.min(w, 130) + words;
        ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, gap, gap);
        for (var stamp : stamps) {
            if (at++ % columns != 0) ImGui.sameLine();
            tile(controller, objects, stamp, w, h, words);
        }
        ImGui.popStyleVar();
    }

    private void tile(LevelEditorController controller, EditorObjectPreviewCache objects, Stamp stamp, float w, float h, float words) {
        Ui ui = kit.ui();
        var shelf = controller.shelf();
        int act = shelf.act(stamp);
        ImGui.pushID((act > 0 ? "ready-" : "") + stamp.name());
        if (ImGui.invisibleButton("##stamp", w, h, ImGuiButtonFlags.MouseButtonLeft | ImGuiButtonFlags.MouseButtonRight) && ImGui.isMouseReleased(ImGuiMouseButton.Left))
            edits.accept(() -> shelf.place(stamp));
        kit.mark((act > 0 ? "ready-" : "stamp-") + stamp.name());
        if (ImGui.isItemVisible()) {
            float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
            var list = ImGui.getWindowDrawList();
            boolean held = stamp.equals(controller.placingStamp());
            StudioKit.plate(list, x, y, w, h, held, ImGui.isItemHovered());
            list.addRectFilled(x + 4, y + 4, x + w - 4, y + h - words, StudioKit.TILE, 3);
            pictures.draw(target(list), stamp, objects, x + 8, y + 8, w - 16, h - words - 12);
            kit.name(list, stamp.name(), x, y, w, h, words, held);
        }
        if (!ImGui.isPopupOpen("##about")) ui.tooltip(stamp.name() + "\n" + facts(stamp, act));
        // The game's own pieces are not the creator's to rename or delete.
        if (act == 0 && ImGui.isItemClicked(ImGuiMouseButton.Right)) ImGui.openPopup("##about");
        if (ImGui.beginPopup("##about")) {
            ui.popup();
            if (ui.menuItem(text("editor.sprite_studio.command.place"), "")) edits.accept(() -> shelf.place(stamp));
            if (ui.menuItem(text("editor.canvas.stamp.rename"), "")) edits.accept(() -> shelf.rename(stamp));
            if (ui.menuItem(text("editor.sprite_studio.command.delete"), "")) edits.accept(() -> shelf.delete(stamp));
            ImGui.endPopup();
        }
        ImGui.popID();
    }

    private static String facts(Stamp stamp, int act) {
        var facts = new ArrayList<String>();
        if (act > 0) facts.add(text("editor.ground.library.ready_made_from", Map.of("act", act)));
        if (stamp.area() != null) facts.add(text("editor.canvas.library.stamp_blocks",
                Map.of("width", String.valueOf(stamp.area().width()), "height", String.valueOf(stamp.area().height()))));
        if (stamp.placements() > 0) facts.add(text("editor.canvas.library.stamp_things", Map.of("count", stamp.placements())));
        return String.join("\n", facts);
    }

    private static EditorStampPictures.Target target(ImDrawList list) {
        return new EditorStampPictures.Target() {
            @Override public void image(int texture, float x, float y, float w, float h) { list.addImage(texture, x, y, x + w, y + h); }
            @Override public void frame(float x, float y, float w, float h, int rgb) { list.addRect(x, y, x + w, y + h, EditorChromeTheme.rgba(rgb, 1)); }
        };
    }

    @Override public void close() { pictures.close(); }
}
