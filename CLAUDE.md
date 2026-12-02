# UmbraNote

Android notes app in the style of Apple Notes. Notes are stored as Markdown and synced two ways with Google Drive.

## Stack
- Kotlin + Jetpack Compose, single activity. Package `net.umbranote`.
- AGP 9.5.3 (built-in Kotlin), Kotlin 2.4.21, Gradle 9.9.3 wrapper, Compose BOM 2026.11.01.
- compileSdk 37.1 (`release(37) { minorApiLevel = 1 }`), minSdk 29, targetSdk 37.
- Build JDK: 21. `gradle.properties` pins `org.gradle.java.home=/usr/lib/jvm/java-21-openjdk` (Arch path; change it on other machines). Gradle/AGP do not run on JDK 27.
- `local.properties` (not in git) needs `sdk.dir=<Android SDK path>`.

## Build, test, install
```
./gradlew assembleDebug
./gradlew testDebugUnitTest          # editor round trip, hidden Markdown, sync decisions
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Google Drive setup
- Uses Google Identity `AuthorizationClient` with the full `drive` scope, then calls the Drive v3 REST API directly through OkHttp (`sync/DriveApi.kt`).
- A Google Cloud project needs: Drive API enabled, an OAuth consent screen (testing mode, with the user as a test user), and an **Android** OAuth client for package `net.umbranote` with the SHA-1 of the signing key. No client ID goes in the code.
- Each machine's debug keystore has a different SHA-1. A debug build made on a new machine needs its SHA-1 added as another Android client, or it needs a shared keystore. Get the SHA-1 with: `keytool -list -v -keystore ~/.android/debug.keystore -storepass android -alias androiddebugkey`.

## Layout on Drive
```
My Drive/UmbraNote/<Notebook>/<Title>.md
My Drive/UmbraNote/attachments/<image>.jpg    (notes link to ../attachments/<name>)
```

## Code map
- `data/NoteStore.kt`: local source of truth: `files/umbra/notes/<uuid>.md`, `index.json` (notebooks, note metadata, Drive ids and versions, dirty and deleted flags), `attachments/`.
- `data/Md.kt`: Markdown helpers (title and preview, table rows, attachment refs, file names).
- `sync/SyncPass.kt`: one sync pass (pure logic over `NoteStore` + the `Drive` interface in `sync/Drive.kt`; `sync/DriveApi.kt` is the real Google client). `sync/SyncEngine.kt` decides when passes run and holds the token. One pass reconciles folders to notebooks, then files to notes, matched by Drive file id and version. Remote changes are detected by `md5Checksum`, not `version` (Drive bumps `version` on its own after uploads, which used to create a conflict on every edit). If a note's content changed on both sides, both are kept (the Drive copy becomes "<title> (conflict)"). Runs on app start and stop, ~2 s after leaving an edited note, 2 min after the last edit, and on pull-to-refresh. A new request never cancels a running pass; it queues one more pass after it. The pull-to-refresh spinner shows only for user pulls; background syncs show in the header icon (spinning while running, dotted cloud while local changes are pending).
- `ui/EditorState.kt`: the note as blocks (Text, Check, Image, Table) and back to Markdown. The tests in `app/src/test` guard the round trip.
- `ui/Editor.kt`: block composables, Markdown styling (`MarkdownLook`: hides `#`, `>`, `**`, `*`, `_`, `~~`, backticks on screen via an offset mapping; the stored text keeps them), animated checkbox.
- Format buttons with no selection set a pending style that wraps the next typed text (`EditorState.applyPending`); `app/src/test/.../HiddenMarkdownTest.kt` covers the mapping and these edits.
- `ui/MainScreen.kt`: layered layout over a `Backdrop`. Front: the editor as a mostly opaque "paper" sheet. Behind it: a frosted shell holding the note list; showing the list slides the sheet aside to uncover it. Back-most: the notebooks window (solid, full left edge), uncovered by sliding everything right. Animation progress is clamped to 0..1 (spring overshoot once caused negative corner radii and crashes).
- `ui/Glass.kt`: `Backdrop` (soft glows plus grain) and `Modifier.glass` (outer shadow, tint, sheen, grain, lit edge). Colours per theme are in `ui/Theme.kt` (`backdrop`, `glows`, `glass`, `glassStrong`, `paper`, `edge`, `sheen`, `shadow`). Default accent is `#4293F5`. Surfaces are square (`PaneShape`); things you pick (notes, notebooks, settings choices) use `OptionShape` (8dp). A selected note is a solid card with a soft drop shadow: white on light themes, the theme's darkest colour on dark ones. The editor pane's top-left edge carries a white highlight (`glass(highlight = 1f)`); its line fades to 15% while the note list is hidden (`edgeAlpha`, driven by the list's progress). The list slide uses `sheetSpring()` (critically damped, no bounce); its progress is read only in layout/draw lambdas so the slide doesn't recompose. On wide screens the note is laid out once at its target width when the list is toggled and slides with the pane's left edge (re-wrapping text and pictures every frame was what dropped frames). The backdrop, the list shell and the list sit in cached GPU layers (`Modifier.cachedLayer`). Measured on the Fold7 inner screen (6 toggles): debug build ~24 skipped vsyncs, release build 3-5; debug builds run noticeably slower than release. Cover screen, debug: landscape (960dp, so the wide layout) 5, upright (narrow layout, the note slides) ~10, worst app frame ~11 ms; most of the remaining upright "skips" are 16.6 ms gaps at the start and end of the slide, which look like the display switching refresh rate, not app work. The note list stays composed while hidden (alpha 0, which the GPU skips; `swallowTouches` stops taps falling through to it): composing it on show and disposing it on hide each cost a long frame per toggle. Pictures on the clipboard paste via a format-bar button that appears when the clip holds an image, or Ctrl+V; the long-press text menu adds "Paste image" when the clip holds one (`appendTextContextMenuComponents`, foundation's new context menu, on by default and used by the legacy fields too). The keyboard's clipboard panel and image keyboards work through `ui/KeyboardImages.kt`: the legacy `TextFieldValue` fields refuse `commitContent` and don't support `contentReceiver`, so `InterceptPlatformTextInput` wraps their keyboard connection to accept `image/*` and import what arrives. Fonts: Nunito and EB Garamond (variable TTFs in `res/font`, OFL licences in `assets/licenses`); the choice drives all Material text styles via `typographyIn()` in `ui/Theme.kt`, so switching restyles the whole app at once.
- Checklist nesting: `EBlock.Check.depth`, written back with the note's own indent width (`EditorState.indentUnit`: smallest checklist indent in the file, default 2 spaces). Enter keeps the depth; Enter on an empty nested item and Backspace at the start of one step out a level; `EditorState.indent()` (Tab/Shift+Tab) nests at most one level below the item above.
- Editor taps on blank page (margins, gaps, below the text) place the cursor at the nearest text and show the keyboard (`NoteEditor.tapAt`).
- `ui/MarkdownLook.kt`: the visual transformation that styles Markdown and hides its markers.
- `ui/Design.kt`: shared spacing (`Gap`), shapes (`PaneShape`, `OptionShape`) and springs (`panelSpring`, `sheetSpring`).
- `ui/Common.kt`: pieces used by several screens (`ComposeButton`, `NoteActionsMenu`, `friendlyDate`). `ui/SyncIcon.kt`: the header sync indicator.
- `ui/NoteList.kt`, `ui/NotebookPanel.kt`, `ui/EditorPane.kt`, `ui/SettingsSheet.kt`.
- Deleting notes: swiping a row left slides it open onto a red Delete button (`NoteRow`, `DeleteBehind`); it never deletes on its own. One row is open at a time (`ui/SwipeOpen.kt`); a touch anywhere but its Delete button closes it and does nothing else (`closeOnTouchOutside` on the screen's outer box). While sliding, the note is a glass card faded in with the slide, and the row's fixed outline carries a top-left stroke (white on dark themes, faint black on light). Closing uses a softer spring (`CloseSpring`); a release after a rightward pull is bounded at rest so the overshoot can't flash the Delete side.
- Pinning: front matter in the note file (`---\npinned: true\n---\n`; other front matter lines are kept). `Md.split/body/isPinned/withPinned`. `NoteStore.read` is the whole file (what goes to Drive); `body` is the text without front matter (editor, list, search); `write(id, body)` keeps the file's front matter; `setPinned` rewrites only the front matter and sets `pinDirty`, not `dirty`/`modified`. Swipe a row right past halfway (or Pin/Unpin in the note menus) to toggle; settling back is fenced at rest so it can't flash the other side's button. Pinned notes sort first; the list splits into "Pinned"/"Notes".
- Note list order and sections: `data/NoteGroups.kt` (`arrangeNotes`, pure, tested in `NoteGroupsTest`): pinned first under "Pinned", then by `Prefs.sort` (Date Edited / Date Created / Title) with date sections when `Prefs.groupByDate` (Today, Yesterday, Previous 7 Days, Previous 30 Days, months of this year, earlier years); Title sort is one A-Z block ("Notes" when pins sit above). Sort menu: `SortButton` in the list header; rows show the date the list is sorted by.
- Sync merges front matter separately from text (`SyncPass.merge`): `NoteMeta.syncedBody` is a hash of the text at the last sync, so a Drive change that only touched the front matter isn't an edit. A pin on one side and a text edit on the other never make a conflict copy; only text edited differently on both sides does. Pin clash: a pin changed on this device since the last sync wins. Pins from before (a Drive `appProperties` value) are moved into the file and the property cleared (`movePinIntoFile`).
- Undo: `MainViewModel.deleteNote` keeps each deleted note (`undoable`) and holds off the sync for `UNDO_WINDOW_MS`; `ui/UndoBar.kt` shows "Note deleted · Undo", counting repeat deletes. `NoteStore.restoreNote` puts a note back: as it was if sync hasn't run, or unlinked as a new Drive file if it has (sync tests cover both).
- Checklist items: swipe right to nest under the item above, left to un-nest (`nestSwipe` in `ui/Editor.kt`, limits from `EditorState.canIndent`).
- Tests: `app/src/test/.../sync/SyncPassTest.kt` runs `SyncPass` against `FakeDrive` (in-memory Drive with `remote…` helpers for changes made on another device). Any change to sync logic gets a test there: set up both sides, run a pass, check both sides.
- Conventions: screens talk to `MainViewModel`, never to `NoteStore`/`SyncEngine` directly. Index changes go through `NoteStore` methods (`updateNote`, `updateNotebook`, ...), not hand-built `Index.copy(...)` in callers. Colours come from `LocalUmbra` (`c.danger` for destructive actions), not inline hex.

## Status
- Working on a real device: notes and pictures sync from phone to Drive.
- Checked on the real Drive (2026-12-02): edits from other devices reach the phone; pins sync between devices.
- Known gaps: text fields use the deprecated `TextFieldValue` `BasicTextField` API (it still works); sync runs in-process (no WorkManager).
