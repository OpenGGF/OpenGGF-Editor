package com.openggf.editor.desktop;

import com.openggf.i18n.UiMessages;
import imgui.ImGui;
import imgui.assertion.ImAssertCallback;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL33;

import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The end of a session in which Dear ImGui found itself broken. Its binding ends the program as soon as this callback
 * returns, so the creator's unsaved work is written first and a page says what became of it.
 */
final class EditorFault extends ImAssertCallback {
    private static final Logger LOGGER = Logger.getLogger(EditorFault.class.getName());
    private static final int WIDTH = 460;

    private final BooleanSupplier rescue;
    private final Runnable forget;
    private boolean entered;

    /** {@code rescue} keeps unsaved work and tells whether it could; {@code forget} drops the panel layout, in case that was the cause. */
    EditorFault(BooleanSupplier rescue, Runnable forget) {
        this.rescue = rescue;
        this.forget = forget;
    }

    @Override public void imAssertCallback(String assertion, int line, String file) {
        // Writing the work or drawing the page may trip over the same damage; what is done by then has to do.
        if (entered) return;
        entered = true;
        LOGGER.log(Level.SEVERE, "Dear ImGui stopped the editor: " + assertion + " (" + file + ":" + line + ")", new IllegalStateException(assertion));
        boolean kept = false;
        try {
            kept = rescue.getAsBoolean();
        } catch (RuntimeException | Error failure) {
            LOGGER.log(Level.SEVERE, "Unsaved work could not be kept", failure);
        }
        try {
            forget.run();
            page(kept);
        } catch (RuntimeException | Error failure) {
            LOGGER.log(Level.SEVERE, "The page about the fault could not be shown", failure);
        }
    }

    static String words(boolean kept) { return UiMessages.text(kept ? "editor.desktop.fault.kept" : "editor.desktop.fault.lost"); }

    /** Runs its own small loop, as nothing around it can be relied on any more. */
    private static void page(boolean kept) {
        long window = GLFW.glfwGetCurrentContext();
        if (window == 0) {
            System.err.println(words(kept));
            return;
        }
        int[] width = new int[1], height = new int[1], pixelsWide = new int[1], pixelsHigh = new int[1];
        double[] x = new double[1], y = new double[1];
        GLFW.glfwGetFramebufferSize(window, pixelsWide, pixelsHigh);
        GLFW.glfwGetWindowSize(window, width, height);
        GLFW.glfwSetInputMode(window, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
        var host = new EditorChromeHost();
        host.init(pixelsWide[0] / (float) Math.max(1, width[0]), "", true);
        boolean down = true, keys = true;
        while (!GLFW.glfwWindowShouldClose(window)) {
            GLFW.glfwWaitEventsTimeout(.05);
            GLFW.glfwGetFramebufferSize(window, pixelsWide, pixelsHigh);
            GLFW.glfwGetWindowSize(window, width, height);
            GLFW.glfwGetCursorPos(window, x, y);
            host.onMouseMove(x[0], y[0]);
            boolean press = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
            if (press != down) host.onMouseButton(GLFW.GLFW_MOUSE_BUTTON_LEFT, press ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE);
            down = press;
            boolean key = GLFW.glfwGetKey(window, GLFW.GLFW_KEY_ENTER) == GLFW.GLFW_PRESS || GLFW.glfwGetKey(window, GLFW.GLFW_KEY_ESCAPE) == GLFW.GLFW_PRESS;
            // A key still held from before says nothing about this page.
            if (key && !keys) return;
            keys = key;
            if (pixelsWide[0] <= 0 || pixelsHigh[0] <= 0) continue;
            GL33.glBindFramebuffer(GL33.GL_FRAMEBUFFER, 0);
            GL33.glDisable(GL33.GL_SCISSOR_TEST);
            GL33.glViewport(0, 0, pixelsWide[0], pixelsHigh[0]);
            GL33.glClearColor(.055f, .063f, .078f, 1);
            GL33.glClear(GL33.GL_COLOR_BUFFER_BIT);
            host.beginFrame(width[0], height[0], pixelsWide[0], pixelsHigh[0]);
            boolean closed = draw(host, kept);
            host.endFrameAndRender();
            GLFW.glfwSwapBuffers(window);
            if (closed) return;
        }
    }

    /** The page itself; returns whether its button was pressed. */
    static boolean draw(EditorChromeHost host, boolean kept) {
        var viewport = ImGui.getMainViewport();
        var ui = host.ui();
        ImGui.pushFont(host.bodyFont(), EditorChromeHost.BODY_SIZE);
        ImGui.setNextWindowPos(viewport.getPosX() + viewport.getSizeX() / 2, viewport.getPosY() + viewport.getSizeY() / 2, 0, .5f, .5f);
        ImGui.setNextWindowSize(Math.min(WIDTH, viewport.getSizeX() - 24), 0);
        ImGui.pushStyleVar(imgui.flag.ImGuiStyleVar.WindowPadding, 24, 20);
        ImGui.begin("##fault", imgui.flag.ImGuiWindowFlags.NoDecoration | imgui.flag.ImGuiWindowFlags.NoMove
                | imgui.flag.ImGuiWindowFlags.NoSavedSettings | imgui.flag.ImGuiWindowFlags.AlwaysAutoResize);
        ImGui.popStyleVar();
        ui.sized(DesktopText.Size.TITLE, () -> ui.paragraph(UiMessages.text("editor.desktop.fault.title")));
        ImGui.dummy(0, 4);
        ui.paragraph(words(kept));
        ImGui.dummy(0, 10);
        EditorChromeShell.primary();
        boolean closed = ui.button(UiMessages.text("editor.desktop.fault.close"));
        ImGui.popStyleColor(4);
        ImGui.end();
        ImGui.popFont();
        return closed;
    }
}
