package com.openggf.editor.desktop;

import com.openggf.editor.hud.SpriteStudioPictures.Icon;
import com.openggf.editor.sprite.SpriteStudioPalettes;
import com.openggf.editor.sprite.SpriteStudioSession;
import com.openggf.editor.sprite.SpriteStudioSession.Tool;
import com.openggf.editor.sprite.SpriteStudioText;
import com.openggf.level.objects.creation.CreationDefinition;
import com.openggf.level.objects.creation.CreationPalette;
import imgui.ImGui;

import java.util.Arrays;
import java.util.Map;

import static com.openggf.i18n.UiMessages.text;

/** The panel beside the canvas: the moving preview, the sprite's sixteen colours and what one press does to the picture. */
final class SpriteStudioColours {
    /** What the next colour picked is for. */
    private enum Blend { NONE, COPY, SWAP, RAMP }

    private static final float SWATCH = 30, BAR = 18, GAP = 4;
    private static final String[] PICTURE = {"edit.cut", "edit.copy", "edit.paste", "edit.clear", "edit.all", "edit.deselect",
            "edit.flip_h", "edit.flip_v", "edit.rotate", "sprite.size"};
    private static final String[] LOOK = {"edit.cut", "edit.copy", "edit.paste", "edit.clear", "edit.all", "edit.deselect",
            "edit.flip_h", "edit.flip_v", "edit.rotate", "sprite.import"};

    private final StudioKit kit;
    private final SpriteStudioShell shell;
    private Ui ui;
    private SpriteStudioSession session;
    private Blend blend = Blend.NONE;
    private boolean keepClose = true;
    private int sent = -1;
    /** A slider is held; and it was given up or brought up a question, so the rest of its way does nothing. */
    private boolean sliding, over;

    SpriteStudioColours(StudioKit kit, SpriteStudioShell shell) {
        this.kit = kit;
        this.shell = shell;
    }

    boolean blending() { return blend != Blend.NONE; }
    void blendOff() { blend = Blend.NONE; }

    /** Finishes a copy, swap or blend; false when none was waiting for a second colour. */
    boolean blendWith(int index) {
        var now = shell.session();
        Blend waiting = blend;
        int from = now.color();
        blend = Blend.NONE;
        if (waiting == Blend.NONE || index == from || index == 0) return false;
        switch (waiting) {
            case COPY -> shell.recolour(() -> now.copyColor(from, index, shell.paletteName()));
            // Every sprite with these colours looks the same afterwards.
            case SWAP -> now.swapColors(from, index, shell.paletteName());
            default -> shell.recolour(() -> now.ramp(from, index, shell.paletteName()));
        }
        return true;
    }

    void draw() {
        ui = kit.ui();
        session = shell.session();
        var creation = session.creation();
        boolean look = shell.look() != null;
        float width = ImGui.getContentRegionAvailX(), height = Math.clamp(ImGui.getWindowHeight() - (look ? 590 : 510), 104, 190);
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
        int frame = shell.playingFrame();
        kit.show(x, y, width, height, creation, shell.strip(creation), frame, frame == session.frame() && !shell.original());
        ImGui.getWindowDrawList().addRect(x, y, x + width, y + height, EditorChromeTheme.GRID_LINE);
        ImGui.dummy(width, height);
        if (session.tool() == Tool.HITBOX) {
            ui.paragraph(text("editor.sprite_studio.hint.hitbox"));
            if (kit.wide("fit", Icon.HITBOX, text("editor.sprite_studio.fit_hitbox"), -1, false)) kit.queue.accept(session::fitHitbox);
            ImGui.separator();
        }
        if (look) original();
        swatches(width);
        chosen(width);
        if (look) lookColors(creation); else palettes(creation);
        ImGui.separator();
        shell.commandRow(look ? LOOK : PICTURE);
        if (!look) return;
        ImGui.separator();
        ui.dimParagraph(text("editor.sprite_studio.look.facts"));
        kit.wide(shell.commands().find("look.restore_all"), -1);
    }

