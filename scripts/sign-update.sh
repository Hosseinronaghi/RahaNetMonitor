#!/usr/bin/env bash
# Sign a release only for a known existing certificate. Never generate a replacement here.
set -euo pipefail
umask 077
: "${RAHA_STORE:?Keystore path required}" "${RAHA_ALIAS:?Signing alias required}"
: "${RAHA_STORE_PASSWORD:?Store password required}" "${RAHA_KEY_PASSWORD:?Key password required}"
case "${RAHA_BASE:?Set RAHA_BASE to the installed RC}" in
 RC1) expected=dc7184e20041e058366d9369e35a71c65b01c254cf9ca7a1db42586877a9d913 ;;
 RC2) expected=19b493ec91067406e5ebe67935050f0fc1818f398938173739e037f2cfbc26c9 ;;
 RC3) expected=f46d30551ee0b2782d3fd84c8e8425281e1d709aede7fd81878e29d6291f3a9b ;;
 RC4) expected=695aa033326854e695af2735b871da4ed01665955e2214c7ae94146dcc975280 ;;
 *) echo "No trusted certificate for this release" >&2; exit 1 ;;
esac
tools="${ANDROID_HOME:?}/build-tools/35.0.0"
input=android/app/build/outputs/apk/release/app-release-unsigned.apk
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
keytool -exportcert -alias "$RAHA_ALIAS" -keystore "$RAHA_STORE" -storepass:env RAHA_STORE_PASSWORD -file "$tmp/certificate.der"
test "$(sha256sum "$tmp/certificate.der" | cut -d' ' -f1)" = "$expected"
"$tools/aapt" dump badging "$input" >"$tmp/manifest"
grep -q "^package: name='ir.raha.netmonitor' " "$tmp/manifest"
code=$(sed -n "s/^package:.*versionCode='\([0-9]*\)'.*/\1/p" "$tmp/manifest")
test "$code" -gt 9
"$tools/apksigner" sign --ks "$RAHA_STORE" --ks-key-alias "$RAHA_ALIAS" --ks-pass env:RAHA_STORE_PASSWORD --key-pass env:RAHA_KEY_PASSWORD --out "$tmp/update.apk" "$input"
"$tools/apksigner" verify --print-certs "$tmp/update.apk" > "$tmp/result"
grep -Fq "Signer #1 certificate SHA-256 digest: $expected" "$tmp/result"
mkdir -p android/build/verified
cp "$tmp/update.apk" "android/build/verified/RahaNetMonitor-${code}-from-${RAHA_BASE}.apk"
