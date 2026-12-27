package de.uireader.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/**
 * Unit-Tests für die reine Logik (seit v1.15). Laufen bei jedem Bau
 * auf GitHub automatisch mit. Regel: Wird ein Fehler in dieser Logik
 * gefunden, kommt zuerst ein Test dazu, der ihn zeigt — dann der Fix.
 */
public class TextLogicTest {

    /** Testelement: Text + Box {links, oben, rechts, unten}. */
    private static final class El {
        final String text;
        final int[] box;

        El(String text, int l, int t, int r, int b) {
            this.text = text;
            this.box = new int[]{l, t, r, b};
        }
    }

    private static List<String> texts(List<El> els) {
        List<String> out = new ArrayList<>();
        for (El e : els) {
            out.add(e.text);
        }
        return out;
    }

    private static List<String> sorted(El... els) {
        return texts(TextLogic.sortReadingOrder(Arrays.asList(els), e -> e.box));
    }

    // ---------------- Leserichtung ----------------

    @Test
    public void leserichtung_obenNachUnten() {
        assertEquals(Arrays.asList("A", "B", "C"), sorted(
                new El("C", 0, 200, 100, 240),
                new El("A", 0, 0, 100, 40),
                new El("B", 0, 100, 100, 140)));
    }

    @Test
    public void leserichtung_gleicheZeileLinksNachRechts() {
        assertEquals(Arrays.asList("links", "mitte", "rechts"), sorted(
                new El("rechts", 400, 10, 500, 50),
                new El("links", 0, 12, 100, 52),
                new El("mitte", 200, 8, 300, 48)));
    }

    @Test
    public void leserichtung_chatZeitstempelNebenNachricht() {
        // Nachricht links, Uhrzeit rechts minimal versetzt: eine Zeile.
        assertEquals(Arrays.asList("Hola", "10:42", "Que tal"), sorted(
                new El("10:42", 600, 105, 680, 135),
                new El("Hola", 20, 100, 300, 140),
                new El("Que tal", 20, 200, 300, 240)));
    }

    @Test
    public void leserichtung_elementeOhneFlaecheFallenWeg() {
        assertEquals(Arrays.asList("ok"), sorted(
                new El("leer", 10, 10, 10, 50),
                new El("ok", 0, 0, 100, 40)));
    }

    @Test
    public void ueberschneidung() {
        int[] frame = {100, 100, 300, 300};
        assertTrue(TextLogic.intersects(new int[]{0, 0, 150, 150}, frame));
        assertFalse(TextLogic.intersects(new int[]{0, 0, 100, 100}, frame)); // nur Ecke berührt
        assertFalse(TextLogic.intersects(new int[]{400, 400, 500, 500}, frame));
    }

    // ---------------- Scroll-Stich ----------------

    @Test
    public void stich_ueberlappungNurEinmal() {
        List<String> col = new ArrayList<>(Arrays.asList("1", "2", "3", "4"));
        int neu = TextLogic.mergeAppend(col, Arrays.asList("3", "4", "5", "6"), 1000);
        assertEquals(2, neu);
        assertEquals(Arrays.asList("1", "2", "3", "4", "5", "6"), col);
    }

    @Test
    public void stich_ohneUeberlappungAllesAnhaengen() {
        List<String> col = new ArrayList<>(Arrays.asList("1", "2"));
        TextLogic.mergeAppend(col, Arrays.asList("7", "8"), 1000);
        assertEquals(Arrays.asList("1", "2", "7", "8"), col);
    }

    @Test
    public void stich_ende_keineNeuenZeilen() {
        List<String> col = new ArrayList<>(Arrays.asList("1", "2", "3"));
        assertEquals(0, TextLogic.mergeAppend(col, Arrays.asList("2", "3"), 1000));
        assertEquals(3, col.size());
    }

    @Test
    public void stich_obergrenze() {
        List<String> col = new ArrayList<>(Arrays.asList("1", "2"));
        int neu = TextLogic.mergeAppend(col, Arrays.asList("3", "4", "5"), 3);
        assertEquals(1, neu);
        assertEquals(3, col.size());
    }

