# CST — Anforderung v1.13 (Joachim, 17.12.2026)

**Feinere Auswahl als nur absatzweise.** Joachim: „Man müsste das nicht nur absatzweise kopieren können, sondern etwas feiner auswählen — auch einzelne Wörter oder Textabschnitte."

Technischer Rahmen: Die UI-Hierarchie fremder Apps liefert Text nur pro Knoten (Element); Wortgrenzen oder Zeichenpositionen stehen darin nicht. Feinere Auswahl daher zweistufig in CST selbst:
1. Stufe 1 wie v1.12: Element auf dem Bildschirm antippen.
2. Stufe 2: Der Elementtext öffnet sich in CSTs eigener Auswahlansicht (selektierbares Textfeld mit den üblichen Android-Auswahlgriffen). Joachim zieht Anfang/Ende auf das gewünschte Wort bzw. den Abschnitt und kopiert nur die Markierung. Der schnelle Weg (ganzes Element kopieren) bleibt als eigener Knopf in derselben Ansicht erhalten.

Umsetzung erst nach Abschluss des Porter-Nachtests zur v1.12, damit ein eventueller Porter-Befund in dieselbe Fassung einfliessen kann.
