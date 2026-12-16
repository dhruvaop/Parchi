#!/usr/bin/env bash
# Poll a public URL until the new deploy is serving, or the timeout elapses.
#   --commit SHA          HTTP 200, JSON status UP, and commit equal to SHA
#   --body-contains TEXT  HTTP 200 and the body contains TEXT
set -euo pipefail

url=""
timeout=""
interval="5"
commit=""
marker=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --url) url="${2:-}"; shift 2 ;;
    --timeout) timeout="${2:-}"; shift 2 ;;
    --interval) interval="${2:-}"; shift 2 ;;
    --commit) commit="${2:-}"; shift 2 ;;
    --body-contains) marker="${2:-}"; shift 2 ;;
    *)
      echo "Unknown argument: $1" >&2
      exit 2
      ;;
  esac
done

if [[ -z "$url" || -z "$timeout" ]]; then
  echo "--url and --timeout are required" >&2
  exit 2
fi
if [[ ! "$timeout" =~ ^[0-9]+$ || ! "$interval" =~ ^[0-9]+$ || "$interval" -lt 1 ]]; then
  echo "--timeout and --interval must be positive integers" >&2
  exit 2
fi
if [[ -z "$commit" && -z "$marker" ]]; then
  echo "Pass --commit or --body-contains" >&2
  exit 2
fi
if [[ -n "$commit" && ! "$commit" =~ ^[0-9a-fA-F]{40}$ ]]; then
  echo "--commit must be a 40-character SHA" >&2
  exit 2
fi

deadline=$((SECONDS + timeout))
echo "Waiting up to ${timeout}s for ${url}"

while true; do
  body="$(mktemp)"
  code="000"
  set +e
  code="$(curl --silent --output "$body" --write-out '%{http_code}' \
    --connect-timeout 10 --max-time 20 --location --max-redirs 3 "$url")"
  rc=$?
  set -e
  if [[ $rc -ne 0 || ! "$code" =~ ^[0-9]{3}$ ]]; then
    code="000"
  fi

  ready=0
  detail="HTTP ${code}"
  if [[ "$code" == "200" && -n "$commit" ]]; then
    parsed="$(python3 - "$body" <<'PY'
import json, sys
path = sys.argv[1]
try:
    data = json.load(open(path, encoding="utf-8"))
except Exception:
    print("\t")
    raise SystemExit(0)
status = "" if data.get("status") is None else str(data.get("status"))
commit = "" if data.get("commit") is None else str(data.get("commit"))
print(f"{status}\t{commit}")
PY
)"
    status="${parsed%%$'\t'*}"
    got="${parsed#*$'\t'}"
    detail="HTTP 200 status=${status:-missing} commit=${got:-missing}"
    if [[ "$status" == "UP" && "${got,,}" == "${commit,,}" ]]; then
      ready=1
    fi
  elif [[ "$code" == "200" && -n "$marker" ]]; then
    if grep -q -F -- "$marker" "$body"; then
      ready=1
      detail="HTTP 200 and the body contains the expected text"
    else
      detail="HTTP 200 but the body does not contain the expected text"
    fi
  fi
  rm -f "$body"

  if [[ "$ready" == "1" ]]; then
    echo "Live: ${detail}"
    exit 0
  fi
  echo "Not live yet (${detail})"
  if (( SECONDS >= deadline )); then
    echo "Timed out after ${timeout}s waiting for ${url}" >&2
    exit 1
  fi
  sleep "$interval"
done
