# ModJack project plan

Where ModJack stands, why it's built this way, and what comes next. Update this page with every change. How to use the app is in the [ModJack reference](modjack.md), and the rules for working on it are in [AGENTS.md](../AGENTS.md). How to set up Claude Code for it is in [Moving ModJack to Claude Code](modjack-claude-code.md).

Last updated December 26, 2026. `modjack` is built on Plus-Cloud's 1.1.0 (`1de35fe`). The owner tested `1.1.0-mj.25-73cb3ac`: with A Dragonborn's Fate on, the bottom screen works, Community Shaders reported 3450 failed shaders and SKSE's log gave a false notice for `msdia140.dll`; in plain Skyrim the bottom screen's map, inventory and the rest still don't work. This commit adds the shader compiler, IGNORE HELPER DLLS and both gear menus sorted by category; its build is the next one to test.

## Goal

Play Wabbajack modlists and Nexus collections on an AYN Thor Max inside the SkyrimSE-DualScreen app, with no PC, Mod Organizer or DroidDeck involved in installing or playing them. Later, offer the result to the original project.

## Where it stands

| Part | State |
|---|---|
| Public fork, branch `modjack` | Built on Plus-Cloud 1.1.0. Commit `73cb3ac` builds and passes its tests; the commit after it is waiting for its build |
| APK `1.1.0-mj.25-73cb3ac` | Built and signed with the fork's key. [Download from the private repository](https://github.com/22688989/SkyrimSE-DualScreen-private/actions/runs/51616758289), kept until March 24, 2027 |
| Original app | Plus-Cloud 1.1.0 (December 23, 2026) is the base. How to rebuild on the next release: [Rebuilding ModJack on a new Plus-Cloud release](modjack-rebase.md) |
| catmona's fork | Its fixes are in, four of them as Plus-Cloud's own versions since 1.1.0. Nothing newer than November 25, 2026 |
| On the Thor | Unmodded Skyrim reaches the main menu. A Dragonborn's Fate plays with SKSE and the bottom screen works with it (December 25, 2026, mj.25); Community Shaders couldn't build its shaders |
| The list right now | A Dragonborn's Fate is installed (Extended profile) |

## What has been built

