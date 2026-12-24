package com.openggf.editor.desktop;

import com.openggf.control.InputHandler;
import com.openggf.control.MenuInput;
import com.openggf.editor.hud.SpriteStudioCommands;
import com.openggf.editor.hud.SpriteStudioCommands.Command;
import com.openggf.editor.hud.SpriteStudioCommands.Group;
import com.openggf.editor.hud.SpriteStudioCommands.Tab;
import com.openggf.editor.hud.SpriteStudioPictures.Icon;
import com.openggf.editor.hud.SpriteStudioPictures.Strip;
import com.openggf.editor.hud.SpriteStudioView;
import com.openggf.editor.sprite.SpriteStudioAnimations;
import com.openggf.editor.sprite.SpriteStudioBehaviours;
import com.openggf.editor.sprite.SpriteStudioSession;
import com.openggf.editor.sprite.SpriteStudioSession.Tool;
import com.openggf.editor.sprite.SpriteStudioText;
import com.openggf.editor.sprite.SpriteStudioWorkspace;
import com.openggf.i18n.UiMessages;
import com.openggf.level.objects.creation.CreationDefinition;
import com.openggf.level.objects.creation.CreationDefinition.Role;
import imgui.ImGui;
import imgui.flag.ImGuiButtonFlags;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiDir;
import imgui.flag.ImGuiKey;
import imgui.flag.ImGuiMouseCursor;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImInt;

import java.util.Map;
import java.util.function.Consumer;

import static com.openggf.i18n.UiMessages.text;
import static org.lwjgl.glfw.GLFW.*;

/**
 * The Sprite Studio in the editor window: gallery, tools, canvas, colours and timeline side by side.
 * Every edit is the engine's own {@link SpriteStudioSession}; this class turns the mouse and keys
 * into its calls, which run at the next editor tick.
 */
final class SpriteStudioShell implements SpriteStudioCommands.Front, AutoCloseable {
    private enum Held { NONE, STROKE, PAN }

    private static final String GALLERY = "spriteGallery", CANVAS = "spriteCanvas", SIDE = "spriteSide", TIMELINE = "spriteTimeline";
    static final int FIXED_WINDOW = ImGuiWindowFlags.NoDecoration | ImGuiWindowFlags.NoMove | ImGuiWindowFlags.NoDocking
            | ImGuiWindowFlags.NoSavedSettings | ImGuiWindowFlags.NoBringToFrontOnFocus | ImGuiWindowFlags.NoNavFocus;
    private static final float TOOLBAR = 48, STATUS = 28;
    private static final int TOAST = 170;
    private static final String[] TOOLS = {"tool.pencil", "tool.eraser", "tool.fill", "tool.replace", "tool.line", "tool.pick",
            "tool.rectangle", "tool.ellipse", "tool.select", "tool.move", "tool.hitbox", "option.filled", "", "",
            "option.mirror_h", "option.mirror_v", "view.grid", "view.fit"};

    private final EditorChromeHost host;
    final StudioKit kit;
    private final SpriteStudioCommands commands = new SpriteStudioCommands(this);
    private final SpriteStudioView view = new SpriteStudioView();
    private final SpriteStudioColours colours;
    private final SpriteStudioTimeline timeline;
    private final SpriteStudioSheets sheets;
    private Ui ui;
    private SpriteStudioWorkspace workspace;
    private int visit = -1;
    private boolean layoutBuilt;

    private Tab tab = Tab.DRAW;
    /** Whether the page where new sprites start covers the work area. */
    private boolean starting;
    private boolean showGallery = true;
    private boolean playing = true;
    long playTick;
    private String toast = "";
    private long toastUntil;

    private Held held = Held.NONE;
    private int heldButton, cellX, cellY;
    private boolean heldShift;
    private float panX, panY, pointerX, pointerY;
    /** The arrow keys move a cursor over the picture until the mouse moves again. */
    private boolean keyCursor;
    private int heldKey;
    private boolean overCanvas;

    SpriteStudioShell(EditorChromeHost host) {
        this.host = host;
        kit = new StudioKit(host);
        colours = new SpriteStudioColours(kit, this);
        timeline = new SpriteStudioTimeline(kit, this);
        sheets = new SpriteStudioSheets(kit, this);
    }

    // ---------------------------------------------------------------- drawing

