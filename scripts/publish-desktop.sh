#!/usr/bin/env bash
# Build Windows desktop (NSIS) via electronuserland/builder:wine and publish for auto-update.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DESKTOP="$ROOT/desktop"
OUT_HOST="$ROOT/desktop-updates"
CONTAINER="${SALES_HELPER_CONTAINER:-sales_helper_backend}"
VERSION="$(node -p "require('$DESKTOP/package.json').version")"

mkdir -p "$OUT_HOST"
cd "$DESKTOP"

echo "Building desktop $VERSION (Docker wine)…"
docker run --rm \
  -e ELECTRON_CACHE=/root/.cache/electron \
  -e ELECTRON_BUILDER_CACHE=/root/.cache/electron-builder \
  -v "$DESKTOP":/project \
  -v sales-helper-eb-cache:/root/.cache \
  -w /project \
  electronuserland/builder:wine \
  bash -lc 'npm install && npm run build && npx electron-builder --win nsis zip --publish never'

# Host may own files as root from docker — fix for copy
sudo chown -R "$(id -u):$(id -g)" "$DESKTOP/release" 2>/dev/null || true

# Keep helper assets (e.g. ffmpeg zip); remove only previous installer artifacts.
find "$OUT_HOST" -maxdepth 1 -type f \( \
  -name 'Sales Helper*' -o -name 'latest.yml' -o -name 'index.html' \
\) -delete
cp -f "$DESKTOP/release/latest.yml" "$OUT_HOST/"
cp -f "$DESKTOP/release/Sales Helper-Setup-${VERSION}.exe" "$OUT_HOST/"
cp -f "$DESKTOP/release/Sales Helper-Setup-${VERSION}.exe.blockmap" "$OUT_HOST/" 2>/dev/null || true
cp -f "$DESKTOP/release/Sales Helper-${VERSION}-win-x64.zip" "$OUT_HOST/" 2>/dev/null || true

{
  echo "<!doctype html><meta charset=utf-8><title>Sales Helper downloads</title>"
  echo "<style>body{font-family:system-ui;max-width:720px;margin:40px auto;padding:0 16px}a{color:#2563eb}</style>"
  echo "<h1>Sales Helper v${VERSION}</h1>"
  echo "<p>Установщик для Windows (рекомендуется) — дальше обновления ставятся сами.</p><ul>"
  for f in "$OUT_HOST"/*; do
    b=$(basename "$f")
    [[ "$b" == index.html ]] && continue
    echo "<li><a href=\"$b\">$b</a></li>"
  done
  echo "</ul><p>Канал автообновления: <code>latest.yml</code></p>"
} > "$OUT_HOST/index.html"

# $OUT_HOST is bind-mounted into the backend container as /data/desktop-updates,
# so the copy above already published the files (docker cp onto the mount truncates them).
echo "Published via bind mount: $OUT_HOST -> $CONTAINER:/data/desktop-updates"

echo "Feed check:"
curl -sI "http://127.0.0.1:8100/desktop-updates/latest.yml" | head -5
curl -s "http://127.0.0.1:8100/desktop-updates/latest.yml" | head -20
echo
ls -lh "$OUT_HOST"
echo "Download page: http://176.108.247.210/desktop-updates/"
