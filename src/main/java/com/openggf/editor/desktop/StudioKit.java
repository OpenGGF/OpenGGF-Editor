package com.openggf.editor.desktop;

import com.openggf.editor.hud.EditorHudLayout.Rect;
import com.openggf.editor.hud.SpriteStudioCommands.Command;
import com.openggf.editor.hud.SpriteStudioPictures;
import com.openggf.editor.hud.SpriteStudioPictures.Icon;
import com.openggf.editor.hud.SpriteStudioPictures.Strip;
import com.openggf.editor.hud.SpriteStudioScene;
import com.openggf.editor.sprite.SpriteStudioAnimations;
import com.openggf.editor.sprite.SpriteStudioBehaviours;
import com.openggf.editor.sprite.SpriteStudioBehaviours.Choice;
import com.openggf.editor.sprite.SpriteStudioSession;
import com.openggf.editor.sprite.SpriteStudioStarters;
import com.openggf.level.objects.creation.CreationDefinition;
import com.openggf.level.objects.creation.CreationDefinition.Role;
import imgui.ImDrawList;
import imgui.ImGui;
import imgui.flag.ImGuiCol;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** The Sprite Studio's own controls: its pixel icons, thumbnails, preview stages and value rows. */
final class StudioKit implements AutoCloseable {
    static final int GOLD = EditorChromeTheme.SELECTION, ON_GOLD = EditorChromeTheme.rgba(0x1B1503, 1);
    static final int TILE = EditorChromeTheme.CELL_BG, TEXT = EditorChromeTheme.rgba(0xE6E9EF, 1);
    static final int ON = EditorChromeTheme.rgba(0x4C9AFF, .28f), HOT = EditorChromeTheme.rgba(0x313746, 1), RAISED = EditorChromeTheme.rgba(0x232731, 1);
    private static final float ROUND = 5;

    private final EditorChromeHost host;
    private SpriteStudioPictures pictures = new SpriteStudioPictures();
    /** Runs edits at the next editor tick. */
    Consumer<Runnable> queue = Runnable::run;
    long tick;
    /** Where the middle of each control in view was last drawn, for tests that press them; null while nobody asks. */
    java.util.Map<String, float[]> seen;

    /** Notes where the control just added lies. */
    void mark(String id) {
        if (seen == null) return;
        float x = (ImGui.getItemRectMinX() + ImGui.getItemRectMaxX()) / 2, y = (ImGui.getItemRectMinY() + ImGui.getItemRectMaxY()) / 2;
        if (ImGui.isRectVisible(x - 1, y - 1, x + 1, y + 1)) seen.put(id, new float[] {x, y});
    }

    StudioKit(EditorChromeHost host) { this.host = host; }

    Ui ui() { return host.ui(); }
    SpriteStudioPictures pictures() { return pictures; }

    // ---------------------------------------------------------------- pictures

    StudioPainter painter(ImDrawList list, float x, float y, float w, float h, float size) {
        return new StudioPainter(list, pictures, tick, x, y, w, h, size);
    }

    /** A pixel icon {@code size} times its twelve pixels, centred on a point. */
    void icon(ImDrawList list, Icon icon, float centreX, float centreY, float size, float alpha) {
        var painter = painter(list, 0, 0, 1, 1, size);
        float side = SpriteStudioPictures.ICON, x = painter.snap(centreX / painter.unit() - side / 2), y = painter.snap(centreY / painter.unit() - side / 2);
        float u = SpriteStudioPictures.iconU(icon), v = SpriteStudioPictures.iconV(icon), span = SpriteStudioPictures.iconSpan();
        painter.image(pictures.icons(), x, y, side, side, u, v, u + span, v + span, alpha);
    }

    Strip starter(CreationDefinition starter) {
        return pictures.strip("starter-" + starter.id(), starter, SpriteStudioStarters.colors(SpriteStudioStarters.library(), starter));
    }