    /** The game's own picture: to look at while the button is held, and to go back to. */
    private void original() {
        kit.wide("original", Icon.EYE, text("editor.sprite_studio.look.show"), -1, false);
        shell.peek(ImGui.isItemActive());
        ui.tooltip(StudioKit.withKey(text("editor.sprite_studio.look.show"), "A"));
        kit.wide(shell.commands().find("look.restore"), -1);
    }

    /** One set of colours for all the poses, beside the level's own. */
    private void lookColors(CreationDefinition creation) {
        ui.dimParagraph(text("editor.sprite_studio.look.colors"));
        if (creation.usesCustomPalette() && kit.wide("level-colors", Icon.ONCE, text("editor.sprite_studio.look.level_colors"), -1, false))
            kit.queue.accept(shell::levelColors);
    }

    private void swatches(float width) {
        int[] words = session.colors();
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY(), w = (width - 7 * GAP) / 8;
        var list = ImGui.getWindowDrawList();
        for (int i = 0; i < words.length; i++) {
            int index = i;
            float left = x + i % 8 * (w + GAP), top = y + i / 8 * (SWATCH + GAP);
            ImGui.setCursorScreenPos(left, top);
            if (ImGui.invisibleButton("##color" + i, w, SWATCH)) kit.queue.accept(() -> shell.chooseColor(index));
            kit.mark("color" + i);
            if (i == 0) {
                var painter = kit.painter(list, left, top, w, SWATCH, 2);
                kit.checker(painter, painter.area(), 4);
                list.addLine(left + 5, top + SWATCH - 5, left + w - 5, top + 5, EditorChromeTheme.rgba(0xE4574F, 1), 2);
            } else list.addRectFilled(left, top, left + w, top + SWATCH, EditorChromeTheme.rgba(CreationPalette.rgb(words[i]), 1), 3);
            if (i == session.color()) {
                list.addRect(left - 2, top - 2, left + w + 2, top + SWATCH + 2, StudioKit.TEXT, 4, 0, 2);
                list.addRect(left, top, left + w, top + SWATCH, EditorChromeTheme.CANVAS_BG, 3);
            } else if (ImGui.isItemHovered()) list.addRect(left - 1, top - 1, left + w + 1, top + SWATCH + 1, EditorChromeTheme.TEXT_DIM, 4);
            ui.tooltip(StudioKit.withKey(name(i), i < 10 ? String.valueOf(i) : ""));
        }
        ImGui.setCursorScreenPos(x, y);
        ImGui.dummy(width, 2 * SWATCH + GAP + 3);
    }

    private static String name(int color) {
        return color == 0 ? text("editor.sprite_studio.color.clear") : text("editor.sprite_studio.color.number", Map.of("number", String.valueOf(color)));
    }

    /** The chosen colour: its name, what can be done with it, and its red, green and blue. */
    private void chosen(float width) {
        int index = session.color(), word = session.colors()[index];
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY(), side = 28;
        // Swapping redraws every pose in the other numbers, which gains a look nothing.
        boolean swaps = shell.look() == null;
        float buttons = (swaps ? 3 : 2) * (side + GAP);
        var list = ImGui.getWindowDrawList();
        boolean mirrored = ui.mirrored();
        float room = width - buttons - 8;
        String name = ui.text().fit(name(index), room, DesktopText.Size.BODY);
        ui.at(list, mirrored ? x + width - ui.width(name) : x, y + 6, room, StudioKit.TEXT, name);
        ImGui.setCursorScreenPos(mirrored ? x : x + width - buttons + GAP, y);
        blend(Icon.COPY, Blend.COPY, side, text("editor.sprite_studio.color.copy"));
        if (swaps) {
            ImGui.sameLine(0, GAP);
            blend(Icon.SWAP, Blend.SWAP, side, text("editor.sprite_studio.color.swap"));
        }
        ImGui.sameLine(0, GAP);
        blend(Icon.RAMP, Blend.RAMP, side, text("editor.sprite_studio.color.ramp"));
        if (blending()) ui.colored(StudioKit.GOLD, switch (blend) {
            case SWAP -> text("editor.sprite_studio.hint.swap");
            case RAMP -> text("editor.sprite_studio.hint.ramp");
            default -> text("editor.sprite_studio.hint.copy");
        });
        // The see-through colour has no levels; its words take the same room, so nothing below moves.
        float top = ImGui.getCursorScreenPosY(), height = 3 * (ui.linePitch() + BAR + 7);
        if (index == 0) ui.dimParagraph(text("editor.sprite_studio.hint.clear_color"));
        else for (int channel = 0; channel < 3; channel++) channel(x, top + channel * (ui.linePitch() + BAR + 7), width, channel, word);
        ImGui.setCursorScreenPos(x, top);
        ImGui.dummy(width, height - 4);
    }

