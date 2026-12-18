# Copy Screen Text

> **English** · [Deutsch](README.de.md)

**Copy Screen Text** reads the **text of the currently visible window
from the UI tree** (the Android accessibility hierarchy) instead of
taking a screenshot. That is why it also works where screenshots are
blocked by `FLAG_SECURE` (e.g. banking apps): the block stops image
capture, not the text nodes of the interface.

The app is general-purpose — it works with **any app and any window**.
Auto mode is the default; no target app needs to be configured.

## Language

The app is **bilingual (German/English)**. On the very first start, a
dialog (“Sprache / Language”) asks for the language; the choice is
saved and applies immediately. Without a choice, the system language
applies if it is German or English, otherwise English. The **DE | EN**
switch at the top right of the start page changes the language at any
time — the selection is stored.

## Design

Since v1.8 the app wears the **“Variant C — letterpress / paper
launcher”** design: a warm cream paper background (`#F4EDD8`), blocks
with a thin dark outline, bold condensed capitals (Oswald style) for
headings and buttons, and a soft coral red (`#DE6B64`) as the accent
for buttons, switches and the active language. There are no dark
surfaces anywhere; the status and navigation bars are light, too.

The launcher icon is the letterpress “CST” stamp, and the Hoss Labs
mini logo sits as a footer at the bottom of the start page. In the
header, the right-hand column shows “Author: Hoss Labs” above the
DE | EN language switch.

## Installation

The APK is installed via sideloading (GitHub release). Two hurdles are
normal and not a fault of the app:

- **Google Play Protect** hard-blocks the installation (with no
  “install anyway” option) because the app declares an accessibility
  service and does not come from the Play Store. Ways around it:
  install the APK via shell (`pm install` through Shizuku/Porter, e.g.
  with aShell You) — the Play Protect check does not apply there — or
  install it with the **Universal Installer** app
  ([F-Droid](https://f-droid.org/packages/app.pwhs.universalinstaller/),
  [GitHub](https://github.com/pass-with-high-score/universal-installer))
  in Shizuku/Porter mode, which installs silently through the shell the
  same way and is likewise not blocked by Play Protect — or, in the
  Play Store under Profile → Play Protect → gear icon, switch off
  “Scan apps with Play Protect” briefly, install, and switch it back
  on.
- **Shizuku or Porter:** For Shizuku mode, one of the two is enough.
  Porter (by d4rken, the SD Maid developer) is the maintained Shizuku
  fork and the recommendation for new installs. Copy Screen Text talks
  to the Shizuku interface; under Porter it runs through the bundled
  “Porter Compatibility” extension. Note: the extension carries the
  same package name as the original Shizuku and cannot be installed
  alongside it — Porter replaces Shizuku through its built-in flow and
  carries over the existing grants. So do not uninstall Shizuku by
  hand first; follow Porter’s “Shizuku compatibility” screen instead.

**Links:** [Shizuku](https://shizuku.rikka.app) ·
[Porter](https://porter.darken.eu)

## How it works

There are **two read modes**, switched in the app (“Accessibility
instead of Shizuku”). The choice is stored, and both modes deliver
their result to the same output: the app’s text field, the clipboard,
and the “last result”.

### Shizuku mode (default)

**Shizuku** must be installed and running on the device, and Copy
Screen Text needs a grant there. That is this mode’s core permission —
no network, no trackers; no storage access is needed (the dump file is
read via shell). Reading is done via `uiautomator dump`.

### Porter instead of Shizuku

Instead of the original Shizuku, **Porter** can run — the maintained
Shizuku fork by d4rken, the SD Maid developer. Copy Screen Text keeps
talking to the Shizuku interface; the connection is provided by
Porter’s bundled **“Porter Compatibility”** extension. It appears under
the same package name as the original Shizuku
(`moe.shizuku.privileged.api`) and replaces it — the two cannot be
installed side by side. Switching through Porter’s built-in flow
carries over the existing grants; so do not uninstall Shizuku by hand
first.

One ordering problem is known: the service hands its connection (the
“binder”) to the apps it knows when it starts. If Porter was already
running **before** Copy Screen Text was installed, the service does not
know the app yet — Copy Screen Text then reports “Shizuku is not
running” even though the service is up. Remedy: restart the Porter
service once (via “Open manager” in the app) and then tap **“Search
connection again”** in Copy Screen Text.

The **diagnostics block** in the app (visible in Shizuku mode only)
shows whether that is the issue: it lists live whether the server app
is installed, whether a binder is present and — if so — the server
version, server UID, and permission status. “Search connection again”
cleanly re-registers the app’s binder listeners and re-reads all
values.

### Accessibility mode

The app’s own accessibility service reads the active window’s tree
directly — no Shizuku, no shell. The service has to be switched on
once: tap “Enable accessibility service” in the app and activate
“Copy Screen Text” in the accessibility settings. The app shows
whether the service is active.

**Note for Android 13+:** For apps installed via APK (rather than a
store), Android initially restricts accessibility services. First
enable “Allow restricted settings” in the app info of Copy Screen
Text via the ⋮ menu — only then can the service be switched on.

Both modes read the same text values (text, or the content description
of an element as a fallback) and use the same filter logic (auto mode
or an optional fixed target).

### Auto mode (default)

Tap “Read screen text” and then tap into the window you want to read.
The app waits until any other window has focus, reads its text nodes
(via Shizuku shell/`uiautomator dump` or via the accessibility
service, depending on the mode) and copies the result to the
clipboard. It is also shown in the app’s text field, where it can be
copied or shared.

### Floating icon

A switch in the app shows a small, movable round icon over other apps
(like floating keyboards). It triggers reading in the currently
selected mode (Shizuku or accessibility):

- **Tap**: immediately reads the text of the current foreground window
  and copies it to the clipboard — without switching apps. A toast
  confirms it (“… lines copied”).
- **Drag**: moves the icon.
- **Long press**: hides the icon (stops the service). Tapping the
  ongoing notification also stops it.

This needs two more permissions: “Display over other apps” (overlay)
and — from Android 13 — notifications, so the service’s ongoing
notification is visible.

### Fixed target (optional)

If you always want to read the same app, you can enter a target
package (or adopt it from the currently focused window via “Adopt
focus”) and enable the “Use fixed target” switch. Only then does the
app wait for exactly that one window; without the switch, auto mode
always applies.

## Limits

- Password fields are masked in the UI tree and stay masked.
- Some apps hide nodes or deliver empty texts; then there is nothing
  to read.
- Only what the interface offers as text nodes is read — no pixels, no
  OCR, no bypassing encryption. Your own device, your own content,
  your own grant.

## Building

Android project (Java, minSdk 29, targetSdk 34), Shizuku API 13.1.5
from Maven Central (Shizuku mode only). On a normal machine:

```
./gradlew assembleDebug
```

Technical details, signing, and the manual build path are in
[README-Build.md](README-Build.md).

_Internal project name: UIReader — the applicationId `de.uireader.app`
stays unchanged for update reasons; the visible app name is
“Copy Screen Text”._

## License

GPLv3 — see [LICENSE](LICENSE). Anyone may take the code, modify it,
and publish their version; whoever releases a modified version must
publish the source code under the same license again.

**Author: Hoss Labs**
