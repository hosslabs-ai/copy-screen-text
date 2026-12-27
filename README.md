# Copy Screen Text

> **English** · [Deutsch](README.de.md)

**CST gives you back the freedom over your own screen.
If you can read it, you can copy it.**

A chat in a banking app could not be copied, and the screenshot came out black.
But the text was right there. That annoyance became CST: it takes the text
straight from the window instead of from a picture.

> Version 2.0 is still being tested.

*Invented by Joachim "Hoss" Ehmann · Hoss Labs*

## What CST does

- Copies all visible text, a single piece or just one word
- Collects several pieces and copies them together
- Lets you draw a frame around the part you want
- Keeps reading through long pages automatically
- Offers a floating icon over any app
- Repeats your last four copies
- Translates chats: tap a message, answer in your language, insert the translation
  (with the free app [Offline Translator](https://f-droid.org/packages/dev.davidv.translator/), on your device)

German and English.

## What happens to your text

**CST has no internet access.** No ads, no trackers, no Google services. It reads
only when you trigger it. The last result and the last four copies stay in
the app's protected storage on your device for 24 hours at most and are not backed
up to the cloud.

## Setup

**Option 1, accessibility service (no extra app):** turn on "Accessibility
instead of Shizuku" in CST, then enable the service. If Android has greyed it
out: open the app info for CST, menu ⋮, "Allow restricted settings".

**Option 2, Shizuku or Porter:** start [Shizuku](https://shizuku.rikka.app) or
[Porter](https://porter.darken.eu) and authorize CST there. If CST says Shizuku
is not running, restart the service once and search for the connection again.

If you install the APK directly, Google Play Protect may warn or block, because
CST contains an accessibility service.

## Limits

Password fields stay masked. Some apps hide their text; then there is nothing to
read. Where text exists only as a picture (many PDFs, photos), CST reads it from
the picture; mistakes are possible. This fails if the app blocks screenshots. Please use it only on your own
devices and on content you are allowed to access.

## Contributing and license

[ENTWICKLUNG.md](ENTWICKLUNG.md) (German) · [DESIGN.md](DESIGN.md) (German) · [CHANGELOG.md](CHANGELOG.md) (German)

GNU GPL version 3 or later, see [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md).
You may share and change CST. The credit to its inventor stays, and modified
versions must not pose as a Hoss product.
