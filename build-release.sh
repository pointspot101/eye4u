#!/bin/bash
# eye4u 출시 빌드: targetSdk 36, 릴리스 키로 서명, 릴리스 APK(+F-Droid/직접배포) 와 AAB(구글 플레이) 생성
# 필요: JDK 17+, aapt2, dalvik-exchange, zipalign, apksigner, jarsigner, third_party/bundle/bundletool.jar
# 비밀번호는 환경변수로: RELEASE_PASS=내비밀번호 ./build-release.sh
set -e; cd "$(dirname "$0")"
J=third_party/sdk/android.jar; KS=release/eye4u-release.keystore; ALIAS=eye4u; BT=third_party/bundle/bundletool.jar; TSDK=36
: "${RELEASE_PASS:?release 키스토어 비밀번호를 RELEASE_PASS 환경변수로 넣어 주세요}"
[ -f "$BT" ] || { mkdir -p third_party/bundle; echo "bundletool 내려받는 중..."; curl -sL -o "$BT" https://github.com/google/bundletool/releases/download/1.18.1/bundletool-all-1.18.1.jar; }

rm -rf out/rel; mkdir -p out/rel/cls out/rel/lib out/rel/gen
rm -rf assets/licenses; cp -r third_party/licenses assets/licenses

# 1) targetSdk 36 매니페스트
sed 's/android:targetSdkVersion="[0-9]*"/android:targetSdkVersion="36"/' AndroidManifest.xml > out/rel/AndroidManifest.xml

# 2) 공통 컴파일
aapt2 compile --dir res -o out/rel/res.zip
aapt2 link -I $J --manifest out/rel/AndroidManifest.xml -A assets -o out/rel/linked.apk out/rel/res.zip --java out/rel/gen --min-sdk-version 26 --target-sdk-version $TSDK
javac -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath $J -d out/rel/cls $(find src out/rel/gen third_party/opencv-java -name '*.java') 2>&1 | grep -E 'error|\.java:' || true
(cd out/rel/cls && jar cf ../classes.jar .)
dalvik-exchange --dex --min-sdk-version=26 --output=out/rel/classes.dex out/rel/classes.jar
cp -r third_party/jniLibs/* out/rel/lib/

# 3) 릴리스 APK (F-Droid / 직접 배포)
cp out/rel/linked.apk out/rel/apk.apk
(cd out/rel && zip -q apk.apk classes.dex && zip -q -r apk.apk lib)
zipalign -f 4 out/rel/apk.apk out/rel/apk-aligned.apk
apksigner sign --ks "$KS" --ks-pass "pass:$RELEASE_PASS" --ks-key-alias "$ALIAS" --out out/eye4u-release.apk out/rel/apk-aligned.apk
apksigner verify out/eye4u-release.apk >/dev/null && echo "릴리스 APK 서명 OK"

# 4) AAB (구글 플레이)
aapt2 link --proto-format -I $J --manifest out/rel/AndroidManifest.xml -A assets -o out/rel/proto.apk out/rel/res.zip --min-sdk-version 26 --target-sdk-version $TSDK
rm -rf out/rel/proto out/rel/mod; mkdir -p out/rel/proto out/rel/mod/manifest out/rel/mod/dex
(cd out/rel/proto && unzip -q ../proto.apk)
cp out/rel/proto/AndroidManifest.xml out/rel/mod/manifest/AndroidManifest.xml
cp out/rel/classes.dex out/rel/mod/dex/classes.dex
cp out/rel/proto/resources.pb out/rel/mod/resources.pb
[ -d out/rel/proto/res ] && cp -r out/rel/proto/res out/rel/mod/res
[ -d out/rel/proto/assets ] && cp -r out/rel/proto/assets out/rel/mod/assets
cp -r out/rel/lib out/rel/mod/lib
(cd out/rel/mod && zip -q -r -X ../base.zip ./*)
rm -f out/eye4u.aab
java -jar "$BT" build-bundle --modules=out/rel/base.zip --output=out/eye4u.aab
jarsigner -keystore "$KS" -storepass "$RELEASE_PASS" -keypass "$RELEASE_PASS" -sigalg SHA256withRSA -digestalg SHA-256 out/eye4u.aab "$ALIAS" >/dev/null && echo "AAB 서명 OK"

echo "=== 완료 ==="; ls -la out/eye4u-release.apk out/eye4u.aab
