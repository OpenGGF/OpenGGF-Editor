package com.openggf.editor.desktop;

import com.openggf.InputBindingFactory;
import com.openggf.camera.Camera;
import com.openggf.control.InputHandler;
import com.openggf.control.MenuInput;
import com.openggf.editor.EditorCanvasCamera;
import com.openggf.editor.EditorCommand;
import com.openggf.editor.EditorCommandPalette;
import com.openggf.editor.EditorInputHandler;
import com.openggf.editor.EditorWindowChrome;
import com.openggf.editor.EditorStockObjectPalette;
import com.openggf.editor.LevelEditorController;
import com.openggf.editor.ground.GroundSession;
import com.openggf.editor.project.EditorProjectDocument;
import com.openggf.editor.project.EditorProjectMetadata;
import com.openggf.editor.project.EditorProjectWorkspace;
import com.openggf.editor.project.EditorProjectWorkspace.Adoption;
import com.openggf.editor.sprite.SpriteStudioSession;
import com.openggf.editor.sprite.SpriteStudioWorkspace;
import com.openggf.game.GameId;
import com.openggf.game.GameModule;
import com.openggf.game.common.CommonObjectPlacementEncoding;
import com.openggf.game.session.EditorCursorState;
import com.openggf.game.session.SessionManager;
import com.openggf.game.sonic2.Sonic2GameModule;
import com.openggf.game.sonic2.objects.Sonic2ObjectRegistry;
import com.openggf.graphics.GraphicsManager;
import com.openggf.level.AbstractLevel;
import com.openggf.level.Block;
import com.openggf.level.Chunk;
import com.openggf.level.ChunkDesc;
import com.openggf.level.Level;
import com.openggf.level.Palette;
import com.openggf.level.Pattern;
import com.openggf.level.SolidTile;
import com.openggf.level.objects.ObjectSpawn;
import com.openggf.level.objects.creation.CreationBehaviour;
import com.openggf.level.objects.creation.CreationSounds;
import com.openggf.editor.persistence.FullLevelExporter;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.lwjgl.glfw.GLFW.*;

/**
 * The desktop Sprite Studio with a real project and no game, driven the way a window drives it: the
 * chrome sees every event first and the engine's input handler gets what the chrome lets through.
 */
final class StudioBench implements AutoCloseable {
    EditorProjectDocument document;
    String brush;
    boolean askedForProject;
    /** What the level on screen becomes when the studio asks for a project. */
    EditorProjectDocument offered;
    int saves;
    String status = "";
    /** Every sound a creator listened to, as "moment sound". */
    final List<String> heard = new ArrayList<>();
    /** What the level editor's own commands do; nothing unless a test wants them. */
    Consumer<EditorInputHandler.Action> actions = action -> { };
    final LevelEditorController controller = new LevelEditorController();
    final SpriteStudioWorkspace workspace;
    final FileWindows files = new FileWindows();
    final ImGuiEditorChrome chrome;
    /** Moves the view over the level as the engine does. */
    private final EditorCanvasCamera canvas = new EditorCanvasCamera();
    Camera camera = new Camera();
    /** The level editor's own keys, mouse and commands; null while a test sends commands itself. */
    EditorInputHandler editor;
    final InputHandler input = new InputHandler(InputBindingFactory.standaloneSupplier(), List::of);
    private final Offscreen surface;
    private final int width, height, density;

    StudioBench(EditorProjectDocument open, int width, int height, int density) { this(open, width, height, density, true); }

    /** With {@code own} false it draws in the context of a game that is running. */
    StudioBench(EditorProjectDocument open, int width, int height, int density, boolean own) { this(open, width, height, density, own, new DesktopMemory(null)); }

