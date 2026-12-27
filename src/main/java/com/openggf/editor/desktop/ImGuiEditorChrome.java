package com.openggf.editor.desktop;

import com.openggf.control.InputHandler;
import com.openggf.control.MenuInput;
import com.openggf.editor.EditorCommandPalette;
import com.openggf.editor.EditorCanvasNavigation;
import com.openggf.editor.EditorHierarchyDepth;
import com.openggf.editor.EditorWindowChrome;
import com.openggf.editor.FileDialogs;
import com.openggf.editor.stageplay.StageplayWorkspace;
import com.openggf.editor.stageplay.StageplayWorkspace.Action;
import com.openggf.editor.welcome.EditorGuidedTour;
import com.openggf.i18n.UiMessages;
import com.openggf.platform.HostWindow;
import com.openggf.platform.PlatformRuntime;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.List;

/**
 * OpenGGF's {@link EditorWindowChrome} implemented with Dear ImGui: menu bar, toolbar, docked
 * library and inspector, status bar and command palette at window resolution, with the level
 * filling the dock's central node at whole pixels. The engine discovers this class
 * through {@code META-INF/services}; every edit goes through the engine's editor controller.
 */
public final class ImGuiEditorChrome implements EditorWindowChrome {
    private static final int CANVAS_MARGIN = 10;
    private static final int CAPTION_HEIGHT = 20;

    private final EditorChromeHost host = new EditorChromeHost();
    private DesktopMemory memory;
    private FileDialogs files;
    private EditorChromeShell shell;
    private StageplayChromeShell stageplayShell;
    private StageplayFormView stageplayForm;
    private SpriteStudioShell spriteStudio;
    private boolean menuController;
    private Host engine;
    private boolean active;
    private double mouseX = -1, mouseY = -1;
    /** Whether the pointer has moved since the editor came up; one that only happens to lie on a button points at nothing. */
    private boolean pointing;
    /** The least room in which the panels stand comfortably beside the level. */
    private static final int WIDE = 1280, HIGH = 720;
    private boolean madeRoom;
    private boolean veiled;
    /** The visit to the studio and the count of the editor's messages when it was last looked at. */
    private int studioVisit, statusSeen;
    private boolean viewportOverridden;
    /** Room for the level and for the scene, as the last frame left it. */
    private EditorChromeShell.Area canvas, stage;
    private final int[] game = new int[5];
    private EditorCanvasNavigation.Frame level;
    /** Actions and commands chosen while drawing; they run at the next editor tick. */
    private final ArrayDeque<Runnable> pending = new ArrayDeque<>();

    public ImGuiEditorChrome() { }

    /** For tests, which remember nothing between them and must not open windows. */
    ImGuiEditorChrome(DesktopMemory memory, FileDialogs files) {
        this.memory = memory;
        this.files = files;
    }

    @Override
    public void init(Host engine, float framebufferScale) {
        this.engine = engine;
        if (memory == null) memory = new DesktopMemory(PlatformRuntime.storage().saves().resolve("editor-hub/desktop.json"));
        if (files == null) files = new NativeFiles(memory);
        host.init(framebufferScale, memory.layout(), false);
        imgui.ImGui.setAssertCallback(new EditorFault(engine::rescue, () -> memory.layout("")));
        shell = new EditorChromeShell(host, memory);
        stageplayShell = new StageplayChromeShell(host);
        stageplayForm = new StageplayFormView(host);
        spriteStudio = new SpriteStudioShell(host, files, memory);
    }

    @Override
    public FileDialogs fileDialogs() { return files; }

    @Override
    public boolean setActive(boolean editorFrame) {
        boolean before = active;
        active = editorFrame && host.isInitialized();
        if (before && !active) host.letGo();
        else if (active && !before) {
            pointing = false;
            host.onMouseMove(-Float.MAX_VALUE, -Float.MAX_VALUE);
            makeRoom(PlatformRuntime.window());
        }
        if (!active && shell != null) shell.closeCommandPalette();
        if (!active && stageplayShell != null) stageplayShell.closeCommandPalette();
        return active;
    }

