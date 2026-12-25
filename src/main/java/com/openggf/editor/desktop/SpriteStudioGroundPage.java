package com.openggf.editor.desktop;

import com.openggf.editor.ground.GroundSession;
import com.openggf.editor.ground.GroundSession.Mode;
import com.openggf.editor.ground.GroundSession.Reach;
import com.openggf.editor.ground.GroundSession.Shaper;
import com.openggf.editor.ground.GroundShape;
import com.openggf.editor.hud.SpriteStudioGroundView;
import com.openggf.editor.hud.SpriteStudioPictures.Icon;
import com.openggf.editor.hud.SpriteStudioView;
import com.openggf.editor.sprite.SpriteStudioSession.Tool;
import com.openggf.editor.sprite.SpriteStudioText;
import imgui.ImGui;
import imgui.flag.ImGuiChildFlags;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiStyleVar;

import java.util.Map;

import static com.openggf.i18n.UiMessages.text;

/** Painting the ground: the level itself over the whole work area, once as a picture and once as a solid shape. */
final class SpriteStudioGroundPage {
    /** How much of the level is open at once; a big window shows it at one screen pixel each. */
    static final int WIDE = 1280, HIGH = 720;
    private static final int LINES = 4, COLORS = 16;
    private static final float SIDE = 316, PIECES = 122;
    private static final String[] PICTURE = {"tool.pencil", "tool.eraser", "tool.fill", "tool.line", "tool.rectangle", "tool.ellipse", "tool.pick", "tool.select",
            "", "", "option.filled", "ground.guide", "view.grid", "view.fit"};
    private static final String[] SHAPE = {"ground.line", "ground.follow", "ground.remove", "", "", "ground.across", "ground.down", "", "", "ground.ball", "view.grid", "view.fit"};

    private final StudioKit kit;
    private final SpriteStudioShell shell;
    private final SpriteStudioGroundView canvas;
    private Ui ui;
    private GroundSession ground;

    SpriteStudioGroundPage(StudioKit kit, SpriteStudioShell shell, SpriteStudioView view) {
        this.kit = kit;
        this.shell = shell;
        canvas = new SpriteStudioGroundView(view);
    }

    void restart() { canvas.restart(); }
    void update() { canvas.update(shell.ground()); }
    void scrolled(int dx, int dy) { canvas.scrolled(shell.ground(), dx, dy); }

