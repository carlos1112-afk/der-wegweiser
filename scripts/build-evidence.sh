#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT="$ROOT_DIR/docs/evidence/baseline"

mkdir -p "$OUT"

cd "$ROOT_DIR"

echo "Running root npm ci..."
npm ci > "$OUT/root-npm-ci.log" 2>&1

echo "Running root build..."
npm run build > "$OUT/root-build.log" 2>&1

echo "Running root lint if present..."
npm run lint --if-present > "$OUT/root-lint.log" 2>&1

echo "Running root tests if present..."
npm test --if-present > "$OUT/root-test.log" 2>&1

cd "$ROOT_DIR/functions"

echo "Running functions npm ci..."
npm ci > "$OUT/functions-npm-ci.log" 2>&1

echo "Running functions build..."
npm run build > "$OUT/functions-build.log" 2>&1

echo "Running functions lint if present..."
npm run lint --if-present > "$OUT/functions-lint.log" 2>&1

echo "Running functions tests if present..."
npm test --if-present > "$OUT/functions-test.log" 2>&1

echo "Build evidence written to $OUT"
