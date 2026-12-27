package com.openggf.editor.desktop;

import com.ibm.icu.text.ListFormatter;
import com.openggf.control.InputHandler;
import com.openggf.control.MenuInput;
import com.openggf.editor.FileDialogs;
import com.openggf.editor.ground.GroundSession;
import com.openggf.editor.hud.SpriteStudioCommands;
import com.openggf.editor.hud.SpriteStudioCommands.Command;
import com.openggf.editor.hud.SpriteStudioCommands.Group;
import com.openggf.editor.hud.SpriteStudioCommands.Tab;
import com.openggf.editor.hud.SpriteStudioPictures.Icon;
import com.openggf.editor.hud.SpriteStudioPictures.Strip;
import com.openggf.editor.hud.SpriteStudioView;
import com.openggf.editor.project.EditorProjectWorkspace.Adoption;
import com.openggf.editor.share.SpriteFile;
import com.openggf.editor.sprite.SpriteStudioAnimations;
import com.openggf.editor.sprite.SpriteStudioBehaviours;
import com.openggf.editor.sprite.SpriteStudioCanvas;
import com.openggf.editor.sprite.SpriteStudioFiles;
import com.openggf.editor.sprite.SpriteStudioLook;
import com.openggf.editor.sprite.SpriteStudioSession;
import com.openggf.editor.sprite.SpriteStudioSession.Tool;
import com.openggf.editor.sprite.SpriteStudioText;
import com.openggf.editor.sprite.SpriteStudioWorkspace;
import com.openggf.editor.welcome.EditorGuidedTour;
import com.openggf.i18n.UiMessages;
import com.openggf.level.objects.creation.CreationDefinition;
import com.openggf.level.objects.creation.CreationDefinition.Role;
import com.openggf.level.objects.creation.CreationLibrary;
import imgui.ImGui;
import imgui.flag.ImGuiButtonFlags;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiDir;
import imgui.flag.ImGuiKey;
import imgui.flag.ImGuiMouseCursor;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImInt;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static com.openggf.i18n.UiMessages.text;
import static org.lwjgl.glfw.GLFW.*;

/**
 * The Sprite Studio in the editor window: gallery, tools, canvas, colours and timeline side by side,
 * for the project's sprites and for the looks of what the game already has, and the ground of the
 * level over the whole window. Every edit is the engine's own {@link SpriteStudioSession} or
 * {@link GroundSession}; this class turns the mouse and keys into its calls, which run at the next
 * editor tick.
 */
final class SpriteStudioShell implements SpriteStudioCommands.Front, AutoCloseable {
    private enum Held { NONE, STROKE, PAN }
    /** What fills the work area: the open sprite, look or ground, or a page to choose one from. */
    private enum Page { WORK, START, LOOKS }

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
    private final SpriteStudioLooksPage looks;
    private final SpriteStudioGroundPage groundPage;
    private Ui ui;
    private SpriteStudioWorkspace workspace;
    private int visit = -1;
    private boolean resetLayout;
    private final FileDialogs files;
    private final DesktopMemory memory;
    private final TourCard tour;

    private Tab tab = Tab.DRAW;
    private Page page = Page.WORK;
    /** The ground has just been opened, so the canvas goes to the spot it was opened on. */
    private boolean aiming;
    /** The button, or the key, that shows the game's own picture is held down. */
    private boolean peeking, keyPeeks;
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

    SpriteStudioShell(EditorChromeHost host, FileDialogs files, DesktopMemory memory) {
        this.host = host;
        this.files = files;
        this.memory = memory;
        kit = new StudioKit(host);
        tour = new TourCard(host, kit);
        colours = new SpriteStudioColours(kit, this);
        timeline = new SpriteStudioTimeline(kit, this);
        sheets = new SpriteStudioSheets(kit, this);
        looks = new SpriteStudioLooksPage(kit, this);
        groundPage = new SpriteStudioGroundPage(kit, this, view);
    }

    // ---------------------------------------------------------------- drawing

