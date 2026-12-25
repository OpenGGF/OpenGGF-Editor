package com.openggf.editor.desktop;

import com.openggf.editor.desktop.DesktopText.Size;
import imgui.ImGui;
import imgui.ImGuiInputTextCallbackData;
import imgui.callback.ImGuiInputTextCallback;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiInputTextFlags;
import imgui.type.ImString;

import java.nio.charset.StandardCharsets;

/**
 * A text field that shows any script. ImGui keeps doing the editing; when the words need shaping
 * its own drawing is hidden and the shaped line, its selection and its caret are drawn instead.
 */
final class TypedText {
    private static final int HIDDEN = 0x00FFFFFF;
    private static final float CARET_WIDTH = 1.5f;
    // Only one field can be typed in at a time.
    private static int caret, selectionStart, selectionEnd, wantedCaret = -1, wantedAnchor = -1, anchor;

    /** Reads the caret ImGui keeps, and moves it where the pointer is in the shaped line. */
    private static final ImGuiInputTextCallback EDITING = new ImGuiInputTextCallback() {
        @Override public void accept(ImGuiInputTextCallbackData data) {
            String typed = data.getBuf();
            if (wantedCaret >= 0) {
                data.setCursorPos(bytes(typed, wantedCaret));
                data.setSelectionStart(bytes(typed, wantedAnchor));
                data.setSelectionEnd(bytes(typed, wantedCaret));
                wantedCaret = -1;
            }
            caret = characters(typed, data.getCursorPos());
            selectionStart = characters(typed, Math.min(data.getSelectionStart(), data.getSelectionEnd()));
            selectionEnd = characters(typed, Math.max(data.getSelectionStart(), data.getSelectionEnd()));
        }
    };

    private TypedText() { }

    static boolean input(DesktopText text, String id, ImString value, int flags) {
        flags |= ImGuiInputTextFlags.CallbackAlways;
        if (DesktopText.plain(value.get())) return ImGui.inputText(id, value, flags, EDITING);
        int color = ImGui.getColorU32(ImGuiCol.Text), marked = ImGui.getColorU32(ImGuiCol.TextSelectedBg);
        ImGui.pushStyleColor(ImGuiCol.Text, HIDDEN);
        ImGui.pushStyleColor(ImGuiCol.InputTextCursor, HIDDEN);
        ImGui.pushStyleColor(ImGuiCol.TextSelectedBg, 0);
        boolean changed = ImGui.inputText(id, value, flags, EDITING);
        ImGui.popStyleColor(3);
        draw(text, value.get(), color, marked);
        return changed;
    }

    private static void draw(DesktopText text, String typed, int color, int marked) {
        float padding = ImGui.getStyle().getFramePaddingX(), left = ImGui.getItemRectMinX() + padding;
        float top = ImGui.getItemRectMinY() + ImGui.getStyle().getFramePaddingY(), right = ImGui.getItemRectMaxX() - padding;
        float width = text.width(typed, Size.BODY), room = right - left;
        boolean active = ImGui.isItemActive();
        int at = Math.min(caret, typed.length());
        float x = text.rightToLeft(typed) ? right - width : left;
        // Keep the caret in view in a line longer than its field.
        if (width > room) {
            float seen = active ? text.caretX(typed, at) : text.rightToLeft(typed) ? width : 0;
            x = left - Math.clamp(seen - room / 2, 0, width - room);
        }
        if (active && ImGui.isMouseDown(0)) {
            int under = text.indexAt(typed, ImGui.getMousePosX() - x);
            if (ImGui.isMouseClicked(0)) anchor = under;
            wantedAnchor = anchor;
            wantedCaret = under;
        }
        var list = ImGui.getWindowDrawList();
        list.pushClipRect(left - 1, ImGui.getItemRectMinY(), right + 1, ImGui.getItemRectMaxY(), true);
        if (active && selectionEnd > selectionStart) for (float[] range : text.ranges(typed, selectionStart, Math.min(selectionEnd, typed.length())))
            list.addRectFilled(x + range[0], top - 2, x + range[1], top + Size.BODY.pixels + 2, marked);
        text.draw(list, Size.BODY, x, top, color, typed);
        if (active && ImGui.getTime() % 1.2 < .8) {
            float cx = x + text.caretX(typed, at);
            list.addLine(cx, top - 1, cx, top + Size.BODY.pixels + 1, color, CARET_WIDTH);
        }
        list.popClipRect();
    }

    /** ImGui counts bytes of UTF-8 where Java counts characters. */
    static int bytes(String typed, int characters) {
        return typed.substring(0, Math.min(characters, typed.length())).getBytes(StandardCharsets.UTF_8).length;
    }

    static int characters(String typed, int bytes) {
        byte[] all = typed.getBytes(StandardCharsets.UTF_8);
        return new String(all, 0, Math.clamp(bytes, 0, all.length), StandardCharsets.UTF_8).length();
    }
}
