package com.openggf.editor.desktop;

import com.openggf.graphics.text.HostText;
import com.openggf.graphics.text.HostTextContext;
import com.openggf.graphics.text.TextFace;
import com.openggf.i18n.UiLanguage;
import com.openggf.i18n.UiMessages;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Everything the editor says comes from the engine's catalogue, and every language can say it. */
class TestDesktopWording {
    private static final Path SOURCES = Path.of("src/main/java");
    /** A comment, a text block, a character or a string; the string's inside is group 1. */
    private static final Pattern LITERAL = Pattern.compile(
            "//[^\\n]*|/\\*.*?\\*/|\"\"\".*?\"\"\"|'(?:[^'\\\\]|\\\\.)+'|\"((?:[^\"\\\\\\n]|\\\\.)*)\"", Pattern.DOTALL);
    private static final Pattern KEY = Pattern.compile("[a-z]+(?:\\.[A-Za-z0-9_]+)+");
    /** Names of keys on a keyboard, shown as they are printed on it. */
    private static final Pattern KEYBOARD = Pattern.compile("(?: *\\(?(?:(?:Ctrl|Shift|Alt)\\+)*(?:F\\d+|Shift|Alt|Esc|Del|Enter|Tab|Space|Home|Left|Right|Up|Down|[A-Z0-9.,+=/-])\\)?| / )+");
    /** Ids no one sees, message arguments, resources and number formats. A shown word has a capital or a space. */
    private static final Pattern INTERNAL = Pattern.compile("openggf:[a-z-]+|#{2,3}[^ ]*|/[\\w/.-]+|[a-z.-]+/.*|\\.\\w+|%[^ ]*|\\$%.*|[a-z][A-Za-z0-9-]*|#version.*");
    private static final Pattern NOT_SHOWN = Pattern.compile("throw new|Exception\\(|LOGGER|getProperty|requireNonNull|getID\\(|pushID\\(|equals\\(|case \"|selectable\\($|setDragDropPayload|acceptDragDropPayload");
    private static final Pattern WORD = Pattern.compile("\\p{L}{2}");

    @AfterEach void english() { UiMessages.selectLanguage("en"); }

    @Test void nothingOnScreenIsWrittenIntoTheCode() throws IOException {
        var wrong = new ArrayList<String>();
        for (Path file : sources()) {
            String source = Files.readString(file);
            var literal = LITERAL.matcher(source);
            while (literal.find()) {
                String words = literal.group(1);
                if (words == null || !WORD.matcher(words).find()) continue;
                if (KEY.matcher(words).matches() || KEYBOARD.matcher(words).matches() || INTERNAL.matcher(words).matches()) continue;
                String before = source.substring(source.lastIndexOf('\n', literal.start()) + 1, literal.start());
                if (!NOT_SHOWN.matcher(before).find())
                    wrong.add(file.getFileName() + ":" + source.substring(0, literal.start()).lines().count() + "  \"" + words + '"');
            }
        }
        assertTrue(wrong.isEmpty(), "Give these a catalogue key (engine: i18n/source/desktop-editor.arb):\n" + String.join("\n", wrong));
    }

    @Test void everyKeyIsInTheEngineAndHasItsFontInEveryLanguage() throws IOException {
        var keys = new TreeSet<String>();
        for (Path file : sources()) {
            var literal = LITERAL.matcher(Files.readString(file));
            while (literal.find()) if (literal.group(1) != null && KEY.matcher(literal.group(1)).matches()
                    && literal.group(1).matches("(?:editor|menu|settings|share|hub)\\..*")) keys.add(literal.group(1));
        }
        assertTrue(keys.size() > 150, "The scan finds the editor's keys");
        for (String key : keys) assertTrue(UiMessages.current().has(key), key + " is not in the engine");

        var undrawn = new ArrayList<String>();
        var shaper = HostText.withFonts("fonts/editor/desktop-fonts.json", 1);
        for (UiLanguage language : UiMessages.languages()) {
            UiMessages.selectLanguage(language.tag());
            for (String key : keys) {
                String words = text(key);
                if (words == null || DesktopText.plain(words)) continue;
                // With the numbers that lists put in front, which take the font of the words after them.
                for (String line : ("12   " + words).split("\n")) {
                    var shaped = shaper.shape(line, TextFace.COMPACT, HostTextContext.current());
                    if (!shaped.complete() || shaped.glyphs().stream().anyMatch(glyph -> glyph.fontName().startsWith("unifont")))
                        undrawn.add(language.tag() + " " + key + " " + line);
                }
            }
        }
        assertEquals(20, UiMessages.languages().size());
        assertTrue(undrawn.isEmpty(), String.join("\n", undrawn));
    }

    /** Null for a message that needs values; its words are checked wherever a picture shows them. */
    private static String text(String key) {
        try { return UiMessages.text(key); }
        catch (IllegalArgumentException needsValues) { return null; }
    }

    private static List<Path> sources() throws IOException {
        try (var files = Files.walk(SOURCES)) { return files.filter(file -> file.toString().endsWith(".java")).sorted().toList(); }
    }
}
