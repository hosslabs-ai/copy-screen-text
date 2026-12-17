# CST — Anforderung v1.14 (Joachim, 17.12.2026)

**Bereichs-Auswahl mit verschiebbarem Fenster.** Joachim: „Wenn man nur den Teil eines Textes herauskopieren wollte, dann wäre es schön, wenn es so ein Fenster gäbe, das man großziehen kann und dann verschieben und dann OK drücken."

Umsetzung: Dritter Auswahlmodus neben Element-Auswahl (v1.12) und Feinauswahl (v1.13):
- Über dem Bildschirm erscheint ein Rahmen (Overlay) mit Griffen an Ecken/Kanten: an den Griffen grösser/kleiner ziehen, innen anfassen und verschieben — wie ein Zuschnitt-Rahmen in Foto-Apps.
- „OK"-Knopf an der Blase/am Rahmen: CST sammelt alle Textknoten, deren Bildschirm-Grenzen den Rahmen schneiden, sortiert sie in Leserichtung (oben→unten, links→rechts) und kopiert sie am Stück.
- Sinnvoll für Bereiche aus mehreren Elementen/Absätzen; die beiden bestehenden Modi bleiben für Einzelelemente und Wort-Feinheit.
- Datenbasis vorhanden: Knoten + bounds liefert die Lese-Logik in beiden Modi (Shizuku-Dump und Bedienungshilfe) bereits.

## Kopier-Verlauf (Joachim, 17.12.2026)

„Für die neue Version wäre es gut, wenn man die letzten zwei, drei, vier Sachen sehen würde, die man sich kopiert hat, und es wäre schön, wenn man scrollen könnte in den Sachen, die man sich kopiert hat."

Umsetzung:
- Verlauf der letzten ~4 Kopien in der Hauptansicht (jeder Kopier-Vorgang aus allen Modi: Alles lesen, Element, Feinauswahl, Rahmen).
- Jeder Eintrag in einem eigenen, in sich scrollbareren Textfeld (lange Texte durchscrollbar, ohne die ganze Seite zu sprengen).
- Naheliegende Ergänzung (von Muse notiert, nicht ausdrücklich verlangt): Eintrag antippen = erneut kopieren.
