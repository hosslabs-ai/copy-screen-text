package de.uireader.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.method.ScrollingMovementMethod;
import android.text.style.URLSpan;
import android.text.util.Linkify;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import rikka.shizuku.Shizuku;

/**
 * CST — Copy Screen Text (interner Projektname: UIReader) liest den
 * Text eines Fensters aus dem UI-Baum statt ein
 * Bildschirmfoto zu machen. Dadurch funktioniert es auch in Apps, die
 * Screenshots per FLAG_SECURE sperren.
 *
 * Zwei Lese-Modi (Schalter in der App, persistent): Shizuku
 * (uiautomator dump per Shell, wie bis v1.2) und Bedienungshilfe
 * (eigener AccessibilityService, A11yReaderService). Beide speisen
 * dieselbe Ausgabe-Pipeline (Textfeld, Zwischenablage, letztes
 * Ergebnis).
 *
 * Standard ist der Auto-Modus: Gelesen wird die App, die gerade im
 * Vordergrund ist — ohne jede Voreinstellung, für jede beliebige App.
 * Optional kann ein festes Ziel-Paket gesetzt werden („Festes Ziel
 * verwenden"); dann wartet die App wie bisher, bis genau dieses Fenster
 * fokussiert ist.
 *
 * Zusätzlich gibt es ein schwebendes Symbol (BubbleService): Damit lässt
 * sich der Vordergrund-Text direkt aus jeder anderen App heraus per
 * Antippen auslesen, ohne die App zu wechseln.
 *
 * Seit v1.4 zeigt ein Diagnose-Block (nur im Shizuku-Modus), an welcher
 * Stelle die Verbindung zum Shizuku-/Porter-Dienst hängt, und der
 * Button „Verbindung neu suchen" meldet die Binder-Listener neu an —
 * für Fälle, in denen der Dienst schon lief, bevor diese App
 * installiert wurde, und sein Binder deshalb nie hier ankam.
 *
 * Seit v1.5 ist die App zweisprachig (Deutsch/Englisch): Alle Texte
 * stehen in String-Ressourcen (values/ = Englisch, values-de/ =
 * Deutsch). Beim ersten Start fragt ein Dialog die Sprache ab; oben
 * rechts in der Kopfzeile wechselt „DE | EN" jederzeit die Sprache.
 * Die Anwendung der Locale läuft ohne AppCompat über
 * {@link LocaleSupport} (attachBaseContext + Configuration-Override).
 *
 * Seit v1.7 ist der Button „Bedienungshilfe aktivieren" nur noch im
 * Bedienungshilfe-Modus sichtbar: Er ist der einzige Weg in die
 * Bedienungshilfen-Einstellungen, und im Shizuku-Modus fordert die App
 * die Bedienungshilfe an keiner Stelle an (weder beim Start noch beim
 * Moduswechsel, bei Bereitschaftsprüfungen oder über den
 * Bubble-Schalter — der fragt ausschließlich die Overlay-Erlaubnis an
 * und zeigt sonst nur eine Statusnotiz).
 *
 * Seit v1.9 prüft die App beim Start still gegen die GitHub-Releases
 * (siehe {@link UpdateChecker}), ob eine neuere Version vorliegt, und
 * zeigt dann einen dezenten Hinweis über dem Fußzeilen-Logo; derselbe
 * Check lässt sich jederzeit über den Menüpunkt „Nach Updates suchen"
 * von Hand anstoßen (der meldet dann auch „kein Update" per Toast).
 * Solange in UpdateChecker.REPO noch der Platzhalter steht, bleibt die
 * Prüfung komplett inaktiv.
 *
 * Seit v1.10 setzt der Bubble-Schalter die Overlay-Erlaubnis im
 * Shizuku-Modus selbst, statt blind die System-Einstellung zu öffnen:
 * Fehlt die AppOp und ist die privilegierte Verbindung verifiziert
 * bereit (Binder lebt, Berechtigung erteilt — dieselbe Prüfung wie im
 * Diagnose-Block), setzt die App die AppOp per privilegierter Shell
 * („cmd appops set … SYSTEM_ALERT_WINDOW allow") und prüft danach mit
 * Settings.canDrawOverlays nach. Nur wenn dieser Weg wirklich
 * scheitert oder gar keine Engine bereit ist, öffnet sich die
 * Einstellungsseite — dann zusammen mit dem tatsächlichen
 * Engine-Status in der Statuszeile statt der blinden Forderung
 * (Fehler bis v1.9: Der Schalter öffnete die Overlay-Einstellung bei
 * jedem Einschalten ohne AppOp, auch bei laufendem Porter/Shizuku).
 *
 * v1.11 härtet genau diesen Ablauf, weil der v1.10-Fix auf dem Gerät
 * des Nutzers nicht griff: v1.10 startete den privilegierten Weg nur,
 * wenn die Verbindung im Moment des Umschaltens bereits fertig bereit
 * war (sonst sofortiger Fallback in die Einstellungen), und das
 * Ergebnis des Shell-Befehls wurde überhaupt nicht ausgewertet (nur
 * kurzes canDrawOverlays-Polling). Jetzt wartet der Ablauf per Sticky-
 * Listener auf den Binder, fordert eine fehlende Berechtigung aktiv
 * an und wartet auf ihr Ergebnis, wertet Exit-Code/stdout/stderr
 * jedes AppOp-Befehls aus, probiert nacheinander drei Befehlsformen
 * und verifiziert nach jeder mit großzügigem Polling. Jeder Schritt
 * landet im Diagnose-Protokoll ({@link DiagLog}), das im
 * Diagnose-Block angezeigt und per „Diagnose kopieren" in die
 * Zwischenablage gelegt werden kann. Erst wenn alle privilegierten
 * Wege dokumentiert gescheitert sind, öffnet sich die
 * Einstellungsseite.
 */
public class MainActivity extends Activity {

    private static final int SHIZUKU_REQUEST_CODE = 1001;
    private static final int NOTIFICATION_REQUEST_CODE = 1002;
    private static final int MENU_CHECK_UPDATES = 2001;
    /** Paketkennung der Shizuku-Server-App — unter Porter trägt die
     *  „Porter Compatibility"-Erweiterung dieselbe Kennung. */
    private static final String SERVER_PACKAGE = "moe.shizuku.privileged.api";
    private static final long READ_TIMEOUT_MS = 30_000;
    private static final long ADOPT_TIMEOUT_MS = 15_000;
    private static final long POLL_INTERVAL_MS = 400;
    /** Overlay-Grant-Ablauf (v1.11): so lange wird auf den Binder
     *  gewartet, bevor der privilegierte Weg als gescheitert gilt. */
    private static final long BINDER_WAIT_MS = 10_000;
    /** Overlay-Grant-Ablauf (v1.11): so lange wird auf das Ergebnis
     *  der Berechtigungsanfrage gewartet (Dialog gehört dem Nutzer). */
    private static final long PERMISSION_WAIT_MS = 60_000;

