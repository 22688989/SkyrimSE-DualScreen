# ModJack for Android reference

ModJack is the part of this SkyrimSE-DualScreen fork that downloads, installs and plays Wabbajack lists and Nexus collections on the device. This page covers day-to-day use, where files are kept, and known behavior. The feature overview is in the README.

Applies to Skyrim Special Edition 1.7.104 and the `modjack` branch, December 25, 2026.

## Installing and updating the app

| Situation | What to do | What happens to your files |
|---|---|---|
| First time, with the official app installed | Back up your saves, uninstall the official app, then install the fork's APK | Android refuses to install over the official app, because the signing key is different |
| Every later build of the fork | Open the new APK and choose Update or Install | Lists, settings, saves and downloads stay |
| Uninstalling the fork | Only if you have to. Back up your saves first | Installed lists and everything else in the app's storage are deleted |

**Which build you have:** each build has a version like `1.1.0-mj.42-abc1234`: the app's version, the build number (higher is newer) and the commit. The download, the APK inside it, the start screen, Android's app info and problem reports all show the same one.

If Android refuses an update, note the exact message before uninstalling anything.

The build is the right one when the Mod Manager has a MODJACK tab.

## Where files are kept

| What | Where | After uninstalling |
|---|---|---|
| Downloads, INTERNAL STORAGE | `/storage/emulated/0/modjack_downloads` | Stay |
| Downloads, SD CARD | `/storage/<card ID>/modjack_downloads` | Stay |
| Downloads, ANOTHER FOLDER | The folder you picked | Stay |
| Installed lists and collections | The app's private storage. File managers can't show it | Deleted |
| Your Skyrim copy | The folder you chose in setup | Stays, unless it is inside `Android/data/com.skyrim.ayn` |
| Anniversary Edition content | Depends on how you downloaded it, see below | See below |
| Problem reports | `Download/SkyrimSE-DualScreen-report-<date>.zip` | Stay |
| Your Nexus API key | The app's private storage, encrypted with a key from Android's KeyStore | Deleted |

The download folder holds the original archives (.zip, .7z, .rar), not a playable mod folder.

### What the app sends

The app talks to Steam, Nexus Mods, Wabbajack's servers, GitHub, the download sites a list names, and GameNative's servers for the game engine. It sends no usage data. GameNative's analytics, its game feedback dialog and its AI debug offer are switched off.

### The download folder

INTERNAL STORAGE and SD CARD always use a folder named `modjack_downloads` at the top of that storage. The app picks it by itself, so that it can find the files again after a reinstall. The path is shown in small text under each choice. To decide yourself, use ANOTHER FOLDER.

The name is lowercase and has no spaces, so scripts, links and Linux tools can use it without quoting. The first builds called it `ModJack downloads`. The app renames that folder when it starts, with everything in it, and nothing is downloaded again.

An SD card needs the exFAT format for files over 4 GB. Installed mods always go to internal storage, because Skyrim loads thousands of small files too slowly from anywhere else.

### Getting a list back after a reinstall

1. Choose your Skyrim folder, and sign in to Steam and Nexus again.
2. Mod Manager > MODJACK > GET A WABBAJACK LIST, and open the same list.
3. Choose the same storage as before and press START DOWNLOAD.

The app checks the files in the folder, downloads only what is missing, and installs the list again.

## Anniversary Edition content

Skyrim downloads this content into the game folder it is running from:

| PLAY WITH MODS | Where the content goes | After uninstalling the app |
|---|---|---|
| Disabled | Your own Skyrim folder | Stays |
| Enabled | The app's private storage | Deleted, so Skyrim downloads it again |

To download it once and keep it:

1. Set PLAY WITH MODS to Disabled.
2. Start Skyrim and download the content from the Creations menu.
3. Quit, and set PLAY WITH MODS back to Enabled.

Don't download it while a list is in use. It adds content that the list wasn't built for.

## Script Extender (SKSE)

Most mods and nearly all lists need the Skyrim Script Extender. There are two ways to install it, both of which get version 2.3.1, made for Skyrim 1.7.104, from Nexus Mods:

- **In setup:** step 4 offers it once. It's optional, and NOT NOW skips it.
- **Later:** on the launcher's bottom screen, under PLAY WITH MODS, tap SCRIPT EXTENDER (SKSE).