    private void blend(Icon icon, Blend kind, float side, String tip) {
        if (kit.button(kind.name(), icon, side, blend == kind, session.color() != 0, tip)) blend = blend == kind ? Blend.NONE : kind;
    }

    /** One channel as the eight colours it can make, so what is chosen is what will show. */
    private void channel(float x, float y, float width, int channel, int word) {
        int level = SpriteStudioPalettes.level(word, channel);
        String label = channel == 0 ? text("editor.sprite_studio.channel.red") : channel == 1 ? text("editor.sprite_studio.channel.green")
                : text("editor.sprite_studio.channel.blue"), value = String.valueOf(level);
        var list = ImGui.getWindowDrawList();
        boolean mirrored = ui.mirrored();
        ui.at(list, mirrored ? x + width - ui.width(label) : x, y, width - 24, EditorChromeTheme.TEXT_DIM, label);
        ui.at(list, mirrored ? x : x + width - ui.width(value), y, 24, StudioKit.TEXT, value);
        float top = y + ui.linePitch(), cell = width / 8;
        for (int i = 0; i < 8; i++) list.addRectFilled((float) Math.floor(x + i * cell), top, (float) Math.floor(x + (i + 1) * cell), top + BAR,
                EditorChromeTheme.rgba(CreationPalette.rgb(SpriteStudioPalettes.withLevel(word, channel, i)), 1));
        float left = (float) Math.floor(x + level * cell), right = (float) Math.floor(x + (level + 1) * cell);
        list.addRect(left - 1, top - 2, right + 1, top + BAR + 2, StudioKit.TEXT, 2, 0, 2);
        list.addRect(left + 1, top, right - 1, top + BAR, EditorChromeTheme.CANVAS_BG);
        ImGui.setCursorScreenPos(x, top);
        ImGui.invisibleButton("##channel" + channel, width, BAR);
        kit.mark("channel" + channel);
        int next = Math.clamp((int) Math.floor((ImGui.getIO().getMousePosX() - x) / cell), 0, 7);
        if (ImGui.isItemActivated()) {
            sent = level;
            sliding = true;
            over = !session.sharers().isEmpty();
            // Whose colours are meant is asked before anything moves. The answer sets the level pressed on; the next press slides.
            if (over) kit.queue.accept(() -> shell.recolour(() -> set(channel, next)));
        }
        if (ImGui.isItemActive() && !over) {
            if (next != sent) { sent = next; kit.queue.accept(() -> level(channel, next)); }
        }
        if (ImGui.isItemDeactivated()) { sliding = false; kit.queue.accept(session::endChange); }
    }

    /** The whole way of a slider is one step to undo. */
    private void level(int channel, int level) { if (!over) set(channel, level); }

    private void set(int channel, int level) {
        int index = session.color(), word = SpriteStudioPalettes.withLevel(session.colors()[index], channel, level);
        if (index == 0 || word == session.colors()[index]) return;
        session.beginChange();
        session.editColor(index, word, shell.paletteName());
    }

    /** Takes back what a held slider has changed; false when none is held. */
    boolean giveUp() {
        if (!sliding || over) return false;
        session.cancelChange();
        return over = true;
    }

    // ---------------------------------------------------------------- whole palettes

