# CST — Regeln für die Weiterentwicklung (seit v1.15)

Diese Regeln gelten für jeden, der am Code arbeitet — Mensch oder KI.
Sie sind dazu da, dass eine Reparatur nicht den nächsten Fehler erzeugt.

1. **Jeder Push wird auf GitHub gebaut und getestet** (`.github/workflows/build.yml`).
   Ein roter Lauf heisst: nicht veröffentlichen, erst reparieren.
2. **Erst Test, dann Fix.** Wird ein Fehler in der Logik gefunden, kommt
   zuerst ein Test nach `app/src/test/...` dazu, der den Fehler zeigt (rot),
   dann die Reparatur (grün). So kann der Fehler nie unbemerkt zurückkommen.
3. **Rechen-, Sortier- und Vergleichslogik gehört nach `TextLogic.java`** —
   ohne Android-Importe, damit sie getestet werden kann. Nicht in
   `BubbleService` oder `MainActivity`.
4. **Zwischenablage nur über `Clips.java`.** Kein anderer Code ruft
   `setPrimaryClip` auf.
5. **Shell-Befehle nur über `ScreenReader.runShell`** (hat ein Zeitlimit).
   Dumps nur über `fetchDump` (räumt die Datei immer weg).
6. **Kleine Schritte.** Eine Änderung = ein Thema. Neue Funktionen nicht
   im selben Schritt wie Reparaturen.
7. **Bildschirmtext ist vertraulich.** Er geht nicht ins Netz, nicht ins
   Diagnose-Protokoll, nicht in Dateien ausserhalb der App.
8. **Veröffentlichen:** Version in `app/build.gradle` erhöhen, Changelog in
   `fastlane/metadata/android/*/changelogs/<versionCode>.txt`, dann Tag
   `vX.Y` pushen — GitHub baut, testet und legt das Release mit APK an.
