# Rebuilding ModJack on a new Plus-Cloud release

How `modjack` is rebuilt on Plus-Cloud's `main` when Plus-Cloud releases (AGENTS.md, rule 11), and every place where the fork changes Plus-Cloud's own files, so the next rebuild can repeat the last one. Update this page in the same commit as any fork change to a Plus-Cloud file.

Last rebuild: December 24, 2026, on Plus-Cloud 1.1.0 (`1de35fe`). Last update of this page: December 25, 2026.

## The rule

Plus-Cloud's `main` is the base. The fork's commits are replayed on top of it. Where both changed the same thing, Plus-Cloud's version is taken and only what the fork adds goes back on top. The owner is asked before starting, because the rebuild rewrites history and needs a force-push to both repositories.

## Steps

1. Ask the owner, and say which Plus-Cloud release it is.
2. Fetch Plus-Cloud and keep the old tip:

   ```bash
   git fetch https://github.com/Plus-Cloud/skyrimse-dualscreen main:refs/remotes/pc/main
   git branch backup-before-<version> modjack
   git merge-base modjack pc/main
   git log --oneline <merge-base>..pc/main
   ```

3. Read every Plus-Cloud commit since the merge base, and compare it with the list below. Note where Plus-Cloud now does something the fork or catmona did.
4. Replay:

   ```bash
   git rebase pc/main
   ```

   At each stop, resolve as this page says, then `git add -A` and `GIT_EDITOR=true git rebase --continue`. A commit with nothing left after Plus-Cloud's version is taken drops out; note it.
5. Check that no conflict markers are left, that no Plus-Cloud test was removed, and that names the fork adds don't clash with new Plus-Cloud ones (1.1.0 added a `gb()` next to ModJack's, which stopped the build).
6. Run `tools/modjack/test.sh`, then the privacy search in AGENTS.md. Plus-Cloud's and catmona's addresses in their own commits are fine (privacy rule 7).
7. Push to both repositories with a lease on the old tip, only with the owner's OK. These lines rewrite the branch on GitHub, so they are commented out: remove the `#` only after reading them.

   ```bash
   # old=$(git rev-parse backup-before-<version>)
   # for r in SkyrimSE-DualScreen SkyrimSE-DualScreen-private; do git push --force-with-lease=refs/heads/modjack:$old https://github.com/22688989/$r HEAD:refs/heads/modjack; done
   ```

