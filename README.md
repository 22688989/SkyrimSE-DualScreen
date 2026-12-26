# SkyrimSE-DualScreen

The Steam copy of **The Elder Scrolls V: Skyrim Special Edition** you already own, on the **AYN Thor**, as one app:

- **Top screen:** Skyrim, plus a launcher and an in-app Nexus Mods browser.
- **Bottom screen:** a companion styled like the game's own menus:
  - character, quests (with tracking), items and magic (left or right hand);
  - a live map with fast travel, a minimap, and the game's compass with its own icons;
  - a favourites quick bar;
  - Quicksave, Wait, and Save and Quit, one tap away in ⚙.
  - The game keeps running while you use the menus. You can turn on pausing in ⚙ if you want menus to work like the game's own.
  - The keyboard opens down here too (naming your character, searching Nexus), so it never covers the game.
- **Mods:** sign in to Nexus Mods, then browse, download and install inside the app. Requirements are offered and the load order is sorted for you. A **Recommended for the Thor** list installs 30 tested mods in one go.
- **One app on both screens:** Back, Home and launchers like **Cocoon** treat Skyrim as a single game, so pausing and resuming from your launcher just works.
- **12 languages:** English, Chinese (Simplified and Traditional), Japanese, Korean, Spanish, Portuguese (Brazil), French, German, Italian, Russian and Polish.

<p align="center">
  <img src="docs/screenshots/character.png" width="49%" alt="Skyrim on the top screen, the character page on the bottom screen">
  <img src="docs/screenshots/map_world.png" width="49%" alt="The world map on the bottom screen">
</p>
<p align="center">
  <img src="docs/screenshots/quests.png" width="32%" alt="Quests on the bottom screen">
  <img src="docs/screenshots/items.png" width="32%" alt="Items on the bottom screen">
  <img src="docs/screenshots/magic.png" width="32%" alt="Magic on the bottom screen">
</p>

Nothing from Skyrim is included. The game files, the map and the icons all come from your own copy.

## What you need

- An **AYN Thor**.
- **Skyrim Special Edition** on your **Steam** account (version 1.7.104, the current Steam build).
- Optional: a **Nexus Mods** account if you want mods. Free is fine for single mods. For Wabbajack lists and Nexus collections, Premium is recommended (see ModJack below).

## Install

1. Download the latest `SkyrimSE-DualScreen-x.y.z.apk` from **Releases** and install it.
2. Open the app (pick your language at the top right) and follow the three steps:
   1. allow file access;
   2. your game, one of:
      - **Download from Steam (no PC needed):** tap DOWNLOAD FROM STEAM, pick the Thor's storage or the SD card, and sign in. Skyrim (about 16 GB, plus the Anniversary Upgrade if you own it) downloads from your own account into a `SkyrimSE-DualScreen` folder. You can leave the app while it downloads, and pause and resume it.
      - **Use a copy you have:** tap SELECT FOLDER and choose your `Skyrim Special Edition` folder (the one with `SkyrimSE.exe` and `Data`), copied from your PC's `Steam/steamapps/common` or downloaded with a Steam app such as GameNative or GameHub to a folder you can open.
   3. sign in to Steam.

   It has to be the current Steam version, 1.7.104. The app checks this and tells you if it isn't.

   **Use a clean Skyrim folder.** Mods already in the folder from your PC will load, but they skip the faster boot and the Mod Manager can't remove them. Install mods inside the app instead, and remove any ENB or ReShade files (`d3d11.dll`, `dxgi.dll`).
3. Press **Play**. The bottom-screen companion works straight away; nothing else to install.

The first time, the app downloads its game engine (needs Wi-Fi and about 3 GB free) in the background while you do the steps above. The very first Play then sets up Wine for Skyrim, which takes a minute or two; later launches reach the menu in under a minute, and the loading screen shows each step. Expect a little stutter for the first few minutes of play while the shader cache fills.

After you've signed in to Steam once, you can also play offline. The app checks for new releases itself and offers them on the launcher; install updates over the old app, never uninstall first.

## Tips

