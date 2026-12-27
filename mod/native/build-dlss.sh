#!/bin/sh
# SPDX-License-Identifier: MIT
# Builds AtlasShader's DLSS bridge (needs a C++ compiler and the Vulkan headers; no NVIDIA SDK).
# usage: build-dlss.sh <minecraft game dir>      installs it; NVIDIA's DLSS files are downloaded from inside the game
#        build-dlss.sh --shim <output file>      only builds it; this is how the bundled copy is made
# Any change to atlasshader_ngx.cpp must rebuild BOTH bundled copies (common/src/main/resources/natives/): this script for
# linux-x86_64/libatlasshader_ngx.so and build-dlss.ps1 on Windows for windows-x86_64/atlasshader_ngx.dll.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
if [ "${1:-}" = --shim ]; then SHIM=${2:?usage: build-dlss.sh --shim <output file>}; else
	SHIM=${1:?usage: build-dlss.sh <game dir>}/atlasshader/dlss/libatlasshader_ngx.so; fi
mkdir -p "$(dirname "$SHIM")"
${CXX:-c++} -O2 -std=c++17 -shared -fPIC -fvisibility=hidden -fno-exceptions -fno-rtti -Wall -Wextra -o "$SHIM" "$HERE/atlasshader_ngx.cpp" -ldl -lpthread
echo "Built $SHIM"
