# awesome-shizuku / ShizuStore — Listeneintrag (vorbereitet, NICHT eingereicht)

## Kanonisches Repo

**https://github.com/timschneeb/awesome-shizuku** — das ist die
Original-Liste (geprüft am 17.12.2026):

- Kein Fork, erstellt 2022-10-09, ~11.300 Sterne, aktiv gepflegt.
- ShizuStore (shizustore.com) verlinkt von seiner Startseite auf
  genau diese Liste; das ShizuStore-Repo (timschneeb/ShizuStore)
  bezeichnet sie als „my awesome-shizuku list" — der Store-Autor und
  der Listen-Autor sind dieselbe Person (Tim Schneeberger).
- Achtung, es gibt gleichnamige Forks (z. B. Engblm/awesome-shizuku);
  eingereicht wird nur beim Original. Wer in der Liste steht, taucht
  automatisch in ShizuStore (App und shizustore.com) auf — der Store
  bezieht die APK dann aus dem verlinkten Repo-Release.

## Kategorie

**Development utilities** — CST liest per `uiautomator dump` den
UI-Baum fremder Apps; Nachbarn in der Kategorie sind u. a. LibChecker,
LogFox und IntentX. (Eine Kategorie „Utilities" gibt es in der Liste
nicht; „Productivity" wäre die einzige Alternative, passt aber
schlechter.)

## Eintrag (exaktes Listenformat)

Format laut CONTRIBUTING.md des Repos: alphabetisch einsortiert,
Kurzbeschreibung unter 250 Zeichen, SPDX-Lizenzkürzel in Backticks,
kein separater „Source code"-Link, weil der Hauptlink schon das
Repo ist.

Einfügestelle: Abschnitt **Development utilities**, alphabetisch
zwischen `AndroidAccounts` und `Cosmic-IDE`.

```markdown
- [Copy Screen Text](https://github.com/hosslabs-ai/copy-screen-text) - Copies the text of the current window from the UI tree instead of a screenshot, so it also works where screenshots are blocked (FLAG_SECURE). Reads via Shizuku/Porter (uiautomator dump); an accessibility-service mode works without Shizuku `GPL-3.0`
```

Ehrlichkeits-Hinweis zur Beschreibung: CST ist eine Shizuku-App
(Shizuku/Porter ist der Standard-Modus), läuft aber im zweiten Modus
per eigenem Bedienungshilfen-Dienst auch ganz ohne Shizuku — genau
so steht es im Einzeiler („an accessibility-service mode works
without Shizuku"), nichts wird versprochen, was nicht geht.

## PR-Schritte (wenn es so weit ist)

1. Repo `timschneeb/awesome-shizuku` auf GitHub forken.
2. In der `README.md` des Forks die obige Zeile an der genannten
   Stelle (Development utilities, alphabetisch) einfügen — sonst
   nichts ändern.
3. Pull Request gegen `master` des Originals stellen, Titel z. B.
   „Add Copy Screen Text".
4. Aufnahmebedingungen der Liste (CONTRIBUTING.md) sind erfüllt:
   englische README vorhanden, Download-Link vorhanden (GitHub-
   Release), Projekt nicht eingestellt, Open Source (GPLv3) —
   der Eintrag gehört in die Hauptliste, nicht in CLOSED_SOURCE.md.
5. Kein `[silent]` in die Commit-Nachricht — das ist nur für
   Kleinigkeiten an bestehenden Einträgen gedacht; ein Neueintrag
   soll im automatisch erzeugten Changelog der Liste auftauchen.
