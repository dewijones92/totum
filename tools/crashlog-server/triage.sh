#!/usr/bin/env bash
# Flag the findings in Totum's crash/diagnostics reports: from the laptop over ssh to the Pi, or straight
# from a container on the Pi that shares a network with the server.
#
#   triage.sh considered [since]                       EVERY unconsidered report, whatever its age, plus the considered ones
#                                                      since a date (default: 7 days ago); with a date, only that window,
#                                                      and a loud line when it hides an unconsidered report;
#                                                      📦 state dump still held, 📷 N screenshots, 📝 the reporter wrote a note
#   triage.sh show <report-id> [out-dir]               the note and key facts, screenshots saved to out-dir (default ./<report-id>), where the state dump is
#   triage.sh findings <report-id>                     one report's findings
#   triage.sh state <report-id> [file]                 the report's state dump, gzipped, mode 600 (default
#                                                      ${TOTUM_STATE_DIR:-$HOME/state-dumps}/<report-id>.json.gz, a mode 700 folder
#                                                      outside any repo: a dump is personal and this repo is public)
#   triage.sh add <report-id> <state> <title> [fixed_in] [note]
#   triage.sh set <finding-id> <state> [fixed_in] [note]
#
# States: new triaged fixed wontfix noise. The server has no host port, so this goes through
# the container's own address on the Pi. A report's state dump is kept while the report is unconsidered
# and deleted the moment it has a verdict, so fetch it (or load it: tools/emulator/load-state.sh <report-id>) first.
set -euo pipefail

PI=${CRASHLOG_PI:-pi@333133333.xyz}

remote() { ssh "$PI" "$(printf '%q ' "$@")"; }

near_the_sink() { getent hosts totum-crashlog > /dev/null; }

base() {
  local ip
  ip=$(remote docker inspect -f '{{(index .NetworkSettings.Networks "bin_private").IPAddress}}' totum-crashlog)
  [ -n "$ip" ] || { echo "triage: could not find the totum-crashlog container on $PI" >&2; exit 1; }
  echo "http://$ip:9140"
}

call() {
  local method=$1 path=$2
  shift 2
  local args=()
  for pair in "$@"; do args+=(--data-urlencode "$pair"); done
  if near_the_sink; then
    curl -sS -X "$method" -G "http://totum-crashlog:9140$path" "${args[@]}"
  else
    remote curl -sS -X "$method" -G "$(base)$path" "${args[@]}"
  fi
}

show_considered() {
  python3 -c '
import json, sys
data = json.load(sys.stdin)
for r in data["reports"]:
    mark = "✅" if r["considered"] else "⬜"
    box = "📦" if r.get("has_state") else "  "
    shots = "📷 {}".format(r["screenshots"]) if r.get("screenshots") else "    "
    note = "📝" if r.get("has_note") else "  "
    print("{} {} {} {} {}  {:11} {:10} {}".format(
        mark, box, shots, note, r["id"], r["kind"] or "?", r["app_version"] or "?", r["state"]))
    for f in r["findings"]:
        version = " " + f["fixed_in"] if f["fixed_in"] else ""
        print("     #{} {}{}: {}".format(f["id"], f["state"], version, f["title"]))
held = sum(1 for r in data["reports"] if r.get("has_state"))
listed = len(data["reports"])
total = data.get("unconsidered_total")
if total is None:
    print("\n🚨 THIS SERVER PREDATES unconsidered_total: {} of {} listed are unconsidered, and older unconsidered reports may be hidden. Redeploy the crashlog server.".format(data["unconsidered"], listed))
else:
    print("\n{} unconsidered server-wide; {} listed ({} unconsidered); {} state dump(s) held (📦)".format(total, listed, data["unconsidered"], held))
    hidden = data.get("unconsidered_hidden", 0)
    if hidden:
        print("🚨 {} UNCONSIDERED report(s) are OUTSIDE this window and NOT listed above: run `triage.sh considered` with no date to see them".format(hidden))
'
}

