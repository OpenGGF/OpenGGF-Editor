package com.openggf.editor.desktop;

import com.openggf.editor.FileDialogs.Request;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeCocoa;
import org.lwjgl.glfw.GLFWNativeWin32;
import org.lwjgl.glfw.GLFWNativeX11;
import org.lwjgl.system.Configuration;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.Platform;
import org.lwjgl.util.nfd.NFDFilterItem;
import org.lwjgl.util.nfd.NFDOpenDialogArgs;
import org.lwjgl.util.nfd.NFDPickFolderArgs;
import org.lwjgl.util.nfd.NFDSaveDialogArgs;
import org.lwjgl.util.nfd.NFDWindowHandle;

import java.io.IOException;
import java.nio.file.Path;
import java.util.stream.Collectors;

import static org.lwjgl.util.nfd.NativeFileDialog.*;

/**
 * One window of LWJGL's Native File Dialog Extended: the system's dialogs on Windows and macOS, and on Linux the one the
 * desktop offers through its portal, so nothing else has to be installed. {@code type} and {@code handle} name the window it
 * stays in front of; a Wayland desktop has no such name for one.
 */
record NativeFileWindow(int type, long handle) implements NativeFiles.Window {
    static {
        // The other library for Linux needs GTK 3, which not every desktop has.
        Configuration.NFD_LINUX_PORTAL.set(true);
    }

    private static boolean ready;

    static NativeFileWindow overThisWindow() {
        long window = GLFW.glfwGetCurrentContext();
        if (window != 0) switch (Platform.get()) {
            case WINDOWS -> { return new NativeFileWindow(NFD_WINDOW_HANDLE_TYPE_WINDOWS, GLFWNativeWin32.glfwGetWin32Window(window)); }
            case MACOSX -> { return new NativeFileWindow(NFD_WINDOW_HANDLE_TYPE_COCOA, GLFWNativeCocoa.glfwGetCocoaWindow(window)); }
            default -> {
                if (GLFW.glfwGetPlatform() == GLFW.GLFW_PLATFORM_X11)
                    return new NativeFileWindow(NFD_WINDOW_HANDLE_TYPE_X11, GLFWNativeX11.glfwGetX11Window(window));
            }
        }
        return new NativeFileWindow(NFD_WINDOW_HANDLE_TYPE_UNSET, 0);
    }

    @Override public Path show(Request request) throws IOException {
        if (!ready) {
            // Windows ties this to the thread that shows the windows, which is always the same one.
            if (NFD_Init() != NFD_OKAY) throw failure();
            ready = true;
        }
        try (var stack = MemoryStack.stackPush()) {
            var path = stack.mallocPointer(1);
            var folder = stack.UTF8(request.folder().toString());
            var filter = request.endings().isEmpty() ? null : filter(request, stack);
            int result = switch (request.kind()) {
                case OPEN -> NFD_OpenDialog_With(path, NFDOpenDialogArgs.calloc(stack).filterList(filter).defaultPath(folder).parentWindow(this::parent));
                case SAVE -> NFD_SaveDialog_With(path, NFDSaveDialogArgs.calloc(stack).filterList(filter).defaultPath(folder)
                        .defaultName(stack.UTF8(request.fileName())).parentWindow(this::parent));
                case FOLDER -> NFD_PickFolder_With(path, NFDPickFolderArgs.calloc(stack).defaultPath(folder).parentWindow(this::parent));
            };
            if (result == NFD_CANCEL) return null;
            if (result != NFD_OKAY) throw failure();
            long chosen = path.get(0);
            try { return NativeFiles.path(path.getStringUTF8(0)); }
            finally { NFD_FreePath(chosen); }
        }
    }

    private void parent(NFDWindowHandle parent) { parent.type(type).handle(handle); }

    private static NFDFilterItem.Buffer filter(Request request, MemoryStack stack) {
        String name = request.files().isEmpty() ? request.endings().stream().map(ending -> "*." + ending).collect(Collectors.joining(", ")) : request.files();
        var filter = NFDFilterItem.calloc(1, stack);
        filter.get(0).name(stack.UTF8(name)).spec(stack.UTF8(String.join(",", request.endings())));
        return filter;
    }

    private static IOException failure() {
        String why = NFD_GetError();
        NFD_ClearError();
        return new IOException(why == null ? "no reason given" : why);
    }
}
