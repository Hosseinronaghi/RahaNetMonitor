# Permanent Android channel

The package is `ir.raha.netmonitor.stable`. Build 19 is an internal upgrade baseline. The first public distribution used versionCode 20. Android 1.1.0 uses code 21. For the next release set RAHA_PREVIOUS_CODE=21. Increase this number on each subsequent release. Never change this application ID or generate a replacement key for an update.

Pinned SHA-256 certificate fingerprint

`46800a5258c5472609068d5a276793d0ad5c7e39d0fafdc5f0d354756635f0cc`

Use the existing encrypted PKCS12, alias `raha-netmonitor`. Keep key and recovery password outside this checkout. Retain independent offline copies. The release job builds unsigned packages only. On a trusted machine set ANDROID_HOME, RAHA_STORE (absolute key path), RAHA_PASSWORD_FILE (absolute password file path) and RAHA_PREVIOUS_CODE (last distributed code). Run `gradle --no-daemon -p android assembleRelease`, then `bash scripts/sign-stable.sh`. The script checks package, version, alignment and certificate. Verify a data-preserving upgrade before distribution. Do not commit secrets or use debug signing as a fallback.

## Legacy channel

# Android signing continuity

For a direct update, match the installed package and its signing certificate. RC1–RC4 used four different Android Debug public certificates. The four pinned SHA-256 fingerprints were read from the corresponding historical APKs. Public certificates do not contain the signing keys.

Run `gradle --no-daemon -PlegacyUpdate=true -p android assembleRelease` on a trusted computer with the existing keystore available outside the checkout. Pass RAHA_BASE (RC1, RC2, RC3 or RC4), ANDROID_HOME, RAHA_STORE (path), RAHA_ALIAS, RAHA_STORE_PASSWORD and RAHA_KEY_PASSWORD through a secret manager and invoke `bash scripts/sign-update.sh`. The script checks both the input certificate and the signed output. It refuses to substitute a new key. Test the verified APK on a copy of the corresponding old install with representative non-sensitive data before distributing it.

Once the manual workflow is on the default branch, the same guard can run in a protected android-release environment with secrets RAHA_KEYSTORE_B64, RAHA_ALIAS, RAHA_STORE_PASSWORD and RAHA_KEY_PASSWORD. Review the exact commit before authorizing it. Never publish key material, credentials or logs containing them. Keep an independent encrypted offline backup. The legacy workflow remains separate from the permanent distribution channel.

Windows standalone and Lite read existing per-user JSONL files. Close the old app first. Backup before switching. A publisher certificate is required for an Authenticode-signed distribution.
