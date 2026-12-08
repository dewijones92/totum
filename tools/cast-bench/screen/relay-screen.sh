#!/usr/bin/env bash
# The PC screen page reached through the home server's tokenless relay route, as when the phone is on the home tunnel
# (ADR 221). Runs a real nginx with the SAME relay location the Pi's totum-guard.partial has (read over ssh 2026-12-08:
# regex ^/cast/(c/[0-9a-f]{16}/.*)$, auth_request off, proxy_pass .../$1$is_args$args) in front of the phone stand-in, with
# a catch-all 401 standing in for the guard, and opens the REAL bundled screen.html in a headless Chromium.
#   relay-screen.sh [seconds]
# Needs: nginx, python3 with playwright and its Chromium. Nothing here touches the Pi or Dewi's browser.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../../.." && pwd)
seconds=${1:-6}
work=${WORK:-$(mktemp -d)}
front=18790 phone=18780
session=0123456789abcdef
pids=()
trap 'for p in "${pids[@]}"; do kill "$p" 2>/dev/null || true; done' EXIT
say() { echo "$(date +%T) $*"; }

mkdir -p "$work/tmp"
cat > "$work/nginx.conf" <<EOF
daemon off;
pid $work/nginx.pid;
error_log $work/nginx-error.log;
events {}
http {
  access_log $work/nginx-access.log;
  client_body_temp_path $work/tmp/b;
  proxy_temp_path $work/tmp/p;
  fastcgi_temp_path $work/tmp/f;
  uwsgi_temp_path $work/tmp/u;
  scgi_temp_path $work/tmp/s;
  server {
    listen 127.0.0.1:$front;
    location ~ "^/cast/(c/[0-9a-f]{16}/.*)\$" {
      auth_request off;
      proxy_pass http://127.0.0.1:$phone/\$1\$is_args\$args;
      proxy_http_version 1.1;
      proxy_buffering off;
      proxy_request_buffering off;
      proxy_read_timeout 120s;
    }
    location / { return 401; }
  }
}
EOF

python3 -u "$here/phone-screen-standin.py" "${PAGE:-$repo/core/cast/src/main/resources/screen.html}" $phone \
  "http://127.0.0.1:18781/never-loaded" direct $session >"$work/phone.log" 2>&1 &
pids+=($!)
nginx -c "$work/nginx.conf" -p "$work/" >"$work/nginx.log" 2>&1 &
pids+=($!)
for _ in $(seq 1 20); do curl -s -o /dev/null "http://127.0.0.1:$front/" && break; sleep 0.5; done

say "driving the page for ${seconds}s (work dir $work)"
status=0
python3 -u "$here/relay-screen-check.py" "http://127.0.0.1:$front" $session "$seconds" || status=$?
say "what the phone stand-in saw"
cat "$work/phone.log"
say "result: $([ $status -eq 0 ] && echo PASS || echo FAIL)"
exit $status
