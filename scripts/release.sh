#!/bin/bash
# Publishes the built release APK as a GitHub release, which phones pick up through the in-app updater.
#   scripts/release.sh "What changed, one line per change"
# Run after `./gradlew assembleRelease`. The tag is v<versionName>; the notes get the APK's sha256, which the app
# checks before installing. The file is always named khutru.apk, so the README's
# releases/latest/download/khutru.apk link always gets the newest version.
# Needs gh signed in to the account that owns the repo (GH_ACCOUNT, default aasutossh).
set -euo pipefail
cd "$(dirname "$0")/.."
REPO="${UPDATE_REPO:-aasutossh/Khutru}"
ACCOUNT="${GH_ACCOUNT:-aasutossh}"
NOTES="${1:?give the release notes}"
VERSION=$(grep -m1 'versionName = ' app/build.gradle.kts | sed 's/.*"\(.*\)".*/\1/')
APK=app/build/outputs/apk/release/app-release.apk
[ -f "$APK" ] || { echo "no $APK: build it first"; exit 1; }
# The APK must be this version: compare with the version inside it.
BADGING=$(find .android-sdk/build-tools -name aapt2 | sort | tail -1)
INFO=$("$BADGING" dump badging "$APK" 2>/dev/null || true)
[[ "$INFO" == *"versionName='$VERSION'"* ]] || { echo "$APK is not version $VERSION: rebuild"; exit 1; }
OUT=$(mktemp -d)
cp "$APK" "$OUT/khutru.apk"
SHA=$(sha256sum "$OUT/khutru.apk" | cut -d' ' -f1)
printf '%s\n\nsha256: %s\n' "$NOTES" "$SHA" > "$OUT/notes.md"
GH_TOKEN=$(gh auth token --user "$ACCOUNT") gh release create "v$VERSION" "$OUT/khutru.apk" \
  --repo "$REPO" --title "Khutru $VERSION" --notes-file "$OUT/notes.md" --target main
echo "released v$VERSION sha256 $SHA"