    private TextView statusView;
    private TextView a11yStatusView;
    private View diagBlock;
    private TextView diagText;
    private TextView diagHint;
    private TextView diagLogText;
    private TextView outputView;
    private TextView langDeView;
    private TextView langEnView;
    private Switch modeSwitch;
    private Button enableA11yButton;
    private EditText targetPackageView;
    private Switch fixedTargetSwitch;
    private Switch overlaySwitch;
    private View updateBanner;
    private TextView updateText;
    private String updateUrl = null;
    // Seit v1.14: Versionsanzeige, Kopier-Verlauf, Übersetzung.
    private TextView versionLabel;
    private TextView historyTitle;
    private LinearLayout historyList;
    private Spinner translateTargetSpinner;
    private View translationBlock;
    private TextView translationInfo;
    private TextView translationText;
    private Button translateButton;
    /** SharedPreferences-Schlüssel: gewählte Übersetzung-Zielsprache. */
    private static final String PREF_TRANSLATE_TARGET = "translate_target";
    /** GitHub-Organisationsseite (Fusszeilen-Logo und -Zeile, seit v1.14). */
    private static final String GITHUB_ORG_URL = "https://github.com/hosslabs-ai";
    private boolean syncingOverlaySwitch = false;
    /** Läuft der Overlay-Grant-Ablauf (v1.11) gerade? Verhindert
     *  Doppelstarts, solange auf Binder/Berechtigung gewartet wird. */
    private volatile boolean overlayFlowRunning = false;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private boolean permissionRequested = false;

    private final Shizuku.OnRequestPermissionResultListener permissionListener =
            (requestCode, grantResult) -> runOnUiThread(this::updateStatus);

    // Binder-Ereignisse live in Status + Diagnose spiegeln (registriert,
    // solange die Activity sichtbar ist — siehe onStart/onStop).
    private final Shizuku.OnBinderReceivedListener binderReceivedListener =
            () -> runOnUiThread(this::updateStatus);
    private final Shizuku.OnBinderDeadListener binderDeadListener =
            () -> runOnUiThread(this::updateStatus);

    @Override
    protected void attachBaseContext(Context newBase) {
        // Gewählte Sprache (LocaleSupport) auf alle Ressourcen anwenden.
        super.attachBaseContext(LocaleSupport.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        statusView = findViewById(R.id.status);
        a11yStatusView = findViewById(R.id.a11yStatus);
        diagBlock = findViewById(R.id.diagBlock);
        diagText = findViewById(R.id.diagText);
        diagHint = findViewById(R.id.diagHint);
        diagLogText = findViewById(R.id.diagLogText);
        outputView = findViewById(R.id.output);
        langDeView = findViewById(R.id.langDe);
        langEnView = findViewById(R.id.langEn);
        modeSwitch = findViewById(R.id.switchMode);
        targetPackageView = findViewById(R.id.targetPackage);
        fixedTargetSwitch = findViewById(R.id.switchFixedTarget);
        overlaySwitch = findViewById(R.id.switchOverlay);
        updateBanner = findViewById(R.id.updateBanner);
        updateText = findViewById(R.id.updateText);
        Button openUpdateButton = findViewById(R.id.btnOpenUpdate);
        Button readButton = findViewById(R.id.btnRead);
        Button retryBinderButton = findViewById(R.id.btnRetryBinder);
        Button openManagerButton = findViewById(R.id.btnOpenManager);
        Button copyDiagButton = findViewById(R.id.btnCopyDiag);
        enableA11yButton = findViewById(R.id.btnEnableA11y);
        Button adoptButton = findViewById(R.id.btnAdoptFocus);
        Button copyButton = findViewById(R.id.btnCopy);
        Button shareButton = findViewById(R.id.btnShare);

        langDeView.setOnClickListener(v -> switchLanguage(LocaleSupport.LANG_DE));
        langEnView.setOnClickListener(v -> switchLanguage(LocaleSupport.LANG_EN));
        updateLanguageToggle();

        // Seit v1.14: Versionsanzeige oben rechts (aus der installierten
        // Version gesetzt — kann nicht veralten), Fusszeilen-Links,
        // antippbare Shizuku-/Porter-Namen in den Hilfetexten,
        // Übersetzungs-Bereich und Kopier-Verlauf.
        versionLabel = findViewById(R.id.versionLabel);
        versionLabel.setText("v" + appVersionName());
        historyTitle = findViewById(R.id.historyTitle);
        historyList = findViewById(R.id.historyList);
        translateTargetSpinner = findViewById(R.id.translateTarget);
        translationBlock = findViewById(R.id.translationBlock);
        translationInfo = findViewById(R.id.translationInfo);
        translationText = findViewById(R.id.translationText);
        translateButton = findViewById(R.id.btnTranslate);
        findViewById(R.id.footerLogo).setOnClickListener(v -> openGitHubOrg());
        TextView footerGithub = findViewById(R.id.footerGithub);
        footerGithub.setPaintFlags(
                footerGithub.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        footerGithub.setOnClickListener(v -> openGitHubOrg());
        linkifyEngineNames(findViewById(R.id.helpModes));
        linkifyEngineNames(findViewById(R.id.diagHint));
        TextView diagLinks = findViewById(R.id.diagLinks);
        Linkify.addLinks(diagLinks, Linkify.WEB_URLS);
        diagLinks.setMovementMethod(LinkMovementMethod.getInstance());
        setupTranslateSpinner();
        translateButton.setOnClickListener(v -> translateOutput());
        refreshHistory();

        targetPackageView.setText(loadTargetPackage());
        modeSwitch.setChecked(ScreenReader.isA11yMode(this));
        modeSwitch.setOnCheckedChangeListener((button, checked) -> {
            prefs().edit()
                    .putString(ScreenReader.PREF_READ_MODE,
                            checked ? ScreenReader.MODE_A11Y : ScreenReader.MODE_SHIZUKU)
                    .apply();
            updateStatus();
        });
        enableA11yButton.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        fixedTargetSwitch.setChecked(
                prefs().getBoolean(ScreenReader.PREF_USE_FIXED_TARGET, false));
        fixedTargetSwitch.setOnCheckedChangeListener((button, checked) ->
                prefs().edit()
                        .putBoolean(ScreenReader.PREF_USE_FIXED_TARGET, checked)
                        .apply());
        overlaySwitch.setOnCheckedChangeListener(
                (button, checked) -> onOverlaySwitchChanged(checked));

        // Letztes Ergebnis (z. B. per schwebendem Symbol gelesen) anzeigen.
        // Seit v1.14.3 (Fix 2) über loadLastResult(): Abgelaufene Werte
        // (älter als 24 Stunden) und Werte ohne Zeitstempel werden dort
        // verworfen und aus den Prefs entfernt.
        String last = loadLastResult();
        if (last != null && !last.isEmpty()) {
            outputView.setText(last);
        }

        readButton.setOnClickListener(v -> readScreenText());
        openUpdateButton.setOnClickListener(v -> openUpdatePage());
        retryBinderButton.setOnClickListener(v -> retryBinderSearch());
        openManagerButton.setOnClickListener(v -> openServerManager());
        copyDiagButton.setOnClickListener(v -> copyDiagnostics());
        adoptButton.setOnClickListener(v -> adoptFocus());
        copyButton.setOnClickListener(v -> copyOutput());
        shareButton.setOnClickListener(v -> shareOutput());

        try {
            Shizuku.addRequestPermissionResultListener(permissionListener);
        } catch (Throwable ignored) {
            // Binder (noch) nicht da; updateStatus() zeigt den Zustand an.
        }
        // Diagnose-Protokoll (v1.11): Anzeige bei jeder neuen Zeile
        // auffrischen und den Grundzustand einmal pro App-Start
        // protokollieren (Version, Gerät, Modus, Binder, Berechtigung,
        // Overlay-Status) — damit auch ein „es geht einfach nicht"
        // ohne weiteren Klick ein auswertbares Protokoll ergibt.
        DiagLog.setListener(() -> runOnUiThread(this::refreshDiagLogView));
        logStartupState();
        updateStatus();
        maybeAskLanguageFirstStart();
        // Stille Update-Prüfung beim Start (meldet sich nur, wenn es
        // wirklich eine neuere Version gibt — und gar nicht, solange
        // das GitHub-Repo in UpdateChecker noch nicht eingetragen ist).
        checkForUpdates(false);
    }

    // ------------------------------------------------------------------
    // Update-Prüfung (GitHub-Releases, siehe UpdateChecker)
    // ------------------------------------------------------------------

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(Menu.NONE, MENU_CHECK_UPDATES, Menu.NONE,
                R.string.menu_check_updates);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == MENU_CHECK_UPDATES) {
            checkForUpdates(true);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /**
     * Update-Prüfung anstoßen. Beim Start (manual = false) bleibt sie
     * still: nur ein verfügbares Update wird als dezenter Hinweis über
     * dem Fußzeilen-Logo sichtbar. Von Hand (Menüpunkt) gibt es
     * zusätzlich Rückmeldung per Toast — auch für „kein Update",
     * „noch nicht eingerichtet" und „fehlgeschlagen".
     */
    private void checkForUpdates(boolean manual) {
        if (manual) {
            Toast.makeText(this, R.string.toast_update_checking,
                    Toast.LENGTH_SHORT).show();
        }
        UpdateChecker.check(this, result -> runOnUiThread(() -> {
            switch (result.status) {
                case UPDATE_AVAILABLE:
                    updateUrl = result.url;
                    updateText.setText(getString(
                            R.string.update_available, result.latestVersion));
                    updateBanner.setVisibility(View.VISIBLE);
                    break;
                case UP_TO_DATE:
                    if (manual) {
                        Toast.makeText(this, R.string.toast_update_none,
                                Toast.LENGTH_SHORT).show();
                    }
                    break;
                case NOT_CONFIGURED:
                    if (manual) {
                        Toast.makeText(this, R.string.toast_update_not_configured,
                                Toast.LENGTH_LONG).show();
                    }
                    break;
                case FAILED:
                default:
                    if (manual) {
                        Toast.makeText(this, R.string.toast_update_failed,
                                Toast.LENGTH_SHORT).show();
                    }
                    break;
            }
        }));
    }

    /** Schaltfläche im Update-Hinweis: Release-Seite bzw. APK im Browser öffnen. */
    private void openUpdatePage() {
        if (updateUrl == null || updateUrl.isEmpty()) {
            return;
        }
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(updateUrl)));
    }

