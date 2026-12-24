package com.openggf.editor.desktop;

import com.openggf.InputBindingFactory;
import com.openggf.control.InputHandler;
import com.openggf.control.MenuInput;
import com.openggf.editor.EditorCommandPalette;
import com.openggf.editor.EditorInputHandler;
import com.openggf.editor.EditorWindowChrome;
import com.openggf.editor.LevelEditorController;
import com.openggf.editor.project.EditorProjectDocument;
import com.openggf.editor.project.EditorProjectMetadata;
import com.openggf.editor.sprite.SpriteStudioSession;
import com.openggf.editor.sprite.SpriteStudioWorkspace;
import com.openggf.game.GameId;
import com.openggf.game.common.CommonObjectPlacementEncoding;
import com.openggf.game.sonic2.objects.Sonic2ObjectRegistry;
import com.openggf.level.AbstractLevel;
import com.openggf.level.Block;
import com.openggf.level.Chunk;
import com.openggf.level.Palette;
import com.openggf.level.Pattern;
import com.openggf.level.SolidTile;
import com.openggf.editor.persistence.FullLevelExporter;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.List;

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
    final LevelEditorController controller = new LevelEditorController();
    final SpriteStudioWorkspace workspace;
    final ImGuiEditorChrome chrome = new ImGuiEditorChrome();
    final InputHandler input = new InputHandler(InputBindingFactory.standaloneSupplier(), List::of);
    private final Offscreen surface;
    private final int width, height, density;

    StudioBench(EditorProjectDocument open, int width, int height, int density) {
        this.width = width;
        this.height = height;
        this.density = density;
        document = open;
        surface = new Offscreen(width * density, height * density);
        workspace = new SpriteStudioWorkspace(new SpriteStudioWorkspace.Host() {
            public EditorProjectDocument document() { return document; }
            public void finishPendingEdits() { }
            public void selectBrush(String creationId) {
                brush = creationId;
                if (controller.currentLevel() != null) controller.selectCreationBrush(creationId);
            }
            public void status(String message) { }
            public void makeProject() { askedForProject = true; }
        });
        chrome.init(new EditorWindowChrome.Host() {
            public LevelEditorController controller() { return controller; }
            public void dispatch(EditorInputHandler.Action action) { }
            public List<EditorCommandPalette.HostCommand> commands() { return List.of(); }
            public SpriteStudioWorkspace spriteStudio() { return workspace; }
        }, density);
        chrome.setActive(true);
        chrome.spriteStudio().kit.seen = chrome.levelEditor().sprites().kit().seen = new HashMap<>();
        workspace.activate();
        frames(4);
    }

    static EditorProjectDocument project() {
        var level = new BlankLevel();
        return EditorProjectDocument.create(new EditorProjectMetadata(GameId.S2, "Example", 2, 1, "rom-sha1-example", 64, 64,
                level.getMinX(), level.getMaxX(), level.getMinY(), level.getMaxY(), new FullLevelExporter.ExportMusic.Stock(0x81), null), level);
    }

    private static final class BlankLevel extends AbstractLevel {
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

    /** Shows the project's level behind the studio, with the objects of Sonic 2 and no pictures of them. */
    void editLevel() {
        controller.attachLevel(document.level());
        controller.configureSpawnEditing(new Sonic2ObjectRegistry(), new CommonObjectPlacementEncoding());
    }

    private boolean drawn() { return workspace.active() || controller.currentLevel() != null; }

    SpriteStudioSession session() { return workspace.session(); }

    /** One displayed frame and the editor tick after it. */
    void frame() {
        surface.clear(0x0E1014);
        if (drawn()) chrome.render(width, height, width * density, height * density);
        input.refreshLogicalSnapshot();
        if (drawn()) chrome.update(input);
        input.update();
    }

    void frames(int count) { for (int i = 0; i < count; i++) frame(); }

    BufferedImage picture() {
        surface.clear(0x0E1014);
        chrome.render(width, height, width * density, height * density);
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
        if (action == GLFW_PRESS) modifiers(mods, GLFW_PRESS);
        if (chrome.key(key, action, mods)) input.handleKeyEvent(key, action);
        if (action == GLFW_RELEASE) modifiers(mods, GLFW_RELEASE);
    }

    private void modifiers(int mods, int action) {
        if ((mods & GLFW_MOD_CONTROL) != 0) modifier(GLFW_KEY_LEFT_CONTROL, action == GLFW_PRESS ? mods : 0, action);
        if ((mods & GLFW_MOD_SHIFT) != 0) modifier(GLFW_KEY_LEFT_SHIFT, action == GLFW_PRESS ? mods : 0, action);
        if ((mods & GLFW_MOD_ALT) != 0) modifier(GLFW_KEY_LEFT_ALT, action == GLFW_PRESS ? mods : 0, action);
    }

    private void modifier(int key, int mods, int action) { if (chrome.key(key, action, mods)) input.handleKeyEvent(key, action); }

    void type(String text) {
        text.codePoints().forEach(point -> { if (chrome.character(point)) MenuInput.handleCharEvent(input, point); });
        frames(2);
    }

    @Override public void close() throws Exception {
        chrome.close();
        surface.close();
    }
}
