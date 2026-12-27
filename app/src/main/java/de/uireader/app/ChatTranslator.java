package de.uireader.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.concurrent.atomic.AtomicBoolean;

import dev.davidv.translator.ITranslationCallback;
import dev.davidv.translator.ITranslationService;
import dev.davidv.translator.TranslationError;

/**
 * Übersetzt über die freie App „Offline Translator" (F-Droid), ohne sie
 * zu öffnen. Sie rechnet auf dem Gerät; CST selbst bleibt ohne
 * Internetzugriff. Rückmeldungen kommen immer auf dem Haupt-Thread und
 * genau einmal.
 */
final class ChatTranslator {

    static final String APP_PACKAGE = "dev.davidv.translator";
    private static final String ACTION = "dev.davidv.translator.ITranslationService";
    /** Der erste Aufruf lädt das Sprachmodell und dauert länger. */
    private static final long TIMEOUT_MS = 60_000;

    interface Callback {
        void onTranslated(String text);

        /** detail ist die technische Meldung des Übersetzers, evtl. null. */
        void onFailed(String detail);
    }

    private ChatTranslator() {
    }

    static boolean isInstalled(Context context) {
        try {
            context.getPackageManager().getPackageInfo(APP_PACKAGE, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static void translate(Context context, String text, String from, String to,
                          Callback callback) {
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Request(app, main, text, from, to, callback).start();
    }

    private static final class Request implements ServiceConnection {
        private final Context app;
        private final Handler main;
        private final String text;
        private final String from;
        private final String to;
        private final Callback callback;
        private final AtomicBoolean done = new AtomicBoolean(false);
        private final Runnable timeout = () -> finish(null, "Timeout");

        Request(Context app, Handler main, String text, String from, String to,
                Callback callback) {
            this.app = app;
            this.main = main;
            this.text = text;
            this.from = from;
            this.to = to;
            this.callback = callback;
        }

        void start() {
            main.postDelayed(timeout, TIMEOUT_MS);
            try {
                if (!app.bindService(new Intent(ACTION).setPackage(APP_PACKAGE),
                        this, Context.BIND_AUTO_CREATE)) {
                    finish(null, null);
                }
            } catch (RuntimeException e) {
                finish(null, String.valueOf(e.getMessage()));
            }
        }

        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (done.get()) {
                return;
            }
            try {
                ITranslationService.Stub.asInterface(binder).translate(
                        text, from, to, new ITranslationCallback.Stub() {
                            @Override
                            public void onTranslationResult(String translated) {
                                finish(translated, null);
                            }

                            @Override
                            public void onTranslationError(TranslationError error) {
                                finish(null, error == null ? null
                                        : error.message != null
                                        ? error.message : error.language);
                            }
                        });
            } catch (Exception e) {
                finish(null, String.valueOf(e.getMessage()));
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            finish(null, null);
        }

        private void finish(String translated, String detail) {
            if (!done.compareAndSet(false, true)) {
                return;
            }
            main.removeCallbacks(timeout);
            main.post(() -> {
                try {
                    app.unbindService(this);
                } catch (RuntimeException ignored) {
                    // War nie verbunden.
                }
                if (translated != null && !translated.trim().isEmpty()) {
                    callback.onTranslated(translated);
                } else {
                    callback.onFailed(detail);
                }
            });
        }
    }
}
