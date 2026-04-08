#!/usr/bin/env bash
# Build EMPTAXPR and FEDTAXCA using GnuCOBOL.
# Run from anywhere: cd cbl && ./build.sh
set -euo pipefail

CBL="$(cd "$(dirname "$0")" && pwd)"
SRC="$CBL/src"
COPY="$CBL/copy"
BUILD="$CBL/build"

mkdir -p "$BUILD"
cd "$BUILD"

echo "=== Compiling FEDTAXCA (subprogram) ==="
cobc -c -I "$COPY" "$SRC/FEDTAXCA.cbl"

echo "=== Compiling & linking EMPTAXPR (main) ==="
cobc -x -I "$COPY" "$SRC/EMPTAXPR.cbl" FEDTAXCA.o -o emp-tax-proc

echo ""
echo "Build successful -> cbl/build/emp-tax-proc"
