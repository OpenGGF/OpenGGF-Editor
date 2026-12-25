package com.openggf.editor.desktop;

import com.openggf.editor.EditorHierarchyDepth;
import com.openggf.editor.LevelEditorController;
import com.openggf.editor.hud.EditorHudLayout.Rect;
import com.openggf.editor.hud.LevelOverview;
import imgui.ImGui;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImBoolean;

import java.util.function.Consumer;

import static com.openggf.i18n.UiMessages.text;

/** The whole level in a panel of its own. The level view goes where the picture is pressed; the picture and its marks are the engine's. */
final class OverviewPanel implements AutoCloseable {
    static final String ID = "overview";
    /** An edit shows this many frames later, so that letting go of a brush never waits for it. */
    private static final int SETTLED = 12;
    private static final float FLAG = 14;

    private final StudioKit kit;
    private final LevelOverview overview = new LevelOverview();
    private final ImBoolean open = new ImBoolean();
    /** Where the pointer holds the view, until the next editor tick has taken it there. */
    private double[] wanted;
    private boolean held, inSight, forward;
    private int goal = -1;

    OverviewPanel(StudioKit kit) { this.kit = kit; }

    /** Whether the panel was in sight in the last frame, not behind another one. */
    boolean inSight() { return inSight; }

    /** Brings the panel before the others in its place. */
    void forward() { forward = true; }

    /** Nothing was drawn of it. */
    void away() { inSight = held = false; }

    /** One editor tick. The view moves once in each, however many frames there were. */
    void tick(LevelEditorController controller) {
        if (wanted != null && controller.currentLevel() != null) LevelOverview.show(controller, wanted[0], wanted[1]);
        wanted = null;
    }

    /** Returns false when the creator closed it. */
    boolean draw(LevelEditorController controller, Consumer<Runnable> edits) {
        Ui ui = kit.ui();
        open.set(true);
        if (forward && !inSight) ImGui.setNextWindowFocus();
        forward = false;
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 10, 10);
        inSight = ui.beginPanel(text("editor.overview.title"), ID, open, ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoScrollWithMouse);
        if (!inSight) held = false;
        else if (controller.currentLevel() == null) ui.dimParagraph(text("editor.desktop.no_level"));
        else level(ui, controller, edits);
        ImGui.end();
        ImGui.popStyleVar();
        return open.get();
    }

    private void level(Ui ui, LevelEditorController controller, Consumer<Runnable> edits) {
        float pixels = Math.max(1, ImGui.getIO().getDisplayFramebufferScaleX());
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY(), width = ImGui.getContentRegionAvailX(), height = ImGui.getContentRegionAvailY();
        float row = ImGui.getFrameHeight() + 8;
        overview.look(controller, ImGui.getFrameCount(), SETTLED);
        // The picture stands at the top; what is left below it says what it shows.
        overview.fit(new Rect(x, y, width, Math.max(16, height - row)), pixels, false);
        overview.fit(new Rect(x, y, width, overview.area().h()), pixels, false);
        Rect area = overview.area();
        var list = ImGui.getWindowDrawList();
        list.addRectFilled(area.x(), area.y(), area.right(), area.bottom(), EditorChromeTheme.CELL_BG);
        list.addImage(overview.picture(pixels), area.x(), area.y(), area.right(), area.bottom());
        ImGui.setCursorScreenPos(area.x(), area.y());
        ImGui.invisibleButton("##level", area.w(), area.h());
        kit.mark("overview");
        list.pushClipRect(area.x(), area.y(), area.right(), area.bottom(), true);
        overview.marks(new EditorChromeShell.CanvasPort(list), FLAG);
        list.popClipRect();
        boolean world = controller.depth() == EditorHierarchyDepth.WORLD;
        held = world && ImGui.isItemActive();
        if (held) wanted = new double[] {overview.worldX(ImGui.getMousePosX()), overview.worldY(ImGui.getMousePosY())};
        if (world) {
            Rect here = overview.frame(LevelOverview.view(controller));
            list.addRect(here.x() - 1, here.y() - 1, here.right() + 1, here.bottom() + 1, EditorChromeTheme.rgba(0, .8f), 0, 0, 3);
            list.addRect(here.x(), here.y(), here.right(), here.bottom(), held || ImGui.isItemHovered() ? EditorChromeTheme.SELECTION : EditorChromeTheme.rgba(0xFFFFFF, 1), 0, 0, 1.5f);
        }
        list.addRect(area.x() - 1, area.y() - 1, area.right() + 1, area.bottom() + 1, EditorChromeTheme.GRID_LINE);
        ImGui.setCursorScreenPos(x, area.bottom() + 8);
        float bottom = y + height;
        places(ui, controller, edits);
        legend(ui, x, ImGui.getCursorScreenPosY() + 2, width, bottom);
    }

    /** The start, one goal after the other, and how large the level is. */
    private void places(Ui ui, LevelEditorController controller, Consumer<Runnable> edits) {
        var start = overview.start();
        var goals = overview.goals();
        String size = overview.size();
        if (start != null) {
            if (ui.button(EditorIcons.MAP_PIN, text("editor.overview.start"), 0)) edits.accept(() -> overview.go(controller, start[0], start[1]));
            kit.mark("overview.start");
        }
        if (!goals.isEmpty()) {
            if (start != null) ui.beside(ui.buttonWidth(EditorIcons.FLAG, text("editor.overview.goal")));
            if (ui.button(EditorIcons.FLAG, text("editor.overview.goal"), 0)) {
                goal = (goal + 1) % goals.size();
                var next = goals.get(goal);
                edits.accept(() -> overview.go(controller, next.x(), next.y()));
            }
            kit.mark("overview.goal");
        }
        if (start == null && goals.isEmpty()) { ui.dim(size); return; }
        // Only beside the buttons: where that is too narrow, the picture matters more.
        float right = ImGui.getWindowPosX() + ImGui.getWindowWidth() - ImGui.getStyle().getWindowPaddingX(), left = ImGui.getItemRectMaxX() + 12;
        if (ui.width(size) <= right - left) ui.at(ImGui.getWindowDrawList(), right - ui.width(size), ImGui.getItemRectMinY() + ImGui.getStyle().getFramePaddingY(),
                right - left, EditorChromeTheme.TEXT_DIM, size);
    }

    /** What the colours mean, if there is room for all of it. */
    private void legend(Ui ui, float x, float y, float width, float bottom) {
        var entries = overview.legend();
        float pitch = ui.linePitch(), at = 0;
        int rows = 1;
        for (var entry : entries) {
            float w = 14 + ui.width(entry.label());
            if (at > 0 && at + w > width) { at = 0; rows++; }
            at += w + 14;
        }
        if (y + rows * pitch > bottom) return;
        var list = ImGui.getWindowDrawList();
        at = 0;
        for (var entry : entries) {
            float w = 14 + ui.width(entry.label());
            if (at > 0 && at + w > width) { at = 0; y += pitch; }
            float left = ui.mirrored() ? x + width - at - w : x + at;
            list.addRectFilled(ui.mirrored() ? left + w - 8 : left, y + 4, ui.mirrored() ? left + w : left + 8, y + 12, EditorChromeTheme.rgba(entry.colour(), 1), 2);
            ui.at(list, ui.mirrored() ? left : left + 14, y, width, EditorChromeTheme.TEXT_DIM, entry.label());
            at += w + 14;
        }
    }

    @Override public void close() { overview.close(); }
}
