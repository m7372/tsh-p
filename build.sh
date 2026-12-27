#!/bin/sh
# Shot Premium (شوت بريميوم) APK build script
set -e
SDK="${1:-/tmp/opencode/sdk}"
cd "$(dirname "$0")"
python3 tools/build_apk.py --sdk "$SDK"
cp -f out/shotpremium.apk ./shotpremium.apk
echo "==> shotpremium.apk"
