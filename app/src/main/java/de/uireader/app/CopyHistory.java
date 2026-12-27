package de.uireader.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    /** Bildschirmtext bleibt höchstens 24 Stunden gespeichert. */
    static final long TTL_MILLIS = 24L * 60 * 60 * 1000;

    private CopyHistory() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(
                ScreenReader.PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** Eine neue Kopie zuoberst eintragen (leere Texte werden ignoriert). */
    public static void add(Context context, String text) {
        Map<String, Long> times = load(context);
        List<String> entries = new ArrayList<>(times.keySet());
        // Gleicher Text weiter unten rückt nach oben statt doppelt zu stehen.
        if (!entries.isEmpty() && !entries.get(0).equals(text)) {
            entries.remove(text);
        }
        if (!TextLogic.pushHistory(entries, text, MAX_ENTRIES)) {
            return;
        }
        times.put(text, System.currentTimeMillis());
        save(context, entries, times);
    }

    /** Verlauf und letztes Ergebnis sofort löschen („Liste leeren"). */
    public static void clear(Context context) {
        prefs(context).edit().remove(PREF_COPY_HISTORY)
                .remove(ScreenReader.PREF_LAST_RESULT)
                .remove(ScreenReader.PREF_LAST_RESULT_TS).apply();
    }

    /** Aktuelle Einträge, neueste zuerst; Abgelaufenes wird entfernt. */
    public static List<String> get(Context context) {
        return new ArrayList<>(load(context).keySet());
    }

    /** Älter als 24 Stunden (oder ohne brauchbare Zeit)? */
    static boolean isExpired(long savedAt, long now) {
        return savedAt <= 0 || savedAt > now || now - savedAt > TTL_MILLIS;
    }

    private static Map<String, Long> load(Context context) {
        Map<String, Long> result = new LinkedHashMap<>();
        String json = prefs(context).getString(PREF_COPY_HISTORY, null);
        if (json == null || json.isEmpty()) {
            return result;
        }
        int stored = 0;
        try {
            JSONArray array = new JSONArray(json);
            stored = array.length();
            long now = System.currentTimeMillis();
            for (int i = 0; i < stored; i++) {
                JSONObject entry = array.optJSONObject(i);
                if (entry != null && !isExpired(entry.optLong("ts"), now)
                        && !entry.optString("text").isEmpty()) {
                    result.put(entry.optString("text"), entry.optLong("ts"));
                }
            }
        } catch (JSONException e) {
            // Defekter Verlauf ist kein Beinbruch: leer anfangen.
            result.clear();
        }
        if (result.size() != stored) {
            save(context, new ArrayList<>(result.keySet()), result);
        }
        return result;
    }

    private static void save(Context context, List<String> entries,
                             Map<String, Long> times) {
        JSONArray array = new JSONArray();
        try {
            for (String entry : entries) {
                array.put(new JSONObject().put("text", entry)
                        .put("ts", times.get(entry)));
            }
        } catch (JSONException e) {
            return;
        }
        prefs(context).edit().putString(PREF_COPY_HISTORY, array.toString()).apply();
    }
}
