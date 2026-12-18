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
#
# Seit v1.14 lädt der Build zusätzlich die ML-Kit-Abhängigkeiten
# (Übersetzung) von Google Maven / Maven Central: AARs werden auf ihr
# classes.jar reduziert, die Sprachmodell-Assets der Language-ID und
# die nativen Bibliotheken (nur arm64-v8a + x86_64 — Joachims Geräte
# und die Redroid-Testcontainer) wandern ins APK. Die ML-Kit-/
# GMS-Einträge im App-Manifest stehen von Hand in AndroidManifest.xml
# (der Manifest-Merger fehlt hier). Ergebnis ist ein Multi-Dex-APK.
set -e
cd "$(dirname "$0")"

: "${JAVA_HOME:?JAVA_HOME setzen (JDK 17)}"
: "${SDK:?SDK setzen (Android SDK Root)}"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$SDK/build-tools/34.0.0"
AJ="$SDK/platforms/android-34/android.jar"
B=build-manual
SHIZUKU_VERSION=13.1.5
GMAVEN="https://dl.google.com/dl/android/maven2"
CENTRAL="https://repo1.maven.org/maven2"

mkdir -p "$B"/{aars,libs,compiled,gen,classes,dex,assets,nativelibs/lib}

# 1) Abhängigkeiten laden. fetch_dep <repo> <gruppe> <artefakt> <version>
#    lädt AAR oder JAR (was es gibt) und legt das classes.jar (bei AAR)
#    bzw. das JAR selbst als libs/<artefakt>-<version>.jar ab.
fetch_dep() {
  local repo="$1" group="$2" artifact="$3" version="$4"
  local gpath="${group//.//}"
  local out="$B/libs/$artifact-$version.jar"
  if [ -f "$out" ]; then return; fi
  local base="$repo/$gpath/$artifact/$version/$artifact-$version"
  if curl -sfL -o "$B/aars/$artifact-$version.aar" "$base.aar"; then
    unzip -p "$B/aars/$artifact-$version.aar" classes.jar > "$out"
  elif curl -sfL -o "$B/aars/$artifact-$version.jar" "$base.jar"; then
    cp "$B/aars/$artifact-$version.jar" "$out"
  else
    echo "FEHLER: Abhängigkeit nicht ladbar: $group:$artifact:$version" >&2
    exit 1
  fi
}

# Shizuku (wie bisher)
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

# ML Kit Übersetzung + Laufzeit-Baum (Versionen wie in app/build.gradle
# bzw. den POMs von translate 17.0.3 / language-id 17.0.6)
fetch_dep "$GMAVEN" com.google.mlkit translate 17.0.3
fetch_dep "$GMAVEN" com.google.mlkit language-id 17.0.6
fetch_dep "$GMAVEN" com.google.mlkit language-id-common 16.1.0
fetch_dep "$GMAVEN" com.google.mlkit common 18.11.0
fetch_dep "$GMAVEN" com.google.android.gms play-services-base 18.5.0
fetch_dep "$GMAVEN" com.google.android.gms play-services-basement 18.4.0
fetch_dep "$GMAVEN" com.google.android.gms play-services-tasks 18.2.0
fetch_dep "$GMAVEN" com.google.firebase firebase-components 16.1.0
fetch_dep "$GMAVEN" com.google.firebase firebase-encoders 16.1.0
fetch_dep "$GMAVEN" com.google.firebase firebase-encoders-json 17.1.0
fetch_dep "$GMAVEN" com.google.firebase firebase-annotations 16.0.0
fetch_dep "$GMAVEN" com.google.android.datatransport transport-api 2.2.1
fetch_dep "$GMAVEN" com.google.android.datatransport transport-runtime 2.2.6
fetch_dep "$GMAVEN" com.google.android.datatransport transport-backend-cct 2.3.3
fetch_dep "$GMAVEN" androidx.core core 1.9.0
fetch_dep "$GMAVEN" androidx.collection collection 1.0.0
fetch_dep "$GMAVEN" androidx.concurrent concurrent-futures 1.0.0
fetch_dep "$GMAVEN" androidx.lifecycle lifecycle-common 2.3.1
fetch_dep "$GMAVEN" androidx.versionedparcelable versionedparcelable 1.1.1
fetch_dep "$GMAVEN" androidx.annotation annotation-experimental 1.3.0
fetch_dep "$CENTRAL" com.google.guava listenablefuture 1.0
fetch_dep "$CENTRAL" javax.inject javax.inject 1
fetch_dep "$CENTRAL" com.squareup.okhttp3 okhttp 3.0.0
fetch_dep "$CENTRAL" com.squareup.okio okio 1.6.0
fetch_dep "$CENTRAL" org.jetbrains.kotlin kotlin-stdlib 1.7.10
fetch_dep "$CENTRAL" org.jetbrains.kotlin kotlin-stdlib-common 1.7.10
fetch_dep "$CENTRAL" org.jetbrains.kotlin kotlin-stdlib-jdk7 1.6.0
fetch_dep "$CENTRAL" org.jetbrains.kotlin kotlin-stdlib-jdk8 1.6.0
fetch_dep "$CENTRAL" org.jetbrains annotations 13.0
fetch_dep "$CENTRAL" org.jetbrains.kotlinx kotlinx-coroutines-core-jvm 1.6.1
fetch_dep "$CENTRAL" org.jetbrains.kotlinx kotlinx-coroutines-android 1.6.1