    @Override
    public boolean handlesMenu(com.openggf.editor.project.EditorProjectMenu menu) {
        return !menuController && (menu.formView() != null || menu.actionView()!=null) && !menu.capturesText() && !menu.showingDetails();
    }

    @Override
    public boolean isActive() { return active; }

    @Override
    public int[] gameViewport(int windowWidth, int windowHeight, int framebufferWidth, int framebufferHeight,
                              int logicalWidth, int logicalHeight) {
        level = null;
        if (!active) {
            if (!viewportOverridden) return null;
            viewportOverridden = false;
            return new int[0];
        }
        float sx = windowWidth > 0 ? framebufferWidth / (float) windowWidth : 1f;
        float sy = windowHeight > 0 ? framebufferHeight / (float) windowHeight : 1f;
        EditorChromeShell.Area area = stageplayActive() ? stage : canvas;
        if (area == null) area = new EditorChromeShell.Area(0, 0, windowWidth, windowHeight);
        if (showsLevel()) level = levelFrame(area, EditorChromeShell.levelAlone(engine.controller()) ? 0 : EditorChromeShell.CAPTION, sx, sy, framebufferHeight);
        int ax = Math.round((area.x() + CANVAS_MARGIN) * sx);
        int ay = Math.round((area.y() + CANVAS_MARGIN) * sy);
        int aw = Math.max(1, Math.round((area.width() - 2 * CANVAS_MARGIN) * sx));
        int ah = Math.max(1, Math.round((area.height() - 2 * CANVAS_MARGIN - CAPTION_HEIGHT) * sy));
        int[] fit = stageplayActive() ? StageplayChromeShell.fitPreview(ax, ay, aw, ah, logicalWidth, logicalHeight)
                : EditorChromeHost.fitCanvasViewport(ax, ay, aw, ah, logicalWidth, logicalHeight);
        // Remember the window-space rectangle for the canvas frame drawn by the shell.
        game[0] = Math.round(fit[0] / sx);
        game[1] = Math.round(fit[1] / sy);
        game[2] = Math.round(fit[2] / sx);
        game[3] = Math.round(fit[3] / sy);
        game[4] = fit[4];
        viewportOverridden = true;
        return new int[] {fit[0], framebufferHeight - fit[1] - fit[3], fit[2], fit[3]};
    }

    /** Whether the level itself is on show, not one of its blocks, a scene or a sprite. */
    private boolean showsLevel() {
        return engine != null && !stageplayActive() && !studioActive() && engine.controller() != null
                && engine.controller().currentLevel() != null && engine.controller().depth() == EditorHierarchyDepth.WORLD;
    }

    /**
     * The whole of the area but for a strip below, at the size that shows about as much of the level as the game does
     * from top to bottom. A panel that is dragged wider hides a piece of the level; it does not make it smaller.
     */
    static EditorCanvasNavigation.Frame levelFrame(EditorChromeShell.Area area, float strip, float sx, float sy, int windowHeight) {
        int x = Math.round(area.x() * sx), y = Math.round(area.y() * sy);
        int width = Math.max(1, Math.round((area.x() + area.width()) * sx) - x);
        int height = Math.max(1, Math.round((area.y() + area.height() - strip) * sy) - y);
        return new EditorCanvasNavigation.Frame(windowHeight, x, y, width, height, Math.max(1, Math.min(width / 160, height / 220)), 0, 0, 0);
    }

    @Override
    public EditorCanvasNavigation.Frame canvas() { return level; }

    /** Where the engine has drawn the level, in window coordinates. */
    private EditorChromeShell.Game drawn(float sx, float sy) {
        var frame = engine.controller().canvasView().frame();
        if (frame == null) return new EditorChromeShell.Game(game[0], game[1], game[2], game[3], false, game[4]);
        return new EditorChromeShell.Game(frame.x() / sx, frame.y() / sy, frame.width() / sx, frame.height() / sy, true, frame.scale() / sx);
    }

