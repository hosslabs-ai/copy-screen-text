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
                boolean a11yMode = ScreenReader.isA11yMode(this);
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

    /** Text in die Zwischenablage legen und als letztes Ergebnis merken. */
    private void copyToClipboard(Context ui, String text) {
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText(
                    ui.getString(R.string.clipboard_label), text));
        }
        getSharedPreferences(ScreenReader.PREFS_NAME, MODE_PRIVATE).edit()
                .putString(ScreenReader.PREF_LAST_RESULT, text)
                .apply();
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
            startSelection();
        });
        Button cancel = makeMenuButton(R.string.menu_cancel, v -> removeBubbleMenu());

        panel.addView(copyAll, menuButtonParams(buttonHeight, gap));
        panel.addView(pickPiece, menuButtonParams(buttonHeight, gap));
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
        button.setText(textRes);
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
     * Markierungs-Overlay; sonst die Auswahlliste (Fallback).
     */
    private void startSelection() {
        if (reading || selecting) {
            return;
        }
        reading = true;
        executor.execute(() -> {
            Context ui = LocaleSupport.wrap(this);
            try {
                boolean a11yMode = ScreenReader.isA11yMode(this);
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
                mainHandler.post(() -> {
                    if (!bounded.isEmpty()) {
                        showSelectionOverlay(bounded, rootBounds);
                    } else {
                        showSelectionList(all);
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
                                      Rect rootBounds) {
        selecting = true;
        if (bubbleView != null) {
            bubbleView.setVisibility(View.INVISIBLE);
        }
        float density = getResources().getDisplayMetrics().density;

        FrameLayout container = new FrameLayout(this);
        SelectionOverlayView marks = new SelectionOverlayView(this);
        marks.setElements(elements);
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
        hint.setText(R.string.selection_hint);
        hint.setTextSize(14);
        hint.setTextColor(getColor(R.color.ink));
        bar.addView(hint, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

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
                    + " ErstesElement=" + first);
        });
    }

    /**
     * Fallback ohne Grenzen: Auswahlliste der Texte in der Reihenfolge,
     * in der die Lese-Logik sie geliefert hat (Dokumentreihenfolge des
     * Fensterbaums, also von oben nach unten). Antippen öffnet die
     * Feinauswahl-Ansicht für diesen Text; Antippen ausserhalb der
     * Tafel oder „Abbrechen" beendet ohne zu kopieren.
     */
    private void showSelectionList(List<ScreenReader.TextElement> elements) {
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
        title.setText(R.string.selection_list_title);
        title.setTextSize(15);
        title.getPaint().setFakeBoldText(true);
        title.setTextColor(getColor(R.color.ink));
        panel.addView(title);

        List<String> texts = new ArrayList<>();
        for (ScreenReader.TextElement element : elements) {
            texts.add(element.text);
        }
        ListView list = new ListView(this);
        list.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, texts));
        list.setOnItemClickListener((parent, view, position, id) ->
                onElementPicked(elements.get(position)));
        panel.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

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
     * Nutzer die Markierung noch zurechtschneiden kann.
     */
    private void onElementPicked(ScreenReader.TextElement element) {
        showFineSelection(element.text);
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
                copyPickedText(ui, text.substring(start, end));
                closeSelection();
            }
        });
        // Ohne Markierung deaktiviert — aktiviert sich, sobald eine
        // Auswahl steht (SelectionEditText meldet jede Änderung).
        copySelection.setEnabled(false);
        edit.setSelectionListener((start, end) ->
                copySelection.setEnabled(end > start));
        panel.addView(copySelection, menuButtonParams(buttonHeight, gap));

        Button copyAll = makeMenuButton(R.string.menu_copy_all, v -> {
            copyPickedText(ui, text);
            closeSelection();
        });
        panel.addView(copyAll, menuButtonParams(buttonHeight, gap));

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

    /** Text kopieren und per Toast mit Vorschau quittieren. */
    private void copyPickedText(Context ui, String text) {
        copyToClipboard(ui, text);
        String shown = text.replace('\n', ' ');
        if (shown.length() > 80) {
            shown = shown.substring(0, 80) + "…";
        }
        toast(ui.getString(R.string.toast_piece_copied, shown));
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
