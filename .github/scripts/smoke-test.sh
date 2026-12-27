#!/usr/bin/env bash
# Rauchtest im Emulator (seit v1.15): installieren, starten, nach
# Abstürzen suchen, Bildschirmfoto + UI-Baum sichern. Schlägt fehl,
# wenn die App abstürzt oder nicht läuft.
set -u
PKG=io.github.hosslabs_ai.copyscreentext
CODE=de.uireader.app
mkdir -p smoke
APK=$(ls CopyScreenText-v*.apk | head -1)
echo "Installiere $APK"
adb install -r "$APK" || exit 1
adb logcat -c
adb shell am start -W -n "$PKG/$CODE.MainActivity" || exit 1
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
adb shell settings put secure enabled_accessibility_services "$PKG/$CODE.A11yReaderService"
adb shell settings put secure accessibility_enabled 1
sleep 3
adb shell am start -W -n "$PKG/$CODE.MainActivity"
sleep 5
adb exec-out screencap -p > smoke/3-mit-bedienungshilfe.png

# Symbol einschalten und die Fenster einmal durchgehen. Gelesen wird die
# Startseite von CST selbst; fotografiert wird jeder Schritt.
tap() { # tap <Text>: tippt auf das erste Element mit diesem Text
  adb shell uiautomator dump --windows /data/local/tmp/w.xml >/dev/null 2>&1
  adb shell cat /data/local/tmp/w.xml > smoke/w.xml 2>/dev/null
  POS=$(python3 .github/scripts/find.py smoke/w.xml "$1")
  sleep 3
  if [ -z "$POS" ]; then echo "::warning::Nicht gefunden: $1"; return 1; fi
  adb shell input tap $POS
  sleep 3
}
shot() { adb exec-out screencap -p > "smoke/$1.png"; }
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
tap "Show floating icon" || { adb shell input swipe 500 1500 500 700 300; sleep 2; tap "Show floating icon"; }
shot 4-symbol
tap "Copy" && shot 5-menue
tap "Pick one piece"; shot 6-markieren
tap "CST — Copy Screen Text" && shot 7-umfang
tap "Just this piece"; shot 8-verfeinern
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_BACK; sleep 2; shot 9-zu
adb shell am start -W -n "$PKG/$CODE.MainActivity"; sleep 3
tap "Copy" && tap "Draw a frame"; shot 10-rahmen
adb shell input swipe 200 900 800 1200 1200; sleep 2; shot 11-rahmen-steht
tap "OK"; sleep 2; shot 12-rahmen-kopiert
tap "Copy" && tap "Translate chat" && tap "Just write"; shot 13-chat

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
if grep -q "v2\." smoke/2-startseite.xml 2>/dev/null; then
  echo "Versionsanzeige gefunden."
else
  echo "::warning::Versionsanzeige auf der Startseite nicht gefunden (siehe 2-startseite.png)"
fi
[ $FAIL -eq 0 ] && echo "Rauchtest bestanden."
exit $FAIL
