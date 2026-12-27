package de.uireader.app;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuRemoteProcess;

/**
 * Gemeinsame Lese-Logik von UIReader: Fokus-Ermittlung und Auslesen des
 * UI-Baums per Shizuku-Shell. Wird von der MainActivity (Lesen mit
 * Fokus-Polling) und vom BubbleService (Lesen per schwebendem Symbol,
 * Auto-Modus auf das aktuelle Vordergrund-Fenster) genutzt.
 *
 * Grundprinzip: UIReader liest den Text eines Fensters aus der
 * Bedienungshilfen-Hierarchie (uiautomator dump) statt ein Bildschirmfoto
 * zu machen. Dadurch funktioniert es auch in Apps, die Screenshots per
 * FLAG_SECURE sperren — die Sperre blockiert die Bildaufnahme, nicht die
 * Text-Knoten. Die App ist allgemein gehalten: Jede App / jedes Fenster
 * kann gelesen werden, es gibt keine Bindung an eine bestimmte Ziel-App.
 */
public final class ScreenReader {

    // SharedPreferences (von Activity und Service gemeinsam genutzt)
    public static final String PREFS_NAME = "uireader";
    /** Festes Ziel-Paket (nur relevant, wenn PREF_USE_FIXED_TARGET aktiv). */
    public static final String PREF_TARGET_PACKAGE = "target_package";
    /** true = festes Ziel-Paket verwenden; false = Auto-Modus (Standard). */
    public static final String PREF_USE_FIXED_TARGET = "use_fixed_target";
    /** Letztes Leseergebnis; die Activity zeigt es beim Öffnen im Textfeld. */
    public static final String PREF_LAST_RESULT = "last_result";
    public static final String PREF_LAST_RESULT_TS = "last_result_ts";
    /** Gewählter Lese-Modus: MODE_SHIZUKU oder MODE_A11Y. */
    public static final String PREF_READ_MODE = "read_mode";
    /** Lese-Modus Shizuku: uiautomator dump per Shizuku-Shell (wie bisher). */
    public static final String MODE_SHIZUKU = "shizuku";
    /** Lese-Modus Bedienungshilfe: eigener AccessibilityService (A11yReaderService). */
    public static final String MODE_A11Y = "a11y";

    /**
     * Dump-Ablageorte (Basis-Verzeichnisse). Der eigentliche Dateiname
     * wird pro Lesevorgang eindeutig gemacht (siehe
     * {@link #dumpPathsForThisRead()}): Bis v1.14 lag der Dump immer
     * unter demselben festen Namen — schlug ein Dump fehl, ohne die
     * Datei neu zu schreiben, las der folgende cat-Zugriff still den
     * ALTEN Dump eines früheren Fensters aus (Fenster-Verwechslung,
     * Gerätefehler 18.12.2026: Vivaldi-Baum statt Installer-Baum).
     */
    private static final String[] DUMP_DIRS = {
            // Zuerst der Shell-Ordner: Auf /sdcard könnten andere Apps mit
            // Speicherzugriff den gelesenen Text kurzzeitig mitlesen.
            "/data/local/tmp",
            "/sdcard"
    };

    private static final int READ_RETRIES = 2;
    private static final long READ_RETRY_WAIT_MS = 900;

    /** Höchstdauer eines Shell-Befehls (uiautomator dump kann hängen). */
    private static final long SHELL_TIMEOUT_MS = 15_000;

    /** Eindeutige Dump-Pfade für genau diesen Lesevorgang. */
    private static String[] dumpPathsForThisRead() {
        String token = android.os.Process.myPid() + "_"
                + Long.toHexString(System.nanoTime());
        String[] paths = new String[DUMP_DIRS.length];
        for (int i = 0; i < DUMP_DIRS.length; i++) {
            paths[i] = DUMP_DIRS[i] + "/window_dump_" + token + ".xml";
        }
        return paths;
    }

    private ScreenReader() {
    }

    // ------------------------------------------------------------------
    // Lese-Modus (Shizuku / Bedienungshilfe) — Dispatch
    // ------------------------------------------------------------------

    /** Aktuell gewählter Lese-Modus; Standard ist Shizuku (wie bis v1.2). */
    public static String getReadMode(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(PREF_READ_MODE, MODE_SHIZUKU);
    }

    /** Ist der Bedienungshilfe-Modus gewählt? */
    public static boolean isA11yMode(Context context) {
        return MODE_A11Y.equals(getReadMode(context));
    }

    /** Ist mindestens einer der beiden Lese-Wege einsatzbereit? */
    public static boolean isEngineReady(Context context) {
        return A11yReaderService.isActive() || isShizukuReady();
    }