    /** One frame as large as whole screen pixels allow, centred in a box. */
    void thumbnail(ImDrawList list, Strip strip, int frame, float x, float y, float w, float h, float largest, float alpha) {
        float size = fitted(strip.width(), strip.height(), w, h, largest);
        var painter = painter(list, x, y, w, h, size);
        // A picture too big for the box at one screen pixel each is drawn smaller.
        float shrink = Math.min(1, size / painter.unit());
        var area = painter.area();
        painter.sprite(strip, frame, (area.w() - strip.width() * shrink) / 2, (area.h() - strip.height() * shrink) / 2, shrink, false, alpha);
    }

    /** A sprite in its walk, or what it does at rest, playing. */
    void moving(CreationDefinition sprite, Strip strip, float x, float y, float w, float h) {
        var role = SpriteStudioAnimations.own(sprite, Role.MOVE) != null ? Role.MOVE : Role.IDLE;
        thumbnail(ImGui.getWindowDrawList(), strip, SpriteStudioAnimations.frameAt(sprite.animation(role), tick), x, y, w, h, 3, 1);
    }

    /** Room for the names under tiles this wide: a second line when one of them needs it. */
    float names(java.util.List<String> names, float w) {
        int lines = 1;
        for (String name : names) lines = Math.max(lines, Math.min(2, ui().wrap(name, w - 8).size()));
        return lines * ui().linePitch() + 5;
    }

    /** Draws a sprite and its name into the control just added. */
    void tile(CreationDefinition sprite, Strip strip, String name, float w, float h, float words, boolean chosen) {
        float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
        var list = ImGui.getWindowDrawList();
        plate(list, x, y, w, h, chosen, ImGui.isItemHovered());
        list.addRectFilled(x + 4, y + 4, x + w - 4, y + h - words, TILE, 3);
        moving(sprite, strip, x + 7, y + 7, w - 14, h - words - 10);
        name(list, name, x, y, w, h, words, chosen);
    }

    /** The name in the {@code words} pixels at the bottom of a tile. */
    void name(ImDrawList list, String name, float x, float y, float w, float h, float words, boolean chosen) {
        Ui ui = ui();
        var rows = ui.wrap(name, w - 8);
        int shown = Math.min(rows.size(), (int) (words / ui.linePitch())), color = chosen ? TEXT : EditorChromeTheme.TEXT_DIM;
        float line = y + h - words + (words - shown * ui.linePitch() + 4) / 2;
        for (int i = 0; i < shown; i++) ui.centred(list, x + w / 2, line + i * ui.linePitch(), w - 8, color,
                i == shown - 1 && rows.size() > shown ? rows.get(i) + "…" : rows.get(i));
    }

    /** The open frame with the stroke in progress. */
    void live(ImDrawList list, CreationDefinition creation, float x, float y, float w, float h, float largest) {
        float size = fitted(creation.width(), creation.height(), w, h, largest);
        var painter = painter(list, x, y, w, h, size);
        float shrink = Math.min(1, size / painter.unit()), pw = creation.width() * shrink, ph = creation.height() * shrink;
        var area = painter.area();
        painter.image(pictures.live(), painter.snap((area.w() - pw) / 2), painter.snap((area.h() - ph) / 2), pw, ph,
                0, 0, creation.width() / 128f, creation.height() / 128f, 1);
    }

    private static float fitted(int width, int height, float w, float h, float largest) {
        float density = Math.max(.1f, ImGui.getIO().getDisplayFramebufferScaleX());
        float room = Math.min(largest, Math.min(w / width, h / height)), whole = (float) Math.floor(room * density) / density;
        return whole > 0 ? whole : room;
    }

    void checker(StudioPainter painter, Rect r, float cell) {
        painter.rect(r.x(), r.y(), r.w(), r.h(), SpriteStudioPictures.CHECK_A, 1);
        for (int row = 0; row * cell < r.h(); row++) for (int column = row & 1; column * cell < r.w(); column += 2)
            painter.rect(r.x() + column * cell, r.y() + row * cell, Math.min(cell, r.w() - column * cell), Math.min(cell, r.h() - row * cell),
                    SpriteStudioPictures.CHECK_B, 1);
    }

    /** How large sprite pixels are on a stage this wide. */
    private static float stageSize(float width) { return Math.clamp(Math.round(width / 100), 1, 4); }