    @Override
    public void render(int windowWidth, int windowHeight, int framebufferWidth, int framebufferHeight) {
        if (!active) return;
        host.beginFrame(windowWidth, windowHeight, framebufferWidth, framebufferHeight);
        boolean whole = false;
        try {
            draw(windowWidth, windowHeight, framebufferWidth, framebufferHeight);
            if (files.waiting()) veil();
            whole = true;
        } finally { if (whole) host.endFrameAndRender(); else host.abandonFrame(); }
        String layout = host.changedLayout();
        if (layout != null) memory.layout(layout);
    }

    /**
     * Playtest, save and project commands switch modes and load levels; that belongs in the
     * editor tick, not after the frame's final display pass, so drawing only queues them.
     */
    private void draw(int windowWidth, int windowHeight, int framebufferWidth, int framebufferHeight) {
        if (studioActive()) spriteStudio.draw(engine.spriteStudio(), tour(), pending::addLast);
        else if (stageplayActive()) {
            boolean form = handlesMenu(engine.stageplay().menu());
            imgui.ImGui.beginDisabled(form || engine.stageplay().pickingPosition());
            try {
                stage = stageplayShell.draw(new StageplayChromeShell.Frame(engine.stageplay(), pending::addLast,
                        game[0], game[1], game[2], game[3], game[4]));
            } finally { imgui.ImGui.endDisabled(); }
            if (form) stageplayForm.draw(engine.stageplay().menu(), pending::addLast);
        } else {
            var palette = EditorCommandPalette.forController(engine.controller());
            shell.setEditDispatcher(pending::addLast);
            canvas = shell.draw(new EditorChromeShell.Frame(engine.controller(),
                    action -> pending.addLast(() -> engine.dispatch(action)), engine.spriteStudio(),
                    queued(palette.extraCommands(EditorCommandPalette.Group.PROJECT)),
                    queued(palette.extraCommands(EditorCommandPalette.Group.PLAYTEST)),
                    queued(workspaces(palette)),
                    drawn(framebufferWidth / (float) Math.max(1, windowWidth), framebufferHeight / (float) Math.max(1, windowHeight))));
        }
    }

    /** While one of the computer's file windows is open the editor waits, and says so. */
    private void veil() {
        var viewport = imgui.ImGui.getMainViewport();
        var list = imgui.ImGui.getForegroundDrawList();
        var ui = host.ui();
        float x = viewport.getPosX(), y = viewport.getPosY(), width = viewport.getSizeX(), height = viewport.getSizeY();
        list.addRectFilled(x, y, x + width, y + height, EditorChromeTheme.rgba(0x0B0D11, .62f));
        imgui.ImGui.pushFont(host.bodyFont(), EditorChromeHost.BODY_SIZE);
        String words = UiMessages.text("editor.desktop.files.waiting");
        float room = Math.min(460, width - 80), half = 24, middle = x + width / 2;
        var lines = ui.wrap(words, room);
        for (String line : lines) half = Math.max(half, ui.width(line) / 2 + 28);
        float tall = lines.size() * ui.linePitch() - 4 + 36, top = y + (height - tall) / 2;
        list.addRectFilled(middle - half, top, middle + half, top + tall, EditorChromeTheme.rgba(0x262B35, 1), 8);
        ui.centredLines(list, middle, top + 18, room, EditorChromeTheme.rgba(0xE6E9EF, 1), words);
        imgui.ImGui.popFont();
    }

    /** Route tapes are only drawn by the engine's own editor; here the command would open nothing. */
    static List<EditorCommandPalette.HostCommand> workspaces(EditorCommandPalette palette) {
        return palette.extraCommands(EditorCommandPalette.Group.EDITOR).stream()
                .filter(command -> !command.label().equals(UiMessages.text("editor.host.route_tapes_workspace"))).toList();
    }

