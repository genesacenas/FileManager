#!/bin/sh
# Gradle-free build: aapt2 + javac + d8 + zipalign + apksigner
# Needs: JDK 11+, Android SDK (build-tools + one platform). Set ANDROID_HOME first.
set -e
SDK=${ANDROID_HOME:-$ANDROID_SDK_ROOT}
BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
AJ=$(ls -d "$SDK"/platforms/android-*/android.jar | sort -V | tail -1)
rm -rf build; mkdir -p build/gen build/obj build/dex
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$AJ" --manifest AndroidManifest.xml --java build/gen build/res.zip
javac -source 8 -target 8 -classpath "$AJ" -d build/obj $(find src build/gen -name '*.java')
"$BT/d8" --lib "$AJ" --min-api 24 --output build/dex $(find build/obj -name '*.class')
zip -q -j build/unsigned.apk build/dex/classes.dex
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
if [ -n "$KEYSTORE_B64" ]; then
  echo "$KEYSTORE_B64" | base64 -d > release.keystore
  "$BT/apksigner" sign --ks release.keystore --ks-pass pass:android --key-pass pass:android --out FileManager.apk build/aligned.apk
  rm -f release.keystore
  echo "Signed with the fixed key (KEYSTORE_B64)."
else
  [ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -storepass android -keypass android -alias key -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=File Manager"
  "$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android --out FileManager.apk build/aligned.apk
  echo "Signed with the local debug key (no KEYSTORE_B64 in env)."
fi
echo "Built FileManager.apk"