    /** A stage where the sprite stands on level-like ground. */
    void show(float x, float y, float w, float h, CreationDefinition creation, Strip strip, int frame, boolean live) {
        var painter = painter(ImGui.getWindowDrawList(), x, y, w, h, stageSize(w));
        SpriteStudioScene.show(painter, painter.area(), creation, strip, frame, live);
    }

    /** A stage where the sprite does what its behaviour does. */
    void act(float x, float y, float w, float h, CreationDefinition creation, Strip strip, Choice choice, boolean still) {
        var painter = painter(ImGui.getWindowDrawList(), x, y, w, h, stageSize(w));
        SpriteStudioScene.act(painter, painter.area(), creation, strip, choice, tick, still);
    }

    /** The same for a sprite of the project, which throws or sends out what it really does. */
    void act(float x, float y, float w, float h, SpriteStudioSession session, CreationDefinition creation, Strip strip) {
        var painter = painter(ImGui.getWindowDrawList(), x, y, w, h, stageSize(w));
        SpriteStudioScene.act(painter, painter.area(), creation, strip, SpriteStudioBehaviours.of(creation.behaviour()), tick, false,
                SpriteStudioScene.sent(painter, session, creation));
    }

    /** The gold corner on a picture that is no longer the game's own. */
    static void corner(ImDrawList list, float right, float top) { list.addTriangleFilled(right - 14, top, right, top, right, top + 14, Ui.faded(GOLD)); }

    // ---------------------------------------------------------------- controls

    /** A page over the whole work area; close it with {@link ImGui#end()}. */
    boolean page(String id, float x, float y, float width, float height) {
        ImGui.setNextWindowPos(x, y);
        ImGui.setNextWindowSize(width, Math.max(1, height));
        ImGui.pushStyleVar(imgui.flag.ImGuiStyleVar.WindowPadding, 16, 14);
        ImGui.pushStyleColor(ImGuiCol.WindowBg, EditorChromeTheme.CANVAS_BG);
        boolean open = ImGui.begin(id, SpriteStudioShell.FIXED_WINDOW);
        ImGui.popStyleColor();
        ImGui.popStyleVar();
        return open;
    }

    static String withKey(String label, String key) { return key.isEmpty() ? label : label + "  (" + key + ")"; }

    /** A square button that runs a studio command and names it on hover. */
    void command(Command command, Icon icon, float side) {
        if (button(command.id(), icon == null ? command.icon() : icon, side, command.on().getAsBoolean(), command.enabled().getAsBoolean(),
                withKey(command.label(), command.key()))) queue.accept(command.run());
    }

    boolean button(String id, Icon icon, float side, boolean on, boolean enabled, String tip) {
        ImGui.beginDisabled(!enabled);
        boolean pressed = ImGui.invisibleButton("##" + id, side, side);
        ImGui.endDisabled();
        mark(id);
        float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
        var list = ImGui.getWindowDrawList();
        plate(list, x, y, side, side, on, enabled && ImGui.isItemHovered());
        icon(list, icon, x + side / 2, y + side / 2, side >= 28 ? 2 : 1, enabled ? 1 : .3f);
        ui().tooltip(tip);
        return pressed && enabled;
    }

    static void plate(ImDrawList list, float x, float y, float w, float h, boolean on, boolean hot) {
        list.addRectFilled(x, y, x + w, y + h, Ui.faded(hot && !on ? HOT : RAISED), ROUND);
        if (!on) return;
        list.addRectFilled(x, y, x + w, y + h, Ui.faded(ON), ROUND);
        list.addRect(x, y, x + w, y + h, Ui.faded(EditorChromeTheme.ACCENT), ROUND);
    }

    static final float WIDE = 32;

    float wideWidth(Icon icon, String label) { return ui().width(label) + (icon == null ? 28 : 28 + 32); }

    /** A wide button for a studio command. */
    void wide(Command command, float width) {
        ImGui.beginDisabled(!command.enabled().getAsBoolean());
        if (wide(command.id(), command.icon(), command.label(), width, false)) queue.accept(command.run());
        ImGui.endDisabled();
        if (!command.key().isEmpty()) ui().tooltip(withKey(command.label(), command.key()));
    }

