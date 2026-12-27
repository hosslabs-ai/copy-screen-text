package de.uireader.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Foreground-Service, der eine kleine, verschiebbare runde Schaltfläche
 * (Floating Bubble) über anderen Apps einblendet — nach dem Vorbild
 * schwebender Tastatur-Apps.
 *
 * Das Schaltflächen-Fenster ist ein TYPE_APPLICATION_OVERLAY mit
 * FLAG_NOT_FOCUSABLE: Es nimmt der darunterliegenden App nie den Fokus,
 * deshalb bleibt deren Fenster das „Vordergrund-Fenster".
 *
 * Gesten:
 * - Antippen: öffnet ein kleines Menü an der Schaltfläche —
 *   „Alles kopieren" (der bisherige Lesevorgang: Text des aktuellen
 *   Vordergrund-Fensters auslesen — im in der App gewählten Lese-Modus
 *   (Shizuku oder Bedienungshilfe; Auto-Modus, ist in der App „festes
 *   Ziel verwenden" aktiv, wird stattdessen auf das gesetzte
 *   Ziel-Paket gefiltert). Das Ergebnis landet in der Zwischenablage,
 *   wird als letztes Ergebnis gespeichert (die Activity zeigt es im
 *   Textfeld) und per Toast quittiert), „Stück wählen" (Auswahlmodus,
 *   siehe unten) und „Abbrechen". Erneutes Antippen schliesst das Menü.
 * - Ziehen: verschiebt das Symbol.
 * - Lange drücken (ca. 0,7 s, ohne zu ziehen): blendet das Symbol aus
 *   und beendet den Service. Ebenso beendet ein Antippen der
 *   Dauer-Benachrichtigung den Service.
 *
 * Auswahlmodus (seit v1.12, „Stück wählen"): Die App liest die
 * Textknoten des Vordergrund-Fensters samt ihrer Bildschirm-Grenzen
 * (beide Lese-Modi liefern sie: Shizuku aus dem bounds-Attribut des
 * uiautomator-Dumps, Bedienungshilfe per getBoundsInScreen) und legt
 * ein Vollbild-Overlay mit dezent markierten, antippbaren Rechtecken
 * über die Elemente. Liefert ein Fenster ausnahmsweise keine einzige
 * brauchbare Grenze, zeigt der Modus stattdessen eine Auswahlliste
 * der Texte in Dokumentreihenfolge.
 *
 * Feinauswahl (seit v1.13, zweite Stufe): Ein Antippen kopiert nicht
 * mehr sofort, sondern öffnet die Auswahlansicht der App mit dem
 * vollständigen Elementtext in einem selektierbaren Textfeld mit den
 * normalen Android-Auswahlgriffen. Dort lässt sich ein einzelnes
 * Wort oder ein Abschnitt markieren und nur die Markierung kopieren;
 * „Alles kopieren" übernimmt weiterhin das ganze Element, Schliessen
 * beendet ohne zu kopieren. Feiner als pro Element geht es nicht:
 * Die UI-Hierarchie fremder Apps liefert Text nur pro Knoten, Wort-
 * grenzen stehen darin nicht — die Feinarbeit passiert deshalb in
 * CSTs eigenem Textfeld.
 */
public class BubbleService extends Service {

    /** Intent-Action zum Beenden (u. a. aus der Benachrichtigung). */
    public static final String ACTION_STOP = "de.uireader.app.action.STOP_BUBBLE";

    private static final String CHANNEL_ID = "uireader_bubble";
    private static final int NOTIFICATION_ID = 42;
    private static final long LONG_PRESS_MS = 700;
    private static final float DRAG_THRESHOLD_DP = 10f;

    /** Läuft der Service gerade? Die Activity synchronisiert damit ihren Schalter. */
    public static volatile boolean running = false;

    private WindowManager windowManager;
    private View bubbleView;
    private WindowManager.LayoutParams bubbleParams;
    private int bubbleSizePx;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile boolean reading = false;
    /** Dienst beendet: Späte Ergebnisse dürfen kein Fenster mehr öffnen. */
    private volatile boolean destroyed = false;

    // Auswahl-Menü an der Blase und Auswahlmodus (seit v1.12)
    private View menuView;
    private View selectionView;
    private volatile boolean selecting = false;

    // Auswahl-Modi (seit v1.14): Einzel-Auswahl wie bisher, Sammeln
    // (Mehrfach-Markierung) und Bereich (verschiebbarer Rahmen).
    private static final int MODE_SINGLE = 0;
    private static final int MODE_COLLECT = 1;
    private static final int MODE_FRAME = 2;
    /** Chat übersetzen (seit v2.0): Nachricht antippen, Antwort schreiben. */
    private static final int MODE_CHAT = 3;

    /** Sprachen des Gegenübers, durch Antippen gewechselt. */
    private static final String[] CHAT_LANGUAGES =
            {"es", "ca", "en", "de", "fr", "it", "pt"};
    private static final String PREF_CHAT_LANGUAGE = "chat_language";
    /** Läuft die aktuelle Auswahl für den Chat-Übersetzer? */
    private boolean chatMode = false;
    /** Angefangene Antwort; überlebt Drehen, Zuklappen und Schliessen. */
    private String chatDraft = "";

    // Sitzungs-Zustand der laufenden Auswahl (seit v1.14): die zuletzt
    // gelesenen Elemente (mit Grenzen) — Grundlage der Umfang-Auswahl
    // (±5 / Ab hier / Alles) und des Scroll-Stichs.
    private List<ScreenReader.TextElement> sessionElements;
    /** Paket, aus dessen Fenster die Sitzungs-Elemente gelesen wurden
     *  (seit v1.14.1). Die Bereichs-Auswahl prüft damit beim „OK", ob
     *  das Vordergrund-Fenster noch dasselbe ist — sonst wird nichts
     *  kopiert (Gerätefehler 18.12.2026: Hintergrund-Fenster gelesen). */
    private volatile String sessionSourcePackage;
    /** Festes Ziel-Paket aktiv? Dann ist die Vordergrund-Prüfung aus
     *  (das gesetzte Ziel ist dann ausdrücklich gewollt). */
    private volatile boolean sessionFixedTarget;
    /** Stopp-Schalter und Lauf-Flag des Scroll-Stichs. */
    private volatile boolean stitchStop = false;
    private volatile boolean stitchRunning = false;
    /** Sicherheitsgrenzen des Scroll-Stichs (endlose Feeds). */
    private static final int MAX_STITCH_STEPS = 30;
    private static final int MAX_STITCH_ELEMENTS = 400;
    /** Rahmen mit Scrollen: kleine Schritte, dafür lange Listen. */
    private static final int MAX_FRAME_STEPS = 200;
    private static final int MAX_FRAME_ELEMENTS = 6000;
    /** Wartezeit nach jeder Scroll-Geste, bis neu gelesen wird. */
    private static final long STITCH_SETTLE_MS = 800;

    // Zustand der aktuellen Berührung (Drag / Tipp / langer Druck)
    private float downRawX;
    private float downRawY;
    private int downParamX;
    private int downParamY;
    private boolean dragged;
    private boolean longPressed;
    private long bubbleDownAt;
    private long menuClosedOutsideAt = -1000;

    /** Letzter Platz der kleinen Fenster (-1: noch nie verschoben). */
    private int panelX = -1;
    private int panelY = -1;
    private final Runnable longPressRunnable = () -> {
        if (!dragged) {
            longPressed = true;
            toast(LocaleSupport.wrap(this).getString(R.string.toast_bubble_hidden));
            stopSelf();
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        // Gewählte App-Sprache (LocaleSupport) für Benachrichtigung und
        // Meldungen dieses Dienstes anwenden (String-Ressourcen DE/EN).
        super.attachBaseContext(LocaleSupport.wrap(newBase));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createNotificationChannel();
        try {
            startForegroundWithNotification();
        } catch (RuntimeException e) {
            // Android verweigert den Start (z. B. Neustart im Hintergrund).
            DiagLog.log(this, "Symbol-Start verweigert: " + e);
            stopSelf();
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            // Erlaubnis inzwischen entzogen: beenden statt abstürzen.
            stopSelf();
            return;
        }
        running = true;
        showBubble();
    }

    /**
     * Drehen oder Auf-/Zuklappen: Offene Auswahl und Menü schliessen (ihre
     * Positionen stimmen nicht mehr) und die Blase in den neuen
     * Bildschirm zurückholen. Läuft gerade das automatische
     * Weiterlesen, wird es mit dem bisher Gelesenen beendet.
     */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        removeBubbleMenu();
        if (stitchRunning) {
            stitchStop = true;
        } else if (selecting) {
            closeSelection();
        }
        if (bubbleView != null) {
            clampBubble();
            updateBubbleLayout();
        }
    }

    /** Blase vollständig im sichtbaren Bereich halten. */
    private void clampBubble() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        bubbleParams.x = Math.max(0,
                Math.min(bubbleParams.x, dm.widthPixels - bubbleSizePx));
        bubbleParams.y = Math.max(0,
                Math.min(bubbleParams.y, dm.heightPixels - bubbleSizePx));
    }

    private void updateBubbleLayout() {
        try {
            windowManager.updateViewLayout(bubbleView, bubbleParams);
        } catch (RuntimeException ignored) {
            // Blase wurde gerade entfernt.
        }
    }

    /** Fenster einblenden; ohne Erlaubnis Dienst beenden statt abstürzen. */
    private void addOverlay(View view, WindowManager.LayoutParams params) {
        if (destroyed) {
            return;
        }
        try {
            windowManager.addView(view, params);
        } catch (RuntimeException e) {
            DiagLog.log(this, "Overlay verweigert: " + e);
            stopSelf();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        destroyed = true;
        stitchStop = true;
        mainHandler.removeCallbacks(longPressRunnable);
        removeBubbleMenu();
        closeSelection();
        removeBubble();
        executor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ------------------------------------------------------------------
    // Foreground-Benachrichtigung
    // ------------------------------------------------------------------

    private void createNotificationChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.notification_channel_description));
        nm.createNotificationChannel(channel);
    }

    private void startForegroundWithNotification() {
        Intent stopIntent = new Intent(this, BubbleService.class).setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(this, 0, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(R.string.notification_text))
                .setContentIntent(stopPending)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    // ------------------------------------------------------------------
    // Schwebende Schaltfläche
    // ------------------------------------------------------------------

    private void showBubble() {
        float density = getResources().getDisplayMetrics().density;
        int sizePx = Math.round(56 * density);
        bubbleSizePx = sizePx;

        TextView bubble = new TextView(this);
        bubble.setText(R.string.bubble_label);
        bubble.setTextSize(13);
        bubble.setTextColor(0xFF2B2320);
        bubble.getPaint().setFakeBoldText(true);
        bubble.setGravity(Gravity.CENTER);
        bubble.setBackgroundResource(R.drawable.bubble_background);
        bubble.setElevation(4 * density);

        bubbleParams = new WindowManager.LayoutParams(
                sizePx, sizePx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                // NOT_FOCUSABLE ist Pflicht: Die App darunter behält ihren
                // Fokus, ihr Fenster bleibt das Vordergrund-Fenster.
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        bubbleParams.gravity = Gravity.TOP | Gravity.START;
        bubbleParams.x = Math.round(16 * density);
        bubbleParams.y = Math.round(120 * density);

        bubble.setOnTouchListener(this::onBubbleTouch);
        bubbleView = bubble;
        addOverlay(bubbleView, bubbleParams);
    }

    private void removeBubble() {
        if (bubbleView != null) {
            try {
                windowManager.removeView(bubbleView);
            } catch (Throwable ignored) {
            }
            bubbleView = null;
        }
    }

    private boolean onBubbleTouch(View view, MotionEvent event) {
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                downParamX = bubbleParams.x;
                downParamY = bubbleParams.y;
                dragged = false;
                longPressed = false;
                bubbleDownAt = SystemClock.uptimeMillis();
                mainHandler.postDelayed(longPressRunnable, LONG_PRESS_MS);
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (longPressed || bubbleView == null) {
                    return true;
                }
                float dx = event.getRawX() - downRawX;
                float dy = event.getRawY() - downRawY;
                float threshold = DRAG_THRESHOLD_DP
                        * getResources().getDisplayMetrics().density;
                if (Math.abs(dx) > threshold || Math.abs(dy) > threshold) {
                    dragged = true;
                    mainHandler.removeCallbacks(longPressRunnable);
                }
                if (dragged) {
                    bubbleParams.x = downParamX + Math.round(dx);
                    bubbleParams.y = downParamY + Math.round(dy);
                    clampBubble();
                    updateBubbleLayout();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mainHandler.removeCallbacks(longPressRunnable);
                if (event.getAction() == MotionEvent.ACTION_UP
                        && !dragged && !longPressed) {
                    toggleBubbleMenu();
                }
                return true;
            default:
                return false;
        }
    }

    // ------------------------------------------------------------------
    // Lesevorgang per Antippen („Alles kopieren" im Blasen-Menü)
    // ------------------------------------------------------------------

    /**
     * Ziel-Paket für einen Lesevorgang: das in der App gesetzte feste
     * Ziel, wenn der Fest-Modus aktiv ist; sonst das Paket des
     * aktuellen Vordergrund-Fensters (Auto-Modus) — oder null, wenn
     * gerade keines ermittelt werden kann.
     */
    private String resolveTarget() {
        SharedPreferences prefs =
                getSharedPreferences(ScreenReader.PREFS_NAME, MODE_PRIVATE);
        boolean fixed = prefs.getBoolean(ScreenReader.PREF_USE_FIXED_TARGET, false);
        String fixedTarget = prefs.getString(ScreenReader.PREF_TARGET_PACKAGE, "");
        if (fixed && fixedTarget != null && !fixedTarget.isEmpty()) {
            return fixedTarget;
        }
        return ScreenReader.getForegroundPackage(this);
    }

    private void triggerRead() {
        if (reading) {
            return;
        }
        reading = true;
        executor.execute(() -> {
            // Frisch verpackter Kontext: Toasts und Meldungen folgen der
            // aktuell gewählten Sprache, auch wenn der Dienst schon
            // länger läuft (sein Basis-Kontext stammt vom Dienststart).
            Context ui = LocaleSupport.wrap(this);
            try {
                boolean a11yMode = ScreenReader.effectiveA11yMode(this);
                if (!ScreenReader.isEngineReady(this)) {
                    toastLong(ui.getString(a11yMode
                            ? R.string.toast_bubble_a11y_not_ready
                            : R.string.toast_bubble_shizuku_not_ready));
                    return;
                }
                String target = resolveTarget();
                if (target == null) {
                    toastLong(ui.getString(R.string.toast_bubble_no_foreground));
                    return;
                }
                ScreenReader.ReadResult result = ScreenReader.readText(ui, target);
                List<ScreenReader.TextElement> picture = null;
                try {
                    picture = pictureIfBetter(ui, result.text, screenArea());
                } catch (OcrReader.OcrException e) {
                    toastLong(ui.getString(e.messageRes));
                    return;
                }
                if (picture != null) {
                    copyToClipboard(ui, joinTexts(picture));
                    toastLong(ui.getString(R.string.ocr_copied));
                } else if (result.text != null) {
                    copyToClipboard(ui, result.text);
                    toast(ui.getResources().getQuantityString(
                            R.plurals.bubble_lines_copied,
                            result.lineCount, result.lineCount));
                } else {
                    toastLong(ui.getString(R.string.toast_bubble_text_prefix,
                            firstLine(ui, result.error)));
                }
            } catch (Throwable t) {
                toastLong(ui.getString(R.string.toast_bubble_error, t.getMessage()));
            } finally {
                reading = false;
            }
        });
    }

    /**
     * Text in die Zwischenablage legen, als letztes Ergebnis merken
     * und in den Kopier-Verlauf eintragen (seit v1.14 — alle Kopier-
     * Wege der Blase laufen über diese eine Stelle).
     */
    private void copyToClipboard(Context ui, String text) {
        Clips.copyScreenText(ui, text, true);
    }

    // ------------------------------------------------------------------
    // Auswahl-Menü an der Blase (seit v1.12)
    // ------------------------------------------------------------------

    /** Antippen der Blase: Menü öffnen bzw. wieder schliessen. */
    private void toggleBubbleMenu() {
        if (selecting) {
            return;
        }
        if (Math.abs(menuClosedOutsideAt - bubbleDownAt) < 80) {
            // Derselbe Tipp hat das Menü gerade geschlossen.
            return;
        }
        if (menuView != null) {
            removeBubbleMenu();
        } else {
            showBubbleMenu();
        }
    }

    private void showBubbleMenu() {
        float density = getResources().getDisplayMetrics().density;
        int pad = Math.round(8 * density);
        int buttonHeight = Math.round(52 * density);
        int gap = Math.round(4 * density);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundResource(R.drawable.block_background);
        panel.setPadding(pad, pad, pad, pad);
        // Tipp neben das Menü: Menü weg, der Tipp erreicht die App.
        panel.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_OUTSIDE) {
                menuClosedOutsideAt = SystemClock.uptimeMillis();
                removeBubbleMenu();
            }
            return false;
        });

        Button copyAll = makeMenuButton(R.string.menu_copy_all, v -> {
            removeBubbleMenu();
            triggerRead();
        });
        Button pickPiece = makeMenuButton(R.string.menu_pick_piece, v -> {
            removeBubbleMenu();
            startSelection(MODE_SINGLE);
        });
        Button collectPieces = makeMenuButton(R.string.menu_collect_pieces, v -> {
            removeBubbleMenu();
            startSelection(MODE_COLLECT);
        });
        Button pickFrame = makeMenuButton(R.string.menu_pick_frame, v -> {
            removeBubbleMenu();
            startSelection(MODE_FRAME);
        });
        Button chat = makeMenuButton(R.string.menu_chat, v -> {
            removeBubbleMenu();
            startSelection(MODE_CHAT);
        });
        int width = Math.round(280 * density);
        panel.addView(buttonRow(copyAll, pickPiece, gap),
                new LinearLayout.LayoutParams(width, buttonHeight));
        panel.addView(buttonRow(pickFrame, collectPieces, gap),
                new LinearLayout.LayoutParams(width, buttonHeight));
        panel.addView(chat, new LinearLayout.LayoutParams(width, buttonHeight));

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                // NOT_FOCUSABLE wie bei der Blase: Die App darunter
                // behält Fokus und Vordergrund.
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        // Standard: direkt unter der Blase; das Nachjustieren unten
        // klemmt das Menü an die Bildschirmränder.
        params.x = bubbleParams.x;
        params.y = bubbleParams.y + bubbleSizePx + gap;

        menuView = panel;
        addOverlay(panel, params);
        panel.post(() -> clampMenuPosition(panel, params));
    }

    private LinearLayout.LayoutParams menuButtonParams(int height, int bottomGap) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height);
        params.bottomMargin = bottomGap;
        return params;
    }

    private Button makeMenuButton(int textRes, View.OnClickListener listener) {
        Button button = new Button(this);
        if (textRes != 0) {
            button.setText(textRes);
        }
        button.setTextSize(15);
        button.setBackgroundTintList(
                ColorStateList.valueOf(getColor(R.color.accent_coral)));
        button.setTextColor(getColor(R.color.on_accent));
        button.setOnClickListener(listener);
        return button;
    }

    /** Menü an die Bildschirmränder klemmen; notfalls über der Blase zeigen. */
    private void clampMenuPosition(View panel, WindowManager.LayoutParams params) {
        if (menuView != panel) {
            return;
        }
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        int width = panel.getWidth();
        int height = panel.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        int x = Math.max(0, Math.min(params.x, screenWidth - width));
        int y = params.y;
        if (y + height > screenHeight) {
            // Unter der Blase ist kein Platz: Menü oberhalb aufklappen.
            y = Math.max(0, bubbleParams.y - height
                    - Math.round(4 * getResources().getDisplayMetrics().density));
        }
        if (x != params.x || y != params.y) {
            params.x = x;
            params.y = y;
            try {
                windowManager.updateViewLayout(panel, params);
            } catch (Throwable ignored) {
            }
        }
    }

    private void removeBubbleMenu() {
        if (menuView != null) {
            try {
                windowManager.removeView(menuView);
            } catch (Throwable ignored) {
            }
            menuView = null;
        }
    }

    // ------------------------------------------------------------------
    // Auswahlmodus „Stück wählen" (seit v1.12)
    // ------------------------------------------------------------------

    /**
     * Ablauf: Engine und Ziel wie beim normalen Lesen bestimmen, dann
     * die Textelemente des Vordergrund-Fensters MIT Grenzen lesen.
     * Hat mindestens ein Element brauchbare Grenzen, startet das
     * Markierungs-Overlay (im Rahmen-Modus: der Auswahl-Rahmen);
     * sonst die Auswahlliste (Fallback; im Rahmen-Modus geht ohne
     * Grenzen nichts). Der Modus (Einzeln / Sammeln / Rahmen) kommt
     * aus dem Blasen-Menü.
     */
    private void startSelection(int mode) {
        if (reading || selecting) {
            return;
        }
        if (mode == MODE_FRAME) {
            startFrameSelection();
            return;
        }
        reading = true;
        executor.execute(() -> {
            Context ui = LocaleSupport.wrap(this);
            try {
                boolean a11yMode = ScreenReader.effectiveA11yMode(this);
                if (!ScreenReader.isEngineReady(this)) {
                    toastLong(ui.getString(a11yMode
                            ? R.string.toast_bubble_a11y_not_ready
                            : R.string.toast_bubble_shizuku_not_ready));
                    return;
                }
                String target = resolveTarget();
                if (target == null) {
                    toastLong(ui.getString(R.string.toast_bubble_no_foreground));
                    return;
                }
                ScreenReader.ElementsResult result =
                        ScreenReader.readElements(ui, target);
                boolean picture = false;
                try {
                    List<ScreenReader.TextElement> lines = pictureIfBetter(ui,
                            result.elements == null ? null : joinTexts(result.elements),
                            screenArea());
                    if (lines != null) {
                        picture = true;
                        result = ScreenReader.ElementsResult.success(lines, screenArea(),
                                result.sourcePackage != null
                                        ? result.sourcePackage : target);
                    }
                } catch (OcrReader.OcrException e) {
                    toastLong(ui.getString(e.messageRes));
                    return;
                }
                if (result.elements == null) {
                    toastLong(ui.getString(R.string.toast_bubble_text_prefix,
                            firstLine(ui, result.error)));
                    return;
                }
                if (result.elements.isEmpty()) {
                    toastLong(ui.getString(R.string.toast_no_elements));
                    return;
                }
                List<ScreenReader.TextElement> bounded = new ArrayList<>();
                for (ScreenReader.TextElement element : result.elements) {
                    if (element.hasBounds()) {
                        bounded.add(element);
                    }
                }
                List<ScreenReader.TextElement> all = result.elements;
                Rect rootBounds = result.rootBounds;
                String sourcePackage = result.sourcePackage;
                SharedPreferences prefs =
                        getSharedPreferences(ScreenReader.PREFS_NAME, MODE_PRIVATE);
                boolean fixedTargetActive = prefs.getBoolean(
                        ScreenReader.PREF_USE_FIXED_TARGET, false)
                        && prefs.getString(ScreenReader.PREF_TARGET_PACKAGE, "") != null
                        && !prefs.getString(ScreenReader.PREF_TARGET_PACKAGE, "").isEmpty();
                boolean pictureUsed = picture;
                mainHandler.post(() -> {
                    if (destroyed) {
                        return;
                    }
                    fromPicture = pictureUsed;
                    if (pictureUsed) {
                        toastLong(ui.getString(R.string.ocr_note));
                    }
                    sessionSourcePackage = sourcePackage;
                    sessionFixedTarget = fixedTargetActive;
                    chatMode = mode == MODE_CHAT;
                    if (!bounded.isEmpty()) {
                        sessionElements = bounded;
                        showSelectionOverlay(bounded, rootBounds,
                                mode == MODE_COLLECT, sourcePackage);
                    } else {
                        // Listen-Fallback: Die Umfang-Auswahl arbeitet
                        // auf der gezeigten Liste (ohne Grenzen).
                        sessionElements = all;
                        showSelectionList(all, mode == MODE_COLLECT);
                    }
                });
            } catch (Throwable t) {
                toastLong(ui.getString(R.string.toast_bubble_error, t.getMessage()));
            } finally {
                reading = false;
            }
        });
    }

    // ------------------------------------------------------------------
    // Zweiter Weg: vom Bild lesen (seit v2.1)
    // ------------------------------------------------------------------

    /** Stammt die laufende Auswahl vom Bild? Dann am Ende darauf hinweisen. */
    private volatile boolean fromPicture = false;

    /** Ganzer Bildschirm unterhalb der Statusleiste. */
    private Rect screenArea() {
        DisplayMetrics real = new DisplayMetrics();
        windowManager.getDefaultDisplay().getRealMetrics(real);
        return new Rect(0, statusBarHeightPx(), real.widthPixels, real.heightPixels);
    }

    /** Eigene Fenster kurz ausblenden, aufnehmen, erkennen. Nur auf dem Executor. */
    private List<ScreenReader.TextElement> readPicture(Context ui, Rect area)
            throws OcrReader.OcrException {
        View[] hidden = {bubbleView, selectionView};
        int[] before = new int[hidden.length];
        runOnMain(() -> {
            for (int i = 0; i < hidden.length; i++) {
                if (hidden[i] != null) {
                    before[i] = hidden[i].getVisibility();
                    hidden[i].setVisibility(View.INVISIBLE);
                }
            }
        });
        android.graphics.Bitmap screen;
        try {
            sleepQuiet(350);
            screen = OcrReader.capture(this);
        } finally {
            runOnMain(() -> {
                for (int i = 0; i < hidden.length; i++) {
                    if (hidden[i] != null && hidden[i].getVisibility() != before[i]) {
                        hidden[i].setVisibility(before[i]);
                    }
                }
            });
        }
        long start = SystemClock.uptimeMillis();
        List<ScreenReader.TextElement> lines =
                OcrReader.recognize(ui, screen, area);
        DiagLog.log(this, "Vom Bild gelesen: Zeilen=" + lines.size() + " Dauer="
                + (SystemClock.uptimeMillis() - start) + " ms Ausschnitt="
                + area.toShortString());
        return lines;
    }

    private void runOnMain(Runnable action) {
        java.util.concurrent.CountDownLatch done =
                new java.util.concurrent.CountDownLatch(1);
        mainHandler.post(() -> {
            try {
                action.run();
            } finally {
                done.countDown();
            }
        });
        try {
            done.await(2, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Weg 2, falls Weg 1 nichts Brauchbares geliefert hat. Liefert die
     * Zeilen vom Bild oder null, wenn der echte Text besser ist.
     */
    private List<ScreenReader.TextElement> pictureIfBetter(
            Context ui, String realText, Rect area) throws OcrReader.OcrException {
        int letters = TextLogic.letterCount(realText);
        float density = getResources().getDisplayMetrics().density;
        float areaDp2 = area.width() / density * (area.height() / density);
        if (!TextLogic.isSparse(letters, areaDp2)) {
            return null;
        }
        try {
            List<ScreenReader.TextElement> lines = readPicture(ui, area);
            return TextLogic.pictureWins(letters, TextLogic.letterCount(joinTexts(lines)))
                    ? lines : null;
        } catch (OcrReader.OcrException e) {
            if (letters == 0) {
                throw e;
            }
            return null;
        }
    }

    private static String joinTexts(List<ScreenReader.TextElement> elements) {
        StringBuilder sb = new StringBuilder();
        for (ScreenReader.TextElement element : elements) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(element.text);
        }
        return sb.toString();
    }

    /** Ergebnis des Lesens, das neben dem schon sichtbaren Rahmen läuft. */
    private static final class FrameRead {
        volatile List<ScreenReader.TextElement> elements;
        volatile String error;
        volatile String sourcePackage;
    }

    /**
     * Rahmen-Auswahl: Der Rahmen erscheint sofort, gelesen wird
     * daneben. „OK" läuft auf demselben Arbeits-Faden und wartet damit
     * von selbst, bis das Lesen fertig ist.
     */
    private void startFrameSelection() {
        Context ui = LocaleSupport.wrap(this);
        if (!ScreenReader.isEngineReady(this)) {
            toastLong(ui.getString(ScreenReader.isA11yMode(this)
                    ? R.string.toast_bubble_a11y_not_ready
                    : R.string.toast_bubble_shizuku_not_ready));
            return;
        }
        SharedPreferences prefs =
                getSharedPreferences(ScreenReader.PREFS_NAME, MODE_PRIVATE);
        String fixed = prefs.getString(ScreenReader.PREF_TARGET_PACKAGE, "");
        sessionFixedTarget = prefs.getBoolean(ScreenReader.PREF_USE_FIXED_TARGET, false)
                && fixed != null && !fixed.isEmpty();
        chatMode = false;
        fromPicture = false;
        FrameRead read = new FrameRead();
        reading = true;
        executor.execute(() -> {
            try {
                String target = resolveTarget();
                if (target == null) {
                    read.error = ui.getString(R.string.toast_bubble_no_foreground);
                    return;
                }
                ScreenReader.ElementsResult result =
                        ScreenReader.readElements(ui, target);
                if (result.elements == null) {
                    read.error = ui.getString(R.string.toast_bubble_text_prefix,
                            firstLine(ui, result.error));
                    return;
                }
                read.sourcePackage = result.sourcePackage;
                read.elements = result.elements;
                DiagLog.log(this, "Rahmen: Elemente=" + result.elements.size()
                        + " Quelle=" + result.sourcePackage + " Wurzel="
                        + (result.rootBounds != null
                        ? result.rootBounds.toShortString() : "null"));
            } catch (Throwable t) {
                read.error = ui.getString(R.string.toast_bubble_error, t.getMessage());
            } finally {
                reading = false;
            }
        });
        showFrameOverlay(read);
    }

    /**
     * Markierungs-Overlay: Vollbild-Fenster mit den Rechtecken der
     * Elemente plus einer Hinweisleiste oben (Hinweis + Abbrechen).
     * Das Fenster ist NOT_FOCUSABLE — die App darunter behält ihren
     * Fokus — und wird per FLAG_LAYOUT_IN_SCREEN an der Bildschirm-
     * Ecke (0,0) angefordert. Ob es dort auch wirklich liegt, hängt
     * am Gerät (auf echter Hardware sass es versetzt, in Redroid
     * nicht); die {@link SelectionOverlayView} misst ihre echte
     * Position deshalb selbst und rechnet die Element-Grenzen um.
     * Zur Beweissicherung werden der gemessene Versatz, die
     * Wurzelgrenzen des gelesenen Fensters und die Anzeigegrösse ins
     * Diagnose-Protokoll geschrieben.
     */
    private void showSelectionOverlay(List<ScreenReader.TextElement> elements,
                                      Rect rootBounds, boolean collect,
                                      String sourcePackage) {
        selecting = true;
        if (bubbleView != null) {
            bubbleView.setVisibility(View.INVISIBLE);
        }
        float density = getResources().getDisplayMetrics().density;

        FrameLayout container = new FrameLayout(this);
        SelectionOverlayView marks = new SelectionOverlayView(this);
        marks.setElements(elements);
        marks.setCollectMode(collect);
        marks.setOnPickListener(this::onElementPicked);
        // Wischen oder daneben tippen heisst: CST soll aus dem Weg.
        marks.setOnDismissListener(this::closeSelection);
        container.addView(marks, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundResource(R.drawable.block_background);
        int pad = Math.round(8 * density);
        bar.setPadding(pad, pad, pad, pad);

        TextView hint = new TextView(this);
        hint.setText(collect ? R.string.selection_hint_collect
                : chatMode ? R.string.selection_hint_chat : R.string.selection_hint);
        hint.setTextSize(14);
        hint.setTextColor(getColor(R.color.ink));
        bar.addView(hint, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (collect) {
            // Sammel-Leiste: „Kopieren (n)" zählt live mit und ist erst
            // ab dem ersten gesammelten Stück aktiv.
            Button copyCollected = makeMenuButton(0, null);
            copyCollected.setText(getString(R.string.collect_copy, 0));
            copyCollected.setEnabled(false);
            copyCollected.setOnClickListener(
                    v -> copyCollectedPieces(marks.getPicked()));
            marks.setOnToggleListener((element, nowPicked, count) -> {
                copyCollected.setText(getString(R.string.collect_copy, count));
                copyCollected.setEnabled(count > 0);
            });
            LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Math.round(44 * density));
            copyParams.rightMargin = Math.round(6 * density);
            bar.addView(copyCollected, copyParams);
        }

        if (chatMode) {
            // Ohne Nachricht gleich selbst schreiben.
            Button writeOnly = makeMenuButton(R.string.chat_write_only,
                    v -> showChatWindow(null));
            LinearLayout.LayoutParams writeParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Math.round(44 * density));
            writeParams.rightMargin = Math.round(6 * density);
            bar.addView(writeOnly, writeParams);
        }
        Button cancel = makeMenuButton(R.string.menu_cancel, v -> closeSelection());
        bar.addView(cancel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Math.round(44 * density)));

        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        barParams.topMargin = statusBarHeightPx();
        container.addView(bar, barParams);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 0;
        params.y = 0;

        selectionView = container;
        addOverlay(selectionView, params);

        // Diagnose (v1.13-Korrektur Rahmenversatz): gemessenen Fenster-
        // Versatz der Markierungs-Ansicht, Wurzelgrenzen des gelesenen
        // Fensters und Anzeigegrösse protokollieren, sobald die Ansicht
        // angehängt und vermessen ist. Damit lässt sich auf echter
        // Hardware ablesen, in welchem Koordinatenraum die Knoten-
        // grenzen liegen und ob die Umrechnung greift.
        marks.post(() -> {
            int[] origin = marks.screenOrigin();
            DisplayMetrics dm = getResources().getDisplayMetrics();
            String first = elements.isEmpty() || elements.get(0).bounds == null
                    ? "null" : elements.get(0).bounds.toShortString();
            DiagLog.log(this, "Auswahl-Overlay: Versatz=" + origin[0] + "," + origin[1]
                    + " Wurzel=" + (rootBounds != null ? rootBounds.toShortString() : "null")
                    + " Anzeige=" + dm.widthPixels + "x" + dm.heightPixels
                    + " Elemente=" + elements.size()
                    + " Quelle=" + sourcePackage
                    + " ErstesElement=" + first);
        });
    }

    /**
     * Bereichs-Auswahl (seit v1.14): Vollbild-Overlay mit dem
     * Auswahl-Rahmen ({@link FrameSelectionView}), den der Nutzer
     * selbst aufzieht und danach feinzieht/verschiebt, plus einer
     * Leiste oben (Hinweis, OK, Abbrechen). „OK" sammelt alle
     * Elemente, deren Grenzen den Rahmen schneiden, sortiert sie in
     * Leserichtung und kopiert sie am Stück. Das Fenster ist
     * NOT_FOCUSABLE wie das Markierungs-Overlay.
     */
    private void showFrameOverlay(FrameRead read) {
        selecting = true;
        if (bubbleView != null) {
            bubbleView.setVisibility(View.INVISIBLE);
        }
        float density = getResources().getDisplayMetrics().density;

        FrameLayout container = new FrameLayout(this);
        FrameSelectionView frameView = new FrameSelectionView(this);
        frameView.setOnDismissListener(this::closeSelection);
        container.addView(frameView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundResource(R.drawable.block_background);
        int pad = Math.round(8 * density);
        bar.setPadding(pad, pad, pad, pad);

        TextView hint = new TextView(this);
        hint.setText(R.string.frame_hint);
        hint.setTextSize(14);
        hint.setTextColor(getColor(R.color.ink));
        bar.addView(hint, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button ok = makeMenuButton(R.string.frame_ok, null);
        ok.setOnClickListener(v -> {
            Context ui = LocaleSupport.wrap(this);
            if (!frameView.hasFrame()) {
                // Noch kein Rechteck aufgezogen: Hinweis statt Kopie.
                toastLong(ui.getString(R.string.frame_hint));
                return;
            }
            // Fenster-Gegenprobe (seit v1.14.1): Die Elemente wurden
            // beim Start der Auswahl gelesen. Bevor kopiert wird, wird
            // auf dem Executor (Shell-Arbeit nie auf dem Hauptfaden —
            // Freeze-Lektion v1.13) frisch geprüft, ob das
            // Vordergrund-Fenster noch das gelesene ist. Ist es ein
            // anderes, wird NICHT kopiert, sondern abgebrochen —
            // genau der Gerätefehler vom 18.12.2026 (Rahmen über dem
            // Installer, kopiert wurde der Vivaldi-Baum dahinter).
            // Bei festem Ziel-Paket entfällt die Probe (gewollt).
            Rect frame = frameView.frameOnScreen();
            boolean fixedTarget = sessionFixedTarget;
            if (destroyed) {
                return;
            }
            ok.setEnabled(false);
            executor.execute(() -> {
                List<ScreenReader.TextElement> snapshot = read.elements;
                String readPackage = read.sourcePackage;
                if (!fixedTarget && readPackage != null) {
                    String nowPackage = null;
                    try {
                        nowPackage = ScreenReader.getForegroundPackage(this);
                    } catch (Throwable ignored) {
                    }
                    if (nowPackage != null && !nowPackage.equals(readPackage)
                            && !ScreenReader.isForeground(this, readPackage)) {
                        DiagLog.log(this, "Bereichs-Auswahl abgebrochen: "
                                + "Fensterwechsel " + readPackage + " -> " + nowPackage);
                        mainHandler.post(() -> {
                            toastLong(ui.getString(R.string.toast_window_changed));
                            closeSelection();
                        });
                        return;
                    }
                }
                List<ScreenReader.TextElement> inside = new ArrayList<>();
                for (ScreenReader.TextElement element : snapshot == null
                        ? new ArrayList<ScreenReader.TextElement>() : snapshot) {
                    if (element.hasBounds() && Rect.intersects(element.bounds, frame)) {
                        inside.add(element);
                    }
                }
                try {
                    List<ScreenReader.TextElement> picture =
                            pictureIfBetter(ui, joinTexts(inside), frame);
                    if (picture != null) {
                        String seen = joinTexts(picture);
                        mainHandler.post(() -> {
                            fromPicture = true;
                            copyAndClose(ui, seen);
                        });
                        return;
                    }
                } catch (OcrReader.OcrException e) {
                    mainHandler.post(() -> {
                        toastLong(ui.getString(e.messageRes));
                        closeSelection();
                    });
                    return;
                }
                if (inside.isEmpty()) {
                    mainHandler.post(() -> {
                        ok.setEnabled(true);
                        toastLong(ui.getString(R.string.toast_no_text_in_frame));
                    });
                    return;
                }
                List<ScreenReader.TextElement> ordered =
                        ScreenReader.sortReadingOrder(inside);
                StringBuilder sb = new StringBuilder();
                for (ScreenReader.TextElement element : ordered) {
                    if (sb.length() > 0) {
                        sb.append('\n');
                    }
                    sb.append(element.text);
                }
                String text = sb.toString();
                DiagLog.log(this, "Bereichs-Auswahl: Rahmen=" + frame.toShortString()
                        + " Elemente=" + ordered.size()
                        + " Quelle=" + readPackage);
                mainHandler.post(() -> copyAndClose(ui, text));
            });
        });
        LinearLayout.LayoutParams okParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Math.round(44 * density));
        okParams.rightMargin = Math.round(6 * density);
        // OK wirkt erst, wenn ein Rechteck aufgezogen ist (bis dahin
        // abgesetzt dargestellt; der Klick zeigt dann den Hinweis).
        ok.setAlpha(0.45f);
        bar.addView(ok, okParams);

        Button scroll = makeMenuButton(R.string.frame_scroll, v -> {
            if (!frameView.hasFrame()) {
                toastLong(LocaleSupport.wrap(this).getString(R.string.frame_hint));
                return;
            }
            runFrameStitch(read, frameView.frameOnScreen());
        });
        scroll.setAlpha(0.45f);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Math.round(44 * density));
        scrollParams.rightMargin = Math.round(6 * density);
        bar.addView(scroll, scrollParams);
        frameView.setOnFrameStateListener(() -> {
            ok.setAlpha(1f);
            scroll.setAlpha(1f);
        });

        Button cancel = makeMenuButton(R.string.menu_cancel, v -> closeSelection());
        bar.addView(cancel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Math.round(44 * density)));

        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        barParams.topMargin = statusBarHeightPx();
        container.addView(bar, barParams);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 0;
        params.y = 0;

        selectionView = container;
        addOverlay(selectionView, params);
    }

    /**
     * Fallback ohne Grenzen: Auswahlliste der Texte in der Reihenfolge,
     * in der die Lese-Logik sie geliefert hat (Dokumentreihenfolge des
     * Fensterbaums, also von oben nach unten). Antippen öffnet die
     * Feinauswahl-Ansicht für diesen Text; Antippen ausserhalb der
     * Tafel oder „Abbrechen" beendet ohne zu kopieren.
     */
    private void showSelectionList(List<ScreenReader.TextElement> elements,
                                   boolean collect) {
        selecting = true;
        if (bubbleView != null) {
            bubbleView.setVisibility(View.INVISIBLE);
        }
        float density = getResources().getDisplayMetrics().density;
        int screenHeight = getResources().getDisplayMetrics().heightPixels;

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        List<String> texts = new ArrayList<>();
        for (ScreenReader.TextElement element : elements) {
            texts.add(element.text);
        }
        ListView list = new ListView(this);
        if (collect) {
            // Sammel-Modus ohne Grenzen: Mehrfachauswahl mit Häkchen;
            // die Tipp-Reihenfolge führt eine eigene Liste (die
            // ListView kennt nur den Häkchen-Zustand, nicht die Folge).
            list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
            list.setAdapter(new ArrayAdapter<>(this,
                    android.R.layout.simple_list_item_multiple_choice, texts));
            List<ScreenReader.TextElement> ordered = new ArrayList<>();
            Button copyCollected = makeMenuButton(0, null);
            copyCollected.setText(getString(R.string.collect_copy, 0));
            copyCollected.setEnabled(false);
            copyCollected.setOnClickListener(v -> copyCollectedPieces(ordered));
            list.setOnItemClickListener((parent, view, position, id) -> {
                ScreenReader.TextElement element = elements.get(position);
                if (list.isItemChecked(position)) {
                    if (!ordered.contains(element)) {
                        ordered.add(element);
                    }
                } else {
                    ordered.remove(element);
                }
                copyCollected.setText(
                        getString(R.string.collect_copy, ordered.size()));
                copyCollected.setEnabled(!ordered.isEmpty());
            });
            panel.addView(list, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Math.round(48 * density));
            copyParams.topMargin = Math.round(6 * density);
            panel.addView(copyCollected, copyParams);
        } else {
            list.setAdapter(new ArrayAdapter<>(this,
                    android.R.layout.simple_list_item_1, texts));
            list.setOnItemClickListener((parent, view, position, id) ->
                    onElementPicked(elements.get(position)));
            panel.addView(list, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        panel.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(screenHeight * 0.4f)));
        showPanel(panel, getString(collect ? R.string.collect_title
                : R.string.selection_list_title), false);
    }

    /**
     * Element angetippt (Markierungs-Overlay oder Fallback-Liste):
     * Seit v1.13 wird nicht mehr sofort kopiert — stattdessen öffnet
     * sich die Feinauswahl-Ansicht mit dem Elementtext, in der der
     * Nutzer die Markierung noch zurechtschneiden kann. Seit v1.14
     * steht davor die Umfang-Auswahl: „Nur dies" führt wie bisher in
     * die Feinauswahl, die anderen Umfänge erweitern den Text vorher
     * (±5 Elemente im gelesenen Baum bzw. per Scroll-Stich darüber
     * hinaus) und landen dann mit dem erweiterten Text dort.
     */
    private void onElementPicked(ScreenReader.TextElement element) {
        if (chatMode) {
            showChatWindow(element.text);
        } else {
            showScopePanel(element);
        }
    }

    // ------------------------------------------------------------------
    // Chat übersetzen (seit v2.0)
    // ------------------------------------------------------------------

    private String chatLanguage(String mine) {
        String saved = getSharedPreferences(ScreenReader.PREFS_NAME, MODE_PRIVATE)
                .getString(PREF_CHAT_LANGUAGE, "es");
        return saved.equals(mine) ? nextChatLanguage(saved, mine) : saved;
    }

    private static String nextChatLanguage(String current, String mine) {
        int index = java.util.Arrays.asList(CHAT_LANGUAGES).indexOf(current);
        String next;
        do {
            index = (index + 1) % CHAT_LANGUAGES.length;
            next = CHAT_LANGUAGES[index];
        } while (next.equals(mine));
        return next;
    }

    private static String languageName(String code, String displayLanguage) {
        return new java.util.Locale(code).getDisplayLanguage(
                new java.util.Locale(displayLanguage));
    }

    /**
     * Das Übersetzungsfenster: oben die Nachricht des Gegenübers in der
     * eigenen Sprache, darunter das Feld für die eigene Antwort. Die
     * Antwort wird übersetzt gezeigt und erst auf „Einfügen" in das
     * Nachrichtenfeld der App darunter gesetzt. Abgeschickt wird nie —
     * das tut der Nutzer selbst.
     *
     * @param message Nachricht des Gegenübers oder null (nur schreiben)
     */
    private void showChatWindow(String message) {
        removeSelectionView();
        Context ui = LocaleSupport.wrap(this);
        if (!ChatTranslator.isInstalled(this)) {
            showChatSetup(ui);
            return;
        }
        String mine = LocaleSupport.effectiveLanguage(this);
        String theirs = chatLanguage(mine);
        float density = getResources().getDisplayMetrics().density;
        int gap = Math.round(4 * density);
        int buttonHeight = Math.round(46 * density);

        LinearLayout panel = chatPanel();
        Button language = makeMenuButton(0, v -> {
            getSharedPreferences(ScreenReader.PREFS_NAME, MODE_PRIVATE).edit()
                    .putString(PREF_CHAT_LANGUAGE, nextChatLanguage(theirs, mine))
                    .apply();
            showChatWindow(message);
        });
        language.setText(ui.getString(R.string.chat_language,
                languageName(theirs, mine)));
        panel.addView(language, menuButtonParams(buttonHeight, gap));

        TextView incoming = null;
        if (message != null) {
            incoming = chatText(density);
            incoming.setText(R.string.chat_working);
            panel.addView(incoming, chatTextParams(gap));
        }

        EditText answer = new EditText(this);
        answer.setHint(ui.getString(R.string.chat_answer_hint,
                languageName(mine, mine)));
        answer.setText(chatDraft);
        answer.setSelection(answer.length());
        answer.setTextSize(16);
        answer.setTextColor(getColor(R.color.ink));
        answer.setHintTextColor(getColor(R.color.ink_soft));
        answer.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        answer.setMaxLines(4);
        panel.addView(answer, chatTextParams(gap));

        TextView outgoing = chatText(density);
        outgoing.setVisibility(View.GONE);
        panel.addView(outgoing, chatTextParams(gap));

        // Fertige Übersetzung; null, solange sie nicht zur Antwort passt.
        String[] ready = {null};
        Button insert = makeMenuButton(R.string.chat_insert, v -> {
            if (ready[0] != null) {
                insertChatAnswer(ui, ready[0]);
            }
        });
        insert.setEnabled(false);
        Button translate = makeMenuButton(0, null);
        translate.setText(ui.getString(R.string.chat_translate_to,
                languageName(theirs, mine)));
        translate.setOnClickListener(v -> {
            String source = answer.getText().toString().trim();
            if (source.isEmpty()) {
                return;
            }
            translate.setEnabled(false);
            outgoing.setVisibility(View.VISIBLE);
            outgoing.setText(R.string.chat_working);
            ChatTranslator.translate(this, source, mine, theirs,
                    new ChatTranslator.Callback() {
                        @Override
                        public void onTranslated(String text) {
                            translate.setEnabled(true);
                            if (!source.equals(answer.getText().toString().trim())) {
                                // Inzwischen weitergeschrieben: veraltet.
                                outgoing.setVisibility(View.GONE);
                                return;
                            }
                            outgoing.setText(text);
                            ready[0] = text;
                            insert.setEnabled(true);
                        }

                        @Override
                        public void onFailed(String detail) {
                            translate.setEnabled(true);
                            outgoing.setText(chatError(ui, detail));
                        }
                    });
        });
        answer.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                chatDraft = s.toString();
                ready[0] = null;
                insert.setEnabled(false);
                if (translate.isEnabled()) {
                    outgoing.setVisibility(View.GONE);
                }
            }
        });
        panel.addView(buttonRow(translate, insert, gap),
                menuButtonParams(buttonHeight, 0));
        showPanel(panel, getString(R.string.menu_chat), true);

        if (incoming != null) {
            TextView target = incoming;
            ChatTranslator.translate(this, message, theirs, mine,
                    new ChatTranslator.Callback() {
                        @Override
                        public void onTranslated(String text) {
                            target.setText(text);
                        }

                        @Override
                        public void onFailed(String detail) {
                            target.setText(chatError(ui, detail));
                        }
                    });
        }
    }

    /** Einmalige Einrichtung: Die freie Übersetzer-App fehlt noch. */
    private void showChatSetup(Context ui) {
        float density = getResources().getDisplayMetrics().density;
        int buttonHeight = Math.round(46 * density);
        LinearLayout panel = chatPanel();
        TextView text = chatText(density);
        text.setText(ui.getString(R.string.chat_setup));
        panel.addView(text, chatTextParams(Math.round(8 * density)));
        panel.addView(makeMenuButton(R.string.chat_setup_open, v -> {
            closeSelection();
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(
                        "https://f-droid.org/packages/" + ChatTranslator.APP_PACKAGE + "/"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException e) {
                toastLong(ui.getString(R.string.translate_no_app));
            }
        }), menuButtonParams(buttonHeight, Math.round(4 * density)));
        showPanel(panel, getString(R.string.menu_chat), true);
    }

    private static String chatError(Context ui, String detail) {
        return ui.getString(R.string.chat_failed)
                + (detail != null ? "\n(" + detail + ")" : "");
    }

    private LinearLayout chatPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        return panel;
    }

    private TextView chatText(float density) {
        int pad = Math.round(8 * density);
        TextView view = new TextView(this);
        view.setTextSize(16);
        view.setTextColor(getColor(R.color.ink));
        view.setBackgroundColor(getColor(R.color.paper_cream));
        view.setPadding(pad, pad, pad, pad);
        view.setMaxHeight(Math.round(
                getResources().getDisplayMetrics().heightPixels * 0.18f));
        view.setMovementMethod(
                android.text.method.ScrollingMovementMethod.getInstance());
        return view;
    }

    private static LinearLayout.LayoutParams chatTextParams(int gap) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = gap;
        return params;
    }

    /**
     * Kleines Fenster (seit v2.0) für alle Tafeln: nur so gross wie sein
     * Inhalt, an der Titelzeile verschiebbar, mit ✕ oder der Zurück-Taste
     * zu schliessen. Alles daneben bleibt bedienbar — vorher lag über
     * dem ganzen Bildschirm eine dunkle Fläche, die alles blockierte.
     *
     * @param typing true: Fenster mit Texteingabe, bleibt stehen;
     *               false: schliesst bei einem Tipp daneben
     */
    private void showPanel(View content, String title, boolean typing) {
        selecting = true;
        if (bubbleView != null) {
            bubbleView.setVisibility(View.INVISIBLE);
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int pad = Math.round(8 * dm.density);
        int headerHeight = Math.round(40 * dm.density);
        int width = Math.min(Math.round(dm.widthPixels * 0.92f),
                Math.round(420 * dm.density));

        LinearLayout frame = new LinearLayout(this) {
            @Override
            public boolean dispatchKeyEvent(android.view.KeyEvent event) {
                if (event.getKeyCode() == android.view.KeyEvent.KEYCODE_BACK) {
                    if (event.getAction() == android.view.KeyEvent.ACTION_UP) {
                        closeSelection();
                    }
                    return true;
                }
                return super.dispatchKeyEvent(event);
            }
        };
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setBackgroundResource(R.drawable.block_background);
        frame.setPadding(pad, 0, pad, pad);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = new TextView(this);
        label.setText("⠿  " + title);
        label.setTextSize(15);
        label.setSingleLine(true);
        label.getPaint().setFakeBoldText(true);
        label.setTextColor(getColor(R.color.ink));
        label.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label, new LinearLayout.LayoutParams(0, headerHeight, 1f));
        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextSize(20);
        close.setGravity(Gravity.CENTER);
        close.setTextColor(getColor(R.color.ink));
        close.setContentDescription(getString(R.string.fine_close));
        close.setOnClickListener(v -> closeSelection());
        header.addView(close, new LinearLayout.LayoutParams(
                Math.round(48 * dm.density), headerHeight));
        frame.addView(header);
        android.widget.ScrollView scroll = null;
        if (typing) {
            scroll = new android.widget.ScrollView(this);
            scroll.addView(content);
        }
        frame.addView(scroll != null ? scroll : content);

        int flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | (typing ? WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                : WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                width, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                flags, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        // Oben beginnen, damit unten Platz für die Tastatur bleibt.
        int top = statusBarHeightPx();
        params.x = panelX < 0 ? (dm.widthPixels - width) / 2
                : Math.max(0, Math.min(panelX, dm.widthPixels - width));
        params.y = panelY < 0 ? top + pad
                : Math.max(top, Math.min(panelY, dm.heightPixels / 2));
        if (!typing) {
            frame.setOnTouchListener((v, event) -> {
                if (event.getAction() == MotionEvent.ACTION_OUTSIDE) {
                    closeSelection();
                    return true;
                }
                return false;
            });
        }
        float[] grab = new float[2];
        label.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                grab[0] = event.getRawX() - params.x;
                grab[1] = event.getRawY() - params.y;
            } else if (event.getAction() == MotionEvent.ACTION_MOVE) {
                params.x = Math.max(0, Math.min(Math.round(event.getRawX() - grab[0]),
                        dm.widthPixels - width));
                params.y = Math.max(top, Math.min(Math.round(event.getRawY() - grab[1]),
                        dm.heightPixels - headerHeight * 2));
                panelX = params.x;
                panelY = params.y;
                try {
                    windowManager.updateViewLayout(frame, params);
                } catch (RuntimeException ignored) {
                    // Fenster wurde gerade geschlossen.
                }
            }
            return true;
        });
        selectionView = frame;
        addOverlay(frame, params);
    }

    /** Zwei Knöpfe nebeneinander, gleich breit. */
    private LinearLayout buttonRow(Button left, Button right, int gap) {
        LinearLayout row = new LinearLayout(this);
        LinearLayout.LayoutParams first = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        first.rightMargin = gap;
        row.addView(left, first);
        row.addView(right, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        for (Button button : new Button[]{left, right}) {
            button.setTextSize(13);
            button.setMaxLines(2);
            button.setPadding(gap, 0, gap, 0);
        }
        return row;
    }

    /**
     * Übersetzte Antwort in das Nachrichtenfeld der App darunter setzen.
     * Sie liegt zusätzlich in der Zwischenablage; klappt das Einsetzen
     * nicht, kann der Nutzer sie dort von Hand einfügen.
     */
    private void insertChatAnswer(Context ui, String text) {
        String target = sessionSourcePackage;
        closeSelection();
        if (destroyed) {
            return;
        }
        executor.execute(() -> {
            boolean inserted = false;
            try {
                copyToClipboard(ui, text);
                // Der App darunter Zeit geben, wieder den Fokus zu bekommen.
                sleepQuiet(400);
                if (target != null
                        && ScreenReader.isForeground(this, target)) {
                    inserted = ScreenReader.insertText(this, target, text);
                }
            } catch (Throwable t) {
                DiagLog.log(this, "Einfügen gescheitert: " + t);
            }
            if (inserted) {
                mainHandler.post(() -> chatDraft = "");
            }
            toastLong(ui.getString(inserted
                    ? R.string.chat_inserted : R.string.chat_insert_manual));
        });
    }

    /**
     * Umfang-Auswahl (seit v1.14): kleine Tafel über der Auswahl mit
     * den vier Umfängen. Das Fenster bleibt nicht-fokussierbar — die
     * Ziel-App behält den Vordergrund, was der Scroll-Stich braucht.
     * „Abbrechen" beendet den Auswahlmodus wie überall sonst.
     */
    private void showScopePanel(ScreenReader.TextElement element) {
        removeSelectionView();
        float density = getResources().getDisplayMetrics().density;
        int gap = Math.round(6 * density);
        int buttonHeight = Math.round(48 * density);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        List<ScreenReader.TextElement> session = sessionElements;
        int index = session != null ? session.indexOf(element) : -1;

        Button onlyThis = makeMenuButton(R.string.scope_this_only,
                v -> showFineSelection(element.text));

        Button pm5 = makeMenuButton(R.string.scope_pm5, v -> {
            if (session == null || index < 0) {
                showFineSelection(element.text);
                return;
            }
            int from = Math.max(0, index - 5);
            int to = Math.min(session.size() - 1, index + 5);
            StringBuilder sb = new StringBuilder();
            for (int i = from; i <= to; i++) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(session.get(i).text);
            }
            showFineSelection(sb.toString());
        });
        panel.addView(buttonRow(onlyThis, pm5, gap), menuButtonParams(buttonHeight, 0));

        Button toEnd = makeMenuButton(R.string.scope_to_end,
                v -> runStitch(false, session, Math.max(index, 0)));

        Button all = makeMenuButton(R.string.scope_all,
                v -> runStitch(true, session, 0));
        panel.addView(buttonRow(toEnd, all, gap), menuButtonParams(buttonHeight, 0));
        showPanel(panel, getString(R.string.scope_title), false);
    }

    /**
     * Scroll-Stich (seit v1.14, Stufe 2 der Umfang-Auswahl): Für
     * „Ab hier bis Ende" wird ab dem gewählten Element abwärts, für
     * „Alles" zuerst an den Anfang und dann von dort abwärts gelesen:
     * CST scrollt das Zielfenster selbst einen Schritt, liest neu und
     * näht die Element-Texte überlappungsbereinigt aneinander (die
     * Überlappung einer Seite mit der vorigen wird nur einmal
     * übernommen). Sicherheitsgrenzen: höchstens
     * {@link #MAX_STITCH_STEPS} Scroll-Schritte und
     * {@link #MAX_STITCH_ELEMENTS} Elemente; „Stopp" in der
     * Fortschritts-Anzeige beendet vorzeitig mit dem bisher
     * Gesammelten. Während des Stichs ist das Markierungs-Overlay
     * entfernt (die Shell-Wischgeste im Shizuku-Modus muss die
     * Ziel-App erreichen); nur eine kleine Fortschritts-Tafel oben
     * bleibt. Das Ergebnis landet wie gewohnt in der Feinauswahl.
     */
    private void runStitch(boolean everything, List<ScreenReader.TextElement> session,
                           int startIndex) {
        if (stitchRunning) {
            return;
        }
        if (fromPicture) {
            Rect area = screenArea();
            area.bottom -= Math.round(72 * getResources().getDisplayMetrics().density);
            if (!everything && startIndex < session.size()
                    && session.get(startIndex).hasBounds()) {
                area.top = Math.min(session.get(startIndex).bounds.top,
                        area.centerY());
            }
            FrameRead read = new FrameRead();
            read.sourcePackage = sessionSourcePackage;
            runFrameStitch(read, area);
            return;
        }
        stitchStop = false;
        stitchRunning = true;
        showStitchProgress();
        executor.execute(() -> {
            Context ui = LocaleSupport.wrap(this);
            boolean limitHit = false;
            try {
                List<ScreenReader.TextElement> base = session;
                int start = startIndex;
                if (everything) {
                    boolean[] reachedTop = {false};
                    base = scrollToTop(ui, base, reachedTop);
                    limitHit = !reachedTop[0] && !stitchStop;
                    start = 0;
                }
                List<String> collected = new ArrayList<>();
                if (base != null) {
                    for (int i = start; i < base.size(); i++) {
                        collected.add(base.get(i).text);
                    }
                }
                // Vorherige Seite für den Statik-Filter (siehe unten).
                List<ScreenReader.TextElement> prevPage = base;
                updateStitchProgress(collected.size());
                int emptySteps = 0;
                boolean finished = false;
                for (int step = 0; step < MAX_STITCH_STEPS && !stitchStop; step++) {
                    if (collected.size() >= MAX_STITCH_ELEMENTS) {
                        limitHit = true;
                        break;
                    }
                    if (!ScreenReader.scrollWindow(this, true)) {
                        finished = true;
                        break;
                    }
                    sleepQuiet(STITCH_SETTLE_MS);
                    if (stitchStop) {
                        break;
                    }
                    List<ScreenReader.TextElement> page = readCurrentElements(ui);
                    if (page == null || page.isEmpty()) {
                        break;
                    }
                    // Statik-Filter: Elemente, die mit gleichem Text an
                    // gleicher Stelle stehen wie auf der vorigen Seite
                    // (Titelzeilen, Kopfbereiche, Fussleisten), wandern
                    // beim Scrollen nicht mit — sie sind schon gesammelt
                    // und würden den Überlappungs-Abgleich zerbrechen,
                    // wenn sie jeder Seite wieder voranstünden. Nur
                    // gewanderte/neue Elemente gehen in den Abgleich.
                    List<String> pageTexts = new ArrayList<>();
                    for (ScreenReader.TextElement element : page) {
                        if (!isStaticRepeat(element, prevPage)) {
                            pageTexts.add(element.text);
                        }
                    }
                    prevPage = page;
                    int appended = TextLogic.mergeAppend(
                            collected, pageTexts, MAX_STITCH_ELEMENTS);
                    DiagLog.log(this, "Stich: Schritt " + step
                            + " Seite=" + page.size() + " Kandidaten="
                            + pageTexts.size() + " neu=" + appended
                            + " gesamt=" + collected.size());
                    updateStitchProgress(collected.size());
                    if (appended == 0) {
                        if (++emptySteps >= 2) {
                            finished = true;
                            break;
                        }
                    } else {
                        emptySteps = 0;
                    }
                }
                String joined = String.join("\n", collected);
                // Ende nicht erreicht und nicht selbst gestoppt: sagen,
                // dass der Text unvollständig sein kann (bis v1.14 still).
                boolean hitLimit = limitHit || (!finished && !stitchStop);
                mainHandler.post(() -> {
                    stitchRunning = false;
                    if (destroyed) {
                        return;
                    }
                    if (hitLimit) {
                        toastLong(ui.getString(R.string.toast_scope_limit));
                    }
                    if (!joined.isEmpty()) {
                        showFineSelection(joined);
                    } else {
                        closeSelection();
                    }
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    stitchRunning = false;
                    toastLong(ui.getString(R.string.toast_bubble_error,
                            t.getMessage()));
                    closeSelection();
                });
            }
        });
    }

    /**
     * Für „Alles": so lange zurückscrollen, bis sich die ganze Seite
     * nicht mehr ändert (Anfang erreicht) oder die Schrittgrenze greift.
     * Bis v1.14 zählte nur der erste Text der Seite — meist die feste
     * Titelzeile, wodurch „Alles" schon nach einem Schritt mitten im
     * Text begann. Liefert die letzte Lesung als Basis.
     */
    private List<ScreenReader.TextElement> scrollToTop(
            Context ui, List<ScreenReader.TextElement> fallback,
            boolean[] reachedTop) {
        List<ScreenReader.TextElement> current = fallback;
        List<ScreenReader.TextElement> previous = null;
        for (int step = 0; step < MAX_STITCH_STEPS && !stitchStop; step++) {
            List<ScreenReader.TextElement> page = readCurrentElements(ui);
            if (page == null || page.isEmpty()) {
                return current;
            }
            current = page;
            if (samePage(page, previous)) {
                reachedTop[0] = true;
                return current;
            }
            previous = page;
            if (!ScreenReader.scrollWindow(this, false)) {
                reachedTop[0] = true;
                return current;
            }
            sleepQuiet(STITCH_SETTLE_MS);
        }
        // Nach dem letzten Rückwärtsschritt noch einmal frisch lesen,
        // damit die Basis zum sichtbaren Stand passt.
        List<ScreenReader.TextElement> page = readCurrentElements(ui);
        return page != null && !page.isEmpty() ? page : current;
    }

    /** Gleiche Texte an gleichen Stellen? Dann hat das Scrollen nichts bewegt. */
    private static boolean samePage(List<ScreenReader.TextElement> page,
                                    List<ScreenReader.TextElement> previous) {
        if (previous == null || page.size() != previous.size()) {
            return false;
        }
        for (int i = 0; i < page.size(); i++) {
            ScreenReader.TextElement a = page.get(i);
            ScreenReader.TextElement b = previous.get(i);
            if (!a.text.equals(b.text)
                    || !java.util.Objects.equals(a.bounds, b.bounds)) {
                return false;
            }
        }
        return true;
    }

    /** Elemente des aktuellen Vordergrund-Fensters frisch lesen (Stich). */
    private List<ScreenReader.TextElement> readCurrentElements(Context ui) {
        try {
            String target = resolveTarget();
            if (target == null) {
                return null;
            }
            if (!sessionFixedTarget && sessionSourcePackage != null
                    && !sessionSourcePackage.equals(target)
                    && ScreenReader.isForeground(this, sessionSourcePackage)) {
                // Zwei Bildschirme: die gelesene App liegt weiter vorn.
                target = sessionSourcePackage;
            }
            if (!sessionFixedTarget && sessionSourcePackage != null
                    && !sessionSourcePackage.equals(target)) {
                // Andere App im Vordergrund: nichts Fremdes anhängen.
                DiagLog.log(this, "Stich beendet: Fensterwechsel "
                        + sessionSourcePackage + " -> " + target);
                return null;
            }
            ScreenReader.ElementsResult result =
                    ScreenReader.readElements(ui, target);
            if (result.elements != null && !sessionFixedTarget) {
                if (sessionSourcePackage == null) {
                    sessionSourcePackage = result.sourcePackage;
                } else if (result.sourcePackage != null
                        && !sessionSourcePackage.equals(result.sourcePackage)) {
                    return null;
                }
            }
            return result.elements;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Steht dieses Element mit gleichem Text an gleicher Stelle wie
     *  auf der vorigen Seite? Dann ist es ein statischer Teil des
     *  Fensters (Titel, Kopf, Fusszeile), kein gewanderter Inhalt. */
    private static boolean isStaticRepeat(ScreenReader.TextElement element,
                                          List<ScreenReader.TextElement> prevPage) {
        if (prevPage == null || !element.hasBounds()) {
            return false;
        }
        for (ScreenReader.TextElement prev : prevPage) {
            if (prev.hasBounds() && prev.text.equals(element.text)
                    && prev.bounds.equals(element.bounds)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Rahmen mit Scrollen (seit v2.0.3): Der Rahmen legt fest, welcher
     * Bereich gelesen wird; CST zieht den Inhalt darin bis zum Ende
     * durch und kopiert alles als einen Text. Feste Kopf- und
     * Fusszeilen bleiben einfach ausserhalb des Rahmens. Es wird nichts
     * gefiltert: lieber eine Zeile doppelt als eine verloren.
     */
    private void runFrameStitch(FrameRead read, Rect frame) {
        if (stitchRunning) {
            return;
        }
        stitchStop = false;
        stitchRunning = true;
        // Die Tafel darf nicht dort liegen, wo der Finger ansetzt.
        showStitchProgress(frame.bottom
                < getResources().getDisplayMetrics().heightPixels / 2);
        executor.execute(() -> {
            Context ui = LocaleSupport.wrap(this);
            List<String> collected = new ArrayList<>();
            boolean finished = false;
            boolean gap = false;
            String failure = null;
            try {
                sessionSourcePackage = read.sourcePackage;
                sleepQuiet(400);
                List<ScreenReader.TextElement> page = readCurrentElements(ui);
                if (page == null) {
                    page = read.elements;
                }
                List<ScreenReader.TextElement> picture = fromPicture
                        ? readPicture(ui, frame)
                        : pictureIfBetter(ui, page == null ? null : String.join("\n",
                                frameTexts(page, frame, true, true)), frame);
                if (picture != null) {
                    fromPicture = true;
                    boolean[] state = scrollPicture(ui, frame, picture, collected);
                    finished = state[0];
                    gap = state[1];
                } else if (page == null) {
                    failure = read.error != null ? read.error
                            : ui.getString(R.string.toast_no_elements);
                } else {
                    collected.addAll(frameTexts(page, frame, true, false));
                    int emptySteps = 0;
                    for (int step = 0; step < MAX_FRAME_STEPS && !stitchStop
                            && collected.size() < MAX_FRAME_ELEMENTS; step++) {
                        updateStitchProgress(collected.size());
                        if (!ScreenReader.dragFrame(this, frame)) {
                            break;
                        }
                        sleepQuiet(STITCH_SETTLE_MS);
                        List<ScreenReader.TextElement> next = readCurrentElements(ui);
                        if (next == null) {
                            break;
                        }
                        page = next;
                        List<String> texts = frameTexts(page, frame, false, false);
                        int appended = TextLogic.mergeAppend(
                                collected, texts, MAX_FRAME_ELEMENTS);
                        if (appended > 0 && appended == texts.size()
                                && collected.size() > appended) {
                            gap = true;
                        }
                        DiagLog.log(this, "Rahmen-Scrollen: Schritt " + step
                                + " im Rahmen=" + texts.size() + " neu=" + appended
                                + " gesamt=" + collected.size());
                        emptySteps = appended == 0 ? emptySteps + 1 : 0;
                        if (emptySteps >= 2) {
                            finished = true;
                            break;
                        }
                    }
                    // Unten angeschnittene Zeile der letzten Seite mitnehmen.
                    TextLogic.mergeAppend(collected,
                            frameTexts(page, frame, false, true), MAX_FRAME_ELEMENTS);
                }
            } catch (OcrReader.OcrException e) {
                failure = ui.getString(e.messageRes);
            } catch (Throwable t) {
                failure = ui.getString(R.string.toast_bubble_error, t.getMessage());
            }
            String joined = String.join("\n", collected);
            boolean incomplete = gap || (!finished && !stitchStop);
            String error = failure;
            mainHandler.post(() -> {
                stitchRunning = false;
                if (destroyed) {
                    return;
                }
                if (joined.isEmpty()) {
                    toastLong(error != null ? error
                            : ui.getString(R.string.toast_no_text_in_frame));
                    closeSelection();
                    return;
                }
                copyAndClose(ui, joined);
                if (incomplete) {
                    toastLong(ui.getString(R.string.toast_scope_limit));
                }
            });
        });
    }

    /**
     * Rahmen-Scrollen vom Bild: Weil einzelne Zeilen von Aufnahme zu
     * Aufnahme leicht anders gelesen werden können, wird nicht der Text
     * verglichen, sondern gemessen, wie weit die Seite gewandert ist;
     * übernommen wird, was unterhalb des schon Gelesenen liegt.
     * Liefert {Ende erreicht, mögliche Lücke}.
     */
    private boolean[] scrollPicture(Context ui, Rect frame,
                                    List<ScreenReader.TextElement> first,
                                    List<String> collected)
            throws OcrReader.OcrException {
        List<ScreenReader.TextElement> page = first;
        boolean gap = false;
        int emptySteps = 0;
        int margin = Math.round(4 * getResources().getDisplayMetrics().density);
        int doneUntil = frame.top;
        for (ScreenReader.TextElement line : page) {
            // Am unteren Rand angeschnitten? Kommt beim nächsten Schritt ganz.
            if (line.bounds.bottom < frame.bottom - margin) {
                collected.add(line.text);
                doneUntil = Math.max(doneUntil, line.bounds.bottom);
            }
        }
        boolean finished = false;
        for (int step = 0; step < MAX_FRAME_STEPS && !stitchStop
                && collected.size() < MAX_FRAME_ELEMENTS; step++) {
            updateStitchProgress(collected.size());
            if (!ScreenReader.dragFrame(this, frame)) {
                break;
            }
            sleepQuiet(STITCH_SETTLE_MS);
            if (!sessionFixedTarget && sessionSourcePackage != null
                    && !ScreenReader.isForeground(this, sessionSourcePackage)) {
                break;
            }
            List<ScreenReader.TextElement> next = readPicture(ui, frame);
            Integer shift = TextLogic.scrollShift(texts(page), boxes(page),
                    texts(next), boxes(next));
            page = next;
            if (shift == null) {
                gap = true;
                doneUntil = frame.top;
            } else {
                doneUntil -= shift;
            }
            if (shift != null && shift <= margin) {
                if (++emptySteps >= 2) {
                    finished = true;
                    break;
                }
                continue;
            }
            emptySteps = 0;
            int limit = doneUntil;
            for (ScreenReader.TextElement line : page) {
                if (line.bounds.centerY() > limit
                        && line.bounds.bottom < frame.bottom - margin) {
                    collected.add(line.text);
                    doneUntil = Math.max(doneUntil, line.bounds.bottom);
                }
            }
        }
        int limit = doneUntil;
        for (ScreenReader.TextElement line : page) {
            if (line.bounds.centerY() > limit) {
                collected.add(line.text);
            }
        }
        return new boolean[]{finished, gap};
    }

    private static List<String> texts(List<ScreenReader.TextElement> lines) {
        List<String> result = new ArrayList<>();
        for (ScreenReader.TextElement line : lines) {
            result.add(line.text);
        }
        return result;
    }

    private static List<int[]> boxes(List<ScreenReader.TextElement> lines) {
        List<int[]> result = new ArrayList<>();
        for (ScreenReader.TextElement line : lines) {
            result.add(ScreenReader.boxOf(line));
        }
        return result;
    }

    private static List<String> frameTexts(List<ScreenReader.TextElement> page,
                                           Rect frame, boolean cutAtTop,
                                           boolean cutAtBottom) {
        int[] box = {frame.left, frame.top, frame.right, frame.bottom};
        List<ScreenReader.TextElement> inside = new ArrayList<>();
        for (ScreenReader.TextElement element : page) {
            if (element.hasBounds() && TextLogic.inFrame(
                    ScreenReader.boxOf(element), box, cutAtTop, cutAtBottom)) {
                inside.add(element);
            }
        }
        List<String> texts = new ArrayList<>();
        for (ScreenReader.TextElement element : ScreenReader.sortReadingOrder(inside)) {
            texts.add(element.text);
        }
        return texts;
    }

    /** Kleine Fortschritts-Tafel während des Scroll-Stichs (mit Stopp). */
    private TextView stitchProgressLabel;

    private void showStitchProgress() {
        showStitchProgress(false);
    }

    private void showStitchProgress(boolean atBottom) {
        removeSelectionView();
        Context ui = LocaleSupport.wrap(this);
        float density = getResources().getDisplayMetrics().density;
        int pad = Math.round(10 * density);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setBackgroundResource(R.drawable.block_background);
        panel.setPadding(pad, pad, pad, pad);

        stitchProgressLabel = new TextView(this);
        stitchProgressLabel.setText(R.string.scope_working);
        stitchProgressLabel.setTextSize(14);
        stitchProgressLabel.setTextColor(getColor(R.color.ink));
        panel.addView(stitchProgressLabel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button stop = makeMenuButton(R.string.scope_stop, v -> stitchStop = true);
        panel.addView(stop, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Math.round(44 * density)));

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = (atBottom ? Gravity.BOTTOM : Gravity.TOP)
                | Gravity.CENTER_HORIZONTAL;
        params.y = statusBarHeightPx() + Math.round(64 * density);

        selectionView = panel;
        addOverlay(selectionView, params);
    }

    private void updateStitchProgress(int count) {
        mainHandler.post(() -> {
            if (stitchProgressLabel != null) {
                stitchProgressLabel.setText(getString(
                        R.string.scope_working) + " (" + count + ")");
            }
        });
    }

    private void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    /**
     * Gesammelte Stücke (Sammel-Modus) als EIN Kopier-Vorgang: in
     * Tipp-Reihenfolge, durch eine Leerzeile (Absatz) getrennt.
     */
    private void copyCollectedPieces(List<ScreenReader.TextElement> pieces) {
        if (pieces == null || pieces.isEmpty()) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (ScreenReader.TextElement piece : pieces) {
            if (sb.length() > 0) {
                sb.append("\n\n");
            }
            sb.append(piece.text);
        }
        copyAndClose(LocaleSupport.wrap(this), sb.toString());
    }

    /**
     * Gemeinsamer sicherer Kopier-Abschluss (Muster des v1.13.1-
     * Freeze-Fixes): Zwischenablage auf dem Executor schreiben
     * (kein Binder-IPC auf dem Haupt-Thread), danach unbedingt Toast
     * zeigen und die Auswahl schliessen — die Tafel geht also immer
     * zu, die Blase kommt immer wieder.
     */
    private void copyAndClose(Context ui, String text) {
        String shown = text.replace('\n', ' ');
        if (shown.length() > 80) {
            shown = shown.substring(0, 80) + "…";
        }
        String message = ui.getString(R.string.toast_piece_copied, shown);
        boolean picture = fromPicture;
        fromPicture = false;
        Runnable finish = () -> {
            if (picture) {
                toastLong(ui.getString(R.string.ocr_copied));
            } else {
                toast(message);
            }
            closeSelection();
        };
        try {
            executor.execute(() -> {
                try {
                    copyToClipboard(ui, text);
                } catch (Throwable ignored) {
                }
                mainHandler.post(finish);
            });
        } catch (Throwable rejected) {
            finish.run();
        }
    }

    /**
     * Feinauswahl-Ansicht (zweite Stufe, seit v1.13): Tafel mit dem
     * vollständigen Elementtext in einem selektierbaren Textfeld
     * (normale Android-Auswahlgriffe) und drei Knöpfen darunter:
     * „Markierung kopieren" (nur der markierte Teil; ohne Markierung
     * ist der Knopf deaktiviert), „Alles kopieren" (das ganze
     * Element) und „Schliessen" (ohne Kopieren beenden). Antippen
     * ausserhalb der Tafel beendet ebenfalls ohne zu kopieren.
     *
     * Anders als die übrigen Auswahl-Fenster ist dieses Fenster
     * fokussierbar (kein FLAG_NOT_FOCUSABLE) — die Auswahlgriffe und
     * die Texteingabe brauchen den Eingabefokus. Der gelesene Text
     * liegt zu diesem Zeitpunkt bereits vor; dass die App darunter
     * dabei den Vordergrund verliert, ist folgenlos.
     */
    private void showFineSelection(String fullText) {
        // Vorherige Auswahl-Ansicht (Markierungen oder Liste) weg —
        // der Modus läuft weiter (selecting bleibt true, Blase bleibt
        // versteckt), nur die Tafel wechselt.
        removeSelectionView();
        final String text = fullText == null ? "" : fullText;
        Context ui = LocaleSupport.wrap(this);
        float density = getResources().getDisplayMetrics().density;
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        int gap = Math.round(4 * density);
        int buttonHeight = Math.round(48 * density);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        SelectionEditText edit = new SelectionEditText(this);
        edit.setText(text);
        edit.setTextIsSelectable(true);
        edit.setTextSize(15);
        edit.setTextColor(getColor(R.color.ink));
        edit.setBackgroundColor(getColor(R.color.paper_cream));
        int editPad = Math.round(8 * density);
        edit.setPadding(editPad, editPad, editPad, editPad);
        edit.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        edit.setGravity(Gravity.TOP | Gravity.START);
        edit.setHorizontallyScrolling(false);
        edit.setMaxHeight(Math.round(screenHeight * 0.25f));
        LinearLayout.LayoutParams editParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        editParams.bottomMargin = gap * 2;
        panel.addView(edit, editParams);

        Button copySelection = makeMenuButton(R.string.fine_copy_selection, v -> {
            int start = Math.min(edit.getSelectionStart(), edit.getSelectionEnd());
            int end = Math.max(edit.getSelectionStart(), edit.getSelectionEnd());
            // Aus dem Feld selbst nehmen: Es ist bearbeitbar, der
            // ursprüngliche Text passt dann nicht mehr zur Markierung.
            String current = edit.getText().toString();
            if (start >= 0 && end > start && end <= current.length()) {
                copyPickedText(ui, edit, current.substring(start, end));
            }
        });
        // Ohne Markierung deaktiviert — aktiviert sich, sobald eine
        // Auswahl steht (SelectionEditText meldet jede Änderung).
        copySelection.setEnabled(false);
        edit.setSelectionListener((start, end) ->
                copySelection.setEnabled(end > start));

        Button copyAll = makeMenuButton(R.string.menu_copy_all, v -> {
            copyPickedText(ui, edit, edit.getText().toString());
        });
        panel.addView(buttonRow(copySelection, copyAll, gap),
                menuButtonParams(buttonHeight, 0));

        // Übersetzen: markierten Teil (sonst alles) an die Übersetzungs-
        // App des Nutzers geben. Die Tafel schliesst vorher, sonst läge
        // sie über der anderen App.
        Button translate = makeMenuButton(R.string.translate_btn, v -> {
            String current = edit.getText().toString();
            int start = Math.max(0, Math.min(
                    edit.getSelectionStart(), edit.getSelectionEnd()));
            int end = Math.max(edit.getSelectionStart(), edit.getSelectionEnd());
            String chosen = end > start ? current.substring(start, end) : current;
            if (ChatTranslator.isInstalled(this)) {
                showChatWindow(chosen);
                return;
            }
            closeSelection();
            try {
                TranslateHandoff.open(this, ui, chosen);
            } catch (RuntimeException e) {
                toastLong(ui.getString(R.string.translate_no_app));
            }
        });
        panel.addView(translate, menuButtonParams(buttonHeight, 0));
        showPanel(panel, getString(R.string.fine_title), true);
    }

    /**
     * Text aus der Feinauswahl kopieren und per Toast mit Vorschau
     * quittieren — defensiv gegen das Einfrieren aus v1.13 (ANR auf
     * echter Hardware, razr fold / Android 17, beim Tippen auf
     * „Markierung kopieren"):
     *
     * In v1.13 lief im Klick-Handler alles synchron auf dem Haupt-
     * Thread, während das Textfeld noch eine aktive Textauswahl hielt
     * (Auswahlgriffe und schwebende Auswahl-Werkzeugleiste / ActionMode
     * im fokussierbaren Overlay-Fenster): erst der synchrone Binder-
     * Aufruf {@code ClipboardManager.setPrimaryClip()} (in
     * {@link #copyToClipboard}), direkt danach das synchrone
     * {@code WindowManager.removeView()} desselben Fensters in
     * {@link #closeSelection()}. Eine Änderung der Zwischenablage
     * greift in die laufende Auswahl-Oberfläche ein, und der Abbau
     * des Fensters, das den ActionMode beherbergt, kann die Eingabe-
     * Verarbeitung auf solchen Geräten blockieren — das Vollbild-
     * Overlay schluckt dann jede Berührung, und das Gerät wirkt
     * komplett eingefroren (auch „Abbrechen" läuft nicht mehr, weil
     * der Haupt-Thread hängt). Derselbe Clipboard-Aufruf aus dem
     * nicht-fokussierbaren Markierungs-Overlay (v1.12, ohne Textfeld
     * und ohne ActionMode) und aus dem Blasen-Lesevorgang (dort läuft
     * er auf dem Executor) lief auf derselben Hardware problemlos.
     *
     * Deshalb jetzt in dieser Reihenfolge:
     * 1. Auswahlzustand sauber beenden (Markierung zusammenfalten,
     *    Fokus weg), solange das Fenster noch steht — kein ActionMode
     *    ist mehr aktiv, wenn Zwischenablage und Abbau laufen.
     * 2. Zwischenablage und Merken des Ergebnisses auf dem Executor
     *    (Hintergrund) — kein Binder-IPC auf dem UI-Thread. Das
     *    Fenster steht dabei noch und CST hält den Fenster-Fokus,
     *    sodass die Clipboard-Fokusregeln (ab Android 10) erfüllt sind.
     * 3. Abschluss zurück auf dem Haupt-Thread: Toast und
     *    {@link #closeSelection()} laufen unbedingt — auch wenn das
     *    Schreiben in die Zwischenablage fehlschlägt. Die Tafel geht
     *    also immer zu, die Blase kommt immer wieder, eine Rückmeldung
     *    kommt immer.
     */
    private void copyPickedText(Context ui, SelectionEditText edit, String picked) {
        // 1) Auswahlzustand beenden, bevor irgendetwas anderes läuft.
        try {
            int caret = Math.max(edit.getSelectionStart(), edit.getSelectionEnd());
            caret = Math.max(0, Math.min(caret, edit.length()));
            edit.setSelection(caret);
            edit.clearFocus();
        } catch (Throwable ignored) {
        }
        // 2) + 3) laufen in der gemeinsamen Abschlussroutine
        // (Zwischenablage im Hintergrund, dann unbedingt Toast +
        // Tafel schliessen — auch wenn der Executor nichts mehr
        // annimmt, damit die Tafel auf jeden Fall zugeht).
        copyAndClose(ui, picked);
    }

    /**
     * EditText, das Auswahl-Änderungen meldet — damit „Markierung
     * kopieren" nur bei stehender Auswahl aktiv ist.
     */
    private static class SelectionEditText extends EditText {

        interface SelectionListener {
            void onSelectionChanged(int start, int end);
        }

        private SelectionListener selectionListener;

        SelectionEditText(Context context) {
            super(context);
        }

        void setSelectionListener(SelectionListener listener) {
            this.selectionListener = listener;
        }

        @Override
        protected void onSelectionChanged(int selStart, int selEnd) {
            super.onSelectionChanged(selStart, selEnd);
            if (selectionListener != null) {
                selectionListener.onSelectionChanged(selStart, selEnd);
            }
        }
    }

    /** Aktuelle Auswahl-Ansicht entfernen (Modus-Zustand bleibt). */
    private void removeSelectionView() {
        if (selectionView != null) {
            try {
                windowManager.removeView(selectionView);
            } catch (Throwable ignored) {
            }
            selectionView = null;
        }
    }

    /** Auswahlmodus beenden: Overlay entfernen, Blase wieder zeigen. */
    private void closeSelection() {
        removeSelectionView();
        selecting = false;
        if (bubbleView != null) {
            bubbleView.setVisibility(View.VISIBLE);
        }
    }

    private int statusBarHeightPx() {
        int resourceId = getResources().getIdentifier(
                "status_bar_height", "dimen", "android");
        return resourceId > 0 ? getResources().getDimensionPixelSize(resourceId) : 0;
    }

    private String firstLine(Context ui, String text) {
        if (text == null) {
            return ui.getString(R.string.error_read_failed_short);
        }
        int idx = text.indexOf('\n');
        return idx >= 0 ? text.substring(0, idx) : text;
    }

    private void toast(String message) {
        mainHandler.post(() ->
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show());
    }

    private void toastLong(String message) {
        mainHandler.post(() ->
                Toast.makeText(this, message, Toast.LENGTH_LONG).show());
    }
}
