# IzzyOnDroid — Antrag auf Aufnahme (vorbereitet, NICHT eingereicht)

**Wo einreichen:** Codeberg-Repo `IzzyOnDroid/repodata`,
https://codeberg.org/IzzyOnDroid/repodata/issues — neues Issue mit dem
Template **„App Inclusion Request"**.

**Voraussetzung, die nur Joachim erfüllen kann:** Ein Codeberg-Account
muss noch angelegt werden (kostenlos). Erst danach kann das Issue
erstellt werden. Von Muse wurde kein Account angelegt und nichts
eingereicht.

**So funktioniert IzzyOnDroid danach:** Das Repo zieht die APK
automatisch aus den GitHub-Releases von
`hosslabs-ai/copy-screen-text` und die Beschreibungstexte/Screenshots
aus den Fastlane-Metadaten im Repo (liegen unter
`fastlane/metadata/android/`). Neue Releases werden ohne weiteren
Antrag übernommen.

**Eckdaten von CST für den Antrag:**

- App-Name: Copy Screen Text (CST)
- Paketname: de.uireader.app
- Quellcode: https://github.com/hosslabs-ai/copy-screen-text
- Lizenz: GPLv3 (GPL-3.0-or-later, siehe LICENSE im Repo)
- Kategorie: Development / Utilities
- APK: hängt am GitHub-Release v1.13, ca. 0,6 MB (Limit: 30 MB)
- Abhängigkeiten: nur die Shizuku-API (Apache-2.0, Maven Central);
  keine Tracker, keine Werbung, keine proprietären Bibliotheken

---

## Fertiger Antragstext (ins Issue-Formular übernehmen)

**Titel:** App Inclusion Request: Copy Screen Text (de.uireader.app)

**Text:**

```
App name: Copy Screen Text
Package name: de.uireader.app
Source code: https://github.com/hosslabs-ai/copy-screen-text
License: GPL-3.0-or-later (GPLv3)
Category: Development

Short description:
Copy Screen Text reads the text of the currently visible window from
the UI tree instead of taking a screenshot, so it also works where
screenshots are blocked by FLAG_SECURE (e.g. banking apps). It reads
either via Shizuku/Porter (uiautomator dump) or via its own
accessibility service — the second mode works completely without
Shizuku. A floating icon reads the foreground window from any app;
single text elements can be picked and trimmed before copying.
No ads, no trackers; the only dependency is the Shizuku API
(Apache-2.0) for the Shizuku mode.

APK source: GitHub Releases of the source repository
(release v1.13, APK approx. 0.6 MB, signed with the project's
fixed keystore).

Fastlane metadata (descriptions, icon, screenshots) is included in
the repository under fastlane/metadata/android/ (en-US and de-DE).

Author: Hoss Labs
```
