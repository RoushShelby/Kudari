#!/usr/bin/env bash
# Writes the GitHub release notes for this build to $1, split into "New features" and "Bug fixes".
# The app's built-in updater reads these sections for its update pop-up, "What's new" and
# Settings > About > Past updates.
#
# It lists every commit since the previous release tag (v1.5.400; Lite's tags have a suffix). For a commit that came from a
# pull request (its subject ends in "(#N)") it reads the pull request too:
#   - label "bug", "bugfix" or "fix", or a title starting with "Fix", "Fixes", "Fixed", "Bug" or
#     "Hotfix" (or "fix:"): listed under Bug fixes. Everything else: New features.
#   - label "internal", "docs", "chore" or "skip-release-notes", or a title starting with
#     "docs", "chore", "ci", "test", "refactor" or "build": left out.
#   - a line "Release note: <text>" in the pull request description replaces the title with
#     <text>; "Release note: none" leaves the change out. A pull request that holds several
#     changes can have several such lines: each becomes its own item, and each one that starts
#     like a fix ("Fix ...", "Fixed ...") goes under Bug fixes.
# Commits that only touch docs, Markdown files or .github/ are left out as well.
#
# Two apps share this repository, and each release lists only its own app's changes:
#   - Main app (default): changes under lite/ don't count, so a Lite-only pull request is left out.
#   - Kudari Lite (NOTES_FOR=lite, NOTES_RANGE=<from>..<to>): only changes under lite/ count, over
#     the given range. A "Lite note: <text>" line is used before "Release note:" lines, so a pull
#     request can word its Lite item separately or give Lite a note when the main app gets none.
set -euo pipefail

out="${1:?usage: release-notes.sh <output-file>}"
repo="${GITHUB_REPOSITORY:-RoushShelby/Kudari}"

notes_for="${NOTES_FOR:-app}"
if [ "$notes_for" = "lite" ]; then
  range="${NOTES_RANGE:?NOTES_RANGE is needed for Lite notes}"
else
  prev="$(git describe --tags --abbrev=0 --match 'v[0-9]*.[0-9]*.[0-9]*' --exclude '*-*' HEAD^ 2>/dev/null || true)"
  if [ -n "$prev" ]; then range="$prev..HEAD"; else range="HEAD~1..HEAD"; fi
fi
echo "Release notes for $range" >&2

features=()
fixes=()
skip_labels=',(internal|docs|chore|skip-release-notes),'
skip_titles='^(docs|chore|ci|test|tests|refactor|build)(\(.*\))?[: ]'
fix_labels=',(bug|bugfix|fix),'
fix_titles='^(fix|fixes|fixed|bug|bugfix|hotfix)([ :(]|$)'
pr_suffix='\(#([0-9]+)\)$'

while read -r sha; do
  [ -n "$sha" ] || continue

  # Skip commits that change nothing a tester of this app can see.
  visible=false
  while read -r f; do
    case "$f" in
      ""|docs/*|.github/*|*.md|LICENSE) ;;
      lite/*) [ "$notes_for" = "lite" ] && visible=true ;;
      *) [ "$notes_for" = "lite" ] || visible=true ;;
    esac
  done < <(git diff-tree --no-commit-id --name-only -r "$sha")
  $visible || continue

  title="$(git log -1 --format=%s "$sha")"
  title="${title// \[skip ci\]/}"
  labels=""
  notes=()
  if [[ "$title" =~ $pr_suffix ]]; then
    pr="${BASH_REMATCH[1]}"
    if json="$(gh api "repos/$repo/pulls/$pr" 2>/dev/null)"; then
      labels="$(jq -r '[.labels[].name | ascii_downcase] | join(",")' <<<"$json")"
      body="$(jq -r '.body // ""' <<<"$json" | tr -d '\r')"
      if [ "$notes_for" = "lite" ]; then
        mapfile -t notes < <(sed -n 's/^[[:space:]]*[Ll]ite note:[[:space:]]*//p' <<<"$body" | sed '/^[[:space:]]*$/d')
      fi
      if [ ${#notes[@]} -eq 0 ]; then
        mapfile -t notes < <(sed -n 's/^[[:space:]]*[Rr]elease note:[[:space:]]*//p' <<<"$body" | sed '/^[[:space:]]*$/d')
      fi
    fi
    title="$(sed -E 's/[[:space:]]*\(#[0-9]+\)$//' <<<"$title")"
  fi

  if [[ ",$labels," =~ $skip_labels ]] ||
     [[ "${title,,}" =~ $skip_titles ]] ||
     { [ ${#notes[@]} -gt 0 ] && [[ "${notes[0],,}" == "none" ]]; }; then
    continue
  fi
  [ ${#notes[@]} -gt 0 ] || notes=("$title")
  # A single note keeps its pull request's kind: a "Fix ..." title stays a fix.
  title_is_fix=false
  [ ${#notes[@]} -eq 1 ] && [[ "${title,,}" =~ $fix_titles ]] && title_is_fix=true

  for item in "${notes[@]}"; do
    lower="${item,,}"
    # Conventional-commit prefixes read badly in the app.
    item="$(sed -E 's/^(feat|fix)(\([^)]*\))?:[[:space:]]*//I' <<<"$item")"
    item="${item^}"
    if [[ ",$labels," =~ $fix_labels ]] || [[ "$lower" =~ $fix_titles ]] || $title_is_fix; then
      fixes+=("$item")
    else
      features+=("$item")
    fi
  done
done < <(git rev-list --no-merges --reverse "$range")

{
  if [ ${#features[@]} -gt 0 ]; then
    echo "## New features"
    printf -- '- %s\n' "${features[@]}"
    echo
  fi
  if [ ${#fixes[@]} -gt 0 ]; then
    echo "## Bug fixes"
    printf -- '- %s\n' "${fixes[@]}"
    echo
  fi
  if [ ${#features[@]} -eq 0 ] && [ ${#fixes[@]} -eq 0 ]; then
    echo "Small improvements and fixes."
  fi
} > "$out"

cat "$out" >&2
