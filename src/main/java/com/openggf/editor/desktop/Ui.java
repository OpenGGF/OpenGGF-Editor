package com.openggf.editor.desktop;

import com.openggf.editor.desktop.DesktopText.Size;
import imgui.ImDrawList;
import imgui.ImFont;
import imgui.ImGui;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiInputTextFlags;
import imgui.flag.ImGuiKey;
import imgui.type.ImString;

/**
 * The editor's labelled controls. They are Dear ImGui's own, with one difference: a label ImGui
 * cannot draw (see {@link DesktopText}) leaves blank room of the right width in the control and is
 * drawn there as a picture. Every word on screen goes through here or {@link DesktopText#draw}.
 */
final class Ui {
    private static final String TAIL = "##";

    private final EditorChromeHost host;
    private final DesktopText text;
    private Size size = Size.BODY;
    private float space;

    Ui(EditorChromeHost host, DesktopText text) {
        this.host = host;
        this.text = text;
    }

    DesktopText text() { return text; }
    /** Rows and paragraphs start at the right in a language that reads from there, whatever is in them. */
    boolean mirrored() { return text.rightToLeftLanguage(); }

    // ---------------------------------------------------------------- plain words

    float width(String value) { return text.width(value, size); }
    float buttonWidth(String label) { return width(label) + 2 * ImGui.getStyle().getFramePaddingX(); }
    float buttonWidth(String icon, String label) { return iconWidth(icon) + buttonWidth(label); }
    private float iconWidth(String icon) { return icon.isEmpty() ? 0 : width(icon) + 2 * space(); }
    private float space() { return space > 0 ? space : (space = text.width(" ", Size.BODY)); }

    void label(String value) { line(value, ImGui.getColorU32(ImGuiCol.Text)); }
    void dim(String value) { line(value, ImGui.getColorU32(ImGuiCol.TextDisabled)); }
    void colored(int color, String value) { line(value, faded(color)); }

    /** One line cut to the room left on it; the whole text shows on hover. */
    void clipped(String value, int color) {
        float room = ImGui.getContentRegionAvailX();
        String shown = text.fit(value, room, size);
        line(shown, faded(color));
        if (!shown.equals(value)) tooltip(value);
    }

    /** A line that says how something went: a small mark in its colour, then the words. */
    void notice(int color, String value) {
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY() + size.pixels / 2 - 2;
        ImGui.getWindowDrawList().addRectFilled(x, y, x + 5, y + 5, faded(color));
        ImGui.dummy(5, size.pixels);
        ImGui.sameLine(0, 6);
        clipped(value, color);
    }

    /** One quiet line in {@code room}; the whole text shows on hover. */
    void status(String value, float room) {
        String shown = text.fit(value, room, size);
        dim(shown);
        if (!shown.equals(value)) tooltip(value);
    }

    private void line(String value, int color) {
        if (drawable(value)) {
            ImGui.pushStyleColor(ImGuiCol.Text, unfaded(color));
            ImGui.textUnformatted(value);
            ImGui.popStyleColor();
            return;
        }
        ImGui.textUnformatted(blank(value));
        text.draw(ImGui.getWindowDrawList(), size, ImGui.getItemRectMinX(), ImGui.getItemRectMinY(), color, value);
    }

    /** Wrapped text over the width of the panel, from its right edge when it reads right to left. */
    void paragraph(String value) { paragraph(value, ImGui.getColorU32(ImGuiCol.Text)); }
    void dimParagraph(String value) { paragraph(value, faded(EditorChromeTheme.TEXT_DIM)); }

    void paragraph(String value, int color) { paragraph(value, color, mirrored()); }

