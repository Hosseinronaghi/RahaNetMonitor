# Android signing continuity

For a direct update, match the installed package and its signing certificate. RC1–RC4 used four different Android Debug public certificates. The four pinned SHA-256 fingerprints were read from the corresponding historical APKs. Public certificates do not contain the signing keys.

Run `gradle --no-daemon -p android assembleRelease` on a trusted computer with the existing keystore available outside the checkout. Pass RAHA_BASE (RC1, RC2, RC3 or RC4), ANDROID_HOME, RAHA_STORE (path), RAHA_ALIAS, RAHA_STORE_PASSWORD and RAHA_KEY_PASSWORD through a secret manager and invoke `bash scripts/sign-update.sh`. The script checks both the input certificate and the signed output. It refuses to substitute a new key. Test the verified APK on a copy of the corresponding old install with representative non-sensitive data before distributing it.

Once the manual workflow is on the default branch, the same guard can run in a protected android-release environment with secrets RAHA_KEYSTORE_B64, RAHA_ALIAS, RAHA_STORE_PASSWORD and RAHA_KEY_PASSWORD. Review the exact commit before authorizing it. Never publish key material, credentials or logs containing them. Keep an independent encrypted offline backup. The automated Preview is isolated from the legacy application. For a permanent distribution channel, use a stable protected key and increasing version codes.

Windows standalone and Lite read existing per-user JSONL files. Close the old app first. Backup before switching. A publisher certificate is required for an Authenticode-signed distribution.
