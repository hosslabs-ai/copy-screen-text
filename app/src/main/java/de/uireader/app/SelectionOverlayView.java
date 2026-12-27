package de.uireader.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Vollbild-Ansicht des Auswahlmodus der schwebenden Schaltfläche
 * (seit v1.12): Zeichnet über jedes gelesene Textelement ein dezentes,
 * halbtransparentes Rechteck an seiner echten Bildschirm-Position
 * (Koralle mit dunkler Kontur, passend zu Design C). Ein Antippen
 * meldet das getroffene Element an den {@link OnPickListener}; bei
 * überlappenden Elementen gewinnt das kleinste (das innerste).
 *
 * Koordinaten: Die Element-Grenzen liegen in absoluten Bildschirm-
 * Koordinaten vor (uiautomator-Dump bzw. getBoundsInScreen). Diese
 * Ansicht zeichnet dagegen in ihren eigenen, fensterlokalen
 * Koordinaten. Bis v1.13 wurde still angenommen, das Overlay-Fenster
 * liege exakt an der Bildschirm-Ecke (0,0) — auf echter Hardware
 * (Motorola) sass das Fenster aber versetzt (Statusleisten-/
 * Aussparungs-Geometrie des Geräts), und alle Rechtecke lagen um
 * diesen Versatz daneben, während er in den Redroid-Containern null
 * war und der Fehler dort unsichtbar blieb. Deshalb misst die
 * Ansicht seit der v1.13-Korrektur bei jedem Zeichnen und jeder
 * Berührung ihre echte Bildschirm-Position per
 * {@link #getLocationOnScreen(int[])} und rechnet die Element-
 * Grenzen damit um — keine angenommene und keine hartcodierte
 * Statusleisten-Höhe. Ist der Versatz null (Redroid), bleibt die
 * Zeichnung unverändert.
 *
 * Alle Berührungen werden geschluckt, solange der Modus läuft;
 * abgebrochen wird über die Abbrechen-Schaltfläche in der
 * Hinweisleiste des BubbleService.
 */
public class SelectionOverlayView extends View {

    /** Wird aufgerufen, wenn der Nutzer ein markiertes Element antippt. */
    public interface OnPickListener {
        void onPick(ScreenReader.TextElement element);
    }

    /** Sammel-Modus (seit v1.14): Ein Tipp schaltet ein Element in der
     *  Sammlung um; die Meldung trägt den neuen Sammelstand mit. */
    public interface OnToggleListener {
        void onToggle(ScreenReader.TextElement element, boolean nowPicked, int pickedCount);
    }

    private final List<ScreenReader.TextElement> elements = new ArrayList<>();
    /** Gesammelte Elemente in Tipp-Reihenfolge (nur Sammel-Modus). */
    private final List<ScreenReader.TextElement> picked = new ArrayList<>();
    private boolean collectMode = false;
    private final Paint fillPaint = new Paint();
    private final Paint strokePaint = new Paint();
    private final Paint badgePaint = new Paint();
    private final Paint badgeTextPaint = new Paint();
    private final int[] locationTmp = new int[2];
    /** Echte Bildschirm-Position der linken oberen Ecke dieser Ansicht. */
    private int originX;
    private int originY;
    private OnPickListener pickListener;
    /** Wischen oder Tipp ins Leere: Auswahl beenden (seit v2.0). */
    private Runnable dismissListener;
    private float downX;
    private float downY;
    private OnToggleListener toggleListener;

    public SelectionOverlayView(Context context) {
        super(context);
        float density = getResources().getDisplayMetrics().density;
        // Halbtransparentes Koralle als Füllung, Tinte als Kontur.
        fillPaint.setColor(0x38DE6B64);
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setColor(0xCC26221C);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(2 * density);
        // Nummern-Badge im Sammel-Modus: gefüllter Koralle-Kreis mit
        // weisser Ziffer in der linken oberen Ecke des Elements.
        badgePaint.setColor(0xFFDE6B64);
        badgePaint.setStyle(Paint.Style.FILL);
        badgePaint.setAntiAlias(true);
        badgeTextPaint.setColor(0xFFFFFFFF);
        badgeTextPaint.setTextSize(13 * density);
        badgeTextPaint.setFakeBoldText(true);
        badgeTextPaint.setTextAlign(Paint.Align.CENTER);
        badgeTextPaint.setAntiAlias(true);
    }

    /** Sammel-Modus ein-/ausschalten (Badges statt Einzel-Auswahl). */
    public void setCollectMode(boolean collect) {
        this.collectMode = collect;
        if (!collect) {
            picked.clear();
        }
        invalidate();
    }

    public boolean isCollectMode() {
        return collectMode;
    }

    public void setOnToggleListener(OnToggleListener listener) {
        this.toggleListener = listener;
    }

    /** Gesammelte Elemente in Tipp-Reihenfolge (Kopie). */
    public List<ScreenReader.TextElement> getPicked() {
        return new ArrayList<>(picked);
    }

    /** Anzuzeigende Elemente setzen (nur solche mit Grenzen werden gezeichnet). */
    public void setElements(List<ScreenReader.TextElement> newElements) {
        elements.clear();
        if (newElements != null) {
            elements.addAll(newElements);
        }
        invalidate();
    }

    public void setOnDismissListener(Runnable listener) {
        this.dismissListener = listener;
    }

    public void setOnPickListener(OnPickListener listener) {
        this.pickListener = listener;
    }

    /**
     * Bildschirm-Position dieser Ansicht neu messen. Muss laufen,
     * bevor gezeichnet oder eine Berührung ausgewertet wird — die
     * Fenster-Position kann sich zwischen zwei Auswahlvorgängen
     * ändern (Falten, Drehen, Insets des Geräts).
     */
    private void refreshOrigin() {
        getLocationOnScreen(locationTmp);
        originX = locationTmp[0];
        originY = locationTmp[1];
    }

    /** Aktuell gemessener Fenster-Versatz (Bildschirm-Koordinaten der Ecke). */
    public int[] screenOrigin() {
        refreshOrigin();
        return new int[]{originX, originY};
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        refreshOrigin();
        canvas.save();
        // Element-Grenzen sind Bildschirm-Koordinaten; die Leinwand
        // beginnt an der Fenster-Ecke. Um den gemessenen Versatz
        // zurückrechnen, damit jedes Rechteck am echten Ort landet.
        canvas.translate(-originX, -originY);
        for (ScreenReader.TextElement element : elements) {
            if (element.bounds != null) {
                canvas.drawRect(element.bounds, fillPaint);
                canvas.drawRect(element.bounds, strokePaint);
            }
        }
        if (collectMode) {
            // Nummern-Badges in Tipp-Reihenfolge (1, 2, 3 …) an der
            // linken oberen Ecke jedes gesammelten Elements.
            float radius = 13 * getResources().getDisplayMetrics().density;
            for (int i = 0; i < picked.size(); i++) {
                Rect bounds = picked.get(i).bounds;
                if (bounds == null) {
                    continue;
                }
                float cx = bounds.left + radius * 0.7f;
                float cy = bounds.top + radius * 0.7f;
                canvas.drawCircle(cx, cy, radius, badgePaint);
                String number = String.valueOf(i + 1);
                float textY = cy - (badgeTextPaint.ascent()
                        + badgeTextPaint.descent()) / 2f;
                canvas.drawText(number, cx, textY, badgeTextPaint);
            }
        }
        canvas.restore();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
        }
        if (event.getAction() == MotionEvent.ACTION_UP) {
            float slop = 24 * getResources().getDisplayMetrics().density;
            if (Math.abs(event.getX() - downX) > slop
                    || Math.abs(event.getY() - downY) > slop) {
                dismissIfNothingCollected();
                return true;
            }
            refreshOrigin();
            // Berührung kommt in Fenster-Koordinaten; für den Vergleich
            // mit den Element-Grenzen in Bildschirm-Koordinaten umrechnen.
            int x = Math.round(event.getX()) + originX;
            int y = Math.round(event.getY()) + originY;
            ScreenReader.TextElement best = null;
            long bestArea = Long.MAX_VALUE;
            for (ScreenReader.TextElement element : elements) {
                Rect bounds = element.bounds;
                if (bounds != null && bounds.contains(x, y)) {
                    long area = (long) bounds.width() * bounds.height();
                    if (area < bestArea) {
                        bestArea = area;
                        best = element;
                    }
                }
            }
            if (best != null) {
                if (collectMode) {
                    boolean nowPicked;
                    if (picked.contains(best)) {
                        picked.remove(best);
                        nowPicked = false;
                    } else {
                        picked.add(best);
                        nowPicked = true;
                    }
                    invalidate();
                    if (toggleListener != null) {
                        toggleListener.onToggle(best, nowPicked, picked.size());
                    }
                } else if (pickListener != null) {
                    pickListener.onPick(best);
                }
            } else {
                dismissIfNothingCollected();
            }
        }
        // Jede Berührung verbrauchen: Nichts fällt auf die App darunter
        // durch, solange der Auswahlmodus aktiv ist.
        return true;
    }

    /** Bereits Gesammeltes geht durch ein Verwischen nicht verloren. */
    private void dismissIfNothingCollected() {
        if (dismissListener != null && picked.isEmpty()) {
            dismissListener.run();
        }
    }
}
