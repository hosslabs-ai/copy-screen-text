package de.uireader.app;

import android.content.Context;
import android.content.pm.PackageInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Update-Prüfung gegen die GitHub-Releases von CST — Copy Screen Text.
 *
 * Ablauf: GET https://api.github.com/repos/&lt;REPO&gt;/releases/latest,
 * tag_name des neuesten Release mit der installierten versionName
 * vergleichen. Ist das Release neuer, meldet die Prüfung die Version
 * und eine URL (direkter APK-Download aus den Release-Assets, sonst
 * die Release-Seite). Kein Auto-Download, kein Zwang — die App zeigt
 * nur einen Hinweis; das Öffnen passiert per Schaltfläche im Browser.
 *
 * Die Prüfung läuft komplett still, solange {@link #REPO} noch den
 * Platzhalter enthält (siehe unten): kein Netzverkehr, kein Fehler,
 * kein Hinweis. Erst wenn der echte Repo-Pfad eingetragen ist, wird
 * sie aktiv.
 */
public final class UpdateChecker {

    // ==================================================================
    //  >>> GITHUB-REPO HIER EINTRAGEN <<<
    //
    //  Sobald das GitHub-Konto angelegt und das Repo erstellt ist,
    //  "OWNER" durch den echten GitHub-Benutzernamen ersetzen
    //  (Format: "benutzername/copy-screen-text").
    //
    //  Solange der Platzhalter "OWNER" steht, ist die Update-Prüfung
    //  inaktiv und wird still übersprungen (isConfigured() == false).
    // ==================================================================
    public static final String REPO = "hosslabs-ai/copy-screen-text";

    private static final String API_URL =
            "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final int TIMEOUT_MS = 10_000;

    public enum Status {
        UPDATE_AVAILABLE,
        UP_TO_DATE,
        NOT_CONFIGURED,
        FAILED
    }

    /** Ergebnis einer Prüfung; url/version nur bei UPDATE_AVAILABLE gesetzt. */
    public static final class Result {
        public final Status status;
        public final String latestVersion;
        public final String url;

        private Result(Status status, String latestVersion, String url) {
            this.status = status;
            this.latestVersion = latestVersion;
            this.url = url;
        }

        static Result of(Status status) {
            return new Result(status, null, null);
        }
    }

    public interface Callback {
        void onResult(Result result);
    }

    private UpdateChecker() {
    }

    /**
     * Ist ein echter Repo-Pfad eingetragen? Platzhalter bedeutet: Der
     * Teil vor dem „/" lautet noch „OWNER".
     */
    public static boolean isConfigured() {
        int slash = REPO.indexOf('/');
        return slash > 0 && !"OWNER".equals(REPO.substring(0, slash));
    }

    /**
     * Prüfung im Hintergrund ausführen; das Ergebnis kommt über den
     * Callback (auf einem Hintergrund-Thread — für UI-Arbeit auf den
     * UI-Thread wechseln). Ohne konfiguriertes Repo kommt sofort
     * NOT_CONFIGURED zurück, ohne dass ein Netzaufruf stattfindet.
     */
    public static void check(Context context, Callback callback) {
        if (!isConfigured()) {
            callback.onResult(Result.of(Status.NOT_CONFIGURED));
            return;
        }
        final Context appContext = context.getApplicationContext();
        Thread thread = new Thread(() -> callback.onResult(checkBlocking(appContext)),
                "cst-update-check");
        thread.setDaemon(true);
        thread.start();
    }

    private static Result checkBlocking(Context context) {
        HttpURLConnection conn = null;
        try {
            String installed = installedVersionName(context);
            if (installed == null) {
                return Result.of(Status.FAILED);
            }
            conn = (HttpURLConnection) new URL(API_URL).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "CopyScreenText/" + installed);
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return Result.of(Status.FAILED);
            }
            StringBuilder body = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    body.append(line);
                }
            }
            JSONObject release = new JSONObject(body.toString());
            String tag = release.optString("tag_name", "");
            String latest = normalizeVersion(tag);
            if (latest.isEmpty() || compareVersions(latest, installed) <= 0) {
                return Result.of(Status.UP_TO_DATE);
            }
            String url = apkAssetUrl(release);
            if (url == null || url.isEmpty()) {
                url = release.optString("html_url", "");
            }
            if (url.isEmpty()) {
                url = "https://github.com/" + REPO + "/releases/latest";
            }
            return new Result(Status.UPDATE_AVAILABLE, latest, url);
        } catch (Exception e) {
            return Result.of(Status.FAILED);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** Direkter APK-Download aus den Release-Assets, falls vorhanden. */
    private static String apkAssetUrl(JSONObject release) {
        JSONArray assets = release.optJSONArray("assets");
        if (assets == null) {
            return null;
        }
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null) {
                continue;
            }
            String name = asset.optString("name", "");
            if (name.toLowerCase().endsWith(".apk")) {
                String url = asset.optString("browser_download_url", "");
                if (!url.isEmpty()) {
                    return url;
                }
            }
        }
        return null;
    }

    private static String installedVersionName(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return info.versionName;
        } catch (Exception e) {
            return null;
        }
    }

    /** „v1.9" → „1.9" (führendes v/V und Leerzeichen entfernen). */
    static String normalizeVersion(String version) {
        if (version == null) {
            return "";
        }
        String v = version.trim();
        if (v.startsWith("v") || v.startsWith("V")) {
            v = v.substring(1);
        }
        return v.trim();
    }

    /**
     * Numerischer Vergleich punktgetrennter Versionen („1.10" &gt; „1.9").
     * Rückgabe &gt; 0, wenn a neuer ist als b; 0 bei Gleichstand.
     */
    static int compareVersions(String a, String b) {
        String[] partsA = normalizeVersion(a).split("\\.");
        String[] partsB = normalizeVersion(b).split("\\.");
        int length = Math.max(partsA.length, partsB.length);
        for (int i = 0; i < length; i++) {
            int numA = i < partsA.length ? leadingNumber(partsA[i]) : 0;
            int numB = i < partsB.length ? leadingNumber(partsB[i]) : 0;
            if (numA != numB) {
                return Integer.compare(numA, numB);
            }
        }
        return 0;
    }

    private static int leadingNumber(String part) {
        int end = 0;
        while (end < part.length() && Character.isDigit(part.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return 0;
        }
        try {
            return Integer.parseInt(part.substring(0, end));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
