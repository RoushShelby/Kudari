#!/usr/bin/env bash
# Writes the GitHub release notes for this build to $1, split into "New features" and "Bug fixes".
# The app's built-in updater reads these sections for its update pop-up, "What's new" and
# Settings > About > Past updates.
#
# It lists every commit since the previous release tag (v1.0.*). For a commit that came from a
# pull request (its subject ends in "(#N)") it reads the pull request too:
#   - label "bug", "bugfix" or "fix", or a title starting with "Fix", "Fixes", "Fixed", "Bug" or
#     "Hotfix" (or "fix:"): listed under Bug fixes. Everything else: New features.
#   - label "internal", "docs", "chore" or "skip-release-notes", or a title starting with
#     "docs", "chore", "ci", "test", "refactor" or "build": left out.
#   - a line "Release note: <text>" in the pull request description replaces the title with
#     <text>; "Release note: none" leaves the change out.
# Commits that only touch docs, Markdown files or .github/ are left out as well.
set -euo pipefail

out="${1:?usage: release-notes.sh <output-file>}"
repo="${GITHUB_REPOSITORY:-RoushShelby/Kudari}"

prev="$(git describe --tags --abbrev=0 --match 'v1.0.*' HEAD^ 2>/dev/null || true)"
if [ -n "$prev" ]; then range="$prev..HEAD"; else range="HEAD~1..HEAD"; fi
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

  # Skip commits that change nothing a tester can see.
  visible=false
  while read -r f; do
    case "$f" in
      ""|docs/*|.github/*|*.md|LICENSE) ;;
      *) visible=true ;;
    esac
  done < <(git diff-tree --no-commit-id --name-only -r "$sha")
  $visible || continue

  title="$(git log -1 --format=%s "$sha")"
  title="${title// \[skip ci\]/}"
  labels=""
  note=""
  if [[ "$title" =~ $pr_suffix ]]; then
    pr="${BASH_REMATCH[1]}"
    if json="$(gh api "repos/$repo/pulls/$pr" 2>/dev/null)"; then
      labels="$(jq -r '[.labels[].name | ascii_downcase] | join(",")' <<<"$json")"
      note="$(jq -r '.body // ""' <<<"$json" | tr -d '\r' | sed -n 's/^[[:space:]]*[Rr]elease note:[[:space:]]*//p' | head -n1)"
    fi
    title="$(sed -E 's/[[:space:]]*\(#[0-9]+\)$//' <<<"$title")"
  fi

  lower="${title,,}"
  if [[ ",$labels," =~ $skip_labels ]] ||
     [[ "$lower" =~ $skip_titles ]] ||
     [[ "${note,,}" == "none" ]]; then
    continue
  fi
  [ -n "$note" ] && title="$note"
  # Conventional-commit prefixes read badly in the app.
  title="$(sed -E 's/^(feat|fix)(\([^)]*\))?:[[:space:]]*//I' <<<"$title")"
  title="${title^}"

  if [[ ",$labels," =~ $fix_labels ]] || [[ "$lower" =~ $fix_titles ]]; then
    fixes+=("$title")
  else
    features+=("$title")
  fi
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
