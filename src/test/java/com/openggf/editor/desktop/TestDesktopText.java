package com.openggf.editor.desktop;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.BitSet;

import static org.junit.jupiter.api.Assertions.*;

/** Which text ImGui may draw itself, and what typing does to it. */
class TestDesktopText {
    @Test void everyLetterLeftToImGuiIsInBothOfItsFonts() throws Exception {
        for (String font : new String[] {"NotoSans-Medium.ttf", "NotoSans-Bold.ttf"}) {
            BitSet drawn = characters(font);
            DesktopText.plain().forEach(c -> assertTrue(drawn.get(c), font + " lacks U+" + Integer.toHexString(c)));
        }
    }

    @Test void onlyScriptsWithoutJoiningOrDirectionAreLeftToImGui() {
        for (String own : new String[] {"Level palette", "Größe ändern", "Удалить блок", "Επίπεδο", "Žluťoučký kůň", EditorIcons.SAVE + "  Save"})
            assertTrue(DesktopText.plain(own), own);
        for (String shaped : new String[] {"レベル", "레벨", "关卡", "स्तर", "স্তর", "ระดับ", "المستوى", "سطح", "שלב", "←"})
            assertFalse(DesktopText.plain(shaped), shaped);
    }

    @Test void caretsCountBytesForImGuiAndCharactersForJava() {
        String typed = "aé日😀b";
        for (int at : new int[] {0, 1, 2, 3, 5, 6})
            assertEquals(at, TypedText.characters(typed, TypedText.bytes(typed, at)), "at " + at);
        assertEquals(typed.getBytes(StandardCharsets.UTF_8).length, TypedText.bytes(typed, 99));
    }

    /** Characters of a TrueType font's format 4 or 12 table. */
    private static BitSet characters(String font) throws Exception {
        ByteBuffer data;
        try (var in = TestDesktopText.class.getResourceAsStream("/fonts/editor/" + font)) { data = ByteBuffer.wrap(in.readAllBytes()); }
        int cmap = 0;
        for (int i = 0; i < data.getShort(4); i++) if (data.getInt(12 + 16 * i) == 0x636D6170) cmap = data.getInt(20 + 16 * i);
        var found = new BitSet();
        for (int i = 0; i < data.getShort(cmap + 2); i++) {
            int table = cmap + data.getInt(cmap + 8 + 8 * i);
            if (data.getShort(table) == 12) for (int g = 0; g < data.getInt(table + 12); g++)
                found.set(data.getInt(table + 16 + 12 * g), data.getInt(table + 20 + 12 * g) + 1);
            if (data.getShort(table) == 4) {
                int segments = Short.toUnsignedInt(data.getShort(table + 6)) / 2;
                for (int s = 0; s < segments; s++) {
                    int end = Short.toUnsignedInt(data.getShort(table + 14 + 2 * s)), start = Short.toUnsignedInt(data.getShort(table + 16 + 2 * segments + 2 * s));
                    if (start != 0xFFFF) found.set(start, end + 1);
                }
            }
        }
        return found;
    }
}
