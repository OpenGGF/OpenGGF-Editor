package com.openggf.editor.desktop;

import com.openggf.editor.hud.SpriteStudioCommands.Group;
import com.openggf.editor.sprite.SpriteStudioBehaviours;
import com.openggf.i18n.DraftLanguage;
import com.openggf.level.objects.creation.CreationDefinition.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.lwjgl.glfw.GLFW.*;

/**
 * Every page of the desktop Sprite Studio, in one language or several. Opt in with
 * -Dopenggf.editor.studioPictures=en,de (or true for English) and -Dopenggf.headless.gl=surfaceless-egl;
 * -Dopenggf.editor.studioSize=1920x1080 chooses another window. Needs no game. Writes target/desktop-studio/*.png.
 */
class TestSpriteStudioPictures {
    private static final Path OUTPUT = Path.of("target/desktop-studio");
    private static final String TAGS = System.getProperty("openggf.editor.studioPictures", "");
    private static final String[] SIZE = System.getProperty("openggf.editor.studioSize", "1280x720").split("x");

    @AfterEach void restore() { DraftLanguage.restore(); }

    @Test void everyPage() throws Exception {
        assumeTrue(!TAGS.isEmpty(), "Explicit studio picture refresh only");
        for (String tag : TAGS.equals("true") ? new String[] {"en"} : TAGS.split(",")) pages(tag);
    }

    private static void pages(String tag) throws Exception {
        DraftLanguage.select(tag);
        int width = Integer.parseInt(SIZE[0]), height = Integer.parseInt(SIZE[1]), density = SIZE.length > 2 ? Integer.parseInt(SIZE[2]) : 1;
        String at = tag + "-" + SIZE[0] + (density > 1 ? "@" + density : "") + "-";
        try (var bench = new StudioBench(null, width, height, density)) {
            save(bench, at + "0-offer");
            bench.document = StudioBench.project();
            bench.frames(3);
            save(bench, at + "1-new");
            for (String id : new String[] {"robot", "crate", "gem", "frog", "snail"}) {
                if (!bench.session().shown().creations().isEmpty()) bench.key(GLFW_KEY_N, GLFW_MOD_CONTROL);
                bench.click("starter-" + id);
            }
            assertTrue(bench.session().shown().creations().size() == 5);
            bench.pointAt(9, 9);
            bench.frames(12);
            save(bench, at + "2-draw");
            for (var menu : Group.values()) {
                bench.click("menu-" + menu);
                save(bench, at + "2-menu-" + menu);
                bench.key(GLFW_KEY_ESCAPE, 0);
            }
            bench.key(GLFW_KEY_P, 0);
            bench.click("role-" + Role.MOVE);
            bench.key(GLFW_KEY_M, 0);
            bench.stroke(GLFW_MOUSE_BUTTON_LEFT, 4, 4, 18, 14);
            bench.frames(180);
            save(bench, at + "3-select");
            bench.key(GLFW_KEY_ESCAPE, 0);
            bench.click("palettes");
            bench.frames(3);
            save(bench, at + "4-palettes");
            bench.key(GLFW_KEY_ESCAPE, 0);
            bench.key(GLFW_KEY_H, 0);
            bench.pointAt(12, 12);
            save(bench, at + "5-hitbox");
            bench.key(GLFW_KEY_4, GLFW_MOD_SHIFT);
            bench.frames(3);
            save(bench, at + "6-behaviour");
            bench.click("more-settings");
            save(bench, at + "6-more");
            for (var choice : new SpriteStudioBehaviours.Choice[] {SpriteStudioBehaviours.Choice.SWITCH, SpriteStudioBehaviours.Choice.MAKER}) {
                bench.session().behaviour(SpriteStudioBehaviours.choose(bench.session().creation().behaviour(), choice));
                bench.frames(10);
                save(bench, at + "6-" + choice);
            }
            var session = bench.session();
            session.behaviour(SpriteStudioBehaviours.choose(session.creation().behaviour(), SpriteStudioBehaviours.Choice.TALKER));
            bench.frames(10);
            save(bench, at + "7-talker");
            bench.key(GLFW_KEY_1, GLFW_MOD_SHIFT);
            bench.key(GLFW_KEY_Z, 0);
            save(bench, at + "8-size");
            bench.click("width-size.more");
            bench.click("width-size.more");
            save(bench, at + "8-size");
            bench.key(GLFW_KEY_ESCAPE, 0);
            bench.key(GLFW_KEY_F1, 0);
            save(bench, at + "9-help");
            bench.key(GLFW_KEY_ESCAPE, 0);
            bench.key(GLFW_KEY_R, GLFW_MOD_CONTROL);
            save(bench, at + "10-name");
        }
    }

    private static void save(StudioBench bench, String name) throws Exception {
        // Sheets fade the page beneath them over a moment.
        for (int i = 0; i < 4; i++) { Thread.sleep(40); bench.frame(); }
        Offscreen.save(bench.picture(), OUTPUT.resolve(name + ".png"));
    }
}
