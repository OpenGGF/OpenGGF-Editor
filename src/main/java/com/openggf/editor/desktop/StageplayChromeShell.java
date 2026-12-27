package com.openggf.editor.desktop;

import com.openggf.editor.EditorLabels;
import com.openggf.i18n.UiMessages;
import com.openggf.stageplay.StageplayDocument;
import com.openggf.stageplay.StageplayDialogue;
import com.openggf.stageplay.StageplayTimeline;
import com.openggf.editor.stageplay.StageplayWorkspace;
import com.openggf.editor.stageplay.StageplayWorkspace.Action;
import imgui.ImGui;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiDir;
import imgui.flag.ImGuiDockNodeFlags;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImInt;
import imgui.type.ImString;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.openggf.i18n.UiMessages.text;

/** Desktop presentation of the engine-owned Stageplay authoring workspace. */
final class StageplayChromeShell implements com.openggf.stageplay.editor.StageplayRouteOverlay.Painter {
    @Override public void line(float x1, float y1, float x2, float y2, int rgb, float width) {
        ImGui.getBackgroundDrawList().addLine(x1, y1, x2, y2, color(rgb), width);
    }
    private static int color(int rgb) {
        return 0xFF000000 | (rgb & 255) << 16 | (rgb & 0xFF00) | (rgb >> 16 & 255);
    }

    record Frame(StageplayWorkspace workspace, Consumer<Runnable> queue,
                 int gameX, int gameY, int gameWidth, int gameHeight, int gameScale) {
        void invoke(Action action) { queue.accept(() -> workspace.invoke(action)); }
        void seek(int frame) { queue.accept(() -> workspace.seek(frame)); }
        void select(String id) { queue.accept(() -> workspace.selectActor(id)); }
    }
    record CueRow(int frame, String track, String detail, String actorId) { }

    private static final String CAST = "stageplayCast";
    private static final String INSPECTOR = "stageplayDirection";
    private static final String TIMELINE = "stageplayTimeline";
    private static final int FIXED_WINDOW = ImGuiWindowFlags.NoDecoration | ImGuiWindowFlags.NoMove
            | ImGuiWindowFlags.NoDocking | ImGuiWindowFlags.NoSavedSettings
            | ImGuiWindowFlags.NoBringToFrontOnFocus | ImGuiWindowFlags.NoNavFocus;
    private static final float STATUS_HEIGHT = 28;
    private static final int ROW_PAGE_SIZE = 64;

    private final EditorChromeHost host;
    private Ui ui;
    private float toolbarHeight = 70;
    private long rowRevision = -1;
    private final ImString filter = new ImString(128);
    private boolean resetLayout;
    private int dock;
    private boolean commandPalette;
    private boolean pickerDragged;
    private boolean focusPalette;
    private int cuePage;
    private StageplayDocument rowDocument;
    private List<CueRow> cachedRows = List.of();
    private EditorChromeShell.Area canvas = new EditorChromeShell.Area(0, 0, 1, 1);

    StageplayChromeShell(EditorChromeHost host) { this.host = host; }

    static boolean compactLayout(float width, float height) { return width < 1100 || height < 480; }

    /** Prefer crisp integer upscaling, but fit scenes larger than the authoring canvas. */
    static int[] fitPreview(int x, int y, int width, int height, int logicalWidth, int logicalHeight) {
        if (width >= logicalWidth && height >= logicalHeight)
            return EditorChromeHost.fitIntegerViewport(x, y, width, height, logicalWidth, logicalHeight);
        double fit = Math.min(width / (double) Math.max(1, logicalWidth), height / (double) Math.max(1, logicalHeight));
        int w = Math.max(1, (int) (logicalWidth * fit)), h = Math.max(1, (int) (logicalHeight * fit));
        return new int[] {x + (width - w) / 2, y + (height - h) / 2, w, h, 0};
    }

    EditorChromeShell.Area draw(Frame frame) {
        ui = host.ui();
        ImGui.pushFont(host.bodyFont(), EditorChromeHost.BODY_SIZE);
        try {
            ImGui.beginDisabled(frame.workspace.recording());
            float menuHeight;
            try { menuHeight = menu(frame); }
            finally { ImGui.endDisabled(); }
            var viewport = ImGui.getMainViewport();
            float x = viewport.getPosX(), y = viewport.getPosY() + menuHeight;
            float width = viewport.getSizeX(), height = viewport.getSizeY() - menuHeight;
            toolbar(frame, x, y, width);
            dockspace(x, y + toolbarHeight, width, height - toolbarHeight - STATUS_HEIGHT);
            ImGui.beginDisabled(frame.workspace.recording());
            try {
                cast(frame);
                inspector(frame);
                timeline(frame);
            } finally { ImGui.endDisabled(); }
            canvasFrame(frame);
            status(frame, x, y + height - STATUS_HEIGHT, width);
            commands(frame);
        } finally {
            ImGui.popFont();
        }
        return canvas;
    }