    private List<EditorCommandPalette.HostCommand> queued(List<EditorCommandPalette.HostCommand> commands) {
        return commands.stream().map(command -> new EditorCommandPalette.HostCommand(command.label(), command.shortcut(),
                () -> pending.addLast(command.action()))).toList();
    }

    @Override
    public boolean update(InputHandler input) {
        // Recovery copies are kept on every page; only the level view says so each time.
        if (ownsWelcomeTick() && !isStroking() && engine.controller() != null && engine.controller().projects() != null)
            engine.controller().projects().tickWelcome(engine.controller().editGeneration(), false);
        if (files.waiting() && !veiled) host.letGo();
        veiled = files.waiting();
        if (files.tick(input) || guides(input)) return true;
        if (studioActive()) {
            runPending();
            spriteStudio.update(input);
            repeatStatus();
            // The tick that leaves is the studio's too: its last key must not reach the level.
            return true;
        }
        if (shell != null) shell.tick(engine.controller());
        boolean wasStageplay = stageplayActive();
        boolean nativeForm = wasStageplay && handlesMenu(engine.stageplay().menu());
        menuController = MenuInput.controller(input);
        // Controller directing retains the shared HUD, including its field browser and mappings.
        if (nativeForm && menuController) engine.stageplay().menu().update(input);
        runPending();
        if (stageplayActive()) engine.stageplay().setCameraInputEnabled(!paletteOpen() && !host.wantsTextInput() && !engine.stageplay().menu().isOpen());
        // Consume the transition tick too: a click or held key cannot paint terrain on exit.
        if (wasStageplay || stageplayActive() || studioActive() || paletteOpen()) return true;
        return paintsGround(input);
    }

    /** One of these that cannot be carried out says why, and the editor stays open with the work in it. */
    private void runPending() {
        while (!pending.isEmpty()) {
            var command = pending.removeFirst();
            if (engine.controller() == null) command.run(); else engine.controller().attempt(command);
        }
    }

    /** The key the button for painting the ground names. The level gets every other key. */
    private boolean paintsGround(InputHandler input) {
        if (shell == null || input.isAnyModifierDown() || !input.isKeyPressed(GLFW.GLFW_KEY_D)) return false;
        var controller = engine.controller();
        if (controller == null || controller.currentLevel() == null || !controller.pictures().paintsGround()) return false;
        controller.pictures().paintGround();
        return true;
    }

    /** The studio hides the status bar, so it says itself what became of saving and the like. */
    private void repeatStatus() {
        var controller = engine.controller();
        if (controller == null) return;
        int visit = engine.spriteStudio().visits();
        if (visit == studioVisit && controller.statusCount() != statusSeen) spriteStudio.say(controller.statusText());
        studioVisit = visit;
        statusSeen = controller.statusCount();
    }

    private EditorGuidedTour tour() {
        var projects = engine == null || engine.controller() == null ? null : engine.controller().projects();
        return projects == null ? null : projects.tour();
    }

    /** The tour goes on, also with the keys its card names. Returns whether this tick was one of them. */
    private boolean guides(InputHandler input) {
        var tour = tour();
        if (tour == null || stageplayActive()) return false;
        shell.tour.tick(tour);
        if (!tour.isActive() || !input.isAltDown()) return false;
        if (studioActive() ? tour.currentStep() != EditorGuidedTour.Step.DRAW_SPRITE || !spriteStudio.takesKeys()
                : paletteOpen() || EditorChromeShell.levelAlone(engine.controller())) return false;
        if (MenuInput.textKeyPressed(input, GLFW.GLFW_KEY_RIGHT)) tour.skipStep();
        else if (MenuInput.textKeyPressed(input, GLFW.GLFW_KEY_LEFT) && tour.canGoBack()) tour.previousStep();
        else return false;
        return true;
    }

    private boolean stageplayActive() { return engine != null && engine.stageplay() != null && engine.stageplay().active(); }

