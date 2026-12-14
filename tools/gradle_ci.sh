#!/usr/bin/env bash
# Retry only Maven HTTP 429 resolution failures, never failing tests/compilation.
set -uo pipefail
log=$1
shift
for attempt in 1 2 3; do
  ./gradlew "$@" 2>&1 | tee "$log"
  result=${PIPESTATUS[0]}
  if [ "$result" -eq 0 ]; then exit 0; fi
  if [ "$attempt" -eq 3 ] || ! grep -q 'Received status code 429 from server' "$log" ||
     ! grep -Eq 'Could not resolve|Could not GET|Could not HEAD' "$log"; then
    exit "$result"
  fi
  cp "$log" "${log%.log}-attempt-${attempt}.log"
  echo "Maven dependency rate limit; retrying in $((attempt * 45)) seconds ($attempt/3)."
  sleep "$((attempt * 45))"
done
