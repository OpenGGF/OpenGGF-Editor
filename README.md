# OpenGGF Editor

A desktop level and scene editor for [OpenGGF](https://github.com/OpenGGF/OpenGGF), built with
[Dear ImGui](https://github.com/ocornut/imgui) through
[imgui-java](https://github.com/SpaiR/imgui-java).

> **Status: alpha.** This is the Dear ImGui desktop editor, moved out of the engine so it
> can grow as its own application. Expect rough edges and breaking changes.

OpenGGF keeps its own in-engine editor, designed for controllers and the game's look. This
project is the mouse-and-keyboard desktop editor: a menu bar, a toolbar, docked library and
inspector panels, a status bar and a searchable command palette, all drawn at window
resolution. The level fills the room between them, always at whole pixels.

It is not a fork. The editor runs the OpenGGF engine as a library and plugs in through the
engine's `EditorWindowChrome` extension point. Every edit goes through the engine's editor
controller, so undo, saving, validation, export and playtesting behave exactly as they do
in OpenGGF.

## What you can do with it

- **Build levels.** Pick blocks, objects and rings from a library with pictures and place them
  in the level. Copy, cut, paste and fill areas, paint blocks from smaller pieces, and set
  what is solid. Every step can be undone.
- **Draw your own sprites.** The Sprite Studio makes enemies, blocks, items and characters
  that talk, with moving pictures and a ready behaviour, and puts them in your level.
- **Paint the ground.** Draw on the level itself, one spot at a time or everywhere a tile is
  used, and give it hills and slopes that the player can run on.
- **Change how the game looks.** Draw over Sonic, a monitor or an enemy, and put the original
  back whenever you like.
- **Direct scenes.** Stageplay places a cast on a level and films it: movement, poses,
  camera, speech, captions, music and sound.
- **Test and share.** Play from the start or from the cursor and see the way you went drawn over
  the level afterwards. Check the level for problems, and save it as one file for a friend. The
  project hub, templates, level check, music, sharing and campaigns are in the File menu and open
  the engine's own pages.
- **Work in your language.** The editor speaks the 20 languages of the engine and follows the
  engine's language setting while it is open.

Around the level are a menu bar, a toolbar, a library on the left, an inspector on the right
and a status bar. **F1** opens a searchable list of every command, and **F** hides everything but the
level and the menus. Panels can be dragged to other places and sizes. They are still there next time;
**View → Reset layout** puts them back.

**The first session** is a short tour. With your first project a card walks you through painting,
placing an enemy, drawing a sprite, playtesting, saving and sharing, and points at the button for each
step. Skip a step with **Alt+Right**, go back with **Alt+Left**, or hide the tour. The **Help** menu
brings it back.

**Files** are chosen in your computer's own file window, which begins in the folder you used last. On a
computer without one the editor's own page opens instead.

**If something breaks** inside the editor, it first writes a recovery copy of your project and your
Stageplay scene, and then closes with a page that says so. The project hub and the Stageplay
workspace offer those copies the next time.

- **Library:** blocks, chunks and patterns can be found by number and shown larger or
  smaller. The object list starts with your own sprites, followed by the game's objects
  with their pictures. **Show inner objects** adds the ones the game uses internally.
- **Inspector:** what is chosen and what is under the cursor. Blocks and chunks open as small
  grids to paint in. Objects have named settings where the engine knows them, such as what a
  monitor holds, and a plain number where it does not.
- **Stamps:** pieces of a level to place again, listed with pictures beside the blocks and
  objects. **K** keeps the selection as a stamp, a click hangs one from the cursor, and a right
  click renames or deletes it. Ready-made pieces of the game's own levels are listed first.
- **Ground:** drag over the level to draw ground, and drag with the right button to take it away.
  The editor picks the edges, slopes and filling from the level's own blocks.
- **Whole level:** a small map of everything in the level. Click or drag in it to go there, or jump
  to the start and the goal.
- **Lock and hide:** a locked object or ring (**Ctrl+L**) cannot be moved or deleted by accident.
  Objects and rings can be hidden while you work on what is behind them.
- **Toolbar:** terrain, ground, objects or rings; front or back layer; the collision view; undo,
  redo, save, share and playtest.

## Sprite Studio

Open it from the **Workspaces** menu, from the button above the object list, or by
double-clicking one of your sprites. It needs an open project and offers to make one.

- **Start:** choose a ready-made sprite to change, or an empty one in the size you want.
- **Draw:** pencil, eraser, fill, lines, rectangles, ellipses, selection, mirror drawing and a
  touch area. The wheel zooms, the middle button or Space moves the picture.
- **Colours:** fifteen to a palette and clear, set in the eight steps a Genesis has. Sprites can share
  a palette; the studio then asks whether a change is for this sprite or for all of them, before
  anything changes. One click makes a row of shades between two colours.
- **Animate:** drag frames into order or up into an animation, set how long each step
  shows, and give a sprite separate pictures for resting, moving, acting, getting hit and
  being beaten.
- **Behaviour:** choose what the sprite does from cards that act it out, then set its speed,
  height and so on. An enemy can throw things or be a boss, a switch can open a way, and a
  maker sends out other sprites, which you choose by their pictures. Rarer settings are under
  **More settings**.
- **Sounds:** choose what is heard when a sprite throws, bounces, breaks, talks and so on, or when
  it is beaten. Press a sound to hear it, then take it. **No sound** keeps it quiet.
- **Place in level** goes back to the level with the sprite ready to place.
- **Delete** says which sprites use the one you are deleting and how many of it stand in the level.

**Pictures in and out:** Ctrl+O brings in a PNG or a shared sprite, and so does dropping the file
onto the window. You see what it becomes first, and can add it as a new sprite or into the open
one. Save a picture, a sheet of all frames, or a sprite file for a friend. A file that is already
there is only replaced when you say so.

**Change how things look** (Ctrl+L) lists the characters and objects of the game. Draw over their
poses, change their colours, hold **A** to see the original, and put back one pose or all of them.
With a monitor or enemy chosen in the level, the button in the inspector goes straight to it.

**Paint the ground** is in the **Workspaces** menu and in the inspector, or press **D**. It opens
the spot under the cursor. **Picture** draws with the level's own colours. **Shape** is what the
player stands on: put down a ready slope, drag the edge of the ground by hand, or let the shape
follow the picture. A small ball shows which way it would roll. Choose whether a change counts
**only here** or **everywhere** the same piece is used. Undo works in the level too.

**Copy and paste** works between sprites, looks and the ground. Mark an area with the select tool,
copy it, open the other one and paste. The piece takes the closest colours that are there and can be
moved until **Enter** puts it down. The game's own drawings stay where they are: from a look only
what you drew yourself is copied.

**Esc** gives up a stroke or a slider while the button is still down, puts a piece in hand down, and
otherwise goes one page back. The studio has its own undo and the same shortcuts as the engine's
studio, at the letters of your keyboard's layout; **?** shows them all.

## Level authoring controls

Pick an object with right click, then edit its named fields in **Selected object**.
The inspector keeps **Raw subtype** for every object; each change is one undo step.

**Shift+left drag** selects world cells. **F6** sets the first and opposite corners
with the keyboard. The World inspector offers copy, cut, paste preview, delete,
rectangle fill and flood fill; **Ctrl+C/X/V** are the clipboard shortcuts. Move the
translucent terrain/spawn preview and **Enter** or click to paste; **Escape** cancels.
The active layer's terrain is copied with objects/rings, preserving whole native
ring groups. Paste rejects invalid/outside destinations before changing the level.

Middle-drag pans, the mouse wheel zooms around the pointer, **Ctrl+arrows** pans,
**Ctrl+=/-** zooms and **Ctrl+0** returns to native 1×. Navigation is independent
of undo history and gameplay camera bounds. Zoom goes from a quarter to eight times.

Open **Level palette / Genesis 9-bit** in the inspector, choose a color and set RGB
from the eight exact native values. Character/HUD-owned cells are locked. Color
edits update preview textures and round-trip through the existing project/export
formats. **Level settings** offers provider-backed background scrolling, fixed water
height and an allowed team; playtest applies them. Built-in `openggf:` camera/music
zones, paired warps and blocking Stageplay triggers have typed inspector fields.
**Campaign levels** orders saved projects and exports a playable mod JAR without
Java. **Import art** opens project-contained PNG/sheet paths with a file browser;
installation and optional palette changes form one undo step. Shared forms also
work with the HUD controller keyboard.

## Stageplay

Stageplay forms share the in-engine editor's short labels, grouped rows, named
choices and collapsed **Advanced** settings. **F1 Help** keeps complete field
ranges and diagnostics. The Direction panel puts actions first; hover its controls
for help.

Click **Pick** beside a level position to choose it on the canvas. Hover shows a
yellow crosshair and coordinate tag; click confirms the form values, while drag or
scroll pans across the level. **S** toggles floor snapping, **Enter** confirms and
**Esc** cancels. Route destinations start with snapping on; a yellow floor line and
dashed vertical guide mark the queried floor. Numeric inputs remain available. Picking changes the form;
Apply performs the normal edit. Panel positions and relative offsets stay numeric.

The File menu offers **Import screenplay** and **Export screenplay**, using the same
shot-local screenplay format as the in-engine editor and terminal tool. Import
creates an unsaved canonical scene; refine it, save `.stageplay`, then export and
recompile without losing supported data. Export preserves save state, undo history
and pending authored takes. Choose a new output filename; relative assets require
the existing scene directory. Original screenplay formatting and shot labels are
not reconstructed.

With a level open, press **F4** or choose **Workspaces → Stageplay workspace**. New actors are
**Live**: native character physics and floor snapping. Set the initial world centre near the floor;
snapping uses the native feet/attachment sensors near that anchor. Move the playhead and
choose **Move / jump / stop** or press **K**. A move specifies a destination and urgency
as a fraction of native maximum speed; the character tries to reach it through actual
acceleration and collision. Jump uses the native jump and a chosen button hold. Stop
brakes. The inspector shows actual position and moving, arrived or blocked state.
Choose **Direct → Plan route** for bounded planning over the set's actual
collision terrain. Players start at a shot entry or a hand-back to Live; objects can also start at an
existing visible Held key after explicit Live initialization. Playable routes emit native movement/jump/stop intents
and require fresh cold LIVE replay before **VERIFIED**. The viewport shows the
selected player's or walking object's simulated path before Apply: cyan grounded
segments, gold airborne arcs and start/goal/failure markers. Route state, the legend
and short result sentences appear in the Direction inspector. Full explanations
remain in tooltips and F1 Help, leaving the picture clear of route text.
Applied plans remain visible during authoring playback; a white cross marks the
player's actual centre. The line follows camera zoom/pan and stays out of saved
scenes, mod playback and exported films. Scene/root edits hide old plans; reopening
a scene does not restore this temporary editor aid. Held object routes use
explicit visual clearance and speed, remain AI-free, and report **VISUAL_TERRAIN**.
Planning runs in its own cancellable worker; review diagnostics, then apply a
matching result as one undo step. Changed scenes, ROMs or project assets invalidate
it. Exhausted budgets or unsupported terrain report failure without teleporting
actors or replacing the current preview.

The **Direct** menu also exposes camera keys, shake/quake effects, scene changes,
dialogue, captions and audio cues. Property
forms use the engine's keyboard, mouse and controller controls; choose a field, edit
it, then use the form's final action to apply the change. Player and directed-object
keys use the same **Facing: Left / Right** choice. Native turns, skids and look-back
poses keep their original art.

Every shot uses one native world for level objects, rings, hazards and
independently directed characters. The
**Direct native actions** menu adds waits, rolling, crouching and looking up. S3K Tails
can fly toward a destination and hover; S3K Knuckles can glide. Release lets go of
the ability button and brakes horizontally. Tails keeps native flight momentum;
allow descent and landing time. Movement can follow a placed object by its layout index,
expected object ID/subtype and local offset. Waits observe actual arrival, support,
landing, hurt, recovery or ring collection, with a finite timeout. The inspector shows
shared rings, hurt, ability state, supporting placement and target status; the timeline
retains those instructions and camera follow targets.

For a terrain-only shot, add **Clear objects** at the shot entry. Rings have a
separate clear command. Every shot supports the same supplied-game movement,
ROM art, saved editor sets, team sizes, bindings, activation windows, film sizes
and zoom. Completed-world resampling keeps dialogue and captions separate. The
source picture is bounded to 4096 pixels per side and 8 MiPixels; extreme framing
fails explicitly. Logical-ROM image windows and composites travel to isolated
preview/export workers without joined ROM files. Formats follow the
engine: it reads the document and screenplay versions OpenGGF 0.7 wrote and saves its
current versions.

Camera keys can follow one actor or a group, with dead zones, look-ahead, smoothing
and offsets. Authored cameras, shake and paused director drafts are evaluated within
the native level camera envelope at the current viewport and zoom. The inspector
shows that resolved framing while stored keys keep their authored values. Set **follow** to comma-separated actor IDs in the camera-key form.
Pan, shake, transitions and Q/E zoom are available in every shot. Native object lifetime
and slot limits still apply; the bounded route helper emits existing movement
commands and verifies its candidate.

**Space** plays or pauses; **Left / Right** steps a frame (**Shift** steps 60 frames).
**K** opens the selected actor's Live actions or Posed key at the playhead. **Ctrl+Z / Ctrl+Y** undo and redo;
**Ctrl+S** saves and **Ctrl+Shift+S** chooses a new path. **F1** lists every Stageplay
command. For Live actors, **Record actor** captures physics instructions: **A/D** directs movement,
release or **S** brakes, and **W** triggers a native jump. **Space** or **Stop** finishes
the take; one take is one undo step. Repeated preview reads and seeking use deterministic
physics replay, without advancing the live level.

In **Actor properties**, disable **Start on floor** for an airborne physical start,
or select **POSED** for deliberate poses or coordinate choreography. **Posed** mode retains
the position, animation and frame key editor and WASD position recording. Changing performance
mode shows an undoable conversion: Live retains shot placements and visibility;
Posed removes Live actions. Live placement resets only at shot boundaries and
hand-backs; interior keys control visibility. To pose a Live player for a moment,
choose **Switch to Posed here** in its Live actions, then **Hand back to Live here**
from its key menu: physics restarts from the posed key with no speed.

Press **C** for camera direction. **WASD / arrows** pan, **Q / E** step integer zoom around the film
centre (hold to repeat), and **Shift** pans faster. **K** captures the framing as a camera key; **R**
records a camera take with the same controls, committed as one undo step. **Space**
finishes recording. Framing remains a preview until captured; seeking discards unkeyed
framing. Numeric camera properties and key removal remain available in **Direct →
Camera keys**. Shake/quake effects have their own interval, amplitudes, frequency and
seed, so they layer over pan and framing without changing camera keys. Camera keys
animate position and zoom with HOLD / LINEAR / SMOOTH easing and accept
fractional zoom (0.05x–64x); camera properties also offer 1x–4x presets. Fractional sampling
filters the completed world picture while dialogue and captions stay crisp. Centred
zoom keys preserve their framing centre, including fractional camera origins.
Current background parallax/deformation follows the directed camera using frozen native
effect phase. Separated performers activate independent native-sized regions sharing
the native object slot budget. Clear unnecessary objects or split the shot if it fills.

**Scene changes / transitions** adds, edits or deletes a switch to another ROM set or
relative `.ogfproject`. Choose a cut, black/white fade or left/right wipe. Transitions
are centred on the switch frame and cannot overlap. Inserting or moving a change adds
incoming actor and camera keys together; position those keys for the new shot. Removing
a change keeps its keys; physical actors normalize former placement keys to visibility
keys. Both editors use the engine's current `.stageplay` document directly.

**Direct → ROM object cast / clear** lists the native registry and loaded placements.
Add a native object or released animal, or select an existing placement by its portable
game, zone, act, layout index, object ID and subtype. **Live** runs its real native routine; arena-bound
bosses show **Live: native arena position, anchor ignored** with the owning routine.
Live roles require their authored source game, zone and act to match the current set.
A globally admitted boss still uses its native arena coordinates when that source
context is elsewhere; the tools do not relocate it. **Held** moves a visual graph
without running its AI, and **Posed** holds authored mapping frames. Child parts follow
their captured parent relationships. Pure ROM animation tables may play; state-machine
appearance remains held or authored, with exclusions shown in the inspector. Native
timer-owned bird flap cycles animate in directed modes; walking frames tied to
vertical velocity retain the held fallback. Directing or removing a holder releases
the players it acquired through its native player-control cleanup. The form
also exposes per-part frames, visual movement commands, individual removal and timed
**Clear badniks / Clear objects** commands. The same controls and document data are
available in the built-in editor.

**Direct → Dialogue lines** creates named speech panels. Choose a cast member or an
explicit offscreen speaker, then edit the text, interval and panel position. Actor
names appear immediately; text reveals along the timeline. A line's menu selects a
reusable **typer** (character speed and punctuation/space pauses) and **decoration**
(colors, padding, speaker pointer and optional PNG frame). These profiles can also be
created and edited from the Direct menu. Decorations can preserve PNG corners while
stretching edges and the centre; optional portrait PNGs belong to individual lines.

Use **Custom reveal timing** for exact character timing, with offsets measured from
the line's start; combining characters stay together. Long schedules are split into
editable groups and preserved when other fields change. **Use typer timing** restores
the reusable rhythm. Seeking is silent; forward playback uses the speaker voice.
Audio cues add imported performances or sound effects.
Deleting a profile returns its lines to the built-in default in one undo step. Removing
a speaking actor offers to retain named offscreen speech or remove their lines.

Stageplay's **Speaker voice** button edits the selected player or ROM object in a
compact shared form: tone/off, word/letter rhythm, pitch, variation, length and level.
The same control is available from a dialogue line. Choose `PRESETS` in Tone to copy
any of the fifteen audition voices, then adjust and Apply. `DEFAULT` restores the
selected character voice: Sonic **Soft Cool**, Tails **Workshop**, Knuckles **Red Rattle**,
S1 Motobug **Patrol Buzz**, and S1 Buzz Bomber **Wing Chime**. Blue Spark, Twin Chime,
Stone Hollow and every other audition choice remain available as named presets.
Saved explicit overrides retain their settings. Genesis PSG blips follow the text
reveal in preview and export; scrubbing is
silent. Object cast members can be named dialogue speakers with pointers following
their native positions. Voice edits share Undo/Redo, scene saving and screenplay
import/export with the built-in editor. Disable speech noises when an imported voice
recording should stand alone.

Windowed authoring requests a temporary 16:9 window of at least **1280 × 720**, reduced
to fit smaller screens. Leaving Stageplay restores the previous window size and removes
those constraints; gameplay display settings are unchanged. Fullscreen and maximized
windows keep their placement. On smaller windows, Cast and Direction share a tabbed
side panel. **Edit → Film format presets** controls film dimensions independently;
the preview preserves film aspect with letterboxing, and sprites are never stretched.

Stageplay `.stageplay` files are shared with OpenGGF's built-in editor: save in either
interface and reopen in the other without conversion. Scene files reference your ROMs
and creator assets. Keep imported voice, decoration and portrait assets, and optional authored level
projects under the scene folder. Save As preserves relative asset paths and refuses
to move the scene away from assets still referenced by its undo or redo history. **File → Export film** uses the engine's shared exporter.
**F4** returns to level editing and keeps the scene and its undo history available.

The **TERRAIN_ONLY** world mode uses load-state scenery without live stock objects or
zone events. **LIVE** advances the production world as described above. Editor panel
positions and command-filter text are not saved into the scene.

Stageplay playable routes expose starting action, Walk/Run travel, gentle/hard/
overshoot endings and final facing in the shared route form. Select a motion row
to cycle choices; spindash is offered only for a capable actor/donor. Applied and
proposed route chrome shows the retained motion choices beside its observed line.
Walking objects retain their visual mover and clearance fields.

Route motion uses the shared engine contract: choosing Spindash selects Run;
Spindash + Walk is rejected with an explanation. Saved unavailable starts remain
visible for repair. Direct steering is tried before penalised run-up detours.

## Requirements

- JDK 25 and Maven.
- An OpenGGF 0.9 checkout (branch `next`). Without this editor, OpenGGF uses its own
  controller-first editor HUD.
- Your own ROM dump. OpenGGF loads all art and data from it. It supports:

  | Game | CRC32 | SHA-1 |
  |---|---|---|
  | Sonic the Hedgehog (World, REV01) | `AFE05EEE` | `69E102855D4389C3FD1A8F3DC7D193F8EEE5FE5B` |
  | Sonic the Hedgehog 2 (World, REV01) | `7B905383` | `8BCA5DCEF1AF3E00098666FD892DC1C2A76333F9` |
  | Sonic 3 & Knuckles (locked-on) | `63522553` | `CFBF98C36C776677290A872547AC47C53D2761D6` |

  The ROM paths and every other setting are described in OpenGGF's
  [configuration guide](https://github.com/OpenGGF/OpenGGF/blob/next/CONFIGURATION.md).

## Build and run

```bash
git clone https://github.com/OpenGGF/OpenGGF.git
git -C OpenGGF checkout next
git clone https://github.com/OpenGGF/OpenGGF-Editor.git
cd OpenGGF-Editor
scripts/install-engine.sh ../OpenGGF   # builds the engine into ./.m2
mvn package                            # builds and tests the editor
mvn compile exec:exec                  # starts OpenGGF with the desktop editor
```

This project keeps its own Maven repository in `.m2/` (set in `.mvn/maven.config`), so
the engine you install here never mixes with any OpenGGF artifact in your `~/.m2`. Run
Maven from the project root, and rerun `install-engine.sh` whenever you update the
engine checkout.

The first start creates `config.yaml` in the working directory. Set your ROM path there,
or start from a directory where OpenGGF is already configured. At the title screen, open
**Tools → Editor projects**. The project hub makes a level from a template, opens your
projects and offers recovery copies. This desktop provider
replaces the engine's built-in controller HUD. To use that HUD, run OpenGGF without
the desktop editor on its class path.


## How text is drawn

Dear ImGui draws one glyph per character from left to right. It does not join Arabic letters,
place Hindi vowels or order Hebrew, and the Noto Sans it is given has Latin, Greek and Cyrillic
only. The engine already does all of that with HarfBuzz and ICU, so the editor uses both:

- Words made only of Latin (including Vietnamese), Greek, Cyrillic and icons are drawn by ImGui
  with Noto Sans.
- All other words are shaped by the engine's `HostText`, kept as pictures in a texture and drawn
  into the control. `Ui` has one method for each kind of control and decides for each word.
- Rows, paragraphs, headings and tips follow the reading direction of the language. The panels
  keep their places, as in the engine.

The alternatives, with the sizes measured for them:

| Way | Outcome |
|---|---|
| Custom glyphs in ImGui's own font texture | Rejected. That texture is locked while a frame is being drawn, and imgui-java does not say where a glyph went. |
| The engine's pixel fonts for Chinese, Japanese and Korean | Rejected. Nothing to download, but rough and too small at window size. |
| The computer's own fonts | Rejected. Text would look and measure differently on every computer. |
| All of Noto Sans CJK Medium | Rejected at 18.4 MB. The engine's own JAR is 36.7 MB. |
| Only the characters in today's translations | Rejected. 0.8 MB, but out of date with every new translation, and useless for names people type. |
| Everyday characters of each language, plus today's translations | Chosen: 4.0 MB, 3 MB in the download. |

Hebrew needed two more files of 27 KB. Arabic, Hindi, Bengali and Thai use the fonts in the
engine's JAR. `scripts/make-cjk-font.py` makes the Chinese, Japanese and Korean font again.

Words live in the engine's catalogue, most of them in `i18n/source/desktop-editor.arb`.
`TestDesktopWording` fails when a word is written into the code, when a key is missing from the
engine, and when a translation has a character without a font.

## How files are chosen

The file windows come from Native File Dialog Extended, through the module LWJGL has for it. It uses the
system's own windows on Windows and macOS, and on Linux the ones the desktop offers through its portal.
The module is 44 KB, and its library is 32 KB on Linux, 64 KB on Windows and 8 KB on macOS.

A window runs on a thread of its own, so the editor goes on drawing behind it; macOS wants it on the main
thread, so there the editor stands still. When a window fails to open twice in a row, the editor uses its
own pages for the rest of the session.

The module can also open GTK's window on Linux. That needs GTK 3 on the computer, and the portal does not,
so the portal it is.

The panel layout, whether the list of sprites is shown, and the folders used last are kept in
`saves/editor-hub/desktop.json`. Delete it to start afresh.

## Offscreen visual checks

`TestEditorPolishS1Pictures`, `TestEditorPolishS2Pictures` and
`TestEditorPolishS3KPictures` enter the production editor with GHZ1, EHZ1 and AIZ1,
then capture both desktop and HUD libraries, placed sprites, ghosts, gizmos and
Rings mode. They compare placed-monitor pixels against the ROM art separately
from the picker. Use the engine's queued Maven wrapper with `DISPLAY` and
`WAYLAND_DISPLAY` unset, `-Dopenggf.editor.polishPictures=true`,
`-Dopenggf.headless.gl=surfaceless-egl`, `-DforkCount=1`, `-DreuseForks=false` and
absolute `sonic1.rom.path`, `sonic2.rom.path`, `s3k.rom.path` properties. A fresh
JVM per ROM prevents palette-publication state from contaminating the pictures.
Outputs are under `target/editor-polish/`; archive reviewed evidence outside the
repositories. Without the opt-in these picture tests skip.

`TestEditorWindow` drives the tour, the panels and what waits for a file window, and
`TestEditorFault` lets a second program break and looks at what it leaves behind. `TestNativeFiles`
answers the file windows itself; it opens none.

`TestSpriteStudio`, `TestGroundPage`, `TestSpriteLibrary` and `TestStampLibrary` drive the studio
and the libraries with a pointer and keys on a real project and need no ROM. `TestLooksPage` does the
same with the pictures of Sonic 2 and needs `sonic2.rom.path`. `TestSpriteStudioPictures` takes a picture of every
studio page with `-Dopenggf.editor.studioPictures=en,de,ar`, at
`-Dopenggf.editor.studioSize=1280x720` (add `x2` for a dense screen, and commas for more sizes), into
`target/desktop-studio/`. `-Dopenggf.editor.drafts=<folder>` shows wording that is not in a
catalogue yet, from `<folder>/<language>.json`.

## Known limits

- **An internal ImGui error closes the program.** imgui-java ends the process after an internal
  ImGui assertion, and Java cannot catch it. Unsaved work in a project or a Stageplay scene is kept
  first. Changes to a game's own level that is not in a project are not.
- **Tried in a real window on Linux only,** with Wayland and with X11. Windows and macOS are untested.
- **Route tapes are not here yet.** The engine's own editor has a route tape timeline; the
  Workspaces menu leaves it out until this editor can show one.
- **The Sprite Studio needs a mouse and keyboard.** The engine's own studio also works with a
  controller.
- **Some words stay English.** The names of the games' own objects come from the engine, which
  has them in English only.
- **No native image.** The editor runs on the JVM. The engine's GraalVM build has not been
  adapted to include it.

## Licence

GPL-3.0, the same as OpenGGF; see [LICENSE](LICENSE). Bundled third-party components:

| Component | Licence |
|---|---|
| [imgui-java](https://github.com/SpaiR/imgui-java), including Dear ImGui | MIT |
| [LWJGL](https://www.lwjgl.org) (its file window module) | BSD 3-Clause |
| [Native File Dialog Extended](https://github.com/btzy/nativefiledialog-extended), inside that module | zlib |
| [Noto Sans](https://github.com/notofonts/latin-greek-cyrillic) (`fonts/editor/NotoSans-*.ttf`) | SIL Open Font License 1.1, see `NotoSans-LICENSE.txt` |
| [Noto Sans CJK](https://github.com/notofonts/noto-cjk) (`fonts/editor/NotoSansCJK-Medium-subset.otf`, everyday characters only) | SIL Open Font License 1.1, see `NotoSansCJK-LICENSE.txt` |
| [Noto Sans Hebrew](https://github.com/notofonts/hebrew) (`fonts/editor/NotoSansHebrew-*.ttf`) | SIL Open Font License 1.1, see `NotoSansHebrew-LICENSE.txt` |
| [Lucide](https://lucide.dev) icons (`fonts/editor/lucide.ttf`) | ISC, see `lucide-LICENSE.txt` |

OpenGGF and this editor are independent fan projects with no affiliation with Sega. No
game data is included.
