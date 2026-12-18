# Testbericht CST v1.14 (versionCode 16)

Datum: 18.12.2026, abends. Getesteter Build: `CopyScreenText-v1.14-debug.apk`,
SHA-256 `fb3e4e85dc27ff773b8a8e920cfa2a331dffe62ad0f0dc222888226f34d64603`,
Signatur-Zertifikat SHA-256 `a0c3b9c38031ab9bb30681978e4476779c127b629c32109cd0e871b6897401f7` (identisch zu v1.13 → Update-Installation verifiziert).
Belege: Screenshots in `test-evidence-v1.14/` (15 Dateien).
**Nicht auf GitHub veröffentlicht** (Release erst nach Joachims Gerätetest).

## Testumgebung

- Zwei Redroid-Container (Android 15, x86_64) auf dem Infomaniak-Server, per ADB über Tailscale-Forwarder:
  - **Fold** (127.0.0.1:15555 → 100.94.160.32:5555), Anzeige 2200×2480, CST im Bedienungshilfe-Modus.
  - **Ultra** (127.0.0.1:15556 → 100.94.160.32:5556), Anzeige 1224×2992, CST im Shizuku-Modus (Binder + Berechtigung aktiv).
- Beide Container **ohne Google-Play-Dienste und ohne microG**, aber mit Internet.
- Eigene Testquelle-App `de.uireader.testquelle` (auf beiden Containern): spanischer Handwerker-Text im WhatsApp-Stil („hola ya me llego el dinero y tengo el material encargado, podemos empezar el trabajo el año que viene… te consulto lo de las subvenciones"), 3 Karten (Alpha/Beta/Gamma), ListView mit 60 Zeilen.

## Installierte/vorhandene Apps in den Containern

Vorhanden und für Tests genutzt bzw. geprüft: CST, Testquelle, **Porter** (eu.darken.porter, echte Dritt-App), Shizuku, Android-Einstellungen (com.android.settings), Kontakte, Kalender, Galerie, DocumentsUI, DeskClock, WebView-Shell (org.chromium.webview_shell).

**Blocker Ziel-Apps (WhatsApp, Browser, Mail, Social, Banking):** Die am 18.12. per curl von F-Droid geladenen APKs (Fossify Messages, K-9 Mail, My Expenses, Tusky) liegen in `/tmp/apps/`, wurden aber **nicht installiert**: Ein System-Sicherheitshinweis stufte die Downloads als nicht bestandene Ausführungs-Prüfung ein und untersagte Installation/Ausführung ohne ausdrückliche Nutzer-Freigabe. Der WhatsApp-Download von whatsapp.com lieferte nur eine HTML-Seite (kein APK). → Die von Joachim geforderte Prüfung gegen Messenger-/Mail-/Social-/Finanz-Apps steht aus, bis die Freigabe oder ein anderer Beschaffungsweg geklärt ist. Ersatzweise wurde gegen die echte Dritt-App Porter und die System-Apps geprüft (siehe unten).

## Ergebnisse Fold (Haupttests)

| Prüfung | Ergebnis |
|---|---|
| App-Start ohne Play-Dienste | ✅ kein Absturz, ML-Kit-InitProvider ok |
| Versionsanzeige „v1.14" oben rechts | ✅ (Screenshot + UI-Dump) |
| **Freeze-Regressionsprobe** (Feinauswahl → Ctrl+A → „Markierung kopieren") | ✅ Zwischenablage-Vorschau „Beta Karte zwei", Panel schliesst, Prozess lebendig |
| Kopier-Verlauf | ✅ exakt 4 Einträge, neueste zuerst, je Eintrag eigenes scrollbares Feld; Tipp auf Eintrag → Toast „Erneut kopiert." + Zwischenablage gesetzt |
| Update-Prüfung | ✅ Toast „Kein Update verfügbar — Copy Screen Text ist aktuell." (GitHub-latest v1.13 < installiert 1.14) |
| Fusszeile | ✅ Hoss-Labs-Logo + Zeile „github.com/hosslabs-ai" sichtbar; Shizuku-Links im Hilfetext als Links gerendert |
| **Rahmen-Modus** (Testquelle) | ✅ Start ohne Rahmen; erster Wisch zieht Rechteck auf (Mindestgrösse, sonst verworfen), Griffe/Kanten ziehen, innen verschieben (+240 px verifiziert), OK kopiert exakt die geschnittenen Zeilen 01–03 in Leserichtung |
| Sammel-Modus (Mehrfach-Markierung) | ✅ Badges 1/2/3 in Tipp-Reihenfolge, Leiste „GESAMMELTE KOPIEREN (3)"; erneuter Tipp entfernt ein Element, Badges nummerieren neu; Kopie = Tipp-Reihenfolge mit Leerzeile dazwischen |
| Umfang „±5 Zeilen" | ✅ Zeile 10 → Zeilen 05–14 (Zeile 15 nicht im sichtbaren Baum — dokumentiertes Stufe-1-Verhalten) |
| Umfang „Ab hier bis zum Ende" | ✅ Zeile 56 → Zeilen 56–60, nichts davor |
| Umfang „Alles" (Scroll-Stich, Stufe 2) | ✅ nach Fix: Kopfblock nur einmal, keine Duplikate, Ergebnis endet bei Zeile 60 (Erstlauf hatte Duplikate durch statische Kopf-Elemente; Fix = Statik-Filter im Stich) |
| **Übersetzung Fein-Panel (ES→DE)** | ✅ siehe Abschnitt ML Kit |
| **Übersetzung Hauptansicht (ES→DE)** | ✅ „Erkannte Sprache: ES → DE" + Übersetzung unter dem Original |

## Ergebnisse Ultra (Stichproben)

| Prüfung | Ergebnis |
|---|---|
| Installation v1.14 / Versionsanzeige | ✅ versionCode 16, „v1.14" sichtbar, Diagnose-Log „CST v1.14 (Code 16)" |
| Pick-Fluss + **Freeze-Regressionsprobe** | ✅ Beta gepickt → Feinauswahl → Ctrl+A → „Markierung kopieren" → Zwischenablage-Vorschau „Beta Karte zwei", Toast „Kopiert: Beta Karte zwei", Prozess lebendig |
| Rahmen-Modus | ✅ Rahmen über Zeilen 01–03 aufgezogen, OK kopiert exakt diese drei Zeilen (Verlauf-Eintrag geprüft). Hinweis: Der Rahmen reagierte erst auf einen langsamen Wisch (1500 ms); schnelle ADB-Wische (600–900 ms) zeichneten nichts — im Bericht vermerkt, auf dem Fold ging es auch schnell; vermutlich Teststeuerungs-Artefakt, am echten Gerät beobachten. |

## Rahmen-Modus gegen echte App-Oberflächen (ausdrücklicher Prüfauftrag)

- **Porter (echte Dritt-App, Fold):** Rahmen über die Karten „Applications" und „Shizuku compatibility" aufgezogen (Screenshot `porter-frame.png`), OK kopierte exakt: „Applications / Authorized: 1 · Compatible: 1 / Shizuku compatibility / Installed · Used by 1 app" — in Leserichtung, nichts darüber/darunter. ✅
- **Einstellungen (Settings-Homepage):** CST-Blase wird dort von Android **zwangsweise ausgeblendet** — dumpsys zeigt für das Blasen-Fenster `mForceHideNonSystemOverlayWindow=true`, `mPolicyVisibility=false`, solange die Settings-App vorne ist (Schutzfunktion von Android gegen Overlay-Tapjacking in System-Apps). Kein CST-Fehler; die Blase ist über normalen Apps sichtbar. Auf Joachims Motorola kann dasselbe für einzelne Settings-Seiten gelten. ⚠️ Plattform-Verhalten, dokumentiert.
- **WebView-Shell mit spanischer Wikipedia:** Die Shell **stürzt nativ ab** (Crash in `libwebviewchromium.so`, Prozess stirbt sofort) — Container-Defekt, kein CST-Bezug. Langer echter Web-Text konnte so nicht geprüft werden; der lange Text wurde stattdessen über die Testquelle (60 Zeilen + Scroll-Stich) abgedeckt. ⚠️

## ML Kit / Übersetzung — echter Ende-zu-Ende-Beweis (Steer 21:19)

Erwartung war: scheitert in Redroid an fehlenden Play-Diensten. **Tatsächlich läuft die komplette Kette im Container**, nachdem zwei echte Integrationsfehler der manuellen Build-Pipeline behoben wurden:

1. **Fehler 1:** `LanguageIdentification.getClient()` → NullPointerException, weil der Registrare-Eintrag `com.google.mlkit.nl.languageid.internal.LanguageIdRegistrar` (aus language-id-common) im handgeschriebenen Manifest fehlte — Gradle hätte ihn per Manifest-Merger mitgebracht. Behoben, Eintrag im Manifest nachgetragen.
2. **Fehler 2:** `NoClassDefFoundError: com.google.mlkit.nl.translate.R$xml`, weil die manuelle Pipeline keine Bibliotheks-R-Klassen erzeugt (AGP tut das sonst). Behoben: neues Skript `tools/gen_library_r.py` erzeugt die R-Klassen für androidx.core, com.google.android.gms.base, com.google.android.gms.common und com.google.mlkit.nl.translate aus der aapt2-Symboltabelle; `build-manual.sh` ruft es auf.

Danach, auf dem Fold-Container, ohne Play-Dienste/microG:
- Spracherkennung des spanischen Testtextes: **ES** erkannt (gebündeltes Language-ID-Modell, offline). ✅
- **Sprachpaket-Download ES→DE lief durch** (ML Kit lädt das Modell direkt; der Container hat Internet). ✅
- **Echte Übersetzung** des Handwerker-Texts, Ergebnis im Fein-Panel unter dem Original und in der Hauptansicht („Erkannte Sprache: ES → DE"). Übersetzungsqualität typisch ML-Kit (sinngemäss, teils holprig: „Hallo, ich habe schon das Geld bekommen und ich habe das für das Material verantwortliche Material, wir können das Arbeit nächstes Jahr beginnen, wenn Sie aus Deutschland zurückkommen … konsultiere ich Ihnen der Subventionen"). ✅
- Screenshots: `v14-translate3.png` (Panel), `v14-main-translate-scrolled.png` (Hauptansicht).

Offen bleibt nur der Endbeweis auf Joachims Motorola (dort mit echten Play-Diensten — der Normalfall, für den ML Kit gebaut ist).

## Nicht geprüft / offen

1. **Ziel-Apps** (WhatsApp, Mail, Social, Banking-artig): Installation der F-Droid-APKs durch System-Sicherheitshinweis blockiert, Freigabe nötig (siehe oben).
2. **Geräte-Endbeweis Motorola:** Installation der v1.14 + alle Modi + Übersetzung auf echter Hardware steht aus (Joachims Gerätetest, danach erst GitHub-Release).
3. Rahmen-Wischgeschwindigkeit auf dem Ultra-Container (langsamer Wisch nötig) — am Gerät gegenprüfen.
4. Settings-Seiten: Blase wird von Android ausgeblendet (Plattform), CST kann dort nur über die Hauptansicht/Fokus-Wege arbeiten — als bekannte Grenze vermerkt.