    @Test
    public void stich_wiederholteZeilenImInhalt() {
        // „OK" kommt im Text mehrmals vor — grösste Überlappung gewinnt.
        List<String> col = new ArrayList<>(Arrays.asList("OK", "a", "OK"));
        TextLogic.mergeAppend(col, Arrays.asList("a", "OK", "b"), 1000);
        assertEquals(Arrays.asList("OK", "a", "OK", "b"), col);
    }

    // ---------------- Verlauf ----------------

    @Test
    public void verlauf_neuesteZuerstUndMaximalVier() {
        List<String> h = new ArrayList<>();
        for (String s : new String[]{"1", "2", "3", "4", "5"}) {
            TextLogic.pushHistory(h, s, 4);
        }
        assertEquals(Arrays.asList("5", "4", "3", "2"), h);
    }

    @Test
    public void verlauf_gleicherTextObenNichtDoppelt() {
        List<String> h = new ArrayList<>(Arrays.asList("x"));
        assertFalse(TextLogic.pushHistory(h, "x", 4));
        assertEquals(1, h.size());
    }

    @Test
    public void verlauf_leerIgnoriert() {
        List<String> h = new ArrayList<>();
        assertFalse(TextLogic.pushHistory(h, "", 4));
        assertFalse(TextLogic.pushHistory(h, null, 4));
        assertTrue(h.isEmpty());
    }

    // ---------------- Vordergrund-Fenster ----------------

    @Test
    public void focusPackageIsFoundAlsoInWorkProfile() {
        assertEquals("com.example.app", TextLogic.focusPackage(
                "  mCurrentFocus=Window{1a2b u0 com.example.app/com.example.app.Main}",
                "mCurrentFocus"));
        assertEquals("com.example.app", TextLogic.focusPackage(
                "  mCurrentFocus=Window{1a2b u10 com.example.app/.Main}", "mCurrentFocus"));
    }

    @Test
    public void missingFocusFallsThroughToNextLine() {
        assertEquals("org.demo.x", TextLogic.focusPackage(
                "  mCurrentFocus=null\n  mFocusedApp=ActivityRecord{9 u0 org.demo.x/.A t1}",
                "mCurrentFocus", "mFocusedApp"));
        org.junit.Assert.assertNull(TextLogic.focusPackage("mCurrentFocus=null", "mCurrentFocus"));
        org.junit.Assert.assertNull(TextLogic.focusPackage(null, "mCurrentFocus"));
    }

    /** Falt-Handy, 27.12.2026: Der Aussenbildschirm wird zuerst genannt. */
    @Test
    public void beideBildschirmeEinesFaltHandysWerdenGefunden() {
        String dump = "  mCurrentFocus=Window{1a u0 com.example.launcher/.Home}\n"
                + "  mFocusedApp=ActivityRecord{2b u0 com.example.launcher/.Home t1}\n"
                + "  mCurrentFocus=Window{3c u0 com.example.bank/.Main}\n";
        assertEquals(java.util.Arrays.asList("com.example.launcher", "com.example.bank"),
                TextLogic.focusPackages(dump, "mCurrentFocus", "mFocusedApp"));
        assertTrue(TextLogic.focusPackages(null, "mCurrentFocus").isEmpty());
    }

    // ---------------- Rahmen mit Scrollen ----------------

