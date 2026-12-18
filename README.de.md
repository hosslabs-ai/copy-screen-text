# Copy Screen Text

> **Deutsch** · [English](README.md)

**Copy Screen Text** liest den **Text des gerade sichtbaren Fensters aus
dem UI-Baum** (Android-Bedienungshilfen-Hierarchie), statt ein
Bildschirmfoto zu machen. Dadurch funktioniert die App auch dort, wo
Screenshots per `FLAG_SECURE` gesperrt sind (z. B. Banking-Apps): Die
Sperre blockiert die Bildaufnahme, nicht die Text-Knoten der Oberfläche.

Die App ist allgemein gehalten — sie funktioniert für **jede beliebige
App und jedes Fenster**. Standard ist der Auto-Modus; eine bestimmte
Ziel-App muss nicht voreingestellt werden.

## Sprache

Die App ist **zweisprachig (Deutsch/Englisch)**. Beim allerersten Start
fragt ein Dialog („Sprache / Language") die Sprache ab; die Wahl wird
gespeichert und gilt sofort. Ohne Wahl gilt die Systemsprache, falls
sie Deutsch oder Englisch ist, sonst Englisch. Oben rechts auf der
Startseite wechselt der Umschalter **DE | EN** die Sprache jederzeit —
die Auswahl bleibt gespeichert.

## Design

Seit v1.8 trägt die App das Design **„Variante C — Druckwerkstatt /
Paper Launcher"**: warmer Creme-Papier-Hintergrund (`#F4EDD8`), Blöcke
mit dünner dunkler Kontur, kräftige schmale Kapitälchen (Oswald-Stil)
für Überschriften und Buttons und ein weiches Korallenrot (`#DE6B64`)
als Akzent für Buttons, Schalter und die aktive Sprache. Es gibt keine
dunklen Flächen mehr; auch Status- und Navigationsleiste sind hell.

Das Launcher-Icon ist der Letterpress-„CST"-Stempel, und das
Hoss-Labs-Mini-Logo steht als Fußzeile unten auf der Startseite. In der
Kopfzeile zeigt die rechte Spalte „Autor: Hoss Labs" über dem
Sprachschalter DE | EN.

## Installation

Die APK wird per Sideload installiert (GitHub-Release). Zwei Hürden
sind dabei normal und kein Fehler der App:

- **Google Play Protect** blockiert die Installation hart (ohne
  „Trotzdem installieren"), weil die App einen Bedienungshilfen-Dienst
  deklariert und nicht aus dem Play Store kommt. Auswege: die APK per
  Shell installieren (`pm install` über Shizuku/Porter, z. B. mit
  aShell You) — dabei greift die Play-Protect-Prüfung nicht — oder
  sie mit der App **Universal Installer**
  ([F-Droid](https://f-droid.org/packages/app.pwhs.universalinstaller/),
  [GitHub](https://github.com/pass-with-high-score/universal-installer))
  im Shizuku-/Porter-Modus installieren, der still über die Shell
  installiert und von Play Protect ebenfalls nicht blockiert wird —
  oder im Play Store unter Profil → Play Protect → Zahnrad „Apps mit
  Play Protect scannen" kurz ausschalten, installieren und wieder
  einschalten.
- **Shizuku oder Porter:** Für den Shizuku-Modus genügt eine der
  beiden. Porter (vom SD-Maid-Entwickler d4rken) ist der gepflegte
  Shizuku-Fork und für Neuinstallationen die Empfehlung. Copy Screen
  Text spricht die Shizuku-Schnittstelle; unter Porter läuft sie über
  die mitgelieferte „Porter Compatibility"-Erweiterung. Achtung: Die
  Erweiterung trägt dieselbe Paketkennung wie das Original-Shizuku
  und kann nicht daneben installiert werden — Porter ersetzt Shizuku
  über seinen eingebauten Ablauf und übernimmt dabei die bestehenden
  Freigaben. Shizuku also nicht vorher von Hand deinstallieren,
  sondern Porters „Shizuku compatibility"-Bildschirm folgen.

**Links:** [Shizuku](https://shizuku.rikka.app) ·
[Porter](https://porter.darken.eu)

## So funktioniert es

Es gibt **zwei Lese-Modi**, zwischen denen in der App per Schalter
(„Bedienungshilfe statt Shizuku") umgeschaltet wird. Die Auswahl bleibt
gespeichert, und beide Modi liefern ihr Ergebnis in dieselbe
Ausgabe: Textfeld der App, Zwischenablage und „letztes Ergebnis".

### Modus Shizuku (Standard)

**Shizuku** muss auf dem Gerät installiert und gestartet sein, und
Copy Screen Text braucht dort eine Freigabe. Das ist die
Kern-Berechtigung dieses Modus — kein Netzwerk, keine Tracker;
Speicherzugriff ist nicht nötig (die Dump-Datei wird per Shell
gelesen). Gelesen wird per `uiautomator dump`.

### Porter statt Shizuku

Statt des Original-Shizuku kann auch **Porter** laufen, der gepflegte
Shizuku-Fork vom SD-Maid-Entwickler d4rken. Copy Screen Text spricht
weiterhin die Shizuku-Schnittstelle; die Verbindung stellt Porters
mitgelieferte Erweiterung **„Porter Compatibility"** her. Sie tritt
unter derselben Paketkennung auf wie das Original-Shizuku
(`moe.shizuku.privileged.api`) und ersetzt es dabei — beide können
nicht nebeneinander installiert sein. Beim Umstieg über Porters
eingebauten Ablauf werden die bestehenden Freigaben übernommen;
Shizuku also nicht vorher von Hand deinstallieren.

Ein Reihenfolge-Problem ist bekannt: Der Dienst übergibt seine
Verbindung (den „Binder") beim Start an die ihm bekannten Apps. War
Porter schon gestartet, **bevor** Copy Screen Text installiert wurde,
kennt der Dienst die App noch nicht — Copy Screen Text meldet dann
„Shizuku läuft nicht", obwohl der Dienst läuft. Abhilfe: den
Porter-Dienst einmal neu starten (per „Manager öffnen" in der App)
und danach in Copy Screen Text auf **„Verbindung neu suchen"**
tippen.

Ob es daran hängt, zeigt der **Diagnose-Block** in der App (nur im
Shizuku-Modus sichtbar): Er listet live auf, ob die Server-App
installiert ist, ob ein Binder da ist und — falls ja — Server-Version,
Server-UID und den Berechtigungsstatus. „Verbindung neu suchen"
meldet die Binder-Überwachung der App sauber ab und wieder an und
liest alle Werte neu aus.

### Modus Bedienungshilfe

Ein eigener Bedienungshilfen-Dienst (AccessibilityService) der App
liest den Baum des aktiven Fensters direkt — ganz ohne Shizuku und
ohne Shell. Dafür muss der Dienst einmal eingeschaltet werden:
In der App auf „Bedienungshilfe aktivieren" tippen und „Copy Screen
Text" in den Bedienungshilfen-Einstellungen aktivieren. Die App zeigt
an, ob der Dienst aktiv ist.

**Hinweis zu Android 13+:** Bei Apps, die per APK (statt über einen
Store) installiert wurden, sperrt Android die Bedienungshilfen
zunächst. Dann zuerst in den App-Infos von Copy Screen Text über das
⋮-Menü „Eingeschränkte Einstellungen zulassen" aktivieren — erst
danach lässt sich der Dienst einschalten.

Beide Modi lesen dieselben Textwerte (Text, ersatzweise die
Inhaltsbeschreibung eines Elements) und nutzen dieselbe Filterlogik
(Auto-Modus bzw. optionales festes Ziel).

### Auto-Modus (Standard)

„Bildschirmtext lesen" antippen und dann in das Fenster tippen, das
gelesen werden soll. Die App wartet, bis ein beliebiges anderes Fenster
den Fokus hat, liest dessen Text-Knoten (je nach Modus per
Shizuku-Shell/`uiautomator dump` oder per Bedienungshilfe) und kopiert
das Ergebnis in die Zwischenablage.
Es steht danach auch im Textfeld der App und kann von dort kopiert oder
geteilt werden.

### Schwebendes Symbol

Per Schalter in der App lässt sich ein kleines, verschiebbares rundes
Symbol über anderen Apps einblenden (wie bei schwebenden Tastaturen).
Es löst den Lesevorgang im jeweils gewählten Modus (Shizuku oder
Bedienungshilfe) aus:

- **Antippen**: liest sofort den Text des aktuellen Vordergrund-Fensters
  und kopiert ihn in die Zwischenablage — ohne die App zu wechseln.
  Quittiert wird per Toast („… Zeilen kopiert").
- **Ziehen**: verschiebt das Symbol.
- **Lange drücken**: blendet das Symbol aus (beendet den Dienst). Auch
  die Dauer-Benachrichtigung beendet ihn per Antippen.

Dafür sind zwei weitere Berechtigungen nötig: „Über anderen Apps
einblenden" (Overlay) und — ab Android 13 — Benachrichtigungen, damit
die Dauer-Benachrichtigung des Dienstes sichtbar ist.

### Festes Ziel (optional)

Wer immer dieselbe App lesen will, kann ein Ziel-Paket eintragen (oder
per „Fokus übernehmen" aus dem gerade fokussierten Fenster übernehmen)
und den Schalter „Festes Ziel verwenden" aktivieren. Nur dann wartet die
App gezielt auf dieses eine Fenster; ohne den Schalter gilt immer der
Auto-Modus.

## Grenzen

- Passwortfelder sind im UI-Baum maskiert und bleiben es.
- Manche Apps verstecken Knoten oder liefern leere Texte; dann gibt es
  nichts zu lesen.
- Gelesen wird nur, was die Oberfläche als Text-Knoten anbietet — keine
  Pixel, keine OCR, kein Umgehen von Verschlüsselung. Eigenes Gerät,
  eigene Inhalte, eigene Freigabe.

## Bauen

Android-Projekt (Java, minSdk 29, targetSdk 34), Shizuku-API 13.1.5 von
Maven Central (nur für den Shizuku-Modus). Auf einer normalen Maschine:

```
./gradlew assembleDebug
```

Technische Details, Signatur und der manuelle Bauweg stehen in
[README-Build.md](README-Build.md).

_Interner Projektname: UIReader — die applicationId `de.uireader.app`
bleibt aus Update-Gründen unverändert; der sichtbare App-Name ist
„Copy Screen Text"._

## Lizenz

GPLv3 — siehe [LICENSE](LICENSE). Jeder darf den Code nehmen,
verändern und seine Version veröffentlichen; wer eine geänderte
Version herausgibt, muss den Quellcode wieder unter derselben Lizenz
offenlegen.

**Autor: Hoss Labs**
