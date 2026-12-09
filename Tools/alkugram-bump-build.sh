#!/bin/sh
# AlkuGram: hands out the next sequential build number (versionCode base, shown as «сборка N»).
# Run before a release build and commit the result.
set -e
FILE="$(dirname "$0")/../alkugram-build-number"
N=$(($(cat "$FILE") + 1))
echo "$N" > "$FILE"
echo "AlkuGram build $N"