A list that brings its own SKSE uses that one. A list without it uses the one installed here, also when it's installed while that list is in use. Play stops with a message when a list needs SKSE and there is none.

## Installing a list

1. Mod Manager > MODJACK > GET A WABBAJACK LIST, or GET A NEXUS COLLECTION.
2. Open a list. The top screen shows its picture, sizes, description, guide (when it is on GitHub) and mods. L1 and R1 change the page, up and down scroll.
3. Choose where the downloads go, and for a Wabbajack list the TEXTURE SIZE. Nothing is downloaded yet.
4. Press START DOWNLOAD.
5. When it is ready, press PLAY THIS LIST and choose a profile, then press Play.
6. Start a new game. Saves made without the list, or with another one, aren't safe to use.

Lists are sorted smallest first. SHOW: FEATURED and SIZE: FITS hide some of them, so use SEARCH when one seems to be missing. If part of the gallery didn't load, the app says so and offers TRY AGAIN.

### Wabbajack lists and Nexus collections

| | Wabbajack list | Nexus collection |
|---|---|---|
| Result | The author's whole setup, rebuilt exactly | Each mod, installed with the author's choices, patches, conflict rules and load order |
| Skyrim version | Must be made for 1.7.104 | Others can be tried, but may only partly work |
| A file that can't be downloaded | The install can't finish | It can go on without it |
| Optional mods | Mods the list has switched off can be added | Chosen before or after installing |
| Not supported | PC tools in the list | Scripted (C#) installers and `SkyrimPrefs.ini` changes |

### Texture size

TEXTURE SIZE is on a Wabbajack list's download page, before START DOWNLOAD. Each tap steps through Full, 4K, 2K and 1K.

| Choice | What happens |
|---|---|
| Full | Textures are installed as the list has them |
| 4K, 2K, 1K | Larger textures lose their largest sizes while the list installs. Nothing is re-encoded, so it's quick |

On the Thor's 6 inch screen, 2K looks much the same as larger textures and needs less memory and storage. It applies to that install: to change it, delete the list and install it again. The downloads are kept, so nothing is downloaded again. Archives that a mod ships ready-made (`.bsa`) stay as they are. Nexus collections don't have the choice yet.

### Progress

While a list downloads, the top screen shows the time left, the speed, each file and a log with times. Progress is also in the MODJACK and DOWNLOADS tabs, on the title screen and in a notification, which needs Android's permission.

PAUSE, a lost connection and a restart are all fine. CARRY ON continues where it stopped.

### Download speed

The app has no speed limit of its own. DOWNLOAD SPEED is the player's limit: each tap steps through No limit, 2, 5, 10 and 25 MB/s. If downloads are slow, check that it says No limit. When a limit is on, the progress says so.

The speed shown is for the last 30 seconds. Five files download at once by default. The log lists the speed of every finished file.

## Checking that the mods are on

1. On the launcher, MOD MANAGER shows the name of the list in use, and PLAY WITH MODS says Enabled.
2. In the game, with a save loaded, tap the gear on the bottom screen and scroll to PLUGINS LOADED BY THE GAME. This is the surest check, because the list comes from Skyrim itself. At the main menu it is still empty.

That screen shows 36 plugins at most, and leaves out the base game, its DLC and Creation Club content.

### Profiles of A Dragonborn's Fate

Which mods are loaded depends on the profile. CHANGE PROFILE on the list's page switches between them without downloading again. Start a new game after switching.

| Profile | What to expect |
|---|---|
| Base | Bug fixes. Only a few plugins, such as `unofficial skyrim special edition patch.esp`, and Skyrim's standard menus. No SkyUI |
| A Dragonborn's Fate Extended | About 40 plugins. The inventory is SkyUI's list with columns, and the pause menu has MOD CONFIGURATION under System after the cart ride |

The intro can look almost normal with both.

The MODS tab shows the mods of the list in use. MOD LISTS shows the installed lists.

## The gear menus

Both gear menus are sorted by category.

| Menu | Categories |
|---|---|
| Launcher (bottom screen, before playing) | GAME (language, Skyrim folder), DISPLAY, PERFORMANCE (stats, frame generation, Lossless Scaling, overheat protection), GRAPHICS (CPU translator, graphics driver, import driver), DUAL SCREEN, ACHIEVEMENTS, UPDATES, TROUBLESHOOTING |
| In game (the gear on the bottom screen) | GAME (quicksave, wait, quit), GAME HUD, PERFORMANCE, DUAL SCREEN (pause in menus, sounds, haptics, dimming, console tab, keyboard button), ACHIEVEMENTS, TROUBLESHOOTING, PLUGINS LOADED BY THE GAME |

TROUBLESHOOTING holds WINE LOG, IGNORE HELPER DLLS, REPORT A PROBLEM and, on the launcher, DIAGNOSTICS. WINE LOG is only on the launcher, because it applies from the next start.

**IGNORE HELPER DLLS** (On by default): some mods put DLLs into `Data/SKSE/Plugins` that aren't SKSE plugins but files another plugin loads by itself, such as Crash Logger's `msdia140.dll`. SKSE still lists them as "no version data", which used to show as "made for an older Skyrim". With the switch on, a DLL with none of SKSE's entry points gives no notice. A real plugin that fails, for example one made for an older Skyrim or one that needs a newer Address Library, still does.

## Community Shaders

Community Shaders builds its shaders when Skyrim starts, with Microsoft's shader compiler. Wine's own copy can't build them all, which shows as "3450 shaders failed to compile". Before every start the app puts Mozilla's build of that compiler (`d3dcompiler_47.dll`) into the engine's Windows folders, as Jackify does on Linux. It is downloaded once from GitHub and only used when its SHA-256 matches Jackify's. Without a connection on the first start, Skyrim starts with Wine's own copy and the app tries again next time.

The first start with Community Shaders takes longer while the shaders are built. Esc skips that.

## Console tab

An optional tab on the bottom screen for Skyrim's console. It's off by default and only there while playing.

1. In the game, tap the gear and set CONSOLE TAB to On.
2. Open the CONSOLE tab and tap a command. The app opens the console, types the command and closes the console again.

| Part | What it does |
|---|---|
| TYPE A COMMAND | Opens the keyboard for any command. The last six are kept under RECENT |
| OPEN CONSOLE | Opens or closes the console on the top screen. Use it when the two get out of step |
| ON / OFF | `tgm`, `tim`, `tcl`, `tdetect`, `tcai`, `tai`, `tfc`, `tm`. The same button switches it off again |
| GO TO | `coc qasmoke`, `coc riverwood`, `coc whiterundragonsreach` |
| CHARACTER | Gold, lockpicks, a level, carry weight, speed, all spells, `showracemenu` |
| WORLD | Noon, clear sky, all map places, map fog |

Commands that can't simply be undone need a second tap. Save before using any of them.

The app presses the keys a player would, so it can't see whether the console really opened. If nothing happens, use OPEN CONSOLE and look at the top screen.

## Keyboard and mouse

Some mods open a window of their own that wants a keyboard and mouse, such as Community Shaders' menu or Open Animation Replacer's editor. The small keyboard button next to the gear on the bottom screen opens KEYBOARD AND MOUSE. It's there from the moment the game starts, before a save is loaded. The game keeps running underneath. To hide the button, set ⚙ > KEYBOARD AND MOUSE to OFF.

The panel measures the bottom screen. When the keys and the touchpad fit together, they share the KEYS AND MOUSE tab. When they don't, KEYS and MOUSE are tabs of their own. NUMBERS always has the number keys and the numpad. On a narrow screen the F keys take two rows.

| Part | What it does |
|---|---|
| Keys | Esc, F1 to F12, the console key, Tab, Insert, Home, Page Up, Delete, End, Page Down, Backspace, Space, Enter, numpad * and the arrows. A key is down for as long as your finger is on it |
| SHIFT, CTRL, ALT | One tap holds it for the next key, two taps keep it down, a third lets go |
| TYPE | Opens the keyboard and types the text into the game, for example a character's name. It replaces ON-SCREEN KEYBOARD, which was under ⚙ > GAME |
| TOUCHPAD | Drag to move the pointer, tap to click |
| SCROLL | Drag up or down for the mouse wheel |
| LEFT CLICK, RIGHT CLICK | Down while held. Hold LEFT CLICK and drag on the pad to drag |
| NUMBERS | 1 to 0, minus and equals, and the numpad with NUM LOCK, NUM ENTER and the numpad signs. SHIFT, CTRL and ALT are there too |

Which key opens a mod's window is in that mod's description. Community Shaders: End opens its menu, Esc skips building its shaders at the start, and numpad * switches all its effects on or off. A real keyboard and mouse connected to the Thor by USB or Bluetooth should work too; the engine passes them to the game, but that isn't tested on a Thor yet.

## Lists checked for 1.7.104

Sizes are from Wabbajack's gallery, December 2026, and are the most a list needs.

| List | Download | Installed |
|---|---|---|
| A Dragonborn's Fate | 5.2 GB | 9.5 GB |
| Tuxborn Low Only | 140 GB | 219 GB |
| Tuxborn | 179 GB | 299 GB |

All three are Wabbajack lists, not Nexus collections.

## Solving problems

| Problem | Cause | What to do |
|---|---|---|
| "Game not installed" when pressing Play with a list | A bug in the first builds: rebuilding a list's folder removed the file that marks the game as installed | Update the app. Fixed on December 19, 2026 |
| A Dragonborn's Fate has no SkyUI and only four plugins | The base profile, which doesn't have it | Open the list, CHANGE PROFILE, choose Extended, and start a new game |
| "SkyUI error code 1", or DynDOLOD says its DLL and scripts don't match | The Script Extender (SKSE) isn't running. A Dragonborn's Fate keeps it in a folder named `Files Requiring Manual Install`, which earlier builds skipped | Update the app, open the list and press REPAIR. Then start a new game |
| SKSE or another mod is shown as a code, such as `7d ee b7 7deeb793-fe96` | Nexus stores some files under an ID instead of a name, and earlier builds showed that. The mod itself is installed normally | Update the app. SKSE gets its name by itself, other mods when they are downloaded again |
| "A list or collection is in use" when installing SKSE | Builds before `56dd63b` (December 20, 2026) blocked every install while a list was in use | Update the app |
| A list's mods are in LOAD ORDER but not in MODS | The first builds only showed mods installed one by one | Update the app |
| Downloads start as soon as a storage is tapped | How the first builds worked | Update the app. START DOWNLOAD now starts them |
| The downloaded mods can't be found | Installed mods are in private storage. The archives are in the download folder | Look for `modjack_downloads` at the top of each storage |
| The on-screen keyboard can't type capitals or symbols like `!` in the game, for example in a character's name | A bug in the original app: Shift never reached Skyrim | Update the app to a build from December 20, 2026 or later. The fix isn't confirmed on a Thor yet |
| Anniversary Edition content downloads again | It was downloaded with mods on, then the app was uninstalled | See Anniversary Edition content |
| Community Shaders: "3450 shaders failed to compile" | Wine's own shader compiler can't build them | Update the app and start with Wi-Fi on once, so it can get the compiler. Not yet confirmed on a Thor |
| "msdia140.dll is made for an older Skyrim" | Crash Logger's helper file, which isn't a mod. SKSE lists it anyway | Update the app. IGNORE HELPER DLLS (On) hides the notice. Nothing needs fixing |

### Reporting a problem

1. Turn on WINE LOG (launcher ⚙ > TROUBLESHOOTING) and make the problem happen again.
2. Tap REPORT A PROBLEM. It saves a zip in the Download folder.
3. Note what both screens showed and what you did just before.

Report ModJack problems to this fork, not to Plus-Cloud.

## Test status

The full test list is in the [project plan](modjack-plan.md).

| Test on an AYN Thor Max | Result |
|---|---|
| Updating over an older build | Works (December 20, 2026) |
| Skyrim without mods | Reaches the main menu (December 20, 2026) |
| A Dragonborn's Fate | Installs and reaches the intro (December 20, 2026). The base profile loads its four plugins. Extended loads, but without SKSE, which is fixed in code and not tested yet. Longer play and saving aren't confirmed yet |
| Capitals with the on-screen keyboard | Fixed in code, not tested yet |
| Console tab | Not tested yet |
| Keyboard and mouse panel | Keys work on an AYN Thor Max. The touchpad moves no pointer yet |
| Installing SKSE from setup or the launcher | Installs (December 20, 2026). Its name was shown wrong, which is fixed in code and not tested yet |
| List details on the top screen | Not tested yet |
| Nexus collections | Not tested yet |
| Large lists, such as Tuxborn | Not tested yet |
| Renaming `ModJack downloads` to `modjack_downloads` | Only in automated tests |
| TEXTURE SIZE | Only in automated tests |
| Community Shaders' shader compiler | Only in automated tests |
| IGNORE HELPER DLLS | Only in automated tests |
