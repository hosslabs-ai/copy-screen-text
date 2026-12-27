package de.uireader.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;

/**
 * Auswahl-Rahmen (seit v1.14, dritter Auswahlmodus und der Hauptweg
 * für Teil-Kopien): Der Nutzer zieht das Rechteck selbst mit dem
 * Finger auf — von einer Ecke zur anderen, wie beim Zuschnitt-Werkzeug
 * einer Foto-App. Danach lässt es sich an Ecken und Kanten feinziehen
 * und innen angefasst verschieben; ein neuer Wisch ausserhalb des
 * Rahmens zeichnet ihn neu. Die Element-Vorauswahl ist nur die
 * Alternative, der Rahmen verlässt sich nicht auf sie. Ausserhalb des
 * Rahmens ist die Fläche abgedunkelt, damit der gewählte Bereich
 * heraussticht. Der BubbleService fragt beim „OK" die Rahmen-Grenzen
 * in Bildschirm-Koordinaten ab ({@link #frameOnScreen()}) und sammelt
 * alle Textelemente ein, deren Grenzen den Rahmen schneiden.
 *
 * Koordinaten wie bei der {@link SelectionOverlayView}: Der Rahmen
 * selbst wird in fensterlokalen Koordinaten geführt; für den Abgleich
 * mit den Element-Grenzen (Bildschirm-Koordinaten) misst die Ansicht
 * ihre echte Position per {@link #getLocationOnScreen(int[])}.
 */
public class FrameSelectionView extends View {

    /** Wird gerufen, sobald ein gültiger Rahmen aufgezogen ist. */
    public interface OnFrameStateListener {
        void onFrameReady();
    }

    private OnFrameStateListener stateListener;
    /** Kurzer Tipp, bevor ein Rahmen steht: Auswahl beenden (seit v2.0). */
    private Runnable dismissListener;

    private final float density;
    private final Paint dimPaint = new Paint();
    private final Paint fillPaint = new Paint();
    private final Paint borderPaint = new Paint();
    private final Paint handlePaint = new Paint();
    private final Paint handleStrokePaint = new Paint();

    /** Rahmen in fensterlokalen Koordinaten. */
    private final Rect frame = new Rect();
    /** Erst wahr, wenn der Nutzer ein Rechteck aufgezogen hat. */
    private boolean frameDefined = false;
    /** Läuft gerade der erste Aufzieh-Wisch (oder ein Neu-Zeichnen)? */
    private boolean drawing = false;
    /** Ankerpunkt des laufenden Aufzieh-Wischs. */
    private float anchorX;
    private float anchorY;
    /** Rahmen vor einem Neu-Zeichnen (falls der neue Wisch zu klein
     *  ausfällt, bleibt der alte stehen). */
    private final Rect frameBeforeRedraw = new Rect();
    private boolean hadFrameBeforeRedraw = false;

    /** Kleinster Rahmen: eine einzelne kurze Textzeile muss hineinpassen
     *  (bis v1.14 wurden flache Rahmen unter 40 dp still verworfen). */
    private static final int MIN_WIDTH_DP = 24;
    private static final int MIN_HEIGHT_DP = 14;

    // Zieh-Zustand
    private static final int DRAG_NONE = 0;
    private static final int DRAG_MOVE = 1;
    private static final int DRAG_TL = 2;
    private static final int DRAG_TR = 3;
    private static final int DRAG_BL = 4;
    private static final int DRAG_BR = 5;
    private static final int DRAG_TOP = 6;
    private static final int DRAG_BOTTOM = 7;
    private static final int DRAG_LEFT = 8;
    private static final int DRAG_RIGHT = 9;
    private int dragMode = DRAG_NONE;
    private float lastX;
    private float lastY;

    public FrameSelectionView(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        dimPaint.setColor(0x66000000);
        dimPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(0x22DE6B64);
        fillPaint.setStyle(Paint.Style.FILL);
        borderPaint.setColor(0xFFDE6B64);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(3 * density);
        handlePaint.setColor(0xFFDE6B64);
        handlePaint.setStyle(Paint.Style.FILL);
        handleStrokePaint.setColor(0xFF26221C);
        handleStrokePaint.setStyle(Paint.Style.STROKE);
        handleStrokePaint.setStrokeWidth(2 * density);
    }

