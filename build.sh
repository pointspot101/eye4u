#!/bin/bash
# 필요: JDK 17 이상, aapt2, dalvik-exchange, zipalign, apksigner (우분투: apt install aapt dalvik-exchange zipalign apksigner)
set -e; cd "$(dirname "$0")"; J=third_party/sdk/android.jar; rm -rf out/apk; mkdir -p out/apk/cls out/apk/lib out/apk/gen
rm -rf assets/licenses; cp -r third_party/licenses assets/licenses      # 공개 소프트웨어 고지를 앱에 함께 넣는다
aapt2 compile --dir res -o out/apk/res.zip
aapt2 link -I $J --manifest AndroidManifest.xml -A assets -o out/apk/base.apk out/apk/res.zip --java out/apk/gen --min-sdk-version 26 --target-sdk-version 34
javac -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath $J -d out/apk/cls $(find src out/apk/gen third_party/opencv-java -name '*.java') 2>&1 | grep -E 'error|\.java:' || true
(cd out/apk/cls && jar cf ../classes.jar .)
dalvik-exchange --dex --min-sdk-version=26 --output=out/apk/classes.dex out/apk/classes.jar
cp -r third_party/jniLibs/* out/apk/lib/
(cd out/apk && zip -q base.apk classes.dex && zip -q -r base.apk lib)
zipalign -f 4 out/apk/base.apk out/apk/aligned.apk
[ -f test.keystore ] || keytool -genkeypair -keystore test.keystore -storepass android -alias test -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=eye4u test"
apksigner sign --ks test.keystore --ks-pass pass:android --ks-key-alias test --out out/eye4u.apk out/apk/aligned.apk
apksigner verify --verbose out/eye4u.apk | head -5; ls -la out/eye4u.apk