    private void palettes(CreationDefinition creation) {
        if (kit.wide("palettes", Icon.COLORS, text("editor.sprite_studio.choose_palette"), -1, false)) ImGui.openPopup("##palettes");
        float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMaxY(), width = ImGui.getItemRectSizeX();
        chooser(creation, x, y, width);
        boolean own = creation.usesCustomPalette();
        int others = session.paletteUsers() - 1;
        if (!own) ui.dimParagraph(text("editor.sprite_studio.hint.level_palette"));
        else if (others > 0) {
            ui.dimParagraph(text("editor.sprite_studio.hint.shared_palette", Map.of("count", others)));
            if (kit.wide("separate", Icon.DUPLICATE, text("editor.sprite_studio.separate_palette"), -1, false))
                kit.queue.accept(() -> session.separatePalette(shell.paletteName()));
        }
    }

    /** The list stays open while sets are tried on, with the canvas and preview in view beside it. */
    private void chooser(CreationDefinition creation, float x, float y, float width) {
        float room = ImGui.getMainViewport().getSizeY() - y - 40;
        boolean under = room > 300;
        ImGui.setNextWindowPos(under ? x : x - 24, under ? y + 4 : ImGui.getMainViewport().getSizeY() / 2, 0, under ? 0 : 1, under ? 0 : .5f);
        ImGui.setNextWindowSizeConstraints(Math.max(340, width), 0, Math.max(340, width), under ? room : ImGui.getMainViewport().getSizeY() - 80);
        if (!ImGui.beginPopup("##palettes")) return;
        ui.popup();
        kit.toggle("keep", text("editor.sprite_studio.keep_close"), keepClose, () -> keepClose = !keepClose);
        if (creation.usesCustomPalette()) {
            if (kit.wide("rename", Icon.RENAME, text("editor.sprite_studio.rename_palette"), -1, false)) {
                ImGui.closeCurrentPopup();
                kit.queue.accept(shell::renamePalette);
            }
        }
        ImGui.pushStyleVar(imgui.flag.ImGuiStyleVar.ItemSpacing, 4, 4);
        ui.heading(text("editor.sprite_studio.palettes.ready"), EditorChromeTheme.TEXT_DIM);
        for (var preset : SpriteStudioPalettes.Preset.values()) {
            String name = SpriteStudioText.preset(preset);
            row("preset" + preset.ordinal(), name, preset.words(), creation.usesCustomPalette() && Arrays.equals(preset.words(), session.colors()),
                    () -> session.usePalette(new CreationPalette(name, preset.words()), keepClose));
        }
        var own = session.shown().palettes();
        if (!own.isEmpty()) ui.heading(text("editor.sprite_studio.palettes.project"), EditorChromeTheme.TEXT_DIM);
        for (int i = 0; i < own.size(); i++) {
            int palette = CreationDefinition.CUSTOM_PALETTE + i;
            row("own" + i, own.get(i).name(), own.get(i).colors(), creation.palette() == palette, () -> session.usePalette(palette, keepClose));
        }
        ui.heading(text("editor.sprite_studio.palettes.level"), EditorChromeTheme.TEXT_DIM);
        for (int i = 0; i < CreationDefinition.CUSTOM_PALETTE; i++) {
            int palette = i;
            row("line" + i, text("editor.sprite_studio.level_line", Map.of("number", String.valueOf(i + 1))), session.colors(i), creation.palette() == i,
                    () -> session.usePalette(palette, keepClose));
        }
        ImGui.popStyleVar();
        ImGui.endPopup();
    }

    private void row(String id, String name, int[] words, boolean on, Runnable use) {
        float width = ImGui.getContentRegionAvailX(), strip = 150, height = 28;
        if (ImGui.invisibleButton("##" + id, width, height)) kit.queue.accept(use);
        kit.mark(id);
        float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
        var list = ImGui.getWindowDrawList();
        StudioKit.plate(list, x, y, width, height, on, ImGui.isItemHovered());
        boolean mirrored = ui.mirrored();
        String shown = ui.text().fit(name, width - strip - 26, DesktopText.Size.BODY);
        ui.at(list, mirrored ? x + width - 8 - ui.width(shown) : x + 8, y + 6, width, StudioKit.TEXT, shown);
        float left = mirrored ? x + 8 : x + width - strip - 8;
        for (int i = 1; i < words.length; i++) list.addRectFilled(left + (i - 1) * 10, y + 6, left + i * 10, y + height - 6,
                EditorChromeTheme.rgba(CreationPalette.rgb(words[i]), 1));
    }
}
