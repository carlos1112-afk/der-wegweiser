#!/usr/bin/env bash
# Generates Python gRPC stubs from the Android emulator protos into the Artix disk (not the repo).
set -euo pipefail
SDK="${ANDROID_HOME:-/mnt/artix/home/carlos/Android/Sdk}"
GEN=/mnt/artix/alma-large/wegweiser/grpc-gen
VENV=/mnt/artix/alma-large/wegweiser/venv-ble
mkdir -p "$GEN"
"$VENV/bin/python" -m grpc_tools.protoc \
  -I"$SDK/emulator/lib" \
  --python_out="$GEN" --grpc_python_out="$GEN" \
  emulator_controller.proto emulated_bluetooth.proto emulated_bluetooth_device.proto grpc_endpoint_description.proto
echo "stubs -> $GEN"
