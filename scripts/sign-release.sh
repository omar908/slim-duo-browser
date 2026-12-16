#!/usr/bin/env bash
# Secrets are provided only to this step, never as command-line passwords.
set -euo pipefail
set +x
: "${ANDROID_KEYSTORE_BASE64:?Missing release keystore secret}"
: "${ANDROID_KEYSTORE_PASSWORD:?Missing keystore password secret}"
: "${ANDROID_KEY_ALIAS:?Missing key alias secret}"
: "${ANDROID_KEY_PASSWORD:?Missing key password secret}"
: "${RUNNER_TEMP:?Missing temporary directory}"
tools="${ANDROID_HOME:?Missing Android SDK}/build-tools/34.0.0"
keystore="$(mktemp "$RUNNER_TEMP/release-key.XXXXXX")"
trap 'rm -f "$keystore"' EXIT
chmod 600 "$keystore"
printf '%s' "$ANDROID_KEYSTORE_BASE64" | base64 --decode > "$keystore"
mkdir -p dist
"$tools/zipalign" -f 4 app/build/outputs/apk/release/app-release-unsigned.apk "$RUNNER_TEMP/aligned.apk"
"$tools/apksigner" sign --ks "$keystore" --ks-key-alias "$ANDROID_KEY_ALIAS" \
  --ks-pass env:ANDROID_KEYSTORE_PASSWORD --key-pass env:ANDROID_KEY_PASSWORD \
  --out "dist/Slim-Duo-Browser-${RELEASE_TAG:?Missing release tag}.apk" "$RUNNER_TEMP/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "dist/Slim-Duo-Browser-$RELEASE_TAG.apk" > dist/signing-certificate.txt
"$tools/zipalign" -c 4 "dist/Slim-Duo-Browser-$RELEASE_TAG.apk"
