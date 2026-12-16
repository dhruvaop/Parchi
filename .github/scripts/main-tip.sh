#!/usr/bin/env bash
# Print the checked-out SHA, then "tip" or "stale".
# "tip" means HEAD is origin/main. Fetch progress stays off stdout.
set -euo pipefail

git fetch --quiet --no-tags --depth=1 origin main
sha="$(git rev-parse HEAD)"
tip="$(git rev-parse origin/main)"
printf '%s\n' "$sha"
if [[ "$sha" == "$tip" ]]; then
  printf 'tip\n'
else
  printf 'stale\n'
  echo "Commit ${sha} is not the tip of main (${tip})." >&2
fi
