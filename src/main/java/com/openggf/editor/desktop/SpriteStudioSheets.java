package com.openggf.editor.desktop;

import com.openggf.editor.hud.SpriteStudioCommands;
import com.openggf.editor.hud.SpriteStudioCommands.Command;
import com.openggf.editor.hud.SpriteStudioCommands.Group;
import com.openggf.editor.hud.SpriteStudioCommands.Tab;
import com.openggf.editor.hud.SpriteStudioPictures.Icon;
import com.openggf.editor.sprite.SpriteStudioAnimations;
import com.openggf.editor.sprite.SpriteStudioBehaviours;
import com.openggf.editor.sprite.SpriteStudioBehaviours.Choice;
import com.openggf.editor.sprite.SpriteStudioSession;
import com.openggf.editor.sprite.SpriteStudioSession.Tool;
import com.openggf.editor.sprite.SpriteStudioStarters;
import com.openggf.editor.sprite.SpriteStudioStarters.Kind;
import com.openggf.editor.sprite.SpriteStudioText;
import com.openggf.level.objects.creation.CreationBehaviour;
import com.openggf.level.objects.creation.CreationDefinition;
import com.openggf.level.objects.creation.CreationDefinition.Role;
import imgui.ImGui;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiHoveredFlags;
import imgui.flag.ImGuiInputTextFlags;
import imgui.flag.ImGuiKey;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImString;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import static com.openggf.i18n.UiMessages.text;

/** The studio's other pages and sheets: starting a sprite, behaviours, canvas size, names and the cheat sheet. */
final class SpriteStudioSheets {
    private enum Sheet { NONE, SIZE, HELP, NAME }

    private static final String POPUP = "##spriteSheet";
    private final StudioKit kit;
    private final SpriteStudioShell shell;
    private Ui ui;

    private Kind kind = Kind.ENEMY;
    private int newWidth = Kind.ENEMY.width, newHeight = Kind.ENEMY.height;
    private Sheet sheet = Sheet.NONE;
    /** A sheet that has just opened takes the keyboard once. */
    private boolean opening;
    private int sizeWidth, sizeHeight, anchorX, anchorY = 1;
    private String question = "";
    private final ImString answer = new ImString(CreationDefinition.MAX_NAME * 4);
    private boolean unanswered;
    private Consumer<String> accept = name -> { };
    private final ImString message = new ImString(CreationBehaviour.MAX_MESSAGE * 4);
    private boolean writing;

    SpriteStudioSheets(StudioKit kit, SpriteStudioShell shell) {
        this.kit = kit;
        this.shell = shell;
    }

    boolean open() { return sheet != Sheet.NONE; }
    /** Whether every key belongs to the text being typed. */
    boolean typing() { return sheet == Sheet.NAME; }
    void close() { sheet = Sheet.NONE; }

    // ---------------------------------------------------------------- pages over the whole window

