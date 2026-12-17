# Copy Screen Text — Bau-Notiz

(Interner Projektname: UIReader. Die applicationId `de.uireader.app`
bleibt unverändert, damit Updates und Signaturkontinuität erhalten
bleiben; der sichtbare App-Name — `android:label` — ist seit v1.2
„Copy Screen Text". Autor: Hoss Labs.)

## Neu in v1.8: Design „Variante C — Druckwerkstatt" + endgültige Autoren-Platzierung

- **Theme:** Neues helles Theme `AppTheme`
  (`Theme.Material.Light`) in der Paper-Launcher-Ästhetik:
  Hintergrund warmes Creme-Papier `#F4EDD8`, Text fast schwarze Tinte
  `#26221C`, Akzent weiches Korallenrot `#DE6B64` (Buttons, Schalter,
  aktive Sprache). Diagnose- und Ergebnisblock mit dünner dunkler
  Kontur (`drawable/block_background.xml`). Überschriften und Buttons
  in `sans-serif-condensed` fett (Oswald-artig). Status- und
  Navigationsleiste hell mit dunklen Symbolen — keine dunklen Flächen.
- **Kopfzeile endgültig:** links „CST — Copy Screen Text"; rechts
  schmale Spalte: oben „Autor: Hoss Labs" / „Author: Hoss Labs",
  darunter „DE | EN" (aktive Sprache fett + korallenrot). Die
  v1.6-Unterzeile („· by Hoss Labs") ist entfernt.
- **Icon:** `Variante-C-Icon.png` als Launcher-Icon (Legacy-Dichten
  mdpi–xxxhdpi + Adaptive Icon: Vordergrund auf 82 % auf Papier-Creme,
  Hintergrund `@color/paper_cream`).
- **Mini-Logo:** `Variante-C-Logo.png`, auf das „HOSS LABS"-Banner
  zugeschnitten, als Fußzeile unten auf der Startseite (wie im
  Mockup), `drawable-nodpi/hoss_labs_logo.png` (960 px breit,
  palettiert — hält die APK schlank).
- **Bubble:** Hintergrund jetzt korallenrot mit dunkler Kontur,
  Beschriftung dunkel (vorher Blau/Weiß).
- **Unverändert:** alle Funktionen und der v1.7-Fix
  (Bedienungshilfen-Knopf nur im Bedienungshilfe-Modus sichtbar,
  Bubble-Schalter ohne Einstellungs-Navigation), beide Sprachen.
- **Stand:** v1.8 / versionCode 9 gebaut und mit dem festen
  Projekt-Keystore signiert (Zertifikat identisch zu v1.7,
  SHA-256 `a0c3b9c3…7401f7`). APK:
  `~/workspace/your_files/Shizuku-UIReader/CopyScreenText-v1.8-debug.apk`
  (513.415 Bytes, SHA-256
  `58c40c029888986002c2a28b1450f33e31c3f871bb2e39fc7527cd4a17491d9d`).
  Kein GitHub-Upload, keine Installation.

## Neu in v1.7: Fehlerfix — App forderte im Shizuku-Modus Bedienungshilfen-Zugriff

- **Fehlerbild:** Ein Shizuku/Porter-Nutzer schaltete das schwebende
  Symbol ein — und die App brachte ihn mit den Bedienungshilfen in
  Verbindung, die er ausdrücklich nicht aktivieren will.
- **Ursache (Code-Audit):** Im gesamten Code gibt es genau eine Stelle,
  die `Settings.ACTION_ACCESSIBILITY_SETTINGS` öffnet: der
  Click-Listener des Buttons „Bedienungshilfe aktivieren"
  (`MainActivity`). Der Fehler war seine **bedingungslose Sichtbarkeit**:
  Der Button stand in beiden Modi als Vollbreiten-Button direkt unter
  dem Modus-Schalter, darüber in beiden Modi die Zeile „Bedienungshilfe:
  nicht aktiv" — die App präsentierte die Bedienungshilfen-Aktivierung
  damit auch im Shizuku-Modus als ständige Aufgabe, und ein Tipp auf den
  prominenten Button öffnete sofort die Bedienungshilfen-Einstellungen.
  Der Bubble-Schalter selbst war unschuldig: `onOverlaySwitchChanged`
  fragt ausschließlich `ACTION_MANAGE_OVERLAY_PERMISSION` an;
  Lese-/Bereitschaftspfade (`checkEngineReady`, `BubbleService`) öffnen
  keine Einstellungen, sie zeigen nur Text/Toasts.
- **Fix:**
  - `btnEnableA11y` ist jetzt ein Feld der Activity; `updateStatus()`
    setzt seine Sichtbarkeit modusabhängig — `VISIBLE` nur im
    Bedienungshilfe-Modus, sonst `GONE`. Die Bedienungshilfen-Einstellung
    wird damit ausschließlich über diesen ausdrücklichen Button und nur
    in diesem Modus geöffnet.
  - Keine Stelle fordert die Bedienungshilfe beim Start, beim
    Moduswechsel oder bei Bereitschaftsprüfungen an.
  - Der Bubble-Schalter zeigt jetzt bei fehlender Lese-Engine eine
    Statusnotiz (neuer String `overlay_no_engine_note`, DE/EN) — beim
    Einschalten und nach der Rückkehr in die App
    (`maybeShowOverlayEngineNote()` in `onResume`) — statt irgendeine
    Einstellungsseite zu öffnen.
- **Stand:** v1.7 / versionCode 8 gebaut und signiert (Zertifikat wie
  v1.6), aber auf Nutzerwunsch noch nicht als Release übergeben —
  weitere Builds sind bis auf Weiteres pausiert.

## Neu in v1.5: Zweisprachigkeit DE/EN + CST-Branding

- **Branding:** In der App-Kopfzeile und in den Texten tritt die App
  als „CST — Copy Screen Text" auf; eine dezente Fußzeile nennt
  „CST — Copy Screen Text · by Hoss Labs" (DE: „von Hoss Labs").
  Das Launcher-Label bleibt aus Suchbarkeitsgründen „Copy Screen Text".
- **Lokalisierung:** Sämtliche nutzersichtbaren Texte (Activity,
  Buttons, Status-/Diagnose-Texte, Schalter, Hilfetexte, Toasts,
  Bubble-Beschriftung, Service-Benachrichtigung, Fehlermeldungen der
  beiden Engines) stehen in String-Ressourcen — `values/` = Englisch
  (Standard), `values-de/` = Deutsch. Die Lese-Engines bekommen den
  Context durchgereicht (`ScreenReader.dumpAndExtractText(Context, …)`,
  `A11yReaderService.readWindowText(Context, …)`), damit auch ihre
  Ergebnis- und Fehlertexte lokalisiert sind.
- **Locale ohne AppCompat:** Neue Klasse `LocaleSupport` — die Wahl
  steht in den SharedPreferences (`app_language`, dazu das Flag
  `language_chosen`); Activity und beide Services wickeln ihren
  Basis-Kontext per `attachBaseContext` in einen
  Configuration-Override. Auflösung: gespeicherte Wahl, sonst
  Systemsprache (Deutsch/Englisch), sonst Englisch. Der BubbleService
  löst die Sprache für Toasts bei jedem Lesevorgang frisch auf, damit
  ein laufender Dienst einem Sprachwechsel sofort folgt (die
  Dauer-Benachrichtigung übernimmt eine neue Sprache erst beim
  nächsten Dienststart).
- **Erststart-Dialog:** Beim allerersten Öffnen (Flag
  `language_chosen`) fragt ein Dialog „Sprache / Language" mit den
  Optionen Deutsch/English; die Wahl wird gespeichert und per
  `recreate()` sofort angewendet. Wird der Dialog nur geschlossen,
  gilt die System-Auflösung und die Frage kommt nicht wieder.
- **Sprachschalter:** Oben rechts in der Kopfzeile steht „DE | EN"
  (aktive Sprache fett); Antippen speichert die Wahl und baut die
  Activity neu auf. Der Schalterzustand folgt der effektiven
  (gespeicherten bzw. aufgelösten) Sprache.
- **READMEs zweisprachig:** `README.md` (Englisch) und `README.de.md`
  (Deutsch), oben gegenseitig verlinkt, jeweils mit Autorenzeile
  „Author: Hoss Labs" / „Autor: Hoss Labs". Die LICENSE trägt oben
  die Projekt-Copyright-Zeile „Copyright (C) 2026 Hoss Labs" vor dem
  unveränderten GPLv3-Wortlaut.

## Was die App tut

Copy Screen Text liest den **Text eines Fensters aus dem UI-Baum**
(Android-Bedienungshilfen-Hierarchie) statt ein Bildschirmfoto zu machen.
Dadurch funktioniert sie auch in Apps, die Screenshots per `FLAG_SECURE`
sperren (z. B. Banking-Apps): Die Sperre blockiert die Bildaufnahme, nicht
die Text-Knoten der Oberfläche.

Die App ist allgemein gehalten: Sie funktioniert für **jede beliebige
App und jedes Fenster**. Eine bestimmte Ziel-App ist nur der optionale
Sonderfall (Fest-Modus), nie Voraussetzung.

### Neu in v1.3: Zweite Lese-Engine — Bedienungshilfe (umschaltbar)

Seit v1.3 gibt es zwei Lese-Modi mit Schalter in der Activity
(„Bedienungshilfe statt Shizuku", SharedPreference `read_mode`,
Standard: Shizuku wie bis v1.2):

- **Modus Shizuku:** unverändert — `uiautomator dump` per Shizuku-Shell,
  Fokus-Ermittlung per dumpsys-Polling.
- **Modus Bedienungshilfe (neu):** eigener AccessibilityService
  `A11yReaderService` (Manifest-Deklaration mit
  `BIND_ACCESSIBILITY_SERVICE` + `res/xml/accessibility_service_config.xml`:
  `canRetrieveWindowContent=true`,
  Event-Typen `typeWindowStateChanged|typeWindowsChanged`,
  `feedbackGeneric`, `notificationTimeout=100`, zusätzlich
  `flagRetrieveInteractiveWindows` für geteilte Fenster). Der Dienst
  liest **nur auf Anforderung**: Activity/BubbleService rufen die
  statischen Methoden des Dienstes (statischer Holder, gesetzt in
  `onServiceConnected`); gelesen wird `getRootInActiveWindow()`,
  Tiefensuche in Dokumentreihenfolge (max. 5.000 Knoten), Text aus
  `getText()`, ersatzweise `getContentDescription()`. Filterlogik
  identisch zum Shizuku-Modus (Auto = Paket des aktiven Fensters,
  Fest-Ziel optional, Fallback „zeige alles" mit Hinweis).
- **Dispatch:** `ScreenReader.getForegroundPackage(Context)`,
  `ScreenReader.readText(Context, target)` und
  `ScreenReader.isEngineReady(Context)` wählen die Engine nach dem
  gespeicherten Modus; Activity (Fokus-Polling, „Fokus übernehmen") und
  BubbleService nutzen nur noch diese Methoden. Beide Modi speisen
  dieselbe Ausgabe-Pipeline (Textfeld, Zwischenablage, letztes
  Ergebnis, Bubble-Toast mit modusabhängiger Fehlermeldung).
- **Activity:** zeigt den Modus-Status („Bedienungshilfe aktiv/nicht
  aktiv" als eigene Zeile in beiden Modi) und einen Button
  „Bedienungshilfe aktivieren" (`Settings.ACTION_ACCESSIBILITY_SETTINGS`).
  Kurzer Hilfetext in App und README erklärt den Android-13-Weg
  (ggf. erst „Eingeschränkte Einstellungen zulassen" in den App-Infos,
  bevor sich der Dienst einschalten lässt).
- Das schwebende Symbol bleibt auch im Bedienungshilfe-Modus ein
  `TYPE_APPLICATION_OVERLAY` (kein `TYPE_ACCESSIBILITY_OVERLAY`).

### Auto-Modus — der alleinige Standard (seit v1.2)

Gelesen wird die App, die gerade im Vordergrund ist. Es ist **keinerlei
Voreinstellung nötig**:

- **In der Activity:** „Bildschirmtext lesen" antippen, dann in das
  gewünschte Fenster tippen. Die App pollt per Shizuku-Shell (alle
  400 ms, bis zu 30 s) das fokussierte Paket — Quelle 1: `dumpsys window
  windows` (`mCurrentFocus` / `mFocusedApp`), Quelle 2 (Fallback):
  `dumpsys activity activities` (`ResumedActivity`). Das erste fokussierte
  Paket, das nicht die App selbst ist, wird als Ziel genommen und gelesen.
- **Per schwebendem Symbol:** Das Vordergrund-Paket wird im Moment des
  Antippens bestimmt und sofort gelesen (siehe unten).

Aus dem `uiautomator dump` werden nur Knoten übernommen, deren
`package`-Attribut dem Ziel-Paket entspricht. Findet sich kein einziger
solcher Knoten (z. B. weil der Dump in geteilter Ansicht nur das andere
Fenster enthält), zeigt die App ersatzweise alle Knoten und vermerkt das
im Status („Zielpaket nicht im Dump gefunden — zeige alles"). Folge-
Duplikate im Text werden zusammengefasst. Das Ergebnis wird automatisch
in die Zwischenablage kopiert und als „letztes Ergebnis" gespeichert —
die Activity zeigt es beim Öffnen im Textfeld an.

### Festes Ziel (optionale Zusatzfunktion)

- Eingabefeld „Ziel-Paket" mit Beispiel-Platzhalter; das Feld startet
  leer und hat **keinen funktionalen Standardwert**. Der eingetragene
  Wert wird persistent gespeichert.
- Nur wenn der Schalter **„Festes Ziel verwenden"** aktiv ist **und** ein
  Paket eingetragen ist, wartet die Activity (wie in v1.1) gezielt, bis
  genau dieses Fenster fokussiert ist, und das schwebende Symbol filtert
  auf dieses Paket. Ist der Schalter aus oder das Feld leer, gilt immer
  der Auto-Modus.
- Button **„Fokus übernehmen"**: pollt bis zu 15 s den Fokus und trägt
  das erste fokussierte fremde Paket als Ziel-Paket ein.

### Neu in v1.2: Schwebendes Symbol (Floating Bubble)

Nach dem Vorbild schwebender Tastatur-Apps:

1. In der Activity gibt es den Schalter **„Schwebendes Symbol
   anzeigen"**. Fehlt die Overlay-Berechtigung, führt er per Intent
   (`Settings.ACTION_MANAGE_OVERLAY_PERMISSION`) in die Systemeinstellung
   „Über anderen Apps einblenden"; beim Zurückkehren synchronisiert die
   App den Schalter mit dem tatsächlichen Zustand.
2. Mit Berechtigung startet der **Foreground-Service `BubbleService`**
   eine kleine runde, verschiebbare Schaltfläche („Copy") per
   `WindowManager` als `TYPE_APPLICATION_OVERLAY`. Das Fenster hat
   **`FLAG_NOT_FOCUSABLE`** gesetzt — die App darunter behält ihren
   Fokus, ihr Fenster bleibt das Vordergrund-Fenster. (Ohne dieses Flag
   würde das Symbol selbst zum Fokus-Ziel und die App läse sich wieder
   selbst.)
3. **Antippen** löst den Lesevorgang aus, ohne die App zu wechseln:
   Vordergrund-Paket bestimmen (Auto-Modus; im Fest-Modus das gesetzte
   Ziel), `uiautomator dump`, nur Knoten des Ziel-Pakets übernehmen,
   Text in die Zwischenablage kopieren, Toast „Copy Screen Text: N Zeilen
   kopiert" (Fehler ebenfalls als Toast). Das Ergebnis wird zusätzlich
   als letztes Ergebnis gespeichert und steht beim Öffnen der App im
   Textfeld.
4. **Gesten:** Ziehen verschiebt das Symbol. **Langes Drücken**
   (ca. 0,7 s ohne Ziehen) blendet das Symbol aus und beendet den
   Service. Ebenso beendet ein Antippen der Dauer-Benachrichtigung den
   Service.
5. Der Service läuft als Foreground-Service mit dezenter
   Dauer-Benachrichtigung („Copy Screen Text-Symbol aktiv — antippen zum
   Beenden"), deklariert mit `foregroundServiceType="specialUse"` inkl.
   der Property `android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE`
   (targetSdk-34-konform).

Technische Details:

- Paket: `de.uireader.app`, sichtbarer Name „Copy Screen Text",
  Version 1.5 (versionCode 6), minSdk 29, targetSdk/compileSdk 34,
  Java 17.
- Die Lese-Logik (Fokus-Ermittlung, Shell, Dump, Extraktion) liegt in
  der gemeinsamen Klasse `ScreenReader` und wird von Activity und
  BubbleService genutzt.
- Shizuku-API 13.1.5 (`dev.rikka.shizuku:api` + `:provider` von Maven
  Central), `ShizukuProvider` ist im Manifest eingetragen, dazu die aus
  der Provider-AAR stammenden Einträge
  (`moe.shizuku.manager.permission.API_V23`, Meta-Data
  `moe.shizuku.client.V3_SUPPORT`).
- `Shizuku.newProcess` ist in API 13 nicht mehr öffentlich, existiert
  aber weiterhin intern; die App ruft es reflektiv auf (der offizielle
  schwere Weg wäre ein eigener UserService per AIDL).

## Berechtigungen

- **Shizuku-Freigabe** (nur Modus Shizuku): Die Shizuku-App muss installiert und
  gestartet sein (per ADB oder kabellosem Debugging) und Copy Screen
  Text muss dort autorisiert sein.
- **Bedienungshilfe** (nur Modus Bedienungshilfe): Kein
  Android-Permission im engeren Sinn, sondern ein System-Schalter —
  der Nutzer aktiviert den Dienst `A11yReaderService` in den
  Bedienungshilfen-Einstellungen. Bei per APK installierten Apps
  verlangt Android 13+ vorher „Eingeschränkte Einstellungen zulassen"
  in den App-Infos (⋮-Menü). Der Dienst liest nur Fenster-Inhalte
  (`canRetrieveWindowContent`), führt keine Gesten aus und sammelt
  keine Daten.
- **Overlay** (`SYSTEM_ALERT_WINDOW`, „Über anderen Apps einblenden"):
  nur für das schwebende Symbol; wird vom Nutzer in den
  Systemeinstellungen erteilt, die App führt per Intent dorthin.
- **Benachrichtigungen** (`POST_NOTIFICATIONS`, Laufzeit-Berechtigung ab
  Android 13): damit die Dauer-Benachrichtigung des Foreground-Service
  sichtbar ist. Die App fragt sie beim Aktivieren des Symbols an; ohne
  sie läuft der Dienst trotzdem, nur ohne sichtbare Benachrichtigung.
- **Foreground-Service** (`FOREGROUND_SERVICE` +
  `FOREGROUND_SERVICE_SPECIAL_USE`): Deklaration für den BubbleService.
- Kein Speicherzugriff (die Dump-Datei wird per Shell-`cat` gelesen),
  kein Netzwerk, keine Werbung, keine Tracker.

## Signatur

- **Fester Projekt-Keystore:** `keystore/uireader.keystore`
  (Alias `androiddebugkey`, Store-/Key-Passwort jeweils `android` —
  Debug-/Open-Source-Projekt, daher hier offen dokumentiert).
- Dieser Keystore enthält **denselben Schlüssel wie v1.1**
  (Zertifikat-SHA-256 `a0c3b9c38031ab9bb30681978e4476779c127b629c32109cd0e871b6897401f7`).
  **v1.2 lässt sich daher über die installierte v1.1 drüberinstallieren**,
  ohne Deinstallation; Einstellungen (Ziel-Paket, Schalter) bleiben
  erhalten. **Auch v1.3 ist mit demselben Keystore signiert**
  (Zertifikat per apksigner mit der v1.2-APK verglichen: SHA-256
  identisch) und lässt sich über v1.2 drüberinstallieren. **Auch v1.4
  und v1.5 sind mit demselben Keystore signiert** (Zertifikat der
  v1.5-APK per apksigner mit der v1.4-APK verglichen: SHA-256
  `a0c3b9c3…7401f7`, identisch) und lassen sich über die jeweilige
  Vorversion drüberinstallieren. Alle künftigen Versionen werden mit
  demselben Keystore signiert und behalten so die Signatur.
- (Historie: v1.0 hatte einen anderen, verlorenen Debug-Key; der Wechsel
  fand bereits mit v1.1 statt.)

## Bekannte Grenzen

- **Passwortfelder kommen maskiert** (Punkte statt Klartext) — so liefert
  sie der UI-Baum aus, das ist Absicht von Android.
- Manche Apps (Eigenbau-Views, Spiele, Canvas/Web-Inhalte) legen ihre
  Inhalte **nicht oder nur teilweise** als Text-Knoten in der Hierarchie
  ab; dann findet die App wenig oder keinen Text.
- Es wird immer nur der **gerade sichtbare** Bildschirmausschnitt gelesen;
  für lange Chats ggf. scrollen und mehrfach lesen.
- Die App liest nur — sie kann nichts antippen, scrollen oder eingeben.
- **Fokus-Erkennung ist herstellerabhängig:** Die ausgewerteten
  dumpsys-Zeilen (`mCurrentFocus` usw.) sehen je nach Android-Version und
  Hersteller-Oberfläche (z. B. Motorola) leicht anders aus; ob das Muster
  auf einem konkreten Gerät greift, zeigt erst der Praxistest. In
  geteilter Bildschirmansicht (Split Screen) zählt das zuletzt angetippte
  Fenster als fokussiert.
- **Zwischenablage aus dem Hintergrund:** Android schränkt den
  Zwischenablage-Zugriff für Apps ohne Fokus ein (primär das Lesen);
  ob das Schreiben aus dem BubbleService auf jedem Gerät/Hersteller
  durchkommt, zeigt der Praxistest. Unabhängig davon wird das Ergebnis
  immer als letztes Ergebnis gespeichert und in der Activity angezeigt.
- **Erst am Gerät prüfbar:** Overlay-Verhalten und Fokus-Erhalt des
  Symbols auf der konkreten Hersteller-Oberfläche, die FGS-Anzeige
  (specialUse) sowie die Toast-/Clipboard-Rückmeldung des Symbols.
- **Bedienungshilfe-Modus (neu in v1.3, erst am Gerät prüfbar):** Ob
  sich der Dienst auf dem konkreten Gerät/Android-13+-Pfad wie
  beschrieben einschalten lässt („Eingeschränkte Einstellungen"), ob
  ihn aggressive Hersteller-Energiesparfunktionen im Hintergrund
  beenden (dann zeigt die App „nicht aktiv" und er muss in den
  Einstellungen neu eingeschaltet werden) und ob
  `getRootInActiveWindow()` im Split Screen denselben Baum liefert
  wie der uiautomator-Dump. Manche Apps liefern über die
  Bedienungshilfen-Sicht andere/leerere Texte als über den Dump —
  dafür gibt es den Shizuku-Modus als zweite Engine.

## Build

Normaler Weg (Gradle-Projekt liegt bei):

```bash
export JAVA_HOME=<JDK 17>
export ANDROID_HOME=<Android SDK>
./gradlew assembleDebug
# Ergebnis: app/build/outputs/apk/debug/app-debug.apk
```

Die Toolchain liegt in dieser Arbeitsumgebung unter `~/workspace/tools/`
(Temurin JDK 17, Android SDK mit Platform 34 + Build-Tools 34.0.0,
Gradle 8.9); `local.properties` zeigt auf dieses SDK.

**Hinweis zum Build in dieser Umgebung:** Die hier ausgelieferte APK
wurde mit dem Fallback-Skript `build-manual.sh` gebaut (aapt2 + javac +
d8 + apksigner direkt, ohne Gradle) und mit dem festen Projekt-Keystore
signiert (siehe oben). Grund für den Fallback: In dieser Sandbox werden
Loopback-Verbindungen von Java-Client-Prozessen zurückgesetzt, dadurch
kann der Gradle-Client seinen eigenen Daemon nicht erreichen — ein
Umgebungsproblem, kein Projektfehler. Das Skript führt dieselben
Schritte aus wie AGP:

```bash
export JAVA_HOME=~/workspace/tools/jdk-17.0.21.1+2
export SDK=~/workspace/tools/android-sdk
./build-manual.sh
# Ergebnis: build-manual/UIReader-debug.apk
```

Die fertige APK (v1.5) liegt zusätzlich unter
`~/workspace/your_files/Shizuku-UIReader/CopyScreenText-v1.5-debug.apk`,
ältere Versionen (`CopyScreenText-v1.4-debug.apk`,
`CopyScreenText-v1.3-debug.apk`, `UIReader-v1.2-debug.apk`,
`UIReader-v1.1-debug.apk`, `UIReader-debug.apk` = v1.0) im selben
Ordner.
