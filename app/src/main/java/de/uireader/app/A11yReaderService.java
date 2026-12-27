package de.uireader.app;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.accessibilityservice.GestureDescription;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.List;

/**
 * Zweite Lese-Engine von Copy Screen Text: ein eigener
 * AccessibilityService, der auf Anforderung den Baum des aktiven
 * Fensters über {@link #getRootInActiveWindow()} liest.
 *
 * Vorteil gegenüber dem Shizuku-Modus: keine externe App und keine
 * Shell nötig — der Dienst läuft komplett in der eigenen App.
 * Nachteil: Der Nutzer muss den Dienst einmal in den
 * Bedienungshilfen-Einstellungen einschalten (bei per APK installierten
 * Apps unter Android 13+ ggf. erst nach „Eingeschränkte Einstellungen
 * zulassen" in den App-Infos).
 *
 * Der Dienst wertet keine Ereignisse aus und führt keine Gesten aus;
 * er liest ausschließlich, wenn Activity oder BubbleService ihn über
 * die statischen Methoden hier anfordern. Die Kommunikation läuft über
 * die statische Instanz (Holder), die in onServiceConnected gesetzt und
 * beim Beenden/Entbinden wieder gelöscht wird.
 *
 * Filterlogik wie im Shizuku-Modus: Auto = Paket des aktiven Fensters,
 * optional festes Ziel-Paket; findet sich kein Knoten des Ziel-Pakets,
 * werden ersatzweise alle Knoten übernommen.
 */
public class A11yReaderService extends AccessibilityService {

    /** Obergrenze gegen pathologische Bäume. */
    private static final int MAX_NODES = 5000;

    private static volatile A11yReaderService instance;