    /** Lange zweispaltige Liste durch einen Rahmen ziehen: nichts fehlt, nichts doppelt. */
    @Test
    public void langeListeKommtVollstaendigDurchDenRahmen() {
        int[] frame = {0, 500, 1000, 1500};
        List<String> all = new ArrayList<>();
        List<String> collected = new ArrayList<>();
        int rows = 60;
        for (int i = 0; i < rows; i++) {
            all.add("Posten " + i);
            all.add((i % 3) + ",00 EUR");
        }
        int max = rows * 130 - 1000;
        int offset = 0;
        for (int guard = 0; guard < 50; guard++) {
            boolean last = offset == max;
            List<String> page = new ArrayList<>();
            for (int i = 0; i < rows; i++) {
                int top = 500 + i * 130 - offset;
                if (TextLogic.inFrame(new int[]{50, top, 950, top + 90}, frame,
                        offset == 0, last)) {
                    page.add(all.get(2 * i));
                    page.add(all.get(2 * i + 1));
                }
            }
            TextLogic.mergeAppend(collected, page, 6000);
            if (last) {
                break;
            }
            offset = Math.min(max, offset + 550);
        }
        assertEquals(all, collected);
    }

    @Test
    public void rahmenNimmtNurWasDrinLiegt() {
        int[] frame = {100, 500, 900, 1500};
        assertTrue(TextLogic.inFrame(new int[]{150, 600, 300, 650}, frame, false, false));
        assertFalse(TextLogic.inFrame(new int[]{150, 450, 300, 520}, frame, false, false));
        assertTrue(TextLogic.inFrame(new int[]{150, 450, 300, 520}, frame, true, false));
        assertFalse(TextLogic.inFrame(new int[]{150, 1480, 300, 1530}, frame, true, false));
        assertFalse(TextLogic.inFrame(new int[]{910, 600, 990, 650}, frame, true, true));
        assertTrue(TextLogic.inFrame(new int[]{150, 300, 300, 1700}, frame, false, false));
    }

    // ---------------- Vom Bild lesen ----------------

    @Test
    public void bildNurWennEchterTextNichtsHergibt() {
        assertTrue(TextLogic.isSparse(0, 100000));
        // „Seite 1" auf einer vollen PDF-Seite
        assertTrue(TextLogic.isSparse(TextLogic.letterCount("Seite 1"), 370000));
        // Ein paar Listenzeilen in einem Rahmen
        assertFalse(TextLogic.isSparse(120, 400 * 160));
        assertTrue(TextLogic.pictureWins(6, 900));
        assertFalse(TextLogic.pictureWins(100, 120));
        assertFalse(TextLogic.pictureWins(0, 0));
    }

    /** Gleiche Beträge und ein Lesefehler dürfen das Messen nicht stören. */
    @Test
    public void scrollWegWirdTrotzLesefehlerGemessen() {
        List<String> before = new ArrayList<>();
        List<String> after = new ArrayList<>();
        List<int[]> beforeBoxes = new ArrayList<>();
        List<int[]> afterBoxes = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            before.add(i % 2 == 0 ? "Posten " + i : "5,00 EUR");
            beforeBoxes.add(new int[]{0, 100 * i, 500, 100 * i + 60});
            int j = i + 4;
            after.add(j == 6 ? "Pasten 6" : j % 2 == 0 ? "Posten " + j : "5,00 EUR");
            afterBoxes.add(new int[]{0, 100 * i + 2, 500, 100 * i + 62});
        }
        assertEquals(398, (int) TextLogic.scrollShift(before, beforeBoxes, after, afterBoxes));
        assertEquals(0, (int) TextLogic.scrollShift(before, beforeBoxes, before, beforeBoxes));
        assertEquals(null, TextLogic.scrollShift(before, beforeBoxes,
                java.util.Collections.singletonList("ganz anders"), afterBoxes));
    }

    // ---------------- Wächter ----------------

    /** TextLogic muss ohne Android laufen — sonst brechen diese Tests. */
    @Test
    public void textLogic_ohneAndroidImports() throws Exception {
        File src = new File("src/main/java/de/uireader/app/TextLogic.java");
        if (!src.exists()) {
            src = new File("app/src/main/java/de/uireader/app/TextLogic.java");
        }
        String code = new String(Files.readAllBytes(src.toPath()), StandardCharsets.UTF_8);
        assertFalse("TextLogic darf keine android.*-Klassen importieren",
                code.contains("import android."));
    }
}