    /** {@code memory} is what the window remembers from before. */
    StudioBench(EditorProjectDocument open, int width, int height, int density, boolean own, DesktopMemory memory) {
        chrome = new ImGuiEditorChrome(memory, files);
        this.width = width;
        this.height = height;
        this.density = density;
        document = open;
        surface = new Offscreen(width * density, height * density, own);
        workspace = new SpriteStudioWorkspace(new SpriteStudioWorkspace.Host() {
            public EditorProjectDocument document() { return document; }
            public void finishPendingEdits() { }
            public void selectBrush(String creationId) {
                brush = creationId;
                if (controller.currentLevel() != null) controller.selectCreationBrush(creationId);
            }
            public void status(String message) { status = message; }
            public void execute(EditorCommand command) { controller.executeCommand(command); }
            public void saveProject() { saves++; }
            public void hear(CreationBehaviour behaviour, CreationBehaviour.Option moment) { heard.add(moment + " " + CreationSounds.chosen(behaviour, moment)); }
            public ObjectSpawn chosen() { return controller.selectedObjectSpawn(); }
            /** Looks are read from the ROM, which a level of its own has not. */
            public EditorStockObjectPalette stockObjects() { return editor == null ? controller.objectPaletteOrNull() : null; }
            public GroundSession.Editor ground() { return controller.currentLevel() == null ? null : controller.ground(); }
            public Palette levelPalette(int line) { return controller.currentLevel() == null ? null : controller.currentLevel().getPalette(line); }
            public void makeProject(Consumer<Adoption> made) {
                askedForProject = true;
                if (offered == null) { made.accept(Adoption.NONE); return; }
                document = offered;
                editLevel();
                made.accept(Adoption.COPIED);
            }
        });
        chrome.init(new EditorWindowChrome.Host() {
            public LevelEditorController controller() { return controller; }
            public void dispatch(EditorInputHandler.Action action) { actions.accept(action); }
            public List<EditorCommandPalette.HostCommand> commands() { return List.of(); }
            public SpriteStudioWorkspace spriteStudio() { return workspace; }
        }, density);
        chrome.setActive(true);
        chrome.spriteStudio().kit.seen = chrome.levelEditor().sprites().kit().seen = new HashMap<>();
        workspace.activate();
        // The editor may tick once more before the studio is drawn for the first time.
        input.refreshLogicalSnapshot();
        chrome.update(input);
        frames(4);
    }

    static EditorProjectDocument project() { var level = new BlankLevel(); return EditorProjectDocument.create(metadata(level), level); }

    /** A project with a stretch of flat ground at {@link #SURFACE} and the spare pieces a real one has. */
    static EditorProjectDocument ground() { var level = new GroundLevel(); return EditorProjectDocument.cloneLevel(metadata(level), level); }

    private static EditorProjectMetadata metadata(Level level) {
        return new EditorProjectMetadata(GameId.S2, "Example", 2, 1, "rom-sha1-example", 64, 64,
                level.getMinX(), level.getMaxX(), level.getMinY(), level.getMaxY(), new FullLevelExporter.ExportMusic.Stock(0x81), null);
    }

    /** Where the ground of {@link #ground} begins. */
    static final int SURFACE = 384;