    private int dp(float value) {
        return Math.round(value * density);
    }

    public void setOnDismissListener(Runnable listener) {
        this.dismissListener = listener;
    }

    public void setOnFrameStateListener(OnFrameStateListener listener) {
        this.stateListener = listener;
    }

    /** Hat der Nutzer schon ein gültiges Rechteck aufgezogen? */
    public boolean hasFrame() {
        return frameDefined;
    }

    /** Rahmen-Grenzen in Bildschirm-Koordinaten (für den Element-Abgleich). */
    public Rect frameOnScreen() {
        int[] location = new int[2];
        getLocationOnScreen(location);
        return new Rect(frame.left + location[0], frame.top + location[1],
                frame.right + location[0], frame.bottom + location[1]);
    }

    private final int[] locationTmp = new int[2];

    /**
     * Aktuell gemessener Fenster-Versatz (Bildschirm-Koordinaten der
     * linken oberen Ecke dieser Ansicht) — Gegenstück zu
     * {@code SelectionOverlayView.screenOrigin()}, für das Diagnose-
     * Protokoll des Bereichs-Overlays (seit v1.14.1).
     */
    public int[] screenOrigin() {
        getLocationOnScreen(locationTmp);
        return new int[]{locationTmp[0], locationTmp[1]};
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!frameDefined && !drawing) {
            // Noch kein Rechteck: nichts zeichnen, die Hinweisleiste
            // des BubbleService sagt, was zu tun ist.
            return;
        }
        int w = getWidth();
        int h = getHeight();
        // Ausserhalb abdunkeln (vier Streifen um den Rahmen).
        canvas.drawRect(0, 0, w, frame.top, dimPaint);
        canvas.drawRect(0, frame.bottom, w, h, dimPaint);
        canvas.drawRect(0, frame.top, frame.left, frame.bottom, dimPaint);
        canvas.drawRect(frame.right, frame.top, w, frame.bottom, dimPaint);
        // Rahmen selbst: leichte Füllung, kräftige Kontur.
        canvas.drawRect(frame, fillPaint);
        canvas.drawRect(frame, borderPaint);
        if (!frameDefined) {
            return; // Beim Aufziehen noch keine Griffe.
        }
        int half = dp(11);
        int[] xs = {frame.left, frame.centerX(), frame.right};
        int[] ys = {frame.top, frame.centerY(), frame.bottom};
        for (int x : xs) {
            for (int y : ys) {
                if (x == frame.centerX() && y == frame.centerY()) {
                    continue;
                }
                canvas.drawRect(x - half, y - half, x + half, y + half, handlePaint);
                canvas.drawRect(x - half, y - half, x + half, y + half, handleStrokePaint);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                int mode = frameDefined ? hitMode(x, y) : DRAG_NONE;
                if (mode == DRAG_NONE) {
                    // Aufziehen: erster Wisch überhaupt oder ein neuer
                    // Wisch ausserhalb des bestehenden Rahmens.
                    frameBeforeRedraw.set(frame);
                    hadFrameBeforeRedraw = frameDefined;
                    drawing = true;
                    anchorX = x;
                    anchorY = y;
                    frame.set(Math.round(x), Math.round(y),
                            Math.round(x), Math.round(y));
                    dragMode = DRAG_NONE;
                    invalidate();
                    return true;
                }
                dragMode = mode;
                lastX = x;
                lastY = y;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (drawing) {
                    frame.set(Math.min(Math.round(anchorX), Math.round(x)),
                            Math.min(Math.round(anchorY), Math.round(y)),
                            Math.max(Math.round(anchorX), Math.round(x)),
                            Math.max(Math.round(anchorY), Math.round(y)));
                    invalidate();
                    return true;
                }
                if (dragMode == DRAG_NONE) {
                    return true;
                }
                int dx = Math.round(x - lastX);
                int dy = Math.round(y - lastY);
                lastX = x;
                lastY = y;
                applyDrag(dx, dy);
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (drawing) {
                    drawing = false;
                    if (frame.width() >= dp(MIN_WIDTH_DP)
                            && frame.height() >= dp(MIN_HEIGHT_DP)) {
                        frameDefined = true;
                        if (stateListener != null) {
                            stateListener.onFrameReady();
                        }
                    } else if (hadFrameBeforeRedraw) {
                        // Zu kleiner Neu-Wisch: alten Rahmen behalten.
                        frame.set(frameBeforeRedraw);
                    } else {
                        frameDefined = false;
                        if (dismissListener != null && frame.width() < dp(8)
                                && frame.height() < dp(8)) {
                            dismissListener.run();
                            return true;
                        }
                    }
                    invalidate();
                    return true;
                }
                dragMode = DRAG_NONE;
                return true;
            default:
                return true;
        }
    }

