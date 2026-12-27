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

# Symbol einschalten und jedes Fenster einmal bedienen. Gelesen wird die
# Startseite von CST selbst; jeder Schritt wird fotografiert. Fehlt ein
# erwartetes Fenster oder kommt nichts im Verlauf an, wird der Lauf rot.
STEPS=0
where() { # where <Text>: Mitte des Elements, das so beginnt
  for _ in 1 2 3; do
    adb shell uiautomator dump --windows /data/local/tmp/w.xml >/dev/null 2>&1
    adb shell cat /data/local/tmp/w.xml > smoke/w.xml 2>/dev/null
    POS=$(python3 .github/scripts/find.py smoke/w.xml "$1")
    # uiautomator trennt die Bedienungshilfe kurz: warten, bis sie zurück ist.
    sleep 3
    [ -n "$POS" ] && return 0
  done
  return 1
}
need() { # need <Text>: muss sichtbar sein
  if where "$1"; then STEPS=$((STEPS + 1)); return 0; fi
  echo "::error::Nicht gefunden: $1 | sichtbar: $(python3 .github/scripts/find.py smoke/w.xml)"
  WALK=1; return 1
}
tap() { need "$1" && adb shell input tap $POS && sleep 2; }
shot() { adb exec-out screencap -p > "smoke/$1.png"; }
history_has() { # history_has <Text>: steht im Kopier-Verlauf der App
  if adb shell run-as $PKG cat shared_prefs/uireader.xml | grep copy_history | grep -q "$1"; then
    STEPS=$((STEPS + 1))
  else
    echo "::error::Nicht im Verlauf angekommen: $1"; WALK=1
  fi
}
top() { adb shell input swipe 540 900 540 2000 200; adb shell input swipe 540 900 540 2000 200; sleep 2; }
WALK=0
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
for _ in 1 2 3 4; do
  where "Show floating icon" && break
  adb shell input swipe 540 1700 540 1100 400; sleep 2
done
tap "Show floating icon"; top; shot 4-symbol

# Alles kopieren
tap "Copy"; shot 5-menue; tap "Copy everything"; sleep 3
history_has "Read mode"

# Stück wählen: Markierungen, Umfang, Verfeinern, Zurück-Taste schliesst
# (Stelle vorher merken: Unter der Markierung sieht der Test die App nicht.)
need "Read mode"; PIECE=$POS
tap "Copy"; tap "Pick one piece"; shot 6-markieren
adb shell input tap $PIECE; sleep 2; shot 7-umfang
tap "Just this piece"; shot 8-verfeinern
need "Copy selection"
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_BACK; sleep 2; shot 9-geschlossen

# Rahmen
adb shell am start -W -n "$PKG/$CODE.MainActivity"; sleep 3; top
tap "Copy"; tap "Draw a frame"
# Rahmen eng um „Read mode" ziehen (nicht am Rand: dort ist „Zurück").
set -- $PIECE
adb shell input swipe 200 $(($2 - 45)) 900 $(($2 + 45)) 1200; sleep 2; shot 10-rahmen
BEFORE=$(adb shell run-as $PKG cat shared_prefs/uireader.xml | grep copy_history | cksum)
tap "OK"; sleep 4; shot 11-rahmen-kopiert
AFTER=$(adb shell run-as $PKG cat shared_prefs/uireader.xml | grep copy_history | cksum)
if [ "$AFTER" != "$BEFORE" ]; then STEPS=$((STEPS + 1)); else
  echo "::error::Rahmen hat nichts kopiert | $(adb shell run-as $PKG cat shared_prefs/uireader.xml | grep -A40 diag_log | tail -8 | tr '\n' ' ')"; WALK=1; fi

# Rahmen mit Scrollen: Anfang UND letzte Zeile der langen Seite müssen ankommen
adb shell am start -W -n "$PKG/$CODE.MainActivity"; sleep 3; top
tap "Copy"; tap "Draw a frame"
adb shell input swipe 150 500 950 1900 1200; sleep 2
tap "Scroll"
for _ in $(seq 1 30); do
  sleep 4
  adb shell run-as $PKG cat shared_prefs/uireader.xml | grep copy_history | grep -q 'hosslabs-ai' && break
done
shot 11b-rahmen-gescrollt
history_has "github.com"
history_has "Read mode"

# Text nur als Bild: 40 gemalte Zeilen, im Rahmen bis zum Ende gescrollt.
# Der Rahmen lässt oben und unten je zwei Zeilen aus und schneidet links ein Wort an.
adb shell am start -W -n "$PKG/$CODE.PictureTextActivity"; sleep 3
tap "Copy"; tap "Draw a frame"
adb shell input swipe 100 600 950 2000 1200; sleep 2; shot 11c-bild-rahmen
tap "Scroll"
for _ in $(seq 1 45); do
  sleep 4
  adb shell run-as $PKG cat shared_prefs/uireader.xml | grep copy_history | grep -q 'bezahlt' && break
done
FOUND=$(adb shell run-as $PKG cat shared_prefs/uireader.xml | sed -n '/name="last_result"/,/<\/string>/p' | grep -oE 'Rechnung 1[0-9]{2}' )
N=$(echo "$FOUND" | sort -u | grep -c Rechnung); ALL=$(echo "$FOUND" | grep -c Rechnung)
echo "::notice::Vom Bild gelesen: $N verschiedene Zeilen, $ALL insgesamt, $(echo "$FOUND" | head -1) bis $(echo "$FOUND" | tail -1)"
if [ "$N" -ge 36 ] && [ "$N" -eq "$ALL" ]; then STEPS=$((STEPS + 1)); else
  echo "::error::Vom Bild fehlen Zeilen: $(echo $FOUND) | $(adb shell run-as $PKG cat shared_prefs/uireader.xml | grep -A60 diag_log | tail -14 | tr '\n' ' ')"; WALK=1; fi

# Chat übersetzen: ohne Übersetzer-App erscheint die Einrichtung
tap "Copy"; tap "Translate chat"; shot 12-chat-markieren
tap "Just write"; shot 13-chat-einrichten
need "View on F-Droid"
# Liste leeren: danach darf nichts mehr gespeichert sein
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell am start -W -n "$PKG/$CODE.MainActivity"; sleep 3
for _ in 1 2 3 4 5; do
  where "Clear list" && break
  adb shell input swipe 540 1800 540 900 400; sleep 2
done
tap "Clear list"; shot 14-liste-leer
if adb shell run-as $PKG cat shared_prefs/uireader.xml | grep -qE 'copy_history|last_result'; then
  echo "::error::Liste nicht geleert"; WALK=1; else STEPS=$((STEPS + 1)); fi
echo "::notice::Durchgeklickt: $STEPS Schritte bestanden"

adb logcat -d > smoke/logcat.txt
FAIL=${WALK:-0}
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
