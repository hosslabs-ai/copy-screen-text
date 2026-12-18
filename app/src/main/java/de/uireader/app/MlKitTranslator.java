package de.uireader.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.MlKitException;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.languageid.LanguageIdentification;
import com.google.mlkit.nl.languageid.LanguageIdentifier;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.TranslatorOptions;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Die ML-Kit-Umsetzung der Übersetzungs-Brücke (seit v1.14) — die
 * EINZIGE Datei der App, die ML-Kit-/Play-Services-Klassen importiert.
 * Die Brücke {@link Translator} lädt sie per Reflexion; für einen
 * Build ohne ML Kit (F-Droid-/GPL-Linie) genügt es, diese Datei
 * wegzulassen.
 *
 * Ablauf auf einem Hintergrund-Thread: Sprache des Textes erkennen
 * (ML Kit Language Identification — das Erkennungsmodell ist in der
 * App enthalten), dann das Übersetzungspaar anlegen, beim ersten Mal
 * sein Sprachpaket laden (ML Kit lädt es von Google; Bedingungen ohne
 * WLAN-Zwang, damit es auch unterwegs geht) und übersetzen. Danach
 * läuft die Übersetzung selbst vollständig auf dem Gerät.
 *
 * Jeder Fehler — keine Play-Dienste, Modell-Download gescheitert,
 * Sprache nicht erkannt — wird gefangen und als verständliche
 * Meldung an den Callback gegeben; diese Klasse wirft nie in die App
 * hinein. Auf Geräten ohne Google-Play-Dienste (z. B. die Redroid-
 * Testcontainer) landet der Ablauf regelmässig im „nicht verfügbar"-
 * Zweig — genau dafür ist die Meldung da.
 */
public class MlKitTranslator extends Translator {

    /** Geduld für den ersten Sprachpaket-Download eines Paares. */
    private static final long DOWNLOAD_TIMEOUT_S = 240;
    /** Geduld für Erkennung und die eigentliche Übersetzung. */
    private static final long TASK_TIMEOUT_S = 60;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    public boolean isSupported() {
        return true;
    }

    @Override
    public void translate(Context context, String text,
                          String targetLanguage, Callback callback) {
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        Context ui = LocaleSupport.wrap(context);
        executor.execute(() -> {
            try {
                String result = doTranslate(app, text, targetLanguage, ui);
                // Ergebnis-Format: "quellsprache\nübersetzung" — die
                // Erkennung liefert doTranslate gleich mit.
                int cut = result.indexOf('\n');
                String source = result.substring(0, cut);
                String translated = result.substring(cut + 1);
                mainHandler.post(() -> callback.onSuccess(source, translated));
            } catch (MessageException e) {
                mainHandler.post(() -> callback.onError(e.getMessage()));
            } catch (Throwable t) {
                mainHandler.post(() -> callback.onError(
                        ui.getString(R.string.translate_failed, shortDetail(t))));
            }
        });
    }

    /** Fehler mit bereits formulierter, nutzerverständlicher Meldung. */
    private static class MessageException extends Exception {
        MessageException(String message) {
            super(message);
        }
    }

    /**
     * Der eigentliche Ablauf (Hintergrund-Thread). Liefert
     * „quellsprache\nübersetzung"; Fehler als {@link MessageException}
     * (fertige Meldung) oder als sonstige Ausnahme (wird oben in die
     * allgemeine Fehlermeldung verpackt).
     */
    private String doTranslate(Context app, String text,
                               String targetLanguage, Context ui) throws Exception {
        String target = TranslateLanguage.fromLanguageTag(targetLanguage);
        if (target == null) {
            throw new MessageException(
                    ui.getString(R.string.translate_source_unknown));
        }
        // 1) Sprache erkennen (Modell ist in der App enthalten).
        LanguageIdentifier identifier = LanguageIdentification.getClient();
        String detected;
        try {
            detected = Tasks.await(
                    identifier.identifyLanguage(text),
                    TASK_TIMEOUT_S, TimeUnit.SECONDS);
        } finally {
            try {
                identifier.close();
            } catch (Throwable ignored) {
            }
        }
        if (detected == null || "und".equals(detected)) {
            throw new MessageException(
                    ui.getString(R.string.translate_source_unknown));
        }
        String source = TranslateLanguage.fromLanguageTag(detected);
        if (source == null) {
            throw new MessageException(
                    ui.getString(R.string.translate_source_unknown));
        }
        if (source.equals(target)) {
            throw new MessageException(
                    ui.getString(R.string.translate_same_language, detected));
        }
        // 2) Übersetzungspaar anlegen, Sprachpaket bei Bedarf laden,
        //    dann übersetzen. Der Client wird danach geschlossen; das
        //    heruntergeladene Modell bleibt auf dem Gerät.
        com.google.mlkit.nl.translate.Translator client = Translation.getClient(
                new TranslatorOptions.Builder()
                        .setSourceLanguage(source)
                        .setTargetLanguage(target)
                        .build());
        try {
            try {
                Tasks.await(client.downloadModelIfNeeded(
                                new DownloadConditions.Builder().build()),
                        DOWNLOAD_TIMEOUT_S, TimeUnit.SECONDS);
            } catch (Exception downloadFailure) {
                throw mapFailure(ui, downloadFailure);
            }
            try {
                String translated = Tasks.await(client.translate(text),
                        TASK_TIMEOUT_S, TimeUnit.SECONDS);
                return source + "\n" + (translated != null ? translated : "");
            } catch (Exception translateFailure) {
                throw mapFailure(ui, translateFailure);
            }
        } finally {
            try {
                client.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * ML-Kit-Fehler in eine verständliche Meldung übersetzen: Der
     * UNAVAILABLE-Code (keine Play-Dienste / Modelldienst nicht
     * erreichbar) bekommt die eigene „nicht verfügbar"-Meldung, alles
     * andere die allgemeine Fehlermeldung mit kurzer technischer
     * Angabe für die Diagnose.
     */
    private MessageException mapFailure(Context ui, Exception failure) {
        Throwable cause = failure;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        if (cause instanceof MlKitException
                && ((MlKitException) cause).getErrorCode()
                        == MlKitException.UNAVAILABLE) {
            return new MessageException(
                    ui.getString(R.string.translate_unavailable));
        }
        String detail = shortDetail(cause);
        if (detail.contains("Google Play") || detail.contains("API_NOT_AVAILABLE")
                || detail.contains("SERVICE_INVALID")
                || detail.contains("MissingPermission")
                || detail.contains("play-services")) {
            return new MessageException(
                    ui.getString(R.string.translate_unavailable));
        }
        return new MessageException(
                ui.getString(R.string.translate_failed, detail));
    }

    /** Kurze technische Angabe (Klasse + Meldung, gekappt) für Fehlermeldungen. */
    private static String shortDetail(Throwable t) {
        String message = t.getMessage();
        String detail = t.getClass().getSimpleName()
                + (message != null && !message.isEmpty() ? ": " + message : "");
        return detail.length() > 140 ? detail.substring(0, 140) + "…" : detail;
    }
}