    /** Welche Zone wurde getroffen? Griffe schlagen „innen" (Verschieben). */
    private int hitMode(float x, float y) {
        int zone = dp(30);
        // Nach innen reichen die Griffe höchstens über ein Viertel des
        // Rahmens, sonst liessen sich flache Rahmen nie verschieben.
        int inX = Math.min(zone, frame.width() / 4);
        int inY = Math.min(zone, frame.height() / 4);
        boolean nearLeft = x >= frame.left - zone && x <= frame.left + inX;
        boolean nearRight = x >= frame.right - inX && x <= frame.right + zone;
        boolean nearTop = y >= frame.top - zone && y <= frame.top + inY;
        boolean nearBottom = y >= frame.bottom - inY && y <= frame.bottom + zone;
        boolean nearCenterX = Math.abs(x - frame.centerX()) <= inX;
        boolean nearCenterY = Math.abs(y - frame.centerY()) <= inY;
        if (nearLeft && nearTop) return DRAG_TL;
        if (nearRight && nearTop) return DRAG_TR;
        if (nearLeft && nearBottom) return DRAG_BL;
        if (nearRight && nearBottom) return DRAG_BR;
        if (nearTop && nearCenterX) return DRAG_TOP;
        if (nearBottom && nearCenterX) return DRAG_BOTTOM;
        if (nearLeft && nearCenterY) return DRAG_LEFT;
        if (nearRight && nearCenterY) return DRAG_RIGHT;
        if (frame.contains(Math.round(x), Math.round(y))) return DRAG_MOVE;
        return DRAG_NONE;
    }

    /** Ziehen anwenden; Mindestgrösse und Bildschirmränder einhalten. */
    private void applyDrag(int dx, int dy) {
        int minWidth = dp(MIN_WIDTH_DP);
        int minHeight = dp(MIN_HEIGHT_DP);
        int margin = dp(4);
        int maxX = getWidth() - margin;
        int maxY = getHeight() - margin;
        switch (dragMode) {
            case DRAG_MOVE:
                int w = frame.width();
                int h = frame.height();
                int left = clamp(frame.left + dx, margin, maxX - w);
                int top = clamp(frame.top + dy, margin, maxY - h);
                frame.set(left, top, left + w, top + h);
                break;
            case DRAG_TL:
                frame.left = clamp(frame.left + dx, margin, frame.right - minWidth);
                frame.top = clamp(frame.top + dy, margin, frame.bottom - minHeight);
                break;
            case DRAG_TR:
                frame.right = clamp(frame.right + dx, frame.left + minWidth, maxX);
                frame.top = clamp(frame.top + dy, margin, frame.bottom - minHeight);
                break;
            case DRAG_BL:
                frame.left = clamp(frame.left + dx, margin, frame.right - minWidth);
                frame.bottom = clamp(frame.bottom + dy, frame.top + minHeight, maxY);
                break;
            case DRAG_BR:
                frame.right = clamp(frame.right + dx, frame.left + minWidth, maxX);
                frame.bottom = clamp(frame.bottom + dy, frame.top + minHeight, maxY);
                break;
            case DRAG_TOP:
                frame.top = clamp(frame.top + dy, margin, frame.bottom - minHeight);
                break;
            case DRAG_BOTTOM:
                frame.bottom = clamp(frame.bottom + dy, frame.top + minHeight, maxY);
                break;
            case DRAG_LEFT:
                frame.left = clamp(frame.left + dx, margin, frame.right - minWidth);
                break;
            case DRAG_RIGHT:
                frame.right = clamp(frame.right + dx, frame.left + minWidth, maxX);
                break;
            default:
                break;
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
