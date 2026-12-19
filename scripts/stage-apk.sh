#!/bin/sh
# Fetches the newest PocketLLM APK from GitHub Actions and stages it in shared storage,
# following the layout the app also uses for crash dumps:
#
#   /sdcard/Download/pocketllm/apks/   installable APKs
#   /sdcard/Download/pocketllm/crash/  crash dumps written by the app
#
# POSIX sh, no bashisms. Usage:
#   ./scripts/stage-apk.sh            # newest successful run
#   ./scripts/stage-apk.sh <run-id>   # a specific run
set -eu

REPO=${REPO:-karvanidx/pocketllm}
ARTIFACT=${ARTIFACT:-pocketllm-apk}
BASE=${BASE:-/sdcard/Download/pocketllm}
DEST="$BASE/apks"

mkdir -p "$DEST" "$BASE/crash"

if TMP=$(mktemp -d 2>/dev/null); then
	:
else
	TMP="$HOME/tmp/stage-apk.$$"
	mkdir -p "$TMP"
fi
trap 'rm -rf "$TMP"' EXIT INT TERM

if [ $# -ge 1 ]; then
	gh run download "$1" --repo "$REPO" -n "$ARTIFACT" -D "$TMP"
else
	# Most recent run that actually produced the artifact.
	gh run download --repo "$REPO" -n "$ARTIFACT" -D "$TMP"
fi

found=0
for apk in "$TMP"/*.apk "$TMP"/*/*.apk; do
	[ -f "$apk" ] || continue
	name=$(basename "$apk")
	cp "$apk" "$DEST/$name"
	echo "staged: $DEST/$name ($(du -h "$apk" | cut -f1))"
	found=1
done

if [ "$found" -eq 0 ]; then
	echo "no APK found in artifact $ARTIFACT" >&2
	exit 1
fi

echo "crash dumps will appear in: $BASE/crash"