    SpriteStudioShell spriteStudio() { return spriteStudio; }
    EditorChromeShell levelEditor() { return shell; }

    private boolean studioActive() { return engine != null && engine.spriteStudio() != null && engine.spriteStudio().active(); }

    private boolean paletteOpen() {
        return stageplayActive() ? stageplayShell != null && stageplayShell.isCommandPaletteOpen()
                : shell != null && shell.isCommandPaletteOpen();
    }

    /** The game's window starts small. It grows once, when the editor first opens; after that its size is the creator's. */
    void makeRoom(HostWindow window) {
        if (madeRoom || window == null || !window.windowed() || window.maximized()) return;
        madeRoom = true;
        var size = window.size();
        var most = window.availableClientSize();
        int width = Math.max(size.width(), most.width() > 0 ? Math.min(WIDE, most.width()) : WIDE);
        int height = Math.max(size.height(), most.height() > 0 ? Math.min(HIGH, most.height()) : HIGH);
        if (width == size.width() && height == size.height()) return;
        window.resize(width, height);
        stayInTheMiddle(size, width, height);
    }

    /** Wayland grows a window around its middle. Everywhere else its top left corner stays, so that has to move out. */
    private static void stayInTheMiddle(HostWindow.Size before, int width, int height) {
        long window = GLFW.glfwGetCurrentContext();
        if (window == 0 || GLFW.glfwGetPlatform() == GLFW.GLFW_PLATFORM_WAYLAND) return;
        int[] x = new int[1], y = new int[1], left = new int[1], top = new int[1], right = new int[1], bottom = new int[1];
        GLFW.glfwGetWindowPos(window, x, y);
        GLFW.glfwGetWindowFrameSize(window, left, top, right, bottom);
        var monitors = GLFW.glfwGetMonitors();
        for (int i = 0; monitors != null && i < monitors.limit(); i++) {
            int[] areaX = new int[1], areaY = new int[1], wide = new int[1], high = new int[1];
            GLFW.glfwGetMonitorWorkarea(monitors.get(i), areaX, areaY, wide, high);
            int middleX = x[0] + before.width() / 2 - areaX[0], middleY = y[0] + before.height() / 2 - areaY[0];
            if (middleX < 0 || middleY < 0 || middleX >= wide[0] || middleY >= high[0]) continue;
            GLFW.glfwSetWindowPos(window, corner(x[0], width - before.width(), areaX[0] + left[0], areaX[0] + wide[0] - right[0] - width),
                    corner(y[0], height - before.height(), areaY[0] + top[0], areaY[0] + high[0] - bottom[0] - height));
            return;
        }
    }

    /** Where a side that was at {@code at} begins once the window has grown, no nearer the edges of the screen than these. */
    static int corner(int at, int grown, int first, int last) { return Math.clamp(at - grown / 2, first, Math.max(first, last)); }

    @Override
    public boolean mouseMove(double x, double y) {
        pointing |= x != mouseX || y != mouseY;
        mouseX = x;
        mouseY = y;
        if (active && pointing) host.onMouseMove(x, y);
        return true;
    }

    @Override
    public boolean mouseButton(int button, int action) {
        if (action == GLFW.GLFW_PRESS) menuController = false;
        if (!active) return true;
        if (files.waiting()) return action == GLFW.GLFW_RELEASE;
        if (!pointing && action == GLFW.GLFW_PRESS) {
            // What lies under a pointer that has not moved is only found out now, so this press is the window's alone.
            pointing = true;
            host.onMouseMove(mouseX, mouseY);
            host.onMouseButton(button, action);
            return false;
        }
        host.onMouseButton(button, action);
        // Releases always reach the engine so a stroke that started in the canvas can finish.
        return action == GLFW.GLFW_RELEASE || (!stageplayActive() && !studioActive() && !paletteOpen() && !host.wantsMouse());
    }

