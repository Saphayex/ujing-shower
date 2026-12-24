#!/bin/sh
set -eu
root=$(CDPATH= cd -- "$(dirname "$0")/../.." && pwd)
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d "$out" \
 "$root/app/src/main/java/com/dot/ujingshower/ui/ShowerViewPolicy.java" \
 "$root/scripts/ui-tests/ShowerViewSafetyChecks.java"
java -cp "$out" ShowerViewSafetyChecks
