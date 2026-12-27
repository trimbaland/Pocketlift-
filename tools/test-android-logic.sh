#!/usr/bin/env bash
# Runs the shared widget/panel rules on the JVM. Usage: test-android-logic.sh snapshot.json
# Needs JDK 17+ and Android's org.json (Debian/Ubuntu: libandroid-json-org-java).
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
json="${JSON_JAR:-/usr/share/java/json-android.jar}"
out="$root/build/jvm-test"
mkdir -p "$out"
javac -encoding UTF-8 -cp "$json" -d "$out" \
  "$root/android/app/src/main/java/app/pocketlift/motion/Plan.java" "$root/tests/java/app/pocketlift/motion/PlanTest.java"
java -cp "$out:$json" app.pocketlift.motion.PlanTest "$1"
