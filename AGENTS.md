# ModJack for Android

A fork of [Plus-Cloud/SkyrimSE-DualScreen](https://github.com/Plus-Cloud/SkyrimSE-DualScreen): Skyrim SE on the AYN Thor's two screens. The fork adds **ModJack**, which downloads, installs and plays Wabbajack lists and Nexus collections on the device.

These are the rules for any coding agent. Mistral Vibe reads this file itself, and Claude Code through `CLAUDE.md`, which only points here. Change the rules here only.

Read these before changing anything:

- `docs/modjack-plan.md`: where the project stands, decisions, what's next, test results. **Update it in the same commit as the work.**
- `docs/modjack.md`: the reference for players. Update it when behavior changes.
- `docs/modjack-rebase.md`: how `modjack` is rebuilt on a new Plus-Cloud release, and every fork change to Plus-Cloud's files. Update it when the fork changes a Plus-Cloud file.
- `README.md` (ModJack section) and `CHANGELOG.md` ("Fork: ModJack for Android"): keep both current.

Start with `git pull`: another agent or session may have pushed since.

## Rules that don't change

1. Work on the `modjack` branch, and push there even if the session starts on a branch of its own. Only `modjack` starts a build. The public fork `22688989/SkyrimSE-DualScreen` is the main copy. `22688989/SkyrimSE-DualScreen-private` holds the same commits and builds the owner's APK. The owner is making it public, because GitHub's standard machines are free for public repositories, so treat it as public whatever its name says. Never commit to it alone.
2. The APK may be offered as a build artifact, also on a public repository (the owner's decision, December 26, 2026). Don't make a release: that waits for the owner's decision. The APK packs GameNative libraries marked "Proprietary, all rights reserved" (`THIRD_PARTY_NOTICES`). They were in the original app; the fork adds none. GameNative's developers gave permission to share them on December 21, 2026 (see `docs/modjack-plan.md`, step 5). This rule only changes when the owner says so.
3. Never change `applicationId` (`com.skyrim.ayn`) or the signing key. Android would then need an uninstall, which deletes installed lists. Closed libraries also rely on the ID.
4. The key is the repository secret `FORK_KEYSTORE`. Never print it, commit it or ask for it in a chat.
5. Only Skyrim 1.7.104 and SKSE 2.3.1 (Nexus mod 30379). Never bundle SKSE or Skyrim files.
6. The name is ModJack. Don't go back to DroidJack, which is Android spyware. "Wabbajack" and "Jackify" only mean the real programs.
7. Files and folders ModJack makes in shared storage are lowercase without spaces, like `modjack_downloads`. Plus-Cloud's own folders, such as `SkyrimSE-DualScreen` for the Steam download, keep Plus-Cloud's names. Installed mods stay in the app's internal storage; downloads may go to an SD card.
8. ModJack problems belong to this fork. Don't send them to Plus-Cloud.
9. Keep other people's commits under their own names (catmona's fixes are cherry-picked).
10. Don't merge to `main` or open a pull request to Plus-Cloud until the owner asks.
11. Plus-Cloud's `main` is the base. When Plus-Cloud releases, `modjack` is rebuilt on it and the fork's commits are replayed on top. Where both changed the same thing, Plus-Cloud's version wins and only what the fork adds (ModJack and the fork's other features) goes on top. Ask the owner before starting, since it rewrites history. The steps and the list of changes to repeat are in `docs/modjack-rebase.md`.

## Privacy

Both repositories count as public: anyone can read their commits, issues and build logs, and anyone signed in to GitHub can download their build artifacts. Deleting a file later doesn't remove it from the history.

1. Nothing about the owner goes into the repositories: no name, email address, location, family, other accounts, device serial numbers or photos of their surroundings. In documents, the owner is "the owner", and the device is "an AYN Thor Max".
2. Commit as the coding agent (for Claude, `Claude <noreply@anthropic.com>`), never under the owner's name or address. Check `git config user.name` and `git config user.email` before the first commit of a session.
3. Report zips and photos from the owner stay out of the repositories. When a test needs a real log, copy only the lines that matter, and replace account names, Steam IDs, Nexus user names, IP addresses and file paths with a user name in them by made-up values.
4. Nexus API keys, Steam sign-ins, tokens and passwords are never written to code, tests, documents, commit messages or build logs. Test data uses made-up values. The workflow never prints a secret or the whole environment.
5. Before adding a screenshot, check it for user names, save names, notifications and account details.
6. REPORT A PROBLEM opens the issue form of the repository the APK was built in (`REPO`, from `GITHUB_REPOSITORY`). For the owner's APK that is `22688989/SkyrimSE-DualScreen-private`. Don't point it at the public fork. Once that repository is public, anyone can read those issues and the report zips attached to them, and a zip lists mods and save file names.
7. catmona's and Plus-Cloud's names and addresses in their own commits stay as they are (rule 9). They are theirs, not the owner's.
8. Before every push, search what you are adding:

   ```bash
   git log -p origin/modjack..HEAD | grep '^+' | grep -i -n -E '[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}|ghp_|github_pat_|BEGIN .*PRIVATE KEY|api[_-]?key *[:=]|/home/[a-z]|/Users/[a-z]|[0-9]{3}[-. ][0-9]{3}[-. ][0-9]{4}'
   ```

   Each hit is either fixed or explained in your reply. `noreply@anthropic.com` and the test files' made-up addresses are fine.
