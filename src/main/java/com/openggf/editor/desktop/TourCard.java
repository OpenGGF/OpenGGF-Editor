package com.openggf.editor.desktop;

import com.openggf.editor.welcome.EditorGuidedTour;
import com.openggf.editor.welcome.EditorGuidedTour.Step;
import imgui.ImGui;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiPopupFlags;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;

import static com.openggf.i18n.UiMessages.text;

/**
 * The guided first session in the editor window. The steps and their words are the engine's {@link EditorGuidedTour}; this
 * draws the step on a card over the level and points at the control it is about. The card never takes the keyboard, and
 * everything else keeps working while it is there.
 */
final class TourCard {
    /** Controls a step may point at. */
    enum Spot { TERRAIN, OBJECTS, LIBRARY, WORKSPACES, PLAY, SAVE, SHARE }

    private static final float WIDTH = 344, GAP = 14;
    /** How long the last words stay, in frames of the editor. */
    private static final int LAST = 330;

    private final EditorChromeHost host;
    private final StudioKit kit;
    private final Map<Spot, float[]> spots = new EnumMap<>(Spot.class);
    private Ui ui;
    private boolean running;
    private int last;
    private float height = 150;

    TourCard(EditorChromeHost host, StudioKit kit) { this.host = host; this.kit = kit; }

    /** Notes where the control just added lies. */
    void mark(Spot spot) { mark(spot, ImGui.getItemRectMinX(), ImGui.getItemRectMinY(), ImGui.getItemRectMaxX(), ImGui.getItemRectMaxY()); }
    void mark(Spot spot, float left, float top, float right, float bottom) { spots.put(spot, new float[] {left, top, right, bottom}); }

    /** What the step is about as the editor stands now: the way into the right mode, or the thing to use in it. Null for the level itself. */
    static Spot spot(Step step, boolean terrain, boolean objects) {
        return switch (step) {
            case MOVE_VIEW -> null;
            case PAINT_GROUND -> terrain ? Spot.LIBRARY : Spot.TERRAIN;
            case PLACE_ENEMY -> objects ? Spot.LIBRARY : Spot.OBJECTS;
            case DRAW_SPRITE -> Spot.WORKSPACES;
            case PLAYTEST, RETURN_TO_EDITOR -> Spot.PLAY;
            case SAVE_PROJECT -> Spot.SAVE;
            case SHARE_LEVEL -> Spot.SHARE;
        };
    }

    /** One editor tick. */
    void tick(EditorGuidedTour tour) {
        if (tour == null) return;
        tour.tickCelebration();
        if (tour.isActive()) { running = true; last = 0; }
        else if (running && tour.isCompleted()) { running = false; last = LAST; }
        else if (tour.isPaused()) running = false;
        if (last > 0) last--;
    }

    /**
     * {@code over} is the level view, which the card stays inside of. {@code alone}: the panels are away, so the steps wait until they are
     * back. {@code covered}: something else is in front, so nothing is pointed at.
     */
    void draw(EditorGuidedTour tour, EditorChromeShell.Area over, boolean alone, boolean terrain, boolean objects, boolean covered, Consumer<Runnable> queue) {
        if (tour == null) { spots.clear(); return; }
        ui = host.ui();
        if (tour.isCelebrationVisible()) news(over, "celebration", text("editor.welcome.celebration.badge"), text("editor.welcome.celebration.title"),
                text("editor.welcome.celebration.body"), Math.min(1, tour.celebrationFramesRemaining() / 30f), () -> queue.accept(tour::dismissCelebration));
        else if (tour.isActive() && !alone) step(tour, over, false, false, covered ? null : spots.get(spot(tour.currentStep(), terrain, objects)), queue);
        else if (last > 0) news(over, "done", "", text("editor.welcome.tour.completed"), "", Math.min(1, last / 30f), () -> last = 0);
        spots.clear();
    }

    /** The same card without anything to point at, for the page a step leads to; {@code top} keeps clear of what is below. */
    void draw(EditorGuidedTour tour, EditorChromeShell.Area over, boolean top, Consumer<Runnable> queue) {
        ui = host.ui();
        step(tour, over, top, true, null, queue);
    }

