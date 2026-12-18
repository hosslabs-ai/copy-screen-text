package de.uireader.app;

import android.content.Context;

/**
 * Übersetzungs-Brücke (seit v1.14): Die einzige Stelle, über die der
 * Rest der App (MainActivity, BubbleService) die On-Screen-Übersetzung
 * anspricht. Die eigentliche ML-Kit-Anbindung steckt komplett in
 * {@link MlKitTranslator} — das ist die einzige Datei der App, die
 * ML-Kit-/Play-Services-Klassen importiert. Damit bleibt ein Build
 * ohne ML Kit (F-Droid-/GPL-Linie) möglich: MlKitTranslator.java aus
 * dem Build nehmen, und diese Brücke liefert über die Reflexion unten
 * automatisch die „nicht verfügbar"-Umsetzung. Auch zur Laufzeit gilt:
 * Fehlen auf einem Gerät die Play-Dienste oder das Sprachmodell,
 * meldet die Brücke das sauber als Fehler weiter, statt abzustürzen.
 *
 * Ablauf: Ausgangssprache wird automatisch erkannt, dann wird in die
 * gewählte Zielsprache übersetzt. Beim ersten Mal lädt ML Kit das
 * Sprachpaket des Paares einmalig herunter (~30 MB), danach läuft
 * alles auf dem Gerät — der Text verlässt das Telefon nicht an einen
 * Übersetzungs-Server von CST (der Modell-Download selbst kommt von
 * Google, wie bei jeder ML-Kit-App).
 */
public abstract class Translator {

    /** Ergebnis-Rückmeldung; läuft immer auf dem Haupt-Thread. */
    public interface Callback {
        /** Übersetzung gelungen: erkannte Quellsprache + Übersetzung. */
        void onSuccess(String detectedSourceLanguage, String translatedText);

        /** Nicht möglich: nutzerverständliche Meldung (String-Ressource). */
        void onError(String message);
    }

    /** Zielsprachen, die die App anbietet (BCP-47-Kürzel). */
    public static final String[] TARGET_LANGUAGES = {"de", "en", "es", "fr", "it"};
    /** Anzeigenamen der Zielsprachen (Eigennamen, sprachunabhängig). */
    public static final String[] TARGET_LANGUAGE_NAMES =
            {"Deutsch", "English", "Español", "Français", "Italiano"};

    private static Translator instance;

    /**
     * Die eine Brücken-Instanz. Lädt die ML-Kit-Umsetzung per
     * Reflexion, damit weder Start noch Kompilierung der übrigen App
     * von den ML-Kit-Klassen abhängen; schlägt das fehl (Build ohne
     * ML Kit), kommt die „nicht verfügbar"-Umsetzung zum Zug.
     */
    public static synchronized Translator get() {
        if (instance == null) {
            Translator loaded = null;
            try {
                Class<?> clazz = Class.forName("de.uireader.app.MlKitTranslator");
                loaded = (Translator) clazz.getDeclaredConstructor().newInstance();
            } catch (Throwable ignored) {
                // Build ohne ML Kit: Fallback unten.
            }
            instance = loaded != null ? loaded : new UnavailableTranslator();
        }
        return instance;
    }

    /** Ist die Übersetzung in diesem Build grundsätzlich an Bord? */
    public abstract boolean isSupported();

    /**
     * Text übersetzen: Sprache erkennen, dann in {@code targetLanguage}
     * (BCP-47, siehe {@link #TARGET_LANGUAGES}) übersetzen. Der
     * Callback läuft auf dem Haupt-Thread; Fehler (keine Play-Dienste,
     * Modell-Download gescheitert, Sprache nicht erkannt, Text schon
     * in der Zielsprache) kommen als verständliche Meldung zurück.
     */
    public abstract void translate(Context context, String text,
                                   String targetLanguage, Callback callback);

    /** Umsetzung für Builds/Geräte ohne ML Kit: immer dieselbe klare Meldung. */
    static final class UnavailableTranslator extends Translator {
        @Override
        public boolean isSupported() {
            return false;
        }

        @Override
        public void translate(Context context, String text,
                              String targetLanguage, Callback callback) {
            callback.onError(context.getString(R.string.translate_unavailable));
        }
    }
}
