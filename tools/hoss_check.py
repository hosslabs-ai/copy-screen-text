#!/usr/bin/env python3
"""Wächter für CST: Hoss-Optik, kein Internet, nur freie Bausteine."""
import hashlib
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"
COLORS = {
    "paper_cream": "#F4EDD8", "paper_block": "#FBF7EA", "ink": "#26221C",
    "ink_soft": "#6E6252", "accent_coral": "#DE6B64", "on_accent": "#2B2320",
}
LOGO_SHA256 = "432e260d5313a5f1c56794336e2a8ea45bcf2d883356847694cbcec5f7632821"
errors = []


def read(path):
    return (ROOT / path).read_text(encoding="utf-8")


def strings(folder):
    text = (RES / folder / "strings.xml").read_text(encoding="utf-8")
    return dict(re.findall(r'<string name="(\w+)">(.*?)</string>', text, re.S))


colors = dict(re.findall(r'<color name="(\w+)">(#\w+)</color>',
                         read("app/src/main/res/values/colors.xml")))
for name, value in COLORS.items():
    if colors.get(name, "").upper() != value:
        errors.append(f"Hoss-Farbe {name} ist {colors.get(name)}, soll {value}")

logo = (RES / "drawable-nodpi/hoss_labs_logo.png").read_bytes()
if hashlib.sha256(logo).hexdigest() != LOGO_SHA256:
    errors.append("Hoss-Labs-Logo wurde verändert")
if "@drawable/hoss_labs_logo" not in read("app/src/main/res/layout/activity_main.xml"):
    errors.append("Hoss-Labs-Logo fehlt auf der Startseite")

en, de = strings("values"), strings("values-de")
for name in sorted(set(en) ^ set(de)):
    errors.append(f"Text {name} fehlt in einer der beiden Sprachen")
for lang, table in (("EN", en), ("DE", de)):
    if "Ehmann" not in table.get("about_text", "") or "Hoss Labs" not in table.get("author_byline", ""):
        errors.append(f"Hinweis auf den Erfinder fehlt ({lang})")

if "android.permission.INTERNET" in read("app/src/main/AndroidManifest.xml"):
    errors.append("Internetzugriff ist wieder im Manifest")
for line in read("app/build.gradle").splitlines():
    if re.search(r"^\s*implementation\b", line) and not any(
            ok in line for ok in ("dev.rikka.shizuku", "cz.adaptech.tesseract4android")):
        errors.append("Neuer Baustein, erst auf freie Lizenz prüfen: " + line.strip())

if errors:
    print("Hoss-Prüfung NICHT bestanden:")
    print("\n".join("- " + e for e in errors))
    sys.exit(1)
print("Hoss-Prüfung bestanden.")
