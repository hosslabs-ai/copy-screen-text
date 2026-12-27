package de.uireader.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.PersistableBundle;

/**
 * Zwischenablage (seit v1.15): die EINE Stelle, über die CST Text in
 * die Zwischenablage legt. Vorher stand derselbe Ablauf an vier
 * Stellen (Blase, Lese-Ergebnis, „Ausgabe kopieren", Verlauf) — ein
 * Fix an einer Stelle erreichte die anderen nicht.
 *
 * Bildschirmtext wird als „sensibel" markiert
 * (ClipDescription.EXTRA_IS_SENSITIVE, ab Android 13 wirksam): Das
 * System zeigt den Inhalt dann nicht in seiner Einfüge-Vorschau an.
 * Auf älteren Versionen wird das Extra einfach ignoriert.
 */
public final class Clips {

    /** Wert von ClipDescription.EXTRA_IS_SENSITIVE (API 33); als Text,
     *  damit der Aufruf auch gegen ältere SDK-Stände kompiliert. */
    private static final String EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE";

    private Clips() {
    }

    /**
     * Bildschirmtext kopieren: Zwischenablage (sensibel markiert) und
     * Kopier-Verlauf; mit {@code rememberAsLast} zusätzlich als
     * „letztes Ergebnis" für die Hauptansicht merken.
     *
     * @param ui Kontext in der App-Sprache (für die Clip-Beschriftung)
     */
    public static void copyScreenText(Context ui, String text, boolean rememberAsLast) {
        if (text == null) {
            return;
        }
        ClipData clip = ClipData.newPlainText(ui.getString(R.string.clipboard_label), text);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(EXTRA_IS_SENSITIVE, true);
        clip.getDescription().setExtras(extras);
        setClip(ui, clip);
        if (rememberAsLast) {
            ui.getSharedPreferences(ScreenReader.PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .putString(ScreenReader.PREF_LAST_RESULT, text)
                    .putLong(ScreenReader.PREF_LAST_RESULT_TS,
                            System.currentTimeMillis())
                    .apply();
        }
        CopyHistory.add(ui, text);
    }

    /** Letztes Ergebnis; nach 24 Stunden wird es gelöscht und ist null. */
    public static String lastResult(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(
                ScreenReader.PREFS_NAME, Context.MODE_PRIVATE);
        String last = prefs.getString(ScreenReader.PREF_LAST_RESULT, null);
        if (last != null && CopyHistory.isExpired(
                prefs.getLong(ScreenReader.PREF_LAST_RESULT_TS, 0),
                System.currentTimeMillis())) {
            prefs.edit().remove(ScreenReader.PREF_LAST_RESULT)
                    .remove(ScreenReader.PREF_LAST_RESULT_TS).apply();
            return null;
        }
        return last;
    }

    /** Diagnose-Protokoll kopieren: kein Bildschirmtext, kein Verlauf. */
    public static void copyDiagnostics(Context ui, String text) {
        setClip(ui, ClipData.newPlainText(ui.getString(R.string.clipboard_label), text));
    }

    private static void setClip(Context context, ClipData clip) {
        ClipboardManager clipboard =
                (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(clip);
        }
    }
}
