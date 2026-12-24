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
import java.util.Map;
import java.util.function.Consumer;

import static com.openggf.i18n.UiMessages.text;

/** The project's stamps as pictures: a click hangs one from the cursor, a right click renames or deletes it. */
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
        if (kit.wide("save-stamp", Icon.ADD, text("editor.canvas.action.save_stamp"), -1, false)) edits.accept(save);
        ui.tooltip(StudioKit.withKey(text("editor.canvas.action.save_stamp"), "K"));
        if (all.isEmpty()) {
            ui.dimParagraph(text(shelf.keepsStamps() ? "editor.canvas.error.no_stamps" : "editor.canvas.error.stamps_need_project"));
            return;
        }
        ui.dimParagraph(text("editor.desktop.stamps_help"));
        if (ImGui.beginChild("##stamps", 0, 0, false)) {
            var stamps = all.stream().filter(stamp -> query.isEmpty() || stamp.name().toLowerCase(UiMessages.locale()).contains(query)).toList();
            if (stamps.isEmpty()) ui.dimParagraph(text("editor.desktop.nothing_matches", Map.of("text", query)));
            float gap = 8, room = ImGui.getContentRegionAvailX();
            int columns = Math.max(1, (int) ((room + gap) / 138)), at = 0;
            float w = (room - (columns - 1) * gap) / columns, words = kit.names(stamps.stream().map(Stamp::name).toList(), w), h = Math.min(w, 130) + words;
            ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, gap, gap);
            // The newest is what a creator most likely wants next.
            for (var stamp : stamps.reversed()) {
                if (at++ % columns != 0) ImGui.sameLine();
                tile(controller, objects, stamp, w, h, words);
            }
            ImGui.popStyleVar();
        }
        ImGui.endChild();
    }

    private void tile(LevelEditorController controller, EditorObjectPreviewCache objects, Stamp stamp, float w, float h, float words) {
        Ui ui = kit.ui();
        var shelf = controller.shelf();
        ImGui.pushID(stamp.name());
        if (ImGui.invisibleButton("##stamp", w, h, ImGuiButtonFlags.MouseButtonLeft | ImGuiButtonFlags.MouseButtonRight)) edits.accept(() -> shelf.place(stamp));
        kit.mark("stamp-" + stamp.name());
        if (ImGui.isItemVisible()) {
            float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
            var list = ImGui.getWindowDrawList();
            boolean held = stamp.equals(controller.placingStamp());
            StudioKit.plate(list, x, y, w, h, held, ImGui.isItemHovered());
            list.addRectFilled(x + 4, y + 4, x + w - 4, y + h - words, StudioKit.TILE, 3);
            pictures.draw(target(list), stamp, objects, x + 8, y + 8, w - 16, h - words - 12);
            kit.name(list, stamp.name(), x, y, w, h, words, held);
        }
        if (!ImGui.isPopupOpen("##about")) ui.tooltip(stamp.name() + "\n" + facts(stamp));
        if (ImGui.isItemClicked(ImGuiMouseButton.Right)) ImGui.openPopup("##about");
        if (ImGui.beginPopup("##about")) {
            ui.popup();
            if (ui.menuItem(text("editor.sprite_studio.command.place"), "")) edits.accept(() -> shelf.place(stamp));
            if (ui.menuItem(text("editor.canvas.stamp.rename"), "")) edits.accept(() -> shelf.rename(stamp));
            if (ui.menuItem(text("editor.sprite_studio.command.delete"), "")) edits.accept(() -> shelf.delete(stamp));
            ImGui.endPopup();
        }
        ImGui.popID();
    }

    private static String facts(Stamp stamp) {
        var facts = new ArrayList<String>();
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
