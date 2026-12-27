package com.openggf.editor.desktop;

import com.openggf.control.InputHandler;
import com.openggf.control.MenuInput;
import com.openggf.editor.FileDialogs;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.Platform;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The computer's own file windows, one at a time. A window only comes back when the creator is done with it, so it
 * runs on a thread of its own and the editor goes on drawing. macOS wants such windows on the main thread; there the
 * editor stands still behind one.
 */
final class NativeFiles implements FileDialogs {
    /** Shows one window and waits for it; null when the creator closed it. */
    interface Window { Path show(Request request) throws IOException; }

    /** What a window came back with, and whether it has asked about a file that is replaced. */
    private record Chosen(Path path, boolean replace) { }

    private static final Logger LOGGER = Logger.getLogger(NativeFiles.class.getName());
    /** A computer that failed this often in a row has no such windows. */
    private static final int TRIES = 2;

    private final Supplier<Window> windows;
    private final DesktopMemory memory;
    private final boolean onEditorThread;
    private ExecutorService thread;
    private int failures;
    private FutureTask<Chosen> window;
    private Request request;
    private Answer answer;

    NativeFiles(DesktopMemory memory) { this(memory, NativeFileWindow::overThisWindow, Platform.get() == Platform.MACOSX); }

    /** {@code windows} is asked on the editor's thread, where the window to stay in front of is known. */
    NativeFiles(DesktopMemory memory, Supplier<Window> windows, boolean onEditorThread) {
        this.memory = memory;
        this.windows = windows;
        this.onEditorThread = onEditorThread;
    }

    @Override public boolean open(Request asked, Answer to) {
        if (failures >= TRIES || window != null) return false;
        var usual = asked.usual() ? memory.folder(kindOf(asked)) : null;
        var from = usual == null ? asked : new Request(asked.kind(), usual, false, asked.fileName(), asked.files(), asked.endings());
        var shown = windows.get();
        window = new FutureTask<>(() -> show(shown, from));
        request = asked;
        answer = to;
        if (!onEditorThread) {
            if (thread == null) thread = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("file-window").factory());
            thread.execute(window);
        }
        return true;
    }

    /** The windows add no ending themselves, so a name without one gets it here; if there is such a file already, the window asks about that. */
    private static Chosen show(Window window, Request request) throws IOException {
        Path chosen = window.show(request);
        while (chosen != null && request.kind() == Kind.SAVE) {
            Path full = withEnding(chosen, request.endings());
            boolean there = Files.exists(full);
            if (!there || full.equals(chosen)) return new Chosen(full, there);
            chosen = window.show(new Request(Kind.SAVE, full.getParent(), false, full.getFileName().toString(), request.files(), request.endings()));
        }
        return chosen == null ? null : new Chosen(chosen, false);
    }

    static Path withEnding(Path file, List<String> endings) {
        if (endings.isEmpty() || file.getFileName() == null) return file;
        String name = file.getFileName().toString(), small = name.toLowerCase(Locale.ROOT);
        for (String ending : endings) if (small.endsWith("." + ending.toLowerCase(Locale.ROOT))) return file;
        return file.resolveSibling(name + "." + endings.getFirst());
    }

    @Override public boolean waiting() { return answer != null; }

    /** Whether the window has closed and the next tick passes its answer on. */
    boolean finished() { return window != null && window.isDone(); }

    @Override public void leave() {
        var left = answer;
        answer = null;
        if (left != null) left.none(None.LEFT);
    }

    @Override public boolean tick(InputHandler input) {
        if (window != null && onEditorThread && !window.isDone()) window.run();
        if (finished()) {
            var done = window;
            var to = answer;
            window = null;
            answer = null;
            answer(done, to);
            return to != null;
        }
        if (answer == null) return false;
        if (input != null && MenuInput.textKeyPressed(input, GLFW.GLFW_KEY_ESCAPE)) leave();
        return true;
    }

    /** {@code to} is null when the creator has gone back to the editor since. */
    private void answer(FutureTask<Chosen> done, Answer to) {
        Chosen chosen;
        try {
            chosen = done.get();
            failures = 0;
        } catch (ExecutionException failure) {
            failures++;
            LOGGER.log(Level.WARNING, "The computer's file window did not open; the editor's own page is used instead", failure.getCause());
            if (to != null) to.none(None.FAILED);
            return;
        } catch (InterruptedException impossible) {
            throw new AssertionError("The window is done", impossible);
        }
        if (to == null) return;
        if (chosen == null) { to.none(None.CANCELLED); return; }
        Path folder = request.kind() == Kind.FOLDER ? chosen.path() : chosen.path().toAbsolutePath().getParent();
        if (folder != null) memory.folder(kindOf(request), folder);
        to.chosen(chosen.path(), chosen.replace());
    }

    /** Files of one kind come from one place and often go to another. */
    private static String kindOf(Request request) {
        return request.kind().name().toLowerCase(Locale.ROOT) + ":" + String.join(",", request.endings());
    }

    static Path path(String text) throws IOException {
        try { return Path.of(text); }
        catch (InvalidPathException unusable) { throw new IOException("The file window named a path this computer cannot use: " + text, unusable); }
    }
}
