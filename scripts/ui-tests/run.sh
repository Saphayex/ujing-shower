#!/bin/sh
# Pure-Java login view-state tests. Does not launch an emulator or contact U净.
set -eu
root=$(CDPATH= cd -- "$(dirname "$0")/../.." && pwd)
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d "$out" \
 "$root"/app/src/main/java/com/dot/ujingshower/backend/*.java \
 "$root/app/src/main/java/com/dot/ujingshower/ui/LoginPresentation.java" \
 "$root/scripts/ui-tests/PresentationChecks.java"
java -cp "$out" PresentationChecks
