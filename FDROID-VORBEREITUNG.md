# CST — F-Droid-Verteilung: Vorbereitung (Stand 17.12.2026)

Alles **lokal vorbereitet, nichts eingereicht, kein Push, keine Accounts
angelegt, keine APK neu gebaut.** Drei Vertriebswege sind vorbereitet:
F-Droid (amtlich), IzzyOnDroid (schneller Zwischenschritt) und
ShizuStore (über die awesome-shizuku-Liste).

## Was liegt wo

### 1. Fastlane-Metadaten im Projekt: `fastlane/metadata/android/`

Für `en-US` und `de-DE` jeweils:

- `title.txt` — „Copy Screen Text"
- `short_description.txt` — 70 (EN) bzw. 75 (DE) Zeichen, Limit 80,
  kein Schlusspunkt
- `full_description.txt` — aus der README abgeleitet, ehrlich: beide
  Modi (Shizuku/Porter per uiautomator-Dump UND Bedienungshilfe ganz
  ohne Shizuku), Grenzen inklusive (Passwortfelder bleiben maskiert).
  Der Play-Protect-Hinweis steht bewusst **nicht** hier, sondern
  bleibt in der README (F-Droid-Nutzer installieren nicht per APK).
- `images/icon.png` — 512×512 (siehe Einschränkung unten)
- `images/phoneScreenshots/1–4.png` — Startseite, Lese-Ergebnis,
  Element-Auswahl, Feinauswahl (siehe Einschränkung unten)
- `changelogs/14.txt` — v1.13-Änderungen aus RELEASE-v1.13.md,
  429 (EN) bzw. 495 (DE) Zeichen, Limit 500

Diese Metadaten nutzen F-Droid **und** IzzyOnDroid gemeinsam — beide
ziehen sie automatisch aus dem Repo.

### 2. F-Droid-Metadaten-Entwurf: `fdroid/de.uireader.app.yml`

fdroiddata-Datei nach dem offiziellen Quick Start Guide. Kernpunkte:
RepoType git auf `hosslabs-ai/copy-screen-text`, ein Builds-Eintrag
1.13/14 mit `subdir: app` und `gradle: yes`, `AutoUpdateMode: Version`,
`UpdateCheckMode: Tags`, CurrentVersion 1.13/14. Das Projekt gibt den
Gradle-Bau her (Wrapper 8.9, AGP 8.7.3, versionCode/versionName im
üblichen `android`-Block von `app/build.gradle` — die manuelle
Pipeline war nur ein Sandbox-Workaround hier, kein Projekteigenschaft).
Beim Einreichen kommt die Datei als `metadata/de.uireader.app.yml`
ins fdroiddata-Repo (gitlab.com/fdroid/fdroiddata), per Merge Request.

### 3. IzzyOnDroid-Antrag: `fdroid/IzzyOnDroid-Antrag.md`