    @Override
    public boolean scroll(double xOffset, double yOffset) {
        if (!active) return true;
        if (files.waiting() || !pointing) return false;
        host.onScroll(xOffset, yOffset);
        return !stageplayActive() && !studioActive() && !paletteOpen() && !host.wantsMouse();
    }

    @Override
    public boolean key(int key, int action, int mods) {
        if (action == GLFW.GLFW_PRESS) menuController = false;
        if (!active) return true;
        if (files.waiting()) return action == GLFW.GLFW_RELEASE || key == GLFW.GLFW_KEY_ESCAPE;
        host.onKey(key, action, mods);
        if (studioActive()) return action == GLFW.GLFW_RELEASE || spriteStudio.takesKeys();
        // Esc closes an open menu or list first, and only that.
        if (key == GLFW.GLFW_KEY_ESCAPE && action == GLFW.GLFW_PRESS && host.isInitialized() && host.ui().dismissPopup()) return false;
        StageplayWorkspace workspace = engine == null ? null : engine.stageplay();
        if(workspace!=null&&workspace.pickingPosition())return action==GLFW.GLFW_RELEASE
                ||key==GLFW.GLFW_KEY_LEFT||key==GLFW.GLFW_KEY_RIGHT||key==GLFW.GLFW_KEY_UP||key==GLFW.GLFW_KEY_DOWN
                ||key==GLFW.GLFW_KEY_ENTER||key==GLFW.GLFW_KEY_ESCAPE||key==GLFW.GLFW_KEY_S||key==GLFW.GLFW_KEY_LEFT_SHIFT||key==GLFW.GLFW_KEY_RIGHT_SHIFT;
        if (workspace != null && key == GLFW.GLFW_KEY_F4 && action == GLFW.GLFW_PRESS) {
            pending.addLast(() -> {
                if (workspace.active()) workspace.deactivate(); else workspace.activate();
                if (shell != null) shell.closeCommandPalette();
                if (stageplayShell != null) stageplayShell.closeCommandPalette();
            });
            return false;
        }
        if (stageplayActive() && handlesMenu(workspace.menu())) {
            if (action == GLFW.GLFW_PRESS) {
                if (key == GLFW.GLFW_KEY_F1) stageplayForm.toggleHelp();
                if (key == GLFW.GLFW_KEY_ESCAPE && !stageplayForm.closeHelp()) pending.addLast(workspace.menu()::close);
                if (key == GLFW.GLFW_KEY_ENTER && workspace.menu().formView()!=null && !host.wantsTextInput()
                        && (!host.isInitialized() || !imgui.ImGui.isAnyItemFocused())) pending.addLast(workspace.menu()::submit);
            }
            return false;
        }
        if (stageplayActive()) return stageplayKey(workspace, key, action, mods);
        if (key == GLFW.GLFW_KEY_F1 && action == GLFW.GLFW_PRESS) {
            if (shell.isCommandPaletteOpen()) shell.closeCommandPalette();
            else shell.openCommandPalette();
            return false;
        }
        return action == GLFW.GLFW_RELEASE || (!paletteOpen() && !host.wantsKeyboard());
    }

