package com.openggf.editor.desktop;

import com.openggf.editor.canvas.CanvasText;
import com.openggf.editor.canvas.EditorReach;
import com.openggf.editor.properties.ObjectPropertyText;
import com.openggf.editor.EditorCollisionPath;
import com.openggf.editor.EditorCommandPalette;
import com.openggf.editor.EditorFocusRegion;
import com.openggf.editor.EditorHierarchyDepth;
import com.openggf.editor.EditorInputHandler.Action;
import com.openggf.editor.EditorSpawnEditMode;
import com.openggf.editor.EditorStockObjectPalette;
import com.openggf.editor.LevelEditorController;
import com.openggf.editor.hud.SpriteStudioPictures.Icon;
import com.openggf.editor.hud.EditorCanvasInfo;
import com.openggf.editor.hud.EditorHudLayout.Rect;
import com.openggf.editor.sprite.SpriteStudioWorkspace;
import com.openggf.editor.terrain.GroundBrush;
import com.openggf.level.Block;
import com.openggf.level.Chunk;
import com.openggf.level.ChunkDesc;
import com.openggf.level.MutableLevel;
import com.openggf.level.PatternDesc;
import com.openggf.level.objects.ObjectSpawn;
import com.openggf.level.objects.authored.AuthoredObjectProperties;
import com.openggf.i18n.UiMessages;
import imgui.ImDrawList;
import imgui.ImGui;
import imgui.ImGuiViewport;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiDir;
import imgui.flag.ImGuiDockNodeFlags;
import imgui.flag.ImGuiKey;
import imgui.flag.ImGuiMouseButton;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImInt;
import imgui.type.ImString;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import static com.openggf.i18n.UiMessages.text;

/**
 * Builds the editor's window-resolution chrome each frame: menu bar, toolbar, docked library
 * and inspector panels, status bar and command palette. Every edit goes through the existing
 * {@link LevelEditorController} and {@link Action} dispatch, so undo, persistence and
 * validation are unchanged. Returns the free canvas area the game viewport should occupy.
 */
public final class EditorChromeShell implements AutoCloseable {
    /**
     * Inputs the shell reads each frame; the engine owns all of them. The commands are in the engine's
     * groups: files and projects, ways to play, and the other workspaces. The studio is null without custom sprites.
     */
    public record Frame(LevelEditorController controller, Consumer<Action> dispatch, SpriteStudioWorkspace studio,
                        List<EditorCommandPalette.HostCommand> projects, List<EditorCommandPalette.HostCommand> playtests,
                        List<EditorCommandPalette.HostCommand> workspaces, Game game) {
    }

    /**
     * Where the level is drawn, in window coordinates. {@code fills}: over the whole canvas, at {@code pixel} window
     * units for each of its pixels at zoom 1; otherwise in a picture of the game's own size, scaled to fit.
     */
    record Game(float x, float y, float width, float height, boolean fills, float pixel) {
        float right() { return x + width; }
        float bottom() { return y + height; }
        private float unit(LevelEditorController controller, com.openggf.camera.Camera camera) {
            return (fills ? pixel : width / camera.getWidth()) * controller.canvasView().zoom();
        }
    }

    /** Canvas area in window coordinates with a top-left origin. */
    public record Area(float x, float y, float width, float height) {
    }

    private static final float TOOLBAR_PADDING = 8f, TOOLBAR_ROW = 30f;
    private static final float STATUS_HEIGHT = 28f;
    /** The strip under the level that says what is on show; none when the level has the window to itself. */
    static final float CAPTION = 26f;
    private static final String LIBRARY = "library", INSPECTOR = "inspector";
    private static final int FIXED_WINDOW = ImGuiWindowFlags.NoDecoration | ImGuiWindowFlags.NoMove
            | ImGuiWindowFlags.NoDocking | ImGuiWindowFlags.NoSavedSettings
            | ImGuiWindowFlags.NoBringToFrontOnFocus | ImGuiWindowFlags.NoNavFocus;

    private final EditorChromeHost host;
    private Ui ui;
    private float toolbarHeight = 46f;
    private final EditorTileAtlas atlas = new EditorTileAtlas();
    private final EditorTileAtlas ghostAtlas = new EditorTileAtlas();
    private final com.openggf.editor.render.EditorObjectPreviewCache objectArt = new com.openggf.editor.render.EditorObjectPreviewCache();
    private final SpriteLibrary sprites;
    private final StampLibrary stamps;
    private final OverviewPanel overview;
    private final DesktopMemory memory;
    /** The library lists stamps instead of blocks or objects, until the creator goes on with something else. */
    private boolean showStamps;
    private EditorSpawnEditMode stampsOver;
    private boolean showInternalObjects;
    private String revealedObjectSelection;

    private final ImString filter = new ImString(32);
    private final ImString commandFilter = new ImString(64);
    private final float[] thumbnailSize = {64f};
    private java.util.function.Consumer<Runnable> edits = Runnable::run;
    public void setEditDispatcher(java.util.function.Consumer<Runnable> dispatcher) {
        edits = java.util.Objects.requireNonNull(dispatcher);
        sprites.edits(dispatcher);
        stamps.edits(dispatcher);
    }

    SpriteLibrary sprites() { return sprites; }

    /** One editor tick. */
    void tick(LevelEditorController controller) {
        sprites.tick();
        overview.tick(controller);
    }

    /** Shows the whole level, or puts it away when it is in sight. */
    boolean showOverview(LevelEditorController controller) {
        boolean alone = levelAlone(controller);
        if (alone) controller.canvasView().toggleFullView();
        memory.overview(alone || !memory.overview() || !overview.inSight());
        overview.forward();
        return true;
    }

    /** Turns the library to the stamps. */
    boolean showStamps() { showStamps = true; stampsOver = null; filter.set(""); return true; }
    private float toolbarRight;
    private boolean toolbarStart;
    private boolean resetLayout;
    /** The level alone below the menus, and until when the words that say how to get back are shown. */
    private boolean bare;
    private long bareWords;
    final TourCard tour;
    private boolean commandPaletteFocus;
    private boolean commandPaletteOpen;
    private int patternPaletteLine;
    private int paletteEditLine = 1, paletteEditColor;
    private Area canvas = new Area(0, 0, 1, 1);

    public EditorChromeShell(EditorChromeHost host) { this(host, new DesktopMemory(null)); }

    EditorChromeShell(EditorChromeHost host, DesktopMemory memory) {
        this.host = host;
        this.memory = memory;
        sprites = new SpriteLibrary(host);
        tour = new TourCard(host, sprites.kit());
        stamps = new StampLibrary(sprites.kit());
        overview = new OverviewPanel(sprites.kit());
    }

    public Area draw(Frame frame) {
        ui = host.ui();
        LevelEditorController controller = frame.controller();
        MutableLevel level = controller.currentLevel();
        Integer patternRaw = controller.selectedPatternRaw();
        if (patternRaw != null) patternPaletteLine = (patternRaw >> 13) & 3;
        atlas.refresh(level, patternPaletteLine);
        objectArt.refresh(level, controller.objectPaletteOrNull());
        stamps.refresh(level, atlas.version());

        ImGui.pushFont(host.bodyFont(), EditorChromeHost.BODY_SIZE);
        try {
            float menuHeight = drawMenuBar(frame);
            ImGuiViewport viewport = ImGui.getMainViewport();
            float x = viewport.getPosX(), y = viewport.getPosY() + menuHeight;
            float width = viewport.getSizeX(), height = viewport.getSizeY() - menuHeight;
            boolean alone = levelAlone(controller);
            if (alone && !bare) bareWords = System.nanoTime() + 4_000_000_000L;
            bare = alone;
            if (alone) {
                canvas = new Area(x, y, width, height);
                overview.away();
            } else {
                drawToolbar(frame, x, y, width);
                drawStatusBar(frame, x, y + height - STATUS_HEIGHT, width);
                drawDockspace(x, y + toolbarHeight, width, height - toolbarHeight - STATUS_HEIGHT);
                drawLibrary(frame, level);
                if (!memory.overview()) overview.away();
                else if (!overview.draw(controller, edits)) memory.overview(false);
                drawInspector(frame, level);
            }
            drawCanvasFrame(frame);
            drawLimits(frame);
            drawTour(controller, alone);
            drawCommandPalette(frame);
        } finally {
            ImGui.popFont();
        }
        return canvas;
    }

    /** Whether the creator asked for the level without the panels. Blocks and chunks are edited in those panels. */
    static boolean levelAlone(LevelEditorController controller) {
        return controller.canvasView().fullView() && controller.depth() == EditorHierarchyDepth.WORLD;
    }

    private void drawTour(LevelEditorController controller, boolean alone) {
        var projects = controller.projects();
        var mode = controller.spawnEditMode();
        tour.draw(projects == null ? null : projects.tour(), canvas, alone, mode == EditorSpawnEditMode.TILES, mode == EditorSpawnEditMode.OBJECTS, commandPaletteOpen, edits);
    }

    /** The room the panels leave for the level. */
    Area canvas() { return canvas; }

    // ---------------------------------------------------------------- menu bar

    private float drawMenuBar(Frame frame) {
        LevelEditorController controller = frame.controller();
        float height = 0;
        if (ImGui.beginMainMenuBar()) {
            height = ImGui.getWindowHeight();
            if (ui.beginMenu(text("editor.stageplay_menu_presentation.file_1axlo"))) {
                action(frame, EditorIcons.SAVE, Action.SAVE, true);
                action(frame, EditorIcons.DOWNLOAD, Action.EXPORT, true);
                ImGui.separator();
                for (var command : frame.projects()) {
                    if (startsGroup(command)) ImGui.separator();
                    if (ui.menuItem(command.label(), command.shortcut())) command.action().run();
                }
                ImGui.endMenu();
            }
            if (ui.beginMenu(text("editor.menu.group.edit"))) {
                action(frame, EditorIcons.UNDO, Action.UNDO, controller.hasUndoHistory());
                action(frame, EditorIcons.REDO, Action.REDO, controller.hasRedoHistory());
                ImGui.separator();
                action(frame, EditorIcons.PIPETTE, Action.PERFORM_EYEDROP, true);
                action(frame, EditorIcons.ERASER, Action.ERASE_SELECTION, true);
                ImGui.separator();
                action(frame, EditorIcons.COPY, Action.SAVE_STAMP, true);
                action(frame, EditorIcons.CLIPBOARD, Action.PLACE_STAMP, true);
                ImGui.separator();
                action(frame, EditorIcons.LOCK, Action.TOGGLE_LOCK, true);
                ImGui.separator();
                if (ui.menuItem(EditorIcons.SEARCH, text("editor.menu.main.all_commands"), "F1")) openCommandPalette();
                ImGui.endMenu();
            }
            if (!ui.beginMenu(text("editor.menu.group.view"))) sprites.kit().mark("menu-view");
            else {
                if (ui.menuItem("", label(Action.TOGGLE_COLLISION_OVERLAY), "C", controller.isCollisionOverlayEnabled(), true))
                    frame.dispatch().accept(Action.TOGGLE_COLLISION_OVERLAY);
                if (ui.menuItem("", text("editor.desktop.collision_path_b"), "P", controller.collisionPath() == EditorCollisionPath.SECONDARY, true))
                    frame.dispatch().accept(Action.TOGGLE_COLLISION_PATH);
                ImGui.separator();
                if (ui.menuItem("", text("editor.desktop.foreground_layer"), "L", controller.activeLayer() == 0, true) && controller.activeLayer() != 0)
                    frame.dispatch().accept(Action.TOGGLE_LAYER);
                if (ui.menuItem("", text("editor.desktop.background_layer"), "L", controller.activeLayer() != 0, true) && controller.activeLayer() == 0)
                    frame.dispatch().accept(Action.TOGGLE_LAYER);
                ImGui.separator();
                for (var kind : EditorReach.Kind.values()) shown(frame, kind);
                action(frame, "", Action.BRING_EVERYTHING_BACK, controller.reach().limited());
                ImGui.separator();
                action(frame, "", Action.ZOOM_IN, true);
                action(frame, "", Action.ZOOM_OUT, true);
                action(frame, "", Action.RESET_CANVAS_ZOOM, true);
                ImGui.separator();
                action(frame, "", Action.TOGGLE_FULL_VIEW, true);
                if (ui.menuItem("", label(Action.SHOW_OVERVIEW), EditorCommandPalette.descriptor(Action.SHOW_OVERVIEW).shortcut(), memory.overview(), true))
                    edits.accept(() -> showOverview(controller));
                sprites.kit().mark("show-overview");
                if (ui.menuItem(text("editor.desktop.reset_layout"), "")) {
                    resetLayout = true;
                    memory.overview(true);
                }
                sprites.kit().mark("reset-layout");
                ImGui.endMenu();
            }
            if (!frame.workspaces().isEmpty()) {
                float left = ImGui.getCursorScreenPosX(), top = ImGui.getWindowPosY();
                if (ui.beginMenu(text("editor.desktop.workspaces"))) {
                    for (var command : frame.workspaces()) if (ui.menuItem(command.label(), command.shortcut())) command.action().run();
                    ImGui.endMenu();
                }
                tour.mark(TourCard.Spot.WORKSPACES, left, top + 2, ImGui.getCursorScreenPosX(), top + height - 2);
            }
            if (ui.beginMenu(text("editor.editor_hud.playtest_w5m8km"))) {
                for (var command : frame.playtests())
                    if (ui.menuItem(EditorIcons.PLAY, command.label(), command.shortcut())) command.action().run();
                if (controller.projects() != null) {
                    var trail = controller.projects().playtestTrail();
                    ImGui.separator();
                    if (ui.menuItem(text(trail.isVisible() ? "editor.welcome.trail.toggle_on" : "editor.welcome.trail.toggle_off"), "")) trail.toggleVisible();
                    if (ui.menuItem("", text("editor.welcome.trail.clear"), "", false, !trail.isEmpty())) trail.clear();
                }
                ImGui.endMenu();
            }
            if (!ui.beginMenu(text("editor.desktop.help"))) sprites.kit().mark("menu-help");
            else {
                if (ui.menuItem(text("editor.menu.main.all_commands"), "F1")) openCommandPalette();
                if (controller.projects() != null) {
                    ImGui.separator();
                    tour.menu(controller.projects().tour(), edits);
                    sprites.kit().mark("tour.replay");
                }
                ImGui.endMenu();
            }
            String state = controller.isModified() ? text("menu.mods.merge.unsaved_changes") : text("editor.editor_hud_painter.saved_1bfcyv");
            ImGui.setCursorPosX(Math.max(ImGui.getCursorPosX(), ImGui.getWindowWidth() - ui.width(state) - 38));
            ImGui.textColored(controller.isModified() ? EditorChromeTheme.UNSAVED : EditorChromeTheme.SAVED,
                    controller.isModified() ? EditorIcons.CIRCLE_DOT : EditorIcons.CIRCLE_CHECK);
            ImGui.sameLine();
            ui.dim(state);
            ImGui.endMainMenuBar();
        }
        return height;
    }

