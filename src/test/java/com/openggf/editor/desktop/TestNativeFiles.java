package com.openggf.editor.desktop;

import com.openggf.control.InputHandler;
import com.openggf.editor.FileDialogs.Answer;
import com.openggf.editor.FileDialogs.Kind;
import com.openggf.editor.FileDialogs.None;
import com.openggf.editor.FileDialogs.Request;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

/** One file window at a time on a thread of its own, with a window that this test answers instead of the computer's. */
class TestNativeFiles {
    /** What the window that is open says next; the word FAIL is a window that cannot open and GONE one that was closed. */
    private final LinkedBlockingQueue<Path> answers = new LinkedBlockingQueue<>();
    private static final Path GONE = Path.of("gone"), FAIL = Path.of("fail");
    private final List<Request> shown = new ArrayList<>();
    private final List<Object> heard = new ArrayList<>();
    private boolean mayReplace;
    private final InputHandler input = new InputHandler();
    @TempDir Path folder;
    private DesktopMemory memory;
    private NativeFiles files;

    @BeforeEach void open() {
        memory = new DesktopMemory(null);
        files = new NativeFiles(memory, () -> this::window, false);
    }

    private Path window(Request request) throws IOException {
        shown.add(request);
        try {
            Path answer = answers.take();
            if (answer == FAIL) throw new IOException("no window here");
            return answer == GONE ? null : answer;
        } catch (InterruptedException stopped) { throw new IOException(stopped); }
    }

    private boolean ask(Kind kind, Path place, String... endings) {
        return files.open(Request.at(kind, place, true, "Files", List.of(endings)), new Answer() {
            @Override public void chosen(Path path, boolean replace) { heard.add(path); mayReplace = replace; }
            @Override public void none(None why) { heard.add(why); }
        });
    }

    /** Runs editor ticks until something was heard. */
    private Object hear() throws InterruptedException {
        int before = heard.size();
        for (int i = 0; i < 500 && heard.size() == before; i++) { files.tick(input); Thread.sleep(2); }
        assertEquals(before + 1, heard.size(), "One answer to each window");
        assertFalse(files.waiting());
        return heard.getLast();
    }

    @Test void theNextWindowOfAKindBeginsWhereTheLastOneEnded() throws Exception {
        Path elsewhere = Files.createDirectories(folder.resolve("Drawings"));
        assertTrue(ask(Kind.OPEN, folder, "png"));
        assertTrue(files.waiting());
        assertTrue(files.tick(input), "The editor waits for the window");
        assertFalse(ask(Kind.OPEN, folder, "png"), "and only one is open");
        answers.add(elsewhere.resolve("robot.png"));
        assertEquals(elsewhere.resolve("robot.png"), hear());
        assertFalse(files.tick(input));

        assertTrue(ask(Kind.OPEN, folder, "png"));
        answers.add(GONE);
        assertEquals(None.CANCELLED, hear());
        assertTrue(ask(Kind.OPEN, folder, "ogfproj"));
        answers.add(GONE);
        assertEquals(None.CANCELLED, hear());
        assertEquals(List.of(folder, elsewhere, folder), shown.stream().map(Request::folder).toList(), "Other files have a place of their own");
    }

    @Test void escGoesBackToTheEditorAndTheWindowSaysNothingMore() throws Exception {
        assertTrue(ask(Kind.OPEN, folder, "png"));
        input.handleKeyEvent(GLFW_KEY_ESCAPE, GLFW_PRESS);
        assertTrue(files.tick(input), "This Esc is not the editor's");
        assertEquals(List.of(None.LEFT), heard);
        assertFalse(files.waiting());
        assertFalse(ask(Kind.OPEN, folder, "png"), "The window is still there");
        answers.add(folder.resolve("late.png"));
        boolean free = false;
        for (int i = 0; i < 500 && !free; i++) {
            Thread.sleep(2);
            files.tick(null);
            free = ask(Kind.OPEN, folder, "png");
        }
        assertTrue(free);
        assertEquals(List.of(None.LEFT), heard);
        answers.add(GONE);
        hear();
    }

    @Test void aComputerWithoutSuchWindowsIsOnlyAskedTwice() throws Exception {
        for (int i = 0; i < 2; i++) {
            assertTrue(ask(Kind.OPEN, folder, "png"));
            answers.add(FAIL);
            assertEquals(None.FAILED, hear());
        }
        assertFalse(ask(Kind.OPEN, folder, "png"));
        assertEquals(2, shown.size());
    }

    @Test void aNameWithoutItsEndingGetsItAndNothingIsReplacedUnasked() throws Exception {
        assertTrue(ask(Kind.SAVE, folder.resolve("robot.png"), "png"));
        answers.add(folder.resolve("gem"));
        for (int i = 0; i < 500 && !files.finished(); i++) Thread.sleep(2);
        // Somebody else makes the file after the window has closed and before the editor's next tick.
        assertTrue(files.finished());
        Files.writeString(folder.resolve("gem.png"), "somebody else's gem");
        assertEquals(folder.resolve("gem.png"), hear());
        assertFalse(mayReplace, "The window knew no such file, so nobody was asked");
        assertEquals("robot.png", shown.getFirst().fileName());

        Files.writeString(folder.resolve("gem.png"), "an older gem");
        assertTrue(ask(Kind.SAVE, folder.resolve("robot.png"), "png"));
        answers.add(folder.resolve("gem"));
        // The window saw no file of that name, so it opens once more with the whole one and can ask.
        answers.add(folder.resolve("gem.png"));
        assertEquals(folder.resolve("gem.png"), hear());
        assertTrue(mayReplace);
        assertEquals("gem.png", shown.getLast().fileName());
        assertEquals(3, shown.size());

        assertEquals(Path.of("Loop.OGFPROJ"), NativeFiles.withEnding(Path.of("Loop.OGFPROJ"), List.of("ogfproj")));
        assertEquals(Path.of("v1.2.ogfproj"), NativeFiles.withEnding(Path.of("v1.2"), List.of("ogfproj")));
    }

    @Test void onAMacTheEditorStandsStillBehindTheWindow() {
        files = new NativeFiles(memory, () -> this::window, true);
        answers.add(folder.resolve("robot.png"));
        assertTrue(ask(Kind.OPEN, folder, "png"));
        assertTrue(shown.isEmpty(), "It opens on a tick, not while the page is being drawn");
        assertTrue(files.tick(input));
        assertEquals(List.of(folder.resolve("robot.png")), heard);
    }
}
