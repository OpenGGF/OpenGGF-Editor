package com.openggf.editor.desktop;

import com.openggf.i18n.UiMessages;
import imgui.ImGui;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImString;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Every control with a label, in each kind of script. Opt in with -Dopenggf.editor.textPictures=true and
 * -Dopenggf.headless.gl=surfaceless-egl. Needs no game. Writes target/desktop-text/*.png.
 */
class TestDesktopTextPictures {
    private static final Path OUTPUT = Path.of("target/desktop-text");
    private static final String HEBREW = "הציור שלך מוכן, ואפשר להניח אותו בשלב 1 (Emerald Hill) עכשיו.";

    @AfterEach void restore() { UiMessages.selectLanguage("en"); }

    @Test void controlsInEveryScript() throws Exception {
        assumeTrue(Boolean.getBoolean("openggf.editor.textPictures"), "Explicit text picture refresh only");
        for (int density : new int[] {1, 2}) try (var surface = new Offscreen(1500 * density, 900 * density)) {
            var host = new EditorChromeHost();
            host.init(density);
            try {
                var tags = new ArrayList<>(List.of("en", "de", "ru", "ja", "ko", "zh-Hans", "zh-Hant", "hi", "bn", "th", "ar", "ur"));
                tags.add("he");
                // ImGui settles sizes over a few frames.
                for (int i = 0; i < 3; i++) {
                    surface.clear(0x0E1014);
                    host.beginFrame(1500, 900, 1500 * density, 900 * density);
                    ImGui.pushFont(host.bodyFont(), EditorChromeHost.BODY_SIZE);
                    for (int at = 0; at < tags.size(); at++) sample(host, tags.get(at), at);
                    ImGui.popFont();
                    host.endFrameAndRender();
                }
                Offscreen.save(surface.picture(), OUTPUT.resolve("scripts-" + density + "x.png"));
                assertTrue(host.text().pageCount() >= 1, "Shaped text is drawn from the atlas");
            } finally { host.close(); }
        }
    }

    private static void sample(EditorChromeHost host, String tag, int at) {
        Ui ui = host.ui();
        boolean hebrew = tag.equals("he");
        UiMessages.selectLanguage(hebrew ? "en" : tag);
        if (hebrew) com.openggf.graphics.text.HostTextContext.activate(Locale.of("he"));
        ImGui.setNextWindowPos(at % 5 * 300 + 4, at / 5 * 300 + 4);
        ImGui.setNextWindowSize(292, 292);
        if (ImGui.begin("##" + tag, ImGuiWindowFlags.NoDecoration)) {
            ui.heading(tag + "  " + (hebrew ? "הסטודיו" : UiMessages.text("editor.editor_hud_painter.level_settings_q9wkm7")), EditorChromeTheme.SELECTION);
            ui.title(hebrew ? "הציורים שלי" : UiMessages.text("editor.editor_hud.library_ua1q57"));
            ui.paragraph(hebrew ? HEBREW : UiMessages.text("editor.editor_project_workspace.png_and_sheet_yaml_must_both_be_inside_the_chosen_folde_1wj2uyj"));
            ui.button(EditorIcons.SAVE, hebrew ? "שמירה" : UiMessages.text("editor.action.save"), 0);
            ui.flowButton(hebrew ? "ביטול" : UiMessages.text("editor.action.undo"));
            ui.checkbox(hebrew ? "מוצק" : UiMessages.text("editor.object_property.s3k.rock.behavior.v0"), true);
            ui.selectable(hebrew ? "צפרדע (Frog) 12" : UiMessages.text("editor.editor_project_workspace.playtest_from_cursor_1o3u636"), true);
            ImGui.setNextItemWidth(-1);
            if (ui.beginCombo("##combo", hebrew ? "רקע" : UiMessages.text("editor.editor_project_workspace.background_axpbv2"))) ImGui.endCombo();
            ImGui.setNextItemWidth(-1);
            ui.search("##find", new ImString(64), hebrew ? "חיפוש" : UiMessages.text("editor.editor_hud.browse_x1p0a2"), 0);
            var typed = new ImString(128);
            typed.set((hebrew ? "צפרדע" : UiMessages.text("editor.editor_hud.fill_rectangle_vkzm7m")) + " Sonic 2");
            ImGui.setNextItemWidth(-1);
            ui.input("##typed", typed, "", 0);
        }
        ImGui.end();
        // Everything above was cached under its own language, so the next sample may switch it.
    }
}
