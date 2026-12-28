#!/usr/bin/env bash
# Offline signing only. Refuse to replace the production key or accept a different package.
set -euo pipefail
umask 077
: "${RAHA_STORE:?Existing PKCS12 file required}" "${RAHA_PASSWORD_FILE:?Password file required}"
: "${ANDROID_HOME:?Android SDK path required}"
input=${1:-android/app/build/outputs/apk/release/app-release-unsigned.apk}
tools="$ANDROID_HOME/build-tools/35.0.0"
expected=46800a5258c5472609068d5a276793d0ad5c7e39d0fafdc5f0d354756635f0cc
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
keytool -exportcert -alias raha-netmonitor -keystore "$RAHA_STORE" -storetype PKCS12 -storepass:file "$RAHA_PASSWORD_FILE" -file "$tmp/cert.der"
test "$(sha256sum "$tmp/cert.der" | cut -d' ' -f1)" = "$expected"
"$tools/aapt" dump badging "$input" > "$tmp/manifest"
grep -q "^package: name='ir.raha.netmonitor.stable' " "$tmp/manifest"
code=$(sed -n "s/^package:.*versionCode='\([0-9]*\)'.*/\1/p" "$tmp/manifest")
test "$code" -gt "${RAHA_PREVIOUS_CODE:-19}"
"$tools/zipalign" -c 4 "$input"
"$tools/apksigner" sign --ks "$RAHA_STORE" --ks-type PKCS12 --ks-key-alias raha-netmonitor --ks-pass "file:$RAHA_PASSWORD_FILE" --v4-signing-enabled false --out "$tmp/new.apk" "$input"
"$tools/apksigner" verify --verbose --print-certs "$tmp/new.apk" > "$tmp/verified"
grep -Fxq "Signer #1 certificate SHA-256 digest: $expected" "$tmp/verified"
mkdir -p android/build/verified
dest="android/build/verified/RahaNetMonitor-$code.apk"
test ! -e "$dest"
cp "$tmp/new.apk" "$dest"
sha256sum "$dest"
