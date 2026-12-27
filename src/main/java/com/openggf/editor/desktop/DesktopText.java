package com.openggf.editor.desktop;

import com.openggf.graphics.text.HostText;
import com.openggf.graphics.text.HostTextContext;
import com.openggf.graphics.text.HostTextRaster;
import com.openggf.graphics.text.ShapedLine;
import com.openggf.graphics.text.TextFace;
import com.openggf.graphics.text.TextLanguage;
import imgui.ImDrawList;
import imgui.ImFont;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.lwjgl.opengl.GL33.*;

/**
 * Text for the editor window, in every script. Dear ImGui draws what its own Noto Sans has: Latin,
 * Greek and Cyrillic. It neither joins letters nor orders right-to-left text, so any other string is
 * shaped by the engine's {@link HostText} in the editor's own fonts and drawn as a cached picture.
 * One string is always drawn one way, and is measured the way it is drawn.
 */
final class DesktopText implements AutoCloseable {
    enum Size {
        BODY(EditorChromeHost.BODY_SIZE), HEADING(EditorChromeHost.HEADING_SIZE), TITLE(EditorChromeHost.TITLE_SIZE);

        final float pixels;
        Size(float pixels) { this.pixels = pixels; }
    }

    /** A shaped line in one page of the atlas; {@code left} and {@code top} are from the pen on the baseline. */
    private record Picture(int page, float u0, float v0, float u1, float v1,
                           float left, float top, float width, float height) { }
    private record Key(String text, Size size, TextLanguage language) { }
    private record Wrap(String text, float room, Size size, TextLanguage language) { }

    private static final String FONTS = "fonts/editor/desktop-fonts.json";
    /** The part of the em above the baseline in Noto Sans, as ImGui places it. */
    private static final float ASCENT = 1069f / (1069 + 293);
    private static final int PAGE_WIDTH = 2048, PAGE_HEIGHT = 1024, MAX_PAGES = 6, GAP = 1;
    private static final String ELLIPSIS = "…";
    /** What the bundled Noto Sans draws without shaping; {@code TestDesktopText} checks it against the fonts. */
    private static final BitSet PLAIN = new BitSet(0x2213);
    static {
        for (int[] range : new int[][] {{0x20, 0x7E}, {0xA0, 0x24F}, {0x384, 0x38A}, {0x38C, 0x38C}, {0x38E, 0x3A1},
                {0x3A3, 0x3CE}, {0x400, 0x482}, {0x48A, 0x52F}, {0x1E00, 0x1EFF}, {0x2010, 0x2027}, {0x2030, 0x203A},
                {0x20A0, 0x20BF}, {0x2116, 0x2116}, {0x2122, 0x2122}, {0x2212, 0x2212}}) PLAIN.set(range[0], range[1] + 1);
    }

