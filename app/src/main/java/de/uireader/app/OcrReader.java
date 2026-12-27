package de.uireader.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Rect;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import com.googlecode.tesseract.android.ResultIterator;
import com.googlecode.tesseract.android.TessBaseAPI;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zweiter Weg (seit v2.1): Text vom Bild lesen, wenn eine App keinen
 * echten Text herausgibt (viele PDF-Anzeiger, Fotos). Alles läuft auf
 * dem Gerät mit dem freien Tesseract; die Aufnahme bleibt im
 * Arbeitsspeicher und wird nie gespeichert. Nicht auf dem Haupt-Thread
 * benutzen.
 */
final class OcrReader {

    /** Verständliche Meldung für den Nutzer. */
    static final class OcrException extends Exception {
        final int messageRes;

        OcrException(int messageRes) {
            this.messageRes = messageRes;
        }
    }

    private static final String[] LANGUAGES = {"deu", "eng", "spa"};

    private OcrReader() {
    }

    // ------------------------------------------------------------------
    // Aufnahme
    // ------------------------------------------------------------------

    /** Aktuellen Bildschirm aufnehmen, in echten Bildschirm-Pixeln. */
    static Bitmap capture(Context context) throws OcrException {
        DisplayMetrics real = new DisplayMetrics();
        context.getSystemService(WindowManager.class)
                .getDefaultDisplay().getRealMetrics(real);
        Bitmap bitmap = null;
        if (A11yReaderService.isActive()) {
            bitmap = A11yReaderService.screenshot();
        }
        if (bitmap == null && ScreenReader.isShizukuReady()) {
            bitmap = captureByShell(real);
        }
        if (bitmap == null) {
            throw new OcrException(R.string.ocr_no_picture);
        }
        if (isBlank(bitmap)) {
            throw new OcrException(R.string.ocr_locked);
        }
        if (bitmap.getWidth() != real.widthPixels
                || bitmap.getHeight() != real.heightPixels) {
            bitmap = Bitmap.createScaledBitmap(bitmap,
                    real.widthPixels, real.heightPixels, true);
        }
        return bitmap;
    }

    /** Per Shizuku/Porter; bei Falt-Handys den passenden Bildschirm suchen. */
    private static Bitmap captureByShell(DisplayMetrics real) {
        Bitmap first = decode(ScreenReader.runShellBytes("screencap -p 2>/dev/null"));
        if (fits(first, real)) {
            return first;
        }
        try {
            String list = ScreenReader.runShell(
                    "dumpsys SurfaceFlinger --display-id").stdout;
            Matcher matcher = Pattern.compile("(?m)^Display (\\d+)").matcher(list);
            while (matcher.find()) {
                Bitmap other = decode(ScreenReader.runShellBytes(
                        "screencap -d " + matcher.group(1) + " -p 2>/dev/null"));
                if (fits(other, real)) {
                    return other;
                }
            }
        } catch (Exception ignored) {
            // Dann bleibt es bei der ersten Aufnahme.
        }
        return first;
    }

    /** Gleiches Seitenverhältnis wie der Bildschirm, auf den man schaut? */
    private static boolean fits(Bitmap bitmap, DisplayMetrics real) {
        return bitmap != null && Math.abs((float) bitmap.getWidth() / bitmap.getHeight()
                - (float) real.widthPixels / real.heightPixels) < 0.02f;
    }

    /** Vor dem Bild kann eine Warnzeile stehen: ab der PNG-Kennung lesen. */
    private static Bitmap decode(byte[] data) {
        for (int i = 0; data != null && i + 4 < data.length && i < 4096; i++) {
            if ((data[i] & 0xff) == 0x89 && data[i + 1] == 'P'
                    && data[i + 2] == 'N' && data[i + 3] == 'G') {
                return BitmapFactory.decodeByteArray(data, i, data.length - i);
            }
        }
        return null;
    }

