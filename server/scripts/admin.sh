#!/usr/bin/env bash
# Admin helpers for PeaksTracker community API.
# Usage:
#   ./scripts/admin.sh reports
#   ./scripts/admin.sh hide <trail_id>
#   ./scripts/admin.sh unhide <trail_id>
#   ./scripts/admin.sh delete <trail_id>
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BASE="${PEAKS_API:-http://127.0.0.1:8787}"
TOKEN_FILE="${PEAKS_DATA_DIR:-$ROOT/data}/.admin_token"
TOKEN="${PEAKS_ADMIN_TOKEN:-}"
if [[ -z "$TOKEN" && -f "$TOKEN_FILE" ]]; then
  TOKEN="$(cat "$TOKEN_FILE")"
fi
if [[ -z "$TOKEN" ]]; then
  echo "No admin token (set PEAKS_ADMIN_TOKEN or create data/.admin_token)" >&2
  exit 1
fi

cmd="${1:-}"
case "$cmd" in
  reports)
    curl -sS -H "X-Admin-Token: $TOKEN" "$BASE/admin/reports?status=${2:-open}" | python3 -m json.tool
    ;;
  hide)
    tid="${2:?trail_id required}"
    curl -sS -X POST -H "X-Admin-Token: $TOKEN" -H "Content-Type: application/json" \
      -d '{"visibility":"hidden"}' "$BASE/admin/trails/$tid/visibility" | python3 -m json.tool
    ;;
  unhide)
    tid="${2:?trail_id required}"
    curl -sS -X POST -H "X-Admin-Token: $TOKEN" -H "Content-Type: application/json" \
      -d '{"visibility":"public"}' "$BASE/admin/trails/$tid/visibility" | python3 -m json.tool
    ;;
  delete)
    tid="${2:?trail_id required}"
    curl -sS -X DELETE -H "X-Admin-Token: $TOKEN" "$BASE/admin/trails/$tid" | python3 -m json.tool
    ;;
  token)
    echo "$TOKEN"
    ;;
  *)
    echo "Usage: $0 reports|hide|unhide|delete|token [args]"
    exit 1
    ;;
esac
