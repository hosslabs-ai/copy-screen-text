package de.uireader.app;

import java.util.ArrayList;
import java.util.List;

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
    // Versionen
    // ------------------------------------------------------------------

    /** „v1.9" → „1.9" (führendes v/V und Leerzeichen entfernen). */
    public static String normalizeVersion(String version) {
        if (version == null) {
            return "";
        }
        String v = version.trim();
        if (v.startsWith("v") || v.startsWith("V")) {
            v = v.substring(1);
        }
        return v.trim();
    }

    /**
     * Numerischer Vergleich punktgetrennter Versionen („1.10" &gt; „1.9").
     * Rückgabe &gt; 0, wenn a neuer ist als b; 0 bei Gleichstand.
     */
    public static int compareVersions(String a, String b) {
        String[] partsA = normalizeVersion(a).split("\\.");
        String[] partsB = normalizeVersion(b).split("\\.");
        int length = Math.max(partsA.length, partsB.length);
        for (int i = 0; i < length; i++) {
            int numA = i < partsA.length ? leadingNumber(partsA[i]) : 0;
            int numB = i < partsB.length ? leadingNumber(partsB[i]) : 0;
            if (numA != numB) {
                return Integer.compare(numA, numB);
            }
        }
        return 0;
    }

    private static int leadingNumber(String part) {
        int end = 0;
        while (end < part.length() && Character.isDigit(part.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return 0;
        }
        try {
            return Integer.parseInt(part.substring(0, end));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
