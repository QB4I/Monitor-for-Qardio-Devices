#!/usr/bin/env bash
# Compile only continuity dependencies from the current product tree.
set -euo pipefail

HERE=$(cd -- "$(dirname -- "$0")" && pwd)
SOURCE=$(realpath -- "${1:-$HERE/../..}")
TOOLS=${QARDIO_TEST_TOOLS:-$SOURCE/tools}
JDK="$TOOLS/jdk-21.0.13+9/bin"
SOURCE_DIR="$SOURCE/src/org/qardiocore/lab"
JSON_JAR="$TOOLS/json.jar"

umask 077
WORK=$(mktemp -d "$HERE/.continuity-java.XXXXXXXX")
trap 'find "$WORK" -type f -delete; find "$WORK" -depth -type d -empty -delete' EXIT
"$JDK/javac" -encoding UTF-8 -cp "$JSON_JAR" -d "$WORK" \
  "$SOURCE_DIR/Protocol.java" \
  "$SOURCE_DIR/CoreDecoder.java" \
  "$SOURCE_DIR/CounterEvidence.java" \
  "$SOURCE_DIR/PreviewDecoder.java" \
  "$SOURCE_DIR/LiveTail.java" \
  "$SOURCE_DIR/DisplayPipeline.java" \
  "$SOURCE_DIR/DisplayBaseline.java" \
  "$SOURCE_DIR/LiveDisplayProjection.java" \
  "$HERE/CurrentContinuityRegression.java"
"$JDK/java" -ea -cp "$WORK:$JSON_JAR" org.qardiocore.lab.CurrentContinuityRegression

