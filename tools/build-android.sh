#!/usr/bin/env bash
# Build the phone and watch APKs, signed when KEYSTORE and KEYSTORE_PASS are set.
# Requires JDK 17+, Gradle 8.14, and Android SDK platform 35 and build-tools 35.0.0.
# APP_ID and APP_LABEL make a copy that installs beside the normal app. SEED_JSON is for private builds only.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$ANDROID_HOME" ]]; then printf '%s\n' 'Set ANDROID_HOME or ANDROID_SDK_ROOT.' >&2; exit 1; fi
if [[ -n "${KEYSTORE:-}" ]]; then : "${KEYSTORE_PASS:?Set KEYSTORE_PASS}"; fi
"${GRADLE:-gradle}" -p "$root/android" --console=plain -q :app:assembleRelease :wear:assembleRelease
mkdir -p "$root/dist"
for part in app:PocketLift wear:PocketLift-Watch; do
  name="$root/dist/${part#*:}"
  rm -f "$name.apk"
  cp "$root/android/${part%%:*}/build/outputs/apk/release/${part%%:*}-release-unsigned.apk" "$name-unsigned.apk"
  printf '%s\n' "Unsigned APK: $name-unsigned.apk"
  if [[ -n "${KEYSTORE:-}" ]]; then
    "$ANDROID_HOME/build-tools/35.0.0/apksigner" sign --ks "$KEYSTORE" --ks-pass env:KEYSTORE_PASS --out "$name.apk" "$name-unsigned.apk"
    printf '%s\n' "Signed APK: $name.apk"
  fi
done
