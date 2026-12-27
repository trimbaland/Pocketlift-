#!/usr/bin/env bash
# Build an unsigned APK. Requires JDK 17, Python 3, zip, Android SDK platform 35 and build-tools.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [[ -z "$sdk" ]]; then printf '%s\n' 'Set ANDROID_HOME or ANDROID_SDK_ROOT.' >&2; exit 1; fi
jar="${ANDROID_JAR:-$sdk/platforms/android-35/android.jar}"
bt="${ANDROID_BUILD_TOOLS:-$sdk/build-tools/35.0.0}"
src="$root/android/app/src/main"
out="$root/build/android"
rm -rf "$out"
mkdir -p "$out/assets" "$out/classes" "$out/dex" "$root/dist"
python3 "$root/tools/bundle.py" "$root/web/index.html" "$out/assets/index.html"
"$bt/aapt2" compile --dir "$src/res" -o "$out/resources.zip"
"$bt/aapt2" link -I "$jar" --manifest "$src/AndroidManifest.xml" \
  -A "$out/assets" -o "$out/base.apk" "$out/resources.zip"
if [[ -n "${ECJ_JAR:-}" ]]; then
  java -jar "$ECJ_JAR" -1.8 -proc:none -encoding UTF-8 -classpath "$jar" -d "$out/classes" \
    "$src/java/app/pocketlift/motion/MainActivity.java"
else
  javac --release 8 -encoding UTF-8 -classpath "$jar" -d "$out/classes" \
    "$src/java/app/pocketlift/motion/MainActivity.java"
fi
"$bt/d8" --min-api 26 --lib "$jar" --output "$out/dex" \
  "$out/classes/app/pocketlift/motion/MainActivity.class"
(cd "$out/dex" && zip -q -j "$out/base.apk" classes.dex)
"$bt/zipalign" -f 4 "$out/base.apk" "$root/dist/PocketLift-unsigned.apk"
printf '%s\n' "Unsigned APK: $root/dist/PocketLift-unsigned.apk"
