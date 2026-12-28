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
 * 최신 통계 데이터를 받아 옵니다.
 * - GitHub 예약 작업이 매일 오전 중에 만든 데이터(gzip 전송 약 490KB), 랭크별 통계 ranks.json(있을 때만)과 새 아이콘만 받음
 *   데이터는 version.json 에 split 이 있으면 본 파일 core.json + 조합 상세 comps_detail.json (앱의 data.json · comps_detail.json 으로 저장),
 *   없으면(예전 수집기) 전부 든 data.json. 서버의 data.json 은 예전 판 앱을 위해 계속 전부 든 모양으로 올라감
 *   (예약은 자정에 걸려 있지만 GitHub 이 늦게 돌려 실제로는 오전 중에 바뀜)
 * - 앱(버블)을 켤 때 확인(1시간에 한 번까지). 패널을 열 때는 작은 version.json 만 보고(3분에 한 번까지) 데이터가 새로우면 받음
 * - 받은 데이터는 이전 것을 덮어써서 용량이 늘지 않음. 실패하면 기존 데이터를 그대로 씀
 */
final class Updater {
    static final String BASE = "https://raw.githubusercontent.com/hong8215/mytft/data/";

    interface Done { void run(String msg, boolean changed); }

    private static volatile boolean running = false;
    /** 지금 도는 일이 업데이트 확인(run)인지 — 기간 받기(fetchPeriod)와 구분 (12-28 사용자) */
    private static boolean runningCheck = false;
    /** 확인이 도는 중에 「지금 확인」을 또 눌렀을 때: 진행 중인 확인이 끝나면 같은 결과를 함께 알려 줌 (12-28 사용자) */
    private static final java.util.List<Done> waiters = new java.util.ArrayList<>();

    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()); }

    static File dataFile(Context c) { return new File(c.getFilesDir(), "data.json"); }

    /** 조합 상세 (나눈 데이터일 때 본 파일 data.json 과 짝). 서버·앱 assets 이름도 같음 (tools/split.mjs) */
    static final String DETAIL = "comps_detail.json";

    static File detailFile(Context c) { return new File(c.getFilesDir(), DETAIL); }

    /**
     * 받은 파일 앞부분(meta)의 날짜(·시각)가 맞고 끝이 잘리지 않았는지. 날짜 하나 보려고 전체를 JSON 으로 읽지 않음
     * (data.json 은 글자로 바꾸고 JSON 트리를 만들면 수십 MB). 내용이 깨졌으면 Data.loadSafe 가 앱에 든 데이터로 돌림
     */
    private static boolean bodyMatches(byte[] b, String date, String time) {
        if (b == null || b.length < 2) return false;
        int e = b.length - 1;
        while (e > 0 && (b[e] == ' ' || b[e] == '\n' || b[e] == '\r' || b[e] == '\t')) e--;
        if (b[0] != '{' || b[e] != '}') return false;
        String h = new String(b, 0, Math.min(b.length, 512), StandardCharsets.UTF_8);
        return h.contains("\"date\":\"" + date + "\"") && (time == null || time.isEmpty() || h.contains("\"time\":\"" + time + "\""));
    }

    /** 받은 파일 앞부분의 시각 ("HH:mm", meta.time). 없으면 def */
    private static String headTime(byte[] b, String def) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"time\":\"(\\d\\d:\\d\\d)\"").matcher(new String(b, 0, Math.min(b.length, 512), StandardCharsets.UTF_8));
        return m.find() ? m.group(1) : def;
    }

    static File iconDir(Context c) { return new File(c.getFilesDir(), "icons"); }

    /** 랭크별 통계 (내려받은 data.json 과 같은 날짜일 때만 씀) */
    static File ranksFile(Context c) { return new File(c.getFilesDir(), "ranks.json"); }

    /** 랭크별 통계를 받아 저장. 날짜가 맞을 때만 바꾸고, 실패하면 예전 파일을 지움 (앱은 랭크 하나 방식으로 동작) */
    private static boolean fetchRanks(Context app, String date) {
        File dst = ranksFile(app);
        try {
            byte[] body = get(BASE + "ranks.json");
            if (!bodyMatches(body, date, null)) throw new Exception("랭크 통계 날짜 불일치");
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

    // ---------- 통계 기간 (1·3·7일) ----------
    // 기본 기간(3일)은 data.json·ranks.json. 다른 기간은 data-<N>d.json(기간에 따라 바뀌는 숫자만)·ranks-<N>d.json 을
    // 고른 기간 것만 받아 두고, Data 가 기본 data.json 위에 덧씌움. 기본 파일과 날짜+시각이 같을 때만 씀

    static File periodDataFile(Context c, int days) { return new File(c.getFilesDir(), "data-" + days + "d.json"); }

    static File periodRanksFile(Context c, int days) { return new File(c.getFilesDir(), "ranks-" + days + "d.json"); }

    /** 고를 수 있는 기간 (version.json 의 periods). 옛 version.json 이라 없으면 빈 목록 → 기간 고르기를 숨김 */
    static java.util.List<Integer> periods(Context c) {
        java.util.List<Integer> r = new java.util.ArrayList<>();
        for (String s : sp(c).getString("periods", "").split(",")) {
            try { if (!s.isEmpty()) r.add(Integer.parseInt(s)); } catch (NumberFormatException ignored) {}
        }
        return r;
    }

    /** version.json 의 기간 목록을 저장. 고른 기간이 목록에 없으면 기본(3일)으로 */
    private static void savePeriods(SharedPreferences sp, JSONObject ver) {
        JSONArray ps = ver.optJSONArray("periods");
        StringBuilder b = new StringBuilder();
        boolean has = false;
        int want = sp.getInt("period", 3);
        for (int i = 0; ps != null && i < ps.length(); i++) {
            int d = ps.optInt(i);
            if (d <= 0) continue;
            b.append(b.length() > 0 ? "," : "").append(d);
            if (d == want) has = true;
        }
        SharedPreferences.Editor e = sp.edit().putString("periods", ps != null && ps.length() > 1 ? b.toString() : "");
        if (!has && want != 3) { e.putInt("period", 3); Prefs.period = 3; } // 화면 설정값도 같이 (안 바꾸면 Prefs.save 가 옛 기간을 다시 씀)
        e.apply();
    }

    /** 파일 앞부분(meta)의 날짜·시각이 맞는지 */
    private static boolean headMatches(File f, String date, String time) {
        if (!f.exists()) return false;
        try (InputStream in = new java.io.FileInputStream(f)) {
            byte[] head = new byte[160];
            int n = in.read(head);
            String h = n > 0 ? new String(head, 0, n, StandardCharsets.UTF_8) : "";
            return h.contains("\"date\":\"" + date + "\"") && (time == null || time.isEmpty() || h.contains("\"time\":\"" + time + "\""));
        } catch (Exception e) { return false; }
    }

    /** 이 기간의 파일이 지금 데이터(날짜+시각)와 짝이 맞게 받아져 있는지. ranks 가 필요 없으면 data 파일만 봄 */
    static boolean periodFresh(Context c, int days, String date, String time, boolean needRanks) {
        return headMatches(periodDataFile(c, days), date, time) && (!needRanks || headMatches(periodRanksFile(c, days), date, time));
    }

    /** 고른 기간 것만 남기고 다른 기간 파일은 지움 (용량이 늘지 않게) */
    private static void cleanPeriods(Context app, int keep) {
        File[] fs = app.getFilesDir().listFiles();
        if (fs == null) return;
        for (File f : fs) {
            String n = f.getName();
            if ((n.startsWith("data-") || n.startsWith("ranks-")) && n.endsWith("d.json") && !n.endsWith("-" + keep + "d.json")) f.delete();
        }
    }

    /** 한 기간의 data·ranks 파일을 받아 저장. 날짜+시각이 기본 데이터와 같을 때만. 실패하면 둘 다 지우고 false */
    private static boolean fetchPeriodFiles(Context app, int days, String date, String time, boolean withRanks) {
        File df = periodDataFile(app, days), rf = periodRanksFile(app, days);
        try {
            byte[] body = get(BASE + "data-" + days + "d.json");
            if (!bodyMatches(body, date, time)) throw new Exception("기간 데이터 날짜 불일치");
            byte[] rbody = null;
            if (withRanks) {
                rbody = get(BASE + "ranks-" + days + "d.json");
                if (!bodyMatches(rbody, date, time)) throw new Exception("기간 랭크 통계 날짜 불일치");
            }
            File tmp = new File(app.getFilesDir(), "period.tmp");
            write(tmp, body);
            if (df.exists()) df.delete();
            if (!tmp.renameTo(df)) throw new Exception("저장 실패");
            if (rbody != null) {
                write(tmp, rbody);
                if (rf.exists()) rf.delete();
                if (!tmp.renameTo(rf)) throw new Exception("저장 실패");
            } else rf.delete();
            return true;
        } catch (Exception e) {
            log("period " + days + " fail " + e);
            df.delete(); rf.delete();
            return false;
        }
    }

    interface PeriodDone { void run(boolean ok, String msg); }

    /**
     * 기간을 고를 때 그 기간 파일을 받음 (패널에서 부름). 서버 데이터가 더 새로우면 기본 데이터부터 새로 받음.
     * 성공하면 ok=true (Data.reset 은 부르는 쪽에서), 실패하면 ok=false 와 짧은 문구
     */
    static void fetchPeriod(Context c, int days, PeriodDone done) {
        Context app = c.getApplicationContext();
        SharedPreferences sp = sp(app);
        Handler main = new Handler(Looper.getMainLooper());
        if (running) { main.post(() -> done.run(false, "데이터를 받는 중입니다. 잠시 후 다시 골라 주세요")); return; }
        running = true;
        new Thread(() -> {
            boolean ok = false; String msg;
            try {
                JSONObject ver = new JSONObject(new String(get(BASE + "version.json"), StandardCharsets.UTF_8));
                savePeriods(sp, ver);
                if (!periods(app).contains(days)) throw new Exception("이 기간 없음");
                String remote = ver.optString("date"), remoteTime = ver.optString("time");
                boolean dl = useDownloaded(app);
                String local = dl ? sp.getString("fileDate", "") : bundledDate(app);
                String localTime = dl ? sp.getString("fileTime", "") : bundledTime(app);
                if (newer(remote, remoteTime, local, localTime)) {
                    // 서버에 더 새 데이터가 있음: 기본 데이터부터 받고 고른 기간 것도 같이 받음
                    downloadBase(app, sp, ver, remote, remoteTime, days);
                    ok = periodFresh(app, days, remote, remoteTime, ver.optBoolean("ranks"));
                } else if (remote.equals(local) && (remoteTime.isEmpty() || localTime.isEmpty() || remoteTime.equals(localTime))) {
                    ok = fetchPeriodFiles(app, days, remote, remoteTime, ver.optBoolean("ranks"));
                    if (ok) cleanPeriods(app, days);
                }
                msg = ok ? "" : days + "일 통계를 받지 못해 3일 통계로 봅니다";
            } catch (Exception e) {
                log("fetchPeriod fail " + e);
                msg = days + "일 통계를 받지 못해 3일 통계로 봅니다 (인터넷 연결 확인)";
            }
            running = false;
            final boolean o = ok; final String m = msg;
            main.post(() -> done.run(o, m));
        }, "fw-period").start();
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

    private static String bundledDate;

    /**
     * 앱에 들어 있는 기본 데이터 날짜 (data.json 의 meta.date, "yyyy-MM-dd").
     * 예전엔 버전 이름(versionName)이 곧 데이터 날짜였지만, 12-23 부터 버전 이름은 「1.3.0」 모양이라 파일에서 직접 읽음
     */
    static synchronized String bundledDate(Context c) {
        if (bundledDate != null) return bundledDate;
        String d = "";
        try (InputStream in = c.getAssets().open("data.json")) {
            byte[] head = new byte[512]; // meta 가 파일 맨 앞에 있음
            int n = in.read(head);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"date\":\"(\\d{4}-\\d\\d-\\d\\d)\"").matcher(new String(head, 0, Math.max(0, n), StandardCharsets.UTF_8));
            if (m.find()) d = m.group(1);
        } catch (Exception ignored) {}
        if (d.isEmpty()) { // 옛 형식 대비: 버전 이름이 날짜 모양이면 그것
            try {
                String vn = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
                if (vn != null && vn.matches("\\d{4}-\\d\\d-\\d\\d")) d = vn;
            } catch (Exception ignored) {}
        }
        return bundledDate = d;
    }

    /** 화면에 보이는 앱 버전 (예 "1.3.0"). 버전 이름이 옛 날짜 모양이면 "" */
    static String myVersionName(Context c) {
        try {
            String vn = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
            return vn != null && vn.matches("\\d+\\.\\d+\\.\\d+") ? vn : "";
        } catch (Exception e) { return ""; }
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
    /** 지금 앱의 판 번호. 실행 중에는 바뀌지 않으므로 (새 판을 깔면 프로세스가 새로 뜸) 한 번만 물어봄 —
     *  예전엔 조합 목록을 그릴 때마다(탭·필터 누를 때마다) 패키지 관리자에 시스템 호출 */
    private static volatile long myCode;

    static long myVersionCode(Context c) {
        long got = myCode;
        if (got > 0) return got;
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            got = android.os.Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            myCode = got;
            return got;
        } catch (Exception e) { return 0; }
    }

    static SharedPreferences sp(Context c) { return c.getSharedPreferences("fw", Context.MODE_PRIVATE); }

    static void log(String m) { android.util.Log.i("FWUpdate", m); }

    /**
     * 패널을 열 때 가볍게 확인 (3분에 한 번까지): 배포 목록(releases API 한 번)으로 새 앱 판을, version.json(raw, 작음)으로 데이터 날짜를 봄.
     * check() 의 1시간 제한 때문에 연달아 나온 판·늦게 나온 데이터를 놓치던 것을 막음.
     * 띠에 보일 판 번호가 바뀌었을 때만 changed 를 부르고, version.json 의 데이터가 지금 것보다 새로우면 데이터를 받은 뒤 dataDone 을 부름
     */
    static void checkApp(Context c, Runnable changed, Done dataDone) {
        Context app = c.getApplicationContext();
        SharedPreferences sp = sp(app);
        if (!sp.getBoolean("autoUpdate", true)) return;
        long now = System.currentTimeMillis();
        if (now - sp.getLong("lastAppCheckMs", 0) < 3 * 60 * 1000L) return; // 3분에 한 번까지 (GitHub 묻기 한도 시간당 60번 안쪽)
        sp.edit().putLong("lastAppCheckMs", now).apply();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            JSONObject ver = null;
            try {
                ver = new JSONObject(new String(get(BASE + "version.json"), StandardCharsets.UTF_8)); // raw 주소: GitHub API 한도와 무관
                try { savePeriods(sp, ver); } catch (Exception ignored) {} // 기간 목록도 같이 (기간 고르기 단추를 보일지)
            } catch (Exception e) { log("checkApp version fail " + e); }
            try {
                // 1) 배포 목록에서 바로 (올리자마자 보임). 2) 안 되면 데이터 가지의 version.json (수집 3분 + 중간 서버 캐시 5분 늦음)
                JSONObject ap = latestApp();
                boolean fromRelease = ap != null;
                if (ap == null && ver != null) ap = ver.optJSONObject("app");
                long code = ap == null ? 0 : ap.optLong("code"), stored = sp.getLong("appCode", 0);
                // 배포 목록은 그대로 믿고, 늦게 바뀌는 version.json 은 저장값보다 클 때만 (예전 판 번호로 덮어써 「새 버전」 띠가 사라지던 것 막음)
                if (fromRelease ? code > 0 && code != stored : code > stored) {
                    sp.edit().putLong("appCode", code).putString("appUrl", ap.optString("url"))
                            .putString("appNotes", ap.optString("notes")).apply();
                    log("checkApp code=" + code);
                    UpdateInstaller.autoTick(app); // 새 판: Wi-Fi 면 미리 받아 두고, 쉬는 동안 설치
                    if (changed != null) main.post(changed);
                }
            } catch (Exception e) { log("checkApp fail " + e); }
            // 데이터: version.json 의 날짜·시각이 지금 쓰는 데이터보다 새로우면 받음 (releases API 는 더 부르지 않음)
            if (ver != null && dataDone != null) {
                boolean dl = useDownloaded(app);
                String local = dl ? sp.getString("fileDate", "") : bundledDate(app);
                String localTime = dl ? sp.getString("fileTime", "") : bundledTime(app);
                if (newer(ver.optString("date"), ver.optString("time"), local, localTime)) {
                    log("checkApp: newer data " + ver.optString("date") + " " + ver.optString("time"));
                    run(app, false, false, dataDone);
                }
            }
        }, "fw-app-check").start();
    }

    /**
     * 새 앱 판을 GitHub 배포 목록(가장 최근 배포)에서 바로 읽음: {code, url, notes}. 실패하면 null.
     * 데이터 가지의 version.json 은 수집이 끝나야(약 3분) 바뀌고, raw 주소는 중간 서버가 5분까지 옛 내용을 줘서
     * 배포 뒤 「새 버전」 띠가 10~20분 늦게 뜨던 것을 막음 (12-21)
     */
    static JSONObject latestApp() {
        try {
            HttpURLConnection h = (HttpURLConnection) new URL("https://api.github.com/repos/hong8215/mytft/releases/latest").openConnection();
            h.setConnectTimeout(6000);
            h.setReadTimeout(8000);
            h.setRequestProperty("Accept", "application/vnd.github+json");
            h.setRequestProperty("User-Agent", "MyTFT-app");
            h.setUseCaches(false);
            try {
                if (h.getResponseCode() != 200) return null;
                InputStream in = h.getInputStream();
                ByteArrayOutputStream bo = new ByteArrayOutputStream(1 << 14);
                byte[] buf = new byte[1 << 13];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
                JSONObject r = new JSONObject(new String(bo.toByteArray(), StandardCharsets.UTF_8));
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("app-(\\d{8,})").matcher(r.optString("tag_name"));
                if (!m.find()) return null;
                String notes = r.optString("body").trim();
                int cut = notes.indexOf('\n');
                if (cut > 0) notes = notes.substring(0, cut).trim();
                if (notes.length() > 60) notes = notes.substring(0, 60) + "…";
                return new JSONObject().put("code", Long.parseLong(m.group(1)))
                        .put("url", "https://github.com/hong8215/mytft/releases/latest/download/MyTFT.apk").put("notes", notes);
            } finally { h.disconnect(); }
        } catch (Exception e) { log("latestApp fail " + e); return null; }
    }

    static void check(Context c, boolean force, Done done) { run(c, force, true, done); }

    /**
     * force: 설정의 「지금 확인」 (제한 없이). hourGate: 1시간 제한·배포 목록 확인을 할지 —
     * 패널을 열 때(checkApp)는 이미 새 데이터를 확인했으므로 1시간 제한 없이 받고, releases API 도 다시 부르지 않음
     */
    private static void run(Context c, boolean force, boolean hourGate, Done done) {
        log("check force=" + force + " gate=" + hourGate);
        Context app = c.getApplicationContext();
        SharedPreferences sp = sp(app);
        if (!force) {
            if (!sp.getBoolean("autoUpdate", true)) return;
            // 새 데이터는 하루 한 번(오전 중) 만들어지므로, 앱을 켤 때 1시간에 한 번까지만 확인
            long last = sp.getLong("lastCheckMs", 0);
            if (hourGate && System.currentTimeMillis() - last < 60 * 60 * 1000L) { log("skip: checked recently"); return; }
            if (sp.getBoolean("wifiOnly", false) && !onWifi(app)) return;
        }
        Handler main = new Handler(Looper.getMainLooper());
        // 이미 도는 중이면 완료 콜백을 버리지 않음 — 예전엔 그냥 return 해 설정 「확인 중...」에서 멈춤 (12-28 사용자)
        synchronized (Updater.class) {
            if (running) {
                if (done != null) {
                    if (runningCheck) waiters.add(done); // 진행 중인 확인이 끝날 때 함께 알림
                    else main.post(() -> done.run("데이터를 받는 중입니다. 잠시 후 다시 눌러 주세요", false)); // 기간 받기 중
                }
                return;
            }
            running = true;
            runningCheck = true;
        }
        new Thread(() -> {
            String msg; boolean changed = false;
            try {
                JSONObject ver = new JSONObject(new String(get(BASE + "version.json"), StandardCharsets.UTF_8));
                String remote = ver.optString("date"), remoteTime = ver.optString("time");
                // 새 버전 알림과 공지 (없으면 지움)
                JSONObject ap = ver.optJSONObject("app"), nt = ver.optJSONObject("notice");
                JSONObject la = force || hourGate ? latestApp() : null; // 배포 목록이 더 새 판이면 그것으로 (version.json 은 몇 분 늦음)
                if (la != null && (ap == null || la.optLong("code") > ap.optLong("code"))) ap = la;
                SharedPreferences.Editor ed = sp.edit();
                // 배포 목록을 못 읽었으면 version.json 의 판 번호는 저장값보다 클 때만 (늦은 번호로 덮어쓰지 않게)
                if (la != null || (ap != null && ap.optLong("code") > sp.getLong("appCode", 0))) {
                    ed.putLong("appCode", ap == null ? 0 : ap.optLong("code")).putString("appUrl", ap == null ? "" : ap.optString("url"))
                            .putString("appNotes", ap == null ? "" : ap.optString("notes"));
                }
                ed
                        .putString("noticeId", nt == null ? "" : nt.optString("id")).putString("noticeText", nt == null ? "" : nt.optString("text"))
                        .putString("noticeUrl", nt == null ? "" : nt.optString("url"))
                        .putString("creatorText", ver.optJSONObject("creator") == null ? "" : ver.optJSONObject("creator").optString("text"))
                        .putString("creatorUrl", ver.optJSONObject("creator") == null ? "" : ver.optJSONObject("creator").optString("url"))
                        .putString("creatorLink", ver.optJSONObject("creator") == null ? "" : ver.optJSONObject("creator").optString("link"))
                        .apply();
                log("app=" + ap + " notice=" + (nt == null ? null : nt.optString("id")));
                UpdateInstaller.autoTick(app); // 새 판이 있으면 Wi-Fi 일 때 미리 받아 둠 (없으면 아무것도 안 함)
                savePeriods(sp, ver);
                int period = sp.getInt("period", 3);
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
                    // 고른 기간(1·7일 등) 파일이 이 데이터와 짝이 안 맞으면 그것만 받음. 못 받으면 3일로
                    if (period != 3 && remote.equals(local) && (remoteTime.isEmpty() || localTime.isEmpty() || remoteTime.equals(localTime))
                            && !periodFresh(app, period, remote, remoteTime, ver.optBoolean("ranks"))) {
                        if (fetchPeriodFiles(app, period, remote, remoteTime, ver.optBoolean("ranks"))) { cleanPeriods(app, period); msg += " · " + period + "일 통계 받음"; }
                        else { sp.edit().putInt("period", 3).apply(); Prefs.period = 3; msg += " · " + period + "일 통계를 받지 못해 3일로 바꿈"; }
                        Data.reset();
                        changed = true;
                    }
                } else {
                    msg = downloadBase(app, sp, ver, remote, remoteTime, period);
                    changed = true;
                }
                sp.edit().putLong("lastCheckMs", System.currentTimeMillis()).apply();
            } catch (Exception e) {
                log("fail " + e);
                // 인터넷 문제(IOException)만 「인터넷 연결」, 받은 자료가 안 맞으면 그렇게 (12-28 사용자)
                msg = e instanceof java.io.IOException ? "업데이트 확인 실패: 인터넷 연결을 확인하세요" : "업데이트 확인 실패: 받은 데이터가 맞지 않습니다 (잠시 뒤 다시 시도)";
            }
            sp.edit().putString("lastResult", msg).apply();
            log("done changed=" + changed + " " + msg);
            java.util.List<Done> ws;
            synchronized (Updater.class) { // 기다리던 콜백을 꺼내고 끝냄 (12-28 사용자)
                ws = new java.util.ArrayList<>(waiters);
                waiters.clear();
                runningCheck = false;
                running = false;
            }
            final String m = msg; final boolean ch = changed;
            if (done != null) main.post(() -> done.run(m, ch));
            // 기다리던 쪽엔 문구만 — 데이터 다시 읽기는 처음 부른 쪽(done)이 이미 하므로 두 번 하지 않게 changed 는 done 이 없을 때만 (12-28 사용자)
            final boolean wch = done == null && ch;
            for (Done d : ws) main.post(() -> d.run(m, wch));
        }, "fw-update").start();
    }

    /**
     * 새 기본 데이터(data.json)·아이콘·랭크별 통계를 받아 교체하고, 고른 기간(period)이 기본이 아니면 그 기간 파일도 받음.
     * 기간 파일을 못 받으면 기간을 3일로 돌림. 돌려주는 값은 사용자에게 보일 문구
     */
    private static String downloadBase(Context app, SharedPreferences sp, JSONObject ver, String remote, String remoteTime, int period) throws Exception {
        String msg;
        // 1) 데이터: 임시 파일로 받고 날짜가 맞을 때만 교체.
        //    나눈 데이터(version.json 의 split)면 가벼운 본 파일(core.json) + 조합 상세(comps_detail.json), 아니면 전부 든 data.json
        boolean split = ver.optBoolean("split");
        byte[] body = get(BASE + (split ? "core.json" : "data.json"));
        if (!bodyMatches(body, remote, null)) throw new Exception("데이터 날짜 불일치");
        String gotTime = headTime(body, remoteTime);
        byte[] detail = null;
        if (split) {
            detail = get(BASE + DETAIL);
            if (!bodyMatches(detail, remote, gotTime)) throw new Exception("조합 상세 날짜 불일치");
        }
        // 2) 아이콘: 앱에 없고 아직 안 받은 것만 받음. 더 이상 안 쓰는 아이콘은 지움
        JSONArray icons = ver.optJSONArray("icons");
        Set<String> need = new HashSet<>();
        AssetManager am = app.getAssets();
        int got = 0, iconFail = 0;
        for (int i = 0; icons != null && i < icons.length(); i++) {
            String p = icons.getString(i); // 예: u/da_ashe19
            need.add(p);
            File f = new File(iconDir(app), p + ".webp");
            if (f.exists() || inAssets(am, p)) continue;
            f.getParentFile().mkdirs();
            // 아이콘 하나를 못 받아도 데이터 받기 전체를 실패시키지 않음: 건너뛰고 다음 확인 때 다시 받음.
            // 임시 파일에 다 쓴 뒤 이름을 바꿔, 받다 끊긴 반쪽 파일이 「이미 있음」으로 남지 않게 (12-28 사용자)
            try {
                File it = new File(f.getParentFile(), f.getName() + ".tmp");
                write(it, get(BASE + "icons/" + p + ".webp"));
                if (!it.renameTo(f)) { it.delete(); throw new Exception("저장 실패"); }
                got++;
            } catch (Exception e) { iconFail++; log("icon fail " + p + " " + e); }
        }
        // 조합 상세를 먼저 바꿈 (본 파일이 바뀌기 전에 짝이 준비되게). 전부 든 data.json 이면 옛 상세 파일은 지움
        File df = detailFile(app);
        if (detail != null) {
            File dt = new File(app.getFilesDir(), "detail.tmp");
            write(dt, detail);
            if (df.exists()) df.delete();
            if (!dt.renameTo(df)) throw new Exception("저장 실패");
        } else df.delete();
        File tmp = new File(app.getFilesDir(), "data.tmp");
        write(tmp, body);
        File dst = dataFile(app);
        if (dst.exists()) dst.delete();
        if (!tmp.renameTo(dst)) throw new Exception("저장 실패");
        // 더 이상 안 쓰는 아이콘은 새 데이터로 바꾼 뒤에 지움 (먼저 지우면 교체 실패 때 옛 데이터의 아이콘이 빠짐) (12-28 사용자)
        clean(iconDir(app), iconDir(app), need);
        // 3) 랭크별 통계 (없거나 실패해도 데이터는 그대로 씀)
        boolean rk = false;
        if (ver.optBoolean("ranks")) rk = fetchRanks(app, remote);
        else ranksFile(app).delete(); // 이번 데이터에 랭크별 통계가 없음: 예전 날짜 파일은 지움
        log("ranks=" + rk);
        // 4) 고른 기간 파일 (기본 3일이 아니면). 예전 날짜의 기간 파일은 지움
        String pmsg = "";
        if (period != 3) {
            if (fetchPeriodFiles(app, period, remote, gotTime, rk)) cleanPeriods(app, period);
            else { cleanPeriods(app, -1); sp.edit().putInt("period", 3).apply(); Prefs.period = 3; pmsg = " · " + period + "일 통계를 받지 못해 3일로 바꿈"; }
        } else cleanPeriods(app, -1);
        sp.edit().putString("fileDate", remote).putString("fileTime", gotTime).apply();
        Data.reset();
        msg = "데이터를 최신으로 바꿨습니다 (" + ver.optString("patch") + " 패치 · " + remote + (gotTime.isEmpty() ? "" : " " + gotTime) + (got > 0 ? " · 새 아이콘 " + got + "개" : "") + (iconFail > 0 ? " · 아이콘 " + iconFail + "개는 다음에 받음" : "") + ")" + pmsg;
        return msg;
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

    /** 「패치 변경」 지난 패치 파일 받기가 끝났을 때 (메인 스레드): 글(실패면 null), 실패 문구 */
    interface TextDone { void run(String body, String err); }

    /**
     * data 가지의 작은 파일 하나(예 patchnotes/19.1.json)를 받아 줌. 지난 패치 파일은 바뀌지 않아
     * 한 번 받으면 앱 폴더(pn_<이름>)에 두고 다음부터는 받지 않음. 백그라운드에서 받고 done 은 메인 스레드에서
     */
    static void fetchKept(Context c, String name, TextDone done) {
        Context app = c.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        File f = new File(app.getFilesDir(), "pn_" + name.replaceAll("[^A-Za-z0-9._-]", "_"));
        new Thread(() -> {
            String body = null, err = null;
            try {
                if (f.exists() && f.length() > 0) {
                    try (InputStream in = new java.io.FileInputStream(f)) {
                        ByteArrayOutputStream bo = new ByteArrayOutputStream();
                        byte[] buf = new byte[1 << 14]; int n;
                        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                        body = new String(bo.toByteArray(), StandardCharsets.UTF_8);
                    }
                    // 깨진 파일(받다 끊김 등)을 영구히 쓰던 것: 읽을 수 없으면 지우고 아래에서 다시 받음 (12-28 사용자)
                    if (!readable(name, body)) { log("fetchKept broken " + name); f.delete(); body = null; }
                }
                if (body == null) {
                    byte[] b = get(BASE + name);
                    body = new String(b, StandardCharsets.UTF_8);
                    if (!readable(name, body)) throw new Exception("읽을 수 없는 파일");
                    File t = new File(f.getPath() + ".tmp"); // 다 쓴 뒤 이름 바꿈 — 반쪽 파일이 남지 않게 (12-28 사용자)
                    write(t, b);
                    if (!t.renameTo(f)) t.delete();
                }
            } catch (Exception e) {
                log("fetchKept fail " + name + " " + e);
                err = "패치 변경을 받지 못했습니다. 인터넷 연결을 확인해 주세요.";
            }
            final String bd = body, er = err;
            main.post(() -> done.run(bd, er));
        }, "fw-patchnote").start();
    }

    /** .json 파일이면 JSON 으로 읽히는지 (지난 패치 파일 깨짐 확인) (12-28 사용자) */
    private static boolean readable(String name, String body) {
        if (!name.endsWith(".json")) return true;
        try { new org.json.JSONTokener(body).nextValue(); return true; } catch (Exception e) { return false; }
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
