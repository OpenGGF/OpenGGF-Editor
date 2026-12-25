package com.openggf.editor.desktop;

import com.openggf.editor.hud.SpriteStudioCommands.Command;
import com.openggf.editor.hud.SpriteStudioPictures.Icon;
import com.openggf.editor.hud.SpriteStudioPictures.Strip;
import com.openggf.editor.sprite.SpriteStudioAnimations;
import com.openggf.editor.sprite.SpriteStudioSession;
import com.openggf.editor.sprite.SpriteStudioText;
import com.openggf.level.objects.creation.CreationDefinition;
import com.openggf.level.objects.creation.CreationDefinition.Loop;
import com.openggf.level.objects.creation.CreationDefinition.Role;
import imgui.ImDrawList;
import imgui.ImGui;
import imgui.flag.ImGuiButtonFlags;
import imgui.flag.ImGuiMouseCursor;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;

import java.util.Map;

import static com.openggf.i18n.UiMessages.text;

/**
 * The timeline: what the sprite is doing on the left, the steps of that animation in playing order,
 * and every frame the sprite has. Steps and frames are dragged into order, and a frame dragged onto
 * the steps joins the animation there.
 */
final class SpriteStudioTimeline {
    private static final float PAD = 6, GAP = 6, TIME = 20;

    /** One strip of cards: where it lies and where its cards start, for dropping something on it. */
    private static final class Lane {
        float x, y, width, height, first, pitch = 1, card;
        int count;

        boolean holds(float px, float py) { return px >= x && px < x + width && py >= y && py < y + height; }
        /** The gap between cards nearest to the pointer, counted from the front. */
        int gap(float px) { return Math.clamp(Math.round((px - first + GAP / 2) / pitch), 0, count); }
    }

    private final StudioKit kit;
    private final SpriteStudioShell shell;
    private final Lane steps = new Lane(), frames = new Lane();
    private Ui ui;
    private SpriteStudioSession session;
    private CreationDefinition creation;
    private int step;
    private int seen = -1;
    /** The lane something is being dragged from, or null. */
    private Lane dragged;
    private int from;
    /** The time a step had when its time was taken hold of, and what it has been dragged to. */
    private int timeAtFirst, timeNow;

    SpriteStudioTimeline(StudioKit kit, SpriteStudioShell shell) {
        this.kit = kit;
        this.shell = shell;
    }

    /** Back to the first step, for another animation. */
    void first() { step = 0; }

    /** Lets go of what is being dragged, for the frames of another sprite are not the ones it came from. */
    void release() { dragged = null; }

    void draw() {
        ui = kit.ui();
        var open = shell.session();
        if (open != session || creation == null || !open.creation().id().equals(creation.id())) release();
        session = open;
        creation = session.creation();
        if (shell.look() != null) { poses(); return; }
        var animation = session.animation();
        boolean own = session.hasAnimation(session.role());
        step = Math.clamp(step, 0, animation.steps().size() - 1);
        var roles = SpriteStudioAnimations.roles(creation.behaviour());
        // Another behaviour may do fewer things; the resting animation is always there.
        if (!roles.contains(session.role())) kit.queue.accept(() -> shell.role(Role.IDLE));
        float room = ImGui.getContentRegionAvailY(), side = 150;
        for (Role role : roles) side = Math.max(side, ui.width(SpriteStudioText.role(role)) + 34);
        side = Math.min(side, 230);
        float lower = Math.clamp((room - 40) * .44f, 62, 130), upper = room - lower - 7;
        ImGui.beginGroup();
        roles(roles, side, upper);
        frameButtons(side, lower);
        ImGui.endGroup();
        ImGui.sameLine(0, 10);
        ImGui.beginGroup();
        header(animation, own);
        steps(animation, own, upper - 32 - 7);
        frames(lower);
        ImGui.endGroup();
        drag(own);
    }

    // ---------------------------------------------------------------- the poses of a look

