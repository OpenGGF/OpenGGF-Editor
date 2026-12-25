package com.openggf.editor.desktop;

import imgui.ImFont;
import imgui.ImFontConfig;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.flag.ImGuiConfigFlags;
import imgui.flag.ImGuiKey;
import imgui.gl3.ImGuiImplGl3;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.BitSet;

import static org.lwjgl.glfw.GLFW.*;

/**
 * Owns the Dear ImGui context that draws editor chrome at window resolution.
 *
 * <p>The game keeps rendering into its integer-scaled viewport; this host draws panels,
 * text and controls over the whole framebuffer afterwards. Input reaches ImGui first through
 * {@link #onKey}/{@link #onMouseButton}/etc.; callers forward an event to the engine only when
 * the matching {@code wants*} query is false. Origin: the 2026-10-14 OpenGGF editor ImGui spike
 * (OpenGGF branch feature/ai-editor-imgui-spike, d2b331a4c).
 */
public final class EditorChromeHost implements AutoCloseable {
    /** Logical font sizes, rasterised once into the legacy (static) font atlas. */
    static final float BODY_SIZE = 15f;
    static final float HEADING_SIZE = 13f;
    static final float TITLE_SIZE = 18f;

    private final ImGuiImplGl3 renderer = new ImGuiImplGl3();
    private boolean initialized;
    private long lastFrameNanos;
    private ImFont body;
    private ImFont heading;
    private ImFont title;
    private DesktopText text;
    private Ui ui;

    /** In tests a mistake in the drawing code stops the run; in the editor it is put right for that frame and logged. */
    private static final boolean STRICT = Boolean.getBoolean("openggf.editor.strictImGui");

    public void init(float framebufferScale) { init(framebufferScale, "", false); }

    /**
     * Creates the context, fonts and GL objects. Requires a current GL 3.2+ core context. {@code layout} is what
     * {@link #changedLayout} gave out in an earlier session, or empty. {@code beside} leaves a context that is there
     * already behind and draws in a new one.
     */
    void init(float framebufferScale, String layout, boolean beside) {
        if (initialized) return;
        var context = ImGui.createContext();
        if (beside) ImGui.setCurrentContext(context);
        try {
            ImGuiIO io = ImGui.getIO();
            // The panels are remembered with the editor's other settings, not in a file of ImGui's own.
            io.setIniFilename(null);
            io.setConfigErrorRecoveryEnableAssert(STRICT);
            io.setConfigErrorRecoveryEnableTooltip(false);
            io.addConfigFlags(ImGuiConfigFlags.DockingEnable);
            if (!layout.isEmpty()) ImGui.loadIniSettingsFromMemory(layout);
            loadFonts(io, Math.max(1f, framebufferScale));
            EditorChromeTheme.apply(ImGui.getStyle());
            renderer.init("#version 410 core");
            text = new DesktopText(this, Math.max(1f, framebufferScale));
            ui = new Ui(this, text);
        } catch (RuntimeException | Error failure) {
            // close() only tears down a finished init; release the context here.
            ImGui.destroyContext();
            throw failure;
        }
        initialized = true;
        lastFrameNanos = System.nanoTime();
    }

    void loadFonts(ImGuiIO io, float density) {
        String medium = "/fonts/editor/NotoSans-Medium.ttf";
        String semiBold = "/fonts/editor/NotoSans-Bold.ttf";
        String icons = "/fonts/editor/lucide.ttf";
        var atlas = io.getFonts();
        atlas.clear();
        body = addFont(atlas, medium, BODY_SIZE, density);
        mergeIcons(atlas, icons, BODY_SIZE + 1f, density);
        heading = addFont(atlas, semiBold, HEADING_SIZE, density);
        mergeIcons(atlas, icons, HEADING_SIZE + 1f, density);
        title = addFont(atlas, semiBold, TITLE_SIZE, density);
        mergeIcons(atlas, icons, TITLE_SIZE, density);
        // imgui-java 1.92.7.1 also releases Java glyph-range arrays after the JNI call.
        // Resolve icons and letters synchronously instead, before the legacy backend uploads its atlas.
        StringBuilder iconGlyphs = new StringBuilder(0x600);
        for (char c = '\uE000'; c <= '\uE5FF'; c++) iconGlyphs.append(c);
        String preload = iconGlyphs + DesktopText.plainCharacters();
        body.calcTextSizeA(BODY_SIZE, Float.MAX_VALUE, 0, preload);
        heading.calcTextSizeA(HEADING_SIZE, Float.MAX_VALUE, 0, preload);
        title.calcTextSizeA(TITLE_SIZE, Float.MAX_VALUE, 0, preload);
    }