    void draw(SpriteStudioWorkspace open, Consumer<Runnable> queue) {
        workspace = open;
        kit.queue = queue;
        ui = host.ui();
        if (visit != open.visits()) enter();
        var session = session();
        if (session != null) {
            kit.pictures().retainSprites(session);
            if (session.creation() != null) kit.pictures().refresh(session);
        }
        ImGui.pushFont(host.bodyFont(), EditorChromeHost.BODY_SIZE);
        try {
            var viewport = ImGui.getMainViewport();
            float x = viewport.getPosX(), y = viewport.getPosY(), width = viewport.getSizeX(), height = viewport.getSizeY();
            ImGui.getBackgroundDrawList().addRectFilled(x, y, x + width, y + height, EditorChromeTheme.CANVAS_BG);
            boolean work = session != null && session.creation() != null && !starting;
            float menu = menu(work);
            toolbar(x, y + menu, width, work);
            float top = y + menu + TOOLBAR, room = height - menu - TOOLBAR - STATUS;
            status(x, y + height - STATUS, width, work);
            if (session == null) sheets.offer(x, top, width, room);
            else if (!work) sheets.fresh(x, top, width, room);
            else {
                dockspace(x, top, width, room);
                if (showGallery) galleryPanel();
                if (tab == Tab.BEHAVIOUR) {
                    ImGui.setNextWindowSizeConstraints(0, 0, 10000, 10000);
                    if (beginCentre()) sheets.behaviours();
                    ImGui.end();
                    if (ui.beginPanel(text("editor.sprite_studio.tab.behaviour"), SIDE)) sheets.settings();
                    ImGui.end();
                } else {
                    canvas();
                    if (ui.beginPanel(text("editor.sprite_studio.tab.colors"), SIDE)) colours.draw();
                    ImGui.end();
                    if (ui.beginPanel(text("editor.sprite_studio.tab.animate"), TIMELINE)) timeline.draw();
                    ImGui.end();
                }
            }
            // Over the picture, so it never covers the frames a press has just changed.
            if (work && tab == Tab.DRAW) toast(canvasX, canvasY + canvasHeight, canvasWidth);
            else toast(x, y + height - STATUS, width);
            sheets.sheet();
            kit.dismiss = false;
        } finally { ImGui.popFont(); }
    }

    private void enter() {
        visit = workspace.visits();
        tab = Tab.DRAW;
        starting = false;
        held = Held.NONE;
        heldKey = 0;
        toast = "";
        colours.blendOff();
        sheets.close();
    }

