package com.freeworld.tft;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 하루 한 번, 앱(버블)을 켤 때만 최신 통계 데이터를 받아 옵니다.
 * - GitHub에서 매일 자정에 만든 data.json(압축 전송 약 250KB), 랭크별 통계 ranks.json(있을 때만)과 새 아이콘만 받음
 * - 패널을 열고 닫는 동안에는 통신하지 않음 (게임 중 통신 없음)
 * - 받은 데이터는 이전 것을 덮어써서 용량이 늘지 않음. 실패하면 기존 데이터를 그대로 씀
 */
final class Updater {
    static final String BASE = "https://raw.githubusercontent.com/hong8215/mytft/data/";

    interface Done { void run(String msg, boolean changed); }

    private static volatile boolean running = false;

    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()); }

    static File dataFile(Context c) { return new File(c.getFilesDir(), "data.json"); }

    static File iconDir(Context c) { return new File(c.getFilesDir(), "icons"); }

    /** 랭크별 통계 (내려받은 data.json 과 같은 날짜일 때만 씀) */
    static File ranksFile(Context c) { return new File(c.getFilesDir(), "ranks.json"); }

    /** 랭크별 통계를 받아 저장. 날짜가 맞을 때만 바꾸고, 실패하면 예전 파일을 지움 (앱은 랭크 하나 방식으로 동작) */
    private static boolean fetchRanks(Context app, String date) {
        File dst = ranksFile(app);
        try {
            byte[] body = get(BASE + "ranks.json");
            JSONObject test = new JSONObject(new String(body, StandardCharsets.UTF_8));
            if (!date.equals(test.optString("date"))) throw new Exception("랭크 통계 날짜 불일치");
            test = null;
            File tmp = new File(app.getFilesDir(), "ranks.tmp");
            write(tmp, body);
            if (dst.exists()) dst.delete();
            if (!tmp.renameTo(dst)) throw new Exception("저장 실패");
            return true;
        } catch (Exception e) {
            log("ranks fail " + e);
            dst.delete();
            return false;
        }
    }

    /** 지금 쓰는 내려받은 데이터에 맞는 랭크별 통계가 있는지 */
    private static boolean ranksFresh(Context app, String date) {
        File f = ranksFile(app);
        if (!f.exists()) return false;
        try (InputStream in = new java.io.FileInputStream(f)) {
            byte[] head = new byte[64];
            int n = in.read(head);
            return n > 0 && new String(head, 0, n, StandardCharsets.UTF_8).contains("\"date\":\"" + date + "\"");
        } catch (Exception e) { return false; }
    }

    /** 앱에 들어 있는 기본 데이터 날짜 (= 버전 이름) */
    static String bundledDate(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    private static String bundledTime;

    /** 앱에 들어 있는 기본 데이터의 수집 시각 (data.json 의 meta.time, "HH:mm"). 없던 옛 형식이면 "" */
    static synchronized String bundledTime(Context c) {
        if (bundledTime != null) return bundledTime;
        String t = "";
        try (InputStream in = c.getAssets().open("data.json")) {
            byte[] head = new byte[512]; // meta 가 파일 맨 앞에 있음
            int n = in.read(head);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"time\":\"(\\d\\d:\\d\\d)\"").matcher(new String(head, 0, Math.max(0, n), StandardCharsets.UTF_8));
            if (m.find()) t = m.group(1);
        } catch (Exception ignored) {}
        return bundledTime = t;
    }

    /**
     * (날짜 d1, 시각 t1) 이 (d2, t2) 보다 새것인지. 날짜가 같으면 시각으로 (둘 다 있을 때만 — 시각이 없는 옛 형식은 날짜만 비교)
     * 같은 날 서버에서 다시 수집한 데이터도 받게 함
     */
    static boolean newer(String d1, String t1, String d2, String t2) {
        int c = d1.compareTo(d2);
        if (c != 0) return c > 0;
        return !t1.isEmpty() && !t2.isEmpty() && t1.compareTo(t2) > 0;
    }

    /** 내려받은 데이터가 앱 기본 데이터보다 새로우면 그걸 씀 */
    static boolean useDownloaded(Context c) {
        SharedPreferences sp = sp(c);
        return dataFile(c).exists() && newer(sp.getString("fileDate", ""), sp.getString("fileTime", ""), bundledDate(c), bundledTime(c));
    }

    /** 지금 쓰고 있는 데이터 날짜 (+ 시각) */
    static String currentLabel(Context c) {
        boolean dl = useDownloaded(c);
        String d = dl ? sp(c).getString("fileDate", "") : bundledDate(c);
        String t = dl ? sp(c).getString("fileTime", "") : bundledTime(c);
        return t.isEmpty() ? d : d + " " + t;
    }

    /** 설치된 앱의 버전 번호 (yyMMddHH) */
    static long myVersionCode(Context c) {
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return android.os.Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) { return 0; }
    }

    static SharedPreferences sp(Context c) { return c.getSharedPreferences("fw", Context.MODE_PRIVATE); }

    static void log(String m) { android.util.Log.i("FWUpdate", m); }

    /**
     * 새 앱 판만 가볍게 확인: version.json(작음)만 받아 「새 버전」 띠 정보를 갱신. 데이터는 받지 않음.
     * check() 의 1시간 제한 때문에 연달아 나온 판을 놓치던 것을 막으려고 패널을 열 때 부름 (10분에 한 번까지)
     * 띠에 보일 판 번호가 바뀌었을 때만 changed 를 부름
     */
    static void checkApp(Context c, Runnable changed) {
        Context app = c.getApplicationContext();
        SharedPreferences sp = sp(app);
        if (!sp.getBoolean("autoUpdate", true)) return;
        long now = System.currentTimeMillis();
        if (now - sp.getLong("lastAppCheckMs", 0) < 10 * 60 * 1000L) return;
        sp.edit().putLong("lastAppCheckMs", now).apply();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                JSONObject ver = new JSONObject(new String(get(BASE + "version.json"), StandardCharsets.UTF_8));
                JSONObject ap = ver.optJSONObject("app");
                long code = ap == null ? 0 : ap.optLong("code");
                if (code == sp.getLong("appCode", 0)) return;
                sp.edit().putLong("appCode", code).putString("appUrl", ap == null ? "" : ap.optString("url"))
                        .putString("appNotes", ap == null ? "" : ap.optString("notes")).apply();
                log("checkApp code=" + code);
                if (changed != null) main.post(changed);
            } catch (Exception e) { log("checkApp fail " + e); }
        }, "fw-app-check").start();
    }

    static void check(Context c, boolean force, Done done) {
        log("check force=" + force);
        Context app = c.getApplicationContext();
        SharedPreferences sp = sp(app);
        if (!force) {
            if (!sp.getBoolean("autoUpdate", true)) return;
            // 새 데이터는 하루 한 번(자정) 만들어지므로, 앱을 켤 때 1시간에 한 번까지만 확인
            long last = sp.getLong("lastCheckMs", 0);
            if (System.currentTimeMillis() - last < 60 * 60 * 1000L) { log("skip: checked recently"); return; }
            if (sp.getBoolean("wifiOnly", false) && !onWifi(app)) return;
        }
        if (running) return;
        running = true;
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String msg; boolean changed = false;
            try {
                JSONObject ver = new JSONObject(new String(get(BASE + "version.json"), StandardCharsets.UTF_8));
                String remote = ver.optString("date"), remoteTime = ver.optString("time");
                // 새 버전 알림과 공지 (없으면 지움)
                JSONObject ap = ver.optJSONObject("app"), nt = ver.optJSONObject("notice");
                sp.edit()
                        .putLong("appCode", ap == null ? 0 : ap.optLong("code")).putString("appUrl", ap == null ? "" : ap.optString("url"))
                        .putString("appNotes", ap == null ? "" : ap.optString("notes"))
                        .putString("noticeId", nt == null ? "" : nt.optString("id")).putString("noticeText", nt == null ? "" : nt.optString("text"))
                        .putString("noticeUrl", nt == null ? "" : nt.optString("url"))
                        .putString("creatorText", ver.optJSONObject("creator") == null ? "" : ver.optJSONObject("creator").optString("text"))
                        .putString("creatorUrl", ver.optJSONObject("creator") == null ? "" : ver.optJSONObject("creator").optString("url"))
                        .putString("creatorLink", ver.optJSONObject("creator") == null ? "" : ver.optJSONObject("creator").optString("link"))
                        .apply();
                log("app=" + ap + " notice=" + (nt == null ? null : nt.optString("id")));
                boolean dl = useDownloaded(app);
                String local = dl ? sp.getString("fileDate", "") : bundledDate(app);
                String localTime = dl ? sp.getString("fileTime", "") : bundledTime(app);
                log("remote=" + remote + " " + remoteTime + " local=" + local + " " + localTime);
                if (!newer(remote, remoteTime, local, localTime)) {
                    msg = "이미 최신 데이터입니다 (" + local + (localTime.isEmpty() ? "" : " " + localTime) + ")";
                    // 같은 날짜 데이터인데 랭크별 통계만 아직 없으면 (이 기능이 없던 판에서 받은 경우) 그것만 받음
                    if (remote.equals(local) && useDownloaded(app) && ver.optBoolean("ranks") && !ranksFresh(app, remote) && fetchRanks(app, remote)) {
                        Data.reset();
                        changed = true;
                        msg += " · 랭크별 통계 받음";
                    }
                } else {
                    // 1) 데이터: 임시 파일로 받고 내용이 정상일 때만 교체
                    byte[] body = get(BASE + "data.json");
                    JSONObject test = new JSONObject(new String(body, StandardCharsets.UTF_8));
                    if (!remote.equals(test.getJSONObject("meta").optString("date"))) throw new Exception("데이터 날짜 불일치");
                    String gotTime = test.getJSONObject("meta").optString("time", remoteTime);
                    test = null;
                    // 2) 아이콘: 앱에 없고 아직 안 받은 것만 받음. 더 이상 안 쓰는 아이콘은 지움
                    JSONArray icons = ver.optJSONArray("icons");
                    Set<String> need = new HashSet<>();
                    AssetManager am = app.getAssets();
                    int got = 0;
                    for (int i = 0; icons != null && i < icons.length(); i++) {
                        String p = icons.getString(i); // 예: u/da_ashe19
                        need.add(p);
                        File f = new File(iconDir(app), p + ".webp");
                        if (f.exists() || inAssets(am, p)) continue;
                        f.getParentFile().mkdirs();
                        write(f, get(BASE + "icons/" + p + ".webp"));
                        got++;
                    }
                    clean(iconDir(app), iconDir(app), need);
                    File tmp = new File(app.getFilesDir(), "data.tmp");
                    write(tmp, body);
                    File dst = dataFile(app);
                    if (dst.exists()) dst.delete();
                    if (!tmp.renameTo(dst)) throw new Exception("저장 실패");
                    // 3) 랭크별 통계 (없거나 실패해도 데이터는 그대로 씀)
                    boolean rk = false;
                    if (ver.optBoolean("ranks")) rk = fetchRanks(app, remote);
                    else ranksFile(app).delete(); // 이번 데이터에 랭크별 통계가 없음: 예전 날짜 파일은 지움
                    log("ranks=" + rk);
                    sp.edit().putString("fileDate", remote).putString("fileTime", gotTime).apply();
                    Data.reset();
                    changed = true;
                    msg = "데이터를 최신으로 바꿨습니다 (" + ver.optString("patch") + " 패치 · " + remote + (gotTime.isEmpty() ? "" : " " + gotTime) + (got > 0 ? " · 새 아이콘 " + got + "개" : "") + ")";
                }
                sp.edit().putLong("lastCheckMs", System.currentTimeMillis()).apply();
            } catch (Exception e) {
                log("fail " + e);
                msg = "업데이트 확인 실패: 인터넷 연결을 확인하세요";
            }
            sp.edit().putString("lastResult", msg).apply();
            log("done changed=" + changed + " " + msg);
            running = false;
            final String m = msg; final boolean ch = changed;
            if (done != null) main.post(() -> done.run(m, ch));
        }, "fw-update").start();
    }

    private static Set<String> assetIndex;

    private static synchronized boolean inAssets(AssetManager am, String p) {
        if (assetIndex == null) {
            assetIndex = new HashSet<>();
            for (String t : new String[]{"u", "i", "t", "a"}) {
                try { for (String f : am.list("icons/" + t)) assetIndex.add(t + "/" + f.replace(".webp", "")); } catch (Exception ignored) {}
            }
        }
        return assetIndex.contains(p);
    }

    private static void clean(File root, File dir, Set<String> need) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) { clean(root, f, need); continue; }
            String rel = f.getAbsolutePath().substring(root.getAbsolutePath().length() + 1).replace('\\', '/').replace(".webp", "");
            if (!need.contains(rel)) f.delete();
        }
    }

    private static boolean onWifi(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Exception e) { return false; }
    }

    private static byte[] get(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url + "?t=" + System.currentTimeMillis()).openConnection(); // 매번 새 주소로 물어 중간 서버(CDN)의 예전 응답을 피함
        h.setConnectTimeout(8000);
        h.setReadTimeout(15000);
        h.setRequestProperty("Accept-Encoding", "gzip");
        h.setRequestProperty("Cache-Control", "no-cache");
        h.setUseCaches(false);
        try {
            if (h.getResponseCode() != 200) throw new Exception("HTTP " + h.getResponseCode());
            InputStream in = h.getInputStream();
            if ("gzip".equalsIgnoreCase(h.getContentEncoding())) in = new java.util.zip.GZIPInputStream(in);
            ByteArrayOutputStream bo = new ByteArrayOutputStream(1 << 16);
            byte[] buf = new byte[1 << 15];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toByteArray();
        } finally { h.disconnect(); }
    }

    private static void write(File f, byte[] b) throws Exception {
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(b); }
    }
}
