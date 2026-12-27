# CST weiterentwickeln

Für jeden, der an CST arbeitet, auch für KI-Helfer.

## Feste Regeln

1. **Kein Internetzugriff.** CST liest Bildschirme, auch Banking. Dass die App
   nichts senden kann, ist ihr wichtigstes Versprechen.
2. **Nur freie Bausteine.** Keine Google-Dienste, sonst fällt CST bei F-Droid heraus.
3. **Lieber laut scheitern als falschen Text kopieren.** Passt das Fenster
   nicht, kommt eine Meldung und die Zwischenablage bleibt unverändert.
4. **Hoss-Optik erhalten**, siehe [DESIGN.md](DESIGN.md).
5. **Nicht im Weg stehen.** Keine bildschirmfüllenden Tafeln; nur Markieren und
   Rahmenziehen dürfen den Bildschirm kurz belegen, und Wischen oder Tippen beendet es.
6. **Nach jeder Fehlerbehebung die Testliste unten durchgehen.**
7. Die `applicationId` nach der ersten Veröffentlichung nie mehr ändern.
8. **Nichts beschneiden.** CST gibt dem Nutzer die Freiheit über seinen Bildschirm zurück.
   CST kopiert, was da ist. Kein Filtern, Kürzen oder Verschönern
   des Textes; wer weniger will, nimmt „Stück wählen“ oder „Rahmen ziehen“.
   Das gilt auch für Passwörter: Es sind die eigenen des Nutzers.

## Regeln für den Code (aus v1.15)

- Erst ein Test, der den Fehler zeigt, dann die Reparatur (`app/src/test`).
- Rechnen, Sortieren und Vergleichen gehört in `TextLogic.java`, ohne Android-Teile.
- Zwischenablage nur über `Clips.java`, Shell-Befehle nur über `ScreenReader.runShell`.
- Bildschirmtext kommt nie ins Diagnose-Protokoll oder in Dateien außerhalb der App.
- Ein roter Lauf auf GitHub heißt: nicht veröffentlichen, erst reparieren.

## Bauen

GitHub baut nach jeder Änderung selbst (Reiter „Actions“), startet die App in einem
Test-Handy und macht Bildschirmfotos. Aus jedem Entwurfszweig entsteht eine
Testversion mit festem Link unter „Releases“. Von Hand:

```
python3 tools/hoss_check.py
./gradlew testDebugUnitTest assembleDebug
```

Damit neue Versionen über alte installiert werden können, müssen auf GitHub die
Geheimnisse `CST_KEYSTORE_BASE64`, `CST_KEYSTORE_PASSWORD` und `CST_KEY_ALIAS`
hinterlegt sein. Schlüsseldatei und Passwort gehören nie in das Projekt.

## Testliste am echten Handy

Jeweils einmal im Modus Shizuku/Porter und einmal im Modus Bedienungshilfe:

- [ ] „Bildschirmtext lesen“, dann in eine andere App tippen: richtiger Text?
- [ ] Lesen starten und 30 Sekunden warten: Fehlermeldung bleibt nach der Rückkehr stehen?
- [ ] Symbol → Alles kopieren
- [ ] Symbol → Stück wählen → Nur dieses Stück → Wort markieren → Markierung kopieren
- [ ] Symbol → Stück wählen → Alles, in einem langen Chat, der nicht oben steht
- [ ] Symbol → Mehrere Stücke sammeln
- [ ] Symbol → Bereich wählen: eine einzelne flache Zeile einrahmen
- [ ] Faltgerät auf- und zuklappen: Symbol sichtbar, Markierungen am richtigen Ort?
- [ ] Symbol → Chat übersetzen in WhatsApp: Nachricht antippen, antworten, einfügen. Nichts wird von selbst abgeschickt?
- [ ] Dasselbe, wenn im Nachrichtenfeld schon etwas steht: bleibt es erhalten?
- [ ] Übersetzen mit und ohne installierte Übersetzungs-App
- [ ] Kleine Fenster: verschiebbar, ✕ und Zurück-Taste schließen, App daneben bedienbar?
- [ ] Beim Markieren wischen: verschwindet CST sofort?
- [ ] Tastatur im Chat-Fenster: verdeckt sie das Eingabefeld nicht?
- [ ] Sprache umschalten, während das Symbol läuft
- [ ] Symbol lange drücken: verschwindet ohne Absturz

## Zu F-Droid

`fdroid/io.github.hosslabs_ai.copyscreentext.yml` ist der Entwurf der Anmeldung.
F-Droid verlangt in der Regel 6 Monate öffentliche Entwicklung oder nachweisbare
Nutzer (Stand Dezember 2026, vor dem Antrag neu prüfen).
Voraussetzung ist außerdem die Version auf GitHub mit der Marke `v2.0.2`. F-Droid baut und
signiert selbst; die Fassung von dort und die von GitHub lassen sich daher nicht
gegenseitig aktualisieren.