    void draw(float x, float y, float width, float height) {
        ui = kit.ui();
        ground = shell.ground();
        ImGui.setNextWindowPos(x, y);
        ImGui.setNextWindowSize(width, Math.max(1, height));
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0, 0);
        boolean open = ImGui.begin("##ground", SpriteStudioShell.FIXED_WINDOW);
        ImGui.popStyleVar();
        if (open) {
            boolean shape = ground.mode() == Mode.SHAPE;
            float side = Math.min(SIDE, width * .4f), dock = shape ? Math.min(PIECES, height / 3) : 0;
            float left = shell.rail(shape ? SHAPE : PICTURE, !shape, height) + 1, across = width - left - side - 1;
            ImGui.setCursorPos(left, 0);
            shell.picture(across, height - dock);
            if (shape) {
                ImGui.setCursorPos(left, height - dock + 1);
                pieces(across, dock - 1);
            }
            ImGui.setCursorPos(width - side, 0);
            ImGui.pushStyleColor(ImGuiCol.ChildBg, EditorChromeTheme.PANEL_BG);
            ImGui.pushStyleVar(ImGuiStyleVar.ChildRounding, 0);
            ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 12, 12);
            boolean panel = ImGui.beginChild("##groundSide", side, height, ImGuiChildFlags.AlwaysUseWindowPadding, 0);
            ImGui.popStyleVar(2);
            ImGui.popStyleColor();
            if (panel) {
                ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, 6, 6);
                if (shape) shape(); else colors();
                ImGui.separator();
                reach(shape);
                ImGui.popStyleVar();
            }
            ImGui.endChild();
        }
        ImGui.end();
    }

    /** The level in the box that has just been set up, with what the tool in hand would do. */
    void canvas(StudioPainter painter, boolean pointed, int x, int y, boolean cursor) {
        ground = shell.ground();
        if (pointed) canvas.point(ground, x, y);
        canvas.draw(painter, ground, pointed, x, y, cursor);
    }

    /** Digits choose a ready piece in the shape view and a colour of the row in hand in the picture. */
    void digit(int digit) {
        var session = shell.ground();
        if (session.mode() == Mode.PICTURE) pick(session, digit == 0 ? 0 : session.color() / COLORS * COLORS + digit);
        else if (digit >= 1 && digit <= GroundShape.values().length) session.piece(GroundShape.values()[digit - 1]);
    }

    /** What the left button does now, for the status bar. */
    String doing() {
        var session = shell.ground();
        if (session.mode() == Mode.PICTURE) return SpriteStudioText.tool(session.tool());
        return switch (session.shaper()) {
            case LINE -> text("editor.sprite_studio.ground.line");
            case PICTURE -> text("editor.sprite_studio.ground.follow");
            case REMOVE -> text("editor.sprite_studio.ground.remove");
            case PIECE -> SpriteStudioText.piece(session.piece());
        };
    }

    // ---------------------------------------------------------------- ready pieces

    private void pieces(float width, float height) {
        ImGui.pushStyleColor(ImGuiCol.ChildBg, EditorChromeTheme.PANEL_BG);
        ImGui.pushStyleVar(ImGuiStyleVar.ChildRounding, 0);
        if (ImGui.beginChild("##pieces", width, height, false)) {
            var all = GroundShape.values();
            float gap = 8, top = 26, w = Math.min(190, (float) Math.floor((width - gap) / all.length) - gap), h = height - top - gap;
            ImGui.setCursorPos(gap + 2, 6);
            ui.heading(text("editor.sprite_studio.ground.pieces"), EditorChromeTheme.TEXT_DIM);
            for (var piece : all) {
                ImGui.setCursorPos(gap + piece.ordinal() * (w + gap), top);
                if (ImGui.invisibleButton("##" + piece, w, h)) kit.queue.accept(() -> shell.ground().piece(piece));
                kit.mark("piece-" + piece);
                boolean chosen = ground.shaper() == Shaper.PIECE && ground.piece() == piece, hot = ImGui.isItemHovered();
                float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY(), words = ui.linePitch() + 5;
                var list = ImGui.getWindowDrawList();
                StudioKit.plate(list, x, y, w, h, chosen, hot);
                var painter = kit.painter(list, x + 5, y + 5, w - 10, h - words - 6, 1);
                SpriteStudioGroundView.sketch(painter, ground, piece, painter.area(), 1);
                String label = SpriteStudioText.piece(piece);
                ui.centred(list, x + w / 2, y + h - words + 1, w - 6, chosen || hot ? StudioKit.TEXT : EditorChromeTheme.TEXT_DIM, label);
                ui.tooltip(StudioKit.withKey(label, String.valueOf(piece.ordinal() + 1)));
            }
        }
        ImGui.endChild();
        ImGui.popStyleVar();
        ImGui.popStyleColor();
    }

    // ---------------------------------------------------------------- side panel

    /** The level's own colours, row by row; the gold mark shows which row the tile under the pointer is drawn with. */
    private void colors() {
        float width = ImGui.getContentRegionAvailX(), gap = 3, x = ImGui.getCursorScreenPosX() + 6, y = ImGui.getCursorScreenPosY();
        float w = (width - 6 - 7 * gap) / 8, h = 24;
        var list = ImGui.getWindowDrawList();
        boolean clear = false;
        for (int row = 0; row < LINES; row++) {
            boolean any = false;
            for (int i = 1; i < COLORS; i++) any |= ground.usable(row * COLORS + i);
            if (!any) continue;
            for (int i = 0; i < COLORS; i++) {
                int value = i == 0 ? 0 : row * COLORS + i;
                if (i == 0 ? clear : !ground.usable(value)) continue;
                clear |= i == 0;
                float left = x + i % 8 * (w + gap), top = y + i / 8 * (h + gap);
                ImGui.setCursorScreenPos(left, top);
                if (ImGui.invisibleButton("##paint" + value, w, h)) kit.queue.accept(() -> pick(shell.ground(), value));
                kit.mark("paint" + value);
                if (i == 0) {
                    var painter = kit.painter(list, left, top, w, h, 2);
                    kit.checker(painter, painter.area(), 4);
                    list.addLine(left + 5, top + h - 5, left + w - 5, top + 5, EditorChromeTheme.rgba(0xE4574F, 1), 2);
                } else list.addRectFilled(left, top, left + w, top + h, EditorChromeTheme.rgba(ground.rgb(value), 1), 3);
                if (value == ground.color()) {
                    list.addRect(left - 2, top - 2, left + w + 2, top + h + 2, StudioKit.TEXT, 4, 0, 2);
                    list.addRect(left, top, left + w, top + h, EditorChromeTheme.CANVAS_BG, 3);
                } else if (ImGui.isItemHovered()) list.addRect(left - 1, top - 1, left + w + 1, top + h + 1, EditorChromeTheme.TEXT_DIM, 4);
                ui.tooltip(StudioKit.withKey(i == 0 ? text("editor.sprite_studio.color.clear") : text("editor.sprite_studio.color.number", Map.of("number", String.valueOf(i))),
                        i < 10 && value / COLORS == ground.color() / COLORS ? String.valueOf(i) : ""));
            }
            if (row == canvas.line()) list.addRectFilled(x - 6, y, x - 3, y + 2 * h + gap, StudioKit.GOLD, 1);
            y += 2 * (h + gap) + 5;
        }
        // The line keeps its place, so nothing below jumps while the pointer moves.
        String own = text("editor.sprite_studio.ground.own_colors");
        if (canvas.line() >= 0 && ground.color() != 0 && ground.color() / COLORS != canvas.line()) ui.lines(list, x - 6, y, width, StudioKit.GOLD, own);
        ImGui.setCursorScreenPos(x - 6, y);
        ImGui.dummy(width, ui.wrap(own, width).size() * ui.linePitch());
        shell.commandRow("edit.cut", "edit.copy", "edit.paste", "edit.clear", "edit.deselect");
    }

    private static void pick(GroundSession session, int value) {
        session.color(value);
        // Choosing a colour means to use it.
        if (value != 0 && (session.tool() == Tool.ERASER || session.tool() == Tool.PICK)) session.tool(Tool.PENCIL);
    }

    private void shape() {
        ui.dimParagraph(text("editor.sprite_studio.ground.blue"));
        ImGui.dummy(0, 2);
        if (ground.chosen()) {
            int angle = ground.chosenAngle(), degrees = angle == 0xFF ? 0 : Math.round(Math.abs((byte) angle) * 360 / 256f);
            kit.stepper("slope", text("editor.sprite_studio.ground.slope"), degrees + "°", -1, by -> shell.ground().turnAngle(by));
            if (ground.ownAngle() && kit.wide("slope-auto", Icon.ONCE, text("editor.sprite_studio.ground.automatic"), -1, false)) kit.queue.accept(() -> shell.ground().turnAngle(0));
        }
        kit.toggle("passable", text("editor.sprite_studio.ground.passable"), ground.passable(), shell.commands().find("ground.passable").run());
        if (ground.reach() == Reach.HERE) kit.toggle("draws", text("editor.sprite_studio.ground.draws"), ground.drawsToo(), shell.commands().find("ground.draws").run());
        if (!ground.twoTracks()) return;
        kit.stepper("track", text("editor.sprite_studio.ground.track"), switch (ground.tracks()) {
            case 1 -> text("editor.sprite_studio.ground.track.first");
            case 2 -> text("editor.sprite_studio.ground.track.second");
            default -> text("editor.sprite_studio.ground.track.both");
        }, -1, by -> {
            int next = Math.floorMod(shell.ground().tracks() % 3 + by, 3);
            shell.ground().tracks(next == 0 ? 3 : next);
        });
        if (ground.tracks() != 3) ui.dimParagraph(text("editor.sprite_studio.ground.track.hint"));
    }

    /** What painting does to a tile that the game redraws in play. */
    private static String moving(Reach reach) {
        return reach == Reach.HERE ? text("editor.sprite_studio.ground.moving.here") : text("editor.sprite_studio.ground.moving.everywhere");
    }

    /** How far an edit reaches, with how many places that is, and how much more can be painted. */
    private void reach(boolean shape) {
        int places = ground.places(canvas.thing());
        float width = ImGui.getContentRegionAvailX(), x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY() + 4;
        boolean moves = !shape && canvas.moves() && ground.anyMoves();
        ui.lines(ImGui.getWindowDrawList(), x, y, width, moves ? EditorChromeTheme.rgba(SpriteStudioGroundView.MOVES, 1) : StudioKit.TEXT, moves ? moving(ground.reach())
                : places == 0 ? text("editor.sprite_studio.ground.nothing")
                : shape ? text("editor.sprite_studio.ground.piece_places", Map.of("count", places)) : text("editor.sprite_studio.ground.tile_places", Map.of("count", places)));
        // Whatever is pointed at, the panel below stays where it is.
        int rows = shape || !ground.anyMoves() ? 1 : Math.max(ui.wrap(moving(Reach.HERE), width).size(), ui.wrap(moving(Reach.EVERYWHERE), width).size());
        ImGui.dummy(width, rows * ui.linePitch() + 4);
        kit.choice("here", text("editor.sprite_studio.ground.here"), ground.reach() == Reach.HERE, () -> shell.ground().reach(Reach.HERE));
        kit.choice("everywhere", text("editor.sprite_studio.ground.everywhere"), ground.reach() == Reach.EVERYWHERE, () -> shell.ground().reach(Reach.EVERYWHERE));
        ui.tooltip(StudioKit.withKey(text("editor.sprite_studio.ground.change_all"), shell.commands().find("ground.everywhere").key()));
        ImGui.dummy(0, 4);
        ui.dimParagraph(text("editor.sprite_studio.ground.room"));
        float room = ground.room(), left = ImGui.getCursorScreenPosX(), top = ImGui.getCursorScreenPosY();
        var list = ImGui.getWindowDrawList();
        list.addRectFilled(left, top, left + width, top + 8, EditorChromeTheme.GRID_LINE, 4);
        if (room > 0) list.addRectFilled(left, top, left + Math.max(8, width * room), top + 8, room > .15f ? EditorChromeTheme.SAVED : EditorChromeTheme.WARNING, 4);
        ImGui.dummy(width, 8);
    }
}