case "${1:-}" in
  considered)
    if [ -n "${2:-}" ]; then
      call GET /api/considered "since=$2" | show_considered
    else
      call GET /api/considered "since=$(date -u -d '7 days ago' +%Y-%m-%d)" "unconsidered=all" | show_considered
    fi
    ;;
  findings)
    call GET "/api/report/${2:?report id}/findings"
    echo
    ;;
  show)
    id=${2:?report id}
    out=${3:-./$id}
    brief=$(call GET "/api/report/$id/brief")
    printf '%s' "$brief" | python3 -c '
import json, sys
b = json.load(sys.stdin)
if "error" in b:
    sys.exit("triage: " + b["error"])
print("{} {}  {} {}  {} / Android {}".format("✅" if b["considered"] else "⬜", b["id"], b["kind"] or "?", b["app_version"] or "?", b["device"] or "?", b["android"] or "?"))
print("received {}  commit {}".format(b["received_at"][:19], (b["git_commit"] or "?")[:8]))
if b["exception"] or b["message"]:
    print("{}: {}".format(b["exception"] or "message", (b["message"] or "").splitlines()[0] if b["message"] else ""))
print("📝 " + (b["note"] if b["note"] else "(no note)"))
print("📷 {} screenshot(s)".format(len(b["screenshots"])))
if b["has_state"]:
    print("📦 state dump held, {} bytes: triage.sh state {}  or  tools/emulator/load-state.sh {}".format(b["state_bytes"], b["id"], b["id"]))
else:
    print("no state dump held (it was deleted when the report was considered, was dropped for the size budget, or never arrived)" if b["considered"] else "no state dump held (it never arrived, or was dropped for the size budget)")
print("{} finding(s); triage.sh findings {}".format(b["findings"], b["id"]))
'
    mkdir -p "$out"
    for n in $(printf '%s' "$brief" | python3 -c 'import json, sys; print(*[s["n"] for s in json.load(sys.stdin).get("screenshots", [])])'); do
      name=$(printf '%s' "$brief" | python3 -c 'import json, sys; print(next(s["name"] for s in json.load(sys.stdin)["screenshots"] if s["n"] == int(sys.argv[1])))' "$n")
      call GET "/api/report/$id/screenshot/$n" > "$out/$name"
      echo "   $out/$name ($(wc -c < "$out/$name") bytes)"
    done
    ;;
  state)
    id=${2:?report id}
    if [ -n "${3:-}" ]; then
      out=$3
    else
      dir=${TOTUM_STATE_DIR:-$HOME/state-dumps}
      mkdir -p "$dir"
      chmod 700 "$dir"
      out=$dir/$id.json.gz
    fi
    ( umask 077; call GET "/api/report/$id/state" > "$out" )
    chmod 600 "$out"
    if [ "$(head -c2 "$out" | od -An -tx1 | tr -d ' \n')" != 1f8b ]; then
      cat "$out" >&2
      echo >&2
      rm -f "$out"
      echo "triage: no state dump saved for $id (see the reason above)" >&2
      exit 1
    fi
    echo "$out ($(wc -c < "$out") bytes)"
    ;;
  add)
    pairs=("state=${3:?state}" "title=${4:?title}")
    [ -n "${5:-}" ] && pairs+=("fixed_in=$5")
    [ -n "${6:-}" ] && pairs+=("note=$6")
    call POST "/api/report/${2:?report id}/findings" "${pairs[@]}"
    echo
    ;;
  set)
    pairs=("state=${3:?state}")
    [ -n "${4:-}" ] && pairs+=("fixed_in=$4")
    [ -n "${5:-}" ] && pairs+=("note=$5")
    call POST "/api/finding/${2:?finding id}" "${pairs[@]}"
    echo
    ;;
  *)
    sed -n '2,19p' "$0" | sed 's/^# \{0,1\}//'
    exit 2
    ;;
esac
