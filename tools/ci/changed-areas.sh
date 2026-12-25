#!/bin/sh
set -u

usage() {
  echo "usage: changed-areas.sh --pr <number>   (lists the pull request's files through gh; no number = not a PR)" >&2
  echo "       changed-areas.sh --files         (on stdin, one file per line: its path, then a tab and its old path" >&2
  echo "                                         if it was renamed)" >&2
  echo "prints totum=true|false and aerarium=true|false, the areas whose checks the change needs (ADR 248)" >&2
}

PR_FILES_JQ='.[] | [.filename, (.previous_filename // "")] | @tsv'
TAB="$(printf '\t')"

counts_as() {
  case "$1" in
    aerarium/*youtube_account.xml | tools/ci/apt-install.sh | tools/ci/install-chromium.sh)
      totum=true
      aerarium=true
      [ -n "$first_totum" ] || first_totum="$1"
      [ -n "$first_aerarium" ] || first_aerarium="$1"
      ;;
    aerarium/* | .github/workflows/aerarium.yml)
      aerarium=true
      [ -n "$first_aerarium" ] || first_aerarium="$1"
      ;;
    *)
      totum=true
      [ -n "$first_totum" ] || first_totum="$1"
      ;;
  esac
}

classify() {
  totum=false
  aerarium=false
  count=0
  lines=0
  renamed=0
  first_totum=""
  first_aerarium=""
  while IFS= read -r line; do
    case "$line" in
      *[![:space:]]*) lines=$((lines + 1)) ;;
      *) continue ;;
    esac
    path="${line%%"$TAB"*}"
    previous=""
    case "$line" in
      *"$TAB"*) previous="${line#*"$TAB"}" ;;
    esac
    [ -n "$path" ] || continue
    count=$((count + 1))
    counts_as "$path"
    if [ -n "${previous:-}" ] && [ "$previous" != "$path" ]; then
      renamed=$((renamed + 1))
      counts_as "$previous"
    fi
  done
  if [ "$totum" = false ] && [ "$aerarium" = false ] && [ "$lines" -gt 0 ]; then
    everything "$lines line(s) in $1 but no area found from them ($count named a file; the list looks malformed)"
    return
  fi
  echo "dewidebug changed-areas: $count changed file(s) in $1 ($renamed renamed, each counted under its old path too): totum=$totum (first: ${first_totum:-none}) aerarium=$aerarium (first: ${first_aerarium:-none})" >&2
  echo "totum=$totum"
  echo "aerarium=$aerarium"
}

everything() {
  echo "dewidebug changed-areas: $1, so every area's checks run" >&2
  echo "totum=true"
  echo "aerarium=true"
}

case "${1:-}" in
  --files)
    classify "the paths given"
    ;;
  --pr)
    pr="${2:-}"
    if [ -z "$pr" ]; then
      everything "not a pull request (event=${GITHUB_EVENT_NAME:-none})"
      exit 0
    fi
    if ! listing="$(gh api --paginate "repos/${GITHUB_REPOSITORY:-}/pulls/${pr}/files" --jq "$PR_FILES_JQ")"; then
      everything "the file list of pull request #$pr could not be read"
      exit 0
    fi
    files="$(printf '%s\n' "$listing" | grep -c .)"
    if [ "$files" -eq 0 ]; then
      everything "pull request #$pr lists no files"
      exit 0
    fi
    if [ "$files" -ge 3000 ]; then
      everything "pull request #$pr lists $files files, the API's cap, so the list may be partial"
      exit 0
    fi
    printf '%s\n' "$listing" | classify "pull request #$pr"
    ;;
  *)
    usage
    exit 2
    ;;
esac