- **Power** in the launcher: **Max** (60 FPS, the default), **Balanced** (40 FPS, smooth on the 120 Hz screen and noticeably cooler) or **Cool** (30 FPS, coolest and longest battery).
- **FPS limit** (launcher, or ⚙ in game): ‹ › steps through the rates that run smoothly on your screen (on the Thor: 20, 24, 30, 40, 60, 120 or Unlimited). Choose **Custom** for a slider with any value from 20 to 120.
- **Graphics › Thor** (default) is Skyrim's Low preset tuned for the Thor:
  - **on:** blood and impact decals, no rain under roofs, snow sparkles, lens flare, and smoother fade-in of distant objects and people;
  - **off:** the effects that cost the most for the least, namely ambient occlusion, god-rays, reflections, big shadow maps and TAA;
  - **no depth-of-field blur**, so distant scenery stays sharp. (Skyrim needs its depth-of-field setting on for quicksaves and autosaves to work, so the app keeps it on and removes the blur itself.)
- **Performance stats:** turn on in the launcher or the bottom screen's ⚙ to see FPS, CPU/GPU load and temperatures on the game screen. Values are white and turn red as they get worse.
- **Overheat protection** (Launcher › Performance, on by default): if the Thor stays above 95°C, Skyrim saves ("Overheat Save") and closes so it can cool down.
- **Frame generation:** copy `Lossless.dll` from your own Lossless Scaling (Steam, on your PC) to the Thor, then add it in Launcher › Performance › Lossless Scaling DLL and set Frame Gen to 2X. Expect about 90 FPS on screen from about 45 real frames, with a little extra input delay.
- **Sleep:** press the power button any time. Skyrim freezes (no CPU use, no heat) and carries on when you wake the Thor.
- **Game HUD:** hide the game's compass or health bars from the bottom screen's ⚙ if you'd rather use the companion.
- **Dim with game light** (⚙, on by default): the bottom screen darkens in dark places so it doesn't glare at night or in dungeons.
- **Back:** in game, Back opens the companion's ⚙; press it twice quickly to leave the game (both screens) and come back to it later exactly where you were. **Quit App** in the bottom launcher closes everything.
- **Something wrong?** **Report a Problem** (launcher or ⚙) saves a log bundle to `Download/` and opens a pre-filled GitHub issue to attach it to. Passwords and sign-ins are stripped from the logs.
- **Keyboard and mouse:** the small keyboard button next to ⚙ on the bottom screen opens keys (Esc, F1 to F12, End, arrows and more), a touchpad and mouse buttons, for mod windows that want them, such as Community Shaders' menu or Open Animation Replacer's editor. A real keyboard and mouse connected by USB or Bluetooth should work too (not tested on a Thor yet).
- **Mods:** Skyrim's own menu only lists Creations. Your mods are in the launcher's Mod Manager, and in ⚙ › "Mods loaded by the game".

## ModJack for Android: Wabbajack lists and Nexus collections (this fork, experimental)

ModJack for Android is this fork's way to download, install and play Wabbajack lists and Nexus collections on the device. It isn't Wabbajack or Jackify (both are PC programs) but reads the same `.wabbajack` files. Mod Organizer isn't run. File locations, known problems and test status are in the [ModJack reference](docs/modjack.md).

**What matters most for a list to work on the Thor:**

1. **Made for Skyrim 1.7.104.** The app only uses SKSE 2.3.1 and the Address Library for 1.7.104, and switches off SKSE plugins built for an older Skyrim. A list or collection made for 1.6.1170 may start with parts missing. GET A NEXUS COLLECTION and GET A WABBAJACK LIST show which version a list is for.
2. **Nothing left to build on a PC.** The app runs no PC tools: no Pandora, Nemesis or FNIS, no BodySlide, ESLifier, DynDOLOD or xEdit. A collection whose author ships those tools' results ready-made can work. Immersive & Adult does, for Pandora and BodySlide. One that asks you to run them yourself, like the GTS add-on collections, won't work fully. Collections that go on top of another collection haven't been tried.
3. **Nexus Premium.** Lists and collections have hundreds of files. Premium downloads them all by itself.
4. **Space in internal storage.** Installed mods always go there, because Skyrim reads thousands of small files from anywhere else far too slowly. The downloads can go to an SD card.
5. **TEXTURE SIZE for big lists.** 2K looks much the same on the Thor's screen and needs less memory and storage.
6. **No lighting overhauls or Community Shaders, if you can choose.** They may stop Skyrim from starting.