8. Watch both builds (`tools/modjack/watch-build.sh`). A test that fails inside Robolectric's download (`MavenArtifactFetcher`) or a 429 from Maven Central is a download problem: rerun it. On December 24, 2026 it took six attempts.
9. Update the version in `app/build.gradle.kts` (Plus-Cloud's `versionCode` and `versionName`, with the `-mj` suffix kept), the plan, this page, CHANGELOG and README, and tell the owner which fork commits dropped out.

## What was decided on December 24, 2026

| Area | Plus-Cloud's version kept | Fork's part put back on top |
|---|---|---|
| Load order (`LoadOrder.kt`) | `applyImported`, `merge`, `keepAbsent`, `legacyImported`, `isMasterFile` | A list in use has its own `plugins.txt` (`ours()` through `LinkedList`), `keepOrder`: the author's order isn't sorted, plugins the list doesn't name stay off, the old imported order isn't merged into a list's file |
| Imported mod lists (`ModManager.kt`) | Its `applyImported` calls | `linkedListInUse()` guards, the Mod Organizer and Wabbajack list section, `GameFolder.managed()` |
| Helper DLLs (`SksePlugins.kt`) | Helper DLLs aren't switched off | catmona's rule: a DLL that exports `SKSEPlugin_Version` is never old. `isHelper()` for IGNORE HELPER DLLS |
| DXSETUP search (`XAudioUtils.kt`) | `findDxSetup` | catmona's `skipDirectory` in `FileUtils.kt` and `FileUtilsPatternTest` |
| Tests that skip on Windows | `LinuxOnly.assume()` | Nothing: catmona's `assumePosixFileSystem` dropped out |
| Steam download folder | `SkyrimSE-DualScreen` | Nothing (AGENTS.md rule 7 covers only ModJack's own folders) |
| Game language | `GameLanguage.detect`, also for lists | Nothing |
| Setup (`MainActivity.kt`) | `DownloadStep` | `SkseStep` after it |
| Version (`app/build.gradle.kts`) | `versionCode` and `versionName` | The `-mj.<run>-<commit>` suffix and `REPO` |
| CHANGELOG | Plus-Cloud's release section | "Fork: ModJack for Android" above it |

catmona's commits that dropped out because Plus-Cloud's version covers them: helper DLLs (`44ae310`), its test (`abaf391`), imported load orders (`1078c1c`, its test rewritten as `LoadOrderImportTest` for Plus-Cloud's functions) and Windows tests (`2da92aa`). IDs are from before the rebuild.

## Plus-Cloud files the fork changes

Everything else the fork adds is in files of its own (`Mj*.kt`, `Nx*.kt`, `LinkedList.kt`, `ListFixes.kt`, `ModJack*.kt`, `Showcase.kt`, `SkyrimConsole.kt`, `KeysAndMouse.kt`, `KeysPad.kt`, `tools/modjack`, `.github/workflows/build-apk.yml`, the `docs/modjack*` pages, `AGENTS.md`, `CLAUDE.md`), which don't conflict.

| File | What the fork changes |
|---|---|
| `app/build.gradle.kts` | Version suffix, `REPO` from `GITHUB_REPOSITORY` |
| `AndroidManifest.xml` | ModJack's service, notification permission, nxm and `.wabbajack` links. `WAKE_LOCK` listed once |
| `IMEInputReceiver.kt` | Shift reaches Skyrim (capitals and symbols); typing for the CONSOLE tab |
| `MainViewModel.kt` | GameNative's feedback dialog and AI debug offer off |
| `XServerScreen.kt` | catmona: WINE LOG in release builds, pad answers Windows message boxes |
| `FileUtils.kt` | catmona: `skipDirectory`, shorter log |
| `BottomScreenActivity.kt` | Launcher gear menu sorted by category (below), SKSE row, IGNORE HELPER DLLS, catmona's WINE LOG |
| `CompanionScreen.kt` | In-game gear menu sorted by category (below), CONSOLE tab, keyboard and mouse panel and its switch, ON-SCREEN KEYBOARD removed |
| `BugReport.kt` | ModJack's logs in the report, catmona's log fixes, `REPO` for the issue form |
| `EngineScreens.kt` | catmona: message box handling |
| `GameFolder.kt` | `managed()` and `modded()` for lists |
| `LauncherSettings.kt` | `consoleTab`, `keysButton`, `textureSize`, `skseHelpers`, ModJack settings, catmona's `wineLog` |
| `Link.kt` | Logs each change in the plugin link (`SkyrimAYN: link ...`) |
| `LoadOrder.kt` | See the table above |
| `MainActivity.kt` | SKSE step, MODJACK start, top-screen details |
| `ModManager.kt` | See the table above; encrypted Nexus key; SKSE while a list is in use |
| `ModOverlay.kt` | Hands SKSE to lists |
| `ModsScreens.kt` | MODJACK tab, list mods in MODS and MOD LISTS |
| `NexusActivity.kt` | SKSE download, ModJack's Nexus pages |
| `NexusApi.kt` | Collections, file names from storage IDs |
| `NotificationFeed.kt` | IGNORE HELPER DLLS filter in `reportSkse` and `skseFailures(lines, isHelper)` |
| `SksePlugins.kt` | See the table above |
| `SkyrimEngine.kt` | Lists' game folders, SKSE checks, catmona's exit watch and WINE LOG, shader compiler before every start (`ListFixes.installShaderCompiler`, `dllOverrides(..., alsoNative)`) |
| `Updater.kt` | Updates from `REPO` |
| Tests: `FileUtilsPatternTest`, `ModPreloaderTest`, `SkseFailuresTest`, `SksePluginsTest` | Tests for the fork's changes, added to Plus-Cloud's files |
| `README.md`, `CHANGELOG.md`, `THIRD_PARTY_NOTICES` | The fork's sections |

## The gear menus (December 25, 2026)

The owner asked for both gear menus sorted by category. Plus-Cloud's rows are moved, not changed, so a rebuild takes Plus-Cloud's rows as they are and puts them back in this order. A row Plus-Cloud adds goes into the category that fits.

Launcher (`LauncherPage` in `BottomScreenActivity.kt`). MOD MANAGER, PLAY WITH MODS and SCRIPT EXTENDER (SKSE) stay at the top, without a heading.

| Category | Rows |
|---|---|
| GAME | LANGUAGE, SKYRIM FOLDER |
| DISPLAY | As Plus-Cloud has it |
| PERFORMANCE | PERFORMANCE STATS, FRAME GEN, LOSSLESS SCALING DLL, OVERHEAT PROTECTION (was under ADVANCED) |
| GRAPHICS | CPU translator, GRAPHICS DRIVER, IMPORT DRIVER and the note under them (were under ADVANCED) |
| DUAL SCREEN | As Plus-Cloud has it |
| ACHIEVEMENTS | As Plus-Cloud has it |
| UPDATES | As Plus-Cloud has it |
| TROUBLESHOOTING | WINE LOG (was under ADVANCED), IGNORE HELPER DLLS, REPORT A PROBLEM (was under GAME), DIAGNOSTICS |

The version line stays at the very bottom. ADVANCED is gone. Texts that named "Launcher › Advanced" now say Performance or Troubleshooting (`SkyrimEngine.kt`, `WineLog.kt`, `LauncherSettings.kt`, README).

In game (`InGameSettings` in `CompanionScreen.kt`):

| Category | Rows |
|---|---|
| GAME | QUICKSAVE, WAIT, SAVE AND QUIT TO LAUNCHER, QUIT TO LAUNCHER (were last) |
| GAME HUD | As Plus-Cloud has it |
| PERFORMANCE | As Plus-Cloud has it |
| DUAL SCREEN | Plus-Cloud's COMPANION rows, renamed to match the launcher, plus CONSOLE TAB and KEYBOARD AND MOUSE |
| ACHIEVEMENTS | As Plus-Cloud has it |
| TROUBLESHOOTING | IGNORE HELPER DLLS, REPORT A PROBLEM (was under GAME) |
| PLUGINS LOADED BY THE GAME | As Plus-Cloud has it, last |
