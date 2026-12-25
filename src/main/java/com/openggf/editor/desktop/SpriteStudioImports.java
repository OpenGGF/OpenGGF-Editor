package com.openggf.editor.desktop;

import com.openggf.editor.hud.SpriteStudioPictures.Icon;
import com.openggf.editor.hud.SpriteStudioPictures.Strip;
import com.openggf.editor.share.SpriteFile;
import com.openggf.editor.sprite.SpriteStudioAnimations;
import com.openggf.editor.sprite.SpriteStudioFiles;
import com.openggf.editor.sprite.SpriteStudioImport;
import com.openggf.level.objects.creation.CreationDefinition;
import com.openggf.level.objects.creation.CreationDefinition.Role;
import com.openggf.level.objects.creation.CreationLibrary;
import imgui.ImGui;
import imgui.flag.ImGuiChildFlags;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiStyleVar;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static com.openggf.i18n.UiMessages.text;

/** Bringing pictures and shared sprites in: finding the file, and a look at what it becomes before it is added. */
final class SpriteStudioImports {
    private record Entry(Path path, String name, boolean folder) { }
    private record Listing(List<Entry> entries, boolean readable) { }

    private final StudioKit kit;
    private final SpriteStudioShell shell;
    private Ui ui;
    /** Where the last file came from, for the next one. */
    private volatile Path folder;
    private volatile Listing listing;
    private boolean toTop;
    /** What the import sheet shows: a picture with its choices, or the sprites of a shared file. */
    private SpriteStudioImport picture;
    private SpriteFile shared;

    SpriteStudioImports(StudioKit kit, SpriteStudioShell shell) {
        this.kit = kit;
        this.shell = shell;
    }

    boolean importing() { return picture != null || shared != null; }
    void clear() { picture = null; shared = null; }

    // ---------------------------------------------------------------- finding the file

    /** Looks into the folder the last file came from again, or into the downloads at first. */
    void browse() {
        visit(folder != null && Files.isDirectory(folder) ? folder : usual());
    }

    void visit(Path next) {
        Path wanted = next.toAbsolutePath().normalize();
        folder = wanted;
        listing = null;
        toTop = true;
        // A folder on a slow disk or in the network must not hold up the window.
        Thread.ofVirtual().start(() -> {
            var read = read(wanted);
            if (wanted.equals(folder)) listing = read;
        });
    }

    private static Path home() { return Path.of(System.getProperty("user.home")); }
    /** Pictures mostly come from the downloads. */
    static Path usual() {
        Path downloads = Path.of(System.getProperty("user.home"), "Downloads");
        return Files.isDirectory(downloads) ? downloads : home();
    }

