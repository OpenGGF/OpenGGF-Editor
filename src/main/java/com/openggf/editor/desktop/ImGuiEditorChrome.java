package com.openggf.editor.desktop;

import com.openggf.control.InputHandler;
import com.openggf.editor.EditorCommandPalette;
import com.openggf.editor.EditorWindowChrome;
import com.openggf.editor.stageplay.StageplayWorkspace;
import com.openggf.editor.stageplay.StageplayWorkspace.Action;
import com.openggf.i18n.UiMessages;
import com.openggf.platform.HostWindow;
import com.openggf.platform.PlatformRuntime;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.List;

/**
 * OpenGGF's {@link EditorWindowChrome} implemented with Dear ImGui: menu bar, toolbar, docked
 * library and inspector, status bar and command palette at window resolution, with the game
 * fitted at an integer scale inside the dock's central node. The engine discovers this class
 * through {@code META-INF/services}; every edit goes through the engine's editor controller.
 */
public final class ImGuiEditorChrome implements EditorWindowChrome {
    private static final int CANVAS_MARGIN = 10;
    private static final int CAPTION_HEIGHT = 20;

    private final EditorChromeHost host = new EditorChromeHost();
    private EditorChromeShell shell;
    private StageplayChromeShell stageplayShell;
    private StageplayFormView stageplayForm;
    private SpriteStudioShell spriteStudio;
    private boolean menuController;
    private Host engine;
    private boolean active;
    private double mouseX = -1, mouseY = -1;
    /** The least room in which the panels stand comfortably beside the level. */
    private static final int WIDE = 1280, HIGH = 720;
    private boolean madeRoom;
    private boolean viewportOverridden;
    private EditorChromeShell.Area canvas;
    private final int[] game = new int[5];
    /** Actions and commands chosen while drawing; they run at the next editor tick. */
    private final ArrayDeque<Runnable> pending = new ArrayDeque<>();

    @Override
    public void init(Host engine, float framebufferScale) {
        this.engine = engine;
        host.init(framebufferScale);
        shell = new EditorChromeShell(host);
        stageplayShell = new StageplayChromeShell(host);
        stageplayForm = new StageplayFormView(host);
        spriteStudio = new SpriteStudioShell(host);
    }

    @Override
    public boolean setActive(boolean editorFrame) {
        boolean before = active;
        active = editorFrame && host.isInitialized();
        if (before && !active) host.letGo();
        else if (active && !before) { host.onMouseMove(mouseX, mouseY); makeRoom(PlatformRuntime.window()); }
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
        if (!active) {
            if (!viewportOverridden) return null;
            viewportOverridden = false;
            return new int[0];
        }
        float sx = windowWidth > 0 ? framebufferWidth / (float) windowWidth : 1f;
        float sy = windowHeight > 0 ? framebufferHeight / (float) windowHeight : 1f;
        EditorChromeShell.Area area = canvas != null ? canvas
                : new EditorChromeShell.Area(0, 0, windowWidth, windowHeight);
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

    @Override
    public void render(int windowWidth, int windowHeight, int framebufferWidth, int framebufferHeight) {
        if (!active) return;
        host.beginFrame(windowWidth, windowHeight, framebufferWidth, framebufferHeight);
        // Playtest, save and project commands switch modes and load levels; that belongs in the
        // editor tick, not after the frame's final display pass, so drawing only queues them.
        try {
            if (studioActive()) spriteStudio.draw(engine.spriteStudio(), pending::addLast);
            else if (stageplayActive()) {
                boolean form = handlesMenu(engine.stageplay().menu());
                imgui.ImGui.beginDisabled(form || engine.stageplay().pickingPosition());
                try {
                    canvas = stageplayShell.draw(new StageplayChromeShell.Frame(engine.stageplay(), pending::addLast,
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
                        game[0], game[1], game[2], game[3], game[4]));
            }
        } finally { host.endFrameAndRender(); }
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
        if (studioActive()) {
            while (!pending.isEmpty()) pending.removeFirst().run();
            spriteStudio.update(input);
            // The tick that leaves is the studio's too: its last key must not reach the level.
            return true;
        }
        if (shell != null) shell.sprites().tick();
        boolean wasStageplay = stageplayActive();
        boolean nativeForm = wasStageplay && handlesMenu(engine.stageplay().menu());
        menuController = com.openggf.control.MenuInput.controller(input);
        // Controller directing retains the shared HUD, including its field browser and mappings.
        if (nativeForm && menuController) engine.stageplay().menu().update(input);
        while (!pending.isEmpty()) pending.removeFirst().run();
        if (stageplayActive()) engine.stageplay().setCameraInputEnabled(!paletteOpen() && !host.wantsTextInput() && !engine.stageplay().menu().isOpen());
        // Consume the transition tick too: a click or held key cannot paint terrain on exit.
        return wasStageplay || stageplayActive() || studioActive() || paletteOpen();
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
        if (width != size.width() || height != size.height()) window.resize(width, height);
    }

    @Override
    public boolean mouseMove(double x, double y) {
        mouseX = x;
        mouseY = y;
        if (active) host.onMouseMove(x, y);
        return true;
    }

    @Override
    public boolean mouseButton(int button, int action) {
        if (action == GLFW.GLFW_PRESS) menuController = false;
        if (!active) return true;
        host.onMouseButton(button, action);
        // Releases always reach the engine so a stroke that started in the canvas can finish.
        return action == GLFW.GLFW_RELEASE || (!stageplayActive() && !studioActive() && !paletteOpen() && !host.wantsMouse());
    }

    @Override
    public boolean scroll(double xOffset, double yOffset) {
        if (!active) return true;
        host.onScroll(xOffset, yOffset);
        return !stageplayActive() && !studioActive() && !paletteOpen() && !host.wantsMouse();
    }

    @Override
    public boolean key(int key, int action, int mods) {
        if (action == GLFW.GLFW_PRESS) menuController = false;
        if (!active) return true;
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
        host.onChar(codepoint);
        return !host.wantsTextInput();
    }

    @Override
    public boolean showStamps() { return shell != null && !stageplayActive() && !studioActive() && shell.showStamps(); }

    @Override
    public void finishPendingEdits() { if (spriteStudio != null) spriteStudio.finishPendingEdits(); }

    @Override
    public void focus(boolean focused) {
        host.onFocus(focused);
    }

    @Override
    public void close() {
        pending.clear();
        if (shell != null) shell.close();
        if (spriteStudio != null) spriteStudio.close();
        host.close();
    }
}
