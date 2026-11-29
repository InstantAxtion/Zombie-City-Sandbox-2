#!/usr/bin/env bash
# Fetches the Android 14 (API 34) platform's android.jar from Google's SDK repository into sdk/ (not committed), so
# build.sh can compile against API 34 instead of the android-23 that Debian and Ubuntu package. Only the jar is kept:
# it is read by aapt and javac as data (the class stubs and the framework's resource table), nothing in it is run.
#
# Why 34: Debian's aapt (the one build.sh uses) can't read the resource tables of the API 35 and newer jars (their
# entries are stored in a newer, sparse form). The app still targets the newest Android (targetSdkVersion in the
# manifest); the compile platform only decides which manifest attributes and resources can be named.
set -euo pipefail
cd "$(dirname "$0")/.."

URL="https://dl.google.com/android/repository/platform-34-ext7_r02.zip"
SHA1="f09b07da8aea238a81b71d6fedb815e13aa13e58"   # from Google's repository2-3.xml
JAR_SHA256="6cea1df3efb77103ac3e2beb9bf4718964b0e0869ab16d39d29d5cbae1c147ad"
DEST="sdk/platforms/android-34"

if [ -f "$DEST/android.jar" ] && echo "$JAR_SHA256  $DEST/android.jar" | sha256sum -c --quiet - 2>/dev/null; then
    echo "==> $DEST/android.jar is already here"
    exit 0
fi
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
echo "==> Downloading $URL"
curl -fsSL --retry 3 -o "$tmp/platform.zip" "$URL"
echo "$SHA1  $tmp/platform.zip" | sha1sum -c --quiet -
unzip -q -o "$tmp/platform.zip" 'android-34/android.jar' -d "$tmp"
echo "$JAR_SHA256  $tmp/android-34/android.jar" | sha256sum -c --quiet -
mkdir -p "$DEST"
mv "$tmp/android-34/android.jar" "$DEST/android.jar"
echo "==> $DEST/android.jar ($(du -h "$DEST/android.jar" | cut -f1))"