    /** {@code there}: the page the step leads to is open. */
    private void step(EditorGuidedTour tour, EditorChromeShell.Area over, boolean top, boolean there, float[] target, Consumer<Runnable> queue) {
        Step step = tour.currentStep();
        float width = Math.min(WIDTH, over.width() - 2 * GAP);
        if (width < 160) return;
        // About the level itself it stays low, where levels have little to see; otherwise next to what it is about.
        float x = over.x() + (ui.mirrored() ? GAP : over.width() - width - GAP), y = over.y() + (top ? GAP : over.height() - height - GAP);
        if (target != null) {
            boolean left = target[2] <= over.x() + 1, right = target[0] >= over.x() + over.width() - 1, beside = left || right;
            x = left ? over.x() + GAP : right ? over.x() + over.width() - width - GAP : Math.clamp((target[0] + target[2]) / 2 - width / 2, over.x() + GAP, over.x() + over.width() - width - GAP);
            y = beside ? Math.clamp(target[1] + 40, over.y() + GAP, Math.max(over.y() + GAP, over.y() + over.height() - height - GAP)) : over.y() + GAP + 6;
        }
        float glow = .72f + .28f * (float) Math.sin(ImGui.getTime() * 6);
        begin("##tour", x, y, width, glow);
        badge(text("editor.welcome.tour.badge", Map.of("step", String.valueOf(step.number()), "total", String.valueOf(tour.totalSteps()))), 1);
        heading(step.title());
        ui.paragraph(words(tour, step, there));
        ImGui.dummy(0, 2);
        if (tour.canGoBack()) {
            if (ui.button(text("editor.welcome.tour.back"))) queue.accept(tour::previousStep);
            kit.mark("tour.back");
            ui.tooltip("Alt+Left");
            ui.beside(ui.buttonWidth(text("editor.welcome.tour.skip")));
        }
        if (ui.button(text("editor.welcome.tour.skip"))) queue.accept(tour::skipStep);
        kit.mark("tour.skip");
        ui.tooltip("Alt+Right");
        if (ui.flowButton(text("editor.welcome.tour.hide"))) queue.accept(tour::pause);
        kit.mark("tour.hide");
        height = ImGui.getWindowHeight();
        end();
        if (target != null && !ImGui.isPopupOpen("", ImGuiPopupFlags.AnyPopup)) point(target, x, y, width, glow);
    }

    /** What to do, named as it is called in this window. {@code there}: the page the step leads to is open. */
    static String words(EditorGuidedTour tour, Step step, boolean there) {
        return switch (step) {
            case PLACE_ENEMY -> text("editor.desktop.tour.enemy", Map.of("objects", text("editor.editor_hud.objects_2z9is")));
            case DRAW_SPRITE -> there ? text("editor.desktop.tour.sprite_here") : text("editor.desktop.tour.sprite",
                    Map.of("menu", text("editor.desktop.workspaces"), "studio", text("editor.host.sprite_studio_workspace")));
            case SHARE_LEVEL -> text("editor.desktop.tour.share");
            default -> tour.instruction(step, false, null);
        };
    }

    /** A ring round the control and a line from the card to it. */
    private static void point(float[] target, float x, float y, float width, float glow) {
        var list = ImGui.getForegroundDrawList();
        int color = EditorChromeTheme.rgba(0xFFC845, glow);
        boolean panel = target[2] - target[0] > 200 && target[3] - target[1] > 200;
        float room = panel ? -2 : 3;
        list.addRect(target[0] - room, target[1] - room, target[2] + room, target[3] + room, color, 6, 0, 2.5f);
        if (panel) {
            // Panels can lie on any side; the arrow only fits when the card is right beside one.
            if (target[2] <= x) list.addTriangleFilled(x - 10, y + 24, x + 1, y + 16, x + 1, y + 32, color);
            else if (target[0] >= x + width) list.addTriangleFilled(x + width + 10, y + 24, x + width - 1, y + 16, x + width - 1, y + 32, color);
            return;
        }
        float to = (target[0] + target[2]) / 2, from = Math.clamp(to, x + 18, x + width - 18);
        list.addLine(to, target[3] + room, from, y - 7, color, 2.5f);
        list.addTriangleFilled(from - 8, y + 1, from + 8, y + 1, from, y - 9, color);
    }

