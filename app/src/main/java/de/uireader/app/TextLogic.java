package de.uireader.app;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reine Logik ohne Android-Abhängigkeit (seit v1.15). Alles, was hier
 * steht, wird von den Unit-Tests unter app/src/test geprüft — bei
 * jedem Bau automatisch. Diese Klasse darf deshalb KEINE android.*-
 * Klassen importieren (sonst laufen die Tests nicht mehr ohne Gerät).
 *
 * Neue Rechen-/Sortier-/Vergleichslogik gehört hierher, nicht in
 * BubbleService oder MainActivity.
 */
public final class TextLogic {

    private TextLogic() {
    }

    // ------------------------------------------------------------------
    // Leserichtung
    // ------------------------------------------------------------------

    /** Liest die Bildschirm-Grenzen eines Elements (links, oben, rechts, unten). */
    public interface BoxReader<T> {
        /** null, wenn das Element keine brauchbaren Grenzen hat. */
        int[] box(T item);
    }

    /**
     * Elemente in Leserichtung sortieren: zeilenweise von oben nach
     * unten, innerhalb einer Zeile von links nach rechts. Elemente,
     * deren vertikale Mitten nahe beieinander liegen (Toleranz: halbe
     * Höhe des ersten Elements der Zeile, mindestens 8 px), bilden eine
     * Zeile. Elemente ohne Grenzen fallen heraus.
     */
    public static <T> List<T> sortReadingOrder(List<T> input, BoxReader<T> reader) {
        List<T> withBox = new ArrayList<>();
        for (T item : input) {
            if (hasArea(reader.box(item))) {
                withBox.add(item);
            }
        }
        withBox.sort((a, b) -> Integer.compare(centerY(reader.box(a)), centerY(reader.box(b))));
        List<T> result = new ArrayList<>();
        List<T> row = new ArrayList<>();
        int rowCenter = 0;
        int rowTolerance = 0;
        for (T item : withBox) {
            int[] box = reader.box(item);
            int cy = centerY(box);
            if (!row.isEmpty() && Math.abs(cy - rowCenter) <= rowTolerance) {
                row.add(item);
                continue;
            }
            appendRow(result, row, reader);
            row.clear();
            row.add(item);
            rowCenter = cy;
            rowTolerance = Math.max(8, (box[3] - box[1]) / 2);
        }
        appendRow(result, row, reader);
        return result;
    }

    private static <T> void appendRow(List<T> result, List<T> row, BoxReader<T> reader) {
        row.sort((a, b) -> Integer.compare(reader.box(a)[0], reader.box(b)[0]));
        result.addAll(row);
    }

    static boolean hasArea(int[] box) {
        return box != null && box[2] > box[0] && box[3] > box[1];
    }

    private static int centerY(int[] box) {
        return (box[1] + box[3]) >> 1;
    }