Fertig ausfüllbarer Text für das Codeberg-Issue (Template „App
Inclusion Request" im Repo `IzzyOnDroid/repodata`). IzzyOnDroid zieht
die APK danach automatisch aus den GitHub-Releases (CST: ca. 0,6 MB,
Limit 30 MB) und die Texte aus den Fastlane-Metadaten.

### 4. ShizuStore / awesome-shizuku: `fdroid/Awesome-Shizuku-Eintrag.md`

Kanonisches Repo ermittelt: **github.com/timschneeb/awesome-shizuku**
(Original, kein Fork, ~11.300 Sterne; ShizuStore verlinkt dorthin und
bezieht seine Daten von dort — gleichnamige Forks ignorieren).
Eintrag im exakten Listenformat liegt bereit (Kategorie „Development
utilities", alphabetisch zwischen AndroidAccounts und Cosmic-IDE,
Einzeiler 238 von max. 250 Zeichen, Lizenz-Tag `GPL-3.0`), inkl.
PR-Schritten. CST wird ehrlich beschrieben: Shizuku-App mit
Bedienungshilfen-Fallback ohne Shizuku.

## Ehrliche Einschränkungen und offene Punkte

- **Lizenz-Abweichung:** Im Vorbereitungsauftrag stand „GPL-3.0-only",
  aber die LICENSE-Datei des Projekts gewährt ausdrücklich „version 3
  … or (at your option) any later version" — das ist SPDX
  **GPL-3.0-or-later**. Die fdroiddata-Datei führt deshalb
  `GPL-3.0-or-later` (F-Droid prüft das gegen die LICENSE). Falls
  wirklich -only gewollt ist, muss zuerst die Lizenznotiz im Projekt
  geändert werden — Joachims Entscheidung.
- **Icon nur hochskaliert:** Im Projekt existiert das Launcher-Icon
  maximal in 192×192 (mipmap-xxxhdpi). Die geforderten 512×512 sind
  daraus per Lanczos hochskaliert — brauchbar, aber nicht so scharf
  wie ein natives 512er-Original. Bei Gelegenheit durch ein
  Original in 512×512 ersetzen.
- **Screenshots zeigen die deutsche Oberfläche** — auch im
  en-US-Ordner (dieselben vier Bilder). Die App ist zweisprachig;
  englische Screenshots können später ergänzt werden. Verwendet
  wurden nur CST-eigene Ansichten aus der Test-Evidenz (Redroid,
  Ultra-Profil). Joachims Geräte-Screenshots wurden **nicht**
  verwendet: der vom 17.12. zeigt Revolut-Supporttext mit privatem
  Inhalt, der vom 16.12. das alte dunkle Design vor v1.8.
- **Tag-Annahme:** Der Builds-Eintrag nutzt `commit: v1.13` — das
  setzt voraus, dass das GitHub-Release den Tag exakt `v1.13` trägt.
  Nach der parallelen Veröffentlichung prüfen und ggf. anpassen.
- **Kategorie:** F-Droids feste Kategorieliste kennt kein
  „Utilities"; gewählt wurde „Development", Alternative „System" —
  im Merge Request notfalls korrigieren.
- **Bau-Artefakte im Repo:** Der Projektbaum enthält `build-manual/`
  (u. a. fertige APKs und einen Debug-Keystore) und `keystore/`.
  F-Droids Scanner mag keine Binärdateien/Keystores im Quellbaum —
  vor dem Merge Request prüfen, ob diese Ordner im GitHub-Repo
  bleiben sollen oder herausgenommen werden.
- **Eingebaute Update-Prüfung:** CST prüft gegen GitHub-Releases.
  F-Droid-Reviewer bitten bei solchen Apps gelegentlich darum, die
  Selbst-Update-Prüfung im F-Droid-Bau abzuschalten. Nicht sicher,
  aber als mögliche Rückfrage vorgemerkt.
- **Signatur:** F-Droid signiert mit eigenem Schlüssel — die
  F-Droid-Fassung und die GitHub-APK können sich gegenseitig nicht
  per Update überschreiben (bei F-Droid normal, nur als Wissen).

## Was Joachim selbst tun muss

1. **Codeberg-Account anlegen** (für den IzzyOnDroid-Antrag) —
   Accounts kann nur er selbst erstellen.
2. **GitLab-Account anlegen** (für den fdroiddata-Merge-Request auf
   gitlab.com) — ebenfalls nur selbst möglich.
3. **Lizenzfrage entscheiden** (siehe oben): or-later stehen lassen
   (empfohlen, entspricht der vorhandenen LICENSE) oder LICENSE-Notiz
   auf -only ändern.
4. Für awesome-shizuku ist **kein** neuer Account nötig — der PR
   läuft über das vorhandene GitHub-Konto.

## Reihenfolge ab hier

1. Die parallele GitHub-Veröffentlichung muss neben Quelltext und
   Release v1.13 auch die hier angelegten Ordner `fastlane/` und
   `fdroid/` mit hochladen (ggf. als Folge-Commit) — ohne sie im
   Repo wirken weder F-Droid- noch IzzyOnDroid-Metadaten.
2. Tag-Name des Releases gegen die fdroiddata-Datei prüfen.
3. IzzyOnDroid-Issue stellen (nach Codeberg-Account) — schnellster
   sichtbarer Erfolg.
4. awesome-shizuku-PR stellen (geht sofort mit GitHub-Konto).
5. fdroiddata-Merge-Request stellen (nach GitLab-Account); vorher
   lokal `fdroid lint`/`fdroid build` laufen lassen, wenn möglich.
