package de.uireader.app;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;

/**
 * Übersetzen (seit v2.0): CST übersetzt nicht mehr selbst, sondern
 * reicht den Text auf Antippen an eine Übersetzungs-App weiter, die der
 * Nutzer selbst installiert hat. So braucht CST weder Google-Bausteine
 * noch Internetzugriff. Erst wird die Android-Aktion „Übersetzen"
 * versucht, sonst erscheint die Auswahl der Text-Apps.
 */
final class TranslateHandoff {

    private TranslateHandoff() {
    }

    static void open(Context context, Context ui, String text) {
        try {
            context.startActivity(new Intent(Intent.ACTION_TRANSLATE)
                    .putExtra(Intent.EXTRA_TEXT, text)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        } catch (ActivityNotFoundException | SecurityException ignored) {
            // Keine App für „Übersetzen": weiter mit der Auswahl.
        }
        Intent process = new Intent(Intent.ACTION_PROCESS_TEXT)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
                .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true);
        context.startActivity(Intent.createChooser(process,
                        ui.getString(R.string.translate_chooser_title))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}
