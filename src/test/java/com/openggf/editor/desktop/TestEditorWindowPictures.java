package com.openggf.editor.desktop;

import com.openggf.editor.FileDialogs;
import com.openggf.i18n.DraftLanguage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The page a fault ends with, and the editor while one of the computer's file windows is open. Opt in with
 * -Dopenggf.editor.textPictures=true and -Dopenggf.headless.gl=surfaceless-egl. Needs no game. Writes target/desktop-window/*.png.
 */
class TestEditorWindowPictures {
    private static final Path OUTPUT = Path.of("target/desktop-window");

    @AfterEach void restore() { DraftLanguage.restore(); }

    @Test void whatStandsInFrontOfTheEditor() throws Exception {
        assumeTrue(Boolean.getBoolean("openggf.editor.textPictures"), "Explicit text picture refresh only");
        for (String tag : new String[] {"en", "de", "ja", "ar"}) {
            DraftLanguage.select(tag);
            for (int density : new int[] {1, 2}) {
                try (var surface = new Offscreen(1280 * density, 720 * density)) {
                    var host = new EditorChromeHost();
                    host.init(density);
                    for (boolean kept : new boolean[] {true, false}) {
                        for (int i = 0; i < 3; i++) {
                            surface.clear(0x0E1014);
                            host.beginFrame(1280, 720, 1280 * density, 720 * density);
                            EditorFault.draw(host, kept);
                            host.endFrameAndRender();
                        }
                        Offscreen.save(surface.picture(), OUTPUT.resolve(tag + "@" + density + "-fault-" + (kept ? "kept" : "lost") + ".png"));
                    }
                    host.close();
                }
                try (var bench = new StudioBench(StudioBench.ground(), 1280, 720, density)) {
                    bench.keepProject();
                    bench.workspace.deactivate();
                    bench.frames(4);
                    bench.click("menu-view");
                    Offscreen.save(bench.picture(), OUTPUT.resolve(tag + "@" + density + "-view-menu.png"));
                    bench.click("menu-help");
                    Offscreen.save(bench.picture(), OUTPUT.resolve(tag + "@" + density + "-help-menu.png"));
                    bench.key(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0);
                    bench.files.available = true;
                    bench.files.open(FileDialogs.Request.at(FileDialogs.Kind.OPEN, OUTPUT, false, "", List.of()), new FileDialogs.Answer() {
                        @Override public void chosen(Path path, boolean replace) { }
                        @Override public void none(FileDialogs.None why) { }
                    });
                    bench.frames(3);
                    Offscreen.save(bench.picture(), OUTPUT.resolve(tag + "@" + density + "-waiting.png"));
                }
            }
        }
    }
}
