#!/usr/bin/env bash
# Rauchtest im Emulator (seit v1.15): installieren, starten, nach
# Abstürzen suchen, Bildschirmfoto + UI-Baum sichern. Schlägt fehl,
# wenn die App abstürzt oder nicht läuft.
set -u
PKG=de.uireader.app
mkdir -p smoke
APK=$(ls CopyScreenText-v*.apk | head -1)
echo "Installiere $APK"
adb install -r "$APK" || exit 1
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" || exit 1
sleep 8
adb exec-out screencap -p > smoke/1-start.png
adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1
adb shell cat /data/local/tmp/ui.xml > smoke/1-start.xml 2>/dev/null

# Sprachdialog beim ersten Start wegdrücken und Startseite fotografieren
adb shell input keyevent KEYCODE_BACK
sleep 3
adb exec-out screencap -p > smoke/2-startseite.png
adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1
adb shell cat /data/local/tmp/ui.xml > smoke/2-startseite.xml 2>/dev/null

# Bedienungshilfe-Dienst einschalten und App erneut öffnen
adb shell settings put secure enabled_accessibility_services "$PKG/$PKG.A11yReaderService"
adb shell settings put secure accessibility_enabled 1
sleep 3
adb shell am start -W -n "$PKG/.MainActivity"
sleep 5
adb exec-out screencap -p > smoke/3-mit-bedienungshilfe.png

adb logcat -d > smoke/logcat.txt
FAIL=0
if grep -q "FATAL EXCEPTION" smoke/logcat.txt && grep -A3 "FATAL EXCEPTION" smoke/logcat.txt | grep -q "$PKG"; then
  echo "::error::App ist abgestürzt (siehe logcat.txt im Artefakt 'rauchtest')"
  grep -A20 "FATAL EXCEPTION" smoke/logcat.txt | head -60
  FAIL=1
fi
if grep -q "ANR in $PKG" smoke/logcat.txt; then
  echo "::error::App hat nicht reagiert (ANR)"
  FAIL=1
fi
if [ -z "$(adb shell pidof $PKG | tr -d '\r')" ]; then
  echo "::error::App-Prozess läuft nicht mehr"
  FAIL=1
fi
if grep -q "v1\." smoke/2-startseite.xml 2>/dev/null; then
  echo "Versionsanzeige gefunden."
else
  echo "::warning::Versionsanzeige auf der Startseite nicht gefunden (siehe 2-startseite.png)"
fi
[ $FAIL -eq 0 ] && echo "Rauchtest bestanden."
exit $FAIL