    /** A button with an icon and words; the page's main action is gold. Its words wrap when it is narrow. */
    boolean wide(String id, Icon icon, String label, float width, boolean gold) {
        Ui ui = ui();
        if (width < 0) width = ImGui.getContentRegionAvailX();
        float lead = icon == null ? 0 : 32, room = width - 20 - lead;
        var rows = ui.wrap(label, room);
        float height = Math.max(WIDE, rows.size() * ui.linePitch() + 13), widest = 0;
        for (String row : rows) widest = Math.max(widest, ui.width(row));
        boolean pressed = ImGui.invisibleButton("##" + id, width, height);
        mark(id);
        float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
        boolean hot = ImGui.isItemHovered();
        var list = ImGui.getWindowDrawList();
        if (gold) list.addRectFilled(x, y, x + width, y + height, Ui.faded(hot ? EditorChromeTheme.rgba(0xFFE08A, 1) : GOLD), ROUND);
        else plate(list, x, y, width, height, false, hot);
        float start = x + (width - lead - widest) / 2;
        boolean mirrored = ui.mirrored();
        if (icon != null) {
            float iconX = mirrored ? start + widest + lead - 12 : start + 12;
            // The icons are drawn for dark panels, so on gold they sit on a dark chip.
            if (gold) list.addRectFilled(iconX - 14, y + height / 2 - 14, iconX + 14, y + height / 2 + 14, Ui.faded(EditorChromeTheme.CANVAS_BG), 4);
            icon(list, icon, iconX, y + height / 2, 2, 1);
        }
        float textX = mirrored ? start : start + lead, line = y + (height - rows.size() * ui.linePitch() + 4) / 2;
        for (String row : rows) {
            ui.at(list, textX + (widest - ui.width(row)) / 2, line, room + 1, Ui.faded(gold ? ON_GOLD : TEXT), row);
            line += ui.linePitch();
        }
        return pressed;
    }

    /** A name with a value between two arrows; the value goes under a long name. */
    void stepper(String id, String label, String value, float fill, IntConsumer step) {
        Ui ui = ui();
        float width = ImGui.getContentRegionAvailX(), pitch = ui.linePitch(), button = 24;
        float box = Math.min(width - 8, Math.max(116, ui.width(value) + 2 * button + 16));
        boolean stacked = !label.isEmpty() && ui.width(label) > width - box - 18;
        if (stacked || label.isEmpty()) box = width - 8;
        float words = !stacked ? 0 : ui.wrap(label, width - 16).size() * pitch;
        float height = words + (stacked ? 38 : 34), x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
        var list = ImGui.getWindowDrawList();
        plate(list, x, y, width, height, false, false);
        boolean mirrored = ui.mirrored();
        if (stacked) ui.lines(list, x + 8, y + 6, width - 16, ImGui.getColorU32(ImGuiCol.Text), label);
        else ui.lines(list, mirrored ? x + box + 10 : x + 8, y + (height - 15) / 2, width - box - 18, ImGui.getColorU32(ImGuiCol.Text), label);
        float left = stacked || mirrored ? x + 4 : x + width - box - 4, top = y + height - 30;
        ImGui.pushID(id);
        ImGui.pushButtonRepeat(true);
        ImGui.setCursorScreenPos(left, top);
        if (arrow("less", EditorIcons.CHEVRON_LEFT, button)) queue.accept(() -> step.accept(-1));
        mark(id + ".less");
        ImGui.setCursorScreenPos(left + box - button, top);
        if (arrow("more", EditorIcons.CHEVRON_RIGHT, button)) queue.accept(() -> step.accept(1));
        mark(id + ".more");
        ImGui.popButtonRepeat();
        ImGui.popID();
        float middle = left + box / 2, room = box - 2 * button - 4;
        ui.centred(list, middle, top + (fill >= 0 ? 3 : 5), room, Ui.faded(GOLD), value);
        if (fill >= 0) {
            float bar = Math.min(80, room);
            list.addRectFilled(middle - bar / 2, top + 21, middle + bar / 2, top + 24, Ui.faded(EditorChromeTheme.GRID_LINE), 2);
            list.addRectFilled(middle - bar / 2, top + 21, middle - bar / 2 + bar * fill, top + 24, Ui.faded(EditorChromeTheme.ACCENT), 2);
        }
        ImGui.setCursorScreenPos(x, y);
        ImGui.dummy(width, height);
    }