    private static final class GroundLevel extends BlankLevel {
        GroundLevel() {
            // Grass on top of soil, each tile with a little texture.
            patterns = new Pattern[] {new Pattern(), new Pattern(), new Pattern()};
            patternCount = 3;
            for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
                patterns[1].setPixel(x, y, (byte) (y < 3 ? (x + y) % 3 == 0 ? 5 : 4 : (x * 3 + y) % 7 == 0 ? 2 : 1));
                patterns[2].setPixel(x, y, (byte) ((x * 3 + y * 5) % 11 == 0 ? 3 : (x + y * 2) % 7 == 0 ? 2 : 1));
            }
            chunks = new Chunk[] {new Chunk(), new Chunk(), new Chunk()};
            chunkCount = 3;
            chunks[1].restoreState(new int[] {0x4001, 0x4001, 0x4002, 0x4002, 1, 1});
            chunks[2].restoreState(new int[] {0x4002, 0x4002, 0x4002, 0x4002, 1, 1});
            blocks = new Block[] {new Block(8), new Block(8), new Block(8)};
            blockCount = 3;
            for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
                blocks[1].setChunkDesc(x, y, new ChunkDesc(0xF000 | (y == 0 ? 1 : 2)));
                blocks[2].setChunkDesc(x, y, new ChunkDesc(0xF002));
            }
            byte[] full = new byte[16];
            Arrays.fill(full, (byte) 16);
            solidTiles = new SolidTile[256];
            for (int i = 0; i < solidTiles.length; i++) solidTiles[i] = i == 1 ? new SolidTile(1, full.clone(), full.clone(), (byte) 0xFF) : new SolidTile(i, new byte[16], new byte[16], (byte) 0);
            solidTileCount = solidTiles.length;
            for (int line = 0; line < palettes.length; line++) for (int i = 1; i < 16; i++) color(palettes[line], i, Color.getHSBColor((line * 16 + i) / 64f, .55f, .35f + .04f * i));
            int[] own = {0x000000, 0x6B4423, 0x8A5A2B, 0x4A2E18, 0x4FA83D, 0x7FD45A};
            for (int i = 1; i < own.length; i++) color(palettes[2], i, new Color(own[i]));
            map = new com.openggf.level.Map(2, 16, 6);
            for (int x = 0; x < 16; x++) for (int y = 3; y < 6; y++) map.setValue(0, x, y, (byte) (y == 3 ? 1 : 2));
            maxX = 16 * 128 - 1;
            maxY = 6 * 128 - 1;
        }

        private static void color(Palette palette, int index, Color color) {
            var slot = palette.getColor(index);
            slot.r = (byte) color.getRed();
            slot.g = (byte) color.getGreen();
            slot.b = (byte) color.getBlue();
        }
    }

    private static class BlankLevel extends AbstractLevel {
        BlankLevel() {
            super(2);
            patterns = new Pattern[] {new Pattern(), new Pattern()};
            patternCount = 2;
            chunks = new Chunk[] {new Chunk(), new Chunk()};
            chunkCount = 2;
            blocks = new Block[] {new Block(8), new Block(8)};
            blockCount = 2;
            solidTiles = new SolidTile[] {new SolidTile(0, new byte[16], new byte[16], (byte) 0), new SolidTile(1, new byte[16], new byte[16], (byte) 64)};
            solidTileCount = 2;
            palettes = new Palette[] {new Palette(), new Palette(), new Palette(), new Palette()};
            map = new com.openggf.level.Map(2, 4, 4);
            objects = List.of();
            rings = List.of();
            maxX = maxY = 8 * 16 * 4 - 1;
        }
        @Override public int getChunksPerBlockSide() { return 8; }
        @Override public int getBlockPixelSize() { return 128; }
    }

    /** The project as the level editor keeps it, for what is saved in the project's file such as stamps. */
    EditorProjectWorkspace keepProject() { return keepProject(Path.of("target", "studio-bench")); }

    /** {@code home} has the projects and what is remembered about them, such as how far the tour is. */
    EditorProjectWorkspace keepProject(Path home) {
        var module = new Sonic2GameModule();
        var projects = new EditorProjectWorkspace(new EditorProjectWorkspace.Host() {
            public GameModule selectGame(GameId game) { return module; }
            public GameModule currentModule() { return module; }
            public Level loadLibrary(int zone, int act) { throw new AssertionError("There is no game here"); }
            public String sourceFingerprint() { return "rom-sha1-example"; }
            public EditorCursorState cursor() { return controller.worldCursor(); }
            public void finishPendingEdits() { controller.finishPendingEdits(); }
            public void showDocument(EditorProjectDocument shown) { document = shown; editLevel(); }
            public void playtest(EditorProjectDocument played, boolean fromCursor) { throw new AssertionError("There is no game here"); }
            public void closeDocument() { }
            public void menuClosed(EditorProjectDocument closed) { }
            public void execute(EditorCommand command) { controller.executeCommand(command); }
            public void status(String message) { status = message; }
        }, home.resolve("projects"), home.resolve("hub"));
        controller.setProjects(projects);
        projects.openProject(document);
        return projects;
    }

    /** Shows the project's level behind the studio, with the objects of Sonic 2 and no pictures of them. */
    void editLevel() {
        controller.attachLevel(document.level());
        controller.configureSpawnEditing(new Sonic2ObjectRegistry(), new CommonObjectPlacementEncoding());
    }

    /** From here on keys, mouse and commands do in the level what they do in the engine, with the editor's own camera. */
    void live() {
        SessionManager.openGameplaySession(new Sonic2GameModule());
        camera = SessionManager.enterEditorMode(controller.worldCursor()).getCamera();
        var graphics = GraphicsManager.getInstance();
        controller.setCanvasNavigationSupplier(() -> true);
        editor = new EditorInputHandler(controller, () -> camera, () -> graphics);
        editor.setFrontEnd(new EditorInputHandler.FrontEnd() {
            public boolean update(InputHandler in) { return chrome.update(in); }
            public void finishPendingEdits() { chrome.finishPendingEdits(); }
            public boolean showStamps() { return chrome.showStamps(); }
            public boolean showOverview() { return chrome.showOverview(); }
            public boolean ownsWelcomeTick() { return chrome.ownsWelcomeTick(); }
            public boolean isStroking() { return chrome.isStroking(); }
        });
        actions = editor::handleAction;
        frames(3);
    }

    /** A place of the level in the window. */
    float[] place(int x, int y) {
        var frame = controller.canvasView().frame();
        float unit = frame.scale() * controller.canvasView().zoom();
        return new float[] {(frame.x() + (x - camera.getXCopy()) * unit) / density, (frame.y() + (y - camera.getYCopy()) * unit) / density};
    }

    private boolean drawn() { return workspace.active() || controller.currentLevel() != null; }

    SpriteStudioSession session() { return workspace.session(); }

    /** One displayed frame and the editor tick after it. */
    void frame() {
        show();
        input.refreshLogicalSnapshot();
        if (editor != null) editor.update(input); else if (drawn()) chrome.update(input);
        input.update();
    }

    void frames(int count) { for (int i = 0; i < count; i++) frame(); }

    private void show() {
        surface.clear(0x0E1014);
        if (!drawn()) return;
        chrome.setActive(true);
        chrome.gameViewport(width, height, width * density, height * density, 320, 224);
        canvas.setFrame(controller, camera, chrome.canvas());
        if (editor != null) {
            canvas.follow(controller, camera, true, false);
            camera.captureRenderCopy();
        }
        chrome.render(width, height, width * density, height * density);
    }

    BufferedImage picture() {
        show();
        return surface.picture();
    }

    void point(float x, float y) {
        if (chrome.mouseMove(x, y)) input.handleMouseMove(x, y);
        frame();
    }

    void mouse(int button, boolean down) {
        int action = down ? GLFW_PRESS : GLFW_RELEASE;
        if (chrome.mouseButton(button, action)) input.handleMouseButton(button, action);
        frame();
        frame();
    }

    void wheel(int notches) { chrome.scroll(0, notches); frames(2); }

    float[] spot(String id) {
        chrome.spriteStudio().kit.seen.clear();
        frame();
        float[] spot = chrome.spriteStudio().kit.seen.get(id);
        assertNotNull(spot, () -> id + " is not on the page; it has " + chrome.spriteStudio().kit.seen.keySet());
        return spot;
    }

    boolean shows(String id) {
        chrome.spriteStudio().kit.seen.clear();
        frame();
        return chrome.spriteStudio().kit.seen.containsKey(id);
    }

    /** Turns the wheel over a control until another one in the same list is in view. */
    void reach(String id, String near) {
        if (shows(id)) return;
        float[] at = spot(near);
        point(at[0], at[1]);
        for (int notch : new int[] {-1, 1}) for (int i = 0; i < 40; i++) {
            wheel(notch);
            if (shows(id)) return;
        }
    }

    /** Clicks a control where it is really drawn. */
    void click(String id) { click(id, GLFW_MOUSE_BUTTON_LEFT); }

    void click(String id, int button) {
        float[] at = spot(id);
        point(at[0], at[1]);
        mouse(button, true);
        mouse(button, false);
    }

    /** Takes hold of one control and lets go over another point. */
    void drag(float[] from, float... to) {
        point(from[0], from[1]);
        mouse(GLFW_MOUSE_BUTTON_LEFT, true);
        for (int step = 1; step <= 4; step++) point(from[0] + (to[0] - from[0]) * step / 4, from[1] + (to[1] - from[1]) * step / 4);
        mouse(GLFW_MOUSE_BUTTON_LEFT, false);
    }

    void pointAt(int x, int y) {
        float[] at = chrome.spriteStudio().pixel(x, y);
        point(at[0], at[1]);
    }

    void stroke(int button, int... points) {
        pointAt(points[0], points[1]);
        mouse(button, true);
        for (int i = 2; i < points.length; i += 2) pointAt(points[i], points[i + 1]);
        mouse(button, false);
    }

    void key(int key, int mods) {
        press(key, mods, GLFW_PRESS);
        frames(2);
        press(key, mods, GLFW_RELEASE);
        frame();
    }

    void press(int key, int mods, int action) {
        boolean modifier = key >= GLFW_KEY_LEFT_SHIFT && key <= GLFW_KEY_RIGHT_SUPER;
        if (action == GLFW_PRESS && !modifier) modifiers(mods, GLFW_PRESS);
        if (chrome.key(key, action, mods)) input.handleKeyEvent(key, action);
        if (action == GLFW_RELEASE && !modifier) modifiers(mods, GLFW_RELEASE);
    }

    private void modifiers(int mods, int action) {
        if ((mods & GLFW_MOD_CONTROL) != 0) modifier(GLFW_KEY_LEFT_CONTROL, action == GLFW_PRESS ? 0 : mods, action);
        if ((mods & GLFW_MOD_SHIFT) != 0) modifier(GLFW_KEY_LEFT_SHIFT, action == GLFW_PRESS ? 0 : mods, action);
        if ((mods & GLFW_MOD_ALT) != 0) modifier(GLFW_KEY_LEFT_ALT, action == GLFW_PRESS ? 0 : mods, action);
    }

    private void modifier(int key, int mods, int action) { if (chrome.key(key, action, mods)) input.handleKeyEvent(key, action); }

    void type(String text) {
        text.codePoints().forEach(point -> { if (chrome.character(point)) MenuInput.handleCharEvent(input, point); });
        frames(2);
    }

    @Override public void close() throws Exception {
        chrome.close();
        surface.close();
        if (editor != null) SessionManager.clear();
    }
}