    /**
     * Welcher Weg liest tatsächlich? Der gewählte, wenn er bereit ist;
     * sonst der andere, falls der bereit ist. So verlangt CST nie die
     * Bedienungshilfe, während Shizuku/Porter läuft, und umgekehrt.
     * Ist keiner bereit, bleibt es beim gewählten (für die Meldung).
     */
    public static boolean effectiveA11yMode(Context context) {
        boolean chosen = isA11yMode(context);
        if (A11yReaderService.isActive()) {
            return chosen || !isShizukuReady();
        }
        return chosen && !isShizukuReady();
    }

    /**
     * Paket des aktuell fokussierten/aktiven Fensters im gewählten Modus,
     * oder null. Im Shizuku-Modus per dumpsys, im Bedienungshilfe-Modus
     * über die Wurzel des aktiven Fensters.
     */
    public static String getForegroundPackage(Context context) {
        return effectiveA11yMode(context)
                ? A11yReaderService.getActivePackage()
                : getFocusedPackage();
    }

    /**
     * Liegt dieses Paket (auf irgendeinem Bildschirm) vorn? Für die
     * Prüfungen, ob seit dem Lesen das Fenster gewechselt hat.
     */
    public static boolean isForeground(Context context, String pkg) {
        if (A11yReaderService.isActive()
                && pkg.equals(A11yReaderService.getActivePackage())) {
            return true;
        }
        return !effectiveA11yMode(context) && focusedPackages().contains(pkg);
    }

    /** Hat der Nutzer ein festes Ziel-Paket eingetragen und eingeschaltet? */
    private static boolean hasFixedTarget(Context context) {
        android.content.SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(PREF_USE_FIXED_TARGET, false)
                && !prefs.getString(PREF_TARGET_PACKAGE, "").isEmpty();
    }

    /** Ziel für den zweiten Versuch über die Bedienungshilfe, oder null. */
    private static String fallbackTarget(Context context, String target) {
        if (!A11yReaderService.isActive()) {
            return null;
        }
        String fallback = hasFixedTarget(context)
                ? target : A11yReaderService.getActivePackage();
        DiagLog.log(context, "Shizuku-Lesen gescheitert, zweiter Versuch per "
                + "Bedienungshilfe: Ziel=" + target + " aktiv=" + fallback);
        // Kurz nach einem Tipp auf das Symbol gilt CST selbst als aktiv.
        return context.getPackageName().equals(fallback) ? target : fallback;
    }

