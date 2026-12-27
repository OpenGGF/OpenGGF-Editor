package com.openggf.editor.desktop;

import com.openggf.i18n.UiMessages;
import imgui.ImGui;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Dear ImGui ends the program when it finds itself broken, so what happens then can only be seen from outside. */
@EnabledOnOs(OS.LINUX)
class TestEditorFault {
    @TempDir Path folder;

    @Test void theWorkIsKeptBeforeTheProgramEnds() throws Exception {
        String said = end("keep");
        assertEquals("the work", Files.readString(folder.resolve("rescued")));
        assertTrue(Files.exists(folder.resolve("forgotten")), "The panels start in their usual places next time");
        assertTrue(said.contains(EditorFault.words(true)), said);
        assertFalse(said.contains("still running"), said);
    }

    @Test void workThatCannotBeKeptIsNotPromised() throws Exception {
        assertTrue(end("lose").contains(EditorFault.words(false)));
    }

    private String end(String how) throws Exception {
        UiMessages.selectLanguage("en");
        Path output = folder.resolve("output.txt");
        var process = new ProcessBuilder(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "--enable-native-access=ALL-UNNAMED",
                "-Xmx256m", "-Dopenggf.editor.strictImGui=true", "-Djava.io.tmpdir=" + System.getProperty("java.io.tmpdir"),
                "-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")), Broken.class.getName(), how, folder.toString()))
                .redirectErrorStream(true).redirectOutput(output.toFile()).start();
        assertTrue(process.waitFor(60, TimeUnit.SECONDS));
        assertEquals(1, process.exitValue());
        return Files.readString(output);
    }

    /** A window whose drawing code forgot to end a panel. */
    static final class Broken {
        public static void main(String[] how) throws Exception {
            UiMessages.selectLanguage("en");
            Path folder = Path.of(how[1]);
            var surface = new Offscreen(320, 200);
            var host = new EditorChromeHost();
            host.init(1);
            ImGui.setAssertCallback(new EditorFault(() -> {
                try { Files.writeString(folder.resolve("rescued"), "the work"); }
                catch (IOException unwritable) { return false; }
                if (how[0].equals("lose")) throw new IllegalStateException("The disk is full");
                return true;
            }, () -> {
                try { Files.createFile(folder.resolve("forgotten")); }
                catch (IOException unwritable) { throw new java.io.UncheckedIOException(unwritable); }
            }));
            surface.clear(0);
            host.beginFrame(320, 200, 320, 200);
            ImGui.begin("left open");
            host.endFrameAndRender();
            System.out.println("still running");
        }
    }
}