| Area | What it does |
|---|---|
| Wabbajack lists | Gallery with search and filters, `.wabbajack` files and links, install, update, check, repair, profiles, optional mods, crash logs |
| Nexus collections | Search, links, optional mods, installer choices, patches, conflict rules, load order, updates |
| Lists from a PC | Move or copy a finished Mod Organizer folder into the app |
| Storage | Downloads on internal storage, SD card or a chosen folder. Installed mods on internal storage |
| Downloads | Pause, resume, speed limit, several files at once, hash checks, notification |
| Screens | MODJACK tab, list details on the top screen, time left, speed, files and log |
| SKSE | Found in any folder of a list. Can also be installed from setup or the launcher, for lists without their own |
| Console | Optional CONSOLE tab with common commands |
| Keyboard | Capitals and symbols reach the game. ON-SCREEN KEYBOARD under ⚙ > GAME was removed on the owner's request; TYPE in the keyboard and mouse panel does the same |
| Keyboard and mouse | A keyboard button next to the gear on the bottom screen opens KEYBOARD AND MOUSE: keys, sticky Shift, Ctrl and Alt, typing, a touchpad, scrolling and both mouse buttons, sent through the engine's X server. For mod windows such as Community Shaders' menu or OAR's editor. It measures the space it gets: keys and touchpad on one tab when they fit, otherwise KEYS, MOUSE and NUMBERS tabs. The Thor's bottom screen is 3.92 inches, 1080 by 1240 pixels; the size Android gives the app there isn't known, so it isn't hard-coded |
| Build versions | GitHub builds get the version `1.1.0-mj.<run number>-<commit>`, from `GITHUB_RUN_NUMBER` and `GITHUB_SHA`. The artifact is `ModJack-<version>` and the APK inside `ModJack-<version>.apk`; the start screen, Android's app info and problem reports show the same. Each repository counts its own runs, so the same commit gets a different number in each; the owner's APK has the number from `SkyrimSE-DualScreen-private`. `versionCode` is Plus-Cloud's 118, so every build installs over the last. A local build stays `1.1.0` |
| Keyboard button switch | ⚙ > KEYBOARD AND MOUSE (On by default) hides or shows the keyboard button next to the gear |
| Jackify's fixes | Folders some mods can't make under Wine, mods known not to work, display settings, and Community Shaders' shader compiler: Mozilla's fxc2 `d3dcompiler_47.dll` in the engine's system32 and syswow64 before every start, checked against Jackify's SHA-256, with `d3dcompiler_47=n,b` |
| IGNORE HELPER DLLS | ⚙ > TROUBLESHOOTING, On by default. SKSE's log lines for DLLs with none of SKSE's entry points (Crash Logger's `msdia140.dll`) give no MOD DIDN'T LOAD notice; real plugin problems still do |
| Gear menus | Both sorted by category, launcher and in game; ADVANCED is gone. The order is in [modjack-rebase.md](modjack-rebase.md) |
| catmona's fixes | Load order on import, `.esl` order, helper DLLs, faster launch, game-exit message, pad answers Windows dialogs, WINE LOG |
| Texture size | TEXTURE SIZE (Full, 4K, 2K, 1K) on a Wabbajack list's download page. Larger textures lose their largest sizes while they're written, also those that go into archives the list builds |
| Security | Nexus key kept encrypted. GameNative's analytics, feedback dialog and AI debug offer off. The build stops if `gradle-wrapper.jar` isn't Gradle's own |

## Decisions

| Decision | Reason |
|---|---|
| Plus-Cloud is the base (December 24, 2026) | `modjack` was rebuilt on Plus-Cloud's 1.1.0 and the fork's commits replayed on top (the owner's choice over a merge). Where both changed the same thing, Plus-Cloud's version is used: load orders and imported lists, helper DLLs, the DXSETUP search, the Steam download folder `SkyrimSE-DualScreen`, the game language (also for lists), and the way tests skip Windows. ModJack's list rules (its own plugins.txt, the author's order, unnamed plugins off) and catmona's rule that a DLL exporting SKSEPlugin_Version is never old were added on top. Four of catmona's commits had nothing left after that and dropped out: helper DLLs, the old-style test plugin, imported load orders and Windows tests. Version 1.1.0, code 118 |
| Shader compiler as Jackify does it (December 25, 2026) | The owner's choice over putting it in a list's folder only: it goes into the engine's Windows folders and applies to every start, also plain Skyrim |
| IGNORE HELPER DLLS as a switch (December 25, 2026) | The owner's choice: a switch for ignoring only DLLs that aren't SKSE plugins, under TROUBLESHOOTING. The owner didn't name a default: it is On, so the false notice is gone without changing a setting |
| Gear menus by category (December 25, 2026) | The owner's request, for both menus. Moving Plus-Cloud's rows costs conflicts at the next rebuild; the owner accepted that, and [modjack-rebase.md](modjack-rebase.md) says how to repeat it |
| Edit the dual-screen app, not run Jackify in DroidDeck | The owner's choice. Jackify is a Linux PC program that needs Steam and Protontricks |
| Build a list's game folder from links, without Mod Organizer | Nothing is copied twice and the list's own files stay unchanged |
| Installed mods on internal storage only | The original app's own test: about 225 seconds to the menu from shared storage, 38 from app storage, with 26 mods |
| Public fork is the main copy, `SkyrimSE-DualScreen-private` builds the owner's APK | The fork has to stay available for a later merge |
| APKs as build artifacts on public repositories (December 26, 2026) | The owner's choice. The free GitHub Actions minutes for private repositories ran out, and GitHub's standard machines are free for public ones, so the owner is making `SkyrimSE-DualScreen-private` public. GameNative allowed sharing its closed libraries on December 21, 2026. Releases still wait for the owner's decision (rule 2) |
| One signing key for every build | Android refuses an update signed with another key, and uninstalling deletes lists |
| Name: ModJack for Android | Chosen by the owner. DroidJack was dropped because Android spyware has that name |
| Download folder `modjack_downloads` | The owner's request: no spaces or capitals |
| SKSE offered in setup and in the launcher | The owner's request: nearly all lists need it |
| Console tab off by default | The owner's request: only there when switched on |
| Plain HTTP stays allowed | Steam's cloud saves and GameNative's Steam code can use it. List files are checked against their hash, Nexus downloads use HTTPS |
| The game engine's downloads aren't checked against a hash | GameNative publishes no hashes, and fixed ones would stop Skyrim from starting whenever GameNative updates a file. They come over HTTPS from GameNative |
| TEXTURE SIZE is chosen before installing and kept for that install | The owner's request: see it before the list installs. Changing it means deleting the list and installing again, which reuses the downloads |
| TEXTURE SIZE only for Wabbajack lists so far | Their installer writes every file itself. Collections and single mods could follow. Archives (`.bsa`) a mod ships ready-made aren't changed |
| Privacy rules in `AGENTS.md` | The owner's request: nothing about the owner in the repositories, their commits or their build logs |

## Problems found on the Thor

| Problem | Cause | State |
|---|---|---|
| "Game not installed" | Rebuilding a list's folder removed the marker file the engine looks for | Fixed, confirmed on the Thor |
| Download started as soon as a storage was tapped, no progress shown | Design mistakes in the first build | Fixed in code, the new screens aren't confirmed yet |
| A list's mods missing from MODS | Only mods installed one by one were shown | Fixed in code, not confirmed yet |
| Downloads at 4 to 5 MB/s | Not known. Suspected: DOWNLOAD SPEED was set to 5 MB/s, or the average was shown as the speed | The current speed is shown now. Check on the next download |
| Only four plugins, no SkyUI | The list's base profile has neither. SkyUI is in the Extended profile | Explained in the reference |
| "SkyUI error code 1", SKSE not running | The list keeps SKSE in a folder the installer skipped | Fixed in code, not confirmed yet |
| DynDOLOD's DLL and scripts don't match | Inferred: the same missing SKSE files | Check with the SKSE fix |
| No capitals on the on-screen keyboard | Bug in the original app: Shift never reached Skyrim | Fixed in code, not confirmed yet |
| SKSE shown as `7d ee b7 7deeb793-fe96` | Inferred: Nexus gives a storage ID instead of a file name | Fixed in code, not confirmed yet |
| SKSE couldn't be installed while a list was in use | Mistake in the first SKSE build | Fixed in code, not confirmed yet |
| Anniversary Edition content downloads again after a reinstall | With mods on, it goes into the app's storage | Not changed. The reference describes how to keep it |
| Community Shaders: "3450 shaders failed to compile" (December 25, 2026, mj.25, A Dragonborn's Fate) | Inferred: Wine's own `d3dcompiler_47.dll` lacks shader models Community Shaders uses. Jackify replaces it with Mozilla's fxc2 build for this reason (its `tool_config_service.py`) | Fixed in code, not confirmed yet |
| "msdia140.dll is made for an older Skyrim" (December 25, 2026, mj.25) | Crash Logger's helper DLL, not a plugin. SKSE logs it as "no version data", and `NotificationFeed.skseFailures` turned that into the notice | IGNORE HELPER DLLS, not confirmed yet |
| Keyboard and mouse panel: keys work, the touchpad moves no pointer, also with the mouse sent through GameNative's Windows-side handler (reported again December 21, 2026). Touch on the top screen doesn't work either, in or out of the panel. The companion's tabs and map don't work | Not known. No fork commit changes the top screen's touch handling: TouchpadView is as Plus-Cloud first committed it. The companion's tabs wait for the game plugin (SkyrimAYN.dll) to report the player, and the keyboard needs no plugin, so the plugin not reporting would explain the tabs (inferred). The Windows-side handler drops mouse events until winhandler.exe has answered | Seen in plain Skyrim without mods, so no list or mod is involved. The app copies the plugin in before every start, with mods on or off (`MainActivity.play`). The app now logs each change in the plugin link (`SkyrimAYN: link ...`: no file, no permission, waiting, live, stale, and whether a player is reported). Needs a report with WINE LOG from that build. December 25, 2026 (mj.25): with A Dragonborn's Fate on, the bottom screen works; in plain Skyrim, after loading an old save, map, inventory and the rest still don't. With a list on, the game starts through SKSE, which loads the plugin; in plain Skyrim it starts `SkyrimSE.exe` and the app's `dinput8.dll` has to load the plugin (`SkyrimEngine.configureContainer`), so that path is the suspect (inferred). Needs a plain Skyrim report with WINE LOG |

## Next steps

### 1. Finish the A Dragonborn's Fate test

1. Install the newest build, over the current app. Don't uninstall.
2. Start A Dragonborn's Fate with Wi-Fi on, so the shader compiler can be downloaded. Community Shaders should build its shaders without the "failed to compile" message, and no notice should name `msdia140.dll`.
3. Turn on WINE LOG, start plain Skyrim (PLAY WITH MODS Disabled), load a save, try the map tab and send REPORT A PROBLEM's zip.
4. Go through tests 1 to 10 below.

If it fails: turn on WINE LOG, make it happen again, tap REPORT A PROBLEM, and bring the zip and a photo to the session. The first start with SKSE may be slow or crash, because the list's SKSE plugins load for the first time.

### 2. Fix what the test shows

One problem per session and commit. Add a test for it where the code can be tested off the device.

### 3. Widen the tests, one at a time

1. A Nexus collection. Immersive & Adult (revision 104, Oct 7, 2026, 566 files, 23.5 GB, adult-tagged) and its smaller sister Immersive & Pure (revision 16, 494 files, 16.1 GB, also adult-tagged) both target Skyrim 1.7.104, per Nexus's API on Dec 21. An earlier note here said 1.6.1170; that was an older revision. Both ask for SKSE 2.3.1 (mod 30379), Address Library (32444), Engine Fixes with its preloader (17230) and powerofthree's Tweaks; Immersive & Adult adds OStim Standalone and its animation packs. Untested on the device. Immersive & Pure is the smaller first test.
2. Keizaal, a mid-sized Wabbajack list (about 39 GB download, 43 GB installed).
3. Tuxborn Low Only (140 GB download, 219 GB installed). Expect trouble: it uses Community Shaders, and the README warns that lighting overhauls can stop Skyrim from starting.

### 3b. Newer GameNative parts

The owner chose: first finish the tests on `370d6e0` with the current parts (GameNative v1.4.0, FEX 2610-gn-5, Turnip T30, DXVK 2.6.1-gplasync). After that, try newer parts one at a time, each in its own build and Thor test: FEX 2611-gn-6 first, then a newer Turnip (Gen8 V38 or v27.0.0-R1), then DXVK 3.1.1, which has no gplasync. Keep a part only if mods still work as before. A full merge of GameNative v1.4.2 isn't planned.

### 4. Clean up and merge into the fork's `main`

When stage 1 works, and the owner says so:

1. Check the original app and catmona's fork for new work and bring it in.
2. Merge `modjack` into `main` on the public fork.
3. Delete the old branches `droidjack` and `wabbajack-linked-lists` if they still exist. Everything in them is in `modjack`.
4. Keep `modjack` as the branch that builds the APK, or change the workflow's branch.

### 5. Offer it to Plus-Cloud

The owner decided: when all tests pass, offer the whole of it to Plus-Cloud. If they don't answer within 30 days, the app is spun off under a new name, in a new public repository that also publishes the APK, so updates don't wait for the original project.

Open before the spin-off: rule 2 allows the APK as a build artifact, but not as a release until the owner decides. The APK packs GameNative libraries marked "Proprietary, all rights reserved", which GameNative gave permission to share (below). The original app does publish its APK on its releases page. Ask the owner before changing rule 2.

What was found on Dec 21, 2026: Plus-Cloud's README sends players to its Releases page for the APK, but neither its README, docs nor notices mention a permission from GameNative. GameNative's README and CONTRIBUTING don't grant one either. CONTRIBUTING says public forks stay under the published licence "unless maintainers separately grant extra rights". GameNative takes questions only on its Discord (GitHub issues close themselves), and its notices name Utkarsh Dalal there as the contact. Still closed on GameNative's master: `libredirect.so` (needed on Android 15 and later for most games), `libsteambootstrap.so`, `libkgslshim.so` and the launcher helpers (`steamhost` and others). `libgamenative_drm.so` became GPL-3.0 after v1.4.0. The owner asked GameNative's developers on Discord for permission to publish the APK with those libraries. On December 21, 2026 they answered: "Hey, go ahead, thanks for checking. If you're doing it for recomps and want it to stay up to date, might be best to make a PR to GameNative!" A screenshot of that message belongs outside the repositories (privacy rule 3). That removes the licence question for the spin-off. On December 26, 2026 the owner allowed the APK as a build artifact on public repositories; a release still waits for their decision (rule 2). Their suggestion, a pull request to GameNative, is an option to weigh with the owner; it hasn't been decided.

Steps for the offer:

1. Search their issues and pull requests for Wabbajack and Mod Organizer, then open an issue that describes the idea. They have no written rule about AI, and nearly all of their own commits credit Claude as co-author.
2. Ask in what size they want it. The whole change is over 7,000 lines. The keyboard fix and catmona's fixes are useful to them on their own.
3. On a separate branch, take out the fork-only parts: `.github/workflows/build-apk.yml`, `tools/modjack`, `AGENTS.md`, `CLAUDE.md`, `docs/modjack-claude-code.md`, this page, the "Building it" paragraph in the README and the `REPO` setting in `app/build.gradle.kts` unless they want it.
4. Keep catmona's commits under her name, or leave them out if she has sent them herself.

## Tests on the Thor

Fill in the result and date after each one.

| # | Test | How to tell it works | Result |
|---|---|---|---|
| 1 | Update over the old app | Lists, sign-ins and settings are still there | Works (December 20, 2026, earlier build) |
| 2 | Old downloads are found | The folder is `modjack_downloads` and little is downloaded | |
| 3 | Top screen while downloading | Time left, speed, files and log | |
| 4 | Extended profile with SKSE | No SkyUI or DynDOLOD message, the game starts | |
| 5 | Mods are on | ⚙ > PLUGINS LOADED BY THE GAME shows up to 36 plugins with a save loaded | |
| 6 | SkyUI | The inventory is a list with columns, MOD CONFIGURATION is under System | |
| 7 | Capitals | Name the character with a capital letter, typed with TYPE in the keyboard and mouse panel | |
| 8 | Console tab | ⚙ > CONSOLE TAB on, then `tgm` | |
| 9 | Save and load | Save, quit, start again, load | |
| 10 | Longer play | 30 minutes without a crash, note the FPS | |
| 11 | SKSE from the launcher | SCRIPT EXTENDER (SKSE) says INSTALLED, and MODS shows its real name | |
| 12 | REPAIR | Finishes and the list still plays | |
| 13 | Profile change | The other profile's mods load in a new game | |
| 14 | List off | SWITCH LIST OFF brings back unmodded Skyrim | |
| 15 | Nexus collection: Immersive & Adult | Installs, shows its notes, starts. OStim scenes play, SKSE plugins it needs aren't switched off, and its hotkeys can be reached or rebound with the Thor's controls | |
| 16 | List update | Only changed files download | |
| 17 | Keizaal | Installs and starts | |
| 18 | Tuxborn Low Only | Installs and starts | |
| 19 | Nexus key encrypted | After updating, still signed in to Nexus, and a Nexus download works. After closing and opening the app, still signed in | |
| 20 | TEXTURE SIZE | 2K chosen before START DOWNLOAD. The log says textures over 2K are made smaller, CHECK reports all files fine, and the game shows no missing or purple textures | |
| 22 | Community Shaders | A Dragonborn's Fate with Wi-Fi on: no "shaders failed to compile", and the log says `shader compiler in place` | |
| 23 | IGNORE HELPER DLLS | No notice names `msdia140.dll`. With the switch Off, it comes back | |
| 24 | Gear menus | Both menus show their categories, every earlier setting is still there, and WINE LOG is under TROUBLESHOOTING | |
| 21 | Keyboard and mouse | The keyboard button next to the gear opens the panel at the main menu and in game. The key a mod names (End for Community Shaders, for example) opens its window, the pointer moves on the touchpad, LEFT CLICK presses its buttons, Esc closes it. Note which tabs the panel shows on the Thor, and whether every key is readable | |

## Known limits

- Skyrim 1.7.104 only.
- Not included: making lists, other games, Mod Organizer and PC tools, repairing the game's own files.
- Collections: no scripted (C#) installers, no `SkyrimPrefs.ini` changes.
- Textures that Wabbajack re-encodes smaller are shrunk by dropping their largest sizes, so some are bigger.
- The top screen's guide page only shows guides hosted on GitHub.
- Nexus's live answers could only be tested on the device so far, because earlier sessions couldn't reach its API.

## Loose ends

- GitHub warns that Node.js 20 and `actions/setup-java@v4` are outdated. The build works, but the action versions will need an update.
- The account's included GitHub Actions minutes for private repositories are used up (as of December 26, 2026). Until `SkyrimSE-DualScreen-private` is public, its builds don't start.
- `modjack.md` gives the test status in short. This page has the full list.
- On December 21, 2026 the owner allowed removing the `Claude-Session:` links that four commit messages from December 20 carried. The `modjack` history from `6f05c39` (then `a8393d1`) on was rewritten on both repositories, with the same files. Commit IDs from before that day's rewrite, such as `39c8adc` or `c9794b5`, now have new ones. GitHub can still show the old commits by their ID and on old build pages until it cleans them up itself.
- On December 24, 2026 `modjack` was rebuilt on Plus-Cloud's 1.1.0, so every fork commit has a new ID. Commit IDs on this page from before that day name the old history.
- ClamAV scan on December 21, 2026 (3,628,218 signatures): the APK of `1637735` (then `6662360`) and both repositories, 5,215 files, 0 infected. One Android check in it ran out of time on the APK. ModJack adds no binary files. GameNative's closed libraries can't be inspected. The environment "ModJack (SkyrimSE-DualScreen)" allows the signature server and GitHub's artifact storage for this.

## Open questions for the owner

1. Is the `FORK_KEYSTORE.txt` file saved somewhere safe outside the chat? GitHub can't show a stored secret again, and without the key every later build needs an uninstall.
2. Decided: the Nexus collection to test is Immersive & Adult, after the A Dragonborn's Fate tests. The owner wanted one with OStim and controller support. Immersive & Adult fits best (see step 3): its Pandora and BodySlide outputs come prebuilt, and its author says it works with a gamepad but hotkeys have to be rebound by the player. GTS CBC OSTIM +++ describes gamepad controls, but sits on Gate To Sovngarde (58 GB) plus a second collection and needs Pandora and ESLifier run by hand on a PC, which ModJack can't do.
3. Should this go to Plus-Cloud at all, and as one piece or in parts?