    /** Überschneiden sich zwei Rechtecke (wie android.graphics.Rect.intersects)? */
    public static boolean intersects(int[] a, int[] b) {
        return a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3];
    }

    // ------------------------------------------------------------------
    // Scroll-Stich
    // ------------------------------------------------------------------

    /**
     * Seiten-Texte überlappungsbereinigt anhängen: Die grösste
     * Übereinstimmung zwischen dem Ende der Sammlung und dem Anfang der
     * Seite wird nur einmal geführt. Höchstens {@code maxTotal} Einträge
     * insgesamt. Liefert die Zahl der neu übernommenen Texte.
     */
    public static int mergeAppend(List<String> collected, List<String> page, int maxTotal) {
        int maxOverlap = Math.min(collected.size(), page.size());
        int overlap = 0;
        for (int k = maxOverlap; k > 0; k--) {
            boolean matches = true;
            for (int i = 0; i < k; i++) {
                if (!collected.get(collected.size() - k + i).equals(page.get(i))) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                overlap = k;
                break;
            }
        }
        int appended = 0;
        for (int i = overlap; i < page.size() && collected.size() < maxTotal; i++) {
            collected.add(page.get(i));
            appended++;
        }
        return appended;
    }

    // ------------------------------------------------------------------
    // Kopier-Verlauf
    // ------------------------------------------------------------------

    /**
     * Neuen Eintrag zuoberst einfügen, höchstens {@code max} behalten.
     * Steht derselbe Text schon zuoberst, ändert sich nichts. Leere
     * Texte werden ignoriert. Liefert true, wenn sich die Liste änderte.
     */
    public static boolean pushHistory(List<String> entries, String text, int max) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        if (!entries.isEmpty() && entries.get(0).equals(text)) {
            return false;
        }
        entries.add(0, text);
        while (entries.size() > max) {
            entries.remove(entries.size() - 1);
        }
        return true;
    }

    // ------------------------------------------------------------------
    // Rahmen mit Scrollen
    // ------------------------------------------------------------------

    /**
     * Gehört ein Element zur Rahmen-Seite? Kästen als {links, oben,
     * rechts, unten}. Oben oder unten angeschnittene Zeilen zählen nur,
     * wenn erlaubt: Beim Weiterscrollen stehen sie auf der Nachbarseite
     * ganz im Rahmen und würden sonst den Abgleich stören. Elemente,
     * die höher sind als der Rahmen, zählen immer.
     */
    public static boolean inFrame(int[] box, int[] frame,
                                  boolean cutAtTop, boolean cutAtBottom) {
        if (box == null || box[0] >= frame[2] || box[2] <= frame[0]
                || box[1] >= frame[3] || box[3] <= frame[1]) {
            return false;
        }
        if (box[3] - box[1] >= frame[3] - frame[1]) {
            return true;
        }
        return (cutAtTop || box[1] >= frame[1]) && (cutAtBottom || box[3] <= frame[3]);
    }

    // ------------------------------------------------------------------
    // Lesen vom Bild (seit v2.1)
    // ------------------------------------------------------------------

    /** Zahl der Buchstaben und Ziffern. */
    public static int letterCount(String text) {
        int count = 0;
        for (int i = 0; text != null && i < text.length(); i++) {
            if (Character.isLetterOrDigit(text.charAt(i))) {
                count++;
            }
        }
        return count;
    }

    /**
     * Ist der echte Text so dünn, dass sich ein Blick aufs Bild lohnt?
     * PDF-Anzeiger liefern oft nur „Seite 1" für eine volle Seite.
     */
    public static boolean isSparse(int letters, float areaDp2) {
        return letters == 0 || areaDp2 / letters > 2500;
    }

    /** Das Bild gewinnt nur, wenn es deutlich mehr hergibt als der echte Text. */
    public static boolean pictureWins(int textLetters, int pictureLetters) {
        return pictureLetters >= Math.max(1, 3 * textLetters);
    }

    /**
     * Um wie viele Pixel ist die Seite nach oben gewandert? Abstimmung
     * über alle gleich gelesenen Zeilen; einzelne Lesefehler stören
     * nicht. Zeilen, die oft vorkommen („5,00 EUR"), zählen wenig, weil
     * sie auch an falscher Stelle zusammenpassen. Kästen {links, oben, rechts, unten}. null = nichts
     * Gemeinsames gefunden.
     */
    public static Integer scrollShift(List<String> before, List<int[]> beforeBoxes,
                                      List<String> after, List<int[]> afterBoxes) {
        List<Integer> votes = new ArrayList<>();
        List<Double> weights = new ArrayList<>();
        for (int i = 0; i < before.size(); i++) {
            for (int j = 0; j < after.size(); j++) {
                if (before.get(i).length() >= 3 && before.get(i).equals(after.get(j))) {
                    int shift = beforeBoxes.get(i)[1] - afterBoxes.get(j)[1];
                    if (shift >= -8) {
                        votes.add(shift);
                        weights.add(1.0 / (java.util.Collections.frequency(before, before.get(i))
                                * java.util.Collections.frequency(after, before.get(i))));
                    }
                }
            }
        }
        Integer best = null;
        double bestCount = 0;
        for (int candidate : votes) {
            double count = 0;
            for (int k = 0; k < votes.size(); k++) {
                if (Math.abs(votes.get(k) - candidate) <= 8) {
                    count += weights.get(k);
                }
            }
            if (count > bestCount) {
                bestCount = count;
                best = candidate;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------
    // Vordergrund-Fenster
    // ------------------------------------------------------------------

    /** „u0 com.example.app/..." — auch Arbeitsprofile (u10 usw.). */
    private static final Pattern USER_PACKAGE =
            Pattern.compile("\\bu\\d+\\s+([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)/");

    /** Erstes Paket aus {@link #focusPackages}, oder null. */
    static String focusPackage(String dump, String... markers) {
        List<String> all = focusPackages(dump, markers);
        return all.isEmpty() ? null : all.get(0);
    }

    /**
     * ALLE Pakete aus den Zeilen mit einer der Marken, ohne
     * Wiederholung. Geräte mit zwei Bildschirmen (Falt-Handys) nennen je
     * Bildschirm ein eigenes Vordergrund-Fenster; das erste ist nicht
     * unbedingt das, auf das der Nutzer schaut.
     */
    static List<String> focusPackages(String dump, String... markers) {
        List<String> result = new ArrayList<>();
        if (dump == null) {
            return result;
        }
        for (String line : dump.split("\n")) {
            for (String marker : markers) {
                if (line.contains(marker)) {
                    Matcher matcher = USER_PACKAGE.matcher(line);
                    if (matcher.find() && !result.contains(matcher.group(1))) {
                        result.add(matcher.group(1));
                    }
                }
            }
        }
        return result;
    }
}