    /** Good news over the middle of the level; a click on it, or a little time, takes it away. */
    private void news(EditorChromeShell.Area over, String id, String badge, String title, String body, float alpha, Runnable away) {
        float width = Math.min(WIDTH, over.width() - 2 * GAP);
        if (width < 160) return;
        ImGui.pushStyleVar(ImGuiStyleVar.Alpha, Math.max(.01f, alpha));
        begin("##" + id, over.x() + (over.width() - width) / 2, over.y() + GAP + 6, width, 1);
        if (!badge.isEmpty()) badge(badge, alpha);
        heading(title);
        if (!body.isEmpty()) ui.paragraph(body);
        if (ImGui.isWindowHovered() && ImGui.isMouseClicked(0)) away.run();
        end();
        ImGui.popStyleVar();
    }

    /** Wrapped, as some languages need two lines for what is said here. */
    private void heading(String words) { ui.sized(DesktopText.Size.TITLE, () -> ui.paragraph(words)); }

    private static void begin(String id, float x, float y, float width, float glow) {
        ImGui.setNextWindowPos(x, y);
        ImGui.setNextWindowSize(width, 0);
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 16, 12);
        ImGui.pushStyleVar(ImGuiStyleVar.WindowBorderSize, 1.5f);
        ImGui.pushStyleVar(ImGuiStyleVar.WindowRounding, 8);
        ImGui.pushStyleColor(ImGuiCol.WindowBg, EditorChromeTheme.rgba(0x1D2128, .98f));
        ImGui.pushStyleColor(ImGuiCol.Border, EditorChromeTheme.rgba(0xFFC845, glow));
        ImGui.begin(id, ImGuiWindowFlags.NoDecoration | ImGuiWindowFlags.NoMove | ImGuiWindowFlags.NoDocking | ImGuiWindowFlags.NoSavedSettings
                | ImGuiWindowFlags.AlwaysAutoResize | ImGuiWindowFlags.NoFocusOnAppearing | ImGuiWindowFlags.NoNav);
    }

    private static void end() {
        ImGui.end();
        ImGui.popStyleColor(2);
        ImGui.popStyleVar(3);
    }

    private void badge(String words, float alpha) {
        float width = ui.width(words) + 16, room = ImGui.getContentRegionAvailX();
        float x = ImGui.getCursorScreenPosX() + (ui.mirrored() ? room - width : 0), y = ImGui.getCursorScreenPosY();
        var list = ImGui.getWindowDrawList();
        list.addRectFilled(x, y, x + width, y + 21, EditorChromeTheme.rgba(0xFFC845, alpha), 10.5f);
        ui.at(list, x + 8, y + 2, width, EditorChromeTheme.rgba(0x1A1300, alpha), words);
        ImGui.dummy(width, 21);
    }

    /** What the Help menu offers about the tour. */
    void menu(EditorGuidedTour tour, Consumer<Runnable> queue) {
        ui = host.ui();
        if (tour.isActive()) {
            if (ui.menuItem(text("editor.welcome.tour.menu_skip"), "Alt+Right")) queue.accept(tour::skipStep);
            if (tour.canGoBack() && ui.menuItem(text("editor.welcome.tour.menu_back"), "Alt+Left")) queue.accept(tour::previousStep);
            if (ui.menuItem(text("editor.welcome.tour.menu_pause"), "")) queue.accept(tour::pause);
        } else if (tour.isPaused() && ui.menuItem(text("editor.welcome.tour.menu_resume"), "")) queue.accept(tour::resume);
        if (ui.menuItem(text("editor.welcome.tour.menu_replay"), "")) queue.accept(tour::replay);
    }
}