    // ------------------------------------------------------------------
    // Seit v1.14: Version, Fusszeilen-Links, Verlauf, Übersetzung
    // ------------------------------------------------------------------

    /** Versionsname der installierten App (für die Anzeige oben rechts). */
    private String appVersionName() {
        try {
            return getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "?";
        }
    }

    /** Fusszeilen-Logo und GitHub-Zeile öffnen die Organisationsseite. */
    private void openGitHubOrg() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse(GITHUB_ORG_URL)));
        } catch (Throwable ignored) {
            // Kein Browser verfügbar — dann passiert einfach nichts.
        }
    }

    /**
     * Die Namen „Shizuku" und „Porter" in einem Hilfetext antippbar
     * machen (Links zu den offiziellen Seiten) — überall dort, wo die
     * App die beiden Gegenstellen nennt, soll der Nutzer sie auch
     * direkt finden (Wunsch v1.14).
     */
    private void linkifyEngineNames(TextView view) {
        if (view == null || view.getText() == null) {
            return;
        }
        String text = view.getText().toString();
        SpannableString spannable = new SpannableString(text);
        applyNameLink(spannable, text, "Shizuku", "https://shizuku.rikka.app/");
        applyNameLink(spannable, text, "Porter", "https://porter.darken.eu/");
        view.setText(spannable);
        view.setMovementMethod(LinkMovementMethod.getInstance());
    }

    private void applyNameLink(SpannableString spannable, String text,
                               String name, String url) {
        int from = 0;
        int index;
        while ((index = text.indexOf(name, from)) >= 0) {
            spannable.setSpan(new URLSpan(url), index, index + name.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            from = index + name.length();
        }
    }

    /** Zielsprachen-Auswahl der Übersetzung füllen und vorbelegen. */
    private void setupTranslateSpinner() {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item,
                Translator.TARGET_LANGUAGE_NAMES);
        adapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item);
        translateTargetSpinner.setAdapter(adapter);
        String saved = prefs().getString(PREF_TRANSLATE_TARGET, null);
        translateTargetSpinner.setSelection(indexOfTarget(
                saved != null ? saved : LocaleSupport.effectiveLanguage(this)));
        translateTargetSpinner.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> parent, View view,
                                               int position, long id) {
                        prefs().edit().putString(PREF_TRANSLATE_TARGET,
                                Translator.TARGET_LANGUAGES[position]).apply();
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {
                    }
                });
    }

    private int indexOfTarget(String code) {
        for (int i = 0; i < Translator.TARGET_LANGUAGES.length; i++) {
            if (Translator.TARGET_LANGUAGES[i].equals(code)) {
                return i;
            }
        }
        return 0;
    }

    /**
     * „Übersetzen": Den Text des Ausgabefelds per ML Kit auf dem
     * Gerät in die gewählte Zielsprache übersetzen; das Ergebnis
     * erscheint im Block unter dem Original, mit der erkannten
     * Ausgangssprache als Kopfzeile. Fehler der Brücke (keine
     * Play-Dienste, Download gescheitert …) stehen als Meldung im
     * Ergebnisblock statt als Absturz oder stiller Leere.
     */
    private void translateOutput() {
        CharSequence raw = outputView.getText();
        String text = raw != null ? raw.toString().trim() : "";
        if (text.isEmpty()) {
            Toast.makeText(this, R.string.translate_no_text,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        int position = translateTargetSpinner.getSelectedItemPosition();
        String target = Translator.TARGET_LANGUAGES[
                Math.max(0, Math.min(position,
                        Translator.TARGET_LANGUAGES.length - 1))];
        translationBlock.setVisibility(View.VISIBLE);
        translationInfo.setText(R.string.translate_working);
        translationText.setText("");
        translateButton.setEnabled(false);
        Translator.get().translate(this, text, target, new Translator.Callback() {
            @Override
            public void onSuccess(String detectedSource, String translated) {
                translationInfo.setText(getString(R.string.translate_detected,
                        detectedSource.toUpperCase(),
                        target.toUpperCase()));
                translationText.setText(translated);
                translateButton.setEnabled(true);
            }

            @Override
            public void onError(String message) {
                translationInfo.setText("");
                translationText.setText(message);
                translateButton.setEnabled(true);
            }
        });
    }

    /**
     * Kopier-Verlauf unter dem Ausgabefeld neu aufbauen: die letzten
     * vier Kopien, jeder Eintrag ein eigenes, in sich scrollbares
     * Feld; Antippen kopiert den Eintrag erneut (und rückt ihn damit
     * wieder nach oben). Ohne Einträge bleibt der Abschnitt verborgen.
     */
    private void refreshHistory() {
        if (historyList == null || historyTitle == null) {
            return;
        }
        historyList.removeAllViews();
        java.util.List<String> entries = CopyHistory.get(this);
        boolean hasEntries = !entries.isEmpty();
        historyTitle.setVisibility(hasEntries ? View.VISIBLE : View.GONE);
        historyList.setVisibility(hasEntries ? View.VISIBLE : View.GONE);
        float density = getResources().getDisplayMetrics().density;
        for (String entry : entries) {
            TextView item = new TextView(this);
            item.setText(entry);
            item.setTextSize(13);
            item.setTextColor(getColor(R.color.ink));
            item.setBackgroundResource(R.drawable.block_background);
            int pad = Math.round(10 * density);
            item.setPadding(pad, pad, pad, pad);
            item.setMovementMethod(ScrollingMovementMethod.getInstance());
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Math.round(84 * density));
            params.topMargin = Math.round(6 * density);
            item.setOnClickListener(v -> {
                copyTextToClipboard(entry);
                CopyHistory.add(this, entry);
                refreshHistory();
                Toast.makeText(this, R.string.toast_recopied,
                        Toast.LENGTH_SHORT).show();
            });
            historyList.addView(item, params);
        }
    }

    // ------------------------------------------------------------------
    // Sprache (Erststart-Frage + DE|EN-Umschalter)
    // ------------------------------------------------------------------

    /**
     * Beim allerersten Öffnen steht die Sprachwahl als erste Frage im
     * Dialog „Sprache / Language". Eine Wahl wird gespeichert und per
     * recreate() sofort angewendet. Wird der Dialog nur geschlossen,
     * gilt die System-Auflösung (Systemsprache Deutsch/Englisch, sonst
     * Englisch) und die Frage kommt nicht wieder.
     */
    private void maybeAskLanguageFirstStart() {
        if (LocaleSupport.wasLanguageAsked(this)) {
            return;
        }
        CharSequence[] items = {"Deutsch", "English"};
        new AlertDialog.Builder(this)
                .setTitle(R.string.lang_dialog_title)
                .setItems(items, (dialog, which) -> {
                    LocaleSupport.saveLanguage(this,
                            which == 0 ? LocaleSupport.LANG_DE : LocaleSupport.LANG_EN);
                    recreate();
                })
                .setOnCancelListener(dialog ->
                        LocaleSupport.markLanguageAsked(this))
                .show();
    }

    /** Umschalter oben rechts: Sprache speichern und sofort anwenden. */
    private void switchLanguage(String language) {
        String before = LocaleSupport.effectiveLanguage(this);
        LocaleSupport.saveLanguage(this, language);
        updateLanguageToggle();
        if (!language.equals(before)) {
            // Activity mit neuer Konfiguration neu aufbauen.
            recreate();
        }
    }

    /** Die aktive Sprache fett zeigen; maßgeblich ist die effektive
     *  (gespeicherte bzw. aus dem System aufgelöste) Sprache. */
    private void updateLanguageToggle() {
        boolean german = LocaleSupport.LANG_DE.equals(
                LocaleSupport.effectiveLanguage(this));
        langDeView.setTypeface(null, german ? Typeface.BOLD : Typeface.NORMAL);
        langEnView.setTypeface(null, german ? Typeface.NORMAL : Typeface.BOLD);
        // Aktive Sprache zusätzlich in Korallenrot (Design Variante C).
        langDeView.setTextColor(getColor(german
                ? R.color.accent_coral : R.color.ink));
        langEnView.setTextColor(getColor(german
                ? R.color.ink : R.color.accent_coral));
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Binder-Listener nur, solange die Activity sichtbar ist. Die
        // Sticky-Variante meldet einen bereits vorhandenen Binder sofort.
        registerBinderListeners();
    }

    @Override
    protected void onStop() {
        unregisterBinderListeners();
        super.onStop();
    }

    private void registerBinderListeners() {
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener);
        } catch (Throwable ignored) {
        }
        try {
            Shizuku.addBinderDeadListener(binderDeadListener);
        } catch (Throwable ignored) {
        }
    }

    private void unregisterBinderListeners() {
        try {
            Shizuku.removeBinderReceivedListener(binderReceivedListener);
        } catch (Throwable ignored) {
        }
        try {
            Shizuku.removeBinderDeadListener(binderDeadListener);
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        syncOverlaySwitch();
        // Nach der Rückkehr aus den Bedienungshilfen-Einstellungen den
        // Modus-Status frisch anzeigen.
        updateStatus();
        maybeShowOverlayEngineNote();
        // Wurde per schwebendem Symbol gelesen, während die Activity im
        // Hintergrund war, steht das Ergebnis jetzt im Textfeld.
        // Seit v1.14.3 (Fix 2) über loadLastResult(): Werte älter als 24
        // Stunden oder ohne Zeitstempel werden ignoriert und aus den Prefs
        // entfernt (gleiche Logik wie in onCreate).
        String last = loadLastResult();
        if (last != null && !last.isEmpty()
                && !last.contentEquals(outputView.getText())) {
            outputView.setText(last);
        }
        // Verlauf auffrischen (die Blase kann neue Kopien gebracht haben).
        // Seit v1.14.3 entfernt CopyHistory.get() dabei auch abgelaufene Einträge.
        refreshHistory();
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveTargetPackage(currentTargetPackageInput());
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        DiagLog.setListener(null);
        try {
            Shizuku.removeRequestPermissionResultListener(permissionListener);
        } catch (Throwable ignored) {
        }
        executor.shutdownNow();
    }

    // ------------------------------------------------------------------
    // Einstellungen (persistent)
    // ------------------------------------------------------------------

    private SharedPreferences prefs() {
        return getSharedPreferences(ScreenReader.PREFS_NAME, Context.MODE_PRIVATE);
    }

    private String loadTargetPackage() {
        // Kein funktionaler Standardwert: Das Feld bleibt leer, bis der
        // Nutzer selbst ein festes Ziel einträgt (Platzhalter im Layout
        // zeigt nur ein Beispiel). Standard ist der Auto-Modus.
        return prefs().getString(ScreenReader.PREF_TARGET_PACKAGE, "");
    }

    private void saveTargetPackage(String pkg) {
        if (pkg != null && !pkg.isEmpty()) {
            prefs().edit().putString(ScreenReader.PREF_TARGET_PACKAGE, pkg).apply();
        } else {
            // Seit v1.14.3 (Fix 4): Ein geleertes Feld entfernt das gespeicherte
            // Ziel. Bis v1.14.2 blieb das alte Paket in den Prefs stehen. Die
            // Activity las dann im Auto-Modus, die Blase aber weiter im
            // Fest-Modus auf das alte Paket. Mit remove() sehen beide wieder
            // denselben Zustand: kein Ziel, also Auto-Modus. Das passt zu
            // loadTargetPackage(), das ohne Wert "" liefert.
            prefs().edit().remove(ScreenReader.PREF_TARGET_PACKAGE).apply();
        }
    }

    private String loadLastResult() {
        // Neue Hilfsmethode (seit v1.14.3, Fix 2). Sie liest das letzte
        // Leseergebnis aus den Prefs, aber nur, solange es jünger als
        // CopyHistory.TTL_MILLIS (24 Stunden) ist. Ist es älter oder fehlt der
        // Zeitstempel (Wert aus einer Altversion bis v1.14.2), werden beide
        // Schlüssel entfernt, und das Ergebnis ist null. Auch ein
        // Zeitstempel-Rest ohne Text wird so aufgeräumt.
        // Grund: Das letzte Ergebnis ist Bildschirmtext (womöglich aus Banking
        // oder Chat) und soll nicht unbegrenzt im Klartext liegen bleiben. Die
        // Ablaufregel ist dieselbe wie im Verlauf (CopyHistory.isExpired). Sie
        // steht an einer Stelle, statt in onCreate und onResume doppelt.
        SharedPreferences p = prefs();
        String last = p.getString(ScreenReader.PREF_LAST_RESULT, null);
        long ts;
        try {
            ts = p.getLong(ScreenReader.PREF_LAST_RESULT_TS, 0L);
        } catch (ClassCastException e) {
            // Fremder Typ unter dem Schlüssel: wie fehlender Zeitstempel behandeln.
            ts = 0L;
        }
        if (last == null || CopyHistory.isExpired(ts, System.currentTimeMillis())) {
            if (last != null || ts != 0L) {
                p.edit()
                        .remove(ScreenReader.PREF_LAST_RESULT)
                        .remove(ScreenReader.PREF_LAST_RESULT_TS)
                        .apply();
            }
            return null;
        }
        return last;
    }

    private String currentTargetPackageInput() {
        String value = targetPackageView.getText() != null
                ? targetPackageView.getText().toString().trim() : "";
        return value;
    }

    /** Fest-Modus ist nur aktiv, wenn der Schalter an ist UND ein Ziel eingetragen ist. */
    private boolean fixedModeActive() {
        return fixedTargetSwitch.isChecked() && !currentTargetPackageInput().isEmpty();
    }

    // ------------------------------------------------------------------
    // Schwebendes Symbol (Overlay)
    // ------------------------------------------------------------------

    private void onOverlaySwitchChanged(boolean checked) {
        if (syncingOverlaySwitch) {
            return;
        }
        if (!checked) {
            stopService(new Intent(this, BubbleService.class));
            return;
        }
        if (Settings.canDrawOverlays(this)) {
            DiagLog.log(this, getString(R.string.log_overlay_already));
            startBubble();
            return;
        }
        // Overlay-AppOp fehlt. Im effektiven Bedienungshilfe-Modus gibt es
        // keinen privilegierten Weg — dort bleibt nur die Einstellungsseite.
        // Seit v1.14.4 zählt die EFFEKTIVE Engine: Ist Porter die
        // Ausweich-Engine, läuft der privilegierte Shizuku-Grant-Ablauf.
        if (ScreenReader.effectiveA11yMode(this)) {
            DiagLog.log(this, getString(R.string.log_a11y_fallback));
            requestOverlayViaSettings();
            return;
        }
        // Shizuku-Modus: gehärteter Grant-Ablauf (v1.11) im Hintergrund.
        // Er wartet auf Binder und Berechtigung, statt wie bis v1.10
        // bei „nicht sofort bereit" direkt in die Einstellungen zu
        // fallen, und protokolliert jeden Schritt ins Diagnose-Log.
        if (overlayFlowRunning) {
            syncOverlaySwitch();
            return;
        }
        overlayFlowRunning = true;
        syncOverlaySwitch();
        statusView.setText(R.string.overlay_connecting_porter);
        DiagLog.log(this, getString(R.string.log_flow_started));
        DiagLog.log(this, stateLogLine());
        executor.execute(() -> {
            boolean granted = runOverlayGrantFlow();
            runOnUiThread(() -> {
                overlayFlowRunning = false;
                if (granted) {
                    startBubble();
                    syncOverlaySwitch();
                } else {
                    // Erst hier — alle privilegierten Wege sind oben
                    // dokumentiert gescheitert — darf die
                    // Einstellungsseite aufgehen.
                    requestOverlayViaSettings();
                }
            });
        });
    }

    /**
     * Der gehärtete Grant-Ablauf (v1.11), läuft im Hintergrund-Thread:
     * 1) Binder abwarten (Sticky-Listener mit Timeout statt sofortigem
     *    Fallback), 2) fehlende Shizuku-Berechtigung aktiv anfordern
     *    und auf das Ergebnis warten, 3) die Overlay-AppOp nacheinander
     *    in drei Befehlsformen per privilegierter Shell setzen, dabei
     *    Exit-Code/stdout/stderr jedes Versuchs auswerten und nach
     *    jedem Versuch mit Settings.canDrawOverlays verifizieren
     *    (Polling 10 × 300 ms). Jeder Schritt wird ins Diagnose-
     *    Protokoll geschrieben. true = Erlaubnis liegt vor.
     */
    private boolean runOverlayGrantFlow() {
        // 1) Binder: ist er nicht schon da, per Sticky-Listener warten.
        if (!pingBinderSafe()) {
            DiagLog.log(this, getString(R.string.log_binder_wait,
                    BINDER_WAIT_MS / 1000));
            long started = System.currentTimeMillis();
            boolean arrived = awaitBinder(BINDER_WAIT_MS);
            DiagLog.log(this, getString(arrived
                    ? R.string.log_binder_arrived : R.string.log_binder_timeout,
                    System.currentTimeMillis() - started));
            if (!arrived) {
                return false;
            }
        }
        // 2) Berechtigung: fehlt sie, aktiv anfordern und auf das
        // Ergebnis warten (der Dialog gehört zu Porter/Shizuku).
        if (!permissionGrantedSafe()) {
            setStatus(getString(R.string.overlay_requesting_permission));
            DiagLog.log(this, getString(R.string.log_permission_request));
            boolean result = requestPermissionAndWait(PERMISSION_WAIT_MS);
            DiagLog.log(this, getString(R.string.log_permission_result,
                    String.valueOf(result), String.valueOf(permissionGrantedSafe())));
            if (!permissionGrantedSafe()) {
                return false;
            }
        }
        // 3) AppOp setzen: drei Befehlsformen nacheinander, jede mit
        // Auswertung und Verifizierung.
        setStatus(getString(R.string.overlay_granting_via_shizuku));
        String pkg = getPackageName();
        String[] forms = {
                "cmd appops set " + pkg + " SYSTEM_ALERT_WINDOW allow",
                "cmd appops set " + pkg + " android:system_alert_window allow",
                "cmd appops set --uid " + pkg + " SYSTEM_ALERT_WINDOW allow"
        };
        for (String command : forms) {
            DiagLog.log(this, getString(R.string.log_shell_try, command));
            try {
                ScreenReader.ShellResult result = ScreenReader.runShell(command);
                DiagLog.log(this, getString(R.string.log_shell_result,
                        result.exitCode, shortText(result.stdout),
                        shortText(result.stderr)));
            } catch (Throwable t) {
                DiagLog.log(this, getString(R.string.log_shell_exception,
                        String.valueOf(t.getMessage())));
            }
            long started = System.currentTimeMillis();
            boolean ok = false;
            for (int i = 0; i < 10 && !ok; i++) {
                if (Settings.canDrawOverlays(this)) {
                    ok = true;
                } else {
                    sleep(300);
                }
            }
            DiagLog.log(this, getString(R.string.log_overlay_after,
                    String.valueOf(ok), System.currentTimeMillis() - started));
            if (ok) {
                DiagLog.log(this, getString(R.string.log_grant_success));
                return true;
            }
        }
        DiagLog.log(this, getString(R.string.log_grant_all_failed));
        return false;
    }

    /**
     * Wartet per Sticky-Binder-Listener, bis der Shizuku-/Porter-Binder
     * eintrifft (oder das Timeout abläuft). Der Sticky-Listener feuert
     * sofort, falls der Binder in der Zwischenzeit schon da ist.
     * Nur aus einem Hintergrund-Thread aufrufen — blockiert.
     */
    private boolean awaitBinder(long timeoutMs) {
        CountDownLatch latch = new CountDownLatch(1);
        Shizuku.OnBinderReceivedListener listener = latch::countDown;
        try {
            Shizuku.addBinderReceivedListenerSticky(listener);
        } catch (Throwable t) {
            return pingBinderSafe();
        }
        try {
            return latch.await(timeoutMs, TimeUnit.MILLISECONDS)
                    || pingBinderSafe();
        } catch (InterruptedException e) {
            return pingBinderSafe();
        } finally {
            try {
                Shizuku.removeBinderReceivedListener(listener);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Fordert die Shizuku-Berechtigung an und wartet auf das Ergebnis
     * (OnRequestPermissionResultListener). Läuft das Timeout ab, ohne
     * dass ein Ergebnis kommt (z. B. weil die Berechtigung dauerhaft
     * abgelehnt wurde und gar kein Dialog erscheint), entscheidet der
     * abschließende checkSelfPermission. Nur aus einem
     * Hintergrund-Thread aufrufen — blockiert.
     */
    private boolean requestPermissionAndWait(long timeoutMs) {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger result = new AtomicInteger(Integer.MIN_VALUE);
        Shizuku.OnRequestPermissionResultListener listener = (requestCode, grantResult) -> {
            if (requestCode == SHIZUKU_REQUEST_CODE) {
                result.set(grantResult);
                latch.countDown();
            }
        };
        try {
            Shizuku.addRequestPermissionResultListener(listener);
        } catch (Throwable t) {
            DiagLog.log(this, getString(R.string.log_permission_listener_failed,
                    String.valueOf(t.getMessage())));
            return false;
        }
        try {
            permissionRequested = true;
            Shizuku.requestPermission(SHIZUKU_REQUEST_CODE);
            boolean fired = latch.await(timeoutMs, TimeUnit.MILLISECONDS);
            if (!fired) {
                boolean rationale = false;
                try {
                    rationale = Shizuku.shouldShowRequestPermissionRationale();
                } catch (Throwable ignored) {
                }
                DiagLog.log(this, getString(R.string.log_permission_timeout,
                        timeoutMs / 1000, String.valueOf(rationale)));
            }
        } catch (Throwable t) {
            DiagLog.log(this, getString(R.string.log_permission_request_failed,
                    String.valueOf(t.getMessage())));
            return false;
        } finally {
            try {
                Shizuku.removeRequestPermissionResultListener(listener);
            } catch (Throwable ignored) {
            }
        }
        return result.get() == PackageManager.PERMISSION_GRANTED;
    }

    private boolean pingBinderSafe() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean permissionGrantedSafe() {
        try {
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Shell-Ausgabe fürs Protokoll: einzeilig und gekappt. */
    private static String shortText(String text) {
        if (text == null) {
            return "(null)";
        }
        String flat = text.trim().replaceAll("\\s+", " ");
        if (flat.isEmpty()) {
            return "(empty)";
        }
        return flat.length() > 160 ? flat.substring(0, 160) + "…" : flat;
    }

    // ------------------------------------------------------------------
    // Diagnose-Protokoll (v1.11)
    // ------------------------------------------------------------------

    /**
     * Grundzustand einmal pro App-Start ins Protokoll: App-Version,
     * Android-Version, Gerätemodell und der Zustands-Satz (Modus,
     * Binder, Berechtigung, Overlay).
     */
    private void logStartupState() {
        String versionName;
        int versionCode;
        try {
            android.content.pm.PackageInfo info =
                    getPackageManager().getPackageInfo(getPackageName(), 0);
            versionName = info.versionName;
            versionCode = (int) info.getLongVersionCode();
        } catch (Throwable t) {
            versionName = "?";
            versionCode = -1;
        }
        DiagLog.log(this, getString(R.string.log_app_started, versionName,
                versionCode, Build.VERSION.RELEASE, Build.VERSION.SDK_INT,
                Build.MANUFACTURER, Build.MODEL));
        DiagLog.log(this, stateLogLine());
    }

    /** Zustands-Satz fürs Protokoll: Modus, Binder, Berechtigung, Overlay. */
    private String stateLogLine() {
        return getString(R.string.log_state_line,
                ScreenReader.isA11yMode(this) ? "a11y" : "shizuku",
                String.valueOf(pingBinderSafe()),
                String.valueOf(permissionGrantedSafe()),
                String.valueOf(Settings.canDrawOverlays(this)));
    }

    /** Protokoll-Anzeige im Diagnose-Block auffrischen. */
    private void refreshDiagLogView() {
        if (diagLogText != null) {
            diagLogText.setText(DiagLog.getText(this));
        }
    }

    /**
     * „Diagnose kopieren": Das komplette Protokoll in die
     * Zwischenablage legen, damit der Nutzer es in den Chat einfügen
     * kann. Der Kopiervorgang selbst wird vorher noch protokolliert,
     * damit er im eingefügten Text mit dasteht.
     */
    private void copyDiagnostics() {
        DiagLog.log(this, getString(R.string.log_copied));
        copyTextToClipboard(DiagLog.getText(this));
        Toast.makeText(this, R.string.toast_diag_copied,
                Toast.LENGTH_SHORT).show();
    }

    /**
     * Letzter Ausweg, wenn die Overlay-Erlaubnis nicht automatisch
     * gesetzt werden konnte (privilegierter Weg gescheitert oder keine
     * Engine bereit): Einstellungsseite öffnen — aber nicht blind,
     * sondern zusammen mit dem tatsächlichen Engine-Status in der
     * Statuszeile, damit sichtbar ist, ob Porter/Shizuku läuft und ob
     * die Berechtigung erteilt ist.
     */
    private void requestOverlayViaSettings() {
        DiagLog.log(this, getString(R.string.log_settings_fallback));
        syncOverlaySwitch();
        statusView.setText(getString(
                R.string.overlay_fallback_status, engineStatusText()));
        Toast.makeText(this, R.string.overlay_permission_toast,
                Toast.LENGTH_LONG).show();
        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        startActivity(intent);
    }

    /**
     * Engine-Status in einem Satz — dieselben Prüfungen wie im
     * Diagnose-Block (Binder-Liveness per pingBinder, Berechtigung per
     * checkSelfPermission; im effektiven Bedienungshilfe-Modus deren
     * Aktivität). Seit v1.14.4 maßgeblich: die EFFEKTIVE Engine
     * (ScreenReader.effectiveA11yMode), nicht der gewählte Modus.
     */
    private String engineStatusText() {
        if (ScreenReader.effectiveA11yMode(this)) {
            return getString(R.string.engine_status_a11y,
                    getString(A11yReaderService.isActive()
                            ? R.string.state_active : R.string.state_inactive));
        }
        boolean binderAlive = false;
        try {
            binderAlive = Shizuku.pingBinder();
        } catch (Throwable ignored) {
        }
        boolean granted = false;
        if (binderAlive) {
            try {
                granted = Shizuku.checkSelfPermission()
                        == PackageManager.PERMISSION_GRANTED;
            } catch (Throwable ignored) {
            }
        }
        return getString(R.string.engine_status_shizuku,
                getString(binderAlive ? R.string.diag_binder_alive
                        : R.string.diag_binder_dead),
                getString(granted ? R.string.diag_perm_granted
                        : R.string.diag_perm_missing));
    }

    /** Schwebendes Symbol starten (Overlay-Erlaubnis liegt vor). */
    private void startBubble() {
        maybeRequestNotificationPermission();
        startForegroundService(new Intent(this, BubbleService.class));
        // Fehlt eine bereite Lese-Engine, gibt es nur eine Statusnotiz —
        // der Bubble-Schalter öffnet außer der Overlay-Erlaubnis keine
        // einzige Einstellungsseite (insbesondere nie die
        // Bedienungshilfen).
        if (!ScreenReader.isEngineReady(this)) {
            statusView.setText(R.string.overlay_no_engine_note);
        }
    }

    /**
     * Statusnotiz, wenn das schwebende Symbol läuft, aber keine
     * Lese-Engine bereit ist (z. B. nach der Rückkehr aus der
     * Overlay-Erlaubnis). Ersetzt den Status, öffnet aber nichts.
     */
    private void maybeShowOverlayEngineNote() {
        if (overlaySwitch.isChecked() && BubbleService.running
                && !ScreenReader.isEngineReady(this)) {
            statusView.setText(R.string.overlay_no_engine_note);
        }
    }

    private void syncOverlaySwitch() {
        syncingOverlaySwitch = true;
        overlaySwitch.setChecked(
                BubbleService.running && Settings.canDrawOverlays(this));
        syncingOverlaySwitch = false;
    }

    private void maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    NOTIFICATION_REQUEST_CODE);
        }
    }

    // ------------------------------------------------------------------
    // Status / Shizuku
    // ------------------------------------------------------------------

    private void updateStatus() {
        updateA11yStatusLine();
        refreshDiagnostics();
        // Der Button „Bedienungshilfe aktivieren" ist der einzige Weg in
        // die Bedienungshilfen-Einstellungen — und nur im GEWÄHLTEN
        // Bedienungshilfe-Modus sichtbar (er ist der Einstellungs-Zugang
        // des gewählten Modus, keine Anforderung). Im Shizuku-Modus wird
        // die Bedienungshilfe nirgends angeboten oder angefordert (Fehler
        // v1.5/v1.6: Der dauerhaft sichtbare Button direkt unter dem
        // Modus-Schalter ließ die App auch Shizuku-Nutzern gegenüber so
        // aussehen, als verlange sie Bedienungshilfen-Zugriff, und ein
        // Tipp darauf öffnete sofort ACTION_ACCESSIBILITY_SETTINGS).
        // Die Statuszeile folgt dagegen seit v1.14.4 der EFFEKTIVEN
        // Engine (ScreenReader.effectiveA11yMode): Liest die App über
        // den laufenden Porter als Ausweich-Engine, zeigt sie den
        // Shizuku-Status und nie die Bedienungshilfen-Aufforderung.
        enableA11yButton.setVisibility(ScreenReader.isA11yMode(this)
                ? View.VISIBLE : View.GONE);
        if (ScreenReader.effectiveA11yMode(this)) {
            statusView.setText(A11yReaderService.isActive()
                    ? R.string.status_a11y_active
                    : R.string.status_a11y_inactive);
            return;
        }
        if (!Shizuku.pingBinder()) {
            statusView.setText(R.string.status_shizuku_not_running);
            return;
        }
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            statusView.setText(R.string.status_shizuku_connected);
            return;
        }
        if (Shizuku.shouldShowRequestPermissionRationale()) {
            statusView.setText(R.string.status_permission_denied);
            return;
        }
        statusView.setText(R.string.status_permission_requesting);
        if (!permissionRequested) {
            permissionRequested = true;
            try {
                Shizuku.requestPermission(SHIZUKU_REQUEST_CODE);
            } catch (Throwable t) {
                statusView.setText(getString(
                        R.string.status_permission_request_failed, t.getMessage()));
            }
        }
    }

    /** Kleine Statuszeile zum Bedienungshilfe-Dienst (in beiden Modi sichtbar). */
    private void updateA11yStatusLine() {
        a11yStatusView.setText(getString(R.string.a11y_status_line,
                getString(A11yReaderService.isActive()
                        ? R.string.state_active : R.string.state_inactive)));
    }

    // ------------------------------------------------------------------
    // Verbindungsdiagnose (nur Shizuku-Modus)
    // ------------------------------------------------------------------

    /**
     * Zeigt im Diagnose-Block, an welcher Stelle die Shizuku-Verbindung
     * hängt: Server-App installiert? Binder da? Wenn ja: Server-Version,
     * Server-UID und Berechtigungsstatus. Der Block ist sichtbar, wenn
     * Shizuku die EFFEKTIVE Engine ist (seit v1.14.4, siehe
     * ScreenReader.effectiveA11yMode) — also auch dann, wenn die
     * Bedienungshilfe gewaehlt, aber Porter die Ausweich-Engine ist.
     */
    private void refreshDiagnostics() {
        refreshDiagLogView();
        if (ScreenReader.effectiveA11yMode(this)) {
            diagBlock.setVisibility(View.GONE);
            return;
        }
        diagBlock.setVisibility(View.VISIBLE);

        boolean serverInstalled;
        try {
            getPackageManager().getPackageInfo(SERVER_PACKAGE, 0);
            serverInstalled = true;
        } catch (PackageManager.NameNotFoundException e) {
            serverInstalled = false;
        }

        boolean binderAlive = false;
        try {
            binderAlive = Shizuku.pingBinder();
        } catch (Throwable ignored) {
        }

        StringBuilder sb = new StringBuilder();
        sb.append(getString(R.string.diag_line_server, SERVER_PACKAGE,
                getString(serverInstalled ? R.string.diag_yes : R.string.diag_no)));
        sb.append('\n').append(getString(R.string.diag_line_binder,
                getString(binderAlive ? R.string.diag_binder_alive
                        : R.string.diag_binder_dead)));
        if (binderAlive) {
            try {
                sb.append('\n').append(getString(
                        R.string.diag_line_version, Shizuku.getVersion()));
            } catch (Throwable t) {
                sb.append('\n').append(getString(
                        R.string.diag_line_version_unknown, t.getMessage()));
            }
            try {
                int uid = Shizuku.getUid();
                String suffix = uid == 0 ? getString(R.string.diag_uid_root)
                        : uid == 2000 ? getString(R.string.diag_uid_shell) : "";
                sb.append('\n').append(getString(R.string.diag_line_uid, uid, suffix));
            } catch (Throwable t) {
                sb.append('\n').append(getString(
                        R.string.diag_line_uid_unknown, t.getMessage()));
            }
            try {
                sb.append('\n').append(getString(R.string.diag_line_permission,
                        getString(Shizuku.checkSelfPermission()
                                        == PackageManager.PERMISSION_GRANTED
                                ? R.string.diag_perm_granted
                                : R.string.diag_perm_missing)));
            } catch (Throwable t) {
                sb.append('\n').append(getString(
                        R.string.diag_line_permission_check_failed, t.getMessage()));
            }
            diagHint.setVisibility(View.GONE);
        } else {
            sb.append('\n').append(getString(R.string.diag_line_permission_no_binder));
            diagHint.setVisibility(View.VISIBLE);
        }
        diagText.setText(sb.toString());
    }

    /**
     * „Verbindung neu suchen": Binder-Listener sauber ab- und wieder
     * anmelden (Sticky liefert einen vorhandenen Binder sofort nach),
     * danach Status und Diagnose neu aufbauen. Hilft, wenn der Dienst
     * schon lief, bevor Copy Screen Text installiert wurde (z. B. unter
     * Porter), und der Binder deshalb nie hier ankam.
     */
    private void retryBinderSearch() {
        unregisterBinderListeners();
        registerBinderListeners();
        // Eine erneute Berechtigungsanfrage zulassen, falls der Binder
        // jetzt da ist, die Anfrage aber früher ins Leere lief.
        permissionRequested = false;
        updateStatus();
        Toast.makeText(this, R.string.toast_searching_connection,
                Toast.LENGTH_SHORT).show();
    }

    /** „Manager öffnen": die Shizuku-/Porter-Compatibility-App starten. */
    private void openServerManager() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(SERVER_PACKAGE);
        if (launch == null) {
            Toast.makeText(this, getString(R.string.toast_server_not_installed,
                    SERVER_PACKAGE), Toast.LENGTH_LONG).show();
            return;
        }
        startActivity(launch);
    }

    private void setStatus(String text) {
        runOnUiThread(() -> statusView.setText(text));
    }

    /**
     * Ist eine Lese-Engine einsatzbereit? Seit v1.14.2 genügt EINE der
     * beiden Engines (Dual-Modus-Prinzip): Ist die gewählte Engine
     * nicht bereit, die andere aber schon, liest die App über die
     * andere (siehe ScreenReader.effectiveA11yMode) — sie verlangt nie
     * die Bedienungshilfe, während Porter läuft, und umgekehrt. Nur
     * wenn gar keine Engine bereit ist, kommt die Fehlanzeige des
     * gewählten Modus wie bisher (effectiveA11yMode fällt dann auf den
     * gewählten Modus zurück; seit v1.14.4 aus Konsistenzgründen
     * trotzdem über effectiveA11yMode entschieden).
     */
    private boolean checkEngineReady() {
        if (ScreenReader.isEngineReady(this)) {
            return true;
        }
        if (ScreenReader.effectiveA11yMode(this)) {
            outputView.setText(R.string.error_a11y_not_active_output);
            updateStatus();
            return false;
        }
        return checkShizukuReady();
    }

    private boolean checkShizukuReady() {
        if (!Shizuku.pingBinder()) {
            outputView.setText(R.string.error_shizuku_not_running_output);
            updateStatus();
            return false;
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            outputView.setText(R.string.error_shizuku_no_permission_output);
            updateStatus();
            return false;
        }
        return true;
    }

    // ------------------------------------------------------------------
    // „Fokus übernehmen" (setzt das feste Ziel-Paket aus dem Fokus)
    // ------------------------------------------------------------------

    private void adoptFocus() {
        if (!checkEngineReady()) {
            return;
        }
        setStatus(getString(R.string.adopt_status_prompt));
        executor.execute(() -> {
            long deadline = System.currentTimeMillis() + ADOPT_TIMEOUT_MS;
            String found = null;
            while (System.currentTimeMillis() < deadline) {
                String focused = ScreenReader.getForegroundPackage(this);
                if (focused != null && !focused.equals(getPackageName())) {
                    found = focused;
                    break;
                }
                sleep(POLL_INTERVAL_MS);
            }
            final String adopted = found;
            runOnUiThread(() -> {
                if (adopted != null) {
                    targetPackageView.setText(adopted);
                    saveTargetPackage(adopted);
                    statusView.setText(
                            getString(R.string.adopt_status_success, adopted));
                } else {
                    statusView.setText(R.string.adopt_status_failed);
                }
            });
        });
    }

    // ------------------------------------------------------------------
    // Lesen
    // ------------------------------------------------------------------

    private void readScreenText() {
        if (!checkEngineReady()) {
            return;
        }
        if (fixedTargetSwitch.isChecked() && currentTargetPackageInput().isEmpty()) {
            Toast.makeText(this, R.string.toast_fixed_target_empty,
                    Toast.LENGTH_SHORT).show();
        }
        if (fixedModeActive()) {
            readWithFixedTarget(currentTargetPackageInput());
        } else {
            readAuto();
        }
    }

    /** Fest-Modus (optional): warten, bis genau das Ziel-Fenster fokussiert ist. */
    private void readWithFixedTarget(String target) {
        saveTargetPackage(target);
        setStatus(getString(R.string.status_wait_fixed, target));
        outputView.setText(getString(R.string.output_wait_fixed, target));
        executor.execute(() -> {
            ScreenReader.ReadResult result;
            long deadline = System.currentTimeMillis() + READ_TIMEOUT_MS;
            boolean focused = false;
            while (System.currentTimeMillis() < deadline) {
                if (target.equals(ScreenReader.getForegroundPackage(this))) {
                    focused = true;
                    break;
                }
                sleep(POLL_INTERVAL_MS);
            }
            if (focused) {
                result = ScreenReader.readText(this, target);
            } else {
                result = ScreenReader.ReadResult.failure(
                        getString(R.string.error_timeout_fixed, target));
            }
            showReadResult(result);
        });
    }

    /**
     * Auto-Modus (Standard): warten, bis irgendein fremdes Fenster (nicht
     * Copy Screen Text selbst) fokussiert ist, und dessen Paket als Ziel
     * nehmen. Funktioniert ohne Voreinstellung für jede beliebige App.
     */
    private void readAuto() {
        setStatus(getString(R.string.status_auto_prompt));
        outputView.setText(R.string.output_wait_auto);
        executor.execute(() -> {
            ScreenReader.ReadResult result;
            long deadline = System.currentTimeMillis() + READ_TIMEOUT_MS;
            String found = null;
            while (System.currentTimeMillis() < deadline) {
                String focused = ScreenReader.getForegroundPackage(this);
                if (focused != null && !focused.equals(getPackageName())) {
                    found = focused;
                    break;
                }
                sleep(POLL_INTERVAL_MS);
            }
            if (found != null) {
                result = ScreenReader.readText(this, found);
            } else {
                result = ScreenReader.ReadResult.failure(
                        getString(R.string.error_timeout_auto));
            }
            showReadResult(result);
        });
    }

    private void showReadResult(ScreenReader.ReadResult result) {
        runOnUiThread(() -> {
            if (result.text != null) {
                outputView.setText(result.text);
                copyTextToClipboard(result.text);
                // Seit v1.14.3 (Fix 2): Zusammen mit dem Text wird der
                // Zeitpunkt gespeichert. loadLastResult() verwirft das
                // Ergebnis nach 24 Stunden.
                prefs().edit()
                        .putString(ScreenReader.PREF_LAST_RESULT, result.text)
                        .putLong(ScreenReader.PREF_LAST_RESULT_TS,
                                System.currentTimeMillis())
                        .apply();
                CopyHistory.add(this, result.text);
                refreshHistory();
                statusView.setText(
                        getString(R.string.status_read_note_copied, result.note));
            } else {
                outputView.setText(result.error);
            }
        });
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    // ------------------------------------------------------------------
    // Zwischenablage / Teilen
    // ------------------------------------------------------------------

    private void copyTextToClipboard(String text) {
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(
                ClipData.newPlainText(getString(R.string.clipboard_label), text));
    }

    private void copyOutput() {
        CharSequence text = outputView.getText();
        if (text == null || text.length() == 0) {
            Toast.makeText(this, R.string.toast_nothing_to_copy,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        copyTextToClipboard(text.toString());
        CopyHistory.add(this, text.toString());
        refreshHistory();
        Toast.makeText(this, R.string.toast_copied, Toast.LENGTH_SHORT).show();
    }

    private void shareOutput() {
        CharSequence text = outputView.getText();
        if (text == null || text.length() == 0) {
            Toast.makeText(this, R.string.toast_nothing_to_share,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, text.toString());
        startActivity(Intent.createChooser(intent, getString(R.string.share_chooser_title)));
    }
}
