#!/usr/bin/env bash
# Writes this build's version to $GITHUB_ENV:
#   KUDARI_VERSION        what people see. A release gets kudari.version from gradle.properties
#                         (1.5.0), or the next free patch number once that is out (1.5.1, 1.5.2...).
#                         A pull request's test build gets 1.5.0-test.<run number>.
#   KUDARI_VERSION_TITLE  ", The Garage Update" from kudari.versionTitle, or empty.
#   KUDARI_TAG            the release's tag, v1.5.<run number>. It must stay in this form: apps
#                         up to 1.0.x take the update's build number from the last part of the tag,
#                         so a tag of v1.5.0 would look like build 0 and they would never update.
set -euo pipefail

property() { sed -n "s/^$1=//p" gradle.properties; }

# Reads release names on stdin and prints $1, or the patch after the newest one already out.
next_version() {
  local base="$1" line="${1%.*}" patch="${1##*.}" out
  while read -r out; do
    if [ "${out%.*}" = "$line" ] && [ "${out##*.}" -ge "$patch" ]; then patch=$(( ${out##*.} + 1 )); fi
  done < <(sed -nE 's/^Kudari v([0-9]+\.[0-9]+\.[0-9]+)(,.*)?$/\1/p')
  echo "$line.$patch"
}

base="$(property 'kudari\.version')"
title="$(property 'kudari\.versionTitle')"
[[ "$base" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "::error::kudari.version must look like 1.5.0, not '$base'"; exit 1; }

if [ "${GITHUB_EVENT_NAME:-}" = "pull_request" ]; then
  version="$base-test.$GITHUB_RUN_NUMBER"
else
  names="$(gh api "repos/$GITHUB_REPOSITORY/releases?per_page=100" --jq '.[] | select(.prerelease | not) | .name')"
  version="$(next_version "$base" <<<"$names")"
fi

{
  echo "KUDARI_VERSION=$version"
  echo "KUDARI_VERSION_TITLE=${title:+, $title}"
  echo "KUDARI_TAG=v${base%.*}.$GITHUB_RUN_NUMBER"
} | tee -a "$GITHUB_ENV"