    @Override
    protected void attachBaseContext(Context newBase) {
        // Gewählte App-Sprache (LocaleSupport) auch für die Meldungen
        // dieses Dienstes anwenden (String-Ressourcen DE/EN).
        super.attachBaseContext(LocaleSupport.wrap(newBase));
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (instance == this) {
            instance = null;
        }
        return super.onUnbind(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Bewusst leer: Gelesen wird nur auf Anforderung, nicht auf
        // Ereignisse hin. Die Ereignistypen in der Config sind das
        // Minimum, damit der Dienst als aktiv gilt.
    }

    @Override
    public void onInterrupt() {
        // Nichts zu unterbrechen — der Dienst gibt kein Feedback aus.
    }

    /** Läuft der Dienst und ist er verbunden? */
    public static boolean isActive() {
        return instance != null;
    }

    private static String packageOf(AccessibilityNodeInfo node) {
        CharSequence pkg = node != null ? node.getPackageName() : null;
        return pkg != null ? pkg.toString() : null;
    }

    /**
     * Wurzel des WIRKLICH aktiven Fensters (seit v1.14.1). Bis v1.14
     * verließ sich der Dienst allein auf {@code getRootInActiveWindow()}
     * — dessen „aktives Fenster" der Plattform kann nach schnellen
     * App-Wechseln hinterherhinken; auf einem Testgerät lieferte die
     * Auswahl so den Baum eines Hintergrund-Fensters (Vivaldi),
     * während vorn der Installer zu sehen war. Deshalb jetzt die
     * Gegenprobe über die Fensterliste ({@code getWindows()}, per
     * flagRetrieveInteractiveWindows in der Dienst-Konfiguration
     * freigeschaltet): Das Anwendungsfenster mit {@code isActive()}
     * ist das Fenster, das die Eingaben bekommt. Weichen beide
     * Angaben im Paket voneinander ab, gewinnt das isActive-Fenster
     * und die Korrektur wird ins Diagnose-Protokoll geschrieben.
     * Der Aufrufer besitzt die zurückgegebene Wurzel und recycelt sie.
     */
    private static AccessibilityNodeInfo obtainActiveRoot(A11yReaderService service) {
        AccessibilityNodeInfo fromActiveCall = null;
        try {
            fromActiveCall = service.getRootInActiveWindow();
        } catch (Throwable ignored) {
        }
        AccessibilityNodeInfo fromWindowList = null;
        List<AccessibilityWindowInfo> windows = null;
        try {
            windows = service.getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo window : windows) {
                    if (window != null
                            && window.getType() == AccessibilityWindowInfo.TYPE_APPLICATION
                            && window.isActive()) {
                        fromWindowList = window.getRoot();
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (windows != null) {
                for (AccessibilityWindowInfo window : windows) {
                    try {
                        window.recycle();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        if (fromWindowList == null) {
            return fromActiveCall;
        }
        if (fromActiveCall == null) {
            return fromWindowList;
        }
        String pkgCall = packageOf(fromActiveCall);
        String pkgList = packageOf(fromWindowList);
        if (pkgList != null && !pkgList.equals(pkgCall)) {
            DiagLog.log(service, "A11y-Fensterwahl korrigiert: rootInActiveWindow="
                    + pkgCall + " isActive-Fenster=" + pkgList);
            fromActiveCall.recycle();
            return fromWindowList;
        }
        fromWindowList.recycle();
        return fromActiveCall;
    }

    /**
     * Scrollt das aktive Fenster einen Schritt weiter (vorwärts =
     * Inhalt wandert nach oben, wie beim Weiterlesen) oder zurück
     * (seit v1.14, für den Scroll-Stich der Umfang-Auswahl „Alles" /
     * „Ab hier bis Ende"). Gesucht wird der grösste scrollbare Knoten
     * des Fensters; auf ihm läuft die Standard-Scroll-Aktion der
     * Bedienungshilfe. true, wenn eine Scroll-Aktion angenommen wurde.
     */
    public static boolean scrollActiveWindow(boolean forward) {
        A11yReaderService service = instance;
        if (service == null) {
            return false;
        }
        AccessibilityNodeInfo root = null;
        AccessibilityNodeInfo best = null;
        try {
            root = obtainActiveRoot(service);
            if (root == null) {
                return false;
            }
            Deque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
            stack.push(root);
            long bestArea = -1;
            int visited = 0;
            while (!stack.isEmpty() && visited < MAX_NODES) {
                AccessibilityNodeInfo node = stack.pop();
                visited++;
                boolean keep = false;
                try {
                    if (node.isScrollable()) {
                        Rect rect = new Rect();
                        node.getBoundsInScreen(rect);
                        long area = (long) rect.width() * rect.height();
                        if (area > bestArea) {
                            if (best != null && best != root) {
                                best.recycle();
                            }
                            best = node;
                            bestArea = area;
                            keep = true;
                        }
                    }
                    int childCount = node.getChildCount();
                    for (int i = childCount - 1; i >= 0; i--) {
                        AccessibilityNodeInfo child = node.getChild(i);
                        if (child != null) {
                            stack.push(child);
                        }
                    }
                } catch (Throwable ignored) {
                    // Einzelne defekte Knoten überspringen.
                } finally {
                    if (!keep && node != root) {
                        node.recycle();
                    }
                }
            }
            while (!stack.isEmpty()) {
                stack.pop().recycle();
            }
            if (best == null) {
                return false;
            }
            return best.performAction(forward
                    ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
        } catch (Throwable t) {
            return false;
        } finally {
            if (best != null && best != root) {
                best.recycle();
            }
            if (root != null) {
                root.recycle();
            }
        }
    }

    /**
     * Text in das Eingabefeld des aktiven Fensters setzen (seit v2.0):
     * das fokussierte Feld, sonst das unterste. Vorhandener Text bleibt
     * stehen. Passwortfelder sind ausgenommen, abgeschickt wird nichts.
     */
    static boolean insertText(String target, String text) {
        A11yReaderService service = instance;
        if (service == null) {
            return false;
        }
        AccessibilityNodeInfo root = obtainActiveRoot(service);
        if (root == null || !target.equals(packageOf(root))) {
            return false;
        }
        AccessibilityNodeInfo best = null;
        int bestBottom = -1;
        Deque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        int visited = 0;
        while (!stack.isEmpty() && visited++ < MAX_NODES) {
            AccessibilityNodeInfo node = stack.pop();
            if (node.isEditable() && !node.isPassword() && node.isVisibleToUser()) {
                Rect bounds = new Rect();
                node.getBoundsInScreen(bounds);
                int rank = node.isFocused() ? Integer.MAX_VALUE : bounds.bottom;
                if (rank > bestBottom) {
                    best = node;
                    bestBottom = rank;
                }
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) {
                    stack.push(child);
                }
            }
        }
        if (best == null) {
            return false;
        }
        CharSequence old = best.isShowingHintText() ? null : best.getText();
        String before = old == null ? "" : old.toString().trim();
        Bundle arguments = new Bundle();
        arguments.putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                before.isEmpty() ? text : before + " " + text);
        return best.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments);
    }

    /** Paket des aktiven Fensters, oder null, wenn keines lesbar ist. */
    public static String getActivePackage() {
        A11yReaderService service = instance;
        if (service == null) {
            return null;
        }
        AccessibilityNodeInfo root = null;
        try {
            root = obtainActiveRoot(service);
            if (root == null || root.getPackageName() == null) {
                return null;
            }
            return root.getPackageName().toString();
        } catch (Throwable t) {
            return null;
        } finally {
            if (root != null) {
                root.recycle();
            }
        }
    }

    /**
     * Liest den Baum des aktiven Fensters und extrahiert die Textwerte
     * in Dokumentreihenfolge. Ist target gesetzt, werden nur Knoten
     * dieses Pakets übernommen. Liegt ein anderes Fenster vorn, ist das
     * seit v2.0 ein Fehler — wie im Shizuku-Modus.
     */
    public static ScreenReader.ReadResult readWindowText(Context context, String target) {
        A11yReaderService service = instance;
        if (service == null) {
            return ScreenReader.ReadResult.failure(
                    context.getString(R.string.error_a11y_service_inactive));
        }
        AccessibilityNodeInfo root = null;
        try {
            root = obtainActiveRoot(service);
            if (root == null) {
                return ScreenReader.ReadResult.failure(
                        context.getString(R.string.error_no_active_window));
            }
            String rootPackage = root.getPackageName() != null
                    ? root.getPackageName().toString() : null;
            Extraction extraction = extract(root, target);
            if (target != null && !extraction.targetTexts.isEmpty()) {
                return ScreenReader.ReadResult.success(
                        String.join("\n", extraction.targetTexts),
                        context.getString(R.string.note_read_from, target));
            }
            if (!extraction.allTexts.isEmpty()) {
                if (target == null || target.equals(rootPackage)) {
                    return ScreenReader.ReadResult.success(
                            String.join("\n", extraction.allTexts),
                            context.getString(R.string.note_read_from,
                                    rootPackage != null ? rootPackage : "?"));
                }
                // Falsches Fenster: nichts kopieren statt fremden Text
                // (gleiche Regel wie im Shizuku-Modus seit v1.14.1).
                return ScreenReader.ReadResult.failure(
                        context.getString(R.string.error_target_not_in_dump));
            }
            return ScreenReader.ReadResult.failure(
                    context.getString(R.string.error_no_text_in_window));
        } catch (Throwable t) {
            return ScreenReader.ReadResult.failure(context.getString(
                    R.string.error_a11y_read_failed, t.getMessage()));
        } finally {
            if (root != null) {
                root.recycle();
            }
        }
    }

    private static class Extraction {
        final List<String> allTexts = new ArrayList<>();
        final List<String> targetTexts = new ArrayList<>();
    }

    /**
     * Wie {@link #readWindowText}, liefert aber die Textelemente samt
     * ihrer Bildschirm-Grenzen ({@code getBoundsInScreen()}) für die
     * Stück-Auswahl der schwebenden Schaltfläche. Gleiche Filterlogik:
     * Ziel-Paket bevorzugt, sonst alle Elemente des Fensters.
     */
    public static ScreenReader.ElementsResult readWindowElements(Context context,
                                                                   String target) {
        A11yReaderService service = instance;
        if (service == null) {
            return ScreenReader.ElementsResult.failure(
                    context.getString(R.string.error_a11y_service_inactive));
        }
        AccessibilityNodeInfo root = null;
        try {
            root = obtainActiveRoot(service);
            if (root == null) {
                return ScreenReader.ElementsResult.failure(
                        context.getString(R.string.error_no_active_window));
            }
            Rect rootRect = new Rect();
            root.getBoundsInScreen(rootRect);
            Rect rootBounds = rootRect.width() > 0 && rootRect.height() > 0
                    ? rootRect : null;
            String rootPackage = packageOf(root);
            ElementExtraction extraction = extractElements(root, target);
            if (target != null && !extraction.targetElements.isEmpty()) {
                return ScreenReader.ElementsResult.success(
                        extraction.targetElements, rootBounds, rootPackage);
            }
            if (!extraction.allElements.isEmpty()
                    && target != null && !target.equals(rootPackage)) {
                return ScreenReader.ElementsResult.failure(
                        context.getString(R.string.error_target_not_in_dump));
            }
            if (!extraction.allElements.isEmpty()) {
                return ScreenReader.ElementsResult.success(
                        extraction.allElements, rootBounds, rootPackage);
            }
            return ScreenReader.ElementsResult.failure(
                    context.getString(R.string.error_no_text_in_window));
        } catch (Throwable t) {
            return ScreenReader.ElementsResult.failure(context.getString(
                    R.string.error_a11y_read_failed, t.getMessage()));
        } finally {
            if (root != null) {
                root.recycle();
            }
        }
    }

    private static class ElementExtraction {
        final List<ScreenReader.TextElement> allElements = new ArrayList<>();
        final List<ScreenReader.TextElement> targetElements = new ArrayList<>();
    }

    /**
     * Wie {@link #extract}, sammelt aber TextElemente mit Grenzen.
     * Folge-Duplikate mit identischem Text UND identischen Grenzen
     * werden je Liste zusammengefasst; derselbe Text an anderer Stelle
     * bleibt ein eigenes Element. Knoten ohne brauchbare Geometrie
     * bekommen bounds = null (die Auswahl fällt dann auf die Liste
     * zurück).
     */
    private static ElementExtraction extractElements(AccessibilityNodeInfo root,
                                                     String target) {
        ElementExtraction result = new ElementExtraction();
        Deque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        boolean first = true;
        String lastAllText = null;
        Rect lastAllBounds = null;
        String lastTargetText = null;
        Rect lastTargetBounds = null;
        int visited = 0;
        while (!stack.isEmpty() && visited < MAX_NODES) {
            AccessibilityNodeInfo node = stack.pop();
            boolean isRoot = first;
            first = false;
            visited++;
            try {
                CharSequence pkgSeq = node.getPackageName();
                String nodePackage = pkgSeq != null ? pkgSeq.toString() : null;
                String value = nodeText(node);
                if (value != null) {
                    value = value.trim();
                    if (!value.isEmpty()) {
                        Rect rect = new Rect();
                        node.getBoundsInScreen(rect);
                        Rect bounds = rect.width() > 0 && rect.height() > 0
                                ? new Rect(rect) : null;
                        ScreenReader.TextElement element =
                                new ScreenReader.TextElement(value, bounds);
                        boolean dupAll = value.equals(lastAllText)
                                && (bounds == null ? lastAllBounds == null
                                                   : bounds.equals(lastAllBounds));
                        if (!dupAll) {
                            result.allElements.add(element);
                            lastAllText = value;
                            lastAllBounds = bounds;
                        }
                        if (target != null && target.equals(nodePackage)) {
                            boolean dupTarget = value.equals(lastTargetText)
                                    && (bounds == null ? lastTargetBounds == null
                                                       : bounds.equals(lastTargetBounds));
                            if (!dupTarget) {
                                result.targetElements.add(element);
                                lastTargetText = value;
                                lastTargetBounds = bounds;
                            }
                        }
                    }
                }
                int childCount = node.getChildCount();
                List<AccessibilityNodeInfo> children = new ArrayList<>(childCount);
                for (int i = 0; i < childCount; i++) {
                    AccessibilityNodeInfo child = node.getChild(i);
                    if (child != null) {
                        children.add(child);
                    }
                }
                for (int i = children.size() - 1; i >= 0; i--) {
                    stack.push(children.get(i));
                }
            } catch (Throwable ignored) {
                // Einzelne defekte Knoten überspringen.
            } finally {
                if (!isRoot) {
                    node.recycle();
                }
            }
        }
        while (!stack.isEmpty()) {
            stack.pop().recycle();
        }
        return result;
    }

    /**
     * Ein einziger Durchlauf (Tiefensuche in Dokumentreihenfolge), der
     * gleichzeitig alle Texte und — falls ein Ziel-Paket gesetzt ist —
     * die Texte dieses Pakets sammelt. Folge-Duplikate werden je Liste
     * zusammengefasst. Alle Knoten außer der Wurzel werden recycelt;
     * die Wurzel recycelt der Aufrufer.
     */
    private static Extraction extract(AccessibilityNodeInfo root, String target) {
        Extraction result = new Extraction();
        Deque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        boolean first = true;
        String lastAll = null;
        String lastTarget = null;
        int visited = 0;
        while (!stack.isEmpty() && visited < MAX_NODES) {
            AccessibilityNodeInfo node = stack.pop();
            boolean isRoot = first;
            first = false;
            visited++;
            try {
                CharSequence pkgSeq = node.getPackageName();
                String nodePackage = pkgSeq != null ? pkgSeq.toString() : null;
                String value = nodeText(node);
                if (value != null) {
                    value = value.trim();
                    if (!value.isEmpty()) {
                        if (!value.equals(lastAll)) {
                            result.allTexts.add(value);
                            lastAll = value;
                        }
                        if (target != null && target.equals(nodePackage)
                                && !value.equals(lastTarget)) {
                            result.targetTexts.add(value);
                            lastTarget = value;
                        }
                    }
                }
                int childCount = node.getChildCount();
                List<AccessibilityNodeInfo> children = new ArrayList<>(childCount);
                for (int i = 0; i < childCount; i++) {
                    AccessibilityNodeInfo child = node.getChild(i);
                    if (child != null) {
                        children.add(child);
                    }
                }
                // Umgekehrt auf den Stapel -> Kinder kommen in
                // Dokumentreihenfolge wieder heraus.
                for (int i = children.size() - 1; i >= 0; i--) {
                    stack.push(children.get(i));
                }
            } catch (Throwable ignored) {
                // Einzelne defekte Knoten überspringen.
            } finally {
                if (!isRoot) {
                    node.recycle();
                }
            }
        }
        // Restliche, wegen der Obergrenze nicht besuchte Knoten freigeben.
        while (!stack.isEmpty()) {
            stack.pop().recycle();
        }
        return result;
    }

    /** Text des Knotens; ersatzweise die Inhaltsbeschreibung, wenn der Text leer ist. */
    private static String nodeText(AccessibilityNodeInfo node) {
        CharSequence text = node.getText();
        if (text != null && text.toString().trim().length() > 0) {
            return text.toString();
        }
        CharSequence description = node.getContentDescription();
        if (description != null && description.toString().trim().length() > 0) {
            return description.toString();
        }
        return null;
    }

    /**
     * Langsam ziehen, dann kurz ruhen und erst danach loslassen, damit
     * nichts nachläuft (seit v2.0.3). Nicht auf dem Haupt-Thread rufen.
     */
    static boolean dragSlowly(int x, int fromY, int toY) {
        A11yReaderService service = instance;
        if (service == null) {
            return false;
        }
        Path move = new Path();
        move.moveTo(x, fromY);
        move.lineTo(x, toY);
        Path rest = new Path();
        rest.moveTo(x, toY);
        rest.lineTo(x, toY - 1);
        GestureDescription.StrokeDescription first =
                new GestureDescription.StrokeDescription(move, 0, 600, true);
        GestureDescription.StrokeDescription second =
                first.continueStroke(rest, 0, 300, false);
        return perform(service, first) && perform(service, second);
    }

    private static boolean perform(A11yReaderService service,
                                   GestureDescription.StrokeDescription stroke) {
        CountDownLatch done = new CountDownLatch(1);
        boolean[] completed = {false};
        boolean accepted = service.dispatchGesture(
                new GestureDescription.Builder().addStroke(stroke).build(),
                new GestureResultCallback() {
                    @Override
                    public void onCompleted(GestureDescription description) {
                        completed[0] = true;
                        done.countDown();
                    }

                    @Override
                    public void onCancelled(GestureDescription description) {
                        done.countDown();
                    }
                }, null);
        try {
            return accepted && done.await(3, TimeUnit.SECONDS) && completed[0];
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Bildschirm-Aufnahme (ab Android 11); null, wenn nicht möglich. */
    static Bitmap screenshot() {
        A11yReaderService service = instance;
        if (service == null || Build.VERSION.SDK_INT < 30) {
            return null;
        }
        CountDownLatch done = new CountDownLatch(1);
        Bitmap[] result = {null};
        try {
            service.takeScreenshot(android.view.Display.DEFAULT_DISPLAY, Runnable::run,
                    new TakeScreenshotCallback() {
                        @Override
                        public void onSuccess(ScreenshotResult shot) {
                            try (android.hardware.HardwareBuffer buffer =
                                         shot.getHardwareBuffer()) {
                                Bitmap hardware = Bitmap.wrapHardwareBuffer(
                                        buffer, shot.getColorSpace());
                                if (hardware != null) {
                                    result[0] = hardware.copy(
                                            Bitmap.Config.ARGB_8888, false);
                                }
                            } finally {
                                done.countDown();
                            }
                        }

                        @Override
                        public void onFailure(int errorCode) {
                            DiagLog.log(service, "Aufnahme abgelehnt: " + errorCode);
                            done.countDown();
                        }
                    });
            done.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            DiagLog.log(service, "Aufnahme nicht möglich: " + e);
        }
        return result[0];
    }
}
