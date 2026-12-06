#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT="$ROOT_DIR/docs/evidence/baseline"

mkdir -p "$OUT"

date -u > "$OUT/date.txt"
git -C "$ROOT_DIR" rev-parse HEAD > "$OUT/commit.txt"
git -C "$ROOT_DIR" status --porcelain > "$OUT/git-status.txt"
node -v > "$OUT/node-version.txt"
npm -v > "$OUT/npm-version.txt"

echo "Baseline evidence written to $OUT"