# Sprachmodell-Asset der Language-ID (steckt als Asset in der AAR).
# Frisch ablegen: die AAR liefert die Datei schreibgeschützt aus,
# ein einfaches cp darüber würde beim zweiten Build scheitern.
rm -rf "$B/assets" "$B/langid-aar"
mkdir -p "$B/assets"
unzip -o -q "$B/aars/language-id-17.0.6.aar" 'assets/*' -d "$B/langid-aar"
cp "$B/langid-aar/assets/"* "$B/assets/"
chmod +w "$B/assets/"*
# Native Bibliotheken (nur die zwei gebrauchten ABIs) aus beiden AARs
for abi in arm64-v8a x86_64; do
  mkdir -p "$B/nativelibs/lib/$abi"
  unzip -o -q -j "$B/aars/translate-17.0.3.aar" "jni/$abi/libtranslate_jni.so" -d "$B/nativelibs/lib/$abi"
  unzip -o -q -j "$B/aars/language-id-17.0.6.aar" "jni/$abi/liblanguage_id_l2c_jni.so" -d "$B/nativelibs/lib/$abi"
done
# Roh-Ressourcen der Translate-Bibliothek unter gleichem Namen mit ins
# App-Paket (die Bibliothek sucht sie zur Laufzeit per Name).
mkdir -p "$B/reslib/res/raw" "$B/reslib/res/xml"
unzip -o -q -j "$B/aars/translate-17.0.3.aar" 'res/raw/translate_models_metadata.json' -d "$B/reslib/res/raw"
unzip -o -q -j "$B/aars/translate-17.0.3.aar" 'res/xml/rapid_response_client_defaults.xml' -d "$B/reslib/res/xml"

# 2) Ressourcen kompilieren und linken (R.java erzeugen).
#    aapt2 braucht das package-Attribut und die aufgelöste Provider-Authority
#    im Manifest; AGP macht beides sonst automatisch.
sed -e 's|<manifest xmlns:android="http://schemas.android.com/apk/res/android">|<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="de.uireader.app">|' \
    -e 's|\${applicationId}|de.uireader.app|g' \
    app/src/main/AndroidManifest.xml > "$B/AndroidManifest.xml"
"$BT/aapt2" compile --dir app/src/main/res -o "$B/compiled/res.zip"
"$BT/aapt2" compile --dir "$B/reslib/res" -o "$B/compiled/reslib.zip"
"$BT/aapt2" link -o "$B/app-unsigned.apk" -I "$AJ" \
  --manifest "$B/AndroidManifest.xml" --java "$B/gen" \
  -A "$B/assets" \
  --min-sdk-version 29 --target-sdk-version 34 \
  --version-code 17 --version-name 1.14.1 \
  --output-text-symbols "$B/symbols.txt" \
  "$B/compiled/res.zip" "$B/compiled/reslib.zip"

# 2b) R-Klassen der Bibliotheken erzeugen. Bibliotheks-Code verweist
#     auf eigene R-Klassen (z. B. com.google.mlkit.nl.translate.R$xml);
#     AGP wuerde sie erzeugen, die manuelle Pipeline muss es selbst
#     tun — sonst NoClassDefFoundError zur Laufzeit. IDs kommen aus
#     der Symboltabelle des Link-Laufs.
echo "== Bibliotheks-R =="
rm -rf "$B/genlib"
python3 tools/gen_library_r.py "$B/symbols.txt" "$B/genlib" \
  "$B/aars/core-1.9.0.aar:androidx.core" \
  "$B/aars/play-services-base-18.5.0.aar:com.google.android.gms.base" \
  "$B/aars/play-services-basement-18.4.0.aar:com.google.android.gms.common" \
  "$B/aars/translate-17.0.3.aar:com.google.mlkit.nl.translate"

# 3) Java kompilieren und dexen (Multi-Dex: GMS/ML Kit sprengen die
#    64K-Methoden-Grenze eines einzelnen Dex)
CP="$AJ"
for jar in "$B"/libs/*.jar; do CP="$CP:$jar"; done
javac -source 17 -target 17 -encoding UTF-8 -cp "$CP" -d "$B/classes" \
  $(find app/src/main/java "$B/gen" "$B/genlib" -name '*.java')
jar cf "$B/app-classes.jar" -C "$B/classes" .
rm -f "$B"/dex/*.dex
"$BT/d8" --lib "$AJ" --output "$B/dex" "$B/app-classes.jar" "$B"/libs/*.jar

# 4) Dex-Dateien und native Bibliotheken ins APK packen, ausrichten,
#    signieren. Fester Projekt-Keystore (derselbe Key wie v1.1 ->
#    Updates lassen sich drueberinstallieren; alle kuenftigen
#    Versionen behalten diese Signatur).
cp "$B/app-unsigned.apk" "$B/app-with-dex.apk"
(cd "$B" && zip -q -j app-with-dex.apk dex/classes*.dex)
(cd "$B/nativelibs" && zip -q -r ../app-with-dex.apk lib)
"$BT/zipalign" -p -f 4 "$B/app-with-dex.apk" "$B/app-aligned.apk"
KS="keystore/uireader.keystore"
[ -f "$KS" ] || keytool -genkeypair -keystore "$KS" \
  -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10957 \
  -storepass android -keypass android -dname "CN=Android Debug,O=Android,C=US"
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android \
  --key-pass pass:android --out "$B/UIReader-debug.apk" "$B/app-aligned.apk"
"$BT/apksigner" verify "$B/UIReader-debug.apk"
echo "Fertig: $B/UIReader-debug.apk"