1. Sign in to Nexus Mods (GET MODS). Nexus Premium is recommended: with it, every file downloads by itself. Without it, Nexus asks for a press of SLOW DOWNLOAD for every file, which is hundreds of presses for most lists and collections.
2. Mod Manager > MODJACK > GET A WABBAJACK LIST. The top screen shows the open list's picture, sizes, description, guide and mods (L1/R1 changes the page, up/down scrolls). The list must be made for Skyrim 1.7.104; the app checks. Your Skyrim folder must be unmodded and have the content the list needs, often the Anniversary Edition.
3. Choose where the downloads go, then press START DOWNLOAD: internal storage, an SD card (exFAT, for files over 4 GB) or another folder. The first two use a folder named `modjack_downloads` at the top of that storage. Installed mods always go to the app's internal storage, because Skyrim loads thousands of small files too slowly from anywhere else. TEXTURE SIZE (Full, 4K, 2K, 1K) makes larger textures smaller while the list installs. Choose it here, before START DOWNLOAD: it applies to that install, and changing it later means installing the list again (the downloads are kept). It's on Wabbajack lists only for now, not on Nexus collections.
4. Wait. Progress is on the top screen (time left, speed, every file and a log), in MODJACK, in DOWNLOADS and in a notification. PAUSE, a lost connection or a restart are fine: CARRY ON continues. Don't play meanwhile; the job pauses while Skyrim runs.
5. PLAY THIS LIST, choose a profile, then Play, and start a new game.

Once the list works, its downloads in `modjack_downloads` can be deleted. Keeping it makes updates and repairs much quicker.

**Finding a list:** GET A WABBAJACK LIST can search by name, author, tag or a mod it contains, show only featured lists or those that fit, and shows each list's guide, website, contents and files that can't be downloaded at the moment. FROM A FILE installs a `.wabbajack` file. `wabbajack://` links open in the app.

**An installed list:** open it under MODJACK to change profile, put its load order back, look for an update, check and repair its files, read crash logs, or delete it. An update downloads and installs only what changed, and keeps saves, changed settings and what mods wrote. The old version stays playable until the new one is fully downloaded.

Mods the list ships switched off can be installed too (MODS THE LIST HAS OFF) and switched on under SWITCH MODS ON OR OFF.

