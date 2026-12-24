#!/usr/bin/env bash
set -euo pipefail

repo="${TOTUM_REPO:-dewijones92/totum}"
root="$(git rev-parse --show-toplevel)"
file="$root/.github/rulesets/main.json"
dry_run=false
case "${1:-}" in
  "") ;;
  --dry-run) dry_run=true ;;
  *)
    echo "usage: tools/ci/apply-ruleset.sh [--dry-run]" >&2
    echo "applies .github/rulesets/main.json and the merge settings to $repo (ADR 248); --dry-run only reads" >&2
    echo "a new required check: apply it once the workflow that reports it is on main. A renamed one: apply it from the" >&2
    echo "branch of the PR that renames it, just before that PR merges. It then lists the open PRs whose head commit lacks" >&2
    echo "a run of a required check: push to, or close and reopen, each" >&2
    exit 2
    ;;
esac

name="$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["name"])' "$file")"
echo "ruleset file .github/rulesets/main.json: name='$name' repo=$repo dry_run=$dry_run"

ruleset_summary='"ruleset \(.id) \(.name | @json): enforcement=\(.enforcement) target=\(.target) rules=\([.rules[].type] | join(",")) required_checks=\([.rules[] | select(.type == "required_status_checks") | .parameters.required_status_checks[].context] | join(" + ")) bypass_actors=\(.bypass_actors // [] | length)"'
settings_summary='"merge settings: merge_commit=\(.allow_merge_commit) squash=\(.allow_squash_merge) rebase=\(.allow_rebase_merge) delete_branch_on_merge=\(.delete_branch_on_merge) merge_title=\(.merge_commit_title) merge_message=\(.merge_commit_message) squash_title=\(.squash_merge_commit_title) squash_message=\(.squash_merge_commit_message)"'

required_contexts() {
  python3 -c '
import json, sys
for rule in json.load(open(sys.argv[1]))["rules"]:
    if rule["type"] == "required_status_checks":
        for check in rule["parameters"]["required_status_checks"]:
            print(check["context"])
' "$file"
}

open_prs_missing_checks() {
  local contexts prs waiting=0 number sha title runs statuses context missing
  contexts="$(required_contexts)"
  if ! prs="$(gh api --paginate "repos/$repo/pulls?state=open" --jq '.[] | [.number, .head.sha, .title] | @tsv')"; then
    echo "⚠️ could not list the open pull requests of $repo, so none was checked for missing required checks" >&2
    return 0
  fi
  echo "open pull requests: $(grep -c . <<<"$prs" || true); required checks: $(paste -sd';' <<<"$contexts")"
  while IFS=$'\t' read -r number sha title; do
    [ -n "$number" ] || continue
    if ! runs="$(gh api --paginate "repos/$repo/commits/$sha/check-runs" --jq '.check_runs[].name')"; then
      echo "⚠️ PR #$number ($title): its check runs could not be read, so it may wait for ever"
      waiting=$((waiting + 1))
      continue
    fi
    if ! statuses="$(gh api --paginate "repos/$repo/commits/$sha/statuses" --jq '.[].context')"; then
      echo "⚠️ PR #$number ($title): its commit statuses could not be read, so it may wait for ever"
      waiting=$((waiting + 1))
      continue
    fi
    runs="$runs"$'\n'"$statuses"
    missing=""
    while IFS= read -r context; do
      [ -n "$context" ] || continue
      grep -qxF "$context" <<<"$runs" || missing="${missing:+$missing, }$context"
    done <<<"$contexts"
    if [ -n "$missing" ]; then
      echo "⚠️ PR #$number ($title) head ${sha:0:9} has no run of: $missing. It will wait for ever: push to it, or close and reopen it"
      waiting=$((waiting + 1))
    else
      echo "✅ PR #$number ($title) head ${sha:0:9} has a run of every required check"
    fi
  done <<<"$prs"
  echo "open pull requests that would wait for a check that never comes: $waiting"
}

ids="$(gh api --paginate "repos/$repo/rulesets?includes_parents=false" --jq ".[] | select(.name == \"$name\") | .id")"
count="$(printf '%s\n' "$ids" | grep -c . || true)"
echo "rulesets on $repo named '$name': $count"
if [ "$count" -gt 1 ]; then
  echo "more than one ruleset carries this name (ids: $(printf '%s' "$ids" | paste -sd' ')); refusing to guess which to update" >&2
  exit 1
fi

if [ "$dry_run" = true ]; then
  if [ "$count" -eq 1 ]; then
    echo "would update ruleset $ids with PUT; it is now:"
    gh api "repos/$repo/rulesets/$ids" --jq "$ruleset_summary"
  else
    echo "would create the ruleset with POST"
  fi
  echo "would set merge commits and squash on, rebase off, branches deleted on merge, titles and messages from the PR; now:"
  gh api "repos/$repo" --jq "$settings_summary"
  open_prs_missing_checks
  exit 0
fi

if [ "$count" -eq 1 ]; then
  id="$(gh api --method PUT "repos/$repo/rulesets/$ids" --input "$file" --jq .id)"
  echo "updated ruleset $id"
else
  id="$(gh api --method POST "repos/$repo/rulesets" --input "$file" --jq .id)"
  echo "created ruleset $id"
fi
echo -n "read back: "
gh api "repos/$repo/rulesets/$id" --jq "$ruleset_summary"

gh api --method PATCH "repos/$repo" \
  -F allow_merge_commit=true \
  -F allow_squash_merge=true \
  -F allow_rebase_merge=false \
  -F delete_branch_on_merge=true \
  -f merge_commit_title=PR_TITLE \
  -f merge_commit_message=PR_BODY \
  -f squash_merge_commit_title=PR_TITLE \
  -f squash_merge_commit_message=PR_BODY \
  --jq '"set " + '"$settings_summary"
echo -n "read back: "
gh api "repos/$repo" --jq "$settings_summary"
open_prs_missing_checks