    private boolean arrow(String id, String glyph, float side) {
        ImGui.pushStyleVar(imgui.flag.ImGuiStyleVar.FramePadding, 0, 0);
        boolean pressed = ImGui.button(glyph + "##" + id, side, side + 2);
        ImGui.popStyleVar();
        return pressed;
    }

    /** A name with a switch at the end of its row. */
    void toggle(String id, String label, boolean on, Runnable flip) {
        Ui ui = ui();
        float width = ImGui.getContentRegionAvailX(), room = width - 62;
        float height = Math.max(34, ui.wrap(label, room).size() * ui.linePitch() + 15);
        if (ImGui.invisibleButton("##" + id, width, height)) queue.accept(flip);
        mark(id);
        float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY(), middle = y + height / 2;
        var list = ImGui.getWindowDrawList();
        plate(list, x, y, width, height, false, ImGui.isItemHovered());
        boolean mirrored = ui.mirrored();
        ui.lines(list, mirrored ? x + 54 : x + 8, y + (height - ui.wrap(label, room).size() * ui.linePitch() + 4) / 2, room, ImGui.getColorU32(ImGuiCol.Text), label);
        float at = mirrored ? x + 8 : x + width - 46;
        list.addRectFilled(at, middle - 9, at + 38, middle + 9, Ui.faded(on ? EditorChromeTheme.SAVED : EditorChromeTheme.GRID_LINE), 9);
        list.addCircleFilled(on ? at + 29 : at + 9, middle, 6.5f, Ui.faded(on ? TEXT : EditorChromeTheme.TEXT_DIM));
    }

    /** One of several answers, with a dot in the one that counts. */
    void choice(String id, String label, boolean on, Runnable choose) {
        Ui ui = ui();
        float width = ImGui.getContentRegionAvailX(), room = width - 42, words = ui.wrap(label, room).size() * ui.linePitch(), height = Math.max(32, words + 14);
        if (ImGui.invisibleButton("##" + id, width, height)) queue.accept(choose);
        mark(id);
        float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY(), middle = y + height / 2;
        var list = ImGui.getWindowDrawList();
        plate(list, x, y, width, height, on, ImGui.isItemHovered());
        boolean mirrored = ui.mirrored();
        float dot = mirrored ? x + width - 17 : x + 17;
        list.addCircle(dot, middle, 7, Ui.faded(on ? TEXT : EditorChromeTheme.TEXT_DIM), 0, 1.5f);
        if (on) list.addCircleFilled(dot, middle, 4, Ui.faded(TEXT));
        ui.lines(list, mirrored ? x + 8 : x + 34, y + (height - words + 4) / 2, room, Ui.faded(on ? TEXT : EditorChromeTheme.TEXT_DIM), label);
    }

    /** A key and what it does, for the status bar and the cheat sheet. Returns the width used. */
    float hint(ImDrawList list, float x, float y, String key, String words) {
        Ui ui = ui();
        boolean mirrored = ui.mirrored();
        float cap = keycap(list, mirrored ? x + ui.width(words) + 6 : x, y, key);
        ui.at(list, mirrored ? x : x + cap + 6, y, 1000, Ui.faded(EditorChromeTheme.TEXT_DIM), words);
        return hintWidth(key, words);
    }

    float hintWidth(String key, String words) { return ui().width(key) + 12 + 6 + ui().width(words); }

    float keycap(ImDrawList list, float x, float y, String key) {
        float width = ui().width(key) + 12;
        list.addRectFilled(x, y - 3, x + width, y + 19, Ui.faded(EditorChromeTheme.rgba(0x2B3242, 1)), 4);
        ui().at(list, x + 6, y, width, Ui.faded(TEXT), key);
        return width;
    }

    @Override public void close() { pictures.close(); pictures = new SpriteStudioPictures(); }
}