    /**
     * Liest den Fenster-Text. Scheitert Shizuku/Porter und ist die
     * Bedienungshilfe an, versucht sie es als Zweite (seit v2.0.2).
     */
    public static ReadResult readText(Context context, String target) {
        ReadResult result = readTextOnce(context, target);
        // Eingebettete Webseiten (viele Bank-Apps) geben ihren Text oft
        // erst heraus, nachdem einmal gelesen wurde: kurz warten, erneut.
        for (int i = 0; i < READ_RETRIES && result.text == null; i++) {
            try {
                Thread.sleep(READ_RETRY_WAIT_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return result;
            }
            result = readTextOnce(context, target);
        }
        return result;
    }

    private static ReadResult readTextOnce(Context context, String target) {
        if (effectiveA11yMode(context)) {
            return A11yReaderService.readWindowText(context, target);
        }
        ReadResult result = dumpAndExtractText(context, target);
        if (result.text == null) {
            String fallback = fallbackTarget(context, target);
            if (fallback != null) {
                ReadResult second = A11yReaderService.readWindowText(context, fallback);
                if (second.text != null) {
                    return second;
                }
            }
        }
        return result;
    }

    /**
     * Scrollt das Vordergrund-Fenster einen Schritt (seit v1.14, für
     * den Scroll-Stich). Bedienungshilfe: Scroll-Aktion auf dem
     * grössten scrollbaren Knoten. Shizuku: „input swipe" per Shell —
     * vorwärts (weiterlesen) wischt von unten nach oben. Achtung: Die
     * Shell-Wischgeste geht an das oberste Fenster; ein berührungs-
     * schluckendes Overlay muss währenddessen entfernt sein (der
     * BubbleService nimmt seines für den Stich herunter). true bei
     * angenommener Geste/Aktion.
     */
    public static boolean scrollWindow(Context context, boolean forward) {
        if (effectiveA11yMode(context)) {
            return A11yReaderService.scrollActiveWindow(forward);
        }
        try {
            android.util.DisplayMetrics dm =
                    context.getResources().getDisplayMetrics();
            int centerX = dm.widthPixels / 2;
            int yFrom = Math.round(dm.heightPixels * (forward ? 0.72f : 0.28f));
            int yTo = Math.round(dm.heightPixels * (forward ? 0.28f : 0.72f));
            ShellResult result = runShell("input swipe " + centerX + " " + yFrom
                    + " " + centerX + " " + yTo + " 250");
            return result.exitCode == 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Den Inhalt im Rahmen langsam nach oben ziehen (seit v2.0.3). Nur
     * gut die Hälfte der Rahmenhöhe und ohne Schwung, damit zwei Seiten
     * sich immer überlappen und keine Zeile übersprungen wird.
     */
    public static boolean dragFrame(Context context, Rect frame) {
        int x = frame.centerX();
        int from = frame.bottom - frame.height() / 8;
        int to = from - Math.round(frame.height() * 0.55f);
        if (effectiveA11yMode(context)) {
            return A11yReaderService.dragSlowly(x, from, to);
        }
        try {
            StringBuilder command = new StringBuilder(
                    "input motionevent DOWN " + x + " " + from);
            for (int i = 1; i <= 5; i++) {
                command.append(" && input motionevent MOVE ").append(x).append(' ')
                        .append(from + (to - from) * i / 5);
            }
            // Vor dem Loslassen kurz ruhen: kein Nachlaufen.
            command.append(" && sleep 0.2 && input motionevent UP ")
                    .append(x).append(' ').append(to);
            if (runShell(command.toString()).exitCode == 0) {
                return true;
            }
            return runShell("input swipe " + x + " " + from + " " + x + " " + to
                    + " 1500").exitCode == 0;
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * Elemente in Leserichtung sortieren (für die Bereichs-Auswahl,
     * seit v1.14): Zeilen-Cluster über die vertikale Mitte der
     * Grenzen — Elemente, deren Mitten nahe beieinander liegen,
     * bilden eine Zeile und werden links→rechts sortiert; die Zeilen
     * folgen oben→unten. Nur Elemente mit Grenzen kommen vor.
     */
    public static List<TextElement> sortReadingOrder(List<TextElement> input) {
        return TextLogic.sortReadingOrder(input, ScreenReader::boxOf);
    }

    /** Grenzen eines Elements als {links, oben, rechts, unten} oder null. */
    static int[] boxOf(TextElement element) {
        Rect r = element.bounds;
        return r == null ? null : new int[]{r.left, r.top, r.right, r.bottom};
    }

    // ------------------------------------------------------------------
    // Element-Lesen (Texte + Bildschirm-Grenzen) für die Stück-Auswahl
    // ------------------------------------------------------------------

    /**
     * Ein einzelnes Textelement des Fensters samt seiner Grenzen in
     * Bildschirm-Koordinaten. Die Grenzen stammen im Shizuku-Modus aus
     * dem bounds-Attribut des uiautomator-Dumps, im Bedienungshilfe-
     * Modus aus {@code getBoundsInScreen()}. Fehlen sie ausnahmsweise
     * (leere Geometrie), ist {@link #bounds} null — die Stück-Auswahl
     * fällt dann auf eine Auswahlliste zurück.
     */
    public static class TextElement {
        public final String text;
        /** Grenzen in Bildschirm-Koordinaten; null, wenn keine vorliegen. */
        public final Rect bounds;

        public TextElement(String text, Rect bounds) {
            this.text = text;
            this.bounds = bounds;
        }

        /** Hat das Element eine brauchbare Bildschirm-Fläche? */
        public boolean hasBounds() {
            return bounds != null && bounds.width() > 0 && bounds.height() > 0;
        }
    }

    /** Ergebnis des Element-Lesens: Elementliste bei Erfolg, Fehlertext sonst. */
    public static class ElementsResult {
        /** Gelesene Elemente in Dokumentreihenfolge; null bei Fehler. */
        public final List<TextElement> elements;
        /** Fehlertext; null bei Erfolg. */
        public final String error;
        /**
         * Grenzen des Wurzelknotens des gelesenen Fensters (Bildschirm-
         * Koordinaten), null wenn keine vorliegen. Dient der Diagnose
         * des Koordinatenraums: Zusammen mit der Anzeigegrösse und dem
         * gemessenen Overlay-Ursprung zeigt der Wert im Diagnose-
         * Protokoll, ob die Knotengrenzen den ganzen Bildschirm
         * abdecken oder in einem versetzten/skalierten Raum liegen.
         */
        public final Rect rootBounds;
        /**
         * Paket, aus dessen Fenster die Elemente tatsächlich gelesen
         * wurden (seit v1.14.1). Die Auswahl vergleicht damit beim
         * Kopieren, ob das Vordergrund-Fenster noch dasselbe ist —
         * Schutz gegen das Kopieren eines Hintergrund-Fensters.
         */
        public final String sourcePackage;

        private ElementsResult(List<TextElement> elements, String error,
                               Rect rootBounds, String sourcePackage) {
            this.elements = elements;
            this.error = error;
            this.rootBounds = rootBounds;
            this.sourcePackage = sourcePackage;
        }

        static ElementsResult success(List<TextElement> elements, Rect rootBounds,
                                      String sourcePackage) {
            return new ElementsResult(elements, null, rootBounds, sourcePackage);
        }

        static ElementsResult failure(String error) {
            return new ElementsResult(null, error, null, null);
        }
    }

    /**
     * Liest die Textelemente des Fensters (mit Grenzen) im gewählten
     * Modus. Filterlogik wie beim Text-Lesen: Ziel-Paket bevorzugt,
     * sonst alle Elemente des Fensters.
     */
    public static ElementsResult readElements(Context context, String target) {
        ElementsResult result = readElementsOnce(context, target);
        // Eingebettete Webseiten (viele Bank-Apps) geben ihren Text oft
        // erst heraus, nachdem einmal gelesen wurde: kurz warten, erneut.
        for (int i = 0; i < READ_RETRIES && result.elements == null; i++) {
            try {
                Thread.sleep(READ_RETRY_WAIT_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return result;
            }
            result = readElementsOnce(context, target);
        }
        return result;
    }

    private static ElementsResult readElementsOnce(Context context, String target) {
        if (effectiveA11yMode(context)) {
            return A11yReaderService.readWindowElements(context, target);
        }
        ElementsResult result = dumpAndExtractElements(context, target);
        if (result.elements == null) {
            String fallback = fallbackTarget(context, target);
            if (fallback != null) {
                ElementsResult second =
                        A11yReaderService.readWindowElements(context, fallback);
                if (second.elements != null) {
                    return second;
                }
            }
        }
        return result;
    }

    // ------------------------------------------------------------------
    // Einfügen (seit v2.0, Chat-Übersetzer)
    // ------------------------------------------------------------------

    /**
     * Text in das Eingabefeld des Ziel-Fensters setzen. Bereits
     * Geschriebenes bleibt stehen. Passwortfelder werden nie befüllt,
     * abgeschickt wird nichts. Im Shizuku-Modus muss der Text schon in
     * der Zwischenablage liegen.
     */
    public static boolean insertText(Context context, String target, String text)
            throws Exception {
        if (effectiveA11yMode(context)) {
            return A11yReaderService.insertText(target, text);
        }
        for (String path : dumpPathsForThisRead()) {
            String xml = fetchDump(context, path, new String[1]);
            if (xml == null) {
                continue;
            }
            Rect field = findInputField(xml, target);
            if (field == null) {
                return A11yReaderService.isActive()
                        && A11yReaderService.insertText(target, text);
            }
            if (runShell("input tap " + field.centerX() + " " + field.centerY())
                    .exitCode != 0) {
                return false;
            }
            Thread.sleep(500);
            // 279 = KEYCODE_PASTE
            return runShell("input keyevent 279").exitCode == 0;
        }
        return false;
    }

    /** Unterstes Eingabefeld des Pakets (in Chats das Nachrichtenfeld). */
    private static Rect findInputField(String xml, String target) throws Exception {
        XmlPullParser parser = Xml.newPullParser();
        parser.setInput(new StringReader(xml));
        Rect best = null;
        for (int event = parser.getEventType(); event != XmlPullParser.END_DOCUMENT;
                event = parser.next()) {
            if (event != XmlPullParser.START_TAG
                    || !target.equals(parser.getAttributeValue(null, "package"))
                    || "true".equals(parser.getAttributeValue(null, "password"))) {
                continue;
            }
            String type = parser.getAttributeValue(null, "class");
            Rect bounds = parseBounds(parser.getAttributeValue(null, "bounds"));
            if (type != null && type.endsWith("EditText") && bounds != null
                    && bounds.width() > 0 && bounds.height() > 0
                    && (best == null || bounds.bottom > best.bottom)) {
                best = bounds;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------
    // Shizuku
    // ------------------------------------------------------------------

    /** Shizuku läuft und UIReader ist dort autorisiert. */
    public static boolean isShizukuReady() {
        try {
            return Shizuku.pingBinder()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Fokus-Ermittlung
    // ------------------------------------------------------------------

    /**
     * Paket des aktuell fokussierten Fensters, oder null, wenn gerade
     * keines ermittelt werden kann (z. B. Sperrbildschirm).
     * Quelle 1: dumpsys window windows (mCurrentFocus / mFocusedApp).
     * Quelle 2 (Fallback): dumpsys activity activities (ResumedActivity).
     */
    public static String getFocusedPackage() {
        List<String> all = focusedPackages();
        return all.isEmpty() ? null : all.get(0);
    }

    /** Vordergrund-Pakete aller Bildschirme, das wahrscheinlichste zuerst. */
    private static List<String> focusedPackages() {
        try {
            ShellResult win = runShell("dumpsys window windows");
            List<String> found = TextLogic.focusPackages(
                    win.stdout, "mCurrentFocus", "mFocusedApp");
            if (!found.isEmpty()) {
                return found;
            }
        } catch (Throwable ignored) {
        }
        try {
            ShellResult act = runShell("dumpsys activity activities");
            return TextLogic.focusPackages(
                    act.stdout, "ResumedActivity", "mResumedActivity");
        } catch (Throwable ignored) {
            return new ArrayList<>();
        }
    }

    /**
     * Das Ziel steht nicht im gelesenen Baum. Auf Geräten mit zwei
     * Bildschirmen kann das andere Vordergrund-Fenster gemeint sein:
     * Dann dessen Paket liefern. Nur Pakete, die das System selbst als
     * vorn liegend nennt, kommen infrage — nie irgendein Hintergrund.
     */
    private static String otherForeground(Context context, String xml, String target)
            throws Exception {
        List<String> candidates = focusedPackages();
        String found = null;
        if (!hasFixedTarget(context)) {
            for (String candidate : candidates) {
                if (!candidate.equals(target)
                        && !extractTexts(xml, candidate).isEmpty()) {
                    found = candidate;
                    break;
                }
            }
        }
        DiagLog.log(context, "Ziel nicht im Baum: Ziel=" + target
                + " fest=" + hasFixedTarget(context) + " vorn=" + candidates
                + " oberstes=" + extractElements(xml, null).firstPackage
                + " Zielknoten=" + xml.contains("package=\"" + target + "\"")
                + " genommen=" + found);
        return found;
    }

    // ------------------------------------------------------------------
    // Lesen
    // ------------------------------------------------------------------

    public static class ReadResult {
        /** Gelesener Text; null bei Fehler. */
        public final String text;
        /** Erfolgsvermerk (z. B. „Gelesen aus <paket>"); null bei Fehler. */
        public final String note;
        /** Fehlertext; null bei Erfolg. */
        public final String error;
        /** Anzahl der Zeilen im Text (0 bei Fehler). */
        public final int lineCount;

        private ReadResult(String text, String note, String error) {
            this.text = text;
            this.note = note;
            this.error = error;
            this.lineCount = text == null || text.isEmpty()
                    ? 0 : text.split("\n").length;
        }

        static ReadResult success(String text, String note) {
            return new ReadResult(text, note, null);
        }

        static ReadResult failure(String error) {
            return new ReadResult(null, null, error);
        }
    }

    /**
     * Führt den uiautomator-Dump aus (Dateiname pro Vorgang eindeutig,
     * vorher gelöscht — ein fehlgeschlagener Dump kann so nie eine
     * alte Datei eines anderen Fensters unterschieben) und
     * extrahiert die Text-Knoten des angegebenen Pakets.
     *
     * Seit v1.14.1 gilt: Ist ein Ziel-Paket gesetzt und findet sich
     * kein einziger Knoten davon im Dump, ist das ein FEHLER — bis
     * v1.14 wurden dann still alle Knoten des Dumps übernommen, was
     * auf einem Testgerät den Baum eines Hintergrund-Fensters
     * (Vivaldi) lieferte, während vorn eine andere App (Installer)
     * zu sehen war. Lieber laut scheitern als fremden Text kopieren.
     * Nur ohne Ziel-Paket werden alle Knoten übernommen.
     */
    public static ReadResult dumpAndExtractText(Context context, String target) {
        String[] lastError = new String[1];
        for (String path : dumpPathsForThisRead()) {
            try {
                String xml = fetchDump(context, path, lastError);
                if (xml == null) {
                    continue;
                }
                List<String> targetTexts = extractTexts(xml, target);
                if (!targetTexts.isEmpty()) {
                    return ReadResult.success(String.join("\n", targetTexts),
                            context.getString(R.string.note_read_from, target));
                }
                if (target != null) {
                    String other = otherForeground(context, xml, target);
                    if (other != null) {
                        return ReadResult.success(
                                String.join("\n", extractTexts(xml, other)),
                                context.getString(R.string.note_read_from, other));
                    }
                    return ReadResult.failure(
                            context.getString(R.string.error_target_not_in_dump));
                }
                List<String> allTexts = extractTexts(xml, null);
                if (allTexts.isEmpty()) {
                    return ReadResult.failure(
                            context.getString(R.string.error_no_text_in_tree));
                }
                return ReadResult.success(String.join("\n", allTexts),
                        context.getString(R.string.note_target_not_in_dump));
            } catch (Throwable t) {
                lastError[0] = context.getString(R.string.error_read_failed, t.getMessage());
            }
        }
        return ReadResult.failure(context.getString(R.string.error_tree_unreadable,
                lastError[0] != null ? lastError[0] : ""));
    }

    /**
     * Alle text-Attribute in Dokumentreihenfolge; Folge-Duplikate werden
     * zusammengefasst. Ist packageFilter gesetzt, werden nur Knoten dieses
     * Pakets übernommen.
     */
    private static List<String> extractTexts(String xml, String packageFilter) throws Exception {
        List<String> texts = new ArrayList<>();
        XmlPullParser parser = Xml.newPullParser();
        parser.setInput(new StringReader(xml));
        int event = parser.getEventType();
        String last = null;
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                if (packageFilter == null
                        || packageFilter.equals(parser.getAttributeValue(null, "package"))) {
                    String value = nodeText(parser);
                    if (value != null) {
                        value = value.trim();
                        if (!value.isEmpty() && !value.equals(last)) {
                            texts.add(value);
                            last = value;
                        }
                    }
                }
            }
            event = parser.next();
        }
        return texts;
    }

    /**
     * Wie {@link #dumpAndExtractText}, liefert aber die Textelemente
     * samt ihrer Bildschirm-Grenzen aus dem bounds-Attribut des Dumps
     * (für die Stück-/Rahmen-Auswahl der schwebenden Schaltfläche).
     * Gleiche Fenster-Disziplin wie dort (seit v1.14.1): eindeutiger
     * Dump-Dateiname pro Vorgang, und bei gesetztem Ziel-Paket ist
     * ein Dump ohne Knoten dieses Pakets ein Fehler statt des stillen
     * Rückfalls auf alle Knoten (der lieferte auf dem Gerät den Baum
     * eines Hintergrund-Fensters). Zusätzlich wird ein Konflikt
     * zwischen Ziel-Paket und dem obersten Fenster des Dumps ins
     * Diagnose-Protokoll geschrieben (Mehrfenster-Dump-Verdacht).
     */
    public static ElementsResult dumpAndExtractElements(Context context, String target) {
        String[] lastError = new String[1];
        for (String path : dumpPathsForThisRead()) {
            try {
                String xml = fetchDump(context, path, lastError);
                if (xml == null) {
                    continue;
                }
                ElementExtraction targetExtraction = extractElements(xml, target);
                if (!targetExtraction.elements.isEmpty()) {
                    if (target != null && targetExtraction.firstPackage != null
                            && !target.equals(targetExtraction.firstPackage)) {
                        DiagLog.log(context, "Dump-Fensterkonflikt: Ziel=" + target
                                + " oberstesFenster=" + targetExtraction.firstPackage
                                + " (Mehrfenster-Dump?)");
                    }
                    return ElementsResult.success(
                            targetExtraction.elements, targetExtraction.rootBounds,
                            target);
                }
                if (target != null) {
                    String other = otherForeground(context, xml, target);
                    if (other != null) {
                        ElementExtraction extraction = extractElements(xml, other);
                        return ElementsResult.success(extraction.elements,
                                extraction.rootBounds, other);
                    }
                    return ElementsResult.failure(
                            context.getString(R.string.error_target_not_in_dump));
                }
                ElementExtraction allExtraction = extractElements(xml, null);
                if (allExtraction.elements.isEmpty()) {
                    return ElementsResult.failure(
                            context.getString(R.string.error_no_text_in_tree));
                }
                return ElementsResult.success(
                        allExtraction.elements, allExtraction.rootBounds,
                        allExtraction.firstPackage);
            } catch (Throwable t) {
                lastError[0] = context.getString(R.string.error_read_failed, t.getMessage());
            }
        }
        return ElementsResult.failure(context.getString(R.string.error_tree_unreadable,
                lastError[0] != null ? lastError[0] : ""));
    }

    /**
     * Die EINE Stelle für Dump schreiben → lesen → löschen. Die Datei
     * wird in jedem Fall wieder gelöscht. Liefert das XML oder null
     * (Fehlertext dann in errorOut[0]).
     */
    private static String fetchDump(Context context, String path, String[] errorOut)
            throws Exception {
        try {
            // Zieldatei vorher entfernen; ein „ERROR" in der Ausgabe
            // gilt als Fehlschlag, auch bei Exit-Code 0.
            runShell("rm -f " + path);
            ShellResult dump = runShell("uiautomator dump " + path);
            if (dump.exitCode != 0 || dump.combined.contains("ERROR")) {
                errorOut[0] = context.getString(R.string.error_dump_failed,
                        path, dump.exitCode, dump.combined.trim());
                return null;
            }
            ShellResult cat = runShell("cat " + path);
            if (cat.exitCode != 0 || !cat.stdout.contains("<hierarchy")) {
                errorOut[0] = context.getString(R.string.error_dump_unreadable,
                        path, cat.combined.trim());
                return null;
            }
            return cat.stdout;
        } finally {
            try {
                runShell("rm -f " + path);
            } catch (Throwable ignored) {
            }
        }
    }

    /** Text des Knotens; ersatzweise die Inhaltsbeschreibung — wie im
     *  Bedienungshilfe-Modus (fehlte im Shizuku-Modus bis v1.14). */
    private static String nodeText(XmlPullParser parser) {
        String text = parser.getAttributeValue(null, "text");
        return text != null && !text.trim().isEmpty()
                ? text : parser.getAttributeValue(null, "content-desc");
    }

    /** bounds-Attribut des Dumps, Format „[links,oben][rechts,unten]". */
    private static final Pattern BOUNDS_PATTERN =
            Pattern.compile("\\[(-?\\d+),(-?\\d+)\\]\\[(-?\\d+),(-?\\d+)\\]");

    private static Rect parseBounds(String attribute) {
        if (attribute == null) {
            return null;
        }
        Matcher matcher = BOUNDS_PATTERN.matcher(attribute);
        if (!matcher.matches()) {
            return null;
        }
        try {
            return new Rect(
                    Integer.parseInt(matcher.group(1)),
                    Integer.parseInt(matcher.group(2)),
                    Integer.parseInt(matcher.group(3)),
                    Integer.parseInt(matcher.group(4)));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Ergebnis der Dump-Auswertung: Elemente plus Wurzelgrenzen. */
    private static class ElementExtraction {
        final List<TextElement> elements = new ArrayList<>();
        /** Grenzen des ersten (Wurzel-)Knotens des Dumps; null, wenn keine. */
        Rect rootBounds;
        /**
         * Paket des ersten Knotens des Dumps mit Paket-Angabe (seit
         * v1.14.1): Bei einem Dump mit mehreren Fenstern ist das das
         * oberste Fenster — Diagnose-Referenz gegen das Ziel-Paket.
         */
        String firstPackage;
    }

    /**
     * Alle Text-Knoten in Dokumentreihenfolge, jeweils mit ihren
     * Grenzen. Folge-Duplikate mit identischem Text UND identischen
     * Grenzen werden zusammengefasst (derselbe Text an anderer Stelle
     * bleibt ein eigenes, antippbares Element). Ist packageFilter
     * gesetzt, werden nur Knoten dieses Pakets übernommen. Die Grenzen
     * des ersten Knotens (Wurzel der Hierarchie) werden unabhängig vom
     * Filter als Diagnose-Referenz mitgeführt.
     */
    private static ElementExtraction extractElements(String xml, String packageFilter)
            throws Exception {
        ElementExtraction result = new ElementExtraction();
        XmlPullParser parser = Xml.newPullParser();
        parser.setInput(new StringReader(xml));
        int event = parser.getEventType();
        String lastText = null;
        Rect lastBounds = null;
        boolean rootSeen = false;
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && "node".equals(parser.getName())) {
                if (!rootSeen) {
                    rootSeen = true;
                    result.rootBounds = parseBounds(
                            parser.getAttributeValue(null, "bounds"));
                }
                if (result.firstPackage == null) {
                    String pkg = parser.getAttributeValue(null, "package");
                    if (pkg != null && !pkg.isEmpty()) {
                        result.firstPackage = pkg;
                    }
                }
                if (packageFilter == null
                        || packageFilter.equals(parser.getAttributeValue(null, "package"))) {
                    String value = nodeText(parser);
                    if (value != null) {
                        value = value.trim();
                        if (!value.isEmpty()) {
                            Rect bounds = parseBounds(
                                    parser.getAttributeValue(null, "bounds"));
                            boolean duplicate = value.equals(lastText)
                                    && (bounds == null ? lastBounds == null
                                                       : bounds.equals(lastBounds));
                            if (!duplicate) {
                                result.elements.add(new TextElement(value, bounds));
                                lastText = value;
                                lastBounds = bounds;
                            }
                        }
                    }
                }
            }
            event = parser.next();
        }
        return result;
    }

    // ------------------------------------------------------------------
    // Shell über Shizuku
    // ------------------------------------------------------------------

    /**
     * Ergebnis eines Shell-Befehls über Shizuku. Seit v1.11 öffentlich
     * und mit getrenntem stderr-Feld, damit der Overlay-Grant-Ablauf in
     * der MainActivity Exit-Code und Fehlerausgabe auswerten und ins
     * Diagnose-Protokoll schreiben kann (bis v1.10 wurde das Ergebnis
     * des AppOp-Befehls gar nicht geprüft).
     */
    public static class ShellResult {
        public final int exitCode;
        public final String stdout;
        public final String stderr;
        public final String combined;

        ShellResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
            this.combined = stdout + "\n" + stderr;
        }
    }

    /** Führt einen Shell-Befehl über den Shizuku-Prozess aus (läuft als shell/root). */
    public static ShellResult runShell(String command) throws Exception {
        Process process = newShizukuProcess(new String[]{"sh", "-c", command});
        StringBuilder out = new StringBuilder();
        StringBuilder err = new StringBuilder();
        Thread tOut = new Thread(() -> readInto(process, out, true));
        Thread tErr = new Thread(() -> readInto(process, err, false));
        tOut.start();
        tErr.start();
        // Seit v1.15 mit Zeitlimit: Ein hängender Befehl (bekannt bei
        // uiautomator dump während Animationen) blockierte vorher den
        // Lese-Thread unbegrenzt — CST wirkte eingefroren.
        // Wichtig: ShizukuRemoteProcess überschreibt waitFor(long, TimeUnit)
        // NICHT — die Java-Standardfassung fragt exitValue() ab, was über
        // Binder eine falsche Ausnahme liefert. Shizuku hat dafür die
        // eigene Methode waitForTimeout.
        boolean finished = process instanceof ShizukuRemoteProcess
                ? ((ShizukuRemoteProcess) process).waitForTimeout(SHELL_TIMEOUT_MS,
                        java.util.concurrent.TimeUnit.MILLISECONDS)
                : process.waitFor(SHELL_TIMEOUT_MS,
                        java.util.concurrent.TimeUnit.MILLISECONDS);
        if (!finished) {
            try {
                process.destroy();
            } catch (Throwable ignored) {
            }
            tOut.join(1000);
            tErr.join(1000);
            String partialErr;
            synchronized (err) {
                partialErr = err.toString();
            }
            return new ShellResult(-1, "", "TIMEOUT nach " + SHELL_TIMEOUT_MS
                    + " ms: " + partialErr);
        }
        tOut.join(5000);
        tErr.join(5000);
        String stdout;
        String stderr;
        synchronized (out) {
            stdout = out.toString();
        }
        synchronized (err) {
            stderr = err.toString();
        }
        return new ShellResult(process.waitFor(), stdout, stderr);
    }

    /**
     * Shizuku.newProcess ist in API 13 nicht mehr öffentlich (nur noch intern),
     * existiert aber weiterhin und liefert einen ShizukuRemoteProcess.
     * Der offizielle schwere Weg wäre ein eigener UserService per AIDL;
     * für dieses kleine Werkzeug genügt der reflektive Aufruf.
     */
    private static Process newShizukuProcess(String[] cmd) throws Exception {
        java.lang.reflect.Method method = Shizuku.class.getDeclaredMethod(
                "newProcess", String[].class, String[].class, String.class);
        method.setAccessible(true);
        return (Process) method.invoke(null, cmd, null, null);
    }

    /** Wie runShell, aber mit roher Ausgabe (Bildschirm-Aufnahme); null bei Fehler. */
    static byte[] runShellBytes(String command) {
        Process process = null;
        try {
            process = newShizukuProcess(new String[]{"sh", "-c", command});
            java.io.InputStream in = process.getInputStream();
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[65536];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } catch (Throwable t) {
            return null;
        } finally {
            if (process != null) {
                try {
                    process.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void readInto(Process process, StringBuilder target, boolean stdout) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                stdout ? process.getInputStream() : process.getErrorStream(),
                StandardCharsets.UTF_8))) {
            char[] buf = new char[4096];
            int n;
            while ((n = reader.read(buf)) != -1) {
                synchronized (target) {
                    target.append(buf, 0, n);
                }
            }
        } catch (Exception ignored) {
        }
    }
}
