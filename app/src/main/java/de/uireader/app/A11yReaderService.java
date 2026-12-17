package de.uireader.app;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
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

    /** Paket des aktiven Fensters, oder null, wenn keines lesbar ist. */
    public static String getActivePackage() {
        A11yReaderService service = instance;
        if (service == null) {
            return null;
        }
        AccessibilityNodeInfo root = null;
        try {
            root = service.getRootInActiveWindow();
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
     * dieses Pakets übernommen; gibt es davon keine, fallen wir auf alle
     * Knoten zurück (mit Hinweis im Erfolgsvermerk) — wie im
     * Shizuku-Modus.
     */
    public static ScreenReader.ReadResult readWindowText(Context context, String target) {
        A11yReaderService service = instance;
        if (service == null) {
            return ScreenReader.ReadResult.failure(
                    context.getString(R.string.error_a11y_service_inactive));
        }
        AccessibilityNodeInfo root = null;
        try {
            root = service.getRootInActiveWindow();
            if (root == null) {
                return ScreenReader.ReadResult.failure(
                        service.getString(R.string.error_no_active_window));
            }
            String rootPackage = root.getPackageName() != null
                    ? root.getPackageName().toString() : null;
            Extraction extraction = extract(root, target);
            if (target != null && !extraction.targetTexts.isEmpty()) {
                return ScreenReader.ReadResult.success(
                        String.join("\n", extraction.targetTexts),
                        service.getString(R.string.note_read_from, target));
            }
            if (!extraction.allTexts.isEmpty()) {
                if (target == null || target.equals(rootPackage)) {
                    return ScreenReader.ReadResult.success(
                            String.join("\n", extraction.allTexts),
                            service.getString(R.string.note_read_from,
                                    rootPackage != null ? rootPackage : "?"));
                }
                return ScreenReader.ReadResult.success(
                        String.join("\n", extraction.allTexts),
                        service.getString(R.string.note_target_not_in_window));
            }
            return ScreenReader.ReadResult.failure(
                    service.getString(R.string.error_no_text_in_window));
        } catch (Throwable t) {
            return ScreenReader.ReadResult.failure(service.getString(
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
            root = service.getRootInActiveWindow();
            if (root == null) {
                return ScreenReader.ElementsResult.failure(
                        service.getString(R.string.error_no_active_window));
            }
            Rect rootRect = new Rect();
            root.getBoundsInScreen(rootRect);
            Rect rootBounds = rootRect.width() > 0 && rootRect.height() > 0
                    ? rootRect : null;
            ElementExtraction extraction = extractElements(root, target);
            if (target != null && !extraction.targetElements.isEmpty()) {
                return ScreenReader.ElementsResult.success(
                        extraction.targetElements, rootBounds);
            }
            if (!extraction.allElements.isEmpty()) {
                return ScreenReader.ElementsResult.success(
                        extraction.allElements, rootBounds);
            }
            return ScreenReader.ElementsResult.failure(
                    service.getString(R.string.error_no_text_in_window));
        } catch (Throwable t) {
            return ScreenReader.ElementsResult.failure(service.getString(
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
}
