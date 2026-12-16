#!/usr/bin/env bash
# Runs mvn with the given arguments and runs it again, up to three times, when it failed
# because an artifact could not be downloaded. A failure of a test or of the compiler is not
# retried. Retries add -U so Maven checks again what it cached as missing.
#
# Usage: scripts/mvn-retry.sh <mvn arguments>
set -uo pipefail

MAX_ATTEMPTS="${MVN_RETRY_ATTEMPTS:-3}"
MVN="${MVN_COMMAND:-mvn}"
RESOLUTION_FAILURE='Could not transfer artifact|Could not find artifact|could not be resolved|Failed to read artifact descriptor|Non-resolvable import POM'

log="$(mktemp)"
trap 'rm -f "$log"' EXIT

attempt=1
extra=()
while true; do
  "$MVN" "${extra[@]}" "$@" 2>&1 | tee "$log"
  status=${PIPESTATUS[0]}
  if [ "$status" -eq 0 ]; then
    exit 0
  fi
  if [ "$attempt" -ge "$MAX_ATTEMPTS" ] || ! grep -qE "$RESOLUTION_FAILURE" "$log"; then
    exit "$status"
  fi
  echo "::warning::Maven could not download an artifact (attempt $attempt of $MAX_ATTEMPTS), trying again"
  sleep "$((attempt * 10))"
  extra=(-U)
  attempt=$((attempt + 1))
done
