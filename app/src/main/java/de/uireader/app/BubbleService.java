package de.uireader.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.ColorStateList;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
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

    // Auswahl-Menü an der Blase und Auswahlmodus (seit v1.12)
    private View menuView;
    private View selectionView;
    private volatile boolean selecting = false;

    // Auswahl-Modi (seit v1.14): Einzel-Auswahl wie bisher, Sammeln
    // (Mehrfach-Markierung) und Bereich (verschiebbarer Rahmen).
    private static final int MODE_SINGLE = 0;
    private static final int MODE_COLLECT = 1;
    private static final int MODE_FRAME = 2;

    // Sitzungs-Zustand der laufenden Auswahl (seit v1.14): die zuletzt
    // gelesenen Elemente (mit Grenzen) — Grundlage der Umfang-Auswahl
    // (±5 / Ab hier / Alles) und des Scroll-Stichs.
    private List<ScreenReader.TextElement> sessionElements;
    /** Paket, aus dessen Fenster die Sitzungs-Elemente gelesen wurden
     *  (seit v1.14.1). Die Bereichs-Auswahl prüft damit beim „OK", ob
     *  das Vordergrund-Fenster noch dasselbe ist — sonst wird nichts
     *  kopiert (Gerätefehler 18.12.2026: Hintergrund-Fenster gelesen). */
    private String sessionSourcePackage;
    /** Festes Ziel-Paket aktiv? Dann ist die Vordergrund-Prüfung aus
     *  (das gesetzte Ziel ist dann ausdrücklich gewollt). */
    private boolean sessionFixedTarget;
    /** Bereichs-Auswahl (seit v1.14.4): Das Lesen der Elemente läuft
     *  parallel zum bereits sichtbaren Rahmen. frameReadDone meldet das
     *  Ende des Lesens, frameReadError den fertigen Fehlertext (oder
     *  null), frameSessionGeneration trennt alte von neuen Sitzungen. */
    private volatile boolean frameReadDone;
    private volatile String frameReadError;
    private volatile int frameSessionGeneration;
    /** Stopp-Schalter und Lauf-Flag des Scroll-Stichs. */
    private volatile boolean stitchStop = false;
    private volatile boolean stitchRunning = false;
    /** Sicherheitsgrenzen des Scroll-Stichs (endlose Feeds). */
    private static final int MAX_STITCH_STEPS = 12;
    private static final int MAX_STITCH_ELEMENTS = 400;
    /** Wartezeit nach jeder Scroll-Geste, bis neu gelesen wird. */
    private static final long STITCH_SETTLE_MS = 800;

    // Zustand der aktuellen Berührung (Drag / Tipp / langer Druck)
    private float downRawX;
    private float downRawY;
    private int downParamX;
    private int downParamY;
    private boolean dragged;
    private final Runnable longPressRunnable = () -> {
        if (!dragged) {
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
        running = true;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createNotificationChannel();
        startForegroundWithNotification();
        showBubble();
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
        windowManager.addView(bubbleView, bubbleParams);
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
                mainHandler.postDelayed(longPressRunnable, LONG_PRESS_MS);
                return true;
            case MotionEvent.ACTION_MOVE: {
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
                    windowManager.updateViewLayout(bubbleView, bubbleParams);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mainHandler.removeCallbacks(longPressRunnable);
                if (event.getAction() == MotionEvent.ACTION_UP && !dragged) {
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
     * Diagnose-Zeile zum Engine-Zustand an jedem Lese-Start (seit
     * v1.14.2): gewählter Modus, Bereitschaft beider Engines und der
     * daraus folgende effektive Modus. Nach dem Gerätefehler vom
     * 19.12.2026 (Blase verlangte die Bedienungshilfe, obwohl Porter
     * lief) lässt sich damit aus dem Protokoll ablesen, welche Engine
     * tatsächlich gelesen hat — ohne Raten am Gerät.
     */
    private String engineStateLine(String anlass) {
        return anlass + ": gewaehlt=" + ScreenReader.getReadMode(this)
                + " a11yAktiv=" + A11yReaderService.isActive()
                + " shizukuBereit=" + ScreenReader.isShizukuReady()
                + " effektiv=" + (ScreenReader.effectiveA11yMode(this)
                        ? "bedienungshilfe" : "shizuku");
    }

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
                DiagLog.log(this, engineStateLine("Alles kopieren"));
                boolean a11yEngine = ScreenReader.effectiveA11yMode(this);
                if (!ScreenReader.isEngineReady(this)) {
                    toastLong(ui.getString(a11yEngine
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
                if (result.text != null) {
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
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText(
                    ui.getString(R.string.clipboard_label), text));
        }
        // Seit v1.14.3 (Fix 2): Zusammen mit dem letzten Ergebnis wird der
        // Zeitpunkt gespeichert. Die MainActivity (loadLastResult) verwirft
        // es nach 24 Stunden oder wenn der Zeitstempel fehlt. So bleibt
        // Bildschirmtext nicht unbegrenzt im Klartext liegen.
        getSharedPreferences(ScreenReader.PREFS_NAME, MODE_PRIVATE).edit()
                .putString(ScreenReader.PREF_LAST_RESULT, text)
                .putLong(ScreenReader.PREF_LAST_RESULT_TS,
                        System.currentTimeMillis())
                .apply();
        CopyHistory.add(this, text);
    }

    // ------------------------------------------------------------------
    // Auswahl-Menü an der Blase (seit v1.12)
    // ------------------------------------------------------------------

    /** Antippen der Blase: Menü öffnen bzw. wieder schliessen. */
    private void toggleBubbleMenu() {
        if (selecting) {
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
        Button cancel = makeMenuButton(R.string.menu_cancel, v -> removeBubbleMenu());

        panel.addView(copyAll, menuButtonParams(buttonHeight, gap));
        panel.addView(pickPiece, menuButtonParams(buttonHeight, gap));
        panel.addView(collectPieces, menuButtonParams(buttonHeight, gap));
        panel.addView(pickFrame, menuButtonParams(buttonHeight, gap));
        panel.addView(cancel, menuButtonParams(buttonHeight, 0));

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                // NOT_FOCUSABLE wie bei der Blase: Die App darunter
                // behält Fokus und Vordergrund.
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        // Standard: direkt unter der Blase; das Nachjustieren unten
        // klemmt das Menü an die Bildschirmränder.
        params.x = bubbleParams.x;
        params.y = bubbleParams.y + bubbleSizePx + gap;

        menuView = panel;
        windowManager.addView(panel, params);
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
     * Markierungs-Overlay; sonst die Auswahlliste (Fallback). Der
     * Modus (Einzeln / Sammeln / Rahmen) kommt aus dem Blasen-Menü.
     * Der Rahmen-Modus hat seit v1.14.4 einen eigenen Ablauf
     * ({@link #startFrameSelection()}): Rahmen sofort, Lesen parallel.
     */
    private void startSelection(int mode) {
        if (mode == MODE_FRAME) {
            startFrameSelection();
            return;
        }
        if (reading || selecting) {
            return;
        }
        reading = true;
        executor.execute(() -> {
            Context ui = LocaleSupport.wrap(this);
            try {
                DiagLog.log(this, engineStateLine("Auswahl-Start"));
                // Meldung nach der TATSÄCHLICH genutzten Engine (seit
                // v1.14.4), nicht nach der gewählten — sonst verlangt
                // die App den Bedienungshilfe-Dienst, obwohl Shizuku
                // die Arbeit macht.
                boolean a11yEngine = ScreenReader.effectiveA11yMode(this);
                if (!ScreenReader.isEngineReady(this)) {
                    toastLong(ui.getString(a11yEngine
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
                mainHandler.post(() -> {
                    sessionSourcePackage = sourcePackage;
                    sessionFixedTarget = fixedTargetActive;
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

    /**
     * Bereichs-Auswahl starten (seit v1.14.4). Der Rahmen selbst
     * braucht die Elemente nicht — er erscheint deshalb SOFORT, und
     * die Elemente werden parallel auf dem Executor gelesen (vorher
     * starrte der Nutzer sekundenlang auf nichts, weil dumpsys und
     * uiautomator dump erst fertig sein mussten). „OK" wartet nur,
     * falls das Lesen dann noch läuft. Die strenge Regel und die
     * Vordergrund-Gegenprobe bleiben unverändert: Gelesen wird
     * weiterhin über ScreenReader.readElements mit dem Ziel-Paket als
     * Filter, die eigenen Overlay-Knoten von CST bleiben also draussen.
     * Läuft auf dem Hauptfaden (Aufruf aus dem Menü-Klick).
     */
    private void startFrameSelection() {
        if (reading || selecting) {
            return;
        }
        Context uiMain = LocaleSupport.wrap(this);
        // Engine-Prüfung sofort (billig: pingBinder + Dienst-Flag, wird
        // auch in MainActivity auf dem UI-Faden aufgerufen). Meldung nach
        // der tatsächlich genutzten Engine.
        if (!ScreenReader.isEngineReady(this)) {
            boolean a11yEngine = ScreenReader.effectiveA11yMode(this);
            toastLong(uiMain.getString(a11yEngine
                    ? R.string.toast_bubble_a11y_not_ready
                    : R.string.toast_bubble_shizuku_not_ready));
            return;
        }
        SharedPreferences prefs =
                getSharedPreferences(ScreenReader.PREFS_NAME, MODE_PRIVATE);
        boolean fixedTargetActive = prefs.getBoolean(
                ScreenReader.PREF_USE_FIXED_TARGET, false)
                && prefs.getString(ScreenReader.PREF_TARGET_PACKAGE, "") != null
                && !prefs.getString(ScreenReader.PREF_TARGET_PACKAGE, "").isEmpty();
        sessionFixedTarget = fixedTargetActive;

        // Sitzungs-Zustand zurücksetzen; die Generation trennt ein
        // eventuell noch nachlaufendes altes Lesen von dieser Sitzung.
        sessionElements = null;
        sessionSourcePackage = null;
        frameReadError = null;
        frameReadDone = false;
        final int generation = ++frameSessionGeneration;

        // Rahmen sofort zeigen — die Elemente folgen im Hintergrund.
        showFrameOverlay();

        reading = true;
        executor.execute(() -> {
            Context ui = LocaleSupport.wrap(this);
            try {
                DiagLog.log(this, engineStateLine("Auswahl-Start (Bereich)"));
                String target = resolveTarget();
                if (target == null) {
                    if (generation == frameSessionGeneration) {
                        frameReadError = ui.getString(R.string.toast_bubble_no_foreground);
                    }
                    return;
                }
                ScreenReader.ElementsResult result =
                        ScreenReader.readElements(ui, target);
                if (result.elements == null) {
                    if (generation == frameSessionGeneration) {
                        frameReadError = ui.getString(R.string.toast_bubble_text_prefix,
                                firstLine(ui, result.error));
                    }
                    return;
                }
                if (result.elements.isEmpty()) {
                    if (generation == frameSessionGeneration) {
                        frameReadError = ui.getString(R.string.toast_no_elements);
                    }
                    return;
                }
                List<ScreenReader.TextElement> bounded = new ArrayList<>();
                for (ScreenReader.TextElement element : result.elements) {
                    if (element.hasBounds()) {
                        bounded.add(element);
                    }
                }
                if (bounded.isEmpty()) {
                    // Im Rahmen-Modus geht ohne Grenzen nichts.
                    if (generation == frameSessionGeneration) {
                        frameReadError = ui.getString(R.string.toast_no_elements);
                    }
                    return;
                }
                if (generation == frameSessionGeneration) {
                    sessionElements = bounded;
                    sessionSourcePackage = result.sourcePackage;
                    // Diagnose der gelesenen Daten (früher im post-Block
                    // des Overlays): Wurzelgrenzen, Anzahl, Quelle und
                    // erstes Element — zeigt auf echter Hardware, ob
                    // wieder ein falsches Fenster gelesen wurde.
                    Rect rootBounds = result.rootBounds;
                    String first = bounded.get(0).bounds == null
                            ? "null" : bounded.get(0).bounds.toShortString();
                    DiagLog.log(this, "Bereichs-Overlay: Elemente gelesen: Wurzel="
                            + (rootBounds != null ? rootBounds.toShortString() : "null")
                            + " Elemente=" + bounded.size()
                            + " Quelle=" + result.sourcePackage
                            + " ErstesElement=" + first);
                }
            } catch (Throwable t) {
                if (generation == frameSessionGeneration) {
                    frameReadError = ui.getString(R.string.toast_bubble_error,
                            t.getMessage());
                }
            } finally {
                if (generation == frameSessionGeneration) {
                    frameReadDone = true;
                }
                // reading immer freigeben, sonst bliebe die Blase nach
                // einer verworfenen Sitzung dauerhaft gesperrt.
                reading = false;
            }
        });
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
        hint.setText(collect
                ? R.string.selection_hint_collect : R.string.selection_hint);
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
        windowManager.addView(selectionView, params);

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
     * NOT_FOCUSABLE wie das Markierungs-Overlay. Seit v1.14.4 ohne
     * Parameter: Die Elemente werden parallel gelesen
     * ({@link #startFrameSelection()}), „OK" wartet bei Bedarf darauf.
     */
    private void showFrameOverlay() {
        selecting = true;
        if (bubbleView != null) {
            bubbleView.setVisibility(View.INVISIBLE);
        }
        float density = getResources().getDisplayMetrics().density;

        FrameLayout container = new FrameLayout(this);
        FrameSelectionView frameView = new FrameSelectionView(this);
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
            // Seit v1.14.4 werden die Elemente parallel zum Rahmen
            // gelesen (der Rahmen braucht sie nicht). „OK" wartet auf
            // dem Executor nur, falls das Lesen noch läuft — der
            // Executor ist einfädig, die Aufgaben laufen also ohnehin
            // nacheinander; die Warteschleife ist die Absicherung.
            //
            // Fenster-Gegenprobe (seit v1.14.1, unverändert): Bevor
            // kopiert wird, wird auf dem Executor (Shell-Arbeit nie auf
            // dem Hauptfaden — Freeze-Lektion v1.13) frisch geprüft, ob
            // das Vordergrund-Fenster noch das gelesene ist. Ist es ein
            // anderes, wird NICHT kopiert, sondern abgebrochen —
            // genau der Gerätefehler vom 18.12.2026 (Rahmen über dem
            // Installer, kopiert wurde der Vivaldi-Baum dahinter).
            // Bei festem Ziel-Paket entfällt die Probe (gewollt).
            Rect frame = frameView.frameOnScreen();
            ok.setEnabled(false);
            executor.execute(() -> {
                long deadline = System.currentTimeMillis() + 20000L;
                while (!frameReadDone && System.currentTimeMillis() < deadline) {
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                String readError = frameReadError;
                if (readError != null) {
                    mainHandler.post(() -> {
                        toastLong(readError);
                        closeSelection();
                    });
                    return;
                }
                List<ScreenReader.TextElement> current = sessionElements;
                if (current == null || current.isEmpty()) {
                    mainHandler.post(() -> {
                        toastLong(ui.getString(R.string.toast_no_elements));
                        closeSelection();
                    });
                    return;
                }
                List<ScreenReader.TextElement> snapshot = new ArrayList<>(current);
                String readPackage = sessionSourcePackage;
                boolean fixedTarget = sessionFixedTarget;
                if (!fixedTarget && readPackage != null) {
                    String nowPackage = null;
                    try {
                        nowPackage = ScreenReader.getForegroundPackage(this);
                    } catch (Throwable ignored) {
                    }
                    if (nowPackage != null && !nowPackage.equals(readPackage)) {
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
                for (ScreenReader.TextElement element : snapshot) {
                    if (element.hasBounds() && Rect.intersects(element.bounds, frame)) {
                        inside.add(element);
                    }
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
        frameView.setOnFrameStateListener(() -> ok.setAlpha(1f));
        bar.addView(ok, okParams);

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
        windowManager.addView(selectionView, params);

        // Diagnose wie beim Markierungs-Overlay: gemessener
        // Fenster-Versatz und Anzeigegrösse. Seit v1.14.4 laufen die
        // Elemente erst noch ein (eigene Diagnose-Zeile „Elemente
        // gelesen" beim Lese-Ende); die Quelle kann hier noch null sein.
        frameView.post(() -> {
            int[] origin = frameView.screenOrigin();
            DisplayMetrics dm = getResources().getDisplayMetrics();
            DiagLog.log(this, "Bereichs-Overlay: Versatz=" + origin[0] + "," + origin[1]
                    + " Anzeige=" + dm.widthPixels + "x" + dm.heightPixels
                    + " Elemente=ausstehend"
                    + " Quelle=" + sessionSourcePackage);
        });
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
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int screenHeight = getResources().getDisplayMetrics().heightPixels;

        FrameLayout container = new FrameLayout(this);
        container.setBackgroundColor(0x66000000);
        container.setOnClickListener(v -> closeSelection());

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundResource(R.drawable.block_background);
        int pad = Math.round(10 * density);
        panel.setPadding(pad, pad, pad, pad);
        // Klicks auf die Tafel duerfen nicht zum Container durchfallen.
        panel.setClickable(true);

        TextView title = new TextView(this);
        title.setText(collect
                ? R.string.selection_hint_collect : R.string.selection_list_title);
        title.setTextSize(15);
        title.getPaint().setFakeBoldText(true);
        title.setTextColor(getColor(R.color.ink));
        panel.addView(title);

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

        Button cancel = makeMenuButton(R.string.menu_cancel, v -> closeSelection());
        panel.addView(cancel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.round(48 * density)));

        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(
                Math.round(screenWidth * 0.9f),
                Math.round(screenHeight * 0.7f), Gravity.CENTER);
        container.addView(panel, panelParams);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;

        selectionView = container;
        windowManager.addView(selectionView, params);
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
        showScopePanel(element);
    }

    /**
     * Umfang-Auswahl (seit v1.14): kleine Tafel über der Auswahl mit
     * den vier Umfängen. Das Fenster bleibt nicht-fokussierbar — die
     * Ziel-App behält den Vordergrund, was der Scroll-Stich braucht.
     * „Abbrechen" beendet den Auswahlmodus wie überall sonst.
     */
    private void showScopePanel(ScreenReader.TextElement element) {
        removeSelectionView();
        Context ui = LocaleSupport.wrap(this);
        float density = getResources().getDisplayMetrics().density;
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int pad = Math.round(12 * density);
        int gap = Math.round(6 * density);
        int buttonHeight = Math.round(48 * density);

        FrameLayout container = new FrameLayout(this);
        container.setBackgroundColor(0x66000000);
        container.setOnClickListener(v -> closeSelection());

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundResource(R.drawable.block_background);
        panel.setPadding(pad, pad, pad, pad);
        panel.setClickable(true);

        TextView title = new TextView(this);
        title.setText(R.string.scope_title);
        title.setTextSize(15);
        title.getPaint().setFakeBoldText(true);
        title.setTextColor(getColor(R.color.ink));
        panel.addView(title);

        List<ScreenReader.TextElement> session = sessionElements;
        int index = session != null ? session.indexOf(element) : -1;

        Button onlyThis = makeMenuButton(R.string.scope_this_only,
                v -> showFineSelection(element.text));
        panel.addView(onlyThis, menuButtonParams(buttonHeight, gap));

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
        panel.addView(pm5, menuButtonParams(buttonHeight, gap));

        Button toEnd = makeMenuButton(R.string.scope_to_end,
                v -> runStitch(false, session, Math.max(index, 0)));
        panel.addView(toEnd, menuButtonParams(buttonHeight, gap));

        Button all = makeMenuButton(R.string.scope_all,
                v -> runStitch(true, session, 0));
        panel.addView(all, menuButtonParams(buttonHeight, gap));

        Button cancel = makeMenuButton(R.string.menu_cancel, v -> closeSelection());
        panel.addView(cancel, menuButtonParams(buttonHeight, 0));

        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(
                Math.round(screenWidth * 0.92f),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        container.addView(panel, panelParams);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;

        selectionView = container;
        windowManager.addView(selectionView, params);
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
                    base = scrollToTop(ui, base);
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
                for (int step = 0; step < MAX_STITCH_STEPS && !stitchStop; step++) {
                    if (collected.size() >= MAX_STITCH_ELEMENTS) {
                        limitHit = true;
                        break;
                    }
                    if (!ScreenReader.scrollWindow(this, true)) {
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
                    int appended = mergeAppend(collected, pageTexts);
                    DiagLog.log(this, "Stich: Schritt " + step
                            + " Seite=" + page.size() + " Kandidaten="
                            + pageTexts.size() + " neu=" + appended
                            + " gesamt=" + collected.size());
                    updateStitchProgress(collected.size());
                    if (appended == 0) {
                        if (++emptySteps >= 2) {
                            break;
                        }
                    } else {
                        emptySteps = 0;
                    }
                }
                String joined = String.join("\n", collected);
                boolean hitLimit = limitHit;
                mainHandler.post(() -> {
                    stitchRunning = false;
                    if (hitLimit) {
                        toast(ui.getString(R.string.toast_scope_limit));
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
     * Für „Alles": so lange zurückscrollen, bis sich der erste Text
     * einer frischen Lesung nicht mehr ändert (Anfang erreicht) oder
     * die Schrittgrenze greift. Liefert die letzte Lesung als Basis.
     */
    private List<ScreenReader.TextElement> scrollToTop(
            Context ui, List<ScreenReader.TextElement> fallback) {
        List<ScreenReader.TextElement> current = fallback;
        String lastFirstText = null;
        for (int step = 0; step < MAX_STITCH_STEPS && !stitchStop; step++) {
            List<ScreenReader.TextElement> page = readCurrentElements(ui);
            if (page == null || page.isEmpty()) {
                break;
            }
            current = page;
            String firstText = page.get(0).text;
            if (firstText.equals(lastFirstText)) {
                break;
            }
            lastFirstText = firstText;
            if (!ScreenReader.scrollWindow(this, false)) {
                break;
            }
            sleepQuiet(STITCH_SETTLE_MS);
        }
        // Nach dem letzten Rückwärtsschritt noch einmal frisch lesen,
        // damit die Basis zum sichtbaren Stand passt.
        List<ScreenReader.TextElement> page = readCurrentElements(ui);
        if (page != null && !page.isEmpty()) {
            current = page;
        }
        return current;
    }

    /** Elemente des aktuellen Vordergrund-Fensters frisch lesen (Stich). */
    private List<ScreenReader.TextElement> readCurrentElements(Context ui) {
        try {
            String target = resolveTarget();
            if (target == null) {
                return null;
            }
            ScreenReader.ElementsResult result =
                    ScreenReader.readElements(ui, target);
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
     * Seiten-Texte überlappungsbereinigt anhängen: Die grösste
     * Übereinstimmung zwischen dem Ende der Sammlung und dem Anfang
     * der Seite wird nur einmal geführt. Liefert die Zahl der neu
     * übernommenen Texte.
     */
    private static int mergeAppend(List<String> collected, List<String> page) {
        int maxOverlap = Math.min(collected.size(), page.size());
        int overlap = 0;
        for (int k = maxOverlap; k > 0; k--) {
            boolean matches = true;
            for (int i = 0; i < k; i++) {
                if (!collected.get(collected.size() - k + i).equals(page.get(i))) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                overlap = k;
                break;
            }
        }
        int appended = 0;
        for (int i = overlap; i < page.size(); i++) {
            if (collected.size() >= MAX_STITCH_ELEMENTS) {
                break;
            }
            collected.add(page.get(i));
            appended++;
        }
        return appended;
    }

    /** Kleine Fortschritts-Tafel während des Scroll-Stichs (mit Stopp). */
    private TextView stitchProgressLabel;

    private void showStitchProgress() {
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
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        params.y = statusBarHeightPx() + Math.round(64 * density);

        selectionView = panel;
        windowManager.addView(selectionView, params);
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
        Runnable finish = () -> {
            toast(message);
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
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        int pad = Math.round(12 * density);
        int gap = Math.round(4 * density);
        int buttonHeight = Math.round(48 * density);

        FrameLayout container = new FrameLayout(this);
        container.setBackgroundColor(0x66000000);
        container.setOnClickListener(v -> closeSelection());

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundResource(R.drawable.block_background);
        panel.setPadding(pad, pad, pad, pad);
        // Klicks auf die Tafel duerfen nicht zum Container durchfallen.
        panel.setClickable(true);

        TextView title = new TextView(this);
        title.setText(R.string.fine_title);
        title.setTextSize(15);
        title.getPaint().setFakeBoldText(true);
        title.setTextColor(getColor(R.color.ink));
        panel.addView(title);

        TextView hint = new TextView(this);
        hint.setText(R.string.fine_hint);
        hint.setTextSize(13);
        hint.setTextColor(getColor(R.color.ink_soft));
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        hintParams.bottomMargin = gap * 2;
        panel.addView(hint, hintParams);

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
        LinearLayout.LayoutParams editParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.round(screenHeight * 0.36f));
        editParams.bottomMargin = gap * 2;
        panel.addView(edit, editParams);

        Button copySelection = makeMenuButton(R.string.fine_copy_selection, v -> {
            int start = Math.min(edit.getSelectionStart(), edit.getSelectionEnd());
            int end = Math.max(edit.getSelectionStart(), edit.getSelectionEnd());
            if (end > start && end <= text.length()) {
                copyPickedText(ui, edit, text.substring(start, end));
            }
        });
        // Ohne Markierung deaktiviert — aktiviert sich, sobald eine
        // Auswahl steht (SelectionEditText meldet jede Änderung).
        copySelection.setEnabled(false);
        edit.setSelectionListener((start, end) ->
                copySelection.setEnabled(end > start));
        panel.addView(copySelection, menuButtonParams(buttonHeight, gap));

        Button copyAll = makeMenuButton(R.string.menu_copy_all, v -> {
            copyPickedText(ui, edit, text);
        });
        panel.addView(copyAll, menuButtonParams(buttonHeight, gap));

        // Übersetzung auf dem Bildschirm (seit v1.14): übersetzt den
        // Tafel-Text per ML Kit in die App-Sprache und zeigt das
        // Ergebnis unter dem Original — ohne die Tafel zu verlassen.
        TextView translationResult = new TextView(this);
        translationResult.setTextSize(14);
        translationResult.setTextColor(getColor(R.color.ink));
        translationResult.setBackgroundColor(getColor(R.color.paper_cream));
        int resultPad = Math.round(8 * density);
        translationResult.setPadding(resultPad, resultPad, resultPad, resultPad);
        translationResult.setMaxHeight(Math.round(screenHeight * 0.2f));
        translationResult.setMovementMethod(
                android.text.method.ScrollingMovementMethod.getInstance());
        translationResult.setVisibility(View.GONE);
        LinearLayout.LayoutParams resultParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        resultParams.bottomMargin = gap * 2;
        panel.addView(translationResult, resultParams);

        Button translate = makeMenuButton(R.string.translate_btn, v -> {
            Button button = (Button) v;
            button.setEnabled(false);
            translationResult.setVisibility(View.VISIBLE);
            translationResult.setText(R.string.translate_working);
            String targetLanguage = LocaleSupport.effectiveLanguage(this);
            Translator.get().translate(ui, text, targetLanguage,
                    new Translator.Callback() {
                        @Override
                        public void onSuccess(String detectedSource,
                                              String translatedText) {
                            translationResult.setText(translatedText);
                            button.setEnabled(true);
                        }

                        @Override
                        public void onError(String message) {
                            translationResult.setText(message);
                            button.setEnabled(true);
                        }
                    });
        });
        panel.addView(translate, menuButtonParams(buttonHeight, gap));

        Button close = makeMenuButton(R.string.fine_close, v -> closeSelection());
        panel.addView(close, menuButtonParams(buttonHeight, 0));

        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(
                Math.round(screenWidth * 0.92f),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        container.addView(panel, panelParams);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                // Bewusst FOKUSSIERBAR (kein FLAG_NOT_FOCUSABLE):
                // Nur so zeigt das Textfeld Auswahlgriffe.
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;

        selectionView = container;
        windowManager.addView(selectionView, params);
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
            caret = Math.max(0, Math.min(caret, picked.length()));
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
