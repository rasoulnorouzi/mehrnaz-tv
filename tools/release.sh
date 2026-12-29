#!/usr/bin/env bash
# tools/release.sh (BOX branch, docs/box.md, docs/phone.md): build the box or phone release APK, sign it with the permanent
# key using v1+v2+v3 (maximum installer compatibility), verify, and copy to dist/ (mehrnaz-box-v<version>.apk, mei_tv-v<version>.apk).
# The key lives outside the repo: ~/.bolboltv/keystore.properties (+ release.jks). Never commit it.
#
# Usage: tools/release.sh [--app box|phone] [--publish] [--notes "نکته‌های فارسی"] [--notes-file FILE]
#   --app: which app (default box).
#   Without --publish: build + sign only (dist/ gets the APK, its .sha256 and update-<app>.json).
#   With --publish: put the APK and update.json on the one pre-release tagged `box` or `phone` of the repo below. A pre-release is
#   never GitHub's "latest", which is what the TV app reads, so the TV is never offered one of these.
#   The in-app updater reads update.json (docs/update.md). Run --publish only when the manager says so.
set -euo pipefail
REPO="rasoulnorouzi/mehrnaz-tv"
PUBLISH=0; NOTES=""; TAG="box"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --app) TAG="${2:?--app needs box or phone}"; shift ;;
    --publish) PUBLISH=1 ;;
    --notes) NOTES="${2:?--notes needs a text}"; shift ;;
    --notes-file) NOTES="$(cat "${2:?--notes-file needs a path}")"; shift ;;
    *) echo "release.sh: unknown argument $1" >&2; exit 2 ;;
  esac
  shift
done
case "$TAG" in
  box) MODULE="app"; TITLE="مهرناز (Android box)"; FILE="mehrnaz-box"; ABOUT="Mehrnaz for phone-style Android boxes (Android 6+). Not for the TV." ;;
  phone) MODULE="phone"; TITLE="mei_tv (Android phone)"; FILE="mei_tv"; ABOUT="mei_tv for Android phones (Android 7+), with a button to play on a TV." ;;
  *) echo "release.sh: --app must be box or phone, got $TAG" >&2; exit 2 ;;
esac
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
BT="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)"
PROPS="$HOME/.bolboltv/keystore.properties"
[[ -f "$PROPS" ]] || { echo "release.sh: missing $PROPS (the permanent signing key)" >&2; exit 1; }
prop() { grep "^$1=" "$PROPS" | cut -d= -f2-; }

"$ROOT/tools/gw.sh" ":$MODULE:assembleRelease" -q
IN="$ROOT/$MODULE/build/outputs/apk/release/$MODULE-release.apk"
BADGING="$("$BT/aapt2" dump badging "$IN")"
PACKAGE="$(sed -n "s/^package: name='\([^']*\)'.*/\1/p" <<<"$BADGING")"
[[ "$PACKAGE" == "app.mehrnaz.$TAG" ]] || { echo "release.sh: expected app.mehrnaz.$TAG, got $PACKAGE" >&2; exit 1; }
VERSION="$(sed -n "s/.*versionName='\([^']*\)'.*/\1/p" <<<"$BADGING" | head -1)"
VERSION_CODE="$(sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" <<<"$BADGING" | head -1)"
mkdir -p "$ROOT/dist"
OUT="$ROOT/dist/$FILE-v$VERSION.apk"
"$BT/zipalign" -f -p 4 "$IN" "$OUT.tmp"
"$BT/apksigner" sign --ks "$(prop storeFile)" --ks-key-alias "$(prop keyAlias)" \
  --ks-pass "pass:$(prop storePassword)" --key-pass "pass:$(prop keyPassword)" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$OUT" "$OUT.tmp"
rm -f "$OUT.tmp" "$OUT.idsig"
"$BT/apksigner" verify -v "$OUT" | grep -E "Verified using v[123] scheme"
sha256sum "$OUT" | tee "$OUT.sha256"
echo "Release APK: $OUT"

# update.json for the in-app updater. python3 builds the JSON so Persian notes are escaped correctly.
SIZE="$(stat -c %s "$OUT")"
SHA="$(sha256sum "$OUT" | cut -d' ' -f1)"
APK_NAME="$(basename "$OUT")"
MANIFEST="$ROOT/dist/update-$TAG.json"
python3 - "$MANIFEST" "$VERSION_CODE" "$VERSION" \
  "https://github.com/$REPO/releases/download/$TAG/$APK_NAME" "$SIZE" "$SHA" "$NOTES" <<'PY'
import json, sys
path, code, name, url, size, sha, notes = sys.argv[1:]
with open(path, "w", encoding="utf-8") as f:
    json.dump({"versionCode": int(code), "versionName": name, "apkUrl": url, "sizeBytes": int(size),
               "sha256": sha, "notesFa": notes}, f, ensure_ascii=False, indent=2)
    f.write("\n")
PY
echo "update.json: $MANIFEST"

if [[ $PUBLISH == 1 ]]; then
  command -v gh >/dev/null || { echo "release.sh: gh CLI not found" >&2; exit 1; }
  gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1 ||
    gh release create "$TAG" --repo "$REPO" --prerelease --latest=false \
      --title "$TITLE" --notes "$ABOUT"
  # The APK first, then the manifest that points at it.
  gh release upload "$TAG" --repo "$REPO" "$OUT"
  cp "$MANIFEST" "$ROOT/dist/update.json"
  gh release upload "$TAG" --repo "$REPO" --clobber "$ROOT/dist/update.json"
  echo "Published $TAG v$VERSION to $REPO ($TAG)"
fi
