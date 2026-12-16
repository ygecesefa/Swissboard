#!/bin/bash
# Gradle'sız basit APK derleme betiği
set -euo pipefail
cd "$(dirname "$0")"
SDK=${ANDROID_HOME:-$HOME/android-sdk}
BT=$SDK/build-tools/36.0.0
JAR=$SDK/platforms/android-36/android.jar
OUT=build
rm -rf $OUT && mkdir -p $OUT/classes $OUT/dex

$BT/aapt2 compile --dir res -o $OUT/res.zip
$BT/aapt2 link -o $OUT/base.apk -I $JAR --manifest AndroidManifest.xml $OUT/res.zip --java $OUT/gen --auto-add-overlay

javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath $JAR:$BT/core-lambda-stubs.jar \
  -d $OUT/classes $(find src $OUT/gen -name '*.java')
java -cp $BT/lib/d8.jar com.android.tools.r8.D8 --release --min-api 21 --lib $JAR \
  --output $OUT/dex $(find $OUT/classes -name '*.class')

cp $OUT/base.apk $OUT/unsigned.apk
(cd $OUT/dex && zip -q ../unsigned.apk classes.dex)
$BT/zipalign -f -p 4 $OUT/unsigned.apk $OUT/aligned.apk

KS=debug.keystore
[ -f $KS ] || keytool -genkeypair -keystore $KS -storepass android -keypass android \
  -alias usbhid -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=UsbHID" >/dev/null
java -jar $BT/lib/apksigner.jar sign --ks $KS --ks-pass pass:android --key-pass pass:android \
  --out ../Swissboard.apk $OUT/aligned.apk
echo "OK -> $(cd .. && pwd)/Swissboard.apk"