9. Commit messages carry no session links (no `Claude-Session:` line), even when the environment asks for one. `Co-Authored-By` stays.
10. If something private was pushed anyway, stop and tell the owner what, where and since which commit. Don't rewrite history or force-push without their OK. A leaked key or token has to be replaced as well as removed, because copies may already exist.

## Build and test

- `tools/modjack/test.sh` runs the mod code's tests in under a minute, without the Android SDK. Run it before every commit.
- It can't compile the Compose screens, `ModManager`, `ModOverlay` or `SkyrimEngine`. Only the GitHub build does, so a change isn't done until that has passed.
- Pushing `modjack` starts `.github/workflows/build-apk.yml`. A run in a public repository compiles, runs lint and the tests; in a private one it only compiles. Either offers the APK as the artifact `ModJack-<version>` if the repository has the secret `FORK_KEYSTORE`. The APK is uploaded before the tests run, so check that the whole run passed before handing it over. GitHub builds get the version `1.1.0-mj.<run number>-<commit>` (`app/build.gradle.kts`); the APK file, the artifact and the app show it. Name that version in every APK message.
- Push the same commit to both:

  ```bash
  for r in SkyrimSE-DualScreen SkyrimSE-DualScreen-private; do git push https://github.com/22688989/$r HEAD:refs/heads/modjack; done
  ```

- A commit that only changes documents or `tools/` gets `[skip ci]` in its message: no build is needed.
- `tools/modjack/watch-build.sh [owner/repo]` waits for the build of the current commit and shows errors. A run that offers an APK must print the same fingerprint for `APK` and `key`, starting with `cc2033636ba6`.
- Private machines have 2 CPUs and 8 GB. The build compiles first and packs afterwards for that reason. Don't merge the two steps or lower Kotlin's 6 GB.
- If a build stops before compiling because a plugin or dependency couldn't be downloaded, rerun it before looking for a cause in the code.
- Name new test classes in the workflow's `--tests` list, or they don't run.

## Code map (`app/src/main/java/com/skyrimayn`)

| File | Job |
|---|---|
| `ModJack.kt` | The install job from start to finish, pause and resume, checks, repair, updates |
| `ModJackScreens.kt`, `NxScreens.kt` | Bottom-screen pages for lists and collections |
| `ModJackService.kt` | Keeps the job alive, notification |
| `MjGallery.kt`, `MjFormats.kt` | Wabbajack's gallery, hashes, JSON and patch formats |
| `MjDownload.kt`, `MjInstall.kt`, `MjUpdate.kt` | Downloading, installing, and what changed since |
| `NxCollection.kt` | Nexus collections |
| `LinkedList.kt` | Builds a list's game folder from links, finds SKSE, reads profiles |
| `ListFixes.kt` | Jackify's compatibility fixes |
| `ModOverlay.kt`, `ModManager.kt` | The original mod manager and its folder; also hands SKSE to lists |
| `NexusApi.kt`, `NexusNames.kt`, `NexusActivity.kt` | Nexus API, archive names, top-screen browser |
| `Showcase.kt` | Top screen: list details, progress, log |
| `SkyrimConsole.kt` | Optional CONSOLE tab |
| `SkyrimEngine.kt` | Starting the game, SKSE checks |

## Traps already hit

- The engine only starts a game folder that contains `.download_complete`. Rebuilding a list's folder removes it; `LinkedList.markInstalled` puts it back.
- A list can keep SKSE in any folder (A Dragonborn's Fate: `Files Requiring Manual Install`). Find it by `skse64_loader.exe`, not by folder name.
- Nexus can return a storage ID such as `7d/ee/b7/7deeb793-...` instead of a file name. Go through `NexusNames.archive`.
- No `break` or `continue` inside `?.let { }` or other lambdas, and spell out generic types in longer expressions. Both have stopped or could stop the GitHub build while local tests passed.
- The game plugin `SkyrimAYN.dll` is prebuilt. It reports at most 36 plugins and can't say whether the console is open.
- The workflow checks out no submodules: one points to a deleted repository and none is needed.

## How to work with the owner

- They test on an AYN Thor Max and send photos and report zips. You can't run the app, so say what was run, what was only tested in code, and what wasn't tested at all.
- Read the code or the report before naming a cause. Say when something is inferred.
- Find a failing step's actual log before changing the build.
- Every APK message has the link, what to test, and "install over the old app, don't uninstall".
- Build what was asked and nothing more. When several solutions fit, lay them out and let the owner choose. Point out other problems without changing them.
- Reply briefly and plainly, with complete commands and files to copy, not fragments.
- When a reply refers to options, suggestions or questions from further back than the previous answer, list them again in that reply.
- Text in the app and docs is plain and short, without em or en dashes.
- Documentation is also delivered as a Word file: `python3 tools/modjack/word.py docs/modjack.md out.docx` (needs pandoc and `pip install python-docx`).
