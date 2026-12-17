#!/usr/bin/env bash
# Manueller Fallback-Build ohne Gradle (aapt2 + javac + d8 + apksigner).
# Wird nur gebraucht, wenn der Gradle-Daemon nicht verfügbar ist;
# der normale Weg ist: ./gradlew assembleDebug
#
# Erwartet:
#   JAVA_HOME  -> JDK 17
#   SDK        -> Android SDK mit platforms/android-34 und build-tools/34.0.0
# Beispiel:
#   export JAVA_HOME=~/workspace/tools/jdk-17.0.21.1+2
#   export SDK=~/workspace/tools/android-sdk
#   ./build-manual.sh
set -e
cd "$(dirname "$0")"

: "${JAVA_HOME:?JAVA_HOME setzen (JDK 17)}"
: "${SDK:?SDK setzen (Android SDK Root)}"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$SDK/build-tools/34.0.0"
AJ="$SDK/platforms/android-34/android.jar"
B=build-manual
SHIZUKU_VERSION=13.1.5

mkdir -p "$B"/{aars,libs,compiled,gen,classes,dex}

# 1) Abhängigkeiten von Maven Central / Google Maven laden
cd "$B/aars"
[ -f api.aar ]      || curl -sL -o api.aar      "https://repo1.maven.org/maven2/dev/rikka/shizuku/api/$SHIZUKU_VERSION/api-$SHIZUKU_VERSION.aar"
[ -f provider.aar ] || curl -sL -o provider.aar "https://repo1.maven.org/maven2/dev/rikka/shizuku/provider/$SHIZUKU_VERSION/provider-$SHIZUKU_VERSION.aar"
[ -f aidl.aar ]     || curl -sL -o aidl.aar     "https://repo1.maven.org/maven2/dev/rikka/shizuku/aidl/$SHIZUKU_VERSION/aidl-$SHIZUKU_VERSION.aar"
[ -f shared.aar ]   || curl -sL -o shared.aar   "https://repo1.maven.org/maven2/dev/rikka/shizuku/shared/$SHIZUKU_VERSION/shared-$SHIZUKU_VERSION.aar"
[ -f annotation.jar ] || curl -sL -o annotation.jar "https://dl.google.com/dl/android/maven2/androidx/annotation/annotation/1.3.0/annotation-1.3.0.jar"
cd ../..
for a in api provider aidl shared; do
  unzip -p "$B/aars/$a.aar" classes.jar > "$B/libs/shizuku-$a.jar"
done
cp "$B/aars/annotation.jar" "$B/libs/annotation.jar"

# 2) Ressourcen kompilieren und linken (R.java erzeugen).
#    aapt2 braucht das package-Attribut und die aufgelöste Provider-Authority
#    im Manifest; AGP macht beides sonst automatisch.
sed -e 's|<manifest xmlns:android="http://schemas.android.com/apk/res/android">|<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="de.uireader.app">|' \
    -e 's|\${applicationId}|de.uireader.app|g' \
    app/src/main/AndroidManifest.xml > "$B/AndroidManifest.xml"
"$BT/aapt2" compile --dir app/src/main/res -o "$B/compiled/res.zip"
"$BT/aapt2" link -o "$B/app-unsigned.apk" -I "$AJ" \
  --manifest "$B/AndroidManifest.xml" --java "$B/gen" \
  --min-sdk-version 29 --target-sdk-version 34 \
  --version-code 14 --version-name 1.13 \
  "$B/compiled/res.zip"

# 3) Java kompilieren und dexen
CP="$AJ:$B/libs/shizuku-api.jar:$B/libs/shizuku-provider.jar:$B/libs/shizuku-aidl.jar:$B/libs/shizuku-shared.jar:$B/libs/annotation.jar"
javac -source 17 -target 17 -encoding UTF-8 -cp "$CP" -d "$B/classes" \
  $(find app/src/main/java "$B/gen" -name '*.java')
jar cf "$B/app-classes.jar" -C "$B/classes" .
"$BT/d8" --lib "$AJ" --output "$B/dex" "$B/app-classes.jar" \
  "$B/libs/shizuku-api.jar" "$B/libs/shizuku-provider.jar" \
  "$B/libs/shizuku-aidl.jar" "$B/libs/shizuku-shared.jar"

# 4) classes.dex ins APK-Root packen, ausrichten, signieren.
#    Fester Projekt-Keystore (derselbe Key wie v1.1 -> Updates lassen sich
#    drueberinstallieren; alle kuenftigen Versionen behalten diese Signatur).
cp "$B/app-unsigned.apk" "$B/app-with-dex.apk"
(cd "$B" && zip -q -j app-with-dex.apk dex/classes.dex)
"$BT/zipalign" -p -f 4 "$B/app-with-dex.apk" "$B/app-aligned.apk"
KS="keystore/uireader.keystore"
[ -f "$KS" ] || keytool -genkeypair -keystore "$KS" \
  -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10957 \
  -storepass android -keypass android -dname "CN=Android Debug,O=Android,C=US"
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android \
  --key-pass pass:android --out "$B/UIReader-debug.apk" "$B/app-aligned.apk"
"$BT/apksigner" verify "$B/UIReader-debug.apk"
echo "Fertig: $B/UIReader-debug.apk"