    /** The game says when each pose shows, so there is nothing to put in order: one large lane to choose from. */
    private void poses() {
        Command play = shell.commands().find("frame.play");
        boolean several = creation.frames().size() > 1;
        if (several) {
            kit.command(play, shell.playing() ? Icon.PAUSE : Icon.PLAY, 32);
            for (String id : new String[] {"frame.onion", "frame.previous", "frame.next"}) { ImGui.sameLine(0, 4); kit.command(shell.commands().find(id), null, 32); }
            ImGui.sameLine(0, 12);
        }
        float top = ImGui.getCursorPosY();
        ImGui.setCursorPosY(top + 8);
        ui.clipped(text("editor.sprite_studio.frame_number", Map.of("number", String.valueOf(session.frame() + 1))) + " / " + creation.frames().size(), EditorChromeTheme.TEXT_DIM);
        ImGui.setCursorPosY(top + 32 + ImGui.getStyle().getItemSpacingY());
        frames(ImGui.getContentRegionAvailY());
    }

    // ---------------------------------------------------------------- what the sprite is doing

    private void roles(java.util.List<Role> roles, float width, float height) {
        ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, 0, 1);
        if (ImGui.beginChild("##roles", width, height, false)) for (Role role : roles) {
            boolean open = role == session.role(), own = session.hasAnimation(role);
            float w = ImGui.getContentRegionAvailX(), h = 23;
            if (ImGui.invisibleButton("##" + role, w, h)) kit.queue.accept(() -> shell.role(role));
            kit.mark("role-" + role);
            float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
            var list = ImGui.getWindowDrawList();
            if (open || ImGui.isItemHovered()) list.addRectFilled(x, y, x + w, y + h, open ? StudioKit.ON : StudioKit.HOT, 4);
            boolean mirrored = ui.mirrored();
            // A filled dot has an animation of its own; the others show the resting one.
            float dot = mirrored ? x + w - 12 : x + 12;
            if (own) list.addCircleFilled(dot, y + h / 2, 3.5f, EditorChromeTheme.SAVED);
            else list.addCircle(dot, y + h / 2, 3.5f, EditorChromeTheme.TEXT_DIM);
            String label = ui.text().fit(SpriteStudioText.role(role), w - 30, DesktopText.Size.BODY);
            ui.at(list, mirrored ? x + w - 24 - ui.width(label) : x + 24, y + 3, w, own || open ? StudioKit.TEXT : EditorChromeTheme.TEXT_DIM, label);
        }
        ImGui.endChild();
        ImGui.popStyleVar();
    }

    private void frameButtons(float width, float height) {
        ImGui.pushStyleColor(imgui.flag.ImGuiCol.ChildBg, 0);
        if (ImGui.beginChild("##frameButtons", width, height, false)) {
            ui.heading(text("editor.sprite_studio.group.frames"), EditorChromeTheme.TEXT_DIM);
            for (String id : new String[] {"frame.add", "frame.duplicate", "frame.delete"}) {
                kit.command(shell.commands().find(id), null, 32);
                ImGui.sameLine(0, 4);
            }
        }
        ImGui.endChild();
        ImGui.popStyleColor();
    }

    // ---------------------------------------------------------------- playing

    private void header(CreationDefinition.Animation animation, boolean own) {
        Command play = shell.commands().find("frame.play");
        kit.command(play, shell.playing() ? Icon.PAUSE : Icon.PLAY, 32);
        ImGui.sameLine(0, 4);
        kit.command(shell.commands().find("frame.onion"), null, 32);
        ImGui.sameLine(0, 12);
        float top = ImGui.getCursorPosY();
        if (!own) {
            String add = text("editor.sprite_studio.animation_add");
            float width = kit.wideWidth(Icon.ADD, add);
            if (kit.wide("own", Icon.ADD, add, width, false)) kit.queue.accept(session::addAnimation);
            ImGui.sameLine(0, 12);
            ImGui.setCursorPosY(top + 8);
            ui.clipped(text("editor.sprite_studio.hint.no_animation"), EditorChromeTheme.TEXT_DIM);
            ImGui.setCursorPosY(top + 32 + ImGui.getStyle().getItemSpacingY());
            return;
        }
        float widest = 0;
        for (Loop loop : Loop.values()) widest = Math.max(widest, ui.width(SpriteStudioText.loop(loop)));
        ImGui.setCursorPosY(top + 3);
        ImGui.setNextItemWidth(Math.min(widest + 46, ImGui.getContentRegionAvailX()));
        if (ui.beginCombo("##loop", SpriteStudioText.loop(animation.loop()))) {
            for (Loop loop : Loop.values()) if (ui.selectable(SpriteStudioText.loop(loop), loop == animation.loop())) kit.queue.accept(() -> session.loop(loop));
            ImGui.endCombo();
        }
        button("even", Icon.ANIMATE, text("editor.sprite_studio.step_even"), top, () -> session.speed(session.animation().steps().get(Math.min(step, session.animation().steps().size() - 1)).duration()));
        if (session.role() != Role.IDLE) button("resting", Icon.DELETE, text("editor.sprite_studio.animation_remove"), top, session::removeAnimation);
        ImGui.setCursorPosY(top + 32 + ImGui.getStyle().getItemSpacingY());
    }

    /** A button with words while there is room for them, and its icon alone otherwise. */
    private void button(String id, Icon icon, String label, float top, Runnable run) {
        ImGui.sameLine(0, 8);
        ImGui.setCursorPosY(top);
        float width = kit.wideWidth(icon, label);
        boolean pressed = width <= ImGui.getContentRegionAvailX() ? kit.wide(id, icon, label, width, false) : kit.button(id, icon, 32, false, true, label);
        if (pressed) kit.queue.accept(run);
    }

    // ---------------------------------------------------------------- the two lanes

    private boolean begin(String id, Lane lane, float height, float card, int count) {
        boolean open = ImGui.beginChild(id, 0, height, false, ImGuiWindowFlags.HorizontalScrollbar | ImGuiWindowFlags.NoScrollWithMouse);
        lane.x = ImGui.getWindowPosX();
        lane.y = ImGui.getWindowPosY();
        lane.width = ImGui.getWindowWidth();
        lane.height = height;
        lane.card = card;
        lane.pitch = card + GAP;
        lane.count = count;
        lane.first = ImGui.getCursorScreenPosX() + PAD;
        var io = ImGui.getIO();
        if (lane.holds(io.getMousePosX(), io.getMousePosY())) {
            // The wheel runs along the strip, and so does holding a card at its edge.
            if (ImGui.isWindowHovered()) ImGui.setScrollX(ImGui.getScrollX() - (io.getMouseWheel() + io.getMouseWheelH()) * lane.pitch);
            if (dragged != null) {
                float at = io.getMousePosX() - lane.x;
                if (at < 24) ImGui.setScrollX(ImGui.getScrollX() - 8);
                else if (at > lane.width - 24) ImGui.setScrollX(ImGui.getScrollX() + 8);
            }
        }
        return open;
    }

    private void end(Lane lane, float height) {
        // The room behind the last card, so the strip scrolls to a full margin.
        ImGui.setCursorScreenPos(lane.first + lane.count * lane.pitch - GAP, lane.y + PAD);
        ImGui.dummy(PAD, height);
        ImGui.endChild();
    }

    /** What is left of a lane's height for its cards once a scroll bar is needed. */
    private float cards(float height, float card, int count) {
        boolean scrolls = count * (card + GAP) + PAD > ImGui.getContentRegionAvailX();
        return height - 2 * PAD - (scrolls ? ImGui.getStyle().getScrollbarSize() - 2 : 0);
    }

    private void steps(CreationDefinition.Animation animation, boolean own, float height) {
        int count = animation.steps().size();
        float card = 58;
        for (var item : animation.steps()) card = Math.max(card, ui.width(SpriteStudioText.seconds(item.duration())) + 14);
        float h = cards(height, card, count);
        if (begin("##steps", steps, height, card, count)) {
            var list = ImGui.getWindowDrawList();
            Strip strip = shell.strip(creation);
            int now = shell.playing() ? SpriteStudioAnimations.stepAt(animation, shell.playTick, true) : -1;
            for (int i = 0; i < count; i++) {
                int index = i;
                var item = animation.steps().get(i);
                float x = steps.first + i * steps.pitch, y = steps.y + PAD;
                boolean open = own && i == step;
                ImGui.beginDisabled(!own);
                if (card(steps, "step" + i, i, x, y, card, h - TIME, open)) { step = index; kit.queue.accept(() -> shell.showFrame(item.frame())); }
                if (own && ImGui.isItemClicked(1)) { step = index; ImGui.openPopup("##step"); }
                if (dragged == null) ui.tooltip(text("editor.sprite_studio.step_number", Map.of("number", String.valueOf(i + 1)))
                        + (count > 1 && own ? "\n" + text("editor.desktop.sprites.drag_order") : ""));
                kit.thumbnail(list, strip, item.frame(), x + 3, y + 4, card - 6, h - TIME - 6, 3, dragged == steps && from == i ? .3f : 1);
                if (i == now) list.addRectFilled(x + 4, y, x + card - 4, y + 3, StudioKit.GOLD, 1);
                time(list, index, item.duration(), x, y + h - TIME, card, open);
                ImGui.endDisabled();
            }
            if (ImGui.beginPopup("##step")) {
                ui.popup();
                if (ui.menuItem("", text("editor.sprite_studio.step_earlier"), "", false, step > 0)) shift(-1);
                if (ui.menuItem("", text("editor.sprite_studio.step_later"), "", false, step < count - 1)) shift(1);
                int chosen = step;
                if (ui.menuItem("", text("editor.sprite_studio.step_remove"), "", false, true)) kit.queue.accept(() -> session.removeStep(chosen));
                ImGui.endPopup();
            }
        }
        end(steps, h);
    }

    private void shift(int by) {
        int at = step;
        step += by;
        kit.queue.accept(() -> session.moveStep(at, at + by));
    }

    /** The plate a frame lies on; true when it was clicked and not dragged. */
    private boolean card(Lane lane, String id, int index, float x, float y, float w, float h, boolean open) {
        ImGui.setCursorScreenPos(x, y);
        boolean pressed = ImGui.invisibleButton("##" + id, w, h, ImGuiButtonFlags.MouseButtonLeft | ImGuiButtonFlags.MouseButtonRight);
        kit.mark(id);
        StudioKit.plate(ImGui.getWindowDrawList(), x, y, w, h, open, ImGui.isItemHovered());
        if (shell.look() == null && ImGui.isItemActive() && dragged == null && ImGui.isMouseDragging(0, 5)) { dragged = lane; from = index; }
        return pressed && dragged == null && ImGui.isMouseReleased(0);
    }

    /** How long a step shows, under its picture: drag it sideways to change it. */
    private void time(ImDrawList list, int index, int duration, float x, float y, float w, boolean open) {
        ImGui.setCursorScreenPos(x, y);
        ImGui.invisibleButton("##time" + index, w, TIME);
        kit.mark("time" + index);
        if (ImGui.isItemActivated()) { step = index; timeAtFirst = timeNow = duration; kit.queue.accept(session::beginChange); }
        boolean held = ImGui.isItemActive();
        if (held) {
            int notches = (int) (ImGui.getMouseDragDeltaX(0, 0) / 6), next = timeAtFirst;
            for (int i = 0; i < Math.min(120, Math.abs(notches)); i++) next = SpriteStudioAnimations.notch(next, Integer.signum(notches));
            if (next != timeNow) { int chosen = timeNow = next; kit.queue.accept(() -> session.duration(index, chosen)); }
        }
        if (ImGui.isItemDeactivated()) kit.queue.accept(session::endChange);
        boolean hot = held || ImGui.isItemHovered();
        if (hot) {
            ImGui.setMouseCursor(ImGuiMouseCursor.ResizeEW);
            list.addRectFilled(x, y + 1, x + w, y + TIME, Ui.faded(StudioKit.HOT), 4);
        }
        ui.centred(list, x + w / 2, y + 3, w, Ui.faded(open || hot ? StudioKit.GOLD : EditorChromeTheme.TEXT_DIM), SpriteStudioText.seconds(held ? timeNow : duration));
        if (!held) ui.tooltip(text("editor.desktop.sprites.time_hint"));
    }

    private void frames(float height) {
        var look = shell.look();
        int count = creation.frames().size();
        float wide = Math.clamp((height - 2 * PAD) * creation.width() / creation.height() + 6, 48, look == null ? 110 : 180), h = cards(height, wide, count);
        if (begin("##frames", frames, height, wide, count)) {
            var list = ImGui.getWindowDrawList();
            Strip strip = shell.strip(creation);
            int now = shell.playing() && count > 1 ? shell.playingFrame() : -1;
            for (int i = 0; i < count; i++) {
                int frame = i;
                float x = frames.first + i * frames.pitch, y = frames.y + PAD;
                boolean open = i == session.frame();
                if (card(frames, "frame" + i, i, x, y, wide, h, open)) kit.queue.accept(() -> shell.showFrame(frame));
                if (look == null && ImGui.isItemClicked(1)) {
                    kit.queue.accept(() -> shell.showFrame(frame));
                    ImGui.openPopup("##frame");
                }
                String number = String.valueOf(i + 1);
                if (dragged == null) ui.tooltip(text("editor.sprite_studio.frame_number", Map.of("number", number))
                        + (look == null ? "\n" + text("editor.desktop.sprites.drag_in") : ""));
                if (open && !shell.original()) kit.live(list, creation, x + 3, y + 3, wide - 6, h - 6, 3);
                else kit.thumbnail(list, strip, i, x + 3, y + 3, wide - 6, h - 6, 3, dragged == frames && from == i ? .3f : 1);
                float w = ui.width(number) + 8;
                list.addRectFilled(x + 2, y + h - 19, x + 2 + w, y + h - 2, EditorChromeTheme.rgba(0x12141A, .8f), 3);
                ui.at(list, x + 6, y + h - 18, w, open ? StudioKit.TEXT : EditorChromeTheme.TEXT_DIM, number);
                if (look != null && look.changed(creation, i)) StudioKit.corner(list, x + wide - 1, y + 1);
                if (i == now) list.addRectFilled(x + 4, y, x + wide - 4, y + 3, StudioKit.GOLD, 1);
                if (open && seen != i) { ImGui.setScrollFromPosX(x + wide / 2 - frames.x, .5f); seen = i; }
            }
            if (ImGui.beginPopup("##frame")) {
                ui.popup();
                if (ui.menuItem("", text("editor.sprite_studio.step_add"), "", false, session.hasAnimation(session.role()))) kit.queue.accept(session::addStep);
                ImGui.separator();
                for (String id : new String[] {"frame.add", "frame.duplicate", "frame.earlier", "frame.later", "frame.delete"}) {
                    Command command = shell.commands().find(id);
                    if (ui.menuItem("", command.label(), command.key(), false, command.enabled().getAsBoolean())) kit.queue.accept(command.run());
                }
                ImGui.endPopup();
            }
        }
        end(frames, h);
    }

    // ---------------------------------------------------------------- dragging

    private void drag(boolean own) {
        if (dragged == null) return;
        var io = ImGui.getIO();
        float x = io.getMousePosX(), y = io.getMousePosY();
        Lane target = dragged == steps ? steps : own && steps.holds(x, y) ? steps : frames;
        int gap = target.gap(x);
        boolean joins = dragged == frames && target == steps;
        var list = ImGui.getForegroundDrawList();
        float line = Math.clamp(target.first + gap * target.pitch - GAP / 2, target.x + 2, target.x + target.width - 2);
        list.addRectFilled(line - 1.5f, target.y + 3, line + 1.5f, target.y + target.height - 3, StudioKit.GOLD, 2);
        int frame = dragged == steps ? session.animation().steps().get(Math.min(from, session.animation().steps().size() - 1)).frame() : from;
        list.addRectFilled(x - 26, y - 26, x + 26, y + 26, EditorChromeTheme.rgba(0x232731, .85f), 5);
        list.addRect(x - 26, y - 26, x + 26, y + 26, EditorChromeTheme.ACCENT, 5);
        kit.thumbnail(list, shell.strip(creation), Math.min(frame, creation.frames().size() - 1), x - 23, y - 23, 46, 46, 3, 1);
        if (ImGui.isMouseDown(0)) return;
        int at = from, to = gap > at ? gap - 1 : gap;
        boolean fromSteps = dragged == steps;
        dragged = null;
        if (joins) {
            step = gap;
            kit.queue.accept(() -> join(at, gap));
        } else if (to != at) {
            if (fromSteps) { step = to; kit.queue.accept(() -> session.moveStep(at, to)); }
            else kit.queue.accept(() -> session.moveFrame(at, to));
        }
    }

    /** Puts a frame into the animation between two steps, as one thing to undo. */
    private void join(int frame, int gap) {
        session.beginChange();
        session.frame(frame);
        if (session.addStep()) session.moveStep(session.animation().steps().size() - 1, gap);
        session.endChange();
    }
}
