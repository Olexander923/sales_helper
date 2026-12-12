#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="$ROOT/models"
MODEL="vosk-model-small-ru-0.22"
URL="${VOSK_MODEL_URL:-https://github.com/ant0nkr/ev-pro-app/releases/download/vosk-models/${MODEL}.zip}"

mkdir -p "$DEST"
if [[ -d "$DEST/$MODEL" ]]; then
  echo "Model already present: $DEST/$MODEL"
  exit 0
fi

TMP="$DEST/${MODEL}.zip"
echo "Downloading $URL"
wget -O "$TMP" "$URL"
python3 -c "import zipfile; zipfile.ZipFile('$TMP').extractall('$DEST')"
rm -f "$TMP"
echo "Ready: $DEST/$MODEL"
