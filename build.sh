#!/usr/bin/env bash
# Builds the signed APK with the Android command-line tools (no Gradle, no libraries).
# On Ubuntu/Debian: sudo apt-get install aapt dalvik-exchange zipalign apksigner android-sdk-platform-23
#
# The platform it compiles against (the first found):
#   $ANDROID_JAR, if set
#   sdk/platforms/android-34/android.jar        (tools/fetch-platform.sh puts it there; not committed)
#   $ANDROID_HOME/platforms/android-34/android.jar
#   /usr/lib/android-sdk/platforms/android-23/android.jar  (the Debian package: works, but the manifest's newer
#                                                           attributes are left out, see README "Building a release")
#
# How it signs (the first found):
#   $RELEASE_PROPS, keystore/release.properties, ~/.config/zcs2/release.properties   the release key
#                                                            (tools/make-release-key.sh makes one; never committed)
#   keystore/debug.keystore                                  the debug key: fine for testing, NOT for the store
# RELEASE=1 makes a missing release key an error instead of falling back to the debug key.
set -euo pipefail
cd "$(dirname "$0")"

OUT="${OUT:-release/ZombieCitySandbox2.apk}"

# ---------------------------------------------------------------- the version: Texts.VERSION is the one place
VERSION_NAME="$(sed -n 's/^ *public static final String VERSION = "\([0-9.]*\)";.*/\1/p' src/core/com/instantaxtion/zcs2/v2/Texts.java)"
[ -n "$VERSION_NAME" ] || { echo "Couldn't read Texts.VERSION" >&2; exit 1; }
IFS=. read -r V_MAJ V_MIN V_PATCH <<< "$VERSION_NAME"
V_MIN="${V_MIN:-0}"; V_PATCH="${V_PATCH:-0}"
if [ "$V_MIN" -gt 9 ] || [ "$V_PATCH" -gt 9 ]; then
    echo "Texts.VERSION $VERSION_NAME: the minor and patch numbers must be 0-9 (versionCode = major*100 + minor*10 + patch)" >&2
    exit 1
fi
VERSION_CODE=$((V_MAJ * 100 + V_MIN * 10 + V_PATCH))

# ---------------------------------------------------------------- the platform
if [ -z "${ANDROID_JAR:-}" ]; then
    for j in sdk/platforms/android-34/android.jar "${ANDROID_HOME:-/nonexistent}/platforms/android-34/android.jar" \
             /usr/lib/android-sdk/platforms/android-23/android.jar; do
        if [ -f "$j" ]; then ANDROID_JAR="$j"; break; fi
    done
fi
[ -f "${ANDROID_JAR:-}" ] || { echo "No android.jar: install android-sdk-platform-23, or run tools/fetch-platform.sh" >&2; exit 1; }
COMPILE_SDK="$(echo "$ANDROID_JAR" | sed -n 's/.*android-\([0-9][0-9]*\).*/\1/p')"
COMPILE_SDK="${COMPILE_SDK:-23}"
# A store build needs the manifest's newer attributes (edge to edge, the back callback, backup rules for Android 12+):
# never against an older platform.
if [ "${RELEASE:-0}" = 1 ] && [ "$COMPILE_SDK" -lt 34 ]; then
    echo "RELEASE=1 needs android-34 or newer, not android-$COMPILE_SDK ($ANDROID_JAR): run tools/fetch-platform.sh" >&2
    exit 1
fi

# ---------------------------------------------------------------- the signing key
KEYSTORE="" KS_PASS="" KEY_ALIAS="" KEY_PASS="" SIGNED_WITH=""
for p in "${RELEASE_PROPS:-}" keystore/release.properties "$HOME/.config/zcs2/release.properties"; do
    if [ -n "$p" ] && [ -f "$p" ]; then
        prop() { sed -n "s/^$1=//p" "$p" | head -1; }
        KEYSTORE="$(prop storeFile)"
        case "$KEYSTORE" in /*) ;; *) KEYSTORE="$(dirname "$p")/$KEYSTORE" ;; esac
        KS_PASS="$(prop storePassword)"; KEY_ALIAS="$(prop keyAlias)"; KEY_PASS="$(prop keyPassword)"
        SIGNED_WITH="release key ($p)"
        break
    fi
done
if [ -z "$SIGNED_WITH" ]; then
    if [ "${RELEASE:-0}" = 1 ]; then
        echo "RELEASE=1 but there is no release key: run tools/make-release-key.sh (see README)" >&2
        exit 1
    fi
    KEYSTORE=keystore/debug.keystore KS_PASS=android KEY_ALIAS=androiddebugkey KEY_PASS=android
    SIGNED_WITH="DEBUG key (keystore/debug.keystore): for testing only, not for the store"
fi

echo "==> Zombie City Sandbox 2 $VERSION_NAME (versionCode $VERSION_CODE), compiled against android-$COMPILE_SDK"
rm -rf build/gen build/classes build/apk
mkdir -p build/gen build/classes build/apk "$(dirname "$OUT")"

# ---------------------------------------------------------------- the manifest for this platform
# Attributes the platform doesn't know can't be named: leave them out (each is only a refinement on newer phones).
cp AndroidManifest.xml build/AndroidManifest.xml
strip_attr() { [ "$COMPILE_SDK" -ge "$1" ] || sed -i "/android:$2=/d" build/AndroidManifest.xml; }
strip_attr 25 roundIcon
strip_attr 26 appCategory
strip_attr 24 resizeableActivity
strip_attr 31 dataExtractionRules
strip_attr 33 enableOnBackInvokedCallback
[ "$COMPILE_SDK" -ge 24 ] || sed -i 's/|density"/"/' build/AndroidManifest.xml

echo "==> Packaging resources and assets"
aapt package -f -m -J build/gen -M build/AndroidManifest.xml -S res -A assets -I "$ANDROID_JAR" \
    --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" --replace-version \
    -F build/apk/unsigned.apk 2>&1 | grep -v "^W/ResourceType\|ResourceType" || true
[ -f build/apk/unsigned.apk ] || { echo "aapt failed" >&2; exit 1; }

echo "==> Compiling Java"
javac -source 8 -target 8 -Xlint:-options -nowarn -encoding UTF-8 -bootclasspath "$ANDROID_JAR" \
    -d build/classes $(find src/core src/android build/gen -name '*.java') 2>&1 | grep -v "^Picked up" || true
[ -f build/classes/com/instantaxtion/zcs2/MainActivity.class ] || { echo "javac failed" >&2; exit 1; }

echo "==> Dexing"
dalvik-exchange --dex --min-sdk-version=21 --output=build/apk/classes.dex build/classes

echo "==> Building APK"
(cd build/apk && aapt add unsigned.apk classes.dex >/dev/null)
zipalign -f -p 4 build/apk/unsigned.apk build/apk/aligned.apk
echo "==> Signing with the $SIGNED_WITH"
ZCS2_KS_PASS="$KS_PASS" ZCS2_KEY_PASS="$KEY_PASS" apksigner sign --ks "$KEYSTORE" --ks-pass env:ZCS2_KS_PASS \
    --ks-key-alias "$KEY_ALIAS" --key-pass env:ZCS2_KEY_PASS --v4-signing-enabled false --out "$OUT" build/apk/aligned.apk
apksigner verify "$OUT"
echo "==> Built $OUT ($(du -h "$OUT" | cut -f1)): $VERSION_NAME ($VERSION_CODE), signed with the $SIGNED_WITH"