**Nexus collections:** GET A NEXUS COLLECTION searches Nexus, or opens a pasted link; "Add collection" on the website works too. The mods are installed the way the author had them: their installer choices, file lists, patches, conflict rules, load order and INI changes. Optional mods can be chosen before or later, and updates only touch what changed. SKSE and Address Library are always the ones for Skyrim 1.7.104, and SKSE plugins for an older Skyrim are switched off, so a collection made for another version may not work fully. Mods with a scripted (C#) installer, and SkyrimPrefs.ini changes, aren't supported; NOTES in the collection's page says when that matters.

**SKSE in a list:** a list can keep SKSE in any folder for copying by hand. A Dragonborn's Fate keeps SKSE 2.3.1 for 1.7.104 in `__Files Requiring Manual Install`. The app finds it by `skse64_loader.exe`, whatever the folder is called, and puts it in place. A list without SKSE uses the one installed with SCRIPT EXTENDER.

**From Jackify:** folders some mods can't make under Wine are made for them, mods Jackify marks as not working are left out, and SSE Display Tweaks gets the launcher's resolution. Before every start, the engine gets the shader compiler Community Shaders needs (Mozilla's build of Microsoft's `d3dcompiler_47.dll`, downloaded once from GitHub and checked against Jackify's SHA-256), as Jackify sets it up.

**Not included:** making lists (Wabbajack's compiler), lists for other games or other Skyrim versions, Mod Organizer and PC tools, buying or downloading Creations, and repairing the game's own files. Steam shortcuts, Proton prefixes and Windows components, which Jackify sets up, are this app's own job already.

**Building it:** the `Build APK` workflow needs the repository secret `FORK_KEYSTORE`, a base64 debug keystore. Android only installs an update over an app signed with the same key, and uninstalling deletes your installed lists, so no APK is offered without it. With it, each run offers the APK under Artifacts, and on a public repository anyone signed in to GitHub can download it. Some of the app's libraries are GameNative's closed ones. GameNative's developers gave permission to share them on December 21, 2026. There is no release yet. Each build is named after its version, such as `ModJack-1.1.0-mj.42-abc1234`: the build number goes up with every build, and the last part is the commit. The app shows the same version on its start screen.

**Running a list well on the Thor:** the launcher's settings work for lists too. For heavy lists, try Resolution 480p or 360p with Upscaling (AMD FSR), Power › Balanced (40 FPS), Graphics › Thor and TEXTURE SIZE 2K. CPU translator is FEX by default, and Box64 is there to try if a list misbehaves. These haven't been measured with a large list yet.

**Privacy and security:** the Nexus API key is kept encrypted with Android's keystore. The app sends no usage data: GameNative's analytics, its game feedback dialog and its AI debug offer are switched off. It only talks to Steam, Nexus Mods, Wabbajack's servers, GitHub, the download sites a list names, and GameNative's servers for the game engine. List files are checked against the list's hash, and Nexus downloads use HTTPS. The shader compiler is only used when its SHA-256 matches. The build stops if Gradle's wrapper isn't Gradle's own. A ClamAV scan on December 21, 2026 (about 3.6 million signatures) found nothing in the APK or the code. GameNative's closed libraries can't be looked into.

**Status:** testing on an AYN Thor Max is under way. Updating over the old app works. Next are A Dragonborn's Fate with its Extended profile, then the Nexus collection Immersive & Adult. The full test list is in the [project plan](docs/modjack-plan.md).

**A list installed on a PC:** use ADD FROM A FOLDER with its whole install folder (`ModOrganizer.ini`, `mods`, `profiles`, `overwrite`, and its own game folder if it has one). MOVE IT IN uses up that folder; COPY IT IN needs space for both.

The list keeps its own load order, `Skyrim.ini` and `SkyrimCustom.ini`. Graphics still come from the launcher. SWITCH LIST OFF brings your own mods back. Use separate saves: a save made with a list won't load properly without it. Uninstalling the app deletes installed lists.

**Differences from Wabbajack:** PC tools in the list aren't installed. Textures that Wabbajack would shrink by re-encoding are shrunk by dropping their largest sizes instead, so some are bigger. Every other file is checked against the list's hash. Mega, LoversLab and other sites without a plain link open in the browser.

## What's inside

- **Windows runtime** from [GameNative](https://github.com/utkarshdalal/GameNative): Wine/Proton, FEX/Box64, DXVK and Turnip. This fork is based on GameNative 1.4.0, with Proton 10.0 (arm64ec), FEX 2610, DXVK 2.6.1 with gplasync and the Turnip T30 driver. Newer GameNative parts (FEX 2611, newer Turnip drivers, DXVK 3.1) will be tried one at a time, each in its own build, once the current tests pass, and kept only if mods still work as before.
- **Native Steam:** no Windows Steam runs, and saves sync with Steam Cloud.
- **`SkyrimAYN.dll`:** shares live game state with the bottom screen ([source](native/)).
- **Mod manager:** Nexus Mods API, FOMOD installers, requirements, safe uninstall with backups, automatic load order, and shareable mod lists.

**SKSE (Script Extender):** many popular mods need it, SkyUI for example. When you install a mod that needs SKSE, the mod manager tells you and installs it for you. The app and the bottom-screen companion work with or without it.

**Lighting mods:** lighting overhauls may stop Skyrim from starting. ELFX and Lightened Skyrim have been reported to hang at boot.

**Where mods go:** installed mods live in the app's own storage, where Skyrim reads them much faster (28 mods: about 45 seconds to the menu instead of nearly 4 minutes). Your Skyrim folder stays plain Skyrim. Mods installed by 1.0.2 or earlier are moved there automatically the first time 1.0.3 opens, before you can press Play. The mod list and the downloaded archives stay in `SkyrimAYN/` inside your Skyrim folder, so if you ever uninstall the app, your mods are unpacked again from those archives without downloading. To update, install the new APK over the old one; don't uninstall first.

## Tested on the Thor

- About 57–60 FPS in the open world with the default settings (Power › Max, Graphics › Thor, 720p), including with the 30-mod Recommended list. Short dips while saving are normal.
- 30 mods: about 45 seconds from Play to the main menu.
- Steam Cloud saves, offline play after the first sign-in, quicksave and autosave.
- Cocoon: launching, pausing (double Back) and resuming Skyrim on dual screen.
- Sleep with the power button mid-game, then carrying on.

## Building

`./gradlew :app:assembleModernRelease-signed` needs your own keystore in `app/keystores/keystore.properties`. The plugin and loader are built from `native/` (see `native/README.md`) and copied into `app/src/main/assets/skyrimayn/skse/`.

## Licence and credits

- This app is a fork of GameNative and, like GameNative, licensed under **GPL-3.0**. See `LICENSE` and `THIRD_PARTY_NOTICES`. The original GameNative readme is in `docs/GAMENATIVE_README.md`.
- **Skyrim** is © Bethesda Softworks. This project is not affiliated with or endorsed by Bethesda, ZeniMax, Valve, Nexus Mods or AYN.