    private void paragraph(String value, int color, boolean mirrored) {
        float room = ImGui.getContentRegionAvailX(), x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
        var lines = text.wrap(value, room, size);
        float pitch = linePitch();
        var list = ImGui.getWindowDrawList();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            text.draw(list, size, mirrored ? x + room - text.width(line, size) : x, y + i * pitch, color, line);
        }
        ImGui.dummy(room, Math.max(1, lines.size()) * pitch - (pitch - size.pixels));
    }

    /** A name and its value in an open two-column table; the name leads in reading order. */
    void row(String name, String value) {
        boolean mirrored = mirrored();
        ImGui.tableNextRow();
        ImGui.tableSetColumnIndex(mirrored ? 1 : 0);
        paragraph(name, faded(EditorChromeTheme.TEXT_DIM), mirrored);
        ImGui.tableSetColumnIndex(mirrored ? 0 : 1);
        paragraph(value, ImGui.getColorU32(ImGuiCol.Text), mirrored);
    }

    float linePitch() { return size.pixels + 4; }

    /** Height {@link #paragraph} takes in a panel this wide. */
    float paragraphHeight(String value, float room) {
        return text.wrap(value, room, size).size() * linePitch() - (linePitch() - size.pixels);
    }

    void title(String value) { sized(Size.TITLE, () -> aligned(value, ImGui.getColorU32(ImGuiCol.Text))); }

    /** A small bold line over a group of controls. */
    void heading(String value, int color) { sized(Size.HEADING, () -> aligned(value, faded(color))); }

    private void aligned(String value, int color) {
        float room = ImGui.getContentRegionAvailX();
        String shown = text.fit(value, room, size);
        if (mirrored()) ImGui.setCursorPosX(ImGui.getCursorPosX() + Math.max(0, room - width(shown)));
        line(shown, color);
        if (!shown.equals(value)) tooltip(value);
    }

    void sized(Size next, Runnable body) {
        Size before = size;
        size = next;
        ImGui.pushFont(font(next), next.pixels);
        try { body.run(); }
        finally {
            ImGui.popFont();
            size = before;
        }
    }

    private ImFont font(Size size) {
        return switch (size) {
            case BODY -> host.bodyFont();
            case HEADING -> host.headingFont();
            case TITLE -> host.titleFont();
        };
    }

    /** Words anywhere in a drawing, cut to {@code room}. */
    void at(ImDrawList list, float x, float y, float room, int color, String value) {
        text.draw(list, size, x, y, color, text.fit(value, room, size));
    }

    java.util.List<String> wrap(String value, float room) { return text.wrap(value, room, size); }

    /** Wrapped words anywhere in a drawing, from the side this language starts on; returns the height used. */
    float lines(ImDrawList list, float x, float y, float room, int color, String value) {
        var lines = wrap(value, room);
        for (int i = 0; i < lines.size(); i++) text.draw(list, size, mirrored() ? x + room - width(lines.get(i)) : x, y + i * linePitch(), color, lines.get(i));
        return lines.size() * linePitch();
    }

    /** Wrapped words centred on {@code middle}; returns the height used. */
    float centredLines(ImDrawList list, float middle, float y, float room, int color, String value) {
        var lines = wrap(value, room);
        for (int i = 0; i < lines.size(); i++) text.draw(list, size, middle - width(lines.get(i)) / 2, y + i * linePitch(), color, lines.get(i));
        return lines.size() * linePitch();
    }

    /** One line centred on {@code middle}, cut to {@code room}. */
    void centred(ImDrawList list, float middle, float y, float room, int color, String value) {
        String shown = text.fit(value, room, size);
        text.draw(list, size, middle - width(shown) / 2, y, color, shown);
    }

    // ---------------------------------------------------------------- controls

    boolean button(String label) { return button("", label, 0); }
    boolean button(String label, float width) { return button("", label, width); }

    /** {@code width}: 0 as wide as its words, -1 as wide as the panel. */
    boolean button(String icon, String label, float width) {
        float padding = ImGui.getStyle().getFramePaddingX();
        float room = width < 0 ? ImGui.getContentRegionAvailX() : width > 0 ? width : ImGui.getWindowWidth();
        float words = room - 2 * padding - iconWidth(icon);
        String shown = text.fit(label, words, size);
        boolean pressed;
        if (drawable(shown)) pressed = ImGui.button(joined(icon, shown) + TAIL + label, width, 0);
        else {
            pressed = ImGui.button(TAIL + label, width != 0 ? width : buttonWidth(icon, shown), 0);
            float total = iconWidth(icon) + width(shown);
            float x = ImGui.getItemRectMinX() + (ImGui.getItemRectSizeX() - total) / 2, y = ImGui.getItemRectMinY()
                    + (ImGui.getItemRectSizeY() - size.pixels) / 2;
            iconAndWords(ImGui.getWindowDrawList(), x, y, icon, shown);
        }
        if (!shown.equals(label)) tooltip(label);
        return pressed;
    }

    private void iconAndWords(ImDrawList list, float x, float y, String icon, String words) {
        int color = ImGui.getColorU32(ImGuiCol.Text);
        // The icon leads in reading order: on the right of words that read right to left.
        if (!icon.isEmpty() && mirrored()) {
            text.draw(list, size, x, y, color, words);
            text.draw(list, size, x + width(words) + 2 * space(), y, color, icon);
            return;
        }
        if (!icon.isEmpty()) text.draw(list, size, x, y, color, icon);
        text.draw(list, size, x + iconWidth(icon), y, color, words);
    }

    boolean menuItem(String label, String shortcut) { return menuItem("", label, shortcut, false, true); }
    boolean menuItem(String icon, String label, String shortcut) { return menuItem(icon, label, shortcut, false, true); }

    boolean menuItem(String icon, String label, String shortcut, boolean selected, boolean enabled) {
        if (drawable(label)) return ImGui.menuItem(joined(icon, label), shortcut, selected, enabled);
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
        boolean pressed = ImGui.menuItem(blank(iconWidth(icon) + width(label)) + TAIL + label, shortcut, selected, enabled);
        if (!enabled) ImGui.pushStyleColor(ImGuiCol.Text, ImGui.getStyle().getColor(ImGuiCol.TextDisabled));
        iconAndWords(ImGui.getWindowDrawList(), x, y, icon, label);
        if (!enabled) ImGui.popStyleColor();
        return pressed;
    }

    /** Esc was pressed over an open menu or list; whichever is open closes itself in the next frame. */
    boolean dismiss;

    /** Call at the start of an open popup; menus and drop-downs do it themselves. */
    void popup() { if (dismiss) ImGui.closeCurrentPopup(); }

    /** Whether Esc has something to close; asks for it at once. */
    boolean dismissPopup() { return dismiss = ImGui.isPopupOpen("", imgui.flag.ImGuiPopupFlags.AnyPopup); }

    boolean beginMenu(String label) {
        if (drawable(label)) return opened(ImGui.beginMenu(label));
        // Opening the menu makes its popup the current window, so take the bar's own list first.
        var list = ImGui.getWindowDrawList();
        float x = ImGui.getCursorScreenPosX() + (float) Math.floor(ImGui.getStyle().getItemSpacingX() / 2);
        float y = ImGui.getWindowPosY() + (ImGui.getWindowHeight() - size.pixels) / 2;
        boolean open = ImGui.beginMenu(blank(label) + TAIL + label);
        text.draw(list, size, x, y, ImGui.getColorU32(ImGuiCol.Text), label);
        return opened(open);
    }

    private boolean opened(boolean open) {
        if (open) popup();
        return open;
    }

    /** A check box; true when it was clicked. */
    boolean checkbox(String label, boolean value) {
        float room = ImGui.getContentRegionAvailX() - ImGui.getFrameHeight() - ImGui.getStyle().getItemInnerSpacingX();
        String shown = text.fit(label, room, size);
        boolean pressed;
        if (drawable(shown)) pressed = ImGui.checkbox(shown + TAIL + label, value);
        else {
            pressed = ImGui.checkbox(blank(shown) + TAIL + label, value);
            text.draw(ImGui.getWindowDrawList(), size, ImGui.getItemRectMinX() + ImGui.getFrameHeight()
                    + ImGui.getStyle().getItemInnerSpacingX(), ImGui.getItemRectMinY() + ImGui.getStyle().getFramePaddingY(),
                    ImGui.getColorU32(ImGuiCol.Text), shown);
        }
        if (!shown.equals(label)) tooltip(label);
        return pressed;
    }

    /** One row of a list. {@code id} keeps rows with the same words apart. */
    boolean selectable(String id, String label, boolean selected) {
        float room = ImGui.getContentRegionAvailX(), x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
        boolean pressed = ImGui.selectable(TAIL + id, selected);
        String shown = text.fit(label, room, size);
        text.draw(ImGui.getWindowDrawList(), size, mirrored() ? x + room - width(shown) : x, y,
                ImGui.getColorU32(ImGuiCol.Text), shown);
        if (!shown.equals(label)) tooltip(label);
        return pressed;
    }

    boolean selectable(String label, boolean selected) { return selectable(label, label, selected); }

    /** A drop-down showing {@code preview}; close it with {@link ImGui#endCombo()} when it is open. */
    boolean beginCombo(String id, String preview) {
        var list = ImGui.getWindowDrawList();
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
        float width = ImGui.calcItemWidth(), padding = ImGui.getStyle().getFramePaddingX();
        boolean open = ImGui.beginCombo(id, "");
        String shown = text.fit(preview, width - ImGui.getFrameHeight() - 2 * padding, size);
        text.draw(list, size, x + padding, y + ImGui.getStyle().getFramePaddingY(), ImGui.getColorU32(ImGuiCol.Text), shown);
        return opened(open);
    }

    /** A slider whose knob carries {@code words} around its number. */
    boolean slider(String id, int[] value, int min, int max, java.util.function.UnaryOperator<String> words) {
        String format = words.apply("%d");
        if (drawable(format)) return ImGui.sliderInt(id, value, min, max, format);
        boolean changed = ImGui.sliderInt(id, value, min, max, "");
        centred(words.apply(String.valueOf(value[0])));
        return changed;
    }

    boolean slider(String id, float[] value, float min, float max, java.util.function.UnaryOperator<String> words) {
        String format = words.apply("%.0f");
        if (drawable(format)) return ImGui.sliderFloat(id, value, min, max, format);
        boolean changed = ImGui.sliderFloat(id, value, min, max, "");
        centred(words.apply(String.valueOf(Math.round(value[0]))));
        return changed;
    }

    private void centred(String words) {
        String shown = text.fit(words, ImGui.getItemRectSizeX() - 8, size);
        text.draw(ImGui.getWindowDrawList(), size, ImGui.getItemRectMinX() + (ImGui.getItemRectSizeX() - width(shown)) / 2,
                ImGui.getItemRectMinY() + (ImGui.getItemRectSizeY() - size.pixels) / 2, ImGui.getColorU32(ImGuiCol.Text), shown);
    }

    boolean collapsing(String label, boolean openAtFirst) {
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY(), padding = ImGui.getStyle().getFramePaddingX();
        boolean open = ImGui.collapsingHeader(TAIL + label, openAtFirst ? imgui.flag.ImGuiTreeNodeFlags.DefaultOpen : 0);
        float left = size.pixels + 3 * padding;
        text.draw(ImGui.getWindowDrawList(), size, x + left, y + ImGui.getStyle().getFramePaddingY(),
                ImGui.getColorU32(ImGuiCol.Text), text.fit(label, ImGui.getItemRectMaxX() - x - left - padding, size));
        return open;
    }

    /** A docked panel. {@code id} stays the same in every language, so the layout does too. */
    boolean beginPanel(String label, String id) { return beginPanel(label, id, 0); }

    boolean beginPanel(String label, String id, int flags) { return beginPanel(label, id, null, flags); }

    /** {@code shown} becomes false when the creator closes the panel; null for one that stays. */
    boolean beginPanel(String label, String id, imgui.type.ImBoolean shown, int flags) {
        boolean shaped = !drawable(label);
        String title = (shaped ? blank(label) : label) + "###" + id;
        boolean open = shown == null ? ImGui.begin(title, flags) : ImGui.begin(title, shown, flags);
        if (shaped && open) {
            // ImGui leaves the tab's rectangle as the last item; it lies above the panel's own clip.
            var list = ImGui.getWindowDrawList();
            float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
            list.pushClipRect(x, y, ImGui.getItemRectMaxX(), ImGui.getItemRectMaxY(), false);
            text.draw(list, size, x + ImGui.getStyle().getFramePaddingX(), y + ImGui.getStyle().getFramePaddingY(),
                    ImGui.getColorU32(ImGuiCol.Text), label);
            list.popClipRect();
        }
        return open;
    }

    /** Explains the last control while the pointer rests on it. */
    void tooltip(String value) {
        if (!ImGui.isItemHovered(imgui.flag.ImGuiHoveredFlags.AllowWhenDisabled)) return;
        ImGui.beginTooltip();
        tooltipText(value);
        ImGui.endTooltip();
    }

    void tooltipText(String value) {
        float widest = 0;
        for (String line : text.wrap(value, 380, size)) widest = Math.max(widest, text.width(line, size));
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
        boolean mirrored = mirrored();
        var lines = text.wrap(value, 380, size);
        for (int i = 0; i < lines.size(); i++) text.draw(ImGui.getWindowDrawList(), size,
                mirrored ? x + widest - text.width(lines.get(i), size) : x, y + i * linePitch(), ImGui.getColorU32(ImGuiCol.Text), lines.get(i));
        ImGui.dummy(widest, lines.size() * linePitch() - 4);
    }

    // ---------------------------------------------------------------- typing

    /**
     * A line to type in. With {@code EnterReturnsTrue} it answers only to Enter, as in ImGui; but there imgui-java also
     * keeps what is typed to itself until then, so a list could not follow the letters and a button would miss them.
     */
    boolean input(String id, ImString value, String hint, int flags) {
        boolean enter = (flags & ImGuiInputTextFlags.EnterReturnsTrue) != 0;
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY(), room = ImGui.calcItemWidth();
        boolean changed = TypedText.input(text, id, value, flags & ~ImGuiInputTextFlags.EnterReturnsTrue);
        if (enter) changed = ImGui.isItemDeactivated() && (ImGui.isKeyPressed(ImGuiKey.Enter, false) || ImGui.isKeyPressed(ImGuiKey.KeypadEnter, false));
        if (value.get().isEmpty() && !ImGui.isItemActive()) at(ImGui.getWindowDrawList(), x + ImGui.getStyle().getFramePaddingX(),
                y + ImGui.getStyle().getFramePaddingY(), room - 2 * ImGui.getStyle().getFramePaddingX(),
                ImGui.getColorU32(ImGuiCol.TextDisabled), hint);
        return changed;
    }

    /** A search box: its icon, then what to type. */
    boolean search(String id, ImString value, String hint, int flags) {
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY() + ImGui.getStyle().getFramePaddingY();
        float lead = ImGui.getStyle().getFramePaddingX() + iconWidth(EditorIcons.SEARCH);
        ImGui.pushStyleVar(imgui.flag.ImGuiStyleVar.FramePadding, lead, ImGui.getStyle().getFramePaddingY());
        boolean changed = input(id, value, hint, flags);
        ImGui.popStyleVar();
        text.draw(ImGui.getWindowDrawList(), size, x + ImGui.getStyle().getFramePaddingX(), y,
                ImGui.getColorU32(ImGuiCol.TextDisabled), EditorIcons.SEARCH);
        return changed;
    }

    // ---------------------------------------------------------------- layout

    /** Puts the next control beside the last one when it fits there, and under it otherwise. */
    void beside(float width) { beside(width, ImGui.getStyle().getItemSpacingX()); }

    void beside(float width, float gap) {
        float right = ImGui.getCursorScreenPosX() + ImGui.getContentRegionAvailX();
        if (ImGui.getItemRectMaxX() + gap + width <= right + .5f) ImGui.sameLine(0, gap);
    }

    /** A button that flows: beside the last one if there is room for its words. */
    boolean flowButton(String label) {
        beside(buttonWidth(label));
        // Long words get the whole row, and shorten themselves when that is still not enough.
        return button(label, buttonWidth(label) > ImGui.getContentRegionAvailX() ? -1 : 0);
    }

    private static String joined(String icon, String label) { return icon.isEmpty() ? label : icon + "  " + label; }
    private boolean drawable(String value) { return DesktopText.plain(value) && !value.contains(TAIL); }
    private String blank(String value) { return blank(width(value)); }
    private String blank(float width) { return " ".repeat(Math.max(1, (int) Math.ceil(width / text.width(" ", size)))); }

    /** The style's own fading, for a colour that did not come from the style. */
    static int faded(int color) {
        float alpha = ImGui.getStyle().getAlpha();
        return alpha >= 1 ? color : color & 0xFFFFFF | Math.round((color >>> 24) * alpha) << 24;
    }

    /** ImGui fades a pushed colour itself, so take back the fading a style colour already has. */
    private static int unfaded(int color) {
        float alpha = ImGui.getStyle().getAlpha();
        return alpha >= 1 || alpha <= 0 ? color : color & 0xFFFFFF | Math.min(255, Math.round((color >>> 24) / alpha)) << 24;
    }
}
