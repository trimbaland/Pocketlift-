#!/usr/bin/env bash
# Build an APK, signed when KEYSTORE (and KEYSTORE_PASS) are set. Requires JDK 17, Python 3, zip, Android SDK platform 35 and build-tools.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [[ -z "$sdk" ]]; then printf '%s\n' 'Set ANDROID_HOME or ANDROID_SDK_ROOT.' >&2; exit 1; fi
jar="${ANDROID_JAR:-$sdk/platforms/android-35/android.jar}"
bt="${ANDROID_BUILD_TOOLS:-$sdk/build-tools/35.0.0}"
src="$root/android/app/src/main"
out="$root/build/android"
rm -rf "$out"
mkdir -p "$out/gen" "$out/assets" "$out/classes" "$out/dex" "$root/dist"
cp "$root/web/index.html" "$out/assets/"
cp -r "$root/web/assets" "$out/assets/assets"
# Private builds only: carry the owner's backup. Never commit that file or share the resulting APK.
if [[ -n "${SEED_JSON:-}" ]]; then cp "$SEED_JSON" "$out/assets/seed.json"; fi
"$bt/aapt2" compile --dir "$src/res" -o "$out/resources.zip"
# APP_ID and APP_LABEL make a copy that installs beside the normal app, with its own data.
sed -e "s/package=\"app.pocketlift\"/package=\"${APP_ID:-app.pocketlift}\"/" \
  -e "s/<application android:label=\"PocketLift\"/<application android:label=\"${APP_LABEL:-PocketLift}\"/" \
  "$src/AndroidManifest.xml" > "$out/AndroidManifest.xml"
"$bt/aapt2" link -I "$jar" --manifest "$out/AndroidManifest.xml" \
  --custom-package app.pocketlift --java "$out/gen" -A "$out/assets" -o "$out/base.apk" "$out/resources.zip"
mapfile -t sources < <(find "$src/java" "$out/gen" -name '*.java')
if [[ -n "${ECJ_JAR:-}" ]]; then
  java -jar "$ECJ_JAR" -1.8 -proc:none -encoding UTF-8 -classpath "$jar" -d "$out/classes" \
    "${sources[@]}"
else
  javac --release 8 -encoding UTF-8 -classpath "$jar" -d "$out/classes" \
    "${sources[@]}"
fi
if [[ -x "$bt/d8" ]]; then
  find "$out/classes" -name '*.class' -print0 | xargs -0 "$bt/d8" --min-api 26 --lib "$jar" --output "$out/dex"
else
  "$bt/dx" --dex --min-sdk-version=26 --output="$out/dex/classes.dex" "$out/classes"
fi
(cd "$out/dex" && zip -q -j "$out/base.apk" classes.dex)
"$bt/zipalign" -f 4 "$out/base.apk" "$root/dist/PocketLift-unsigned.apk"
printf '%s\n' "Unsigned APK: $root/dist/PocketLift-unsigned.apk"
if [[ -n "${KEYSTORE:-}" ]]; then
  "$bt/apksigner" sign --ks "$KEYSTORE" --ks-pass "pass:${KEYSTORE_PASS:?Set KEYSTORE_PASS}" \
    --out "$root/dist/PocketLift.apk" "$root/dist/PocketLift-unsigned.apk"
  printf '%s\n' "Signed APK: $root/dist/PocketLift.apk"
fi