    private float menu(Frame frame) {
        if (!ImGui.beginMainMenuBar()) return 0;
        try {
            float height = ImGui.getWindowHeight();
            if (ui.beginMenu(text("editor.stageplay_menu_presentation.file_1axlo"))) {
                try {
                    menuItem(frame, Action.NEW, "");
                    menuItem(frame, Action.OPEN, "");
                    menuItem(frame, Action.IMPORT_SCREENPLAY, "");
                    menuItem(frame, Action.EXPORT_SCREENPLAY, "");
                    ImGui.separator();
                    menuItem(frame, Action.SAVE, "Ctrl+S");
                    menuItem(frame, Action.SAVE_AS, "Ctrl+Shift+S");
                    menuItem(frame, Action.EXPORT, "");
                    ImGui.separator();
                    if (ui.menuItem(Action.EXIT.label(), "F4")) frame.queue.accept(frame.workspace::deactivate);
                } finally { ImGui.endMenu(); }
            }
            if (ui.beginMenu(text("editor.menu.group.edit"))) {
                try {
                    if (ui.menuItem("", Action.UNDO.label(), "Ctrl+Z", false, frame.workspace.controller().canUndo())) frame.invoke(Action.UNDO);
                    if (ui.menuItem("", Action.REDO.label(), "Ctrl+Y", false, frame.workspace.controller().canRedo())) frame.invoke(Action.REDO);
                    ImGui.separator();
                    menuItem(frame, Action.SCENE, "");
                    menuItem(frame, Action.FILM_FORMAT, "");
                } finally { ImGui.endMenu(); }
            }
            if (ui.beginMenu(text("editor.desktop.stageplay.direct"))) {
                try {
                    for (Action action : List.of(Action.ADD_ACTOR, Action.EDIT_ACTOR, Action.DELETE_ACTOR,
                            Action.SET_KEY, Action.PUPPET_ACTIONS, Action.PLACE_ON_FLOOR, Action.ROUTE_HELPER, Action.OBJECTS, Action.DELETE_KEY, Action.CAMERA_MODE, Action.SET_CAMERA_KEY, Action.CAMERA_KEY,
                            Action.RECORD_CAMERA, Action.CAMERA_EFFECTS, Action.SCENE_CHANGES, Action.CAPTION, Action.DIALOGUE, Action.DIALOGUE_TYPERS, Action.DIALOGUE_SKINS, Action.AUDIO, Action.RECORD))
                        menuItem(frame, action, "");
                } finally { ImGui.endMenu(); }
            }
            if (ui.beginMenu(text("editor.menu.group.view"))) {
                try {
                    if (ui.menuItem(EditorIcons.SEARCH, text("editor.menu.main.all_commands"), "F1")) toggleCommandPalette();
                    if (ui.menuItem(text("editor.desktop.reset_layout"), "")) resetLayout = true;
                } finally { ImGui.endMenu(); }
            }
            String state = frame.workspace.controller().dirty() ? text("menu.mods.merge.unsaved_changes")
                    : frame.workspace.path() == null ? text("editor.stageplay_workspace.new_scene_1y5ft2k") : text("editor.editor_hud_painter.saved_1bfcyv");
            ImGui.setCursorPosX(Math.max(ImGui.getCursorPosX(), ImGui.getWindowWidth() - ui.width(state) - 18));
            ui.colored(frame.workspace.controller().dirty() ? EditorChromeTheme.UNSAVED : EditorChromeTheme.SAVED, state);
            return height;
        } finally { ImGui.endMainMenuBar(); }
    }

    private void menuItem(Frame frame, Action action, String shortcut) {
        if (ui.menuItem(action.label(), shortcut)) frame.invoke(action);
    }

