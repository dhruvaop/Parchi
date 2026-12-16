#!/usr/bin/env bash
# Trigger one Render deploy of DEPLOY_SHA. Does not print the hook URL.
# A ref= query turns Render Auto-Deploy off for the service (Render's behavior
# for deploy-hook deploys of a specific commit). Set Auto-Deploy to Off first
# so the git push does not start a second deploy before this hook runs.
set -euo pipefail

if [[ -z "${RENDER_DEPLOY_HOOK_URL:-}" ]]; then
  echo "Missing secret RENDER_DEPLOY_HOOK_URL" >&2
  exit 1
fi
if [[ ! "${DEPLOY_SHA:-}" =~ ^[0-9a-fA-F]{40}$ ]]; then
  echo "DEPLOY_SHA must be a 40-character commit SHA" >&2
  exit 1
fi
case "$RENDER_DEPLOY_HOOK_URL" in
  https://*) ;;
  *)
    echo "RENDER_DEPLOY_HOOK_URL must be an https URL" >&2
    exit 1
    ;;
esac
# Keep the value out of the curl config syntax. Do not echo the URL on failure.
if [[ "$RENDER_DEPLOY_HOOK_URL" == *$'\n'* || "$RENDER_DEPLOY_HOOK_URL" == *$'\r'* || "$RENDER_DEPLOY_HOOK_URL" == *'"'* || "$RENDER_DEPLOY_HOOK_URL" == *' '* ]]; then
  echo "RENDER_DEPLOY_HOOK_URL has a character this script will not send" >&2
  exit 1
fi

sep='?'
if [[ "$RENDER_DEPLOY_HOOK_URL" == *'?'* ]]; then
  sep='&'
fi

cfg="$(mktemp)"
body="$(mktemp)"
chmod 600 "$cfg" "$body"
trap 'rm -f "$cfg" "$body"' EXIT

# The URL lives in the curl config file, not in argv, so `ps` does not show it.
# Do not run this script under `set -x`: that would trace the URL.
printf 'url = "%s%sref=%s"\nrequest = "POST"\n' "$RENDER_DEPLOY_HOOK_URL" "$sep" "$DEPLOY_SHA" > "$cfg"

set +e
code="$(curl --silent --output "$body" --write-out '%{http_code}' --config "$cfg" --max-time 60)"
rc=$?
set -e
if [[ $rc -ne 0 || ! "$code" =~ ^[0-9]{3}$ ]]; then
  echo "Render deploy hook request failed before a usable response (curl exit ${rc})." >&2
  exit 1
fi

case "$code" in
  200)
    id="$(python3 - "$body" <<'PY'
import json, sys
try:
    data = json.load(open(sys.argv[1], encoding="utf-8"))
except Exception:
    print("")
    raise SystemExit(0)
deploy = data.get("deploy") or {}
print(deploy.get("id") or "")
PY
)"
    if [[ "$id" =~ ^dep-[A-Za-z0-9_-]+$ ]]; then
      echo "Render deploy started: ${id}"
    else
      echo "Render deploy started."
    fi
    ;;
  202)
    echo "Render queued this deploy behind one that is already in progress."
    ;;
  *)
    echo "Render deploy hook returned HTTP ${code}." >&2
    exit 1
    ;;
esac
