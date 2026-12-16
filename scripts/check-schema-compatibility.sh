#!/usr/bin/env bash
# Checks that the event schemas in schemas/events stay backward compatible with the ones in a
# base git ref, by registering the base version and then the current one in an Apicurio
# Registry that has a global BACKWARD compatibility rule.
#
# Usage: scripts/check-schema-compatibility.sh [BASE_REF]
#   BASE_REF      git ref holding the schemas to stay compatible with (default: origin/main)
#   REGISTRY_URL  registry base URL (default: http://localhost:8087)
set -euo pipefail

BASE_REF="${1:-origin/main}"
REGISTRY_URL="${REGISTRY_URL:-http://localhost:8087}"
API="$REGISTRY_URL/apis/registry/v3"
GROUP="compat-$(date +%s)-$$"
SCHEMAS_DIR="schemas/events"

body_with_content() {
  jq -n --arg id "$1" --arg version "$2" --rawfile content "$3" \
    '{artifactId: $id, artifactType: "JSON", firstVersion: {version: $version, content: {content: $content, contentType: "application/json"}}}'
}

version_with_content() {
  jq -n --arg version "$1" --rawfile content "$2" \
    '{version: $version, content: {content: $content, contentType: "application/json"}}'
}

wait_for_registry() {
  for _ in $(seq 1 40); do
    if curl -fs "$API/system/info" >/dev/null 2>&1; then
      return 0
    fi
    sleep 3
  done
  echo "The registry did not answer at $REGISTRY_URL" >&2
  return 1
}

set_backward_rule() {
  local rule='{"ruleType":"COMPATIBILITY","config":"BACKWARD"}'
  local code
  code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$API/admin/rules" -H 'Content-Type: application/json' -d "$rule")
  if [ "$code" = "409" ]; then
    curl -fs -X PUT "$API/admin/rules/COMPATIBILITY" -H 'Content-Type: application/json' -d "$rule" >/dev/null
  elif [ "$code" != "204" ]; then
    echo "Could not set the compatibility rule (HTTP $code)" >&2
    return 1
  fi
}

wait_for_registry
set_backward_rule

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
failed=0

for file in "$SCHEMAS_DIR"/*.schema.json; do
  id="$(basename "$file" .schema.json)"
  base="$work/$id.base.json"

  if git show "$BASE_REF:$file" >"$base" 2>/dev/null; then
    body_with_content "$id" 1 "$base" >"$work/create.json"
    curl -fs -X POST "$API/groups/$GROUP/artifacts" -H 'Content-Type: application/json' -d @"$work/create.json" >/dev/null
    if cmp -s "$base" "$file"; then
      echo "ok         $id (unchanged)"
      continue
    fi
    version_with_content 2 "$file" >"$work/next.json"
    code=$(curl -s -o "$work/response.json" -w '%{http_code}' -X POST "$API/groups/$GROUP/artifacts/$id/versions" \
      -H 'Content-Type: application/json' -d @"$work/next.json")
    if [ "$code" = "200" ]; then
      echo "ok         $id (changed, compatible)"
    else
      echo "INCOMPATIBLE $id: $(jq -r '.detail // .title // .' "$work/response.json" | head -c 400)"
      failed=1
    fi
  else
    body_with_content "$id" 1 "$file" >"$work/create.json"
    curl -fs -X POST "$API/groups/$GROUP/artifacts" -H 'Content-Type: application/json' -d @"$work/create.json" >/dev/null
    echo "ok         $id (new schema)"
  fi
done

exit "$failed"
