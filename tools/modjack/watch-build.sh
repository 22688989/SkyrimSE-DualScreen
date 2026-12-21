#!/usr/bin/env bash
# Waits up to nine minutes for GitHub's build of the current commit, then shows its steps, the signature line and any error.
# Run it again while it says in_progress. Usage: watch-build.sh [owner/repo], by default the public fork.
set -uo pipefail
cd "$(dirname "$0")/../.."
repo=${1:-22688989/SkyrimSE-DualScreen}; commit=$(git rev-parse HEAD); id=; state="not started"
for _ in $(seq 1 18); do
    id=$(gh api "repos/$repo/actions/runs?head_sha=$commit" --jq '.workflow_runs[0].id // empty')
    [ -n "$id" ] && state=$(gh api "repos/$repo/actions/runs/$id" --jq '.status + " " + (.conclusion // "")')
    case "$state" in completed*) break;; esac
    sleep 30
done
echo "$state  https://github.com/$repo/actions/runs/$id"
[ -n "$id" ] || exit 1
gh api "repos/$repo/actions/runs/$id/jobs" --jq '.jobs[].steps[] | "  \(.name): \(.conclusion // .status)"'
case "$state" in
    completed*) gh run view "$id" -R "$repo" --log 2>/dev/null | cut -f3- | grep -E "APK: [0-9a-f]|^Version: |^\S+ e: |What went wrong|FAILED|OutOfMemory" -A2 | cut -c1-300 | head -60
        gh api "repos/$repo/actions/runs/$id/artifacts" --jq '.artifacts[] | "artifact: \(.name), kept until \(.expires_at)"';;
esac
case "$state" in "completed success"*) exit 0;; *) exit 1;; esac
