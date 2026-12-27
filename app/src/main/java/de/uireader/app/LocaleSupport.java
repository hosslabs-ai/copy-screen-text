package de.uireader.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.LocaleList;

import java.util.Locale;

/**
 * Sprachverwaltung von CST — Copy Screen Text (Deutsch/Englisch) ohne
 * AppCompat: Die gewählte Sprache steht in den SharedPreferences; jede
 * Komponente (Activity, beide Services) wickelt ihren Basis-Kontext in
 * {@link #wrap(Context)} ein (attachBaseContext), sodass alle
 * String-Ressourcen in der gewählten Sprache kommen — Standardwerte
 * (values/) sind Englisch, values-de/ ist Deutsch.
 *
 * Auflösung der effektiven Sprache:
 * 1. gespeicherte Wahl (PREF_LANGUAGE), falls vorhanden;
 * 2. sonst Systemsprache, wenn sie Deutsch oder Englisch ist;
 * 3. sonst Englisch.
 *
 * PREF_LANGUAGE_CHOSEN markiert, dass die Erststart-Frage („Sprache /
 * Language") bereits gestellt wurde — unabhängig davon, ob der Nutzer
 * dort eine Sprache gewählt oder den Dialog nur weggetippt hat (dann
 * gilt weiter die System-Auflösung, bis er oben rechts DE/EN antippt).
 */
public final class LocaleSupport {

    /** Gespeicherte Sprachwahl: "de", "en" oder nicht gesetzt. */
    public static final String PREF_LANGUAGE = "app_language";
    /** Wurde die Erststart-Sprachenfrage schon gezeigt? */
    public static final String PREF_LANGUAGE_CHOSEN = "language_chosen";

    public static final String LANG_DE = "de";
    public static final String LANG_EN = "en";

    private LocaleSupport() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(ScreenReader.PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** Explizit gespeicherte Sprachwahl oder null. */
    public static String savedLanguage(Context context) {
        String lang = prefs(context).getString(PREF_LANGUAGE, null);
        return (LANG_DE.equals(lang) || LANG_EN.equals(lang)) ? lang : null;
    }

    /** Effektive Sprache nach der oben beschriebenen Auflösung. */
    public static String effectiveLanguage(Context context) {
        String saved = savedLanguage(context);
        if (saved != null) {
            return saved;
        }
        String system = Locale.getDefault().getLanguage();
        return LANG_DE.equals(system) ? LANG_DE : LANG_EN;
    }

    /** Sprachwahl (und das Erststart-Flag) persistent speichern. */
    public static void saveLanguage(Context context, String language) {
        prefs(context).edit()
                .putString(PREF_LANGUAGE, language)
                .putBoolean(PREF_LANGUAGE_CHOSEN, true)
                .apply();
    }

    /** Erststart-Frage als gestellt markieren, ohne eine Wahl zu speichern. */
    public static void markLanguageAsked(Context context) {
        prefs(context).edit().putBoolean(PREF_LANGUAGE_CHOSEN, true).apply();
    }

    /** Wurde die Erststart-Sprachenfrage schon gezeigt? */
    public static boolean wasLanguageAsked(Context context) {
        return prefs(context).getBoolean(PREF_LANGUAGE_CHOSEN, false);
    }

    /**
     * Kontext mit der effektiven Sprache als Konfiguration — für
     * attachBaseContext in Activity und Services. Liest die Wahl aus
     * dem übergebenen (noch unverpackten) Basis-Kontext.
     */
    public static Context wrap(Context base) {
        Locale locale = new Locale(effectiveLanguage(base));
        Locale.setDefault(locale);
        // Nur die Sprache überschreiben (leere Konfiguration als Delta).
        // Bis v1.14 wurde die ganze Konfiguration kopiert und damit auch
        // die Bildschirmgrösse eingefroren: Nach dem Auf-/Zuklappen
        // oder Drehen rechnete die laufende Blase mit alten Massen.
        Configuration config = new Configuration();
        config.fontScale = 0;
        config.setLocales(new LocaleList(locale));
        return base.createConfigurationContext(config);
    }
}
