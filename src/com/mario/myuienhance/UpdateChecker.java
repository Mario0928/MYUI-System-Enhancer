package com.mario.myuienhance;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * GitHub Releases 应用内检查更新工具
 * 仓库发布页: https://github.com/Mario0928/MYUI-System-Enhancer/releases
 */
public final class UpdateChecker {
    public static final String REPO_OWNER = "Mario0928";
    public static final String REPO_NAME = "MYUI-System-Enhancer";
    public static final String RELEASES_PAGE_URL =
            "https://github.com/" + REPO_OWNER + "/" + REPO_NAME + "/releases";
    private static final String LATEST_API_URL =
            "https://api.github.com/repos/" + REPO_OWNER + "/" + REPO_NAME + "/releases/latest";
    private static final String LATEST_WEB_URL =
            "https://github.com/" + REPO_OWNER + "/" + REPO_NAME + "/releases/latest";

    public static final class ReleaseInfo {
        public final boolean success;
        public final boolean hasUpdate;
        public final String currentVersion;
        public final String latestTag;
        public final String releaseTitle;
        public final String releaseNotes;
        public final String publishedAt;
        public final String htmlUrl;
        public final String apkDownloadUrl;
        public final String errorMessage;

        public ReleaseInfo(boolean success, boolean hasUpdate, String currentVersion,
                           String latestTag, String releaseTitle, String releaseNotes,
                           String publishedAt, String htmlUrl, String apkDownloadUrl,
                           String errorMessage) {
            this.success = success;
            this.hasUpdate = hasUpdate;
            this.currentVersion = currentVersion;
            this.latestTag = latestTag;
            this.releaseTitle = releaseTitle;
            this.releaseNotes = releaseNotes;
            this.publishedAt = publishedAt;
            this.htmlUrl = htmlUrl;
            this.apkDownloadUrl = apkDownloadUrl;
            this.errorMessage = errorMessage;
        }
    }

    public interface Callback {
        void onResult(ReleaseInfo info);
    }

    private UpdateChecker() {}

    public static void checkLatestAsync(final String currentVersion, final Callback cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                final ReleaseInfo res = fetchLatestSync(currentVersion);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (cb != null) cb.onResult(res);
                    }
                });
            }
        }, "MYUI-UpdateCheck").start();
    }

    private static ReleaseInfo fetchLatestSync(String currentVersion) {
        String apiErr = null;
        // 1. Primary: GitHub Releases API (full release notes & direct APK asset URL)
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(LATEST_API_URL).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(12000);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "MYUI-System-Enhancer/" + currentVersion);
            int code = conn.getResponseCode();
            if (code == 200) {
                String body = readStream(conn.getInputStream());
                JSONObject obj = new JSONObject(body);
                String tag = obj.optString("tag_name", "").trim();
                String title = obj.optString("name", tag).trim();
                String notes = obj.optString("body", "").trim();
                String pub = obj.optString("published_at", "").replace("T", " ").replace("Z", " UTC");
                String htmlUrl = obj.optString("html_url", RELEASES_PAGE_URL).trim();
                if (htmlUrl.isEmpty()) htmlUrl = RELEASES_PAGE_URL;

                String apkUrl = "";
                JSONArray assets = obj.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.optJSONObject(i);
                        if (a == null) continue;
                        String name = a.optString("name", "");
                        if (name.toLowerCase().endsWith(".apk")) {
                            apkUrl = a.optString("browser_download_url", "");
                            break;
                        }
                    }
                }
                if (!tag.isEmpty()) {
                    boolean newer = compareVersions(tag, currentVersion) > 0;
                    return new ReleaseInfo(true, newer, currentVersion, tag, title, notes, pub, htmlUrl, apkUrl, null);
                }
            } else {
                apiErr = "HTTP " + code;
            }
        } catch (Throwable t) {
            apiErr = t.getClass().getSimpleName() + ": " + t.getMessage();
        } finally {
            if (conn != null) conn.disconnect();
        }

        // 2. Fallback: GitHub web /releases/latest 302 Location header (no API rate-limit!)
        HttpURLConnection web = null;
        try {
            web = (HttpURLConnection) new URL(LATEST_WEB_URL).openConnection();
            web.setInstanceFollowRedirects(false);
            web.setRequestMethod("HEAD");
            web.setConnectTimeout(10000);
            web.setReadTimeout(10000);
            web.setRequestProperty("User-Agent", "MYUI-System-Enhancer/" + currentVersion);
            int code = web.getResponseCode();
            String loc = web.getHeaderField("Location");
            if ((code == 301 || code == 302 || code == 303 || code == 307 || code == 308)
                    && loc != null && loc.contains("/releases/tag/")) {
                int idx = loc.lastIndexOf("/releases/tag/");
                String tag = loc.substring(idx + "/releases/tag/".length()).trim();
                int q = tag.indexOf('?');
                if (q > 0) tag = tag.substring(0, q);
                if (!tag.isEmpty()) {
                    boolean newer = compareVersions(tag, currentVersion) > 0;
                    String fullUrl = loc.startsWith("http") ? loc : (RELEASES_PAGE_URL + "/tag/" + tag);
                    return new ReleaseInfo(true, newer, currentVersion, tag, "myui系统增强 " + tag,
                            "已通过发布页检测到最新版本，请点击下方按钮前往 GitHub 发布页查看详情与下载。",
                            "", fullUrl, "", null);
                }
            }
        } catch (Throwable t) {
            if (apiErr == null) apiErr = t.getClass().getSimpleName() + ": " + t.getMessage();
        } finally {
            if (web != null) web.disconnect();
        }

        return new ReleaseInfo(false, false, currentVersion, "", "", "", "",
                RELEASES_PAGE_URL, "", apiErr != null ? apiErr : "无法连接 GitHub");
    }

    private static String readStream(InputStream is) throws Exception {
        if (is == null) return "";
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toString("UTF-8");
        } finally {
            try { is.close(); } catch (Throwable ignored) {}
        }
    }

    /**
     * Compares two semantic version strings (e.g. "v1.4.0" vs "1.3.0").
     * Returns >0 if remote > local, 0 if equal, <0 if remote < local.
     */
    public static int compareVersions(String remote, String local) {
        int[] r = parseVersionParts(remote);
        int[] l = parseVersionParts(local);
        int len = Math.max(r.length, l.length);
        for (int i = 0; i < len; i++) {
            int rv = i < r.length ? r[i] : 0;
            int lv = i < l.length ? l[i] : 0;
            if (rv != lv) return rv - lv;
        }
        return 0;
    }

    private static int[] parseVersionParts(String ver) {
        if (ver == null) return new int[] { 0 };
        String clean = ver.trim();
        if (clean.startsWith("v") || clean.startsWith("V")) {
            clean = clean.substring(1);
        }
        int dash = clean.indexOf('-');
        if (dash > 0) clean = clean.substring(0, dash);
        String[] parts = clean.split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                out[i] = Integer.parseInt(parts[i].replaceAll("[^0-9]", ""));
            } catch (Throwable ignored) {
                out[i] = 0;
            }
        }
        return out;
    }

    public static void openUrlInBrowser(Context ctx, String url) {
        if (ctx == null) return;
        String target = (url == null || url.trim().isEmpty()) ? RELEASES_PAGE_URL : url.trim();
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(target));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }
}
