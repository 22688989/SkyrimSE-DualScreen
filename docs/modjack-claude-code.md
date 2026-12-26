# Moving ModJack to Claude Code

How to move your work on ModJack from this chat to Claude Code, and what to do first once you're there. December 20, 2026.

## What carries over

Everything a new session needs is in your fork, on the `modjack` branch. Nothing depends on this chat anymore except the signing key file.

| What | Where |
|---|---|
| The app's code and its history | Your public fork, `22688989/SkyrimSE-DualScreen` |
| Rules every session reads by itself | `AGENTS.md`. Claude Code finds it through `CLAUDE.md`, which only points to it |
| Status, decisions, problems, next steps, test list | `docs/modjack-plan.md` |
| How ModJack works, file locations, solving problems | `docs/modjack.md` |
| Test, build-watch and Word scripts | `tools/modjack/` |
| APK builds | `22688989/SkyrimSE-DualScreen-private`, public since December 26, 2026 so its builds are free |
| Signing key | The secret `FORK_KEYSTORE` in both repositories, and the file `FORK_KEYSTORE.txt` you got in this chat |

What doesn't carry over: the chat itself, the photos you sent and the old patch files (v1 to v6). The fork replaces the patches, and what the photos showed is in the plan.

Your personal instructions for Claude may not carry over either. I found nothing in Anthropic's documentation that says cloud sessions read them. In the first Claude Code session, on December 20, 2026, they were loaded, but that isn't documented, so it could change. The rules that matter for ModJack are in `AGENTS.md`. For the rest, the environment's setup script can write your instructions to `~/.claude/CLAUDE.md`, which is documented. Don't put personal ones in the repository, because the fork is public.

## Before you move

1. **Save** `FORK_KEYSTORE.txt` **somewhere safe**, such as your password manager. GitHub never shows a stored secret again. Without the key, every later build needs an uninstall, which deletes your lists. Never paste its text into a chat.
2. Install the current APK (commit `370d6e0`) over the app on your Thor, if you haven't yet: <https://github.com/22688989/SkyrimSE-DualScreen-private/actions/runs/50708465164>

## Set up Claude Code

You do this once. It works on claude.ai/code or in the Code tab of the Claude app on your phone.

1. Open <https://claude.ai/code> and sign in with the same Claude account.

2. Connect GitHub if it asks. A private repository only shows up if the Claude GitHub App may use it: <https://github.com/apps/claude/installations/new>

3. Optional: in the environment settings, keep Network access on Limited with Allow package managers checked, and add the two domains below. This chat couldn't reach Nexus, so real Nexus answers were never checked outside your Thor.

   - `api.nexusmods.com`
   - `authored-files.wabbajack.org`

4. Start a session with **both** repositories: `SkyrimSE-DualScreen` first, then `SkyrimSE-DualScreen-private`. Without the second one, Claude can't build your APK.

5. Set the branch to `modjack` for both. The default, `main`, is the original app without ModJack and without `AGENTS.md`.

## The first message

Paste this into the first session. It only checks the setup and changes nothing.

> Read AGENTS.md, docs/modjack-plan.md and docs/modjack.md on the modjack branch. Run tools/modjack/test.sh. Check that you can push to both 22688989/SkyrimSE-DualScreen and 22688989/SkyrimSE-DualScreen-private, without pushing anything. Then tell me in a few sentences where the project stands, what the next step is, and whether anything is missing. Don't change any code yet.

The setup is right when Claude reports 94 passing tests, names commit `370d6e0` as the latest app build and gives the A Dragonborn's Fate test as the next step.

## Working from then on

Start a new session for each problem or feature. Short sessions stay accurate, and the plan carries the project's memory from one to the next.

| You want to | Say something like |
|---|---|
| Report a test | "Tests 2 to 6 in docs/modjack-plan.md worked, 7 failed. Update the plan, then find the cause of 7." Add the photo and what you did just before |
| Report a crash | "Extended crashes after the Bethesda logo. WINE LOG was on." Add the report zip from your Download folder |
| Add a feature | "I want ... Check the plan for conflicts, tell me how you'd do it, then wait for my OK." |
| Get an APK | "Push to both repositories, wait for the build in SkyrimSE-DualScreen-private and give me the link." |
| Finish a session | "Update docs/modjack-plan.md with what we did, and commit it." |
| Get Word files | "Make Word files of docs/modjack.md and docs/modjack-plan.md." |

I couldn't confirm in Anthropic's documentation which file types a cloud session accepts. If the report zip can't be attached, extract it and paste `setup.txt` and the end of the Wine log.

## Next steps in order

1. Save the signing key file.
2. Set up Claude Code and send the first message.
3. Install A Dragonborn's Fate again, with the same storage choice as before.
4. Start a new game with A Dragonborn's Fate Extended and go through tests 2 to 10 in the plan.
5. Report the results in a new session. Claude fixes what failed, one problem at a time.
6. Test a small Nexus collection, then Keizaal, then Tuxborn Low Only.
7. When you're happy with it, have `modjack` merged into your fork's `main`.
8. Decide whether to offer it to Plus-Cloud.

Steps 5 to 8 are described in full in the plan.

## If something goes wrong

| Problem | What to do |
|---|---|
| Claude doesn't know ModJack | The session is on `main`. Switch to `modjack` or start again |
| The private repository isn't listed | Give the Claude GitHub App access to it, see step 2 of the setup |
| Claude pushed to a branch of its own and nothing built | Say: "Put this on modjack in both repositories, as AGENTS.md says." |
| No APK under Artifacts | The repository has no `FORK_KEYSTORE` secret, or the build stopped before the upload. Your APK is in `SkyrimSE-DualScreen-private` |
| Android refuses the update | Don't uninstall. Send the exact message and have the build's fingerprint checked |

## Sources

- <https://code.claude.com/docs/en/web-quickstart>
- <https://code.claude.com/docs/en/cloud-environments>
- <https://code.claude.com/docs/en/mobile>
