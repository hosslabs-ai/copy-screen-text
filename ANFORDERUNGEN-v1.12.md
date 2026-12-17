# CST — Anforderungen nächste Fassung (v1.12), von Joachim am 17.12.2026

1. **Hauptansicht scrollbar machen.** Aktuell ist die Hauptansicht nicht scrollbar; auf dem razr 60 ultra ist dadurch u. a. der „Diagnose kopieren"-Knopf unerreichbar. Auf beiden Geräten (razr 60 ultra, razr fold) bestätigt. Fix: Inhalt in eine ScrollView legen; vor Auslieferung in eigener Testumgebung prüfen.

2. **Textstück-Auswahl über die schwebende Blase (Wunsch Joachim, 17.12.2026).** Neben dem Kopieren des gesamten Bildschirmtexts soll man mit der Blase auch nur EIN Textstück auf dem Bildschirm auswählen und kopieren können. Geplanter Ablauf: Blase antippen → Auswahlmodus → die auf dem Bildschirm vorhandenen Textelemente werden an ihrer echten Position markiert/antippbar (die Knoten-Grenzen sind aus der UI-Hierarchie bekannt) → gewünschtes Element antippen → nur dieser Text landet in der Zwischenablage. Ergänzend möglich: Bereich aufziehen und alle darin liegenden Elemente übernehmen.