    private static Listing read(Path folder) {
        try (var files = Files.list(folder)) {
            var entries = new ArrayList<Entry>();
            for (Path path : (Iterable<Path>) files::iterator) {
                String name = path.getFileName().toString();
                boolean directory = Files.isDirectory(path);
                if (!name.startsWith(".") && (directory || SpriteStudioFiles.readable(path))) entries.add(new Entry(path, name, directory));
            }
            entries.sort(Comparator.comparing(Entry::folder).reversed().thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
            return new Listing(entries, true);
        } catch (IOException | java.io.UncheckedIOException | SecurityException unreadable) { return new Listing(List.of(), false); }
    }

    void files(float height) {
        ui = kit.ui();
        ui.dimParagraph(text("editor.desktop.sprites.drop_hint"));
        places();
        crumbs();
        ImGui.pushStyleColor(ImGuiCol.ChildBg, StudioKit.TILE);
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 6, 6);
        boolean open = ImGui.beginChild("##files", 0, height, ImGuiChildFlags.AlwaysUseWindowPadding, 0);
        ImGui.popStyleVar();
        ImGui.popStyleColor();
        if (open) {
            if (toTop) { ImGui.setScrollY(0); toTop = false; }
            var now = listing;
            if (now == null) ui.dimParagraph(text("menu.path.loading_folder"));
            else if (!now.readable()) ui.dimParagraph(text("menu.path.cannot_read_folder"));
            else {
                ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, 0, 2);
                for (int i = 0; i < now.entries().size(); i++) row(i, now.entries().get(i));
                ImGui.popStyleVar();
                if (now.entries().stream().allMatch(Entry::folder)) ui.dimParagraph(text("editor.desktop.sprites.no_pictures"));
            }
        }
        ImGui.endChild();
    }

    /** The folders people look in first; a computer with several disks names them too. */
    private void places() {
        if (ui.button(EditorIcons.HOUSE, text("menu.path.home"), 0)) visit(home());
        String label = text("menu.path.downloads");
        ui.beside(ui.buttonWidth(EditorIcons.DOWNLOAD, label));
        if (ui.button(EditorIcons.DOWNLOAD, label, 0)) visit(usual());
        var disks = new ArrayList<Path>();
        FileSystems.getDefault().getRootDirectories().forEach(disks::add);
        if (disks.size() > 1) for (Path disk : disks) if (ui.flowButton(disk.toString())) visit(disk);
    }

    /** The way to this folder, each part a button; the parts nearest to it stay when there is little room. */
    private void crumbs() {
        var parts = new ArrayList<Path>();
        for (Path part = folder; part != null; part = part.getParent()) parts.add(part);
        float room = ImGui.getContentRegionAvailX(), gap = 2;
        int shown = 0;
        for (float used = 0; shown < parts.size(); shown++) {
            used += ui.buttonWidth(name(parts.get(shown))) + gap + (shown == 0 ? 0 : ui.width(EditorIcons.CHEVRON_RIGHT) + gap);
            if (used > room && shown > 0) break;
        }
        ImGui.pushStyleColor(ImGuiCol.Button, 0);
        for (int i = shown - 1; i >= 0; i--) {
            Path part = parts.get(i);
            ImGui.pushID(i);
            if (ui.button("", name(part), i == 0 ? Math.min(room, ui.buttonWidth(name(part))) : 0)) visit(part);
            ImGui.popID();
            if (i == 0) break;
            ImGui.sameLine(0, gap);
            ImGui.alignTextToFramePadding();
            ui.dim(EditorIcons.CHEVRON_RIGHT);
            ImGui.sameLine(0, gap);
        }
        ImGui.popStyleColor();
    }

    private static String name(Path part) { return part.getFileName() == null ? part.toString() : part.getFileName().toString(); }

    private void row(int index, Entry entry) {
        float width = ImGui.getContentRegionAvailX(), height = 28;
        if (ImGui.invisibleButton("##file" + index, width, height)) {
            if (entry.folder()) visit(entry.path());
            else kit.queue.accept(() -> shell.open(entry.path()));
        }
        kit.mark("file-" + entry.name());
        if (!ImGui.isItemVisible()) return;
        float x = ImGui.getItemRectMinX(), y = ImGui.getItemRectMinY();
        var list = ImGui.getWindowDrawList();
        if (ImGui.isItemHovered()) list.addRectFilled(x, y, x + width, y + height, StudioKit.HOT, 4);
        String icon = entry.folder() ? EditorIcons.FOLDER_OPEN : SpriteStudioFiles.isSprite(entry.path()) ? EditorIcons.SPARKLES : EditorIcons.IMAGE;
        boolean mirrored = ui.mirrored();
        String name = ui.text().fit(entry.name(), width - 44, DesktopText.Size.BODY);
        ui.at(list, mirrored ? x + width - 26 : x + 10, y + 6, 20, entry.folder() ? EditorChromeTheme.TEXT_DIM : StudioKit.GOLD, icon);
        ui.at(list, mirrored ? x + width - 36 - ui.width(name) : x + 36, y + 6, width - 44, entry.folder() ? EditorChromeTheme.TEXT_DIM : StudioKit.TEXT, name);
    }

    // ---------------------------------------------------------------- what it becomes

    /** Reads a file for the import sheet. */
    void read(Path file, boolean sprite) throws IOException {
        // A file that cannot be used leaves what is on the sheet alone.
        var sprites = sprite ? SpriteFile.read(file) : null;
        var read = sprite ? null : SpriteStudioFiles.picture(file);
        shared = sprites;
        picture = read;
        if (file.toAbsolutePath().getParent() != null) folder = file.toAbsolutePath().getParent();
    }

    /** A picture or shared file as it will be, beside the choices about it. */
    void sheet(float height) {
        ui = kit.ui();
        var library = picture != null ? picture.result() : shared.library();
        float width = ImGui.getContentRegionAvailX(), side = (float) Math.floor(width * .5f), x = ImGui.getCursorScreenPosX(), y = ImGui.getCursorScreenPosY();
        List<CreationDefinition> sprites = library.creations();
        preview(library, sprites, x, y, side, height - ui.linePitch() - 4);
        var first = sprites.getFirst();
        ui.centred(ImGui.getWindowDrawList(), x + side / 2, y + height - ui.linePitch() + 2, side, EditorChromeTheme.TEXT_DIM, picture != null
                ? text("editor.sprite_studio.facts", Map.of("width", String.valueOf(first.width()), "height", String.valueOf(first.height()), "count", first.frames().size()))
                : text("editor.sprite_studio.import.found", Map.of("count", sprites.size())));
        ImGui.setCursorScreenPos(x + side + 16, y);
        ImGui.pushStyleColor(ImGuiCol.ChildBg, 0);
        if (ImGui.beginChild("##choices", width - side - 16, height, false)) {
            ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, 6, 6);
            ui.title(picture != null ? picture.name() : first.name());
            if (picture == null) { if (!shared.author().isEmpty()) ui.dimParagraph(text("editor.sprite_studio.import.author", Map.of("name", shared.author()))); }
            else choices(picture, first);
            ImGui.dummy(0, 4);
            var session = shell.session();
            var open = session.creation();
            boolean look = shell.look() != null;
            if (!look && kit.wide("add", Icon.ADD, picture != null ? text("editor.sprite_studio.import.add") : text("editor.sprite_studio.import.add_all"), -1, true))
                kit.queue.accept(() -> add(false));
            if (picture != null && open != null && kit.wide("into", Icon.PASTE, text("editor.sprite_studio.import.into", Map.of("name", shell.name(open))), -1, look))
                kit.queue.accept(() -> add(true));
            ImGui.popStyleVar();
        }
        ImGui.endChild();
        ImGui.popStyleColor();
    }

    private void choices(SpriteStudioImport chosen, CreationDefinition first) {
        if (chosen.hasBackground()) kit.toggle("clear", text("editor.sprite_studio.import.clear"), chosen.clearing(), () -> chosen.clearing(!chosen.clearing()));
        kit.toggle("sheet", text("editor.sprite_studio.import.sheet"), chosen.sheet(), () -> chosen.sheet(!chosen.sheet()));
        kit.toggle("dots", text("editor.sprite_studio.import.dots"), chosen.dotted(), () -> chosen.dotted(!chosen.dotted()));
        kit.stepper("import", text("editor.sprite_studio.import.size"), text("editor.sprite_studio.import.pixels", Map.of("width", String.valueOf(first.width()),
                "height", String.valueOf(first.height()))), -1, by -> chosen.reduction(chosen.reduction() - by));
    }

    private void preview(CreationLibrary library, List<CreationDefinition> sprites, float x, float y, float w, float h) {
        var list = ImGui.getWindowDrawList();
        var painter = kit.painter(list, x, y, w, h, 1);
        kit.checker(painter, painter.area(), 10);
        list.addRect(x, y, x + w, y + h, EditorChromeTheme.GRID_LINE);
        int columns = Math.min(4, (int) Math.ceil(Math.sqrt(sprites.size()))), rows = Math.min(4, (sprites.size() + columns - 1) / columns);
        float cw = w / columns, ch = h / rows;
        for (int i = 0; i < Math.min(sprites.size(), columns * rows); i++) {
            var sprite = sprites.get(i);
            Strip strip = kit.pictures().strip("import-" + sprite.id(), sprite, sprite.usesCustomPalette()
                    ? library.palettes().get(sprite.palette() - CreationDefinition.CUSTOM_PALETTE).colors() : shell.session().colors(sprite.palette()));
            var role = SpriteStudioAnimations.own(sprite, Role.MOVE) != null ? Role.MOVE : Role.IDLE;
            kit.thumbnail(list, strip, SpriteStudioAnimations.frameAt(sprite.animation(role), kit.tick), x + i % columns * cw + 8, y + i / columns * ch + 8, cw - 16, ch - 16, 8, 1);
        }
    }

    /** Adds what is shown as new sprites, or puts a picture into the open one. */
    private void add(boolean intoOpen) {
        var session = shell.session();
        var sprites = shared;
        var chosen = picture;
        if (sprites == null && chosen == null) return;
        boolean added = sprites != null ? SpriteStudioFiles.add(session, sprites) : intoOpen ? chosen.addToOpen(session) : chosen.addTo(session) != null;
        if (!added) return;
        shell.imported(intoOpen && session.floating() ? "" : sprites != null ? text("editor.sprite_studio.toast.sprites", Map.of("count", sprites.library().creations().size()))
                : text("editor.sprite_studio.toast.imported"));
    }
}