    private void toolbar(Frame frame, float x, float y, float width) {
        ImGui.setNextWindowPos(x, y);
        ImGui.setNextWindowSize(width, toolbarHeight);
        if (ImGui.begin("##stageplayToolbar", FIXED_WINDOW)) {
            boolean recording = frame.workspace.recording(), camera = frame.workspace.cameraMode();
            ImGui.beginDisabled(recording);
            if (ui.button(Action.EXIT.label() + "  F4")) frame.queue.accept(frame.workspace::deactivate);
            if (flowButton(frame.workspace.controller().playing() ? EditorIcons.PAUSE : EditorIcons.PLAY,
                    frame.workspace.controller().playing() ? text("editor.stageplay_hud.pause_19rys6") : text("editor.stageplay_hud.play_1hdg4")))
                frame.invoke(Action.PLAY);
            ImGui.endDisabled();
            if (flowButton(EditorIcons.STOP, Action.STOP.label())) frame.invoke(Action.STOP);
            if (flowButton(EditorIcons.CIRCLE_DOT, recording ? text("editor.desktop.stageplay.finish_take")
                    : withKey(camera ? text("editor.desktop.stageplay.record_camera") : text("editor.desktop.stageplay.record_actor"), "R"))) {
                if (recording) frame.queue.accept(frame.workspace::stop);
                else frame.invoke(camera ? Action.RECORD_CAMERA : Action.RECORD);
            }
            ui.tooltip(text("editor.desktop.stageplay.take_help"));
            ImGui.beginDisabled(recording);
            if (camera) ImGui.pushStyleColor(ImGuiCol.Button, EditorChromeTheme.ACCENT);
            if (flowButton("", withKey(Action.CAMERA_MODE.label(), "C"))) frame.invoke(Action.CAMERA_MODE);
            if (camera) ImGui.popStyleColor();
            ImGui.endDisabled();
            ui.clipped(camera ? text("editor.desktop.stageplay.camera_keys_help")
                    : frame.workspace.controller().document().name(), EditorChromeTheme.TEXT_DIM);
            // The next frame makes room for as many rows as the words of this language took.
            toolbarHeight = ImGui.getItemRectMaxY() - ImGui.getWindowPosY() + ImGui.getStyle().getWindowPaddingY();
        }
        ImGui.end();
    }

    private static String withKey(String label, String key) { return label + "  " + key; }

    private boolean flowButton(String icon, String label) {
        ui.beside(ui.buttonWidth(icon, label));
        return ui.button(icon, label, 0);
    }

