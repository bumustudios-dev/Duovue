#!/usr/bin/env bash
# Verifies that an APK was built from this source: builds the given tag in a fresh clone and compares the contents of the
# two APKs, ignoring only the signature (META-INF/*.SF, *.RSA, *.EC, *.DSA, MANIFEST.MF and the APK signing block).
#
#   tools/verify-apk.sh <tag> <apk> [fdroid|play] [repo-url]
#
#   tag       a git tag or commit, for example v2.0.0
#   apk       the APK to check: a GitHub/F-Droid release APK (fdroid), or a base.apk pulled from a phone (play, see docs/VERIFY.md)
#   flavour   fdroid (default) or play
#   repo-url  defaults to the public repository
#
# Prints MATCH and exits 0, or prints the differing entries and exits 1. Needs git, a JDK 17+, the Android SDK
# (ANDROID_HOME or ANDROID_SDK_ROOT) and unzip. Uses apksigcopier when it is installed, else an unpacked diff.
set -euo pipefail

TAG="${1:?usage: tools/verify-apk.sh <tag> <apk> [fdroid|play] [repo-url]}"
APK="$(cd "$(dirname "${2:?apk path}")" && pwd)/$(basename "$2")"
FLAVOR="${3:-fdroid}"
REPO="${4:-https://github.com/bumustudios-dev/Duovue.git}"
CAP="$(tr '[:lower:]' '[:upper:]' <<< "${FLAVOR:0:1}")${FLAVOR:1}"

WORK="$(mktemp -d "${TMPDIR:-/tmp}/duovue-verify.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT

echo "Building $TAG ($FLAVOR) in $WORK"
git clone --quiet "$REPO" "$WORK/src"
git -C "$WORK/src" -c advice.detachedHead=false checkout --quiet "$TAG"
(cd "$WORK/src" && ./gradlew --quiet --no-daemon --no-configuration-cache ":app:assemble${CAP}Release")
BUILT="$(ls "$WORK/src/app/build/outputs/apk/$FLAVOR/release/"*.apk | head -1)"
echo "Built:    $BUILT"
echo "Checking: $APK"

if command -v apksigcopier >/dev/null 2>&1; then
    # apksigcopier compares everything except the signature and the signing block.
    if apksigcopier compare "$APK" --unsigned "$BUILT"; then echo MATCH; exit 0; else echo "DIFFERENT (apksigcopier)"; exit 1; fi
fi

mkdir -p "$WORK/a" "$WORK/b"
(cd "$WORK/a" && unzip -q -o "$APK")
(cd "$WORK/b" && unzip -q -o "$BUILT")
for d in "$WORK/a" "$WORK/b"; do
    rm -f "$d"/META-INF/*.SF "$d"/META-INF/*.RSA "$d"/META-INF/*.EC "$d"/META-INF/*.DSA "$d"/META-INF/MANIFEST.MF
    rm -f "$d"/stamp-cert-sha256   # Google Play source stamp (play builds only)
done
if diff -r -q "$WORK/a" "$WORK/b" > "$WORK/diff.txt"; then
    echo MATCH
    exit 0
fi
echo "DIFFERENT:"
sed "s#$WORK/a#<apk>#g; s#$WORK/b#<built>#g" "$WORK/diff.txt"
exit 1