    /** Whether a project command begins a new part of the long file menu: sharing, the level, campaigns, bringing things in, other levels, leaving. */
    private static boolean startsGroup(EditorCommandPalette.HostCommand command) {
        return List.of(text("share.menu.command"), text("editor.editor_project_workspace.level_properties_j6i9nz"), text("editor.editor_project_workspace.campaign_levels_jo1x7j"),
                text("editor.editor_project_workspace.import_art_1w396dk"), text("editor.welcome.new.title"),
                text("editor.editor_project_workspace.close_project_qnwtld")).contains(command.label());
    }

    /** What the engine calls an action, in the language on screen. */
    private static String label(Action action) { return EditorCommandPalette.descriptor(action).label(); }

    private void action(Frame frame, String icon, Action action, boolean enabled) {
        if (ui.menuItem(icon, label(action), EditorCommandPalette.descriptor(action).shortcut(), false, enabled))
            frame.dispatch().accept(action);
    }

    /** What the level view shows of one kind of thing; the level itself keeps all of it. */
    private void shown(Frame frame, EditorReach.Kind kind) {
        var controller = frame.controller();
        if (kind == EditorReach.Kind.MARKS && controller.levelMarks() == null) return;
        if (ui.menuItem("", switch (kind) {
            case OBJECTS -> text("editor.editor_hud.objects_2z9is");
            case RINGS -> text("editor.editor_hud.rings_1b0ieb");
            case MARKS -> text("editor.canvas.wheel.marks");
        }, "", controller.reach().shows(kind), true)) frame.dispatch().accept(switch (kind) {
            case OBJECTS -> Action.SHOW_OR_HIDE_OBJECTS;
            case RINGS -> Action.SHOW_OR_HIDE_RINGS;
            case MARKS -> Action.SHOW_OR_HIDE_MARKS;
        });
        sprites.kit().mark("shown-" + kind);
    }

    /** The action's name, with its key when it has one. */
    private static String withKey(Action action) { return withKey(label(action), EditorCommandPalette.descriptor(action).shortcut()); }
    private static String withKey(String label, String key) { return key.isEmpty() ? label : label + "  (" + key + ")"; }

    private void flowAction(Frame frame, Action action) {
        if (ui.flowButton(withKey(action))) frame.dispatch().accept(action);
    }

    // ---------------------------------------------------------------- toolbar

    private void drawToolbar(Frame frame, float x, float y, float width) {
        LevelEditorController controller = frame.controller();
        ImGui.setNextWindowPos(x, y);
        ImGui.setNextWindowSize(width, toolbarHeight);
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 12, TOOLBAR_PADDING);
        ImGui.pushStyleColor(ImGuiCol.WindowBg, EditorChromeTheme.rgba(0x12141A, 1f));
        if (ImGui.begin("##toolbar", FIXED_WINDOW)) {
            ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, 8, TOOLBAR_ROW - ImGui.getFrameHeight());
            String playtest = text("editor.editor_hud.playtest_w5m8km");
            String share = text("share.menu.command");
            var sharing = frame.projects().stream().filter(command -> command.label().equals(share)).findFirst();
            float side = ImGui.getFrameHeight(), buttons = 3 * (side + 6) + 4 + ui.buttonWidth(EditorIcons.PLAY, playtest) + (sharing.isEmpty() ? 0 : side + 6);
            float right = ImGui.getWindowWidth() - 12;
            // The buttons keep the right end of the first row; the groups wrap in front of them.
            ImGui.setCursorPos(right - buttons, TOOLBAR_PADDING);
            ImGui.beginDisabled(!controller.hasUndoHistory());
            if (iconButton(EditorIcons.UNDO, withKey(Action.UNDO))) frame.dispatch().accept(Action.UNDO);
            ImGui.endDisabled();
            ImGui.sameLine(0, 6);
            ImGui.beginDisabled(!controller.hasRedoHistory());
            if (iconButton(EditorIcons.REDO, withKey(Action.REDO))) frame.dispatch().accept(Action.REDO);
            sprites.kit().mark("redo");
            ImGui.endDisabled();
            ImGui.sameLine(0, 6);
            if (iconButton(EditorIcons.SAVE, withKey(Action.SAVE))) frame.dispatch().accept(Action.SAVE);
            tour.mark(TourCard.Spot.SAVE);
            if (sharing.isPresent()) {
                ImGui.sameLine(0, 6);
                if (iconButton(EditorIcons.SHARE, share)) sharing.get().action().run();
                tour.mark(TourCard.Spot.SHARE);
            }
            ImGui.sameLine(0, 10);
            primary();
            boolean play = ui.button(EditorIcons.PLAY, playtest, 0);
            tour.mark(TourCard.Spot.PLAY);
            ImGui.popStyleColor(4);
            if (!frame.playtests().isEmpty()) {
                ui.tooltip(frame.playtests().getFirst().label());
                if (play) frame.playtests().getFirst().action().run();
            }

