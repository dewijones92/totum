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
    exit 2
    ;;
esac

name="$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["name"])' "$file")"
echo "ruleset file .github/rulesets/main.json: name='$name' repo=$repo dry_run=$dry_run"

ruleset_summary='"ruleset \(.id) \(.name | @json): enforcement=\(.enforcement) target=\(.target) rules=\([.rules[].type] | join(",")) required_checks=\([.rules[] | select(.type == "required_status_checks") | .parameters.required_status_checks[].context] | join(" + ")) bypass_actors=\(.bypass_actors // [] | length)"'
settings_summary='"merge settings: merge_commit=\(.allow_merge_commit) squash=\(.allow_squash_merge) rebase=\(.allow_rebase_merge) delete_branch_on_merge=\(.delete_branch_on_merge) merge_title=\(.merge_commit_title) merge_message=\(.merge_commit_message) squash_title=\(.squash_merge_commit_title) squash_message=\(.squash_merge_commit_message)"'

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
