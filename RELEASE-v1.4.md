# GitHub-Veröffentlichung — Copy Screen Text v1.4

Vorbereitet am 16.12.2026. Es fehlt nur noch der Schritt mit Joachims
GitHub-Konto (Repo anlegen, Code hochladen, Release erstellen).

## Repo

- **Name:** `copy-screen-text`
- **Beschreibung (About):** Copy screen text on Android — even where screenshots are blocked. Reads the UI tree via Shizuku/Porter or Accessibility, with a floating button.
- **Topics:** `android`, `accessibility`, `shizuku`, `porter`, `screen-text`, `copy-text`, `flag-secure`
- **Lizenz:** GPLv3 (liegt als `LICENSE` im Projekt)

## Release

- **Tag:** `v1.4`
- **Titel:** Copy Screen Text v1.4
- **Datei:** `CopyScreenText-v1.4-debug.apk`
- **SHA-256:** `c4ab86585fff55ae467b725be61029e45de9fecb6c38d9958c2b1682046919d7`

### Release-Text (zum Einfügen)

Copy Screen Text copies the text of the window currently on screen —
even in apps where screenshots are blocked. It does not take a picture;
it reads the text nodes of the Android UI tree.

Two engines, switchable in the app:

- **Shizuku / Porter** (default): reads via `uiautomator dump`.
  Porter, the maintained Shizuku fork by the SD Maid developer, works
  through its "Porter Compatibility" extension — tested on device.
- **Accessibility**: reads the active window directly, no Shizuku needed.

Tap the floating button over any app and the visible text lands in your
clipboard. Password fields stay masked; nothing leaves the device.

Installation is by sideload. Google Play Protect may block the install
because the app declares an accessibility service and does not come from
the Play Store — the README explains the two ways around that
(`pm install` via Shizuku/Porter, or briefly pausing Play Protect scans).

GPLv3 — take it, change it, publish your version under the same license.

## Vor dem Hochladen geprüft

- `.gitignore` schließt aus: `*.keystore`, `*.jks`, `*.apk`, `*.aab`,
  `*.idsig`, `local.properties`, Build-Ordner. Der Projekt-Keystore
  bleibt damit lokal und wird nicht veröffentlicht.
- Keine Zugangsdaten, Tokens oder persönlichen Angaben im Code oder in
  den README-Dateien gefunden.
- README beschreibt beide Modi, das schwebende Symbol, Porter als
  gepflegten Weg (inkl. Installationsreihenfolge/Binder-Hinweis und
  „Verbindung neu suchen") und die Play-Protect-Hürde.
