package de.uireader.app;

import android.content.Context;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Diagnose-Protokoll von CST (seit v1.11): eine fortlaufende,
 * zeitgestempelte Textliste, in die der Overlay-Grant-Ablauf (und der
 * App-Start) jeden Schritt schreibt — Binder-Status,
 * Berechtigungs-Status, gewählter Modus, jeder Shell-Befehl mit
 * Exit-Code und stderr-Kurzform, canDrawOverlays vor/nach jedem
 * Versuch, Android-Version und Gerätemodell.
 *
 * Das Protokoll wird in den SharedPreferences gehalten (überlebt also
 * App-Neustarts und Updates), im Diagnose-Block der MainActivity
 * angezeigt und lässt sich dort per Schaltfläche „Diagnose kopieren"
 * in die Zwischenablage legen, damit der Nutzer es in den Chat
 * einfügen kann. Länge ist gedeckelt (älteste Zeilen fallen vorne
 * heraus).
 */
public final class DiagLog {

    private static final String PREF_KEY = "diag_log";
    private static final int MAX_CHARS = 60_000;
    private static final SimpleDateFormat TIME_FORMAT =
            new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    private static String cache;
    private static Listener listener;

    /** Wird nach jeder neuen Zeile aufgerufen (aus beliebigem Thread). */
    public interface Listener {
        void onChanged();
    }

    private DiagLog() {
    }

    public static void setListener(Listener newListener) {
        listener = newListener;
    }

    /** Nur den eigenen Listener abmelden (nicht den einer neuen Ansicht). */
    public static void clearListener(Listener oldListener) {
        if (listener == oldListener) {
            listener = null;
        }
    }

    /** Aktueller Protokolltext (ggf. leer). */
    public static synchronized String getText(Context context) {
        ensureLoaded(context);
        return cache;
    }

    /** Eine Zeile mit Zeitstempel anhängen, persistieren, UI benachrichtigen. */
    public static synchronized void log(Context context, String message) {
        ensureLoaded(context);
        cache += TIME_FORMAT.format(new Date()) + "  " + message + "\n";
        if (cache.length() > MAX_CHARS) {
            int cut = cache.indexOf('\n', cache.length() - MAX_CHARS);
            if (cut > 0) {
                cache = cache.substring(cut + 1);
            }
        }
        context.getSharedPreferences(ScreenReader.PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(PREF_KEY, cache).apply();
        Listener current = listener;
        if (current != null) {
            current.onChanged();
        }
    }

    private static void ensureLoaded(Context context) {
        if (cache == null) {
            cache = context.getSharedPreferences(
                    ScreenReader.PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(PREF_KEY, "");
        }
    }
}