            ImGui.setCursorPos(12, TOOLBAR_PADDING);
            toolbarRight = ImGui.getWindowPosX() + right - buttons - 14;
            toolbarStart = true;
            breadcrumb(frame);
            var mode = controller.spawnEditMode();
            String terrain = text("editor.editor_hud.terrain_3zm3o5"), objects = text("editor.editor_hud.objects_2z9is"), rings = text("editor.editor_hud.rings_1b0ieb");
            String ground = text("editor.ground.name");
            boolean drawsGround = controller.groundBrush().active();
            group(text("editor.editor_hud.mode_1firn"), terrain, ground, objects, rings);
            segment(terrain, mode == EditorSpawnEditMode.TILES && !drawsGround, () -> {
                if (drawsGround) frame.dispatch().accept(Action.TOGGLE_GROUND_BRUSH); else edits.accept(() -> controller.setSpawnEditMode(EditorSpawnEditMode.TILES));
            });
            tour.mark(TourCard.Spot.TERRAIN);
            segment(ground, drawsGround, () -> frame.dispatch().accept(Action.TOGGLE_GROUND_BRUSH));
            sprites.kit().mark("ground-brush");
            ui.tooltip(withKey(Action.TOGGLE_GROUND_BRUSH));
            segment(objects, mode == EditorSpawnEditMode.OBJECTS, () -> edits.accept(() -> controller.setSpawnEditMode(EditorSpawnEditMode.OBJECTS)));
            tour.mark(TourCard.Spot.OBJECTS);
            segment(rings, mode == EditorSpawnEditMode.RINGS, () -> edits.accept(() -> controller.setSpawnEditMode(EditorSpawnEditMode.RINGS)));
            String front = text("editor.editor_hud_painter.fg_1q9"), back = text("editor.editor_hud_painter.bg_1mt");
            group(text("editor.editor_hud.layer_17kv1t"), front, back);
            segment(front, controller.activeLayer() == 0, () -> { if (controller.activeLayer() != 0) frame.dispatch().accept(Action.TOGGLE_LAYER); });
            segment(back, controller.activeLayer() != 0, () -> { if (controller.activeLayer() == 0) frame.dispatch().accept(Action.TOGGLE_LAYER); });
            String collision = text("editor.editor_hud.collision_1scywwi");
            String path = text("editor.editor_hud.path_1h5qd") + (controller.collisionPath() == EditorCollisionPath.PRIMARY ? " A" : " B");
            group("", EditorIcons.EYE + "  " + collision, path);
            segment(controller.isCollisionOverlayEnabled() ? EditorIcons.EYE : EditorIcons.EYE_OFF, collision,
                    controller.isCollisionOverlayEnabled(), () -> frame.dispatch().accept(Action.TOGGLE_COLLISION_OVERLAY));
            segment(path, false, () -> frame.dispatch().accept(Action.TOGGLE_COLLISION_PATH));
            // The next frame makes room for as many rows as the words of this language took.
            toolbarHeight = ImGui.getItemRectMaxY() - ImGui.getWindowPosY() + TOOLBAR_PADDING;
            ImGui.popStyleVar();
        }
        ImGui.end();
        ImGui.popStyleColor();
        ImGui.popStyleVar();
    }

    /** Colours of the one button that matters most; pop four. */
    static void primary() {
        ImGui.pushStyleColor(ImGuiCol.Button, EditorChromeTheme.ACCENT);
        ImGui.pushStyleColor(ImGuiCol.ButtonHovered, EditorChromeTheme.rgba(0x6AAEFF, 1f));
        ImGui.pushStyleColor(ImGuiCol.ButtonActive, EditorChromeTheme.rgba(0x3A86EB, 1f));
        ImGui.pushStyleColor(ImGuiCol.Text, EditorChromeTheme.rgba(0x0B1220, 1f));
    }

    /** Starts a group of toolbar buttons: after a divider on this row, or on a new one when it is too wide. */
    private void group(String caption, String... labels) {
        float width = caption.isEmpty() ? 0 : ui.width(caption) + 8;
        for (String label : labels) width += ui.buttonWidth(label) + 4;
        if (ImGui.getItemRectMaxX() + 29 + width <= toolbarRight) toolbarDivider();
        else {
            ImGui.setCursorPosX(12);
            ImGui.alignTextToFramePadding();
            ImGui.dummy(0, ImGui.getFrameHeight());
            ImGui.sameLine(0, 0);
        }
        if (caption.isEmpty()) return;
        ui.dim(caption);
        ImGui.sameLine();
    }

    private void breadcrumb(Frame frame) {
        LevelEditorController controller = frame.controller();
        EditorHierarchyDepth depth = controller.depth();
        Integer block = controller.selection().selectedBlock();
        Integer chunk = controller.selection().selectedChunk();
        crumb(EditorIcons.MAP, text("editor.editor_hud_painter.world_1dvecy"), depth == EditorHierarchyDepth.WORLD, () -> {
            // Dispatched actions run at the next editor tick, so queue one step per level.
            for (int level = controller.depth().ordinal(); level > 0; level--) frame.dispatch().accept(Action.ASCEND);
        });
        if (depth != EditorHierarchyDepth.WORLD) {
            separatorChevron();
            crumb(EditorIcons.BOX, block(block), depth == EditorHierarchyDepth.BLOCK, () -> {
                if (controller.depth() == EditorHierarchyDepth.CHUNK) frame.dispatch().accept(Action.ASCEND);
            });
        }
        if (depth == EditorHierarchyDepth.CHUNK) {
            separatorChevron();
            crumb(EditorIcons.GRID_2X2, chunk(chunk), true, () -> { });
        }
    }

    private static String block(Integer index) { return text("editor.editor_hud_painter.block_qem7ee", Map.of("value0", hex(index))); }
    private static String chunk(Integer index) { return text("editor.editor_hud_painter.chunk_7hhbti", Map.of("value0", hex(index))); }
    private static String pattern(Integer index) { return text("editor.editor_hud_painter.pattern_1ia19oz", Map.of("value0", hex(index))); }

    private void crumb(String icon, String label, boolean current, Runnable action) {
        if (toolbarStart) toolbarStart = false; else ImGui.sameLine();
        ImGui.pushStyleColor(ImGuiCol.Button, 0);
        if (current) ImGui.pushStyleColor(ImGuiCol.Text, EditorChromeTheme.rgba(0xFFFFFF, 1f));
        else ImGui.pushStyleColor(ImGuiCol.Text, EditorChromeTheme.TEXT_DIM);
        if (ui.button(icon, label, 0) && !current) action.run();
        ImGui.popStyleColor(2);
    }

    private static void separatorChevron() {
        ImGui.sameLine(0, 2);
        ImGui.alignTextToFramePadding();
        ImGui.textDisabled(EditorIcons.CHEVRON_RIGHT);
    }

    private static void toolbarDivider() {
        ImGui.sameLine(0, 14);
        float cx = ImGui.getCursorScreenPosX(), cy = ImGui.getCursorScreenPosY();
        ImGui.getWindowDrawList().addLine(cx, cy + 4, cx, cy + ImGui.getFrameHeight() - 4, EditorChromeTheme.GRID_LINE);
        ImGui.dummy(1, ImGui.getFrameHeight());
        ImGui.sameLine(0, 14);
        ImGui.alignTextToFramePadding();
    }

    private void segment(String label, boolean active, Runnable action) { segment("", label, active, action); }

    private void segment(String icon, String label, boolean active, Runnable action) {
        ImGui.sameLine(0, 4);
        if (active) {
            ImGui.pushStyleColor(ImGuiCol.Button, EditorChromeTheme.rgba(0x4C9AFF, 0.22f));
            ImGui.pushStyleColor(ImGuiCol.Text, EditorChromeTheme.rgba(0xBFDBFF, 1f));
        } else {
            ImGui.pushStyleColor(ImGuiCol.Button, EditorChromeTheme.rgba(0x232731, 1f));
            ImGui.pushStyleColor(ImGuiCol.Text, EditorChromeTheme.rgba(0xC4CAD6, 1f));
        }
        if (ui.button(icon, label, 0)) action.run();
        ImGui.popStyleColor(2);
    }

    private boolean iconButton(String icon, String tooltip) {
        boolean pressed = ImGui.button(icon, ImGui.getFrameHeight(), ImGui.getFrameHeight());
        ui.tooltip(tooltip);
        return pressed;
    }

    // ---------------------------------------------------------------- dockspace

    private void drawDockspace(float x, float y, float width, float height) {
        ImGui.setNextWindowPos(x, y);
        ImGui.setNextWindowSize(width, height);
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0, 0);
        ImGui.begin("##dockhost", FIXED_WINDOW | ImGuiWindowFlags.NoBackground);
        ImGui.popStyleVar();
        int dockId = ImGui.getID("EditorDock");
        if (resetLayout || !EditorChromeHost.hasPanels(dockId)) {
            imgui.internal.ImGui.dockBuilderRemoveNode(dockId);
            imgui.internal.ImGui.dockBuilderAddNode(dockId, imgui.internal.flag.ImGuiDockNodeFlags.DockSpace);
            imgui.internal.ImGui.dockBuilderSetNodeSize(dockId, width, height);
            ImInt left = new ImInt(), rest = new ImInt(), right = new ImInt(), center = new ImInt(), below = new ImInt(), above = new ImInt();
            imgui.internal.ImGui.dockBuilderSplitNode(dockId, ImGuiDir.Left, Math.min(0.3f, 330f / width), left, rest);
            imgui.internal.ImGui.dockBuilderSplitNode(rest.get(), ImGuiDir.Right,
                    Math.min(0.35f, 340f / Math.max(1f, width - 330f)), right, center);
            imgui.internal.ImGui.dockBuilderSplitNode(left.get(), ImGuiDir.Down, Math.min(.42f, 218f / height), below, above);
            imgui.internal.ImGui.dockBuilderDockWindow("###" + LIBRARY, above.get());
            imgui.internal.ImGui.dockBuilderDockWindow("###" + OverviewPanel.ID, below.get());
            imgui.internal.ImGui.dockBuilderDockWindow("###" + INSPECTOR, right.get());
            imgui.internal.ImGui.dockBuilderFinish(dockId);
            resetLayout = false;
        }
        // The tab of the whole level has its own cross; one more at the far end would say the same.
        ImGui.dockSpace(dockId, 0, 0, ImGuiDockNodeFlags.PassthruCentralNode | imgui.internal.flag.ImGuiDockNodeFlags.NoCloseButton);
        // Whatever the panels leave, wherever the creator has put them.
        var middle = imgui.internal.ImGui.dockBuilderGetCentralNode(dockId);
        canvas = middle != null && middle.isValidPtr() && middle.getSizeX() > 0 ? new Area(middle.getPosX(), middle.getPosY(), middle.getSizeX(), middle.getSizeY())
                : new Area(x, y, width, height);
        ImGui.end();
    }

    // ---------------------------------------------------------------- canvas

    private void drawCanvasFrame(Frame frame) {
        ImDrawList draw = ImGui.getBackgroundDrawList();
        float cx = canvas.x(), cy = canvas.y(), cw = canvas.width(), ch = canvas.height();
        var game = frame.game();
        int bg = EditorChromeTheme.CANVAS_BG;
        // Fill only what lies around the level; ImGui draws after the game, never over it.
        draw.addRectFilled(cx, cy, cx + cw, game.y(), bg);
        draw.addRectFilled(cx, game.bottom(), cx + cw, cy + ch, bg);
        draw.addRectFilled(cx, game.y(), game.x(), game.bottom(), bg);
        draw.addRectFilled(game.right(), game.y(), cx + cw, game.bottom(), bg);
        LevelEditorController controller = frame.controller();
        if (game.fills()) outsideLevel(frame, draw);
        else draw.addRect(game.x() - 1, game.y() - 1, game.right() + 1, game.bottom() + 1, EditorChromeTheme.GRID_LINE);
        drawPlacementScene(frame, draw);
        drawRegionGhost(frame, draw);
        drawGroundBrush(frame, draw);
        drawTrail(frame, draw);
        if (bare) { wayBack(draw); return; }
        String caption = switch (controller.depth()) {
            case WORLD -> text("editor.editor_hud_painter.world_1dvecy");
            case BLOCK -> block(controller.selection().selectedBlock());
            case CHUNK -> block(controller.selection().selectedBlock()) + "  /  " + chunk(controller.selection().selectedChunk());
        };
        float line = game.fills() ? game.bottom() + 5 : game.bottom() + 6, left = game.fills() ? game.x() + 12 : game.x();
        String help = help(controller), zoom = text("editor.desktop.zoom_hint", Map.of("zoom", controller.canvasView().zoomLabel()));
        String words = help.isEmpty() ? caption : caption + "      " + help;
        float room = Math.max(1, game.right() - left - 12), wide = ui.width(words);
        // What to do comes first; how to zoom only stands beside it.
        ui.at(draw, left, line, room, help.isEmpty() ? EditorChromeTheme.TEXT_DIM : EditorChromeTheme.rgba(0xC4CAD6, 1), words);
        if (wide + 24 + ui.width(zoom) <= room) ui.at(draw, left + room - ui.width(zoom), line, room, EditorChromeTheme.TEXT_DIM, zoom);
    }

    /** What is happening in the level view, what the cursor is on or what to do next, in the engine's words. */
    private static String help(LevelEditorController controller) {
        // A chosen area has its buttons and its words in the inspector.
        return controller.depth() != EditorHierarchyDepth.WORLD || controller.currentLevel() == null || controller.regionSelection() != null ? "" : EditorCanvasInfo.help(controller);
    }

    /** Says what is hidden or locked for as long as it is, on a button that brings everything back. */
    private void drawLimits(Frame frame) {
        var controller = frame.controller();
        if (controller.currentLevel() == null || controller.depth() != EditorHierarchyDepth.WORLD || !controller.reach().limited()) return;
        String words = EditorCanvasInfo.limits(controller), icon = controller.reach().hidden().isEmpty() ? EditorIcons.LOCK : EditorIcons.EYE_OFF;
        ImGui.setNextWindowPos(canvas.x() + 10, canvas.y() + 10);
        ImGui.setNextWindowSize(Math.max(40, Math.min(ui.buttonWidth(icon, words), canvas.width() - 20)), ImGui.getFrameHeight());
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0, 0);
        ImGui.pushStyleVar(ImGuiStyleVar.WindowBorderSize, 1);
        ImGui.pushStyleColor(ImGuiCol.WindowBg, EditorChromeTheme.rgba(0x262B35, .96f));
        ImGui.pushStyleColor(ImGuiCol.Border, EditorChromeTheme.SELECTION);
        ImGui.pushStyleColor(ImGuiCol.Button, 0);
        ImGui.begin("##limits", FIXED_WINDOW | ImGuiWindowFlags.NoFocusOnAppearing);
        if (ui.button(icon, words, -1)) frame.dispatch().accept(Action.BRING_EVERYTHING_BACK);
        sprites.kit().mark("limits");
        ui.tooltip(withKey(text("editor.canvas.limits.click"), EditorCommandPalette.descriptor(Action.BRING_EVERYTHING_BACK).shortcut()));
        ImGui.end();
        ImGui.popStyleColor(3);
        ImGui.popStyleVar(2);
    }

    private static void drawGroundBrush(Frame frame, ImDrawList draw) {
        var controller = frame.controller();
        var editor = com.openggf.game.session.SessionManager.getCurrentEditorMode();
        if (editor == null || controller.depth() != EditorHierarchyDepth.WORLD || !controller.groundBrush().active()) return;
        var game = new Rect(frame.game().x(), frame.game().y(), frame.game().width(), frame.game().height());
        var port = new CanvasPort(draw);
        port.clip(game);
        com.openggf.editor.render.EditorPlacementScene.groundBrush(port, game, frame.game().unit(controller, editor.getCamera()),
                Short.toUnsignedInt(editor.getCamera().getXCopy()), editor.getCamera().getYCopy(), controller.groundBrush(), ImGui.getFrameCount());
        port.unclip();
    }

    /** How to get the panels back, for a few seconds after they went. */
    private void wayBack(ImDrawList draw) {
        long left = bareWords - System.nanoTime();
        if (left <= 0) return;
        String words = text("editor.canvas.status.full_view");
        float alpha = Math.min(1, left / 400_000_000f), width = Math.min(ui.width(words) + 32, canvas.width() - 20);
        float x = canvas.x() + (canvas.width() - width) / 2, y = canvas.y() + canvas.height() - 52;
        draw.addRectFilled(x, y, x + width, y + 34, EditorChromeTheme.rgba(0x262B35, .95f * alpha), 6);
        ui.at(draw, x + 16, y + 9, width - 32, EditorChromeTheme.rgba(0xE6E9EF, alpha), words);
    }

    /** What lies beyond the edge of the map is no part of the level, whatever the game would draw there. */
    private static void outsideLevel(Frame frame, ImDrawList draw) {
        var editor = com.openggf.game.session.SessionManager.getCurrentEditorMode();
        var level = frame.controller().currentLevel();
        if (editor == null || level == null) return;
        var game = frame.game();
        float unit = game.unit(frame.controller(), editor.getCamera());
        int size = level.getBlockPixelSize();
        float right = game.x() + ((long) level.getMap().getWidth() * size - Short.toUnsignedInt(editor.getCamera().getXCopy())) * unit;
        float bottom = game.y() + ((long) level.getMap().getHeight() * size - editor.getCamera().getYCopy()) * unit;
        if (right < game.right()) {
            draw.addRectFilled(right, game.y(), game.right(), game.bottom(), EditorChromeTheme.CANVAS_BG);
            draw.addLine(right, game.y(), right, Math.min(bottom, game.bottom()), EditorChromeTheme.GRID_LINE);
        }
        if (bottom < game.bottom()) {
            draw.addRectFilled(game.x(), bottom, game.right(), game.bottom(), EditorChromeTheme.CANVAS_BG);
            draw.addLine(game.x(), bottom, Math.min(right, game.right()), bottom, EditorChromeTheme.GRID_LINE);
        }
    }

    /** The way the last playtest went, and the beacon on a place the level check jumped to; both as the engine's editor draws them. */
    private void drawTrail(Frame frame, ImDrawList draw) {
        var controller = frame.controller();
        var editor = com.openggf.game.session.SessionManager.getCurrentEditorMode();
        if (editor == null || controller.projects() == null) return;
        float unit = frame.game().unit(controller, editor.getCamera());
        int cameraX = Short.toUnsignedInt(editor.getCamera().getXCopy()), cameraY = editor.getCamera().getYCopy();
        var game = new Rect(frame.game().x(), frame.game().y(), frame.game().width(), frame.game().height());
        var port = new CanvasPort(draw);
        com.openggf.editor.welcome.EditorWelcomeOverlayPainter.drawPlaytestTrail(port, game, controller.projects().playtestTrail(), unit, cameraX, cameraY);
        if (!controller.hasFlashSpot()) return;
        com.openggf.editor.welcome.EditorWelcomeOverlayPainter.drawFlashSpot(port, game, controller.flashSpotX(), controller.flashSpotY(),
                controller.flashSpotFrames(), unit, cameraX, cameraY);
        controller.tickFlashSpot();
    }

    /** The engine's painting surface for what it draws over a level, on ImGui's. */
    record CanvasPort(ImDrawList draw) implements com.openggf.editor.welcome.EditorWelcomeOverlayPainter.CanvasPort {
        public void rect(float x, float y, float w, float h, int rgb, float alpha) { draw.addRectFilled(x, y, x + w, y + h, EditorChromeTheme.rgba(rgb, alpha)); }
        public void frame(float x, float y, float w, float h, float thickness, int rgb, float alpha) {
            draw.addRect(x, y, x + w, y + h, EditorChromeTheme.rgba(rgb, alpha), 0, 0, thickness);
        }
        public void panel(float x, float y, float w, float h, int body, float alpha) { draw.addRectFilled(x, y, x + w, y + h, EditorChromeTheme.rgba(body, alpha), 6); }
        public void pill(float x, float y, float w, float h, int rgb, float alpha) { draw.addRectFilled(x, y, x + w, y + h, EditorChromeTheme.rgba(rgb, alpha), h / 2); }
        public void line(float x1, float y1, float x2, float y2, int rgb, float width) { draw.addLine(x1, y1, x2, y2, EditorChromeTheme.rgba(rgb, 1), width); }
        // Neither the trail nor the beacon has words.
        public void textSmall(String text, float x, float y, int rgb, float alpha) { }
        public void textBody(String text, float x, float y, int rgb, float alpha) { }
        public void clip(Rect rect) { draw.pushClipRect(rect.x(), rect.y(), rect.right(), rect.bottom(), true); }
        public void unclip() { draw.popClipRect(); }
    }

    private void drawPlacementScene(Frame frame, ImDrawList draw) {
        var editor = com.openggf.game.session.SessionManager.getCurrentEditorMode();
        if (editor == null) return;
        var game = frame.game();
        draw.pushClipRect(game.x(), game.y(), game.right(), game.bottom());
        try {
            float unit = game.unit(frame.controller(), editor.getCamera());
            // A stamp from another level brings its own sprites along.
            var held = frame.controller().placingStamp();
            objectArt.lend(held == null ? null : held.sprites());
            com.openggf.editor.render.EditorPlacementScene.draw(frame.controller(), objectArt,
                    new com.openggf.editor.render.EditorPlacementScene.Painter() {
                public void image(com.openggf.editor.render.EditorObjectPreviewCache.Sprite sprite,
                                  float x, float y, float w, float h, float alpha) {
                    draw.addImage(sprite.texture(), x, y, x + w, y + h, 0, 0, 1, 1, EditorChromeTheme.rgba(0xffffff, alpha));
                }
                public void rectangle(float x, float y, float w, float h, int color, float alpha, boolean fill) {
                    if (fill) draw.addRectFilled(x, y, x + w, y + h, EditorChromeTheme.rgba(color, alpha), 3);
                    else draw.addRect(x, y, x + w, y + h, EditorChromeTheme.rgba(color, alpha), 3, 0, 1.5f);
                }
                public void chip(String label, float x, float y, int color, float alpha) {
                    float w = Math.min(game.width() - 8, Math.min(180, ui.width(label)) + 28);
                    x = Math.clamp(x, game.x() + 3, game.right() - w - 3);
                    y = Math.clamp(y, game.y() + 3, game.bottom() - 25);
                    draw.addRectFilled(x, y, x + w, y + 22, EditorChromeTheme.rgba(0x101927, .92f * alpha), 4);
                    draw.addRect(x, y, x + w, y + 22, EditorChromeTheme.rgba(color, .7f * alpha), 4);
                    draw.addCircleFilled(x + 9, y + 11, 3, EditorChromeTheme.rgba(color, alpha));
                    ui.at(draw, x + 18, y + 4, w - 24, EditorChromeTheme.rgba(0xe3ebf5, alpha), label);
                }
            }, game.x(), game.y(), game.width(), game.height(), unit,
                    editor.getCamera().getXCopy(), editor.getCamera().getYCopy());
        } finally { draw.popClipRect(); }
    }

    private void drawRegionGhost(Frame frame, ImDrawList draw) {
        var controller = frame.controller(); var level = controller.currentLevel();
        var editor = com.openggf.game.session.SessionManager.getCurrentEditorMode();
        if (level == null || controller.depth() != EditorHierarchyDepth.WORLD || editor == null) return;
        int size = level.getBlockPixelSize();
        var game = frame.game();
        float unit = game.unit(controller, editor.getCamera());
        int cameraX = Short.toUnsignedInt(editor.getCamera().getXCopy()), cameraY = editor.getCamera().getYCopy();
        var rect = controller.regionSelection();
        draw.pushClipRect(game.x(), game.y(), game.right(), game.bottom());
        try {
            if (rect != null) {
                float x = game.x() + (rect.x() * size - cameraX) * unit, y = game.y() + (rect.y() * size - cameraY) * unit;
                draw.addRect(x, y, x + rect.width() * size * unit, y + rect.height() * size * unit, EditorChromeTheme.SELECTION);
            }
            if (!controller.isPastePreviewActive()) return;
            try {
                var ghost = controller.pastePreview(); rect = ghost.rectangle();
                ghostAtlas.refresh(controller.clipboardLibrary(), 0);
                float cell = size * unit;
                for (int y = 0; y < rect.height(); y++) for (int x = 0; x < rect.width(); x++) {
                    float px = game.x() + ((rect.x() + x) * size - cameraX) * unit;
                    float py = game.y() + ((rect.y() + y) * size - cameraY) * unit;
                    if (px > game.right() || py > game.bottom() || px + cell < game.x() || py + cell < game.y()) continue;
                    var tile = ghostAtlas.cell(EditorTileAtlas.Kind.BLOCK, ghost.blocks().get(y * rect.width() + x));
                    if (tile != null) draw.addImage(tile.texture(), px, py, px + cell, py + cell,
                            tile.u0(), tile.v0(), tile.u1(), tile.v1(), 0x99FFFFFF);
                    draw.addRect(px, py, px + cell, py + cell, EditorChromeTheme.SELECTION);
                }
                for (var object : ghost.objects()) {
                    var sprite = objectArt.sprite(object);
                    if (sprite != null) {
                        float x = game.x() + (object.x() - cameraX - sprite.originX()) * unit;
                        float y = game.y() + (object.y() - cameraY - sprite.originY()) * unit;
                        draw.addImage(sprite.texture(), x, y, x + sprite.width() * unit, y + sprite.height() * unit,
                                0, 0, 1, 1, EditorChromeTheme.rgba(0xffffff, .5f));
                    }
                }
                for (var ring : ghost.rings()) {
                    float x = game.x() + (ring.x() - cameraX) * unit, y = game.y() + (ring.y() - cameraY) * unit;
                    draw.addCircle(x, y, 4, EditorChromeTheme.SELECTION);
                }
            } catch (IllegalArgumentException invalid) { ui.at(draw, game.x() + 8, game.y() + 8, game.width() - 16, EditorChromeTheme.SELECTION, text("editor.desktop.cannot_paste_here")); }
        } finally { draw.popClipRect(); }
    }

    // ---------------------------------------------------------------- library

    private void drawLibrary(Frame frame, MutableLevel level) {
        LevelEditorController controller = frame.controller();
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 12, 12);
        if (ui.beginPanel(text("editor.editor_hud.library_ua1q57"), LIBRARY)) {
            tour.mark(TourCard.Spot.LIBRARY, ImGui.getWindowPosX(), ImGui.getWindowPosY(),
                    ImGui.getWindowPosX() + ImGui.getWindowWidth(), ImGui.getWindowPosY() + ImGui.getWindowHeight());
            if (level == null) {
                ui.dimParagraph(text("editor.desktop.no_level"));
            } else if (libraryPages(controller)) {
                ImGui.setNextItemWidth(-1);
                ui.search("##stampFilter", filter, text("editor.canvas.library.find_by_name"), 0);
                stamps.draw(controller, objectArt, filter.get().trim().toLowerCase(UiMessages.locale()), () -> frame.dispatch().accept(Action.SAVE_STAMP));
            } else if (controller.spawnEditMode() == EditorSpawnEditMode.OBJECTS && controller.objectPaletteOrNull() != null) {
                drawObjectLibrary(frame, controller);
            } else if (controller.spawnEditMode() == EditorSpawnEditMode.RINGS) {
                ui.paragraph(text("editor.desktop.rings_help"));
            } else {
                drawTileLibrary(frame, level);
            }
        }
        ImGui.end();
        ImGui.popStyleVar();
    }

    /** Blocks or objects, and beside them the stamps; those are placed on the level only, not into a block. Returns whether the stamps are on show. */
    private boolean libraryPages(LevelEditorController controller) {
        var mode = controller.spawnEditMode();
        if (stampsOver == null) stampsOver = mode;
        // Placing a stamp turns to its own way of working by itself; going to another one by hand leaves the stamps.
        if (mode != stampsOver) { if (controller.placingStamp() == null) showStamps = false; stampsOver = mode; }
        if (controller.depth() != EditorHierarchyDepth.WORLD) return false;
        String own = switch (mode) {
            case OBJECTS -> text("editor.editor_hud.objects_2z9is");
            case RINGS -> text("editor.editor_hud.rings_1b0ieb");
            default -> text("editor.editor_hud_painter.blocks_wydtpi");
        };
        ImGui.dummy(0, 0);
        segment(own, !showStamps, () -> { showStamps = false; filter.set(""); });
        segment(text("editor.canvas.library.stamps"), showStamps, () -> { showStamps = true; filter.set(""); });
        sprites.kit().mark("stamps");
        ImGui.spacing();
        return showStamps;
    }

    private void drawTileLibrary(Frame frame, MutableLevel level) {
        LevelEditorController controller = frame.controller();
        EditorTileAtlas.Kind kind = switch (controller.depth()) {
            case WORLD -> EditorTileAtlas.Kind.BLOCK;
            case BLOCK -> EditorTileAtlas.Kind.CHUNK;
            case CHUNK -> EditorTileAtlas.Kind.PATTERN;
        };
        int count = atlas.count(kind);
        Integer selected = switch (kind) {
            case BLOCK -> controller.groundBrush().active() ? null : controller.selectedBlockIndex();
            case CHUNK -> controller.selection().selectedChunk();
            case PATTERN -> controller.selectedPatternRaw() == null ? null : controller.selectedPatternRaw() & 0x7FF;
        };
        String title = switch (kind) {
            case BLOCK -> text("editor.editor_hud_painter.blocks_wydtpi");
            case CHUNK -> text("editor.editor_hud_painter.chunks_xdcbt2");
            case PATTERN -> text("editor.editor_hud_painter.patterns_lobrb7");
        };
        int pixels = switch (kind) {
            case BLOCK -> level.getBlockPixelSize();
            case CHUNK -> 16;
            case PATTERN -> 8;
        };

        ui.title(title);
        ui.dimParagraph(count + " · " + pixels(pixels));

        ImGui.setNextItemWidth(-1);
        ui.search("##libraryFilter", filter, text("editor.desktop.filter_number"), 0);
        float min = kind == EditorTileAtlas.Kind.BLOCK ? 40 : 24;
        float max = kind == EditorTileAtlas.Kind.BLOCK ? 160 : 96;
        thumbnailSize[0] = Math.max(min, Math.min(max, thumbnailSize[0]));
        ImGui.alignTextToFramePadding();
        ui.dim(text("editor.desktop.thumbnail_size"));
        ImGui.sameLine();
        ImGui.setNextItemWidth(-1);
        ui.slider("##thumb", thumbnailSize, min, max, EditorChromeShell::pixels);
        if (kind == EditorTileAtlas.Kind.PATTERN) paletteLinePicker(level);
        ImGui.spacing();

        String filterText = filter.get().trim().toLowerCase(Locale.ROOT).replace("$", "").replace("0x", "");
        float cell = thumbnailSize[0];
        float gap = 6;
        ImGui.beginChild("##libraryGrid", 0, 0, false);
        float avail = ImGui.getContentRegionAvailX();
        int columns = Math.max(1, (int) ((avail + gap) / (cell + gap)));
        ImDrawList draw = ImGui.getWindowDrawList();
        int shown = 0;
        for (int index = 0; index < count; index++) {
            String label = Integer.toHexString(index).toUpperCase(Locale.ROOT);
            if (!filterText.isEmpty() && !label.toLowerCase(Locale.ROOT).startsWith(filterText)) continue;
            if (shown % columns != 0) ImGui.sameLine(0, gap);
            shown++;
            float px = ImGui.getCursorScreenPosX(), py = ImGui.getCursorScreenPosY();
            ImGui.invisibleButton("##lib" + index, cell, cell + 14);
            boolean hovered = ImGui.isItemHovered();
            if (!ImGui.isItemVisible()) continue;
            draw.addRectFilled(px, py, px + cell, py + cell, EditorChromeTheme.CELL_BG, 4);
            EditorTileAtlas.Cell texture = atlas.cell(kind, index);
            if (texture != null) {
                draw.addImage(texture.texture(), px + 2, py + 2, px + cell - 2, py + cell - 2,
                        texture.u0(), texture.v0(), texture.u1(), texture.v1());
            }
            boolean isSelected = selected != null && selected == index;
            if (isSelected) {
                draw.addRectFilled(px, py, px + cell, py + cell, EditorChromeTheme.SELECTION_FILL, 4);
                draw.addRect(px - 1, py - 1, px + cell + 1, py + cell + 1, EditorChromeTheme.SELECTION, 5, 0, 2);
            } else if (hovered) {
                draw.addRect(px, py, px + cell, py + cell, EditorChromeTheme.ACCENT, 4, 0, 1.5f);
            }
            draw.addText(px + 2, py + cell + 1, isSelected ? EditorChromeTheme.SELECTION : EditorChromeTheme.TEXT_DIM, "$" + label);
            if (hovered) libraryTooltip(kind, index, level);
            if (ImGui.isItemClicked(ImGuiMouseButton.Left)) selectLibrary(controller, kind, index);
        }
        if (shown == 0) ui.dimParagraph(text("editor.desktop.nothing_matches", Map.of("text", filter.get())));
        ImGui.endChild();
    }

    private void paletteLinePicker(MutableLevel level) {
        ui.dim(text("editor.desktop.preview_palette"));
        for (int line = 0; line < Math.min(4, level.getPaletteCount()); line++) {
            ImGui.sameLine(0, line == 0 ? 8 : 4);
            boolean active = line == patternPaletteLine;
            float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
            float size = ImGui.getFrameHeight();
            if (ImGui.invisibleButton("##line" + line, size * 1.6f, size)) patternPaletteLine = line;
            ImDrawList draw = ImGui.getWindowDrawList();
            float w = size * 1.6f;
            for (int i = 0; i < 4; i++) {
                draw.addRectFilled(x + 2 + i * (w - 4) / 4, y + 4, x + 2 + (i + 1) * (w - 4) / 4, y + size - 4,
                        EditorTileAtlas.paletteColor(level, line, 1 + i * 4));
            }
            draw.addRect(x, y + 2, x + w, y + size - 2, active ? EditorChromeTheme.SELECTION : EditorChromeTheme.GRID_LINE,
                    3, 0, active ? 2 : 1);
            if (ImGui.isItemHovered()) ui.tooltip(text("editor.desktop.palette_line", Map.of("line", String.valueOf(line))));
        }
    }

    private void libraryTooltip(EditorTileAtlas.Kind kind, int index, MutableLevel level) {
        ImGui.beginTooltip();
        EditorTileAtlas.Cell texture = atlas.cell(kind, index);
        float size = switch (kind) {
            case BLOCK -> Math.min(256, level.getBlockPixelSize() * 2f);
            case CHUNK -> 128;
            case PATTERN -> 96;
        };
        if (texture != null) {
            float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
            ImGui.getWindowDrawList().addRectFilled(x, y, x + size, y + size, EditorChromeTheme.CELL_BG, 4);
            ImGui.image(texture.texture(), size, size, texture.u0(), texture.v0(), texture.u1(), texture.v1());
        }
        ui.label(switch (kind) {
            case BLOCK -> block(index);
            case CHUNK -> chunk(index);
            case PATTERN -> pattern(index);
        } + "  (" + index + ")");
        ui.dim(switch (kind) {
            case BLOCK -> text("editor.desktop.use_block_brush");
            case CHUNK -> text("editor.desktop.use_chunk_brush");
            case PATTERN -> text("editor.desktop.use_pattern_brush");
        });
        ImGui.endTooltip();
    }

    private void selectLibrary(LevelEditorController controller, EditorTileAtlas.Kind kind, int index) {
        edits.accept(() -> {
            switch (kind) {
                case BLOCK -> controller.selectBlock(index);
                case CHUNK -> controller.selectChunk(index);
                case PATTERN -> controller.selectPattern(index);
            }
        });
    }

    private void drawObjectLibrary(Frame frame, LevelEditorController controller) {
        EditorStockObjectPalette palette = controller.objectPalette();
        ui.title(text("editor.editor_hud.objects_2z9is"));
        ui.dimParagraph(text("editor.desktop.object_art"));
        ImGui.setNextItemWidth(-1);
        ui.search("##objectFilter", filter, text("editor.desktop.find_object"), 0);
        if (ui.checkbox(text("editor.desktop.show_internal"), showInternalObjects)) showInternalObjects = !showInternalObjects;
        ui.tooltip(text("editor.desktop.show_internal_help"));
        String query = filter.get().trim().toLowerCase(Locale.ROOT);
        ImGui.spacing();
        ImGui.beginChild("##objects", 0, 0, false);
        sprites.draw(frame.studio(), controller, query);
        boolean revealSelection = !palette.selectedLabel().equals(revealedObjectSelection);
        int shown = 0;
        for (var entry : palette.entries()) {
            // Custom sprites have their own pictures above.
            if (SpriteLibrary.KEY.equals(entry.objectKey())) continue;
            boolean available = objectArt.available(entry);
            // What this level cannot show at all is not offered either way.
            if (entry.objectKey() == null && !controller.works(entry.stockObjectId())) continue;
            if (!showInternalObjects && (!controller.isPlaceableObject(entry) || entry.objectKey() == null && !available)) continue;
            if (!query.isEmpty() && !entry.label().toLowerCase(Locale.ROOT).contains(query)
                    && !CanvasText.objectName(entry).toLowerCase(UiMessages.locale()).contains(query)) continue;
            boolean selected = entry.objectKey() != null ? entry.objectKey().equals(palette.selectedObjectKey())
                    : !palette.selectedIsKeyed() && entry.stockObjectId() == palette.selectedObjectId();
            String id = entry.stockObjectId() != null ? String.format("$%02X", entry.stockObjectId()) : "";
            float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY(), width = ImGui.getContentRegionAvailX();
            if (ImGui.invisibleButton("##object" + entry.label(), width, 66)) {
                edits.accept(() -> {
                    if (entry.objectKey() != null) palette.setObjectKey(entry.objectKey()); else palette.setObjectId(entry.stockObjectId());
                });
            }
            shown++;
            boolean visible = ImGui.isItemVisible();
            if (selected && revealSelection && !visible) ImGui.setScrollHereY(.5f);
            if (!visible) continue;
            boolean hover = ImGui.isItemHovered();
            var draw = ImGui.getWindowDrawList();
            draw.addRectFilled(x, y, x + width, y + 64,
                    selected ? EditorChromeTheme.rgba(0x263d5c, 1) : EditorChromeTheme.CELL_BG, 5);
            if (selected || hover) draw.addRect(x, y, x + width, y + 64,
                    selected ? EditorChromeTheme.SELECTION : EditorChromeTheme.ACCENT, 5);
            var sprite = objectArt.sprite(palette.previewSpawn(entry, selected ? palette.selectedSubtype() : 0,
                    selected ? palette.renderFlags() : 0));
            if (sprite != null) {
                float scale = Math.min(2, 46f / Math.max(sprite.width(), sprite.height()));
                float w = sprite.width() * scale, h = sprite.height() * scale;
                draw.addImage(sprite.texture(), x + 32 - w / 2, y + 32 - h / 2, x + 32 + w / 2, y + 32 + h / 2);
            } else {
                draw.addCircle(x + 32, y + 31, 16, EditorChromeTheme.ACCENT, 6, 1.5f);
                draw.addText(x + 26, y + 24, EditorChromeTheme.ACCENT,
                        entry.objectKey() == null ? EditorIcons.BOX : EditorIcons.MAP);
            }
            String name = CanvasText.objectName(entry);
            String detail = sprite == null ? text("editor.desktop.object_marker") : text("editor.desktop.object_picture");
            ui.at(draw, x + 66, y + 15, width - 72, EditorChromeTheme.rgba(0xe5eaf4, 1), name);
            ui.at(draw, x + 66, y + 36, width - 72, EditorChromeTheme.TEXT_DIM, id.isEmpty() ? detail : id + " · " + detail);
            if (hover) ui.tooltip(name + "\n" + (entry.objectKey() == null ? id : entry.objectKey()) + "\n" + text("editor.desktop.object_tip"));
        }
        if (shown == 0) ui.paragraph(text("editor.desktop.no_objects"));
        revealedObjectSelection = palette.selectedLabel();
        ImGui.endChild();
    }

    // ---------------------------------------------------------------- inspector

    private void drawInspector(Frame frame, MutableLevel level) {
        LevelEditorController controller = frame.controller();
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 14, 12);
        boolean inspectorVisible = ui.beginPanel(text("editor.desktop.inspector"), INSPECTOR);
        if (inspectorVisible && level != null) {
            if (controller.spawnEditMode() == EditorSpawnEditMode.OBJECTS) {
                objectInspector(frame);
            } else if (controller.spawnEditMode() == EditorSpawnEditMode.RINGS) {
                heading(text("editor.editor_hud.rings_1b0ieb"));
                ui.paragraph(controller.selectionSummary());
                lockButton(frame);
            } else {
                switch (controller.depth()) {
                    case WORLD -> worldInspector(frame, level);
                    case BLOCK -> blockInspector(frame, level);
                    case CHUNK -> chunkInspector(frame, level);
                }
            }
            levelSettings(frame);
            paletteInspector(frame, level);
        }
        ImGui.end();
        ImGui.popStyleVar();
    }

    private void heading(String words) {
        ImGui.spacing();
        ui.heading(words, EditorChromeTheme.TEXT_DIM);
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY() - 3;
        ImGui.getWindowDrawList().addLine(x, y, x + ImGui.getContentRegionAvailX(), y, EditorChromeTheme.GRID_LINE);
        ImGui.spacing();
    }

    private static String pixels(int count) { return pixels(String.valueOf(count)); }
    private static String pixels(String count) { return text("editor.desktop.pixels", Map.of("count", count)); }

    private void preview(EditorTileAtlas.Kind kind, Integer index, float size) {
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
        ImGui.getWindowDrawList().addRectFilled(x, y, x + size, y + size, EditorChromeTheme.CELL_BG, 6);
        EditorTileAtlas.Cell cell = index == null ? null : atlas.cell(kind, index);
        if (cell != null) {
            ImGui.getWindowDrawList().addImage(cell.texture(), x + 4, y + 4, x + size - 4, y + size - 4,
                    cell.u0(), cell.v0(), cell.u1(), cell.v1());
        }
        ImGui.dummy(size, size);
    }

    private void levelSettings(Frame frame) {
        var workspace = frame.controller().projects();
        if (workspace == null || workspace.document() == null) return;
        if (!ui.collapsing(text("editor.editor_hud.level_settings_q9wkm7"), true)) return;
        var document = workspace.document();
        var settings = document.metadata().settings();
        String label = workspace.backgroundLabel();
        ui.dimParagraph(text("editor.editor_project_workspace.background_axpbv2"));
        ImGui.setNextItemWidth(-1);
        if (ui.beginCombo("##background", label)) {
            if (ui.selectable(text("editor.editor_project_workspace.flat_1azkp"), settings.background() == null))
                edits.accept(() -> workspace.applySettings(document, settings.withBackground(null)));
            for (var option : workspace.backgroundOptions()) if (ui.selectable(option.label(), option.source().equals(settings.background())))
                edits.accept(() -> workspace.applySettings(document, settings.withBackground(option.source())));
            ImGui.endCombo();
        }
        if (workspace.supportsWater()) {
            boolean enabled = settings.waterHeight() != null;
            if (ui.checkbox(text("editor.editor_project_workspace.water_1dmhvb"), enabled))
                edits.accept(() -> workspace.applySettings(document, settings.withWaterHeight(enabled ? null
                        : Math.clamp(document.metadata().startY() + 128, (int) Short.MIN_VALUE, (int) Short.MAX_VALUE))));
            if (enabled) {
                ImInt height = new ImInt(settings.waterHeight());
                ui.dimParagraph(text("editor.editor_project_workspace.water_height_1lbg5tc"));
                ImGui.setNextItemWidth(-1);
                if (ImGui.inputInt("##waterHeight", height, 1, 16)) {
                    int value = height.get();
                    edits.accept(() -> workspace.applySettings(document, settings.withWaterHeight(value)));
                }
            }
        }
        ui.dimParagraph(text("editor.editor_project_workspace.allowed_team_1v8wstx"));
        ImGui.setNextItemWidth(-1);
        if (ui.beginCombo("##allowedTeam", com.openggf.editor.project.EditorLevelTeams.label(settings.team()))) {
            for (var option : workspace.teamChoices())
                if (ui.selectable(option.label(), java.util.Objects.equals(option.team(), settings.team())))
                    edits.accept(() -> workspace.applySettings(document, settings.withTeam(option.team())));
            ImGui.endCombo();
        }
        if (ui.button(text("editor.desktop.level_details"))) edits.accept(workspace::properties);
        if (ui.flowButton(text("editor.editor_project_workspace.campaign_levels_jo1x7j"))) edits.accept(workspace::campaign);
        if (ui.flowButton(text("editor.editor_project_workspace.import_art_1w396dk"))) edits.accept(workspace::importArtForm);
        ui.dimParagraph(text("editor.desktop.playtest_uses_settings"));
    }

    private void paletteInspector(Frame frame, MutableLevel level) {
        if (!ui.collapsing(text("editor.editor_hud_painter.level_palette_genesis_9_bit_154cuof"), false)) return;
        for (int line = 0; line < 4; line++) {
            for (int color = 0; color < 16; color++) {
                ImGui.pushID(line * 16 + color);
                if (color > 0) ImGui.sameLine(0, 2);
                var rgb = level.getPalette(line).getColor(color);
                if (ImGui.colorButton("##color", rgb.rFloat(), rgb.gFloat(), rgb.bFloat(), 1, 0, 15, 18)) {
                    paletteEditLine = line; paletteEditColor = color;
                }
                ui.tooltip(colorName(line, color));
                ImGui.popID();
            }
        }
        var controller = frame.controller();
        ui.label(colorName(paletteEditLine, paletteEditColor));
        if (!controller.isPaletteCellEditable(paletteEditLine, paletteEditColor)) {
            ui.dimParagraph(text("editor.desktop.color_locked")); return;
        }
        var rgb = level.getPalette(paletteEditLine).getColor(paletteEditColor);
        int[] steps = {(Byte.toUnsignedInt(rgb.r) * 7 + 127) / 255, (Byte.toUnsignedInt(rgb.g) * 7 + 127) / 255,
                (Byte.toUnsignedInt(rgb.b) * 7 + 127) / 255};
        String[] names = {text("editor.sprite_studio.channel.red"), text("editor.sprite_studio.channel.green"), text("editor.sprite_studio.channel.blue")};
        for (int channel = 0; channel < 3; channel++) {
            ui.dim(names[channel]);
            ImGui.sameLine(Math.max(ui.width(names[0]), Math.max(ui.width(names[1]), ui.width(names[2]))) + 26);
            ImGui.setNextItemWidth(-1);
            if (ui.beginCombo("##channel" + channel, Integer.toString(com.openggf.editor.palette.EditorPaletteEditing.componentFromStep(steps[channel])))) {
                try {
                    for (int value = 0; value < 8; value++) {
                        if (ImGui.selectable(Integer.toString(com.openggf.editor.palette.EditorPaletteEditing.componentFromStep(value)), steps[channel] == value)) {
                            int[] edited = steps.clone(); edited[channel] = value;
                            int line = paletteEditLine, color = paletteEditColor;
                            edits.accept(() -> controller.editPaletteColor(line, color, edited[0], edited[1], edited[2]));
                        }
                    }
                } finally { ImGui.endCombo(); }
            }
        }
        ui.dimParagraph(text("editor.desktop.color_steps"));
    }

    private static String colorName(int line, int color) {
        return text("editor.desktop.color_place", Map.of("line", String.valueOf(line), "color", String.valueOf(color)));
    }

    private void worldInspector(Frame frame, MutableLevel level) {
        if (frame.controller().groundBrush().active()) groundInspector(frame); else regionAndBrush(frame, level);
        cursorInspector(frame, level);
        helpFooter(text("editor.desktop.world_help"));
    }

    /** The ground brush in hand: how large it is and whether steps become slopes. */
    private void groundInspector(Frame frame) {
        var brush = frame.controller().groundBrush();
        var kit = sprites.kit();
        heading(text("editor.ground.name"));
        ui.paragraph(text("editor.ground.hint.mouse"));
        ImGui.spacing();
        kit.stepper("ground-size", text("editor.ground.prompt.size"), brush.size() + " / " + GroundBrush.LARGEST, brush.size() / (float) GroundBrush.LARGEST,
                step -> frame.dispatch().accept(step > 0 ? Action.GROUND_LARGER : Action.GROUND_SMALLER));
        ui.tooltip("[  ]");
        if (brush.offersSlopes()) {
            kit.toggle("ground-slopes", text("editor.ground.prompt.slopes"), brush.slopes(), () -> frame.dispatch().accept(Action.TOGGLE_GROUND_SLOPES));
            ui.tooltip(withKey(text("editor.ground.action.slopes"), "N"));
            ui.dimParagraph(text(brush.slopes() ? "editor.ground.status.slopes" : "editor.ground.status.ledges"));
        }
        if (ui.button(EditorIcons.CHECK, withKey(text("editor.canvas.prompt.done"), "G"), -1)) frame.dispatch().accept(Action.TOGGLE_GROUND_BRUSH);
        kit.mark("ground-done");
    }

    private void regionAndBrush(Frame frame, MutableLevel level) {
        heading(text("editor.menu.group.region"));
        if (ui.button(withKey(Action.SELECT_REGION_CORNER))) frame.dispatch().accept(Action.SELECT_REGION_CORNER);
        for (Action action : List.of(Action.CLEAR_REGION, Action.COPY_REGION, Action.CUT_REGION, Action.PASTE_REGION,
                Action.DELETE_REGION, Action.FILL_REGION, Action.FLOOD_FILL)) flowAction(frame, action);
        ImGui.spacing();
        ui.dimParagraph(text("editor.desktop.region_help"));

        LevelEditorController controller = frame.controller();
        heading(text("editor.desktop.block_brush"));
        preview(EditorTileAtlas.Kind.BLOCK, controller.selectedBlockIndex(), 112);
        ImGui.sameLine(0, 12);
        ImGui.beginGroup();
        ui.title(block(controller.selectedBlockIndex()));
        ui.dimParagraph(level.getBlockPixelSize() + " x " + pixels(level.getBlockPixelSize()));
        ui.dimParagraph(text("editor.desktop.paint_help"));
        ImGui.endGroup();
    }

    private void cursorInspector(Frame frame, MutableLevel level) {
        LevelEditorController controller = frame.controller();
        heading(text("menu.trace_feedback.field.cursor"));
        var cursor = controller.worldCursor();
        int blockPx = level.getBlockPixelSize();
        int mapX = Math.max(0, Math.min(level.getMap().getWidth() - 1, cursor.x() / blockPx));
        int mapY = Math.max(0, Math.min(level.getMap().getHeight() - 1, cursor.y() / blockPx));
        int under = Byte.toUnsignedInt(level.getMap().getValue(controller.activeLayer(), mapX, mapY));
        if (ImGui.beginTable("##cursor", 2)) {
            row(text("editor.stageplay_menu_presentation.position_dfplqh"), cursor.x() + ", " + cursor.y());
            row(text("editor.desktop.map_cell"), text("editor.desktop.map_cell_place", Map.of("x", String.valueOf(mapX), "y", String.valueOf(mapY),
                    "width", String.valueOf(level.getMap().getWidth()), "height", String.valueOf(level.getMap().getHeight()))));
            row(text("editor.editor_hud.layer_17kv1t"), layer(controller));
            row(text("editor.desktop.block_here"), hex(under));
            ImGui.endTable();
        }
        preview(EditorTileAtlas.Kind.BLOCK, under, 72);
        ImGui.sameLine(0, 12);
        ImGui.beginGroup();
        if (ui.button(EditorIcons.BOX, text("editor.desktop.edit_this_block"), -1)) {
            edits.accept(() -> controller.selectBlock(under));
            frame.dispatch().accept(Action.DESCEND);
        }
        if (ui.button(EditorIcons.PIPETTE, text("editor.desktop.use_as_brush"), -1)) edits.accept(() -> controller.selectBlock(under));
        ImGui.endGroup();
        paintGround(controller);
    }

    /** Keeps what is selected from being moved by mistake. */
    private void lockButton(Frame frame) {
        if (frame.controller().placementSelection().isEmpty()) return;
        if (ui.button(EditorIcons.LOCK, withKey(text("editor.canvas.wheel.lock"), EditorCommandPalette.descriptor(Action.TOGGLE_LOCK).shortcut()), -1))
            frame.dispatch().accept(Action.TOGGLE_LOCK);
        sprites.kit().mark("lock");
        ui.tooltip(text("editor.desktop.lock_tip"));
    }

    /** The ground pixel by pixel, at the cursor or at the chosen piece of a block. */
    private void paintGround(LevelEditorController controller) {
        if (!controller.pictures().paintsGround()) return;
        if (sprites.kit().wide("ground", Icon.PENCIL, text("editor.sprite_studio.ground.title"), -1, false)) edits.accept(controller.pictures()::paintGround);
        ui.tooltip(withKey(text("editor.desktop.sprites.ground_tip"), "D"));
    }

    private static String layer(LevelEditorController controller) {
        return controller.activeLayer() == 0 ? text("editor.desktop.foreground") : text("editor.editor_project_workspace.background_axpbv2");
    }

    private void blockInspector(Frame frame, MutableLevel level) {
        LevelEditorController controller = frame.controller();
        Block block = controller.selectedBlockPreview();
        if (block == null) {
            ui.dimParagraph(text("editor.desktop.no_block"));
            return;
        }
        heading(block(controller.selection().selectedBlock()));
        int side = block.getGridSide();
        float avail = ImGui.getContentRegionAvailX();
        float cell = (float) Math.floor(Math.min(avail, 320) / side);
        float originX = ImGui.getCursorScreenPosX(), originY = ImGui.getCursorScreenPosY();
        ImDrawList draw = ImGui.getWindowDrawList();
        draw.addRectFilled(originX - 4, originY - 4, originX + cell * side + 4, originY + cell * side + 4,
                EditorChromeTheme.CELL_BG, 6);
        for (int cy = 0; cy < side; cy++) {
            for (int cx = 0; cx < side; cx++) {
                float x = originX + cx * cell, y = originY + cy * cell;
                ChunkDesc desc = block.getChunkDesc(cx, cy);
                EditorTileAtlas.Cell texture = atlas.cell(EditorTileAtlas.Kind.CHUNK, desc.getChunkIndex());
                if (texture != null) {
                    float u0 = desc.getHFlip() ? texture.u1() : texture.u0(), u1 = desc.getHFlip() ? texture.u0() : texture.u1();
                    float v0 = desc.getVFlip() ? texture.v1() : texture.v0(), v1 = desc.getVFlip() ? texture.v0() : texture.v1();
                    draw.addImage(texture.texture(), x, y, x + cell, y + cell, u0, v0, u1, v1);
                }
            }
        }
        for (int i = 0; i <= side; i++) {
            int line = EditorChromeTheme.rgba(0xFFFFFF, i % 4 == 0 ? 0.10f : 0.04f);
            draw.addLine(originX + i * cell, originY, originX + i * cell, originY + side * cell, line);
            draw.addLine(originX, originY + i * cell, originX + side * cell, originY + i * cell, line);
        }
        ImGui.invisibleButton("##blockGrid", cell * side, cell * side);
        compositionInput(frame, originX, originY, cell, side, EditorFocusRegion.BLOCK_PANE);
        int sx = controller.selectedBlockCellX(), sy = controller.selectedBlockCellY();
        draw.addRect(originX + sx * cell - 1, originY + sy * cell - 1, originX + (sx + 1) * cell + 1,
                originY + (sy + 1) * cell + 1, EditorChromeTheme.SELECTION, 2, 0, 2);
        ui.dimParagraph(text("editor.desktop.paint_chunks"));

        ChunkDesc desc = controller.selectedBlockChunkDescriptor(sx, sy);
        heading(text("editor.desktop.cell", Map.of("x", String.valueOf(sx), "y", String.valueOf(sy))));
        preview(EditorTileAtlas.Kind.CHUNK, desc.getChunkIndex(), 72);
        ImGui.sameLine(0, 12);
        ImGui.beginGroup();
        ui.label(chunk(desc.getChunkIndex()));
        if (ui.checkbox(withKey(Action.TOGGLE_H_FLIP), desc.getHFlip())) frame.dispatch().accept(Action.TOGGLE_H_FLIP);
        if (ui.checkbox(withKey(Action.TOGGLE_V_FLIP), desc.getVFlip())) frame.dispatch().accept(Action.TOGGLE_V_FLIP);
        ImGui.endGroup();
        if (ImGui.beginTable("##cell", 2)) {
            row(text("editor.editor_hud_painter.solid_a_1szbld8"), collisionLabel(desc.getPrimaryCollisionMode()));
            row(text("editor.editor_hud_painter.solid_b_1szbld9"), collisionLabel(desc.getSecondaryCollisionMode()));
            Chunk chunk = controller.selectedBlockChunkPreview(sx, sy);
            if (chunk != null) row(text("editor.editor_hud.height_map_1ll9ssj"), hex(chunk.getSolidTileIndex()) + " / " + hex(chunk.getSolidTileAltIndex()));
            ImGui.endTable();
        }
        if (ui.button(withKey(Action.CYCLE_COLLISION_MODE))) frame.dispatch().accept(Action.CYCLE_COLLISION_MODE);
        ui.beside(2 * ui.buttonWidth(EditorIcons.MINUS) + 4);
        if (ImGui.button(EditorIcons.MINUS + "##solid")) frame.dispatch().accept(Action.DECREMENT_SOLID_TILE_INDEX);
        ImGui.sameLine(0, 4);
        if (ImGui.button(EditorIcons.PLUS + "##solid")) frame.dispatch().accept(Action.INCREMENT_SOLID_TILE_INDEX);
        ui.beside(ui.width(text("editor.editor_hud.height_map_1ll9ssj")));
        ui.dim(text("editor.editor_hud.height_map_1ll9ssj"));
        ImGui.spacing();
        if (ui.button(EditorIcons.GRID_2X2, text("editor.desktop.edit_this_chunk"), -1)) frame.dispatch().accept(Action.DESCEND);
        paintGround(controller);
        helpFooter(text("editor.desktop.block_help"));
    }

    private void chunkInspector(Frame frame, MutableLevel level) {
        LevelEditorController controller = frame.controller();
        Chunk chunk = controller.selectedChunkPreview();
        if (chunk == null) {
            ui.dimParagraph(text("editor.desktop.no_chunk"));
            return;
        }
        heading(chunk(controller.selection().selectedChunk()));
        float avail = Math.min(ImGui.getContentRegionAvailX(), 256);
        float cell = (float) Math.floor(avail / 2);
        float originX = ImGui.getCursorScreenPosX(), originY = ImGui.getCursorScreenPosY();
        ImDrawList draw = ImGui.getWindowDrawList();
        draw.addRectFilled(originX - 4, originY - 4, originX + cell * 2 + 4, originY + cell * 2 + 4,
                EditorChromeTheme.CELL_BG, 6);
        for (int py = 0; py < 2; py++) {
            for (int px = 0; px < 2; px++) {
                PatternDesc desc = chunk.getPatternDesc(px, py);
                // Composition cells use their own palette line, not the library preview line.
                drawPattern(draw, level, desc, originX + px * cell, originY + py * cell, cell);
            }
        }
        draw.addLine(originX + cell, originY, originX + cell, originY + 2 * cell, EditorChromeTheme.rgba(0xFFFFFF, 0.12f));
        draw.addLine(originX, originY + cell, originX + 2 * cell, originY + cell, EditorChromeTheme.rgba(0xFFFFFF, 0.12f));
        ImGui.invisibleButton("##chunkGrid", cell * 2, cell * 2);
        compositionInput(frame, originX, originY, cell, 2, EditorFocusRegion.CHUNK_PANE);
        int sx = controller.selectedChunkCellX(), sy = controller.selectedChunkCellY();
        draw.addRect(originX + sx * cell - 1, originY + sy * cell - 1, originX + (sx + 1) * cell + 1,
                originY + (sy + 1) * cell + 1, EditorChromeTheme.SELECTION, 2, 0, 2);
        ui.dimParagraph(text("editor.desktop.paint_patterns"));

        PatternDesc desc = chunk.getPatternDesc(sx, sy);
        heading(pattern(desc.getPatternIndex()));
        if (ui.checkbox(withKey(Action.TOGGLE_H_FLIP), desc.getHFlip())) frame.dispatch().accept(Action.TOGGLE_H_FLIP);
        if (ui.checkbox(withKey(Action.TOGGLE_V_FLIP), desc.getVFlip())) frame.dispatch().accept(Action.TOGGLE_V_FLIP);
        if (ui.checkbox(withKey(text("editor.desktop.high_priority"), "T"), desc.getPriority())) frame.dispatch().accept(Action.TOGGLE_PATTERN_PRIORITY);
        heading(withKey(text("editor.desktop.palette_lines"), "G"));
        for (int line = 0; line < Math.min(4, level.getPaletteCount()); line++) {
            boolean active = desc.getPaletteIndex() == line;
            float swatch = (float) Math.floor((ImGui.getContentRegionAvailX() - 34) / 16);
            ImGui.alignTextToFramePadding();
            ImGui.textColored(active ? EditorChromeTheme.SELECTION : EditorChromeTheme.TEXT_DIM, String.valueOf(line));
            ImGui.sameLine(28);
            float sxStart = ImGui.getCursorScreenPosX(), syStart = ImGui.getCursorScreenPosY();
            if (ImGui.invisibleButton("##palette" + line, swatch * 16, swatch) && !active) {
                int chosen = line;
                edits.accept(() -> controller.setPatternPalette(chosen));
            }
            for (int i = 0; i < 16; i++) {
                draw.addRectFilled(sxStart + i * swatch, syStart, sxStart + (i + 1) * swatch - 1, syStart + swatch,
                        EditorTileAtlas.paletteColor(level, line, i));
            }
            if (active) draw.addRect(sxStart - 2, syStart - 2, sxStart + swatch * 16 + 1, syStart + swatch + 2,
                    EditorChromeTheme.SELECTION, 3, 0, 2);
        }
        helpFooter(text("editor.desktop.chunk_help"));
    }

    private void drawPattern(ImDrawList draw, MutableLevel level, PatternDesc desc, float x, float y, float size) {
        int index = desc.getPatternIndex();
        if (index < 0 || index >= level.getPatternCount()) return;
        var pattern = level.getPattern(index);
        float pixel = size / 8f;
        for (int py = 0; py < 8; py++) {
            for (int px = 0; px < 8; px++) {
                int sx = desc.getHFlip() ? 7 - px : px, sy = desc.getVFlip() ? 7 - py : py;
                int value = pattern.getPixel(sx, sy) & 0x0F;
                if (value == 0) continue;
                draw.addRectFilled(x + px * pixel, y + py * pixel, x + (px + 1) * pixel, y + (py + 1) * pixel,
                        EditorTileAtlas.paletteColor(level, desc.getPaletteIndex(), value));
            }
        }
    }

    private void compositionInput(Frame frame, float originX, float originY, float cell, int side,
                                         EditorFocusRegion region) {
        if (!ImGui.isItemHovered()) return;
        int cx = (int) ((ImGui.getMousePosX() - originX) / cell), cy = (int) ((ImGui.getMousePosY() - originY) / cell);
        if (cx < 0 || cy < 0 || cx >= side || cy >= side) return;
        ImGui.getWindowDrawList().addRect(originX + cx * cell, originY + cy * cell, originX + (cx + 1) * cell,
                originY + (cy + 1) * cell, EditorChromeTheme.ACCENT, 2, 0, 1.5f);
        boolean paint = ImGui.isMouseClicked(ImGuiMouseButton.Left);
        boolean pick = ImGui.isMouseClicked(ImGuiMouseButton.Right);
        if (!paint && !pick) return;
        LevelEditorController controller = frame.controller();
        edits.accept(() -> {
            controller.focusRegion(region);
            controller.selectActiveCell(cx, cy);
        });
        frame.dispatch().accept(pick ? Action.PERFORM_EYEDROP : Action.APPLY_PRIMARY_ACTION);
    }

    private void objectInspector(Frame frame) {
        LevelEditorController controller = frame.controller();
        EditorStockObjectPalette palette = controller.objectPalette();
        if (palette != null) {
            heading(text("editor.desktop.object_brush"));
            var sprite = SpriteLibrary.KEY.equals(palette.selectedObjectKey()) ? SpriteLibrary.find(frame.studio(), palette.creationId()) : null;
            if (sprite != null) sprites.card(frame.studio(), sprite);
            else ui.title(CanvasText.brushName(controller));
            if (ImGui.beginTable("##brush", 2)) {
                if (sprite == null) row(text("editor.stageplay_object_authoring.subtype_1voaw62"), String.format("$%02X", palette.selectedSubtype()));
                row(text("editor.desktop.flags"), "F" + palette.renderFlags());
                row(text("editor.desktop.respawn_tracked"), palette.respawnTracked() ? text("editor.sprite_studio.value.yes") : text("editor.sprite_studio.value.no"));
                ImGui.endTable();
            }
        }
        ObjectSpawn spawn = controller.selectedObjectSpawn();
        heading(text("editor.desktop.selected_object"));
        if (spawn == null) {
            ui.dimParagraph(text("editor.desktop.select_object"));
        } else {
            var sprite = spawn.authoredProperties() instanceof AuthoredObjectProperties.Creation made ? SpriteLibrary.find(frame.studio(), made.creationId()) : null;
            if (sprite != null) {
                sprites.card(frame.studio(), sprite);
                sprites.openButton(frame.studio(), sprite);
            } else if (hasLook(frame.studio(), spawn) && sprites.kit().wide("look", Icon.LOOK, text("editor.desktop.sprites.change_look"), -1, false))
                edits.accept(frame.studio()::activateLooks);
            if (ImGui.beginTable("##spawn", 2)) {
                if (sprite == null) row(text("editor.editor_hud_painter.object_12ydt9b"), spawn.objectKey() != null ? spawn.objectKey() : String.format("$%02X", spawn.objectId()));
                row(text("editor.stageplay_menu_presentation.position_dfplqh"), spawn.x() + ", " + spawn.y());
                ImGui.endTable();
            }
            if (!controller.selectedGizmoFields().isEmpty()) gizmoInspector(controller, spawn);
            else if (sprite == null) for (var field : controller.selectedObjectProperties().editableFields()) {
                String name = ObjectPropertyText.label(controller.selectedObjectProperties(), field);
                int current = field.decode(spawn.subtype());
                ImGui.pushID(field.id());
                try {
                    if (field.kind() == com.openggf.level.metadata.ObjectPropertySchema.Kind.BOOLEAN) {
                        if (ui.checkbox(name, current != 0)) edits.accept(() -> controller.setSelectedObjectProperty(field.id(), current == 0 ? 1 : 0));
                    } else if (field.kind() == com.openggf.level.metadata.ObjectPropertySchema.Kind.ENUM) {
                        ui.dimParagraph(name);
                        ImGui.setNextItemWidth(-1);
                        if (ui.beginCombo("##value", ObjectPropertyText.display(controller.selectedObjectProperties(), field, spawn.subtype()))) {
                            try {
                                for (var choice : field.choices().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).toList()) {
                                    if (ui.selectable(field.id() + choice.getKey(),
                                            text(ObjectPropertyText.choiceId(controller.selectedObjectProperties(), field, choice.getKey())), current == choice.getKey())) {
                                        int value = choice.getKey();
                                        edits.accept(() -> controller.setSelectedObjectProperty(field.id(), value));
                                    }
                                }
                            } finally { ImGui.endCombo(); }
                        }
                    } else {
                        var value = new imgui.type.ImInt(current);
                        ui.dimParagraph(name);
                        ImGui.setNextItemWidth(-1);
                        if (ImGui.inputInt("##value", value) && value.get() >= 0 && value.get() <= field.maximum()) {
                            int next = value.get();
                            edits.accept(() -> controller.setSelectedObjectProperty(field.id(), next));
                        }
                    }
                } finally { ImGui.popID(); }
            }
            if (ui.checkbox(label(Action.TOGGLE_H_FLIP), (spawn.renderFlags() & 1) != 0)) frame.dispatch().accept(Action.TOGGLE_H_FLIP);
            if (ui.checkbox(label(Action.TOGGLE_V_FLIP), (spawn.renderFlags() & 2) != 0)) frame.dispatch().accept(Action.TOGGLE_V_FLIP);
            if (ui.checkbox(withKey(text("editor.desktop.respawn_tracked"), "R"), spawn.respawnTracked())) frame.dispatch().accept(Action.TOGGLE_SELECTED_RESPAWN);
            if (ui.button(EditorIcons.MOVE, withKey(Action.MOVE_SELECTED_SPAWN_TO_CURSOR), -1)) frame.dispatch().accept(Action.MOVE_SELECTED_SPAWN_TO_CURSOR);
            if (ui.button(EditorIcons.ERASER, label(Action.DELETE_SPAWN), -1)) frame.dispatch().accept(Action.DELETE_SPAWN);
        }
        lockButton(frame);
        helpFooter(text("editor.desktop.object_help"));
    }

    private ObjectSpawn asked;
    private boolean changes;
    /** Whether the game's own object can be drawn differently; asked once for each object chosen. */
    private boolean hasLook(SpriteStudioWorkspace studio, ObjectSpawn spawn) {
        if (studio == null || spawn.objectKey() != null) return false;
        if (spawn != asked) { asked = spawn; changes = studio.hasLook(spawn); }
        return changes;
    }

    private void gizmoInspector(LevelEditorController controller, ObjectSpawn spawn) {
        for (var field : controller.selectedGizmoFields()) {
            Object current = field.value(spawn.authoredProperties());
            ImGui.pushID(field.key());
            try {
                switch (field.kind()) {
                    case BOOL -> { if (ui.checkbox(field.label(), (Boolean)current))
                        edits.accept(() -> controller.setSelectedGizmoProperty(field.key(), !(Boolean)current)); }
                    case INT -> {
                        var value = new imgui.type.ImInt((Integer)current);
                        ui.dimParagraph(field.label());
                        ImGui.setNextItemWidth(-1);
                        if (ImGui.inputInt("##value", value) && value.get() >= field.min() && value.get() <= field.max()) {
                            int next = value.get(); edits.accept(() -> controller.setSelectedGizmoProperty(field.key(), next));
                        }
                    }
                    case ENUM -> {
                        ui.dimParagraph(field.label());
                        ImGui.setNextItemWidth(-1);
                        if (ui.beginCombo("##value", (String)current)) {
                            try { for (String choice : field.choices()) if (ui.selectable(choice, choice.equals(current)))
                                edits.accept(() -> controller.setSelectedGizmoProperty(field.key(), choice)); }
                            finally { ImGui.endCombo(); }
                        }
                    }
                    case TEXT -> {
                        ui.dimParagraph(field.label()); ui.paragraph((String)current);
                        if (ui.button(text("editor.menu.group.edit"))) edits.accept(() -> controller.openGizmoTextField(field));
                    }
                }
            } finally { ImGui.popID(); }
        }
        if (spawn.authoredProperties() instanceof com.openggf.level.objects.authored.AuthoredObjectProperties.Warp)
            ui.paragraph(text("editor.desktop.warp_help"));
        if (spawn.authoredProperties() instanceof com.openggf.level.objects.authored.AuthoredObjectProperties.StageplayTrigger)
            ui.paragraph(text("editor.desktop.stageplay_trigger_help"));
    }

    private void row(String label, String value) { ui.row(label, value); }

    private void helpFooter(String words) {
        ImGui.spacing();
        ImGui.spacing();
        ui.dimParagraph(words);
    }

    private static String collisionLabel(com.openggf.level.CollisionMode mode) {
        return switch (mode) {
            case NO_COLLISION -> text("editor.editor_hud_painter.none_1g5zs");
            case TOP_SOLID -> text("editor.editor_hud_painter.top_only_1j5qi7r");
            case LEFT_RIGHT_BOTTOM_SOLID -> text("editor.editor_hud_painter.sides_and_bottom_11bs0ns");
            case ALL_SOLID -> text("editor.editor_hud.solid_1bo3gr");
        };
    }

    // ---------------------------------------------------------------- status bar

    private void drawStatusBar(Frame frame, float x, float y, float width) {
        LevelEditorController controller = frame.controller();
        ImGui.setNextWindowPos(x, y);
        ImGui.setNextWindowSize(width, STATUS_HEIGHT);
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 12, 5);
        ImGui.pushStyleColor(ImGuiCol.WindowBg, EditorChromeTheme.rgba(0x12141A, 1f));
        if (ImGui.begin("##status", FIXED_WINDOW)) {
            String status = controller.statusText();
            var cursor = controller.worldCursor();
            String mode = switch (controller.spawnEditMode()) {
                case TILES -> text("editor.editor_hud.terrain_3zm3o5");
                case OBJECTS -> text("editor.editor_hud.objects_2z9is");
                case RINGS -> text("editor.editor_hud.rings_1b0ieb");
            };
            String place = "X " + cursor.x() + "   Y " + cursor.y(), layer = layer(controller);
            float right = ui.width(place) + ui.width(layer) + ui.width(mode) + 40;
            ImGui.textColored(EditorChromeTheme.TEXT_DIM, EditorIcons.INFO);
            ImGui.sameLine();
            ui.status(status == null || status.isBlank() ? text("editor.level_editor_controller.ready_1axoqr") : status,
                    ImGui.getContentRegionAvailX() - right - 16);
            ImGui.sameLine(ImGui.getWindowWidth() - right - 14);
            ui.dim(place);
            ImGui.sameLine(0, 20);
            ui.dim(layer);
            ImGui.sameLine(0, 20);
            ui.dim(mode);
        }
        ImGui.end();
        ImGui.popStyleColor();
        ImGui.popStyleVar();
    }

    // ---------------------------------------------------------------- command palette

    void openCommandPalette() {
        commandPaletteOpen = true;
        commandPaletteFocus = true;
    }

    void closeCommandPalette() {
        commandPaletteOpen = false;
        commandFilter.set("");
    }

    boolean isCommandPaletteOpen() { return commandPaletteOpen; }

    private void drawCommandPalette(Frame frame) {
        if (!commandPaletteOpen) return;
        EditorCommandPalette palette = EditorCommandPalette.forController(frame.controller());
        ImGuiViewport viewport = ImGui.getMainViewport();
        float width = Math.min(560, viewport.getSizeX() - 80);
        ImGui.setNextWindowPos(viewport.getPosX() + (viewport.getSizeX() - width) / 2, viewport.getPosY() + 90);
        ImGui.setNextWindowSize(width, 0);
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 10, 10);
        ImGui.pushStyleColor(ImGuiCol.WindowBg, EditorChromeTheme.rgba(0x1D2128, 1f));
        ImGui.pushStyleVar(ImGuiStyleVar.WindowBorderSize, 1);
        if (ImGui.begin("##commands", ImGuiWindowFlags.NoDecoration | ImGuiWindowFlags.NoDocking
                | ImGuiWindowFlags.NoSavedSettings | ImGuiWindowFlags.AlwaysAutoResize)) {
            if (commandPaletteFocus) {
                ImGui.setKeyboardFocusHere();
                commandPaletteFocus = false;
            }
            ImGui.setNextItemWidth(-1);
            boolean submitted = ui.search("##commandFilter", commandFilter, text("editor.desktop.type_command"), imgui.flag.ImGuiInputTextFlags.EnterReturnsTrue);
            String query = commandFilter.get().trim().toLowerCase(UiMessages.locale());
            Runnable first = null;
            int shown = 0;
            ImGui.beginChild("##commandList", 0, 300, false);
            // The engine catalogue contains editing actions shared by both editor hosts.
            var commands = new java.util.ArrayList<>(palette.actionCommands(frame.dispatch()));
            commands.addAll(frame.playtests());
            commands.addAll(frame.workspaces());
            commands.addAll(frame.projects());
            for (var command : commands) {
                if (!query.isEmpty() && !command.label().toLowerCase(UiMessages.locale()).contains(query)) continue;
                if (first == null) first = command.action();
                if (ui.selectable("command" + shown, command.label(), shown == 0)) {
                    closeCommandPalette();
                    command.action().run();
                }
                sprites.kit().mark("command-" + command.label());
                shown++;
            }
            ImGui.endChild();
            if (submitted && first != null) {
                closeCommandPalette();
                first.run();
            }
            if (ImGui.isKeyPressed(ImGuiKey.Escape)) closeCommandPalette();
        }
        ImGui.end();
        ImGui.popStyleVar(2);
        ImGui.popStyleColor();
    }

    private static String hex(Integer value) {
        return value == null ? "-" : "$" + Integer.toHexString(value).toUpperCase(Locale.ROOT);
    }

    @Override
    public void close() {
        atlas.close();
        ghostAtlas.close();
        objectArt.close();
        stamps.close();
        overview.close();
        sprites.close();
    }
}