    private void dockspace(float x, float y, float width, float height) {
        ImGui.setNextWindowPos(x, y);
        ImGui.setNextWindowSize(width, Math.max(1, height));
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0, 0);
        ImGui.begin("##stageplayDockHost", FIXED_WINDOW | ImGuiWindowFlags.NoBackground);
        ImGui.popStyleVar();
        try {
            boolean compact = compactLayout(width,height);
            // Each way of laying things out remembers where its panels were put.
            int dockId = ImGui.getID(compact ? "StageplayDockCompact" : "StageplayDock");
            if (resetLayout || dockId != dock && dock != 0 || !EditorChromeHost.hasPanels(dockId)) {
                imgui.internal.ImGui.dockBuilderRemoveNode(dockId);
                imgui.internal.ImGui.dockBuilderAddNode(dockId, imgui.internal.flag.ImGuiDockNodeFlags.DockSpace);
                imgui.internal.ImGui.dockBuilderSetNodeSize(dockId, Math.max(1, width), Math.max(1, height));
                var left = new ImInt(); var right = new ImInt(); var rest = new ImInt(); var center = new ImInt(); var bottom = new ImInt();
                imgui.internal.ImGui.dockBuilderSplitNode(dockId, ImGuiDir.Down, .28f, bottom, rest);
                imgui.internal.ImGui.dockBuilderSplitNode(rest.get(), ImGuiDir.Left, Math.min(.25f, 245f / Math.max(1, width)), left, center);
                imgui.internal.ImGui.dockBuilderDockWindow("###" + CAST, left.get());
                if (compact) imgui.internal.ImGui.dockBuilderDockWindow("###" + INSPECTOR, left.get());
                else {
                    imgui.internal.ImGui.dockBuilderSplitNode(center.get(), ImGuiDir.Right, Math.min(.35f, 310f / Math.max(1, width - 245)), right, rest);
                    imgui.internal.ImGui.dockBuilderDockWindow("###" + INSPECTOR, right.get());
                }
                imgui.internal.ImGui.dockBuilderDockWindow("###" + TIMELINE, bottom.get());
                imgui.internal.ImGui.dockBuilderFinish(dockId);
                resetLayout = false;
            }
            dock = dockId;
            ImGui.dockSpace(dockId, 0, 0, ImGuiDockNodeFlags.PassthruCentralNode);
            var central = imgui.internal.ImGui.dockBuilderGetCentralNode(dockId);
            if (central != null && central.getSizeX() > 0)
                canvas = new EditorChromeShell.Area(central.getPosX(), central.getPosY(), central.getSizeX(), central.getSizeY());
            else canvas = new EditorChromeShell.Area(x, y, width, height);
        } finally { ImGui.end(); }
    }

    private void cast(Frame frame) {
        if (ui.beginPanel(text("editor.stageplay_hud.cast_18uvz"), CAST)) {
            ui.dimParagraph(text("editor.desktop.stageplay.native_world"));
            if (ui.button(Action.ADD_ACTOR.label(), -1)) frame.invoke(Action.ADD_ACTOR);
            if (ui.button(text("editor.stageplay.presentation.title_object_cast"), -1)) frame.invoke(Action.OBJECTS);
            var actors = frame.workspace.controller().document().actors();
            if (actors.isEmpty()) ui.dimParagraph(text("editor.stageplay_hud.add_an_actor_to_start_directing_1n3pb6h"));
            for (var actor : actors) {
                boolean physical = frame.workspace.controller().document().puppets().stream().anyMatch(p -> p.actorId().equals(actor.id()));
                actor(frame, actor.id(), actor.name(), gameName(actor.gameId()) + " / "
                        + (physical ? text("editor.value.live") : text("editor.value.posed")));
            }
            for (var actor : frame.workspace.controller().document().objectActors())
                actor(frame, actor.id(), actor.name(), gameName(actor.gameId()) + " / " + text("editor.editor_hud_painter.object_12ydt9b"));
            ImGui.separator();
            for (Action action : List.of(Action.SCENE, Action.CAMERA_KEY, Action.CAMERA_EFFECTS, Action.SCENE_CHANGES, Action.FILM_FORMAT,
                    Action.DIALOGUE, Action.SPEAKER_VOICE, Action.CAPTION, Action.AUDIO))
                if (ui.button(action.label(), -1)) frame.invoke(action);
        }
        ImGui.end();
    }

    private void actor(Frame frame, String id, String name, String kind) {
        ImGui.pushID(id);
        try {
            if (ui.selectable("actor", name, id.equals(frame.workspace.controller().selectedActorId()))) frame.select(id);
            ui.dimParagraph(kind);
            ImGui.spacing();
        } finally { ImGui.popID(); }
    }

    private void heading(String title) {
        ImGui.dummy(0, 12);
        ui.heading(title, EditorChromeTheme.SELECTION);
    }

    private void swatch(String label, int rgb) {
        ImGui.colorButton("##"+label, ((rgb>>16)&255)/255f, ((rgb>>8)&255)/255f, (rgb&255)/255f, 1, 0, 8, 8);
        ImGui.sameLine(0, 4); ui.dim(label);
    }

    private void place(double x, double y) {
        ui.paragraph(text("editor.stageplay_menu_presentation.position_dfplqh") + "   " + coordinate(x) + ", " + coordinate(y));
    }

    private void inspector(Frame frame) {
        if (ui.beginPanel(text("editor.desktop.stageplay.directing"), INSPECTOR)) {
            var route = frame.workspace.routeOverlay();
            if (route != null) {
                heading(text("editor.route_tape.title_route"));
                ui.notice(route.result().success() ? EditorChromeTheme.SAVED : EditorChromeTheme.WARNING, route.summary());
                ui.tooltip(route.reason()+"\n"+route.motionSummary());
                String air = text("editor.stageplay_hud.air_1esq");
                swatch(text("editor.stageplay_hud.walk_1lmg9"), com.openggf.stageplay.editor.StageplayRouteOverlay.GROUND);
                ui.beside(ui.width(air) + 12);
                swatch(air, com.openggf.stageplay.editor.StageplayRouteOverlay.AIR);
                ui.tooltip(text("editor.desktop.stageplay.route_marks"));
            }
            var controller = frame.workspace.controller();
            var actor = controller.document().actors().stream()
                    .filter(value -> value.id().equals(controller.selectedActorId())).findFirst().orElse(null);
            if (frame.workspace.cameraMode()) {
                var camera = frame.workspace.directorCamera();
                heading(text("editor.stageplay_hud.camera_x9ch8l"));
                place(camera.x(), camera.y());
                ui.paragraph(text("editor.stageplay_menu_presentation.zoom_1ntv7") + "   " + coordinate(camera.zoom()));
                if (ui.button(withKey(text("editor.menu.stageplay_hud.capture_key"), "K"), -1)) frame.invoke(Action.SET_CAMERA_KEY);
                ui.tooltip(text("editor.desktop.stageplay.capture_help"));
                if (ui.button(Action.CAMERA_KEY.label(), -1)) frame.invoke(Action.CAMERA_KEY);
                ui.tooltip(text("editor.desktop.stageplay.camera_key_help"));
                if (ui.button(withKey(text("editor.desktop.stageplay.record_camera"), "R"), -1)) frame.invoke(Action.RECORD_CAMERA);
                if (ui.button(Action.CAMERA_EFFECTS.label(), -1)) frame.invoke(Action.CAMERA_EFFECTS);
                ui.tooltip(text("editor.desktop.stageplay.shake_help"));
            } else if (actor == null) {
                ui.dimParagraph(text("editor.desktop.stageplay.select_actor"));
            } else {
                heading(actor.name());
                boolean physical = frame.workspace.selectedActorIsPuppet();
                ui.paragraph(physical ? text("editor.desktop.stageplay.live_mode") : text("editor.desktop.stageplay.posed_mode"));
                ui.tooltip(text("editor.desktop.stageplay.mode_help"));
                var world = frame.workspace.previewFrame().world();
                if (world != null) world.actors().stream().filter(a -> a.actorId().equals(actor.id())).findFirst().ifPresent(state -> {
                    frame.workspace.previewFrame().actors().stream().filter(a->a.actorId().equals(actor.id())).findFirst().ifPresent(pose->
                            place(pose.x(), pose.y()));
                    ui.notice(state.dead()||state.hurt()?EditorChromeTheme.WARNING:EditorChromeTheme.SAVED, condition(state));
                    ui.tooltip(liveActorStatus(state)+"\n"+frame.workspace.selectedActorStatus());
                });
                if (!physical) {
                    StageplayDocument.ActorKey key = actor.keys().getFirst();
                    for (var candidate : actor.keys()) if (candidate.frame() <= controller.frame()) key = candidate; else break;
                    ui.paragraph(text("editor.desktop.stageplay.key_frame", Map.of("frame", String.valueOf(key.frame()))));
                    ui.paragraph(poseLabel(key));
                    ui.tooltip(text("editor.desktop.stageplay.key_details", Map.of("facing", EditorLabels.value(key.facing().name()),
                            "visible", yesNo(key.visible()), "scale", coordinate(key.scale()), "easing", EditorLabels.value(key.interpolation().name()))));
                }
                ImGui.dummy(0,20);
                if (ui.button(withKey(Action.SET_KEY.label(), "K"), -1)) frame.invoke(Action.SET_KEY);
                ui.tooltip(text("editor.desktop.stageplay.actions_help"));
                for (Action action : List.of(Action.PLACE_ON_FLOOR, Action.ROUTE_HELPER, Action.EDIT_ACTOR))
                    if (ui.button(action.label(), -1)) frame.invoke(action);
                heading(text("editor.menu.group.edit"));
                if (ui.button(Action.DELETE_KEY.label(), -1)) frame.invoke(Action.DELETE_KEY);
                if (ui.button(Action.DELETE_ACTOR.label(), -1)) frame.invoke(Action.DELETE_ACTOR);
            }
            heading(text("menu.mods.ui.details"));
            if (ui.button(Action.DETAILS.label(), -1)) frame.invoke(Action.DETAILS);
            if (frame.workspace.recording()) ui.notice(EditorChromeTheme.WARNING, text("editor.desktop.stageplay.recording"));
        }
        ImGui.end();
    }

    private static String yesNo(boolean value) {
        return value ? text("editor.sprite_studio.value.yes") : text("editor.sprite_studio.value.no");
    }

    private static String condition(StageplayTimeline.LiveActor actor) {
        return actor.dead() ? text("editor.desktop.stageplay.dead") : actor.hurt() ? text("editor.value.hurt")
                : text("editor.level_editor_controller.ready_1axoqr");
    }

    private static String poseLabel(StageplayDocument.ActorKey key) {
        return key.pose() >= 0 ? text("editor.stageplay_hud.pose_190h8he", Map.of("value0", String.valueOf(key.pose())))
                : text("editor.stageplay_hud.animation_d9nkdb", Map.of("value0", String.valueOf(key.animation())));
    }

    private static String coordinate(double value) { return java.math.BigDecimal.valueOf(value).setScale(2,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString(); }

    private static String gameName(String game) {
        return switch (game) {
            case "s1" -> text("editor.editor_project_workspace.sonic_1_1t0f5st");
            case "s2" -> text("editor.editor_project_workspace.sonic_2_1t0f5su");
            case "s3k" -> text("editor.stageplay_menu_presentation.sonic_3_k_do22q8");
            default -> game;
        };
    }

    static String liveActorStatus(StageplayTimeline.LiveActor actor) {
        String rings = actor.rings() + (actor.ringDelta() == 0 ? "" : " (" + (actor.ringDelta() > 0 ? "+" : "") + actor.ringDelta() + ")");
        return text("editor.desktop.stageplay.shared_rings", Map.of("rings", rings)) + "\n" + condition(actor) + "\n"
                + text("editor.desktop.stageplay.ability", Map.of("ability", EditorLabels.value(actor.ability()),
                        "state", String.valueOf(actor.abilityState()), "ticks", String.valueOf(actor.abilityTimer())))
                + (actor.onObject() ? "\n" + text("editor.desktop.stageplay.riding", Map.of("object", String.valueOf(actor.ridingLayoutIndex()))) : "")
                + "\n" + text("editor.desktop.stageplay.target", Map.of("status", EditorLabels.value(actor.targetStatus())));
    }

    private static String commandDetail(StageplayDocument.PuppetCommand command) {
        boolean object = command.target().layoutIndex() >= 0;
        String destination = object
                ? text("editor.desktop.stageplay.placed_object", Map.of("object", String.valueOf(command.target().layoutIndex()),
                        "x", coordinate(command.target().offsetX()), "y", coordinate(command.target().offsetY())))
                : text("editor.stageplay_hud.goal_1bos3") + " " + coordinate(command.x()) + ", " + coordinate(command.y());
        String frames = String.valueOf(command.holdFrames());
        String detail = switch (command.kind()) {
            case MOVE_TO, FLY_TO, GLIDE_TO -> destination + " / " + Math.round(command.urgency() * 100) + "%";
            case HOVER, JUMP, CROUCH, LOOK_UP -> text("editor.stageplay_hud.hold_frames_8yzerm", Map.of("value0", frames));
            case STOP -> text("editor.stageplay_hud.native_braking_1p8qi4f");
            case WAIT -> EditorLabels.value(command.condition().name()) + (object ? " / " + destination : "");
            case RELEASE -> text("editor.desktop.stageplay.release");
            case SPINDASH, FACE_LEFT, FACE_RIGHT, ROLL -> "";
        };
        String timeout = command.timeoutFrames() > 0
                ? text("editor.desktop.stageplay.timeout", Map.of("frames", String.valueOf(command.timeoutFrames()))) : "";
        return detail + (detail.isEmpty() || timeout.isEmpty() ? "" : " / ") + timeout;
    }

    private void timeline(Frame frame) {
        if (ui.beginPanel(text("editor.desktop.stageplay.timeline"), TIMELINE)) {
            var controller = frame.workspace.controller();
            int[] playhead = {controller.frame()};
            if (ImGui.button("|<")) frame.seek(0);
            ImGui.sameLine();
            if (ImGui.button("<")) frame.seek(controller.frame() - 1);
            ImGui.sameLine();
            if (ImGui.button(">")) frame.seek(controller.frame() + 1);
            ImGui.sameLine();
            String length = text("editor.desktop.stageplay.length", Map.of("frames", String.valueOf(controller.document().durationFrames())));
            ImGui.setNextItemWidth(Math.max(120, ImGui.getContentRegionAvailX() - ui.width(length) - 20));
            if (ui.slider("##stageplayFrame", playhead, 0, controller.document().durationFrames() - 1,
                    value -> text("editor.desktop.stageplay.frame", Map.of("frame", value)))) frame.seek(playhead[0]);
            ui.beside(ui.width(length));
            ui.dim(length);
            List<CueRow> rows = cueRows(controller.document());
            int lastPage = Math.max(0, (rows.size() - 1) / ROW_PAGE_SIZE);
            cuePage = Math.clamp(cuePage, 0, lastPage);
            if (lastPage > 0) {
                if (ui.button(text("editor.desktop.stageplay.previous_keys"))) cuePage = Math.max(0, cuePage - 1);
                ImGui.sameLine();
                if (ui.button(text("editor.desktop.stageplay.next_keys"))) cuePage = Math.min(lastPage, cuePage + 1);
                ImGui.sameLine();
                ui.dim(text("editor.editor_hud.page_1h5f3") + " " + (cuePage + 1) + " / " + (lastPage + 1));
            }
            if (ImGui.beginChild("##stageplayKeys", 0, 0, false)) {
                for (int index = cuePage * ROW_PAGE_SIZE; index < Math.min(rows.size(), (cuePage + 1) * ROW_PAGE_SIZE); index++) {
                    CueRow row = rows.get(index);
                    String label = row.frame() + "   " + row.track() + (row.detail().isEmpty() ? "" : "   " + row.detail());
                    if (ui.selectable("stageplayCue" + index, label, controller.frame() == row.frame()
                            && (row.actorId().isEmpty() || controller.selectedActorId().equals(row.actorId())))) {
                        if (!row.actorId().isEmpty()) frame.select(row.actorId());
                        frame.seek(row.frame());
                    }
                }
            }
            ImGui.endChild();
        }
        ImGui.end();
    }

    List<CueRow> cueRows(StageplayDocument document) {
        if (rowDocument == document && rowRevision == UiMessages.revision()) return cachedRows;
        var rows = new ArrayList<CueRow>();
        for (var actor : document.actors()) for (var key : actor.keys()) {
            boolean physical = document.puppets().stream().anyMatch(p -> p.actorId().equals(actor.id()));
            rows.add(new CueRow(key.frame(), actor.name(), physical ? text("editor.stageplay_hud.placement_visibility_1kc0yzi")
                    : poseLabel(key), actor.id()));
        }
        for (var track : document.puppets()) for (var command : track.commands()) {
            var actor = document.actors().stream().filter(a -> a.id().equals(track.actorId())).findFirst().orElseThrow();
            rows.add(new CueRow(command.frame(), actor.name() + " / " + EditorLabels.value(command.kind().name()), commandDetail(command), actor.id()));
        }
        for (var key : document.camera()) rows.add(new CueRow(key.frame(), text("editor.stageplay_hud.camera_x9ch8l"), key.follow().actors().isEmpty()
                ? EditorLabels.value(key.interpolation().name())
                : text("editor.stageplay_menu_presentation.follow_yw5yvl") + " " + String.join(", ", key.follow().actors()), ""));
        for (var caption : document.captions()) rows.add(new CueRow(caption.startFrame(), text("editor.stageplay_hud.caption_10o2v2e"), caption.text().replace('\n', ' '), ""));
        for (var cue : document.dialogue()) rows.add(new CueRow(cue.startFrame(), text("editor.stageplay_hud.dialogue_1m96f18",
                Map.of("value0", StageplayDialogue.speakerName(document,cue))), cue.text().replace('\n',' '),cue.speakerActor()));
        for (var cue : document.audio()) rows.add(new CueRow(cue.frame(), text("editor.stageplay_hud.audio_11vgs6"), EditorLabels.value(cue.kind().name()), ""));
        for (var effect : document.cameraEffects()) rows.add(new CueRow(effect.startFrame(), text("editor.stageplay_hud.camera_shake_y55ffv"),
                text("editor.stageplay_hud.px_hz_b764t3", Map.of("value0", effect.amplitudeX() + " / " + effect.amplitudeY(),
                        "value1", String.valueOf(effect.frequency()))) + " / " + effect.endFrame(), ""));
        for (var change : document.sceneChanges()) rows.add(new CueRow(change.frame(), text("editor.stageplay_hud.scene_change_vbhj38"),
                EditorLabels.value(change.transition().name()) + " / " + gameName(change.set().gameId()) + " "
                        + text("editor.desktop.stageplay.level", Map.of("zone", String.valueOf(change.set().zone()), "act", String.valueOf(change.set().act()))), ""));
        rows.sort(Comparator.comparingInt(CueRow::frame));
        rowDocument = document;
        rowRevision = UiMessages.revision();
        cachedRows = List.copyOf(rows);
        return cachedRows;
    }

    private void canvasFrame(Frame frame) {
        var draw = ImGui.getBackgroundDrawList();
        float x = canvas.x(), y = canvas.y(), right = x + canvas.width(), bottom = y + canvas.height();
        float gx = frame.gameX, gy = frame.gameY, gr = gx + frame.gameWidth, gb = gy + frame.gameHeight;
        draw.addRectFilled(x, y, right, gy, EditorChromeTheme.CANVAS_BG);
        draw.addRectFilled(x, gb, right, bottom, EditorChromeTheme.CANVAS_BG);
        draw.addRectFilled(x, gy, gx, gb, EditorChromeTheme.CANVAS_BG);
        draw.addRectFilled(gr, gy, right, gb, EditorChromeTheme.CANVAS_BG);
        if (frame.workspace.routeOverlay() != null) {
            draw.pushClipRect(gx, gy, gr, gb, true);
            try { frame.workspace.paintRouteOverlay(this, gx, gy, frame.gameWidth, frame.gameHeight); }
            finally { draw.popClipRect(); }
        }
        if (frame.workspace.pickingPosition()) {
            var picker=frame.workspace.positionPicker();
            var view=frame.workspace.previewFrame().camera();
            double scaleX=frame.gameWidth/(double)frame.workspace.controller().document().width()*view.zoom();
            double scaleY=frame.gameHeight/(double)frame.workspace.controller().document().height()*view.zoom();
            float mx=ImGui.getMousePosX(),my=ImGui.getMousePosY();
            boolean hover=mx>=gx&&mx<gr&&my>=gy&&my<gb;
            if(hover){
                boolean dragging=ImGui.isMouseDragging(0)||ImGui.isMouseDragging(1)||ImGui.isMouseDragging(2);
                if(dragging){
                    pickerDragged=true;
                    double dx=-ImGui.getIO().getMouseDeltaX()/scaleX,dy=-ImGui.getIO().getMouseDeltaY()/scaleY;
                    frame.queue.accept(()->frame.workspace.panPicker(dx,dy));
                } else {
                    double px=view.x()+(mx-gx)/scaleX,py=view.y()+(my-gy)/scaleY;
                    frame.queue.accept(()->frame.workspace.pickPoint(Math.round(px),Math.round(py)));
                }
                float wheel=ImGui.getIO().getMouseWheel(),across=ImGui.getIO().getMouseWheelH();
                if(wheel!=0||across!=0)frame.queue.accept(()->frame.workspace.panPicker(across*48/view.zoom(),-wheel*48/view.zoom()));
                if(ImGui.isMouseReleased(0)&&!pickerDragged)frame.queue.accept(frame.workspace::confirmPositionPick);
            }
            if(!ImGui.isMouseDown(0)&&!ImGui.isMouseDown(1)&&!ImGui.isMouseDown(2))pickerDragged=false;
            draw.pushClipRect(gx,gy,gr,gb,true);
            try {frame.workspace.paintPositionPicker(new com.openggf.editor.stageplay.StageplayPositionPicker.Painter(){
                public void line(float x1,float y1,float x2,float y2,int rgb,float thickness){draw.addLine(x1,y1,x2,y2,color(rgb),thickness);}
                public void rect(float x,float y,float w,float h,int rgb){draw.addRectFilled(x,y,x+w,y+h,color(rgb));}
                public void text(String words,float x,float y,int rgb){ui.at(draw,x,y,frame.gameWidth,color(rgb),words);}
                public float textWidth(String words){return ui.width(words);}
            },gx,gy,frame.gameWidth,frame.gameHeight);}finally{draw.popClipRect();}
        }
        draw.addRect(gx - 1, gy - 1, gr + 1, gb + 1, EditorChromeTheme.GRID_LINE);
        ui.at(draw, gx, gb + 5, Math.max(frame.gameWidth, right - gx), EditorChromeTheme.TEXT_DIM, (frame.gameScale == 0 ? text("settings.value.FIT") : frame.gameScale + "x")
                + "   " + text("editor.desktop.stageplay.frame", Map.of("frame", String.valueOf(frame.workspace.controller().frame()))));
    }

    private void status(Frame frame, float x, float y, float width) {
        ImGui.setNextWindowPos(x, y);
        ImGui.setNextWindowSize(width, STATUS_HEIGHT);
        if (ImGui.begin("##stageplayStatus", FIXED_WINDOW)) {
            String path = frame.workspace.path() == null ? text("editor.stageplay_workspace.new_scene_1y5ft2k") : frame.workspace.path().getFileName().toString();
            var route = frame.workspace.routeOverlay();
            if (frame.workspace.pickingPosition()) ui.clipped(text("editor.desktop.stageplay.pick_help"), EditorChromeTheme.SELECTION);
            else {
                ui.dim(path + "   /");
                ImGui.sameLine();
                ui.notice(EditorChromeTheme.TEXT_DIM, route == null ? frame.workspace.statusSummary() : route.summary());
                ui.tooltip(frame.workspace.status());
            }
        }
        ImGui.end();
    }

    boolean isCommandPaletteOpen() { return commandPalette; }
    void closeCommandPalette() { commandPalette = false; filter.set(""); }
    void toggleCommandPalette() {
        commandPalette = !commandPalette;
        focusPalette = commandPalette;
        if (!commandPalette) filter.set("");
    }

    private void commands(Frame frame) {
        if (!commandPalette) return;
        var viewport = ImGui.getMainViewport();
        float width = Math.min(500, Math.max(160,viewport.getSizeX()-32));
        ImGui.setNextWindowPos(viewport.getPosX() + (viewport.getSizeX()-width)/2, viewport.getPosY() + 60);
        ImGui.setNextWindowSize(width, Math.max(120,Math.min(500, viewport.getSizeY() - 90)));
        if (ui.beginPanel(text("editor.stageplay_hud.commands_1q4v6i0"), "stageplayCommands", ImGuiWindowFlags.NoDocking | ImGuiWindowFlags.NoCollapse)) {
            if (focusPalette) { ImGui.setKeyboardFocusHere(); focusPalette = false; }
            boolean submitted = ui.search("##stageplayCommand", filter, text("editor.desktop.type_command"),
                    imgui.flag.ImGuiInputTextFlags.EnterReturnsTrue);
            String query = filter.get().strip().toLowerCase(UiMessages.locale());
            Action first = null;
            for (Action action : Action.values()) {
                if (!action.label().toLowerCase(UiMessages.locale()).contains(query)) continue;
                if (first == null) first = action;
                if (ui.selectable(action.name(), action.label(), false)) { frame.invoke(action); closeCommandPalette(); break; }
            }
            if (submitted && first != null && commandPalette) { frame.invoke(first); closeCommandPalette(); }
            if (ui.button(text("editor.editor_hud.close_12tjh4") + "  F1 / Esc")) closeCommandPalette();
        }
        ImGui.end();
    }
}