    private boolean page(String id, float x, float y, float width, float height) {
        ui = kit.ui();
        ImGui.setNextWindowPos(x, y);
        ImGui.setNextWindowSize(width, Math.max(1, height));
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 16, 14);
        ImGui.pushStyleColor(ImGuiCol.WindowBg, EditorChromeTheme.CANVAS_BG);
        boolean open = ImGui.begin(id, SpriteStudioShell.FIXED_WINDOW);
        ImGui.popStyleColor();
        ImGui.popStyleVar();
        return open;
    }

    /** Without a project there is nowhere to keep a sprite, so the page offers to make one. */
    void offer(float x, float y, float width, float height) {
        if (page("##spriteOffer", x, y, width, height)) {
            float w = Math.min(520, width - 40), left = x + (width - w) / 2, stage = Math.clamp(height - 200, 80, 190);
            float top = y + Math.max(14, (height - stage - 130) / 3);
            var figure = SpriteStudioStarters.library().find("robot");
            kit.act(left, top, w, stage, figure, kit.starter(figure), Choice.TALKER, false);
            var list = ImGui.getWindowDrawList();
            list.addRect(left, top, left + w, top + stage, EditorChromeTheme.GRID_LINE);
            top += stage + 20;
            top += ui.centredLines(list, x + width / 2, top, w, StudioKit.TEXT, text("editor.sprite_studio.needs_project")) + 14;
            String make = text("editor.sprite_studio.make_project");
            float button = Math.min(w, kit.wideWidth(Icon.ADD, make) + 24);
            ImGui.setCursorScreenPos(x + (width - button) / 2, top);
            if (kit.wide("project", Icon.ADD, make, button, true)) kit.queue.accept(shell.workspace()::makeProject);
        }
        ImGui.end();
    }

    /** Where a new sprite starts: something ready-made to change, or an empty canvas for one kind of thing. */
    void fresh(float x, float y, float width, float height) {
        if (page("##spriteStart", x, y, width, height)) {
            float side = Math.clamp(width * .3f, 260, 340), room = ImGui.getContentRegionAvailY();
            ImGui.pushStyleColor(ImGuiCol.ChildBg, 0);
            if (ImGui.beginChild("##starters", ImGui.getContentRegionAvailX() - side - 18, room, false)) starters();
            ImGui.endChild();
            ImGui.sameLine(0, 18);
            if (ImGui.beginChild("##blank", side, room, false)) blank();
            ImGui.endChild();
            ImGui.popStyleColor();
        }
        ImGui.end();
    }

    private void starters() {
        ui.dimParagraph(text("editor.sprite_studio.new_ready"));
        ImGui.dummy(0, 2);
        List<CreationDefinition> all = SpriteStudioStarters.library().creations();
        float room = ImGui.getContentRegionAvailX(), gap = 10;
        int columns = Math.clamp((int) ((room + gap) / 168), 1, 5), down = (all.size() + columns - 1) / columns;
        float w = (float) Math.floor((room - (columns - 1) * gap) / columns);
        float h = Math.clamp((float) Math.floor((ImGui.getContentRegionAvailY() - (down - 1) * gap) / down), 116, 190);
        ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, gap, gap);
        for (int i = 0; i < all.size(); i++) {
            var starter = all.get(i);
            if (i % columns != 0) ImGui.sameLine();
            if (ImGui.invisibleButton("##" + starter.id(), w, h)) kit.queue.accept(() ->
                    shell.started(SpriteStudioStarters.create(shell.session(), starter), text("editor.sprite_studio.toast.started")));
            kit.mark("starter-" + starter.id());
            if (!ImGui.isItemVisible()) continue;
            boolean hot = ImGui.isItemHovered();
            float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
            StudioKit.plate(ImGui.getWindowDrawList(), x, y, w, h, hot, hot);
            // The one under the pointer shows what it would do in a level.
            if (hot) kit.act(x + 3, y + 3, w - 6, h - 31, starter, kit.starter(starter), SpriteStudioBehaviours.of(starter.behaviour()), false);
            else kit.show(x + 3, y + 3, w - 6, h - 31, starter, kit.starter(starter), SpriteStudioAnimations.frameAt(starter.animation(Role.IDLE), kit.tick), false);
            ui.centred(ImGui.getWindowDrawList(), x + w / 2, y + h - 22, w - 8, StudioKit.TEXT, SpriteStudioStarters.name(starter.id()));
        }
        ImGui.popStyleVar();
    }

    private void blank() {
        ui.dimParagraph(text("editor.sprite_studio.new_blank"));
        ImGui.dummy(0, 2);
        float room = ImGui.getContentRegionAvailX(), gap = 6, w = (float) Math.floor((room - gap) / 2), h = 46;
        for (Kind each : Kind.values()) h = Math.max(h, ui.wrap(SpriteStudioStarters.name(each), w - 62).size() * ui.linePitch() + 14);
        ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, gap, gap);
        for (Kind each : Kind.values()) {
            if (each.ordinal() % 2 != 0) ImGui.sameLine();
            if (ImGui.invisibleButton("##" + each, w, h)) { kind = each; newWidth = each.width; newHeight = each.height; }
            kit.mark("kind-" + each);
            float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
            var list = ImGui.getWindowDrawList();
            boolean mirrored = ui.mirrored();
            StudioKit.plate(list, x, y, w, h, each == kind, ImGui.isItemHovered());
            kit.thumbnail(list, kit.starter(SpriteStudioStarters.figure(each)), 0, mirrored ? x + w - 48 : x + 6, y + 5, 42, h - 10, 2, 1);
            var name = SpriteStudioStarters.name(each);
            float words = ui.wrap(name, w - 62).size() * ui.linePitch();
            ui.lines(list, mirrored ? x + 8 : x + 54, y + (h - words + 4) / 2, w - 62, StudioKit.TEXT, name);
        }
        size("new", newWidth, newHeight, value -> newWidth = value, value -> newHeight = value);
        ImGui.dummy(0, 2);
        if (kit.wide("start", Icon.PENCIL, text("editor.sprite_studio.start_drawing"), -1, true)) kit.queue.accept(() -> {
            var made = SpriteStudioStarters.create(shell.session(), kind, newWidth, newHeight);
            if (made != null) shell.session().tool(Tool.PENCIL);
            shell.started(made, "");
        });
        var pictures = shell.workspace().pictureCommands();
        if (!pictures.isEmpty() && kit.wide("picture", Icon.PICTURE, pictures.getFirst().label(), -1, false)) kit.queue.accept(pictures.getFirst().run());
        ImGui.popStyleVar();
    }

    private void size(String id, int width, int height, IntConsumer setWidth, IntConsumer setHeight) {
        kit.stepper("width-" + id, text("editor.sprite_studio.width"), pixels(width), width / (float) CreationDefinition.MAX_SIZE, by -> setWidth.accept(eighths(width, by)));
        kit.stepper("height-" + id, text("editor.sprite_studio.height"), pixels(height), height / (float) CreationDefinition.MAX_SIZE, by -> setHeight.accept(eighths(height, by)));
    }

    private static String pixels(int count) { return text("editor.sprite_studio.value.px", Map.of("count", String.valueOf(count))); }
    private static int eighths(int value, int by) { return Math.clamp(value + 8L * by, CreationDefinition.MIN_SIZE, CreationDefinition.MAX_SIZE); }

    // ---------------------------------------------------------------- behaviour

    /** One card for everything a sprite can do, each acted out by a little figure. */
    void behaviours() {
        ui = kit.ui();
        ImGui.setCursorPos(12, 12);
        ImGui.pushStyleColor(ImGuiCol.ChildBg, 0);
        if (ImGui.beginChild("##cards", ImGui.getContentRegionAvailX() - 8, ImGui.getContentRegionAvailY() - 8, false)) {
            var session = shell.session();
            Choice now = SpriteStudioBehaviours.of(session.creation().behaviour());
            Choice[] choices = Choice.values();
            float room = ImGui.getContentRegionAvailX(), gap = 10;
            int columns = Math.clamp((int) ((room + gap) / 190), 2, 4), down = (choices.length + columns - 1) / columns, lines = 1;
            float w = (float) Math.floor((room - (columns - 1) * gap) / columns);
            for (Choice choice : choices) lines = Math.max(lines, ui.wrap(SpriteStudioText.behaviour(choice), w - 12).size());
            float words = lines * ui.linePitch() + 10;
            float h = Math.clamp((float) Math.floor((ImGui.getContentRegionAvailY() - (down - 1) * gap) / down), words + 70, words + 200);
            ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, gap, gap);
            for (Choice choice : choices) {
                if (choice.ordinal() % columns != 0) ImGui.sameLine();
                if (ImGui.invisibleButton("##" + choice, w, h))
                    kit.queue.accept(() -> session.behaviour(SpriteStudioBehaviours.choose(session.creation().behaviour(), choice)));
                kit.mark("choice-" + choice);
                if (!ImGui.isItemVisible()) continue;
                boolean hot = ImGui.isItemHovered(), chosen = choice == now;
                float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
                StudioKit.plate(ImGui.getWindowDrawList(), x, y, w, h, chosen, hot);
                var figure = SpriteStudioStarters.figure(choice);
                kit.act(x + 3, y + 3, w - 6, h - words - 3, figure, kit.starter(figure), choice, !hot && !chosen);
                String label = SpriteStudioText.behaviour(choice);
                float height = ui.wrap(label, w - 12).size() * ui.linePitch() - 4;
                ui.centredLines(ImGui.getWindowDrawList(), x + w / 2, y + h - (words + height) / 2, w - 12,
                        hot || chosen ? StudioKit.TEXT : EditorChromeTheme.TEXT_DIM, label);
            }
            ImGui.popStyleVar();
        }
        ImGui.endChild();
        ImGui.popStyleColor();
    }

    /** The open sprite acting its behaviour, with everything that can be set about it. */
    void settings() {
        ui = kit.ui();
        var session = shell.session();
        var creation = session.creation();
        CreationBehaviour behaviour = creation.behaviour();
        float width = ImGui.getContentRegionAvailX(), height = Math.clamp(ImGui.getWindowHeight() * .32f, 110, 200);
        float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
        kit.act(x, y, width, height, creation, shell.strip(creation), SpriteStudioBehaviours.of(behaviour), false);
        ImGui.getWindowDrawList().addRect(x, y, x + width, y + height, EditorChromeTheme.GRID_LINE);
        ImGui.dummy(width, height);
        ui.title(SpriteStudioText.behaviour(SpriteStudioBehaviours.of(behaviour)));
        ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, 6, 6);
        var first = SpriteStudioBehaviours.settings(creation, session.shown(), false);
        settings(first, behaviour, 0);
        var more = SpriteStudioBehaviours.settings(creation, session.shown(), true);
        // The long list repeats the short one; two settings may share a name.
        var shown = new ArrayList<>(first.stream().map(SpriteStudioBehaviours.Setting::label).toList());
        more.removeIf(setting -> shown.remove(setting.label()));
        if (!more.isEmpty()) {
            boolean open = ui.collapsing(text("editor.project.more_settings"), false);
            kit.mark("more-settings");
            if (open) settings(more, behaviour, first.size());
        }
        if (!(behaviour instanceof CreationBehaviour.Scenery)
                && kit.wide("hitbox", Icon.HITBOX, text("editor.sprite_studio.edit_hitbox"), -1, false)) kit.queue.accept(() -> {
            shell.tab(Tab.DRAW);
            shell.tool(Tool.HITBOX);
        });
        ImGui.popStyleVar();
    }

    private void settings(List<SpriteStudioBehaviours.Setting> settings, CreationBehaviour behaviour, int index) {
        var session = shell.session();
        for (var setting : settings) {
            String id = "setting" + index++;
            switch (setting.control()) {
                case TOGGLE -> kit.toggle(id, setting.label(), setting.on(), () -> session.behaviour(setting.step().apply(1)));
                case TEXT -> message(setting.label(), behaviour);
                default -> kit.stepper(id, setting.label(), setting.value(), setting.control() == SpriteStudioBehaviours.Control.NUMBER ? setting.fill() : -1,
                        by -> session.behaviour(setting.step().apply(by)));
            }
        }
    }

    private void message(String label, CreationBehaviour behaviour) {
        if (!(behaviour instanceof CreationBehaviour.Talker talker)) return;
        ui.dimParagraph(label);
        if (!writing) message.set(talker.message());
        ImGui.setNextItemWidth(-1);
        ui.input("##message", message, label, ImGuiInputTextFlags.None);
        writing = ImGui.isItemActive();
        if (!ImGui.isItemDeactivatedAfterEdit()) return;
        String words = cut(message.get(), CreationBehaviour.MAX_MESSAGE);
        if (!words.isEmpty() && !words.equals(talker.message()))
            kit.queue.accept(() -> shell.session().behaviour(new CreationBehaviour.Talker(words, talker.pressUp())));
    }

    private static String cut(String value, int most) {
        String words = value.strip();
        return words.codePointCount(0, words.length()) <= most ? words : words.substring(0, words.offsetByCodePoints(0, most)).strip();
    }

    // ---------------------------------------------------------------- sheets

    void size() {
        var creation = shell.session().creation();
        sizeWidth = creation.width();
        sizeHeight = creation.height();
        open(Sheet.SIZE);
    }

    void help() { if (sheet == Sheet.HELP) close(); else open(Sheet.HELP); }

    void rename(String title, String now, Consumer<String> done) {
        question = title;
        answer.set(now);
        unanswered = false;
        accept = done;
        open(Sheet.NAME);
    }

    private void open(Sheet next) { sheet = next; opening = true; }

    /** The open sheet over the dimmed studio, with its title and a way out. */
    void sheet() {
        if (sheet == Sheet.NONE) return;
        ui = kit.ui();
        ImGui.openPopup(POPUP);
        var viewport = ImGui.getMainViewport();
        float w = Math.min(viewport.getSizeX() - 32, switch (sheet) { case SIZE -> 620; case HELP -> 1060; default -> 420; }), tall = viewport.getSizeY() - 48;
        ImGui.setNextWindowPos(viewport.getPosX() + viewport.getSizeX() / 2, viewport.getPosY() + viewport.getSizeY() / 2, 0, .5f, .5f);
        ImGui.setNextWindowSizeConstraints(w, 0, w, tall);
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 18, 16);
        boolean shown = ImGui.beginPopupModal(POPUP, ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.AlwaysAutoResize | ImGuiWindowFlags.NoMove | ImGuiWindowFlags.NoSavedSettings);
        ImGui.popStyleVar();
        if (!shown) return;
        String title = switch (sheet) {
            case SIZE -> shell.commands().find("sprite.size").label();
            case HELP -> shell.commands().find("view.help").label();
            default -> question;
        };
        float top = ImGui.getCursorPosY(), right = ImGui.getCursorPosX() + ImGui.getContentRegionAvailX();
        if (ui.mirrored()) ImGui.setCursorPosX(ImGui.getCursorPosX() + 36);
        ImGui.pushClipRect(ImGui.getWindowPosX(), ImGui.getWindowPosY(), ImGui.getWindowPosX() + w, ImGui.getWindowPosY() + tall, false);
        ui.title(title);
        ImGui.popClipRect();
        ImGui.setCursorPos(ui.mirrored() ? 18 : right - 28, top - 4);
        boolean closes = ImGui.button(EditorIcons.X + "##close", 28, 28);
        ui.tooltip(text("editor.sprite_studio.back"));
        ImGui.setCursorPosY(top + 34);
        Sheet now = sheet;
        switch (now) {
            case SIZE -> sizeSheet();
            case HELP -> cheatSheet(tall - 90);
            default -> nameSheet();
        }
        // A click beside a sheet puts it away, except while a name is being typed.
        boolean beside = now != Sheet.NAME && !opening && ImGui.isMouseClicked(0) && !ImGui.isWindowHovered(ImGuiHoveredFlags.ChildWindows | ImGuiHoveredFlags.AllowWhenBlockedByActiveItem);
        if (closes || beside || now == Sheet.NAME && ImGui.isKeyPressed(ImGuiKey.Escape)) sheet = Sheet.NONE;
        opening = false;
        if (sheet == Sheet.NONE) ImGui.closeCurrentPopup();
        ImGui.endPopup();
    }

    private void nameSheet() {
        if (opening) ImGui.setKeyboardFocusHere();
        ImGui.setNextItemWidth(-1);
        boolean done = ui.input("##name", answer, "", ImGuiInputTextFlags.EnterReturnsTrue | ImGuiInputTextFlags.AutoSelectAll);
        if (unanswered) ui.colored(EditorChromeTheme.WARNING, text("editor.sprite_studio.needs_text"));
        String label = text("editor.sprite_studio.command.rename");
        float width = kit.wideWidth(Icon.RENAME, label) + 16;
        ImGui.setCursorPosX(ImGui.getCursorPosX() + ImGui.getContentRegionAvailX() - width);
        done |= kit.wide("accept", Icon.RENAME, label, width, true);
        if (!done) return;
        String name = cut(answer.get(), CreationDefinition.MAX_NAME);
        unanswered = name.isEmpty();
        if (unanswered) { opening = true; return; }
        var chosen = accept;
        kit.queue.accept(() -> chosen.accept(name));
        sheet = Sheet.NONE;
    }

    private void sizeSheet() {
        SpriteStudioSession session = shell.session();
        var creation = session.creation();
        float side = 250, width = ImGui.getContentRegionAvailX() - side - 18, height = 250;
        ImGui.pushStyleColor(ImGuiCol.ChildBg, 0);
        if (ImGui.beginChild("##size", width, height, false)) {
            size("size", sizeWidth, sizeHeight, value -> sizeWidth = value, value -> sizeHeight = value);
            ImGui.dummy(0, 2);
            ui.dimParagraph(text("editor.sprite_studio.hint.anchor"));
            float x = ImGui.getCursorScreenPosX() + (ui.mirrored() ? ImGui.getContentRegionAvailX() - 92 : 0), y = ImGui.getCursorScreenPosY();
            for (int row = -1; row <= 1; row++) for (int column = -1; column <= 1; column++) {
                ImGui.setCursorScreenPos(x + (column + 1) * 32, y + (row + 1) * 32);
                if (ImGui.invisibleButton("##anchor" + row + column, 28, 28)) { anchorX = column; anchorY = row; }
                boolean on = column == anchorX && row == anchorY;
                float cx = ImGui.getItemRectMinX() + 14, cy = ImGui.getItemRectMinY() + 14;
                StudioKit.plate(ImGui.getWindowDrawList(), cx - 14, cy - 14, 28, 28, on, ImGui.isItemHovered());
                ImGui.getWindowDrawList().addRectFilled(cx - 3, cy - 3, cx + 3, cy + 3, on ? StudioKit.TEXT : EditorChromeTheme.TEXT_DIM, 1);
            }
        }
        ImGui.endChild();
        ImGui.popStyleColor();
        ImGui.sameLine(0, 18);
        resized(session, creation, ImGui.getCursorScreenPosX(), ImGui.getCursorScreenPosY(), side, height);
        ImGui.dummy(side, height);
        String label = text("editor.sprite_studio.resize");
        float button = kit.wideWidth(Icon.SIZE, label) + 16;
        ImGui.setCursorPosX(ImGui.getCursorPosX() + ImGui.getContentRegionAvailX() - button);
        if (!kit.wide("resize", Icon.SIZE, label, button, true)) return;
        int w = sizeWidth, h = sizeHeight, ax = anchorX, ay = anchorY;
        kit.queue.accept(() -> { if (session.resize(w, h, ax, ay)) close(); });
    }

    /** The new canvas with the picture where it will be; anything outside the frame is cut off. */
    private void resized(SpriteStudioSession session, CreationDefinition creation, float x, float y, float width, float height) {
        var list = ImGui.getWindowDrawList();
        list.addRectFilled(x, y, x + width, y + height, StudioKit.TILE, 4);
        var painter = kit.painter(list, x, y, width, height, 1);
        var area = painter.area();
        float scale = Math.min(3, Math.min((area.w() - 24) / Math.max(sizeWidth, creation.width()), (area.h() - 24) / Math.max(sizeHeight, creation.height())));
        float whole = (float) Math.floor(scale * painter.scale()) / painter.scale();
        if (whole > 0) scale = whole;
        float left = painter.snap((area.w() - sizeWidth * scale) / 2), top = painter.snap((area.h() - sizeHeight * scale) / 2);
        float dx = left + shift(sizeWidth - creation.width(), anchorX) * scale, dy = top + shift(sizeHeight - creation.height(), anchorY) * scale;
        var canvas = new com.openggf.editor.hud.EditorHudLayout.Rect(left, top, sizeWidth * scale, sizeHeight * scale);
        var strip = shell.strip(creation);
        painter.clip(area);
        kit.checker(painter, canvas, 8);
        painter.sprite(strip, session.frame(), dx, dy, scale, false, .3f);
        painter.clip(canvas);
        painter.sprite(strip, session.frame(), dx, dy, scale, false, 1);
        painter.unclip();
        painter.unclip();
        painter.frame(new com.openggf.editor.hud.EditorHudLayout.Rect(left - 1, top - 1, sizeWidth * scale + 2, sizeHeight * scale + 2), 0xFFC845, 1);
    }

    private static int shift(int growth, int anchor) { return anchor < 0 ? 0 : anchor > 0 ? growth : Math.floorDiv(growth, 2); }

    // ---------------------------------------------------------------- cheat sheet

    private record Hint(String key, String words) { }
    private record Block(String title, List<Hint> hints) { }

    private void cheatSheet(float tall) {
        var blocks = new ArrayList<Block>();
        blocks.add(new Block(text("editor.sprite_studio.help.mouse"), List.of(
                new Hint(text("editor.sprite_studio.help.left"), text("editor.sprite_studio.help.draw")),
                new Hint(text("editor.sprite_studio.help.right"), text("editor.sprite_studio.help.erase")),
                new Hint(text("editor.sprite_studio.help.wheel"), text("editor.sprite_studio.help.zoom")),
                new Hint(text("editor.sprite_studio.help.middle"), text("editor.sprite_studio.help.pan")),
                new Hint("Alt", text("editor.sprite_studio.help.pick")),
                new Hint("Shift", text("editor.sprite_studio.help.straight")))));
        for (Group group : new Group[] {Group.TOOLS, Group.PICTURE, Group.FRAMES, Group.SPRITE, Group.VIEW}) {
            var hints = new ArrayList<Hint>();
            for (Command command : shell.commands().all())
                if (command.group() == group && !command.key().isEmpty() && SpriteStudioShell.offered(command)) hints.add(new Hint(command.key(), command.label()));
            if (group == Group.VIEW) {
                hints.add(new Hint(text("editor.sprite_studio.help.arrows"), text("editor.sprite_studio.help.cursor")));
                hints.add(new Hint("Enter", text("editor.sprite_studio.help.draw")));
                hints.add(new Hint("Esc", text("editor.sprite_studio.help.back")));
            }
            blocks.add(new Block(SpriteStudioCommands.name(group), hints));
        }
        float room = ImGui.getContentRegionAvailX() - 14, gap = 26;
        int columns = room > 900 ? 3 : room > 560 ? 2 : 1;
        float w = (room - (columns - 1) * gap) / columns, total = 0, tallest = 0;
        for (Block block : blocks) { float h = height(block, w); total += h; tallest = Math.max(tallest, h); }
        // Whole blocks go into columns of about the same height.
        float limit = Math.max(tallest, total / columns);
        List<List<Block>> filled = split(blocks, w, limit);
        while (filled.size() > columns) filled = split(blocks, w, limit += 20);
        float needed = 0;
        for (var column : filled) needed = Math.max(needed, (float) column.stream().mapToDouble(block -> height(block, w)).sum());
        ImGui.pushStyleColor(ImGuiCol.ChildBg, 0);
        if (ImGui.beginChild("##help", 0, Math.min(tall, needed), false)) {
            float x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
            int at = 0;
            for (var column : filled) {
                float left = x + (ui.mirrored() ? columns - 1 - at : at) * (w + gap), top = y;
                at++;
                for (Block block : column) { draw(block, left, top, w); top += height(block, w); }
            }
            ImGui.dummy(1, needed);
        }
        ImGui.endChild();
        ImGui.popStyleColor();
    }

    private List<List<Block>> split(List<Block> blocks, float w, float limit) {
        var columns = new ArrayList<List<Block>>();
        float used = Float.MAX_VALUE;
        for (Block block : blocks) {
            float h = height(block, w);
            if (used + h > limit) { columns.add(new ArrayList<>()); used = 0; }
            columns.getLast().add(block);
            used += h;
        }
        return columns;
    }

    private float caps(Block block) {
        float widest = 0;
        for (Hint hint : block.hints()) widest = Math.max(widest, ui.width(hint.key()) + 12);
        return widest;
    }

    private float height(Block block, float w) {
        float room = w - caps(block) - 10, height = ui.linePitch() + 22;
        for (Hint hint : block.hints()) height += row(hint, room);
        return height;
    }

    private float row(Hint hint, float room) { return ui.wrap(hint.words(), room).size() * ui.linePitch() + 7; }

    private void draw(Block block, float x, float y, float w) {
        var list = ImGui.getWindowDrawList();
        boolean mirrored = ui.mirrored();
        ui.at(list, mirrored ? x + w - ui.width(block.title()) : x, y, w, EditorChromeTheme.ACCENT, block.title());
        y += ui.linePitch() + 8;
        float caps = caps(block), room = w - caps - 10;
        for (Hint hint : block.hints()) {
            float cap = ui.width(hint.key()) + 12;
            kit.keycap(list, mirrored ? x + w - caps : x + caps - cap, y, hint.key());
            ui.lines(list, mirrored ? x : x + caps + 10, y, room, StudioKit.TEXT, hint.words());
            y += row(hint, room);
        }
    }
}