    private boolean stageplayKey(StageplayWorkspace workspace, int key, int action, int mods) {
        if (action == GLFW.GLFW_RELEASE) return true;
        // Shared camera input must see modifiers even if a movement key was held first.
        if (key == GLFW.GLFW_KEY_LEFT_CONTROL || key == GLFW.GLFW_KEY_RIGHT_CONTROL
                || key == GLFW.GLFW_KEY_LEFT_SUPER || key == GLFW.GLFW_KEY_RIGHT_SUPER) return true;
        if (workspace.recording()) {
            if (action == GLFW.GLFW_PRESS && (key == GLFW.GLFW_KEY_SPACE || key == GLFW.GLFW_KEY_ESCAPE)) {
                pending.addLast(workspace::stop);
                return false;
            }
            if (workspace.recordingCamera()) return StageplayWorkspace.cameraMotionKey(key);
            return key == GLFW.GLFW_KEY_W || key == GLFW.GLFW_KEY_A || key == GLFW.GLFW_KEY_S || key == GLFW.GLFW_KEY_D;
        }
        boolean control = (mods & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_SUPER)) != 0;
        if (workspace.cameraMode() && !control && !paletteOpen() && !host.wantsTextInput()
                && StageplayWorkspace.cameraMotionKey(key)) return true;
        if (action != GLFW.GLFW_PRESS) return false;
        if (key == GLFW.GLFW_KEY_F1) { stageplayShell.toggleCommandPalette(); return false; }
        if (key == GLFW.GLFW_KEY_ESCAPE && paletteOpen()) { stageplayShell.closeCommandPalette(); return false; }
        if (paletteOpen() || host.wantsKeyboard()) return false;
        boolean shift = (mods & GLFW.GLFW_MOD_SHIFT) != 0;
        Action command = null;
        if (control) {
            if (key == GLFW.GLFW_KEY_S) command = shift ? Action.SAVE_AS : Action.SAVE;
            else if (key == GLFW.GLFW_KEY_Z) command = shift ? Action.REDO : Action.UNDO;
            else if (key == GLFW.GLFW_KEY_Y) command = Action.REDO;
        } else {
            if (key == GLFW.GLFW_KEY_SPACE) command = Action.PLAY;
            else if (key == GLFW.GLFW_KEY_C) command = Action.CAMERA_MODE;
            else if (key == GLFW.GLFW_KEY_R) command = workspace.cameraMode() ? Action.RECORD_CAMERA : Action.RECORD;
            else if (key == GLFW.GLFW_KEY_K) command = workspace.cameraMode() ? Action.SET_CAMERA_KEY : Action.SET_KEY;
            else if (key == GLFW.GLFW_KEY_ESCAPE && workspace.cameraMode()) command = Action.CAMERA_MODE;
            else if (key == GLFW.GLFW_KEY_DELETE) command = Action.DELETE_KEY;
            else if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) {
                int direction = key == GLFW.GLFW_KEY_LEFT ? -1 : 1;
                pending.addLast(() -> workspace.seek(workspace.controller().frame() + direction * (shift ? 60 : 1)));
            } else if (key == GLFW.GLFW_KEY_HOME) pending.addLast(() -> workspace.seek(0));
            else if (key == GLFW.GLFW_KEY_END) pending.addLast(() -> workspace.seek(workspace.controller().document().durationFrames() - 1));
        }
        if (command != null) {
            Action chosen = command;
            pending.addLast(() -> workspace.invoke(chosen));
        }
        return false;
    }

    @Override
    public boolean character(int codepoint) {
        if (!active) return true;
        if (files.waiting()) return false;
        host.onChar(codepoint);
        return !host.wantsTextInput();
    }

    @Override
    public boolean showStamps() { return shell != null && !stageplayActive() && !studioActive() && shell.showStamps(); }

    @Override
    public boolean showOverview() { return shell != null && !stageplayActive() && !studioActive() && shell.showOverview(engine.controller()); }

    @Override
    public boolean ownsWelcomeTick() { return active && (studioActive() || stageplayActive()); }

    /** A drag in the level or in a drawing goes on; a copy of the work waits until it is done. */
    @Override
    public boolean isStroking() {
        if (!active || engine == null) return false;
        if (studioActive()) return spriteStudio.stroking();
        var controller = engine.controller();
        return controller != null && (controller.canvas().active() || controller.groundBrush().drawing());
    }

    @Override
    public void finishPendingEdits() { if (spriteStudio != null) spriteStudio.finishPendingEdits(); }

    @Override
    public void focus(boolean focused) {
        host.onFocus(focused);
    }

    @Override
    public void close() {
        pending.clear();
        if (host.isInitialized()) memory.layout(host.layout());
        if (shell != null) shell.close();
        if (spriteStudio != null) spriteStudio.close();
        host.close();
    }
}
