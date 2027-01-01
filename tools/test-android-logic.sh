#!/usr/bin/env bash
# Runs the shared widget, panel and watch rules on the JVM. Usage: test-android-logic.sh snapshot.json
# Needs JDK 17+ and Android's org.json (Debian/Ubuntu: libandroid-json-org-java), or set JSON_JAR.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
json="${JSON_JAR:-/usr/share/java/json-android.jar}"
out="$root/build/jvm-test"
mkdir -p "$out"
javac -encoding UTF-8 -cp "$json" -d "$out" "$root"/android/shared/app/pocketlift/motion/*.java "$root"/tests/java/app/pocketlift/motion/*.java
for test in PlanTest WatchSyncTest; do java -cp "$out:$json" "app.pocketlift.motion.$test" "$1"; done