    /** {@code guide} is the guided tour, or null where there is none. */
    void draw(SpriteStudioWorkspace open, EditorGuidedTour guide, Consumer<Runnable> queue) {
        workspace = open;
        kit.queue = queue;
        ui = host.ui();
        if (visit != open.visits()) enter();
        var session = session();
        var ground = ground();
        chooseFirst();
        boolean work = session != null && page == Page.WORK;
        if (session != null) pictures(session, ground);
        ImGui.pushFont(host.bodyFont(), EditorChromeHost.BODY_SIZE);
        try {
            var viewport = ImGui.getMainViewport();
            float x = viewport.getPosX(), y = viewport.getPosY(), width = viewport.getSizeX(), height = viewport.getSizeY();
            ImGui.getBackgroundDrawList().addRectFilled(x, y, x + width, y + height, EditorChromeTheme.CANVAS_BG);
            float menu = menu(work);
            toolbar(x, y + menu, width, work);
            float top = y + menu + TOOLBAR, room = height - menu - TOOLBAR - STATUS;
            status(x, y + height - STATUS, width, work);
            if (session == null) sheets.offer(x, top, width, room);
            else if (page == Page.START) sheets.fresh(x, top, width, room);
            else if (page == Page.LOOKS) looks.draw(x, top, width, room);
            else if (ground != null) groundPage.draw(x, top, width, room);
            else {
                dockspace(x, top, width, room);
                if (memory.gallery()) galleryPanel();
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
                    if (ui.beginPanel(look() == null ? text("editor.sprite_studio.tab.animate") : text("editor.sprite_studio.group.frames"), TIMELINE)) timeline.draw();
                    ImGui.end();
                }
            }
            // Over the picture, so it never covers the frames a press has just changed; below a question, so it never covers its answers.
            if (work && tab == Tab.DRAW && !sheets.open()) toast(canvasX, canvasY + canvasHeight, canvasWidth);
            else toast(x, y + height - STATUS, width);
            if (guide != null && guide.isActive() && guide.currentStep() == EditorGuidedTour.Step.DRAW_SPRITE && !sheets.open())
                tour.draw(guide, work && tab == Tab.DRAW ? new EditorChromeShell.Area(canvasX, canvasY, canvasWidth, canvasHeight)
                        : new EditorChromeShell.Area(x, top, width, room), work && tab == Tab.DRAW, queue);
            sheets.sheet();
        } finally { ImGui.popFont(); }
    }

    /** Brings the pictures up to what is open and lets go of those no page shows any more. */
    private void pictures(SpriteStudioSession session, GroundSession ground) {
        var pictures = kit.pictures();
        pictures.retainSprites(look() == null ? session.shown().creations() : look().pictures());
        if (page != Page.LOOKS) pictures.forget("subject-");
        if (!sheets.importing()) pictures.forget("import-");
        if (!original()) pictures.forget("original");
        if (ground != null) pictures.refresh(ground);
        else if (session.creation() != null) pictures.refresh(session, original() ? look().original(session.creation().id()) : session.creation());
    }

    private void enter() {
        visit = workspace.visits();
        var session = session();
        page = session == null || ground() != null || look() != null ? Page.WORK : switch (workspace.takeStart()) {
            case NEW -> Page.START;
            case SPRITE -> Page.WORK;
            case USUAL -> workspace.looksFirst() ? Page.LOOKS : session.creation() == null ? Page.START : Page.WORK;
        };
        tab = Tab.DRAW;
        held = Held.NONE;
        heldKey = 0;
        peeking = keyPeeks = false;
        toast = "";
        colours.blendOff();
        timeline.release();
        sheets.close();
        if (ground() == null) return;
        if (ground().mostWidth() != SpriteStudioGroundPage.WIDE) ground().window(SpriteStudioGroundPage.WIDE, SpriteStudioGroundPage.HIGH);
        groundPage.restart();
        aiming = true;
    }

    private void dockspace(float x, float y, float width, float height) {
        ImGui.setNextWindowPos(x, y);
        ImGui.setNextWindowSize(width, Math.max(1, height));
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0, 0);
        ImGui.begin("##spriteDockHost", FIXED_WINDOW | ImGuiWindowFlags.NoBackground);
        ImGui.popStyleVar();
        int dock = ImGui.getID("SpriteDock");
        if (resetLayout || !EditorChromeHost.hasPanels(dock)) {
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
            resetLayout = false;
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
            var offered = commands.all().stream().filter(command -> command.group() == group && offered(command)).toList();
            if (offered.isEmpty()) continue;
            if (!ui.beginMenu(groupName(group))) { kit.mark("menu-" + group); continue; }
            for (Command command : offered) item(command);
            if (group == Group.SPRITE) {
                ImGui.separator();
                if (ui.menuItem(text("editor.sprite_studio.leave"), "")) kit.queue.accept(this::leave);
            } else if (group == Group.VIEW) {
                ImGui.separator();
                if (ui.menuItem(text("editor.desktop.reset_layout"), "")) { resetLayout = true; memory.gallery(true); }
            }
            ImGui.endMenu();
        } else if (ui.beginMenu(groupName(Group.SPRITE))) {
            if (session() != null) {
                for (String id : new String[] {"sprite.new", "sprite.looks", "sprite.import", "sprite.save_project"}) if (commands.offered(id)) item(commands.find(id));
                ImGui.separator();
            }
            if (ui.menuItem(text("editor.sprite_studio.leave"), "")) kit.queue.accept(this::leave);
            ImGui.endMenu();
        }
        ImGui.endMainMenuBar();
        return height;
    }

    /** While the ground is painted there is no sprite, and what is left in that group is about the project. */
    String groupName(Group group) { return group == Group.SPRITE && workspace.painting() ? text("editor.sprite_studio.ground.project") : SpriteStudioCommands.name(group); }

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
            // A page to choose from goes back to what it was opened from.
            boolean closes = session() != null && page != Page.WORK && canLeavePage();
            String leave = closes ? text("editor.sprite_studio.back") : text("editor.sprite_studio.leave");
            if (kit.wide("leave", Icon.BACK, leave, kit.wideWidth(Icon.BACK, leave), false)) kit.queue.accept(closes ? this::leavePage : this::leave);
            if (work) {
                boolean sprite = ground() == null && look() == null;
                String place = commands.find("sprite.place").label();
                String[] buttons = ground() == null ? new String[] {"edit.undo", "edit.redo", "view.help"} : new String[] {"edit.undo", "edit.redo", "sprite.save_project", "view.help"};
                float gold = sprite ? kit.wideWidth(Icon.PLACE, place) + 8 : 0, tools = buttons.length * (side + 4);
                ImGui.sameLine(0, 18);
                for (String id : ground() != null ? new String[] {"ground.picture", "ground.shape"} : sprite ? new String[] {"tab.draw", "tab.behaviour"} : new String[] {"sprite.looks"}) {
                    if (!commands.offered(id)) continue;
                    if (id.equals("sprite.looks")) others(); else page(commands.find(id));
                    ImGui.sameLine(0, 4);
                }
                ImGui.sameLine(0, 18);
                name(right - gold - tools - 12 - ImGui.getCursorPosX());
                ImGui.setCursorPos(right - gold - tools, 8);
                for (String id : buttons) {
                    kit.command(commands.find(id), null, side);
                    ImGui.sameLine(0, 4);
                }
                if (sprite) {
                    ImGui.setCursorPos(right - gold + 8, 8);
                    if (kit.wide("place", Icon.PLACE, place, gold - 8, true)) kit.queue.accept(this::place);
                    ui.tooltip(StudioKit.withKey(place, commands.find("sprite.place").key()));
                }
            } else {
                ImGui.sameLine(0, 18);
                ImGui.setCursorPosY(15);
                ui.title(session() == null ? workspace.painting() ? text("editor.sprite_studio.ground.title") : text("editor.sprite_studio.title")
                        : page == Page.LOOKS ? text("editor.sprite_studio.looks.title") : commands.find("sprite.new").label());
                if (session() != null && page == Page.START) {
                    ImGui.setCursorPos(right - 2 * side - 4, 8);
                    kit.command(commands.find("edit.undo"), null, side);
                    ImGui.sameLine(0, 4);
                    kit.command(commands.find("edit.redo"), null, side);
                }
            }
        }
        ImGui.end();
        ImGui.popStyleColor();
        ImGui.popStyleVar();
    }

    /** Back to the list this look was chosen from. */
    private void others() {
        String label = text("editor.sprite_studio.look.others");
        if (kit.wide("others", Icon.GALLERY, label, kit.wideWidth(Icon.GALLERY, label), false)) kit.queue.accept(commands.find("sprite.looks").run());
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
        if (ground() != null || look() != null) {
            ImGui.setCursorPosY(15);
            ui.text().draw(ImGui.getWindowDrawList(), DesktopText.Size.TITLE, ImGui.getCursorScreenPosX() + 8, ImGui.getCursorScreenPosY(), StudioKit.TEXT,
                    ui.text().fit(ground() != null ? text("editor.sprite_studio.ground.title") : heading(session().creation()), room - 8, DesktopText.Size.TITLE));
            return;
        }
        String shown = ui.text().fit(session().creation().name(), room - 44, DesktopText.Size.TITLE);
        float width = ui.text().width(shown, DesktopText.Size.TITLE) + 44;
        if (ImGui.invisibleButton("##name", width, StudioKit.WIDE)) kit.queue.accept(this::rename);
        kit.mark("rename");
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
            var ground = ground();
            var area = canvasOf().carriedArea();
            float line = y + 6, right = x + width - 14;
            String zoom = Math.round(view.cell() * canvasUnit * 100) + "%", size = ground != null ? "" : session.creation().width() + " x " + session.creation().height();
            String at = area != null ? area.width() + " x " + area.height() : !pointed() || !inside(cellX, cellY) ? ""
                    : ground != null ? ground.originX() + cellX + ", " + (ground.originY() + cellY) : cellX + ", " + cellY;
            for (String value : new String[] {zoom, size, at}) {
                if (value.isEmpty()) continue;
                right -= ui.width(value);
                ui.at(list, right, line, 200, EditorChromeTheme.TEXT_DIM, value);
                right -= 22;
            }
            float left = x + 14;
            if (canvasOf().floating()) ui.at(list, left, line, right - left, StudioKit.GOLD, text("editor.sprite_studio.hint.floating"));
            else if (ground == null && session.tool() == Tool.HITBOX) ui.at(list, left, line, right - left, StudioKit.GOLD, text("editor.sprite_studio.hint.hitbox"));
            else {
                boolean shape = ground != null && ground.mode() == GroundSession.Mode.SHAPE;
                Tool tool = canvasOf().tool();
                var hints = new ArrayList<>(List.of(new String[] {text("editor.sprite_studio.help.right"), shape ? text("editor.sprite_studio.ground.remove") : SpriteStudioText.tool(draws(tool) ? Tool.ERASER : Tool.PICK)},
                        new String[] {text("editor.sprite_studio.help.wheel"), text("editor.sprite_studio.help.zoom")},
                        new String[] {text("editor.sprite_studio.help.middle"), text("editor.sprite_studio.help.pan")}));
                if (!shape) hints.add(new String[] {"Shift", text("editor.sprite_studio.help.straight")});
                hints.add(new String[] {"?", text("editor.sprite_studio.prompt.help")});
                if (shape) hints.addFirst(new String[] {text("editor.sprite_studio.help.left"), groundPage.doing()});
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

    /** A sprite's filmstrip in its own colours, or the game's own drawing while that is on show. */
    Strip strip(CreationDefinition creation) {
        if (!original() || !creation.id().equals(session().creation().id())) return kit.pictures().sprite(session(), creation);
        var own = look().original(creation.id());
        return kit.pictures().strip("original", own, session().colors(own.palette()));
    }

    /** A sprite's own name, or what a set of poses of the open look is called. */
    String name(CreationDefinition creation) { return look() == null ? creation.name() : look().name(creation.id()); }

    /** A character's poses say whose they are. */
    private String heading(CreationDefinition creation) {
        String name = name(creation);
        return name.startsWith(look().title()) ? name : text("editor.sprite_studio.look.heading", Map.of("name", look().title(), "pose", name));
    }

    private void galleryPanel() {
        var look = look();
        if (ui.beginPanel(look == null ? text("editor.sprite_studio.gallery") : look.title(), GALLERY)) {
            var session = session();
            var pictures = look == null ? session.shown().creations() : look.pictures();
            if (look == null) {
                kit.wide(commands.find("sprite.new"), -1);
                kit.wide(commands.find("sprite.looks"), -1);
            }
            if (ImGui.beginChild("##sprites", 0, 0, false)) {
                float room = ImGui.getContentRegionAvailX(), gap = 8;
                int columns = Math.max(1, (int) ((room + gap) / 90)), at = 0;
                float w = (room - (columns - 1) * gap) / columns;
                float words = kit.names(pictures.stream().map(this::name).toList(), w), h = Math.min(w, 110) + words;
                ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, gap, gap);
                for (var creation : pictures) {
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
            kit.queue.accept(() -> workspace.open(id));
        kit.mark("sprite-" + id);
        if (open && !id.equals(shownSprite)) { ImGui.setScrollHereY(); shownSprite = id; }
        var look = look();
        if (ImGui.isItemVisible()) kit.tile(creation, strip(creation), name(creation), w, h, words, open);
        if (look != null && look.changed(creation)) StudioKit.corner(ImGui.getWindowDrawList(), ImGui.getItemRectMaxX() - 4, ImGui.getItemRectMinY() + 4);
        if (look != null) { ui.tooltip(name(creation)); ImGui.popID(); return; }
        if (!ImGui.isPopupOpen("##about")) ui.tooltip(creation.name() + "\n" + SpriteStudioText.behaviour(SpriteStudioBehaviours.of(creation.behaviour())) + "\n"
                + text("editor.sprite_studio.facts", Map.of("width", String.valueOf(creation.width()), "height", String.valueOf(creation.height()), "count", creation.frames().size())));
        if (ImGui.isItemClicked(1)) {
            if (!open) kit.queue.accept(() -> workspace.open(id));
            ImGui.openPopup("##about");
        }
        if (ImGui.beginPopup("##about")) {
            ui.popup();
            for (String command : new String[] {"sprite.place", "sprite.rename", "sprite.duplicate", "sprite.size", "sprite.share", "sprite.delete"}) item(commands.find(command));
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
            rail(TOOLS, true, height);
            ImGui.sameLine(0, 1);
            picture(ImGui.getContentRegionAvailX(), height);
        }
        ImGui.end();
    }

    /** The tools of one way of working in two columns, or in three narrow ones when a low window cannot hold two. Returns the width used. */
    float rail(String[] ids, boolean brush, float height) {
        int columns = height < 442 && ids == TOOLS ? 3 : 2;
        float width = columns * 38 + 12 + (height < 302 ? ImGui.getStyle().getScrollbarSize() : 0);
        ImGui.pushStyleColor(ImGuiCol.ChildBg, EditorChromeTheme.PANEL_BG);
        ImGui.pushStyleVar(ImGuiStyleVar.ChildRounding, 0);
        if (ImGui.beginChild("##tools", width, height, false)) tools(ids, brush, columns);
        ImGui.endChild();
        ImGui.popStyleVar();
        ImGui.popStyleColor();
        return width;
    }

    private void tools(String[] ids, boolean brush, int columns) {
        ImGui.setCursorPos(6, 6);
        ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, 4, 4);
        ImGui.beginGroup();
        int at = 0;
        for (String id : ids) {
            if (id.isEmpty()) {
                if (at != 0) divider(columns);
                at = 0;
                continue;
            }
            if (!commands.offered(id)) continue;
            if (at++ % columns != 0) ImGui.sameLine();
            boolean solid = canvasOf().filled();
            kit.command(commands.find(id), solid && id.equals("tool.rectangle") ? Icon.RECTANGLE_FILLED
                    : solid && id.equals("tool.ellipse") ? Icon.ELLIPSE_FILLED : null, 34);
        }
        if (brush) {
            divider(columns);
            // The square between the arrows is the brush itself.
            float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY(), width = columns * 38 - 4, side = 22;
            kit.command(commands.find("option.brush_less"), null, side);
            ImGui.sameLine();
            ImGui.setCursorScreenPos(x + width - side, y);
            kit.command(commands.find("option.brush_more"), null, side);
            float span = canvasOf().brush() * 4, middle = x + width / 2, down = y + side / 2;
            ImGui.getWindowDrawList().addRectFilled(middle - span / 2, down - span / 2, middle + span / 2, down + span / 2, StudioKit.TEXT);
        }
        ImGui.endGroup();
        ImGui.popStyleVar();
    }

    /** Commands as a row of icons that goes on in the next line when it has to. */
    void commandRow(String... ids) {
        float side = 34, gap = 4, right = ImGui.getCursorScreenPosX() + ImGui.getContentRegionAvailX();
        ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, gap, gap);
        for (int i = 0; i < ids.length; i++) {
            if (i > 0 && ImGui.getItemRectMaxX() + gap + side <= right) ImGui.sameLine();
            kit.command(commands.find(ids[i]), null, side);
        }
        ImGui.popStyleVar();
    }

    private static void divider(int columns) {
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
        ImGui.getWindowDrawList().addLine(x, y + 3, x + columns * 38 - 4, y + 3, EditorChromeTheme.GRID_LINE);
        ImGui.dummy(1, 7);
    }

    /** The canvas of what is open, in a box of the current window. */
    void picture(float width, float height) {
        if (width < 1 || height < 1) return;
        var session = session();
        var ground = ground();
        ImGui.invisibleButton("##picture", width, height,
                ImGuiButtonFlags.MouseButtonLeft | ImGuiButtonFlags.MouseButtonRight | ImGuiButtonFlags.MouseButtonMiddle);
        overCanvas = ImGui.isItemHovered();
        var painter = kit.painter(ImGui.getWindowDrawList(), ImGui.getItemRectMinX(), ImGui.getItemRectMinY(), width, height, 2);
        canvasUnit = painter.unit();
        canvasX = ImGui.getItemRectMinX();
        canvasY = ImGui.getItemRectMinY();
        canvasWidth = width;
        canvasHeight = height;
        if (ground == null) view.place(painter.area(), painter.scale(), session.creation().width(), session.creation().height());
        else {
            view.place(painter.area(), painter.scale(), ground.width(), ground.height(), ground.mostWidth(), ground.mostHeight(), this::scrollX, this::scrollY);
            if (aiming) {
                aiming = false;
                // Three window pixels for each of the level's: shapes are clear and there is a good stretch of ground.
                view.focus(ground.focusX() + .5, ground.focusY() + .5, Math.round(3 / painter.unit() * painter.scale()));
                cellX = ground.focusX();
                cellY = ground.focusY();
            }
        }
        pointer(painter);
        boolean pointed = pointed() && !original();
        if (ground == null) view.draw(painter, session, pointed, cellX, cellY, keyCursor);
        else groundPage.canvas(painter, pointed, cellX, cellY, keyCursor);
        if (overCanvas || held == Held.PAN) {
            if (held == Held.PAN || ImGui.isKeyDown(ImGuiKey.Space)) ImGui.setMouseCursor(ImGuiMouseCursor.ResizeAll);
            else if (ground == null && session.tool() == Tool.MOVE || carries()) ImGui.setMouseCursor(ImGuiMouseCursor.Hand);
        }
    }

    /** The open stretch of ground moved over the level; the cursor and a stroke under way stay on their spot. */
    private int scrollX(int pixels) { int moved = ground().scrollX(pixels); cellX -= moved; groundPage.scrolled(moved, 0); return moved; }
    private int scrollY(int pixels) { int moved = ground().scrollY(pixels); cellY -= moved; groundPage.scrolled(0, moved); return moved; }

    private boolean pointed() { return held == Held.STROKE || keyCursor || overCanvas; }

    /** Whether a press here would move what is marked. */
    private boolean carries() {
        var area = canvasOf().carriedArea();
        return area != null && canvasOf().tool() == Tool.SELECT && area.contains(cellX, cellY);
    }

    private boolean inside(int x, int y) { return x >= 0 && y >= 0 && x < canvasOf().width() && y < canvasOf().height(); }

    private void pointer(StudioPainter painter) {
        var target = canvasOf();
        var io = ImGui.getIO();
        float x = painter.unitX(io.getMousePosX()), y = painter.unitY(io.getMousePosY());
        boolean moved = x != pointerX || y != pointerY, shift = io.getKeyShift();
        pointerX = x;
        pointerY = y;
        if (moved && (overCanvas || held != Held.NONE)) keyCursor = false;
        if (held == Held.STROKE && ground() != null) follow(painter, x, y);
        int beforeX = cellX, beforeY = cellY;
        if (!keyCursor && heldKey == 0) { cellX = view.cellX(x); cellY = view.cellY(y); }
        if (held != Held.NONE) {
            if (!ImGui.isMouseDown(heldButton)) {
                if (held == Held.STROKE) kit.queue.accept(target::release);
                held = Held.NONE;
            } else if (held == Held.PAN) { view.pan(x - panX, y - panY); panX = x; panY = y; }
            else if (cellX != beforeX || cellY != beforeY || shift != heldShift) {
                heldShift = shift;
                int toX = cellX, toY = cellY;
                boolean secondary = heldButton == 1;
                kit.queue.accept(() -> target.drag(toX, toY, secondary, shift));
            }
            return;
        }
        if (!overCanvas || heldKey != 0 || original()) return;
        if (io.getMouseWheel() != 0) {
            view.zoom(io.getMouseWheel() > 0 ? 1 : -1, x, y);
            cellX = view.cellX(x);
            cellY = view.cellY(y);
        }
        for (int button = 0; button < 3; button++) if (ImGui.isMouseClicked(button)) {
            int px = cellX, py = cellY;
            if (button == 2 || button == 0 && ImGui.isKeyDown(ImGuiKey.Space)) { held = Held.PAN; panX = x; panY = y; }
            else if (io.getKeyAlt()) { kit.queue.accept(() -> target.pick(px, py)); return; }
            else {
                held = Held.STROKE;
                heldShift = shift;
                boolean secondary = button == 1;
                kit.queue.accept(() -> target.press(px, py, secondary, shift));
            }
            heldButton = button;
            return;
        }
    }

    /** The level moves along while a stroke is dragged past an edge of the canvas, faster the farther it goes. */
    private void follow(StudioPainter painter, float x, float y) {
        var area = painter.area();
        float right = Math.clamp(x - area.w(), 0, 24) / 2, left = Math.clamp(-x, 0, 24) / 2, down = Math.clamp(y - area.h(), 0, 24) / 2, up = Math.clamp(-y, 0, 24) / 2;
        if (right + left + down + up > 0) view.pan(left - right, up - down);
    }

    // ---------------------------------------------------------------- keys, run on the editor tick

    /** One editor tick: moves the pictures on and runs the shortcuts. Returns whether the studio is still open. */
    void update(InputHandler input) {
        kit.tick++;
        playTick++;
        if (workspace == null || !workspace.active()) return;
        var session = session();
        String typed = MenuInput.consumeText(input);
        chooseFirst();
        keyPeeks = look() != null && takesKeys() && !input.isAnyModifierDown() && input.isKeyDown(commands.key(GLFW_KEY_A));
        Path dropped = workspace.takeDropped();
        if (dropped != null && session != null) { open(dropped); return; }
        if (page == Page.LOOKS && session != null) looks.update();
        if (ground() != null) groundPage.update();
        if (takesKeys()) {
            if (session != null && page == Page.WORK && canvasOf() != null) keys(input, session, typed);
            else if (MenuInput.textKeyPressed(input, GLFW_KEY_ESCAPE)) back();
            else if (session != null && !sheets.open()) for (String id : page == Page.LOOKS ? new String[] {"sprite.import", "sprite.save_project"} : new String[] {"edit.undo", "edit.redo", "sprite.looks", "sprite.import", "sprite.save_project"})
                if (commands.offered(id) && commands.find(id).pressed(input) && commands.find(id).enabled().getAsBoolean()) { commands.find(id).run().run(); break; }
        }
        if (!workspace.active() || session() == null) return;
        var refusal = session().consumeRefusal();
        if (refusal != null) say(SpriteStudioText.refusal(refusal, look() != null));
        var unfit = ground() == null ? null : ground().consumeRefusal();
        if (unfit != null) say(SpriteStudioText.refusal(unfit));
    }

    /** Whether keys are shortcuts right now, and not letters being typed. */
    boolean takesKeys() { return !host.wantsTextInput() && !sheets.typing(); }

    private void keys(InputHandler input, SpriteStudioSession session, String typed) {
        var target = canvasOf();
        var ground = ground();
        if (heldKey != 0) {
            if (MenuInput.textKeyPressed(input, GLFW_KEY_ESCAPE)) { back(); return; }
            moveCursor(input);
            if (input.isKeyDown(heldKey)) target.drag(cellX, cellY, false, input.isShiftDown());
            else { target.release(); heldKey = 0; }
            return;
        }
        if (MenuInput.textKeyPressed(input, GLFW_KEY_ESCAPE)) { back(); return; }
        if (typed.contains("?") || MenuInput.textKeyPressed(input, GLFW_KEY_F1)) { help(); return; }
        if (sheets.open()) return;
        for (Command command : commands.all()) if (command.pressed(input)) {
            if (commands.outOfSight(command)) { outOfSight(); return; }
            if (command.enabled().getAsBoolean()) { command.run().run(); return; }
        }
        if (!input.isAnyModifierDown()) for (int digit = 0; digit <= 9; digit++)
            if (MenuInput.textKeyPressed(input, GLFW_KEY_0 + digit)) {
                if (ground != null) groundPage.digit(digit); else if (tab == Tab.BEHAVIOUR) outOfSight(); else chooseColor(digit);
                return;
            }
        if (tab == Tab.BEHAVIOUR) return;
        int dx = arrow(input, GLFW_KEY_RIGHT) - arrow(input, GLFW_KEY_LEFT), dy = arrow(input, GLFW_KEY_DOWN) - arrow(input, GLFW_KEY_UP);
        if ((dx != 0 || dy != 0) && (ground == null && input.isShiftDown() || target.carriedArea() != null)) { target.nudge(dx, dy); return; }
        moveCursor(input);
        if (!MenuInput.textKeyPressed(input, GLFW_KEY_ENTER) || input.isAnyModifierDown() && !input.isShiftDown()) return;
        if (target.floating()) { target.deselect(); return; }
        if (!keyCursor || held != Held.NONE) return;
        heldKey = GLFW_KEY_ENTER;
        target.press(cellX, cellY, false, input.isShiftDown());
    }

    /** Nothing may change that is not on show. */
    private void outOfSight() { say(text("editor.sprite_studio.toast.no_picture")); }

    private static int arrow(InputHandler input, int key) { return MenuInput.textKeyRepeated(input, key) ? 1 : 0; }

    private void moveCursor(InputHandler input) {
        int dx = arrow(input, GLFW_KEY_RIGHT) - arrow(input, GLFW_KEY_LEFT), dy = arrow(input, GLFW_KEY_DOWN) - arrow(input, GLFW_KEY_UP);
        if (dx == 0 && dy == 0) return;
        var target = canvasOf();
        if (!keyCursor && !(overCanvas && inside(cellX, cellY))) {
            // The mouse is elsewhere, so the cursor starts in the middle of what is on screen.
            cellX = view.cellX(canvasWidth / canvasUnit / 2);
            cellY = view.cellY(canvasHeight / canvasUnit / 2);
        }
        keyCursor = true;
        // Whole pieces of ground are aimed from cell to cell.
        int step = ground() != null && ground().byCell() ? GroundSession.CELL : 1;
        cellX = Math.clamp(cellX + dx * step, 0, target.width() - 1);
        cellY = Math.clamp(cellY + dy * step, 0, target.height() - 1);
        view.reveal(cellX, cellY);
    }

    /**
     * One level back: what a held button is doing is given up and things are put down first, then comes the page a list or a
     * tab was opened from. Leaving takes a button, so Esc never surprises.
     */
    private void back() {
        var session = session();
        if (sheets.open()) { sheets.close(); return; }
        if (ui.dismissPopup()) return;
        if (session == null) leave();
        else if (page != Page.WORK) { if (canLeavePage()) leavePage(); else leave(); }
        else if (held != Held.NONE || heldKey != 0) {
            // Letting go afterwards does nothing.
            if (held != Held.PAN) canvasOf().cancel();
            held = Held.NONE;
            heldKey = 0;
        }
        else if (colours.giveUp()) { }
        else if (ground() != null) { if (ground().carriedArea() != null) ground().deselect(); }
        else if (session.floating()) finishPendingEdits();
        else if (colours.blending()) colours.blendOff();
        else if (session.carriedArea() != null) session.deselect();
        else if (tab == Tab.BEHAVIOUR) tab(Tab.DRAW);
    }

    /** Whether a line or drag goes on in the drawing or the ground. */
    boolean stroking() {
        // The editor may ask before the studio has been drawn for the first time.
        if (workspace == null) return false;
        var session = session();
        var ground = ground();
        return session != null && session.stroking() || ground != null && ground.stroking();
    }

    void finishPendingEdits() {
        held = Held.NONE;
        heldKey = 0;
        var session = workspace == null ? null : workspace.session();
        if (session == null) return;
        session.settle();
        session.endChange();
        if (ground() != null) ground().settle();
    }

    private void leave() { finishPendingEdits(); workspace.deactivate(); }

    // ---------------------------------------------------------------- pages to choose from

    /** Whether the page that is open was opened from a sprite or the list of sprites; otherwise the way back is the level. */
    private boolean canLeavePage() {
        boolean sprites = look() != null || !session().shown().creations().isEmpty();
        return page == Page.LOOKS ? !workspace.looksFirst() : sprites;
    }

    private void leavePage() { page = Page.WORK; chooseFirst(); }

    /** Without a sprite to work on the studio is at the page that starts one, such as after undoing the first. */
    private void chooseFirst() { if (page == Page.WORK && session() != null && ground() == null && session().creation() == null) page = Page.START; }

    void openLook(String key) {
        workspace.openLook(key);
        page = Page.WORK;
        tab = Tab.DRAW;
        shownSprite = null;
        playing = session().creation().frames().size() > 1;
    }

    /** Has every pose drawn in the level's colours again. */
    void levelColors() {
        finishPendingEdits();
        session().change(look().inLevelColors(session().library()));
    }

    /** Shows the game's own picture for as long as {@code held}. */
    void peek(boolean held) { peeking = held; }

    /** Whether the game's own picture is on show instead of the creator's. */
    boolean original() {
        return look() != null && page == Page.WORK && !sheets.open() && (peeking || keyPeeks);
    }

    void makeProject() {
        workspace.makeProject(made -> {
            boolean fresh = made == Adoption.FRESH;
            enter();
            say(text(workspace.painting() ? fresh ? "editor.sprite_studio.ground.fresh" : "editor.sprite_studio.ground.ready"
                    : fresh ? "editor.sprite_studio.toast.fresh_project"
                    : made == Adoption.TRIMMED ? "editor.sprite_studio.toast.trimmed_project" : "editor.sprite_studio.toast.project"));
        });
    }

    // ---------------------------------------------------------------- pictures in and out

    /** Shows what a file would become, or says in plain words why it cannot be used. */
    void open(Path file) {
        try {
            boolean sprite = SpriteStudioFiles.isSprite(file);
            finishPendingEdits();
            sheets.bring(file, sprite);
            // Sprites join the project's own, whatever is open.
            if (sprite && look() != null) { workspace.openSprites(); leavePage(); }
        } catch (IOException | IllegalArgumentException unusable) {
            say(text("editor.sprite_studio.import.unusable"));
        }
    }

    void imported(String words) {
        sheets.close();
        page = Page.WORK;
        tab = Tab.DRAW;
        if (!words.isEmpty()) say(words);
    }

    /** In the computer's own window, or on the studio's page where there is none. */
    private void bring() {
        var request = FileDialogs.Request.at(FileDialogs.Kind.OPEN, SpriteStudioImports.usual(), true, text("editor.desktop.files.sprites"),
                List.of("png", SpriteFile.EXTENSION.substring(1)));
        if (!files.open(request, answer((path, replace) -> open(path), sheets::browse))) sheets.browse();
    }

    private void save(SpriteStudioFiles.Kind kind) {
        finishPendingEdits();
        Path usual = SpriteStudioFiles.suggest(session().creation().name(), kind).toAbsolutePath().normalize();
        String ending = usual.getFileName().toString().replaceFirst(".*\\.", "");
        var request = FileDialogs.Request.at(FileDialogs.Kind.SAVE, usual, true, text(kind == SpriteStudioFiles.Kind.SPRITE ? "editor.desktop.files.sprites" : "editor.desktop.files.pictures"), List.of(ending));
        if (!files.open(request, answer((path, replace) -> {
            try { saved(SpriteStudioFiles.save(session(), kind, path, replace)); }
            catch (FileAlreadyExistsException since) {
                // Somebody has made this file since the window closed, so nobody has been asked about it.
                askWhere(kind, path);
                sheets.wrong(text("editor.sprite_studio.save.taken"));
            }
            catch (IOException unusable) { say(text("editor.sprite_studio.save.failed")); }
        }, () -> askWhere(kind, usual)))) askWhere(kind, usual);
    }

    private FileDialogs.Answer answer(BiConsumer<Path, Boolean> use, Runnable page) {
        return new FileDialogs.Answer() {
            @Override public void chosen(Path path, boolean replace) { if (session() != null) use.accept(path, replace); }
            @Override public void none(FileDialogs.None why) { if (why == FileDialogs.None.FAILED && session() != null) page.run(); }
        };
    }

    private void saved(Path file) {
        say(text("editor.sprite_studio.toast.saved", Map.of("file", String.valueOf(file.getFileName()), "folder", String.valueOf(file.getParent().getFileName()))));
    }

    private void askWhere(SpriteStudioFiles.Kind kind, Path usual) {
        sheets.ask(switch (kind) {
            case PICTURE -> text("editor.sprite_studio.command.save_picture");
            case SHEET -> text("editor.sprite_studio.command.save_sheet");
            case SPRITE -> text("editor.sprite_studio.command.share");
        }, text("editor.action.save"), usual.toString(), SpriteStudioSheets.MAX_PATH, path -> {
            try {
                Path wanted = Path.of(path);
                if (wanted.getFileName() == null) return text("editor.sprite_studio.save.failed");
                saved(SpriteStudioFiles.save(session(), kind, wanted));
                return null;
            } catch (FileAlreadyExistsException taken) {
                return text("editor.sprite_studio.save.taken");
            } catch (IOException | InvalidPathException unusable) {
                return text("editor.sprite_studio.save.failed");
            }
        });
    }

    // ---------------------------------------------------------------- what the shared commands ask for

    SpriteStudioSheets sheets() { return sheets; }
    SpriteStudioWorkspace workspace() { return workspace; }
    SpriteStudioCommands commands() { return commands; }
    /** The name a level line's colours get when the sprite takes its own copy. */
    String paletteName() { return SpriteStudioText.paletteName(session().creation().name()); }
    /** What the canvas and its tools draw on. */
    private SpriteStudioCanvas canvasOf() { return ground() != null ? ground() : session(); }

    @Override public SpriteStudioSession session() { return workspace.session(); }
    @Override public SpriteStudioLook look() { return workspace.look(); }
    @Override public GroundSession ground() { return workspace.ground(); }
    @Override public void groundMode(GroundSession.Mode mode) {
        finishPendingEdits();
        ground().mode(mode);
        groundPage.restart();
    }
    @Override public SpriteStudioView view() { return view; }
    @Override public Tab tab() { return tab; }
    @Override public void tab(Tab next) {
        finishPendingEdits();
        colours.blendOff();
        tab = next == Tab.BEHAVIOUR && look() == null ? next : Tab.DRAW;
        page = Page.WORK;
        shownSprite = null;
    }
    @Override public boolean playing() { return playing; }
    @Override public void playing(boolean value) { playing = value; }
    /** Where the pointer or cursor is, or else in the middle. */
    @Override public void pasteOnGround() {
        boolean here = pointed();
        ground().paste(here ? cellX : view.middleX(), here ? cellY : view.middleY());
    }
    @Override public String keyName(int key) { return workspace.host().keyName(key); }
    /** What was said last, while it is on show. */
    String said() { return kit.tick < toastUntil ? toast : ""; }
    @Override public void say(String words) { toast = words; toastUntil = kit.tick + TOAST; }
    @Override public void tool(Tool tool) { canvasOf().tool(tool); }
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

    @Override public boolean canUndo() { return ground() != null ? ground().canUndo() : session().canUndo(); }
    @Override public boolean canRedo() { return ground() != null ? ground().canRedo() : session().canRedo(); }
    @Override public void undo() { if (ground() != null) ground().undo(); else step(session().undoTarget(), () -> { workspace.undo(); showChange(); }); }
    @Override public void redo() { if (ground() != null) ground().redo(); else step(session().redoTarget(), () -> { workspace.redo(); showChange(); }); }

    /** From the page that starts a sprite the history leads back to the sprite it changed, such as the last one after it was deleted. */
    private void showChange() { if (page == Page.START && session().creation() != null) page = Page.WORK; }

    /** Goes through the history; a sprite that stands in the level only leaves it when the creator says so. */
    private void step(CreationLibrary target, Runnable run) {
        var stranded = workspace.stranded(target);
        Runnable now = () -> {
            for (var creation : stranded) workspace.removeFromLevel(creation.id());
            run.run();
        };
        for (var creation : stranded.reversed()) {
            Runnable next = now;
            now = () -> askToDelete(creation, List.of(), next);
        }
        now.run();
    }

    @Override public void delete() {
        finishPendingEdits();
        var creation = session().creation();
        var users = session().library().usersOf(creation.id());
        if (workspace.placed(creation.id()) == 0 && users.isEmpty()) deleteNow();
        else askToDelete(creation, users, () -> { workspace.removeFromLevel(creation.id()); deleteNow(); });
    }

    private void deleteNow() {
        String name = session().creation().name();
        session().delete();
        say(UiMessages.text("editor.sprite_studio.toast.deleted", Map.of("name", name)));
    }

    /** Says which sprites use this one and how many of it stand in the level before it goes. */
    private void askToDelete(CreationDefinition creation, List<CreationDefinition> users, Runnable run) {
        String name = creation.name();
        int placed = workspace.placed(creation.id());
        var words = new ArrayList<String>();
        if (!users.isEmpty()) {
            // A long list says no more than its beginning.
            var named = new ArrayList<>(users.stream().limit(3).map(CreationDefinition::name).toList());
            if (users.size() > 3) named.add(text("editor.sprite_studio.delete.more", Map.of("count", users.size() - 3)));
            String names = ListFormatter.getInstance(UiMessages.locale()).format(named);
            words.add(text("editor.sprite_studio.delete.used", Map.of("names", names, "name", name, "count", users.size())));
        }
        if (placed > 0) words.add(text("editor.sprite_studio.delete.placed", Map.of("name", name, "count", placed)));
        if (workspace.locked(creation.id())) words.add(text("editor.sprite_studio.delete.locked"));
        sheets.question(text("editor.sprite_studio.delete.title", Map.of("name", name)), String.join(" ", words), Icon.DELETE,
                placed > 0 ? text("editor.sprite_studio.delete.yes") : text("editor.sprite_studio.command.delete"), run, text("editor.sprite_studio.delete.no"), () -> { });
    }

    /** Changes colours. When other sprites have the same ones, the creator says first which sprites are meant. */
    void recolour(Runnable edit) {
        var others = session().sharers();
        if (others.isEmpty()) { edit.run(); return; }
        var count = Map.of("count", others.size());
        boolean separate = session().canSeparate();
        sheets.question(text("editor.sprite_studio.shared.title"), separate ? text("editor.sprite_studio.shared.text", count) : text("editor.sprite_studio.shared.full", count), Icon.COLORS,
                text("editor.sprite_studio.shared.all"), () -> { session().changeTogether(); edit.run(); session().endChange(); },
                separate ? text("editor.sprite_studio.shared.only") : text("editor.sprite_studio.shared.leave"), () -> { if (separate) session().changeSeparately(paletteName(), edit); });
    }

    @Override public void newSprite() { finishPendingEdits(); page = Page.START; }
    /** Shows or hides the panel with the sprites; from a look it goes back to them. */
    @Override public void gallery() {
        if (look() == null) { memory.gallery(!memory.gallery()); return; }
        workspace.openSprites();
        shownSprite = null;
        leavePage();
    }
    @Override public void help() { finishPendingEdits(); sheets.help(); }

    @Override public boolean has(SpriteStudioCommands.Extra extra) { return true; }
    @Override public void run(SpriteStudioCommands.Extra extra) {
        switch (extra) {
            case LOOKS -> { finishPendingEdits(); workspace.openSprites(); page = Page.LOOKS; }
            case IMPORT -> { finishPendingEdits(); bring(); }
            case SAVE_PICTURE -> save(SpriteStudioFiles.Kind.PICTURE);
            case SAVE_SHEET -> save(SpriteStudioFiles.Kind.SHEET);
            case SHARE -> save(SpriteStudioFiles.Kind.SPRITE);
            case SAVE_PROJECT -> { finishPendingEdits(); workspace.host().saveProject(); }
        }
    }

    void started(CreationDefinition created, String words) {
        if (created == null) return;
        page = Page.WORK;
        tab = Tab.DRAW;
        if (!words.isEmpty()) say(words);
    }

    @Override public void close() { kit.close(); }
}
