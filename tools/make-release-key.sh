#!/usr/bin/env bash
# Makes the release signing key, once: a 4096-bit RSA key valid for 30 years in a PKCS12 keystore, with a random
# password kept in a properties file beside it (readable only by you). build.sh signs with it from then on.
#
#   tools/make-release-key.sh                      # into ~/.config/zcs2/ (outside the repository: the default)
#   ZCS2_KEY_DIR=/somewhere/safe tools/make-release-key.sh
#
# Every update of the app must be signed with this same key: Android refuses to install an update signed with
# another, and Google Play refuses to accept it. Back up BOTH files (release.jks and release.properties) somewhere
# safe and offline (a password manager, an encrypted USB stick). Lose them and the app can never be updated again
# under its name; leak them and someone else can ship "updates" to it. Never commit them.
set -euo pipefail

DIR="${ZCS2_KEY_DIR:-$HOME/.config/zcs2}"
KS="$DIR/release.jks"
PROPS="$DIR/release.properties"
ALIAS="zcs2-release"
DNAME="${ZCS2_KEY_DNAME:-CN=Zombie City Sandbox 2, O=instantaxtion}"

if [ -e "$KS" ] || [ -e "$PROPS" ]; then
    echo "There is already a release key in $DIR: not making another (that would lock out every update)." >&2
    exit 1
fi
mkdir -p "$DIR"
chmod 700 "$DIR"
PASS="$(head -c 33 /dev/urandom | base64 | tr -d '/+=' | head -c 32)"
umask 077
keytool -genkeypair -keystore "$KS" -storetype PKCS12 -storepass "$PASS" -keypass "$PASS" -alias "$ALIAS" \
    -keyalg RSA -keysize 4096 -validity 10950 -dname "$DNAME" >/dev/null
cat > "$PROPS" <<EOF
# The release key of Zombie City Sandbox 2 (made $(date -u +%Y-%m-%d)). Keep this file and release.jks together,
# private and backed up. build.sh reads it.
storeFile=release.jks
storePassword=$PASS
keyAlias=$ALIAS
keyPassword=$PASS
EOF
chmod 600 "$KS" "$PROPS"
echo "==> Made $KS and $PROPS"
keytool -list -v -keystore "$KS" -storepass "$PASS" -alias "$ALIAS" 2>/dev/null | grep -E "SHA256:|Valid" || true
echo "Back up both files now. Every future update must be signed with this key."
