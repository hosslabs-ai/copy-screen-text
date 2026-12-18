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

## Links zu Shizuku und Porter hinterlegen (Joachim, 17.12.2026)

„Wir könnten ja auch lieb sein. Wir schreiben doch irgendwo hin Shizuku/Porter — wir könnten doch die Links hinterlegen, dann sind doch auch alle ganz arg glücklich."

Umsetzung:
- In der App: Überall, wo Shizuku/Porter genannt werden (Status-/Diagnosebereich, Hilfe-/Info-Texte), antippbare Links zu den offiziellen Seiten hinterlegen — Shizuku (shizuku.rikka.app / RikkaApps) und Porter (porter.darken.eu / d4rken-org), damit Nutzer die benötigte Gegenstelle direkt finden.
- In README und den Store-/Fastlane-Texten dieselben Links setzen (Textteil kann sofort in die vorbereiteten Unterlagen, App-Teil kommt mit v1.14).

## Mehrfach-Markierung: Sammeln zu einem Copy (Joachim, 17.12.2026)

Joachims Beschreibung: Mehrere gefundene Textfelder nacheinander markieren — Markierung 1, Markierung 2, Markierung 3 — und alles zusammen als EIN Copy-Paste übernehmen.

Umsetzung:
- Im Auswahl-Modus Elemente antippen = zur Sammlung hinzufügen statt sofort zu kopieren; die gewählten Kästen bekommen Nummern-Badges (1, 2, 3 …) in Tipp-Reihenfolge.
- Sammelleiste zeigt Anzahl + Vorschau; „Kopieren" legt alle Stücke in der markierten Reihenfolge (durch Absatz getrennt) in die Zwischenablage; einzelnes Stück per erneutem Antippen wieder entfernbar; „Abbrechen" verwirft die Sammlung.
- Ergänzt die bisherigen Wege (Einzel-Tipp-Kopie bleibt als Schnellweg bestehen bzw. wird Modus-Wahl: „Einzeln" / „Sammeln").

## Kopier-Umfang: „Alles" / Zeilen rückwärts+vorwärts (Joachim, 17.12.2026)

Joachims Beschreibung: Beim Kopieren draufdrücken und sagen können „Alles" — oder z. B. fünf Zeilen rückwärts und fünf Zeilen vorwärts ab der angetippten Stelle. Vorbild: der Scroll-Screenshot grosser Handys (sein Razr Ultra), der bis nach unten weiterläuft.

Machbarkeit (Muse, 17.12. geprüft/gedacht): Geht, in zwei Tiefen.
- Stufe 1 (einfach): Umfang innerhalb des gerade gerenderten Knotenbaums erweitern (±N Elemente in Leserichtung um das angetippte Element). RecyclerView & Co. rendern meist mehr als den sichtbaren Ausschnitt — deckt oft schon mehr als den Bildschirm.
- Stufe 2 (Scroll-Stich): CST scrollt die Ziel-App selbst (Bedienungshilfe: Scroll-Aktion auf dem scrollbaren Knoten; Shizuku/Porter: input swipe), liest nach jedem Schritt neu und näht die Texte überlappungsbereinigt zusammen — bis ±N Zeilen, bis Anfang/Ende oder „Alles" (bei endlosen Feeds mit Obergrenze + Stopp-Knopf). Grenzen: eigens gezeichnete Oberflächen (Spiele, manche WebViews) liefern kaum Knoten; dort greift nur Stufe 1 bzw. nichts.
Umsetzung: In der Auswahl bzw. nach dem Antippen eines Elements Umfang anbieten: „Nur dies" / „±5 Zeilen" / „Ab hier bis Ende" / „Alles".

## Logo klickbar + GitHub-Zeile (Joachim, 17.12.2026)

- Das Hoss-Labs-Logo in der Fusszeile der Startseite wird antippbar und öffnet die GitHub-Organisationsseite: https://github.com/hosslabs-ai (bewusst die Org-Seite allgemein, nicht nur dieses Repo — es können weitere Apps dazukommen).
- Darunter eine sichtbare Zeile als erkennbarer GitHub-Link (z. B. „github.com/hosslabs-ai"), ebenfalls antippbar, gleiches Ziel.
- Ergänzung (Joachim, 18.12.2026): Die Versionsnummer sichtbar einblenden. **Platzierung nach Joachim (18.12.2026): am besten oben rechts auf der Titelseite; falls das nicht passt, neben dem Hoss-Labs-Logo in der Fusszeile (dort ist genug Platz).** Aktuell steht die Version nirgends sichtbar in der App — nur im Diagnose-Protokoll (erste Zeile „App-Start: CST v…") und in den Android-App-Einstellungen. Joachim hat sie nach dem Update vergeblich gesucht.

---

## On-Screen-Übersetzung des kopierten Textblocks (Joachim, 18.12.2026 — in v1.14 aufgenommen)

Joachims Idee: „Könnten wir eigentlich den Textblock auch kopieren und On-Screen dann übersetzen?" — Zuerst nur als Kandidat notiert; **am 18.12.2026 abends hat Joachim den Bau von v1.14 angeordnet und die Übersetzung ausdrücklich mit aufgenommen** („die Übersetzung gut finden würde").

Umsetzung (Muse-Vorschlag, 18.12.2026):
- On-Device-Übersetzung mit ML Kit Translate: läuft komplett auf dem Telefon, Sprachpaket einmalig herunterladen (~30 MB pro Sprachpaar), danach offline. Kein API-Key, keine Kosten, und der Text verlässt das Gerät nicht — wichtig bei genau den Apps, für die CST gebaut wurde (Banking, Behörden).
- Ausgangssprache automatisch erkennen (ebenfalls ML Kit).
- Anzeige der Übersetzung im CST-Panel unter dem Original oder als Overlay über dem Block.
- Cloud-Alternative (z. B. DeepL) nachrangig: etwas bessere Qualität, aber Text geht an einen Server und es kostet pro Zeichen — gegen das CST-Prinzip.
- Offene Produktfrage: Basis- oder Pro-Funktion — entscheidet Joachim.