    /** Gesperrte Apps liefern eine einfarbig schwarze Fläche. */
    private static boolean isBlank(Bitmap bitmap) {
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        for (int y = 15; y < 85; y++) {
            for (int x = 2; x < 98; x += 2) {
                int c = bitmap.getPixel(w * x / 100, h * y / 100);
                if (Color.red(c) + Color.green(c) + Color.blue(c) > 24) {
                    return false;
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------------
    // Erkennung
    // ------------------------------------------------------------------

    /**
     * Zeilen im Ausschnitt samt Bildschirm-Grenzen, in Leserichtung.
     * Gelesen wird ein breiterer Streifen, damit ein Rahmen, der durch
     * ein Wort geht, trotzdem das ganze Wort liefert.
     */
    static List<ScreenReader.TextElement> recognize(Context context, Bitmap screen,
                                                    Rect area) throws OcrException {
        int extra = Math.round(32 * context.getResources().getDisplayMetrics().density);
        Rect crop = new Rect(0, area.top - extra, screen.getWidth(), area.bottom + extra);
        if (!crop.intersect(0, 0, screen.getWidth(), screen.getHeight())
                || crop.width() < 8 || crop.height() < 8) {
            return new ArrayList<>();
        }
        Bitmap part = Bitmap.createBitmap(screen, crop.left, crop.top,
                crop.width(), crop.height());
        TessBaseAPI tess = new TessBaseAPI();
        try {
            // Die Sprache der App zuerst: Bei Zweifeln gewinnt sie.
            StringBuilder languages = new StringBuilder(
                    "de".equals(LocaleSupport.effectiveLanguage(context)) ? "deu" : "eng");
            for (String language : LANGUAGES) {
                if (languages.indexOf(language) < 0) {
                    languages.append('+').append(language);
                }
            }
            if (!tess.init(dataPath(context), languages.toString(),
                    TessBaseAPI.OEM_LSTM_ONLY)) {
                throw new OcrException(R.string.ocr_failed);
            }
            List<ScreenReader.TextElement> lines =
                    lines(tess, part, crop, area, TessBaseAPI.PageSegMode.PSM_AUTO);
            if (lines.isEmpty()) {
                lines = lines(tess, part, crop, area,
                        TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT);
            }
            return ScreenReader.sortReadingOrder(lines);
        } catch (java.io.IOException e) {
            throw new OcrException(R.string.ocr_failed);
        } finally {
            tess.recycle();
        }
    }

    private static List<ScreenReader.TextElement> lines(
            TessBaseAPI tess, Bitmap part, Rect crop, Rect area, int mode) {
        List<ScreenReader.TextElement> result = new ArrayList<>();
        tess.setPageSegMode(mode);
        tess.setImage(part);
        tess.getUTF8Text();
        ResultIterator iterator = tess.getResultIterator();
        if (iterator == null) {
            return result;
        }
        int level = TessBaseAPI.PageIteratorLevel.RIL_WORD;
        StringBuilder line = new StringBuilder();
        Rect lineBox = new Rect();
        iterator.begin();
        do {
            if (iterator.isAtBeginningOf(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)) {
                addLine(result, line, lineBox);
            }
            String word = iterator.getUTF8Text(level);
            if (word == null || word.trim().isEmpty()) {
                continue;
            }
            Rect box = new Rect(iterator.getBoundingRect(level));
            box.offset(crop.left, crop.top);
            // Mindestens ein Viertel der Höhe muss im Rahmen liegen.
            int inside = Math.min(box.bottom, area.bottom) - Math.max(box.top, area.top);
            if (box.right > area.left && box.left < area.right
                    && inside * 4 >= box.height()) {
                if (line.length() > 0) {
                    line.append(' ');
                }
                line.append(word.trim());
                lineBox.union(box);
            }
        } while (iterator.next(level));
        addLine(result, line, lineBox);
        iterator.delete();
        return result;
    }

    private static void addLine(List<ScreenReader.TextElement> result,
                                StringBuilder line, Rect box) {
        if (TextLogic.letterCount(line.toString()) > 0) {
            result.add(new ScreenReader.TextElement(line.toString(), new Rect(box)));
        }
        line.setLength(0);
        box.setEmpty();
    }

    /** Sprachdaten einmalig aus der App in den eigenen Speicher legen. */
    private static synchronized String dataPath(Context context)
            throws java.io.IOException {
        File root = new File(context.getFilesDir(), "ocr");
        File folder = new File(root, "tessdata");
        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new java.io.IOException("tessdata");
        }
        for (String language : LANGUAGES) {
            File target = new File(folder, language + ".traineddata");
            if (target.length() > 0) {
                continue;
            }
            File temp = new File(folder, language + ".tmp");
            try (InputStream in = context.getAssets().open(
                    "tessdata/" + language + ".traineddata");
                 FileOutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    out.write(buffer, 0, n);
                }
            }
            if (!temp.renameTo(target)) {
                throw new java.io.IOException("rename");
            }
        }
        return root.getAbsolutePath();
    }
}
