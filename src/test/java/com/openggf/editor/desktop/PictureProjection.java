package com.openggf.editor.desktop;

/** The projection the engine's menu renderer expects: menu units with the origin at the bottom left. */
final class PictureProjection {
    private PictureProjection() { }

    static float[] menu(float width) {
        return new float[] {2 / width, 0, 0, 0, 0, 2 / 224f, 0, 0, 0, 0, -1, 0, -1, -1, 0, 1};
    }
}