    private final EditorChromeHost host;
    private final double density;
    private final HostText text, titles;
    private final Map<Key, Picture> pictures = new HashMap<>();
    private final Map<Wrap, List<String>> wraps = new java.util.LinkedHashMap<>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Wrap, List<String>> eldest) { return size() > 256; }
    };
    private final List<Integer> pages = new ArrayList<>();
    private int penX, penY, rowHeight, page = -1;

    DesktopText(EditorChromeHost host, float density) {
        this.host = host;
        this.density = density;
        text = HostText.withFonts(FONTS, density);
        titles = HostText.withFonts(FONTS, density * Size.TITLE.pixels / Size.HEADING.pixels);
    }

    /** Every character ImGui's own font must hold before its texture is made. */
    static String plainCharacters() {
        var all = new StringBuilder();
        PLAIN.stream().forEach(all::appendCodePoint);
        return all.toString();
    }

    static IntStream plain() { return PLAIN.stream(); }

    /** Whether ImGui draws this string itself. Editor icons live in the private-use area of its font. */
    static boolean plain(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!PLAIN.get(c) && c != '\n' && (c < 0xE000 || c > 0xE5FF)) return false;
        }
        return true;
    }

    /** Drops the pictures of earlier frames once there are many. Call before a frame is built. */
    void beginFrame() {
        if (pages.size() < MAX_PAGES) return;
        pictures.clear();
        page = -1;
        penX = penY = rowHeight = 0;
        while (pages.size() > 1) glDeleteTextures(pages.removeLast());
    }

    float lineHeight(Size size) { return size.pixels; }

    float width(String value, Size size) {
        if (value.isEmpty()) return 0;
        if (plain(value)) return font(size).calcTextSizeAX(size.pixels, Float.MAX_VALUE, 0, value);
        return (float) (shaper(size).width(value, face(size), language()) / density);
    }

    boolean rightToLeft(String value) {
        return !plain(value) && line(value, Size.BODY).rightToLeft();
    }

    /** Whether the interface language itself reads right to left. */
    static boolean rightToLeftLanguage() {
        String language = language().locale().getLanguage();
        return List.of("ar", "he", "iw", "fa", "ur", "ps", "sd", "ug", "yi", "ckb").contains(language);
    }

    /** The whole string, or as much of it as fits followed by an ellipsis. */
    String fit(String value, float room, Size size) {
        if (width(value, size) <= room) return value;
        if (width(ELLIPSIS, size) > room) return "";
        int low = 0, high = value.length();
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (width(cut(value, middle) + ELLIPSIS, size) <= room) low = middle; else high = middle - 1;
        }
        return cut(value, low).stripTrailing() + ELLIPSIS;
    }

    /** The first {@code length} characters without splitting one that a reader sees as whole. */
    private static String cut(String value, int length) {
        if (length >= value.length()) return value;
        var characters = java.text.BreakIterator.getCharacterInstance(language().locale());
        characters.setText(value);
        return value.substring(0, characters.isBoundary(length) ? length : Math.max(0, characters.preceding(length)));
    }

    List<String> wrap(String value, float room, Size size) {
        if (plain(value)) return wraps.computeIfAbsent(new Wrap(value, Math.max(1, room), size, language()),
                key -> wrapPlain(value, key.room(), size));
        return shaper(size).wrap(value, Math.max(1, (int) Math.floor(room * density)), face(size), language());
    }

    private List<String> wrapPlain(String value, float room, Size size) {
        var lines = new ArrayList<String>();
        for (String paragraph : value.split("\n", -1)) {
            int start = 0;
            var breaks = java.text.BreakIterator.getLineInstance(language().locale());
            breaks.setText(paragraph);
            while (start < paragraph.length()) {
                int end = start;
                for (int next = breaks.following(start); next != java.text.BreakIterator.DONE; next = breaks.next()) {
                    if (width(paragraph.substring(start, next).stripTrailing(), size) > room) break;
                    end = next;
                }
                if (end == start) {
                    // One word is wider than the panel.
                    end = start + 1;
                    while (end < paragraph.length() && width(paragraph.substring(start, end + 1), size) <= room) end++;
                }
                lines.add(paragraph.substring(start, end).stripTrailing());
                start = end;
            }
            if (paragraph.isEmpty()) lines.add("");
        }
        return lines;
    }

    /** Draws one line with its top left at the given place, in window units. */
    void draw(ImDrawList list, Size size, float x, float y, int color, String value) {
        if (value.isEmpty()) return;
        if (plain(value)) {
            list.addText(font(size), Math.round(size.pixels), x, y, color, value);
            return;
        }
        Picture picture = picture(value, size);
        if (picture == null) return;
        float left = snap(x) + picture.left(), top = snap(y) + baseline(size) + picture.top();
        list.addImage(pages.get(picture.page()), left, top, left + picture.width(), top + picture.height(),
                picture.u0(), picture.v0(), picture.u1(), picture.v1(), color);
    }

    private float baseline(Size size) { return (float) (Math.ceil(ASCENT * size.pixels * density) / density); }
    private float snap(float value) { return (float) (Math.round(value * density) / density); }

    private Picture picture(String value, Size size) {
        Key key = new Key(value, size, language());
        Picture known = pictures.get(key);
        if (known != null) return known;
        ShapedLine line = line(value, size);
        var coverage = HostTextRaster.rasterize(line);
        int width = Math.min(PAGE_WIDTH, coverage.width()), height = Math.min(PAGE_HEIGHT, coverage.height());
        if (width == 0 || height == 0) return null;
        if (page < 0 || penX + width > PAGE_WIDTH) nextRow();
        if (page < 0 || penY + height > PAGE_HEIGHT) nextPage();
        var alpha = MemoryUtil.memAlloc(width * height);
        int texture = glGetInteger(GL_TEXTURE_BINDING_2D);
        try {
            for (int y = 0; y < height; y++) alpha.put(coverage.alpha(), y * coverage.width(), width);
            glBindTexture(GL_TEXTURE_2D, pages.get(page));
            glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
            glTexSubImage2D(GL_TEXTURE_2D, 0, penX, penY, width, height, GL_RED, GL_UNSIGNED_BYTE, alpha.flip());
        } finally {
            glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
            glBindTexture(GL_TEXTURE_2D, texture);
            MemoryUtil.memFree(alpha);
        }
        var picture = new Picture(page, penX / (float) PAGE_WIDTH, penY / (float) PAGE_HEIGHT,
                (penX + width) / (float) PAGE_WIDTH, (penY + height) / (float) PAGE_HEIGHT,
                (float) (coverage.left() / density), (float) ((coverage.top() - line.metrics().baseline()) / density),
                (float) (width / density), (float) (height / density));
        penX += width + GAP;
        rowHeight = Math.max(rowHeight, height + GAP);
        pictures.put(key, picture);
        return picture;
    }

    private void nextRow() {
        penX = 0;
        penY += rowHeight;
        rowHeight = 0;
    }

    private void nextPage() {
        page++;
        penX = penY = rowHeight = 0;
        if (page < pages.size()) return;
        int before = glGetInteger(GL_TEXTURE_BINDING_2D), texture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        // One byte of coverage per pixel, read by ImGui's shader as white with that alpha.
        glTexParameteriv(GL_TEXTURE_2D, GL_TEXTURE_SWIZZLE_RGBA, new int[] {GL_ONE, GL_ONE, GL_ONE, GL_RED});
        var empty = MemoryUtil.memCalloc(PAGE_WIDTH * PAGE_HEIGHT);
        try {
            glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, PAGE_WIDTH, PAGE_HEIGHT, 0, GL_RED, GL_UNSIGNED_BYTE, empty);
        } finally { MemoryUtil.memFree(empty); }
        glBindTexture(GL_TEXTURE_2D, before);
        pages.add(texture);
    }

    /** Where the caret before this character stands in the drawn line. */
    float caretX(String value, int index) { return (float) (line(value, Size.BODY).caretX(index) / density); }

    int indexAt(String value, float x) { return line(value, Size.BODY).hitIndex((int) Math.round(x * density)); }

    /** The parts of the drawn line that a run of characters covers; two or more where directions meet. */
    List<float[]> ranges(String value, int start, int end) {
        return line(value, Size.BODY).visualRanges(start, end).stream()
                .map(range -> new float[] {(float) (range.left() / density), (float) (range.right() / density)}).toList();
    }

    int pageCount() { return pages.size(); }

    private ShapedLine line(String value, Size size) { return shaper(size).shape(value, face(size), language()); }
    private HostText shaper(Size size) { return size == Size.TITLE ? titles : text; }
    private static TextFace face(Size size) { return size == Size.BODY ? TextFace.COMPACT : TextFace.LABEL; }
    private static TextLanguage language() { return HostTextContext.current(); }

    private ImFont font(Size size) {
        return switch (size) {
            case BODY -> host.bodyFont();
            case HEADING -> host.headingFont();
            case TITLE -> host.titleFont();
        };
    }

    @Override
    public void close() {
        for (int texture : pages) glDeleteTextures(texture);
        pages.clear();
        pictures.clear();
        page = -1;
    }
}
