#!/usr/bin/env bash
set -euo pipefail

URL="${AIRPORTS_URL:-https://davidmegginson.github.io/ourairports-data/airports.csv}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST_DIR="$ROOT/infra/data"
DEST="$DEST_DIR/airports.csv"
REQUIRED="ident type name latitude_deg longitude_deg scheduled_service"

force=false
case "${1:-}" in
  "") ;;
  --force) force=true ;;
  *)
    echo "usage: $0 [--force]" >&2
    exit 2
    ;;
esac

if [[ -f "$DEST" && "$force" != true ]]; then
  echo "already exists: $DEST (use --force to download again)"
  exit 0
fi

mkdir -p "$DEST_DIR"
TMP="$(mktemp "$DEST_DIR/airports.csv.XXXXXX")"
trap 'rm -f "$TMP"' EXIT

echo "downloading $URL"
curl --fail --silent --show-error --location --retry 3 --output "$TMP" "$URL"

if [[ ! -s "$TMP" ]]; then
  echo "downloaded file is empty" >&2
  exit 1
fi

header="$(head -n 1 "$TMP" | tr -d '\r"')"
for column in $REQUIRED; do
  if [[ ",$header," != *",$column,"* ]]; then
    echo "required column is missing: $column" >&2
    exit 1
  fi
done

mv "$TMP" "$DEST"
trap - EXIT
echo "saved $DEST ($(wc -l < "$DEST") lines)"
