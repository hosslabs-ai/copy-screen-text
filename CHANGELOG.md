# Änderungen

## 2.1

- Zweiter Weg: Gibt eine App keinen brauchbaren Text heraus (viele PDFs, Fotos),
  liest CST vom Bild. Alles auf dem Gerät, die Aufnahme wird nie gespeichert.
  CST sagt dazu, dass Zahlen zu prüfen sind

## 2.0.3

- „Rahmen ziehen“ kann scrollen: CST liest den Bereich im Rahmen bis zum Ende
- Klappt das Lesen nicht sofort, versucht CST es bis zu dreimal

## 2.0.2

- Shizuku/Porter zuerst: Fehlt nur die Freigabe, fragt CST danach
- Scheitert das Lesen dort, versucht es die Bedienungshilfe, wenn sie an ist
- Geräte mit zwei Bildschirmen: CST prüft jetzt beide auf das vorn liegende Fenster
- Mehr Angaben im Diagnose-Protokoll, wenn ein Fenster nicht gelesen werden kann

## 2.0.1

- Leitspruch in Beschreibung und „Über CST“
- Knopf „Liste leeren“ löscht alle gemerkten Kopien sofort
- Passwortfelder werden nicht mehr übersprungen. Verdeckte Passwörter gibt Android
  selbst meist nur als Punkte heraus

## 2.0

Diese Fassung hat eine neue App-Kennung. Sie installiert sich neben der alten
Version; die alte bitte danach deinstallieren.

### Neu

- Kein Internetzugriff mehr, keine Google-Bausteine
- „Über CST“ mit Erfinder, Entstehungsgeschichte und Lizenz
- „Chat übersetzen“: Nachricht antippen, Übersetzung lesen, auf Deutsch antworten,
  die Übersetzung ins Nachrichtenfeld einfügen. Nutzt die freie App „Offline Translator“
- „Übersetzen“ auf der Startseite gibt den Text an eine Übersetzungs-App weiter
- CST steht nicht mehr im Weg: kleine, verschiebbare Fenster statt abgedunkeltem
  Bildschirm. Schließen mit ✕, Zurück-Taste oder einem Tipp daneben; beim Markieren
  beendet ein Wischen die Auswahl. Das Menü am Symbol ist zweispaltig und kürzer
- Kopierte Texte landen nicht mehr in der Google-Sicherung

- Der Rahmen erscheint sofort, gelesen wird nebenbei
- Ist der gewählte Lese-Weg nicht bereit, nimmt CST automatisch den anderen
- Kopierte Texte werden nach 24 Stunden gelöscht
- Aus v1.15 übernommen: Kopien ohne Vorschau, Zeitlimit gegen Einfrieren

### Behobene Fehler

1. „Alles“ begann oft mitten im Text, weil schon eine feste Titelzeile als Anfang galt.
2. „Alles“ und „Ab hier bis zum Ende“ brachen nach 12 Schritten ohne Hinweis ab. Jetzt 30 Schritte und ein Hinweis, wenn etwas fehlen kann.
3. Beim Weiterlesen konnte nach einem App-Wechsel Text der anderen App hineingeraten.
4. Im Modus Bedienungshilfe wurde bei falschem Fenster fremder Text kopiert.
5. Nach einem gescheiterten Lesen stand bei der Rückkehr der alte Text da statt der Fehlermeldung.
6. „Kopieren“ und „Teilen“ übernahmen auch Fehlermeldungen als Text.
7. Nach Auf-/Zuklappen oder Drehen rechnete das Symbol mit der alten Bildschirmgröße.
8. Das Symbol ließ sich aus dem Bild schieben.
9. Flache Rahmen um eine einzelne Zeile wurden ohne Hinweis verworfen.
10. In der Feinauswahl wurde nach einer Textänderung der falsche Ausschnitt kopiert.
11. Absturz, wenn die Erlaubnis „Über anderen Apps einblenden“ entzogen wurde.
12. Absturz möglich, wenn Shizuku/Porter im falschen Moment wegbrach.
13. Nach dem Ausblenden des Symbols konnte noch ein Auswahlfenster erscheinen.
14. Der Schalter für das Symbol sprang auf „aus“, obwohl das Symbol lief.
15. Nach dem Erteilen der Erlaubnis musste man den Schalter ein zweites Mal antippen.
16. Ein eingetragenes festes Ziel ließ sich nicht mehr löschen.
17. Mehrfaches Tippen auf „Lesen“ startete mehrere Lesevorgänge hintereinander.
18. Shizuku/Porter wurde ab Android 11 teils als „nicht installiert“ gemeldet.
19. Apps im Arbeitsprofil wurden im Shizuku-Modus nicht erkannt.
20. Beschriftungen ohne sichtbaren Text wurden im Shizuku-Modus ausgelassen.
21. Das Menü am Symbol behielt nach dem Sprachwechsel die alte Sprache.
22. Der normale Bauweg (Gradle) war falsch eingestellt.

Die Zwischendatei im Shizuku-Modus liegt jetzt zuerst in einem Ordner, den
andere Apps nicht lesen können.
