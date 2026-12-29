#!/bin/bash
# Prints what the nightly tests should test for each branch, as a JSON list for the workflow.
#
# main and dev are tested through their latest release, so that what is tested is what people download. The
# source is taken from that release's tag, because the test plugin has to match the plugin. Any other branch
# has no releases and is built.
# Usage: GH_REPO=<owner/name> tools/test-targets.sh <branch ...>
set -euo pipefail

releases=$(gh api "repos/$GH_REPO/releases?per_page=100")
targets=()
for branch in "$@"; do
    case $branch in
        main) wanted='(.prerelease | not)' ;;
        dev) wanted='.prerelease and (.tag_name | contains("-dev."))' ;;
        *)
            targets+=("$(jq -nc --arg branch "$branch" '{branch: $branch, ref: $branch, release: ""}')")
            continue
            ;;
    esac
    tag=$(jq -r "map(select((.draft | not) and $wanted)) | max_by(.published_at).tag_name // empty" <<< "$releases")
    if [ -z "$tag" ]; then
        echo "::error::$branch has no release to test" >&2
        exit 1
    fi
    targets+=("$(jq -nc --arg branch "$branch" --arg tag "$tag" \
        '{branch: $branch, ref: "refs/tags/\($tag)", release: $tag}')")
done
printf '%s\n' "${targets[@]}" | jq -sc .
