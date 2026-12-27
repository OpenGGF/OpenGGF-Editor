package com.openggf.editor.desktop;

import com.openggf.editor.hud.EditorHudLayout.Rect;
import com.openggf.editor.hud.SpriteStudioPainter;
import com.openggf.editor.hud.SpriteStudioPictures;
import imgui.ImDrawList;
import imgui.ImGui;

/**
 * Draws the engine studio's canvas and preview stages into a box of the window. A unit is always a
 * whole number of screen pixels, so sprite pixels stay square on scaled displays.
 */
final class StudioPainter implements SpriteStudioPainter {
    private final ImDrawList list;
    private final SpriteStudioPictures pictures;
    private final long tick;
    private final float left, top, width, height, unit;
    private final int scale;

    /** {@code size} is how large one unit should be in window pixels. */
    StudioPainter(ImDrawList list, SpriteStudioPictures pictures, long tick, float x, float y, float width, float height, float size) {
        float density = Math.max(.1f, ImGui.getIO().getDisplayFramebufferScaleX());
        this.list = list;
        this.pictures = pictures;
        this.tick = tick;
        this.width = width;
        this.height = height;
        scale = Math.max(1, Math.round(size * density));
        unit = scale / density;
        left = Math.round(x * density) / density;
        top = Math.round(y * density) / density;
    }

    /** The box in units, from its own top left. */
    Rect area() { return new Rect(0, 0, width / unit, height / unit); }
    float unitX(float windowX) { return (windowX - left) / unit; }
    float unitY(float windowY) { return (windowY - top) / unit; }
    float unit() { return unit; }

    @Override public int scale() { return scale; }
    @Override public long tick() { return tick; }
    @Override public SpriteStudioPictures pictures() { return pictures; }

    @Override public void rect(float x, float y, float w, float h, int rgb, float alpha) {
        if (w <= 0 || h <= 0) return;
        list.addRectFilled(left + x * unit, top + y * unit, left + (x + w) * unit, top + (y + h) * unit, Ui.faded(EditorChromeTheme.rgba(rgb, alpha)));
    }

    @Override public void image(int texture, float x, float y, float w, float h, float u0, float vTop, float u1, float vBottom, float alpha) {
        if (texture != 0) list.addImage(texture, left + x * unit, top + y * unit, left + (x + w) * unit, top + (y + h) * unit,
                u0, vTop, u1, vBottom, Ui.faded(EditorChromeTheme.rgba(0xFFFFFF, alpha)));
    }

    @Override public void clip(Rect rect) {
        list.pushClipRect(left + rect.x() * unit, top + rect.y() * unit, left + rect.right() * unit, top + rect.bottom() * unit, true);
    }

    @Override public void unclip() { list.popClipRect(); }
}