    /**
     * Noto Sans has no private-use glyphs, so the merged Lucide icons (U+E000..) are never
     * shadowed: ImGui 1.92 resolves a codepoint from the first source that has it and treats
     * glyph ranges only as a preload hint. Inter was rejected for carrying 745 PUA glyphs.
     */
    private static ImFont addFont(imgui.ImFontAtlas atlas, String resource, float size, float density) {
        ImFontConfig config = new ImFontConfig();
        try {
            config.setRasterizerDensity(density);
            config.setOversampleH(2);
            return addFontResource(atlas, resource, size, config);
        } finally {
            config.destroy();
        }
    }

    private static void mergeIcons(imgui.ImFontAtlas atlas, String resource, float size, float density) {
        ImFontConfig config = new ImFontConfig();
        try {
            config.setMergeMode(true);
            config.setRasterizerDensity(density);
            config.setGlyphMinAdvanceX(size);
            config.setGlyphOffset(0, 4f); // centres the icons on capital letters
            addFontResource(atlas, resource, size, config);
        } finally {
            config.destroy();
        }
    }

    /**
     * The pinned binding releases its Java byte[] pin before ImGui has finished using it.
     * Its file loader allocates native font data instead. The atlas owns that allocation
     * until context destruction (including init failure); the extraction is needed only
     * during this call, so packaged resources work without retaining temporary files.
     */
    private static ImFont addFontResource(imgui.ImFontAtlas atlas, String resource, float size, ImFontConfig config) {
        try (InputStream in = EditorChromeHost.class.getResourceAsStream(resource)) {
            if (in == null) throw new IllegalStateException("Missing editor font resource " + resource);
            Path extracted = Files.createTempFile("openggf-editor-font-", ".ttf");
            try {
                Files.copy(in, extracted, StandardCopyOption.REPLACE_EXISTING);
                // ImFontConfig defaults to false in this Java binding, unlike native ImGui.
                config.setFontDataOwnedByAtlas(true);
                return atlas.addFontFromFileTTF(extracted.toString(), size, config);
            } finally {
                Files.deleteIfExists(extracted);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public boolean isInitialized() { return initialized; }

    Ui ui() { return ui; }
    DesktopText text() { return text; }
    ImFont bodyFont() { return body; }
    ImFont headingFont() { return heading; }
    ImFont titleFont() { return title; }

    /**
     * Starts an ImGui frame for a window of {@code windowWidth}x{@code windowHeight} screen units
     * whose framebuffer is {@code framebufferWidth}x{@code framebufferHeight} pixels.
     */
    public void beginFrame(int windowWidth, int windowHeight, int framebufferWidth, int framebufferHeight) {
        requireInitialized();
        ImGuiIO io = ImGui.getIO();
        io.setDisplaySize(Math.max(1, windowWidth), Math.max(1, windowHeight));
        io.setDisplayFramebufferScale(windowWidth > 0 ? framebufferWidth / (float) windowWidth : 1f,
                windowHeight > 0 ? framebufferHeight / (float) windowHeight : 1f);
        long now = System.nanoTime();
        io.setDeltaTime(Math.max(1e-4f, (now - lastFrameNanos) / 1e9f));
        lastFrameNanos = now;
        text.beginFrame();
        renderer.newFrame();
        ImGui.newFrame();
    }

    /** Ends the frame and draws it over the current framebuffer. */
    public void endFrameAndRender() {
        requireInitialized();
        ImGui.render();
        ui.dismiss = false;
        renderer.renderDrawData(ImGui.getDrawData());
    }

    /** Ends a frame whose drawing was cut short by an exception, wherever that was, without showing it. */
    void abandonFrame() {
        requireInitialized();
        ImGuiIO io = ImGui.getIO();
        io.setConfigErrorRecoveryEnableAssert(false);
        ImGui.endFrame();
        io.setConfigErrorRecoveryEnableAssert(STRICT);
        ui.dismiss = false;
    }

    /** Where the panels are, a few seconds after they were moved; null when nothing has changed. */
    String changedLayout() {
        ImGuiIO io = ImGui.getIO();
        if (!io.getWantSaveIniSettings()) return null;
        io.setWantSaveIniSettings(false);
        return layout();
    }

    String layout() { return ImGui.saveIniSettingsToMemory(); }

    /** Whether the panels of one way of working have places, from this session or an earlier one. */
    static boolean hasPanels(int dock) {
        var node = imgui.internal.ImGui.dockBuilderGetNode(dock);
        return node != null && node.isValidPtr();
    }

    public boolean wantsMouse() { return initialized && ImGui.getIO().getWantCaptureMouse(); }
    public boolean wantsKeyboard() { return initialized && ImGui.getIO().getWantCaptureKeyboard(); }
    public boolean wantsTextInput() { return initialized && ImGui.getIO().getWantTextInput(); }

    public void onMouseMove(double x, double y) {
        if (initialized) ImGui.getIO().addMousePosEvent((float) x, (float) y);
    }

    public void onMouseButton(int glfwButton, int action) {
        if (!initialized || glfwButton < 0 || glfwButton > 4) return;
        ImGui.getIO().addMouseButtonEvent(glfwButton, action != GLFW_RELEASE);
    }

    public void onScroll(double xOffset, double yOffset) {
        if (initialized) ImGui.getIO().addMouseWheelEvent((float) xOffset, (float) yOffset);
    }

    public void onChar(int codepoint) {
        if (initialized) ImGui.getIO().addInputCharacter(codepoint);
    }

    /**
     * Lets go of everything that is held. A key or button that goes down here and comes up while a playtest or one of
     * the engine's pages has the window would otherwise stay down for good.
     */
    public void letGo() {
        if (!initialized) return;
        ImGuiIO io = ImGui.getIO();
        io.clearEventsQueue();
        io.clearInputKeys();
        io.clearInputMouse();
        heldModifiers.clear();
    }

    public void onFocus(boolean focused) {
        if (initialized) ImGui.getIO().addFocusEvent(focused);
    }

    /** Left and right Shift, Ctrl, Alt and Super, as far as they went down here. */
    private final BitSet heldModifiers = new BitSet();

    /**
     * With the event of a modifier key itself, Linux windows report the modifiers from before it: none when Shift goes
     * down, Shift when it comes up. Windows and macOS report those after it.
     */
    private int modifiers(int glfwKey, boolean down, int mods) {
        if (glfwKey < GLFW_KEY_LEFT_SHIFT || glfwKey > GLFW_KEY_RIGHT_SUPER) return mods;
        heldModifiers.set(glfwKey, down);
        int other = glfwKey < GLFW_KEY_RIGHT_SHIFT ? glfwKey + 4 : glfwKey - 4;
        int own = switch (Math.min(glfwKey, other)) {
            case GLFW_KEY_LEFT_SHIFT -> GLFW_MOD_SHIFT;
            case GLFW_KEY_LEFT_CONTROL -> GLFW_MOD_CONTROL;
            case GLFW_KEY_LEFT_ALT -> GLFW_MOD_ALT;
            default -> GLFW_MOD_SUPER;
        };
        return down || heldModifiers.get(other) ? mods | own : mods & ~own;
    }

    public void onKey(int glfwKey, int action, int mods) {
        if (!initialized || action == GLFW_REPEAT && glfwKey == GLFW_KEY_UNKNOWN) return;
        ImGuiIO io = ImGui.getIO();
        boolean down = action != GLFW_RELEASE;
        mods = modifiers(glfwKey, down, mods);
        io.addKeyEvent(ImGuiKey.ImGuiMod_Ctrl, (mods & GLFW_MOD_CONTROL) != 0);
        io.addKeyEvent(ImGuiKey.ImGuiMod_Shift, (mods & GLFW_MOD_SHIFT) != 0);
        io.addKeyEvent(ImGuiKey.ImGuiMod_Alt, (mods & GLFW_MOD_ALT) != 0);
        io.addKeyEvent(ImGuiKey.ImGuiMod_Super, (mods & GLFW_MOD_SUPER) != 0);
        int key = imguiKey(glfwKey);
        if (key != ImGuiKey.None) io.addKeyEvent(key, down);
    }

    /** Text editing and navigation keys only; the editor keeps its own shortcut table. */
    static int imguiKey(int glfwKey) {
        if (glfwKey >= GLFW_KEY_A && glfwKey <= GLFW_KEY_Z) return ImGuiKey.A + (glfwKey - GLFW_KEY_A);
        if (glfwKey >= GLFW_KEY_0 && glfwKey <= GLFW_KEY_9) return ImGuiKey._0 + (glfwKey - GLFW_KEY_0);
        return switch (glfwKey) {
            case GLFW_KEY_TAB -> ImGuiKey.Tab;
            case GLFW_KEY_LEFT -> ImGuiKey.LeftArrow;
            case GLFW_KEY_RIGHT -> ImGuiKey.RightArrow;
            case GLFW_KEY_UP -> ImGuiKey.UpArrow;
            case GLFW_KEY_DOWN -> ImGuiKey.DownArrow;
            case GLFW_KEY_PAGE_UP -> ImGuiKey.PageUp;
            case GLFW_KEY_PAGE_DOWN -> ImGuiKey.PageDown;
            case GLFW_KEY_HOME -> ImGuiKey.Home;
            case GLFW_KEY_END -> ImGuiKey.End;
            case GLFW_KEY_INSERT -> ImGuiKey.Insert;
            case GLFW_KEY_DELETE -> ImGuiKey.Delete;
            case GLFW_KEY_BACKSPACE -> ImGuiKey.Backspace;
            case GLFW_KEY_SPACE -> ImGuiKey.Space;
            case GLFW_KEY_ENTER -> ImGuiKey.Enter;
            case GLFW_KEY_KP_ENTER -> ImGuiKey.KeypadEnter;
            case GLFW_KEY_ESCAPE -> ImGuiKey.Escape;
            case GLFW_KEY_LEFT_CONTROL -> ImGuiKey.LeftCtrl;
            case GLFW_KEY_RIGHT_CONTROL -> ImGuiKey.RightCtrl;
            case GLFW_KEY_LEFT_SHIFT -> ImGuiKey.LeftShift;
            case GLFW_KEY_RIGHT_SHIFT -> ImGuiKey.RightShift;
            case GLFW_KEY_LEFT_ALT -> ImGuiKey.LeftAlt;
            case GLFW_KEY_RIGHT_ALT -> ImGuiKey.RightAlt;
            default -> ImGuiKey.None;
        };
    }

    private void requireInitialized() {
        if (!initialized) throw new IllegalStateException("Editor chrome is not initialized");
    }

    @Override
    public void close() {
        if (!initialized) return;
        initialized = false;
        text.close();
        renderer.shutdown();
        ImGui.destroyContext();
    }

    /** Fits the authoring canvas inside its panels, including small windows and narrow docks. */
    public static int[] fitCanvasViewport(int x, int y, int width, int height, int logicalWidth, int logicalHeight) {
        double scale = Math.min(width / (double) Math.max(1, logicalWidth), height / (double) Math.max(1, logicalHeight));
        int w = Math.max(1, (int) (logicalWidth * scale)), h = Math.max(1, (int) (logicalHeight * scale));
        return new int[] {x + (width - w) / 2, y + (height - h) / 2, w, h, Math.max(1, (int) scale)};
    }

    /** Largest integer scale, centred in the area. All coordinates use framebuffer pixels with a top-left origin. */
    public static int[] fitIntegerViewport(int areaX, int areaY, int areaWidth, int areaHeight,
                                           int logicalWidth, int logicalHeight) {
        int scale = Math.max(1, Math.min(areaWidth / Math.max(1, logicalWidth),
                areaHeight / Math.max(1, logicalHeight)));
        int width = logicalWidth * scale, height = logicalHeight * scale;
        return new int[] {areaX + (areaWidth - width) / 2, areaY + (areaHeight - height) / 2, width, height, scale};
    }
}
