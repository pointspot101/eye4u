#!/bin/bash
# 큰 파일(모델·라이브러리)은 GitHub 릴리스의 APK에서 꺼내고, 안드로이드 플랫폼 파일은 내려받는다. 처음 한 번만 실행.
set -e; cd "$(dirname "$0")"; A="${1:-../eye4u.apk}"
[ -f "$A" ] || { A=$(mktemp); curl -fL -o "$A" https://github.com/pointspot101/eye4u/releases/download/v0.20/eye4u.apk; }
unzip -q -o "$A" 'assets/models/*' -d . ; mkdir -p third_party/jniLibs third_party/sdk
T=$(mktemp -d); unzip -q -o "$A" 'lib/*' -d "$T"; cp -r "$T"/lib/* third_party/jniLibs/; rm -rf "$T"
[ -f third_party/sdk/android.jar ] || curl -fL -o third_party/sdk/android.jar https://raw.githubusercontent.com/Sable/android-platforms/master/android-34/android.jar
