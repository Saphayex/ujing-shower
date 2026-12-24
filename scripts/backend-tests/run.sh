#!/bin/sh
set -eu
project=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT HUP INT TERM
if command -v javac >/dev/null 2>&1; then
  javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 -d "$out" "$project"/app/src/main/java/com/dot/ujingshower/backend/*.java $(ls "$project"/scripts/backend-tests/*.java | grep -v OpGateActualTest)
else
  java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -Xlint:-options -encoding UTF-8 -d "$out" "$project"/app/src/main/java/com/dot/ujingshower/backend/*.java $(ls "$project"/scripts/backend-tests/*.java | grep -v OpGateActualTest)
fi
java -cp "$out" com.dot.ujingshower.backend.ShowerControllerTest
java -cp "$out" com.dot.ujingshower.backend.CommunityPayloadReaderTest
java -cp "$out" com.dot.ujingshower.backend.NativeFlowTest
java -cp "$out" com.dot.ujingshower.backend.HttpsFixtureTest
java -cp "$out" com.dot.ujingshower.backend.CommunityLoginTest
java -cp "$out" com.dot.ujingshower.backend.CommunityShowerTest
java -cp "$out" com.dot.ujingshower.backend.SafeStateRegressionTest
java -cp "$out" com.dot.ujingshower.backend.ConcurrencyBoundaryTest
# Actual OpGate lock test (needs android.jar stubs for compile only)
AJ="$project/tooling/android-sdk/platforms/android-37.0/android.jar"
if [ -f "$AJ" ]; then
  javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 -cp "$AJ" -d "$out" "$project"/app/src/main/java/com/dot/ujingshower/ui/OpGate.java "$project"/app/src/main/java/com/dot/ujingshower/ui/WidgetCodeStore.java "$project"/scripts/backend-tests/OpGateActualTest.java
  java -cp "$out:$AJ" com.dot.ujingshower.backend.OpGateActualTest
fi
