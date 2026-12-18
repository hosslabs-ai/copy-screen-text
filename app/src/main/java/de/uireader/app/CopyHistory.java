package de.uireader.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/**
 * Kopier-Verlauf (seit v1.14): Die letzten {@link #MAX_ENTRIES} Kopien
 * (jeder Kopier-Vorgang der App — Lesen per Schaltfläche oder Blase,
 * Stück-/Fein-/Bereichs-Auswahl, Sammeln) stehen in den gemeinsamen
 * SharedPreferences als JSON-Liste, neueste zuerst. Die MainActivity
 * zeigt sie unter dem Ausgabefeld; Antippen kopiert einen Eintrag
 * erneut. Aufeinanderfolgende Duplikate werden zusammengefasst (ein
 * „Kopieren"-Tipp auf einen Text, der schon zuoberst steht, soll den
 * Verlauf nicht mit sich selbst füllen). Die Diagnose-Kopie läuft
 * bewusst NICHT über diese Klasse — das Protokoll ist kein
 * Bildschirmtext.
 */
public final class CopyHistory {

    /** SharedPreferences-Schlüssel für die JSON-Liste der letzten Kopien. */
    public static final String PREF_COPY_HISTORY = "copy_history";
    /** So viele Einträge bleiben erhalten (Wunsch: „zwei, drei, vier"). */
    public static final int MAX_ENTRIES = 4;

    private CopyHistory() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(
                ScreenReader.PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** Eine neue Kopie zuoberst eintragen (leere Texte werden ignoriert). */
    public static void add(Context context, String text) {
        List<String> entries = get(context);
        if (!TextLogic.pushHistory(entries, text, MAX_ENTRIES)) {
            return;
        }
        JSONArray array = new JSONArray();
        for (String entry : entries) {
            array.put(entry);
        }
        prefs(context).edit().putString(PREF_COPY_HISTORY, array.toString()).apply();
    }

    /** Aktuelle Einträge, neueste zuerst; leer, wenn es noch keine gibt. */
    public static List<String> get(Context context) {
        List<String> entries = new ArrayList<>();
        String json = prefs(context).getString(PREF_COPY_HISTORY, null);
        if (json == null || json.isEmpty()) {
            return entries;
        }
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                String entry = array.optString(i, "");
                if (!entry.isEmpty()) {
                    entries.add(entry);
                }
            }
        } catch (Throwable ignored) {
            // Defekter Verlauf ist kein Beinbruch: leer anfangen.
        }
        return entries;
    }
}