    private void dockspace(float x, float y, float width, float height) {
        ImGui.setNextWindowPos(x, y);
        ImGui.setNextWindowSize(width, Math.max(1, height));
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0, 0);
        ImGui.begin("##spriteDockHost", FIXED_WINDOW | ImGuiWindowFlags.NoBackground);
        ImGui.popStyleVar();
        int dock = ImGui.getID("SpriteDock");
        if (!layoutBuilt) {
            imgui.internal.ImGui.dockBuilderRemoveNode(dock);
            imgui.internal.ImGui.dockBuilderAddNode(dock, imgui.internal.flag.ImGuiDockNodeFlags.DockSpace);
            imgui.internal.ImGui.dockBuilderSetNodeSize(dock, width, Math.max(1, height));
            ImInt right = new ImInt(), rest = new ImInt(), bottom = new ImInt(), top = new ImInt(), left = new ImInt(), centre = new ImInt();
            imgui.internal.ImGui.dockBuilderSplitNode(dock, ImGuiDir.Right, Math.min(.4f, 336 / width), right, rest);
            imgui.internal.ImGui.dockBuilderSplitNode(rest.get(), ImGuiDir.Down, Math.min(.5f, 258 / Math.max(1, height)), bottom, top);
            imgui.internal.ImGui.dockBuilderSplitNode(top.get(), ImGuiDir.Left, Math.min(.35f, 232 / Math.max(1, width - 336)), left, centre);
            imgui.internal.ImGui.dockBuilderDockWindow("###" + SIDE, right.get());
            imgui.internal.ImGui.dockBuilderDockWindow("###" + TIMELINE, bottom.get());
            imgui.internal.ImGui.dockBuilderDockWindow("###" + GALLERY, left.get());
            imgui.internal.ImGui.dockBuilderDockWindow("###" + CANVAS, centre.get());
            imgui.internal.ImGui.dockBuilderGetNode(centre.get()).addLocalFlags(imgui.internal.flag.ImGuiDockNodeFlags.NoTabBar);
            imgui.internal.ImGui.dockBuilderFinish(dock);
            layoutBuilt = true;
        }
        ImGui.dockSpace(dock);
        ImGui.end();
    }

    // ---------------------------------------------------------------- menus, toolbar and status

    private float menu(boolean work) {
        float height = 0;
        if (!ImGui.beginMainMenuBar()) return height;
        height = ImGui.getWindowHeight();
        if (work) for (Group group : new Group[] {Group.SPRITE, Group.PICTURE, Group.FRAMES, Group.TOOLS, Group.VIEW}) {
            if (!ui.beginMenu(SpriteStudioCommands.name(group))) { kit.mark("menu-" + group); continue; }
            kit.popup();
            for (Command command : commands.all()) if (command.group() == group && offered(command)) item(command);
            if (group == Group.SPRITE) {
                for (var picture : workspace.pictureCommands()) if (ui.menuItem(picture.label(), "")) kit.queue.accept(picture.run());
                ImGui.separator();
                if (ui.menuItem(text("editor.sprite_studio.leave"), "")) kit.queue.accept(this::leave);
            } else if (group == Group.VIEW) {
                ImGui.separator();
                if (ui.menuItem(text("editor.desktop.reset_layout"), "")) { layoutBuilt = false; showGallery = true; }
            }
            ImGui.endMenu();
        } else if (ui.beginMenu(SpriteStudioCommands.name(Group.SPRITE))) {
            kit.popup();
            if (ui.menuItem(text("editor.sprite_studio.leave"), "")) kit.queue.accept(this::leave);
            ImGui.endMenu();
        }
        ImGui.endMainMenuBar();
        return height;
    }

    /** Colours and animation are always in view here, so they need no page of their own. */
    static boolean offered(Command command) { return !command.id().equals("tab.animate") && !command.id().equals("tab.colors"); }

    private void item(Command command) {
        if (ui.menuItem("", command.label(), command.key(), command.on().getAsBoolean(), command.enabled().getAsBoolean()))
            kit.queue.accept(command.run());
    }

    private void toolbar(float x, float y, float width, boolean work) {
        ImGui.setNextWindowPos(x, y);
        ImGui.setNextWindowSize(width, TOOLBAR);
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 12, 8);
        ImGui.pushStyleColor(ImGuiCol.WindowBg, EditorChromeTheme.rgba(0x12141A, 1f));
        if (ImGui.begin("##spriteToolbar", FIXED_WINDOW)) {
            float side = StudioKit.WIDE, right = ImGui.getWindowWidth() - 12;
            // The page for new sprites goes back to the sprite it was opened from.
            boolean closes = starting && session() != null && canLeaveStart();
            String leave = closes ? text("editor.sprite_studio.back") : text("editor.sprite_studio.leave");
            if (kit.wide("leave", Icon.BACK, leave, kit.wideWidth(Icon.BACK, leave), false)) kit.queue.accept(closes ? this::stopStarting : this::leave);
            if (work) {
                String place = commands.find("sprite.place").label();
                float gold = kit.wideWidth(Icon.PLACE, place), tools = 3 * (side + 4) + 8;
                ImGui.sameLine(0, 18);
                for (String id : new String[] {"tab.draw", "tab.behaviour"}) {
                    page(commands.find(id));
                    ImGui.sameLine(0, 4);
                }
                ImGui.sameLine(0, 18);
                name(right - gold - tools - 12 - ImGui.getCursorPosX());
                ImGui.setCursorPos(right - gold - tools, 8);
                for (String id : new String[] {"edit.undo", "edit.redo", "view.help"}) {
                    kit.command(commands.find(id), null, side);
                    ImGui.sameLine(0, 4);
                }
                ImGui.setCursorPos(right - gold, 8);
                if (kit.wide("place", Icon.PLACE, place, gold, true)) kit.queue.accept(this::place);
                ui.tooltip(StudioKit.withKey(place, commands.find("sprite.place").key()));
            } else {
                ImGui.sameLine(0, 18);
                ImGui.setCursorPosY(15);
                ui.title(session() == null ? text("editor.sprite_studio.title") : commands.find("sprite.new").label());
            }
        }
        ImGui.end();
        ImGui.popStyleColor();
        ImGui.popStyleVar();
    }

    private void page(Command command) {
        boolean on = command.on().getAsBoolean();
        float width = kit.wideWidth(command.icon(), command.label());
        if (kit.wide(command.id(), command.icon(), command.label(), width, false)) kit.queue.accept(command.run());
        float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
        if (on) ImGui.getWindowDrawList().addRect(x, y, x + width, y + StudioKit.WIDE, EditorChromeTheme.ACCENT, 5);
        if (on) ImGui.getWindowDrawList().addRectFilled(x, y, x + width, y + StudioKit.WIDE, StudioKit.ON, 5);
        ui.tooltip(StudioKit.withKey(command.label(), command.key()));
    }

    private void name(float room) {
        if (room < 60) return;
        String shown = ui.text().fit(session().creation().name(), room - 44, DesktopText.Size.TITLE);
        float width = ui.text().width(shown, DesktopText.Size.TITLE) + 44;
        if (ImGui.invisibleButton("##name", width, StudioKit.WIDE)) kit.queue.accept(this::rename);
        float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
        var list = ImGui.getWindowDrawList();
        boolean hot = ImGui.isItemHovered();
        if (hot) list.addRectFilled(x, y, x + width, y + StudioKit.WIDE, StudioKit.HOT, 5);
        ui.text().draw(list, DesktopText.Size.TITLE, x + 8, y + 7, StudioKit.TEXT, shown);
        kit.icon(list, Icon.RENAME, x + width - 18, y + StudioKit.WIDE / 2, 2, hot ? 1 : .55f);
        Command rename = commands.find("sprite.rename");
        ui.tooltip(StudioKit.withKey(rename.label(), rename.key()));
    }

    private void status(float x, float y, float width, boolean work) {
        ImGui.setNextWindowPos(x, y);
        ImGui.setNextWindowSize(width, STATUS);
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 12, 5);
        ImGui.pushStyleColor(ImGuiCol.WindowBg, EditorChromeTheme.rgba(0x12141A, 1f));
        if (ImGui.begin("##spriteStatus", FIXED_WINDOW) && work && tab != Tab.BEHAVIOUR) {
            var list = ImGui.getWindowDrawList();
            var session = session();
            var creation = session.creation();
            var area = session.carriedArea();
            float line = y + 6, right = x + width - 14;
            String zoom = Math.round(view.cell() * canvasUnit * 100) + "%", size = creation.width() + " x " + creation.height();
            String at = area != null ? area.width() + " x " + area.height() : pointed() && inside(cellX, cellY) ? cellX + ", " + cellY : "";
            for (String value : new String[] {zoom, size, at}) {
                if (value.isEmpty()) continue;
                right -= ui.width(value);
                ui.at(list, right, line, 200, EditorChromeTheme.TEXT_DIM, value);
                right -= 22;
            }
            float left = x + 14;
            if (session.floating()) ui.at(list, left, line, right - left, StudioKit.GOLD, text("editor.sprite_studio.hint.floating"));
            else if (session.tool() == Tool.HITBOX) ui.at(list, left, line, right - left, StudioKit.GOLD, text("editor.sprite_studio.hint.hitbox"));
            else {
                String[][] hints = {{text("editor.sprite_studio.help.right"), draws(session.tool()) ? SpriteStudioText.tool(Tool.ERASER) : SpriteStudioText.tool(Tool.PICK)},
                        {text("editor.sprite_studio.help.wheel"), text("editor.sprite_studio.help.zoom")},
                        {text("editor.sprite_studio.help.middle"), text("editor.sprite_studio.help.pan")},
                        {"Shift", text("editor.sprite_studio.help.straight")}, {"?", text("editor.sprite_studio.prompt.help")}};
                for (String[] hint : hints) {
                    if (left + kit.hintWidth(hint[0], hint[1]) > right) break;
                    left += kit.hint(list, left, line, hint[0], hint[1]) + 22;
                }
            }
        }
        ImGui.end();
        ImGui.popStyleColor();
        ImGui.popStyleVar();
    }

    private static boolean draws(Tool tool) {
        return tool == Tool.PENCIL || tool == Tool.LINE || tool == Tool.RECTANGLE || tool == Tool.ELLIPSE;
    }

    /** A few words over the bottom of the window that fade by themselves. */
    private void toast(float x, float bottom, float width) {
        long left = toastUntil - kit.tick;
        if (toast.isEmpty() || left <= 0) return;
        float alpha = Math.min(1, left / 20f), room = Math.min(560, width - 70);
        var rows = ui.wrap(toast, room);
        float widest = 0;
        for (String row : rows) widest = Math.max(widest, ui.width(row));
        float h = rows.size() * ui.linePitch() + 20, w = widest + 44, left0 = x + (width - w) / 2, top = bottom - h - 16;
        var list = ImGui.getForegroundDrawList();
        list.addRectFilled(left0, top, left0 + w, top + h, EditorChromeTheme.rgba(0x262B35, .97f * alpha), 6);
        list.addRectFilled(left0, top, left0 + 5, top + h, EditorChromeTheme.rgba(0xFFC845, alpha), 3);
        ui.centredLines(list, x + width / 2, top + 12, room, EditorChromeTheme.rgba(0xE6E9EF, alpha), toast);
    }

    // ---------------------------------------------------------------- gallery

    /** The sprite the gallery last scrolled to. */
    private String shownSprite;

    /** A sprite's filmstrip in its own colours. */
    Strip strip(CreationDefinition creation) {
        return kit.pictures().sprite(session(), creation);
    }

    private void galleryPanel() {
        if (ui.beginPanel(text("editor.sprite_studio.gallery"), GALLERY)) {
            var session = session();
            var fresh = commands.find("sprite.new");
            if (kit.wide("new", Icon.ADD, fresh.label(), -1, false)) kit.queue.accept(this::newSprite);
            ui.tooltip(StudioKit.withKey(fresh.label(), fresh.key()));
            if (ImGui.beginChild("##sprites", 0, 0, false)) {
                float room = ImGui.getContentRegionAvailX(), gap = 8;
                int columns = Math.max(1, (int) ((room + gap) / 90)), at = 0;
                float w = (room - (columns - 1) * gap) / columns;
                // Names get a second line when one of them needs it.
                int lines = 1;
                for (var creation : session.shown().creations()) lines = Math.max(lines, Math.min(2, ui.wrap(creation.name(), w - 8).size()));
                float words = lines * ui.linePitch() + 5, h = Math.min(w, 110) + words;
                ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, gap, gap);
                for (var creation : session.shown().creations()) {
                    if (at++ % columns != 0) ImGui.sameLine();
                    sprite(session, creation, w, h, words);
                }
                ImGui.popStyleVar();
            }
            ImGui.endChild();
        }
        ImGui.end();
    }

    private void sprite(SpriteStudioSession session, CreationDefinition creation, float w, float h, float words) {
        String id = creation.id();
        boolean open = id.equals(session.creation().id());
        ImGui.pushID(id);
        if (ImGui.invisibleButton("##sprite", w, h, ImGuiButtonFlags.MouseButtonLeft | ImGuiButtonFlags.MouseButtonRight) && !open)
            kit.queue.accept(() -> session.open(id));
        kit.mark("sprite-" + id);
        if (open && !id.equals(shownSprite)) { ImGui.setScrollHereY(); shownSprite = id; }
        float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
        if (ImGui.isItemVisible()) {
            var list = ImGui.getWindowDrawList();
            StudioKit.plate(list, x, y, w, h, open, ImGui.isItemHovered());
            list.addRectFilled(x + 4, y + 4, x + w - 4, y + h - words, StudioKit.TILE, 3);
            var role = SpriteStudioAnimations.own(creation, Role.MOVE) != null ? Role.MOVE : Role.IDLE;
            kit.thumbnail(list, strip(creation), SpriteStudioAnimations.frameAt(creation.animation(role), kit.tick), x + 7, y + 7, w - 14, h - words - 10, 3, 1);
            var rows = ui.wrap(creation.name(), w - 8);
            int shown = Math.min(rows.size(), (int) (words / ui.linePitch())), color = open ? StudioKit.TEXT : EditorChromeTheme.TEXT_DIM;
            float line = y + h - words + (words - shown * ui.linePitch() + 4) / 2;
            for (int i = 0; i < shown; i++) ui.centred(list, x + w / 2, line + i * ui.linePitch(), w - 8, color,
                    i == shown - 1 && rows.size() > shown ? rows.get(i) + "…" : rows.get(i));
        }
        if (!ImGui.isPopupOpen("##about")) ui.tooltip(creation.name() + "\n" + SpriteStudioText.behaviour(SpriteStudioBehaviours.of(creation.behaviour())) + "\n"
                + text("editor.sprite_studio.facts", Map.of("width", String.valueOf(creation.width()), "height", String.valueOf(creation.height()), "count", creation.frames().size())));
        if (ImGui.isItemClicked(1)) {
            if (!open) kit.queue.accept(() -> session.open(id));
            ImGui.openPopup("##about");
        }
        if (ImGui.beginPopup("##about")) {
            kit.popup();
            for (String command : new String[] {"sprite.place", "sprite.rename", "sprite.duplicate", "sprite.size", "sprite.delete"}) item(commands.find(command));
            ImGui.endPopup();
        }
        ImGui.popID();
    }

    // ---------------------------------------------------------------- canvas

    /** Window pixels per unit of the canvas's drawing. */
    private float canvasUnit = 2, canvasX, canvasY, canvasWidth, canvasHeight;

    /** The middle of a sprite pixel in the window. */
    float[] pixel(int x, int y) { return new float[] {canvasX + view.x(x + .5) * canvasUnit, canvasY + view.y(y + .5) * canvasUnit}; }

    private boolean beginCentre() {
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0, 0);
        boolean open = ImGui.begin("###" + CANVAS, ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoScrollWithMouse);
        ImGui.popStyleVar();
        return open;
    }

    private void canvas() {
        if (beginCentre()) {
            float height = ImGui.getContentRegionAvailY();
            // Three narrow columns when a low window cannot hold two.
            int columns = height < 442 ? 3 : 2;
            float rail = columns * 38 + 12 + (height < 302 ? ImGui.getStyle().getScrollbarSize() : 0);
            ImGui.pushStyleColor(ImGuiCol.ChildBg, EditorChromeTheme.PANEL_BG);
            ImGui.pushStyleVar(ImGuiStyleVar.ChildRounding, 0);
            if (ImGui.beginChild("##tools", rail, height, false)) tools(columns);
            ImGui.endChild();
            ImGui.popStyleVar();
            ImGui.popStyleColor();
            ImGui.sameLine(0, 1);
            picture(ImGui.getContentRegionAvailX(), height);
        }
        ImGui.end();
    }

    private void tools(int columns) {
        ImGui.setCursorPos(6, 6);
        ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, 4, 4);
        ImGui.beginGroup();
        int at = 0;
        for (String id : TOOLS) {
            if (id.isEmpty()) {
                if (at != 0) divider(columns);
                at = 0;
                continue;
            }
            if (at++ % columns != 0) ImGui.sameLine();
            boolean solid = session().filled();
            kit.command(commands.find(id), solid && id.equals("tool.rectangle") ? Icon.RECTANGLE_FILLED
                    : solid && id.equals("tool.ellipse") ? Icon.ELLIPSE_FILLED : null, 34);
        }
        divider(columns);
        // The square between the arrows is the brush itself.
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY(), width = columns * 38 - 4, side = 22;
        kit.command(commands.find("option.brush_less"), null, side);
        ImGui.sameLine();
        ImGui.setCursorScreenPos(x + width - side, y);
        kit.command(commands.find("option.brush_more"), null, side);
        float span = session().brush() * 4, middle = x + width / 2, down = y + side / 2;
        ImGui.getWindowDrawList().addRectFilled(middle - span / 2, down - span / 2, middle + span / 2, down + span / 2, StudioKit.TEXT);
        ImGui.endGroup();
        ImGui.popStyleVar();
    }

    private static void divider(int columns) {
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
        ImGui.getWindowDrawList().addLine(x, y + 3, x + columns * 38 - 4, y + 3, EditorChromeTheme.GRID_LINE);
        ImGui.dummy(1, 7);
    }

    private void picture(float width, float height) {
        if (width < 1 || height < 1) return;
        var session = session();
        var creation = session.creation();
        ImGui.invisibleButton("##picture", width, height,
                ImGuiButtonFlags.MouseButtonLeft | ImGuiButtonFlags.MouseButtonRight | ImGuiButtonFlags.MouseButtonMiddle);
        overCanvas = ImGui.isItemHovered();
        var painter = kit.painter(ImGui.getWindowDrawList(), ImGui.getItemRectMinX(), ImGui.getItemRectMinY(), width, height, 2);
        canvasUnit = painter.unit();
        canvasX = ImGui.getItemRectMinX();
        canvasY = ImGui.getItemRectMinY();
        canvasWidth = width;
        canvasHeight = height;
        view.place(painter.area(), painter.scale(), creation.width(), creation.height());
        pointer(painter, session);
        view.draw(painter, session, pointed(), cellX, cellY, keyCursor);
        if (overCanvas || held == Held.PAN) {
            if (held == Held.PAN || ImGui.isKeyDown(ImGuiKey.Space)) ImGui.setMouseCursor(ImGuiMouseCursor.ResizeAll);
            else if (session.tool() == Tool.MOVE) ImGui.setMouseCursor(ImGuiMouseCursor.Hand);
        }
    }

    private boolean pointed() { return held == Held.STROKE || keyCursor || overCanvas; }

    private boolean inside(int x, int y) {
        var creation = session().creation();
        return x >= 0 && y >= 0 && x < creation.width() && y < creation.height();
    }

    private void pointer(StudioPainter painter, SpriteStudioSession session) {
        var io = ImGui.getIO();
        float x = painter.unitX(io.getMousePosX()), y = painter.unitY(io.getMousePosY());
        boolean moved = x != pointerX || y != pointerY, shift = io.getKeyShift();
        pointerX = x;
        pointerY = y;
        if (moved && (overCanvas || held != Held.NONE)) keyCursor = false;
        int beforeX = cellX, beforeY = cellY;
        if (!keyCursor && heldKey == 0) { cellX = view.cellX(x); cellY = view.cellY(y); }
        if (held != Held.NONE) {
            if (!ImGui.isMouseDown(heldButton)) {
                if (held == Held.STROKE) kit.queue.accept(session::release);
                held = Held.NONE;
            } else if (held == Held.PAN) { view.pan(x - panX, y - panY); panX = x; panY = y; }
            else if (cellX != beforeX || cellY != beforeY || shift != heldShift) {
                heldShift = shift;
                drag(session, heldButton == 1, shift);
            }
            return;
        }
        if (!overCanvas || heldKey != 0) return;
        if (io.getMouseWheel() != 0) view.zoom(io.getMouseWheel() > 0 ? 1 : -1, x, y);
        for (int button = 0; button < 3; button++) if (ImGui.isMouseClicked(button)) {
            int px = cellX, py = cellY;
            if (button == 2 || button == 0 && ImGui.isKeyDown(ImGuiKey.Space)) { held = Held.PAN; panX = x; panY = y; }
            else if (io.getKeyAlt()) { kit.queue.accept(() -> session.pick(px, py)); return; }
            else {
                held = Held.STROKE;
                heldShift = shift;
                boolean secondary = button == 1;
                kit.queue.accept(() -> session.press(px, py, secondary, shift));
            }
            heldButton = button;
            return;
        }
    }

    private void drag(SpriteStudioSession session, boolean secondary, boolean shift) {
        int x = cellX, y = cellY;
        kit.queue.accept(() -> session.drag(x, y, secondary, shift));
    }

    // ---------------------------------------------------------------- keys, run on the editor tick

    /** One editor tick: moves the pictures on and runs the shortcuts. Returns whether the studio is still open. */
    void update(InputHandler input) {
        kit.tick++;
        playTick++;
        if (workspace == null || !workspace.active()) return;
        var session = session();
        String typed = MenuInput.consumeText(input);
        if (session == null || session.creation() == null) {
            if (MenuInput.textKeyPressed(input, GLFW_KEY_ESCAPE)) if (ImGui.isPopupOpen("", imgui.flag.ImGuiPopupFlags.AnyPopup)) kit.dismiss = true; else leave();
            return;
        }
        if (takesKeys()) keys(input, session, typed);
        var refusal = session.consumeRefusal();
        if (refusal != null) say(SpriteStudioText.refusal(refusal));
    }

    /** Whether keys are shortcuts right now, and not letters being typed. */
    boolean takesKeys() { return !host.wantsTextInput() && !sheets.typing(); }

    private void keys(InputHandler input, SpriteStudioSession session, String typed) {
        if (heldKey != 0) {
            moveCursor(input);
            if (input.isKeyDown(heldKey)) session.drag(cellX, cellY, false, input.isShiftDown());
            else { session.release(); heldKey = 0; }
            return;
        }
        if (MenuInput.textKeyPressed(input, GLFW_KEY_ESCAPE)) { back(); return; }
        if (typed.contains("?") || MenuInput.textKeyPressed(input, GLFW_KEY_F1)) { help(); return; }
        if (sheets.open() || starting) return;
        for (Command command : commands.all()) if (command.pressed(input) && command.enabled().getAsBoolean()) { command.run().run(); return; }
        if (!input.isAnyModifierDown()) for (int digit = 0; digit <= 9; digit++)
            if (MenuInput.textKeyPressed(input, GLFW_KEY_0 + digit)) { chooseColor(digit); return; }
        if (tab == Tab.BEHAVIOUR) return;
        int dx = arrow(input, GLFW_KEY_RIGHT) - arrow(input, GLFW_KEY_LEFT), dy = arrow(input, GLFW_KEY_DOWN) - arrow(input, GLFW_KEY_UP);
        if ((dx != 0 || dy != 0) && (input.isShiftDown() || session.carriedArea() != null)) { session.nudge(dx, dy); return; }
        moveCursor(input);
        if (!MenuInput.textKeyPressed(input, GLFW_KEY_ENTER) || input.isAnyModifierDown() && !input.isShiftDown()) return;
        if (session.floating()) { session.deselect(); return; }
        if (!keyCursor || held != Held.NONE) return;
        heldKey = GLFW_KEY_ENTER;
        session.press(cellX, cellY, false, input.isShiftDown());
    }

    private static int arrow(InputHandler input, int key) { return MenuInput.textKeyRepeated(input, key) ? 1 : 0; }

    private void moveCursor(InputHandler input) {
        int dx = arrow(input, GLFW_KEY_RIGHT) - arrow(input, GLFW_KEY_LEFT), dy = arrow(input, GLFW_KEY_DOWN) - arrow(input, GLFW_KEY_UP);
        if (dx == 0 && dy == 0) return;
        var creation = session().creation();
        if (!keyCursor && !inside(cellX, cellY)) { cellX = creation.width() / 2; cellY = creation.height() / 2; }
        keyCursor = true;
        cellX = Math.clamp(cellX + dx, 0, creation.width() - 1);
        cellY = Math.clamp(cellY + dy, 0, creation.height() - 1);
        view.reveal(cellX, cellY);
    }

    /** One level back: put things down first, then the drawing page. Leaving takes a button, so Esc never surprises. */
    private void back() {
        var session = session();
        if (sheets.open()) sheets.close();
        else if (ImGui.isPopupOpen("", imgui.flag.ImGuiPopupFlags.AnyPopup)) kit.dismiss = true;
        else if (starting) starting = false;
        else if (session.stroking() || session.floating()) finishPendingEdits();
        else if (colours.blending()) colours.blendOff();
        else if (session.carriedArea() != null) session.deselect();
        else if (tab == Tab.BEHAVIOUR) tab(Tab.DRAW);
    }

    void finishPendingEdits() {
        held = Held.NONE;
        heldKey = 0;
        var session = workspace == null ? null : workspace.session();
        if (session == null) return;
        session.settle();
        session.endChange();
    }

    private void leave() { finishPendingEdits(); workspace.deactivate(); }

    // ---------------------------------------------------------------- what the shared commands ask for

    SpriteStudioWorkspace workspace() { return workspace; }
    SpriteStudioCommands commands() { return commands; }
    /** The name a level line's colours get when the sprite takes its own copy. */
    String paletteName() { return SpriteStudioText.paletteName(session().creation().name()); }

    @Override public SpriteStudioSession session() { return workspace.session(); }
    @Override public SpriteStudioView view() { return view; }
    @Override public Tab tab() { return tab; }
    @Override public void tab(Tab next) {
        finishPendingEdits();
        colours.blendOff();
        tab = next == Tab.BEHAVIOUR ? next : Tab.DRAW;
        starting = false;
        shownSprite = null;
    }
    @Override public boolean playing() { return playing; }
    @Override public void playing(boolean value) { playing = value; }
    @Override public void say(String words) { toast = words; toastUntil = kit.tick + TOAST; }
    @Override public void tool(Tool tool) { session().tool(tool); }
    @Override public void chooseColor(int index) {
        if (colours.blendWith(index)) return;
        session().color(index);
        // Choosing a colour means to use it.
        if (index != 0 && session().tool() == Tool.ERASER) session().tool(Tool.PENCIL);
    }
    /** Which frame the previews show: the playing one, or the one being drawn. */
    int playingFrame() { return playing ? SpriteStudioAnimations.frameAt(session().animation(), playTick) : session().frame(); }
    void role(Role role) { session().role(role); playTick = 0; timeline.first(); playing = true; }
    @Override public void showFrame(int frame) { session().frame(frame); playing &= session().creation().frames().size() > 1; }
    @Override public void paste() { session().paste(); }
    @Override public void place() { finishPendingEdits(); workspace.placeInLevel(); }
    @Override public void rename() {
        finishPendingEdits();
        sheets.rename(text("editor.sprite_studio.command.rename"), session().creation().name(), name -> session().rename(name));
    }
    void renamePalette() {
        finishPendingEdits();
        sheets.rename(text("editor.sprite_studio.rename_palette"), session().ownPalette().name(), name -> session().renamePalette(name));
    }
    @Override public void sizes() { finishPendingEdits(); sheets.size(); }
    @Override public void duplicate() {
        if (session().duplicate(SpriteStudioText.copyName(session().creation().name()))) say(text("editor.sprite_studio.toast.duplicated"));
    }
    @Override public void delete() {
        String name = session().creation().name();
        session().delete();
        say(UiMessages.text("editor.sprite_studio.toast.deleted", Map.of("name", name)));
    }
    @Override public void newSprite() { finishPendingEdits(); starting = true; }
    @Override public void gallery() { showGallery = !showGallery; }
    @Override public void help() { finishPendingEdits(); sheets.help(); }

    void started(CreationDefinition created, String words) {
        if (created == null) return;
        starting = false;
        tab = Tab.DRAW;
        if (!words.isEmpty()) say(words);
    }
    boolean canLeaveStart() { return !session().shown().creations().isEmpty(); }
    void stopStarting() { starting = false; }

    @Override public void close() { kit.close(); }
}
