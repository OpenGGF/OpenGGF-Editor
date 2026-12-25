package com.openggf.editor.desktop;

import com.openggf.editor.hud.SpriteStudioCommands.Group;
import com.openggf.editor.sprite.SpriteStudioBehaviours;
import com.openggf.editor.sprite.SpriteStudioFiles;
import com.openggf.i18n.DraftLanguage;
import com.openggf.level.objects.creation.CreationDefinition.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.lwjgl.glfw.GLFW.*;

/**
 * Every page of the desktop Sprite Studio, in one language or several. Opt in with
 * -Dopenggf.editor.studioPictures=en,de (or true for English) and -Dopenggf.headless.gl=surfaceless-egl;
 * -Dopenggf.editor.studioSize=1920x1080,960x600x2 chooses other windows. Needs no game. Writes target/desktop-studio/*.png.
 */
class TestSpriteStudioPictures {
    private static final Path OUTPUT = Path.of("target/desktop-studio");
    private static final String TAGS = System.getProperty("openggf.editor.studioPictures", "");
    private static final String[] SIZES = System.getProperty("openggf.editor.studioSize", "1280x720").split(",");

    @AfterEach void restore() { DraftLanguage.restore(); }

    @Test void everyPage() throws Exception {
        assumeTrue(!TAGS.isEmpty(), "Explicit studio picture refresh only");
        for (String size : SIZES) for (String tag : TAGS.equals("true") ? new String[] {"en"} : TAGS.split(",")) pages(tag, size.split("x"));
    }

    private static void pages(String tag, String[] size) throws Exception {
        DraftLanguage.select(tag);
        int width = Integer.parseInt(size[0]), height = Integer.parseInt(size[1]), density = size.length > 2 ? Integer.parseInt(size[2]) : 1;
        String at = tag + "-" + size[0] + (density > 1 ? "@" + density : "") + "-";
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
            bench.reach("more-settings", "setting2.less");
            bench.click("more-settings");
            save(bench, at + "6-more");
            bench.reach("sound-BEATEN_SOUND", "setting2.less");
            save(bench, at + "6-sounds");
            bench.click("sound-BEATEN_SOUND");
            bench.click("sound-MAGIC");
            save(bench, at + "6-sound");
            bench.key(GLFW_KEY_ESCAPE, 0);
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
            bench.key(GLFW_KEY_ESCAPE, 0);

            Path files = Files.createDirectories(OUTPUT.resolve("files")), picture = files.resolve("My robot.png");
            Files.createDirectories(files.resolve("Old drawings"));
            Files.deleteIfExists(picture);
            SpriteStudioFiles.save(session, SpriteStudioFiles.Kind.SHEET, picture);
            bench.key(GLFW_KEY_E, GLFW_MOD_CONTROL | GLFW_MOD_SHIFT);
            save(bench, at + "11-save");
            bench.key(GLFW_KEY_ESCAPE, 0);
            bench.key(GLFW_KEY_O, GLFW_MOD_CONTROL);
            bench.chrome.spriteStudio().sheets().imports().visit(files);
            for (int i = 0; i < 200 && !bench.shows("file-My robot.png"); i++) Thread.sleep(10);
            save(bench, at + "12-files");
            bench.click("file-My robot.png");
            save(bench, at + "13-import");
            bench.key(GLFW_KEY_ESCAPE, 0);

            String gem = session.library().creations().stream().filter(each -> each.id().startsWith("gem")).findFirst().orElseThrow().id();
            session.behaviour(SpriteStudioBehaviours.choose(session.creation().behaviour(), SpriteStudioBehaviours.Choice.MAKER));
            var maker = SpriteStudioBehaviours.partners(session.creation(), session.library());
            int now = 1 + maker.stream().map(each -> each.id()).toList().indexOf(gem);
            for (var setting : SpriteStudioBehaviours.settings(session.creation(), session.library(), true))
                if (setting.control() == SpriteStudioBehaviours.Control.SPRITE) session.behaviour(setting.step().apply(now - 1 - maker.stream().map(each -> each.id()).toList().indexOf(setting.sprite())));
            bench.reach("sprite-" + gem, "sprite-" + session.creation().id());
            bench.click("sprite-" + gem);
            bench.key(GLFW_KEY_DELETE, GLFW_MOD_CONTROL);
            save(bench, at + "14-delete");
        }
        ground(at, width, height, density);
    }

    private static void ground(String at, int width, int height, int density) throws Exception {
        try (var bench = new StudioBench(StudioBench.ground(), width, height, density)) {
            bench.editLevel();
            bench.workspace.paintGround(500, StudioBench.SURFACE - 30, 0);
            bench.frames(4);
            var ground = bench.workspace.ground();
            int x = ground.focusX(), y = ground.focusY();
            bench.click("paint" + (2 * 16 + 5));
            bench.stroke(GLFW_MOUSE_BUTTON_LEFT, x - 20, y + 10, x - 4, y - 4, x + 12, y + 10);
            bench.pointAt(x + 20, y + 32);
            save(bench, at + "20-ground");
            bench.click("ground.shape");
            bench.click("piece-HILL");
            bench.stroke(GLFW_MOUSE_BUTTON_LEFT, x, y + 22);
            bench.pointAt(x + 60, y + 22);
            bench.frames(60);
            save(bench, at + "21-shape");
            bench.click("ground.line");
            bench.click("everywhere");
            bench.pointAt(x - 60, y + 30);
            save(bench, at + "22-line");
            bench.key(GLFW_KEY_F1, 0);
            save(bench, at + "23-help");
            bench.key(GLFW_KEY_ESCAPE, 0);

            bench.workspace.deactivate();
            bench.keepProject();
            for (int i = 0; i < 5; i++) {
                bench.controller.setWorldCursor(new com.openggf.game.session.EditorCursorState(256 + 128 * i, StudioBench.SURFACE - (i & 1) * 128));
                bench.controller.beginRegionAtCursor();
                bench.controller.setWorldCursor(new com.openggf.game.session.EditorCursorState(256 + 128 * (i + i % 3), StudioBench.SURFACE + 128));
                bench.controller.finishRegionSelection();
                bench.document.setShelf(bench.controller.shelf().contents().withStamp(bench.controller.selectionAsStamp(i == 3 ? "The long ledge by the loop" : "Stamp " + (i + 1))));
                bench.controller.clearRegionSelection();
            }
            bench.frames(2);
            bench.click("stamps");
            bench.reach("stamp-Stamp 2", "stamp-Stamp 5");
            bench.click("stamp-Stamp 2");
            save(bench, at + "24-stamps");
        }
        try (var bench = new StudioBench(null, width, height, density)) {
            bench.workspace.paintGround(300, 340, 0);
            bench.frames(3);
            save(bench, at + "25-ground-offer");
        }
    }

    private static void save(StudioBench bench, String name) throws Exception {
        // Sheets fade the page beneath them over a moment.
        for (int i = 0; i < 4; i++) { Thread.sleep(40); bench.frame(); }
        Offscreen.save(bench.picture(), OUTPUT.resolve(name + ".png"));
    }
}
