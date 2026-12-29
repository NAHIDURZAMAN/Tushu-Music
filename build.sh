#!/bin/bash
# Builds TushuMusic.apk. Usage: ./build.sh ["Name under the icon"]
set -e
cd "$(dirname "$0")"
SDK=${ANDROID_SDK:-$HOME/tools/android-sdk}; BT=$SDK/build-tools/35.0.0; JAR=$SDK/platforms/android-35/android.jar
export JAVA_HOME=${JDK:-$HOME/tools/jdk17}; export PATH=$JAVA_HOME/bin:$PATH
rm -rf build; mkdir -p build/gen build/cls build/dex
if [ -n "$1" ]; then   # another name for the icon, without changing the source
  sed "s/android:label=\"Tushu Music\"/android:label=\"$(printf '%s' "$1" | tr -d '\\/&"<>')\"/" AndroidManifest.xml > build/AndroidManifest.xml
else cp AndroidManifest.xml build/AndroidManifest.xml; fi
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/app.apk -I "$JAR" --manifest build/AndroidManifest.xml --java build/gen build/res.zip
javac -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$JAR:$BT/core-lambda-stubs.jar" -d build/cls $(find src build/gen -name '*.java')
"$BT/d8" --release --min-api 26 --lib "$JAR" --output build/dex $(find build/cls -name '*.class')
(cd build/dex && zip -q ../app.apk classes.dex)
"$BT/zipalign" -f 4 build/app.apk build/aligned.apk
# The key is needed to update the app later without uninstalling it. Keep the key folder.
if [ ! -f key/app.jks ]; then
  mkdir -p key; chmod 700 key; (umask 077; head -c 24 /dev/urandom | base64 | tr -d '/+=' > key/pass)
  keytool -genkeypair -keystore key/app.jks -storepass:file key/pass -keypass:file key/pass -alias app -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Simple Music" 2>/dev/null
fi
"$BT/apksigner" sign --ks key/app.jks --ks-pass file:key/pass --out TushuMusic.apk build/aligned.apk
rm -f TushuMusic.apk.idsig; "$BT/apksigner" verify TushuMusic.apk && ls -l TushuMusic.apk
