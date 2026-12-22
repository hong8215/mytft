package com.freeworld.tft;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 앱 안에서 새 판 받기·설치 (12-21)
 * - 받는 주소는 우리 GitHub 저장소의 최신 배포 파일 하나로 고정 (서버가 알려 준 다른 주소는 쓰지 않음)
 * - 받은 파일의 패키지 이름·판 번호(지금보다 큼)·서명(지금 앱과 같음)을 확인한 뒤에만 설치. 아니면 지움
 * - 설치는 PackageInstaller 세션: 안드로이드 12+ 는 확인 없이 조용한 설치를 먼저 시도, 확인이 필요하면 「업데이트」 창
 * - 자동 설치: Wi-Fi(데이터 요금 없음)일 때 미리 받아 두고, 화면이 꺼지고 30초 지난 뒤 + 패널이 닫힌 지 2분 넘었을 때만 설치 (게임 중 설치 방지)
 * - 무엇이든 실패하면 예전처럼 브라우저로 받기 주소를 엶 (직접 누른 경우만)
 */
final class UpdateInstaller {
    static final String APK_URL = "https://github.com/hong8215/mytft/releases/latest/download/MyTFT.apk";
    static final String ACTION_RESULT = "com.freeworld.tft.INSTALL_RESULT";
    static final long IDLE_MS = 2 * 60_000L;           // 패널을 닫고 이만큼 지나야 자동 설치
    static final long SCREEN_OFF_MS = 30_000L;         // 화면이 꺼지고 이만큼 지나야 자동 설치 (게임 중 설치 방지)
    private static final long MAX_BYTES = 150L << 20;  // 받는 파일 크기 상한

    private static final AtomicBoolean busy = new AtomicBoolean(false);
    private static final Handler main = new Handler(Looper.getMainLooper());

    private UpdateInstaller() {}

    static SharedPreferences sp(Context c) { return Updater.sp(c); }

    static void log(String m) { android.util.Log.i("FWInstall", m); }

    static File apkFile(Context c) { return new File(new File(c.getCacheDir(), "update"), "MyTFT.apk"); }

    static boolean autoOn(Context c) { return sp(c).getBoolean("autoInstall", true); }

    /** 서버가 알려 준 주소가 우리 저장소 것인지 (아니면 띠·단추를 보여도 그 주소는 쓰지 않음) */
    static boolean ourUrl(String url) {
        return url != null && url.startsWith("https://github.com/hong8215/mytft/");
    }

    /** 이미 받아 두고 확인까지 끝난 판 번호 (없으면 0) */
    static long readyCode(Context c) {
        long code = sp(c).getLong("dlCode", 0);
        if (code <= Updater.myVersionCode(c) || !apkFile(c).isFile()) return 0;
        return code;
    }

    // ---------------- 직접 누름 (띠·설정 「새 판 받기」) ----------------

    /** 앱이 직접 받아 설치. 실패하면 브라우저로 물러섬 */
    static void installNow(Context ctx, String url) {
        Context app = ctx.getApplicationContext();
        try {
            if (!ourUrl(url)) log("서버 주소가 우리 저장소가 아님 — 고정 주소만 씀: " + url);
            if (!app.getPackageManager().canRequestPackageInstalls()) {
                askInstallPermission(app);
                return;
            }
            if (!busy.compareAndSet(false, true)) { toast(app, "새 판을 받는 중입니다"); return; }
            if (readyCode(app) > 0 && readyCode(app) >= sp(app).getLong("appCode", 0)) {
                busy.set(false);
                commit(app, false);
                return;
            }
            toast(app, "새 판 받는 중…");
            new Thread(() -> {
                boolean ok = false;
                try { ok = download(app); } catch (Throwable e) { log("download fail " + e); }
                finally { busy.set(false); }
                if (ok) main.post(() -> commit(app, false));
                else main.post(() -> { toast(app, "앱에서 받지 못해 브라우저로 엽니다"); openBrowser(app); });
            }, "fw-apk-dl").start();
        } catch (Throwable e) {
            busy.set(false);
            log("installNow fail " + e);
            openBrowser(app);
        }
    }

    static void askInstallPermission(Context app) {
        try {
            app.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.getPackageName()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            toast(app, "설치 허용을 켜고 돌아오세요");
        } catch (Throwable e) {
            log("unknown sources settings fail " + e);
            openBrowser(app);
        }
    }

    static void openBrowser(Context app) {
        try {
            app.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(APK_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable e) { toast(app, "브라우저를 열 수 없습니다"); }
    }

    // ---------------- 자동 (새 판을 알게 됐을 때·패널을 닫고 2분 뒤) ----------------

    /**
     * 새 판이 있으면: Wi-Fi(요금 없음)일 때 미리 받아 두고, 받아 둔 게 있으면 쉬는 중일 때 조용히 설치.
     * 어느 스레드에서 불러도 됨. 앱이 죽지 않게 모든 예외를 잡음
     */
    static void autoTick(Context ctx) {
        try {
            Context app = ctx.getApplicationContext();
            if (!autoOn(app)) return;
            long want = sp(app).getLong("appCode", 0);
            if (want <= Updater.myVersionCode(app)) return;
            if (readyCode(app) >= want) { main.post(() -> tryAutoInstall(app)); return; }
            if (!unmetered(app) || !busy.compareAndSet(false, true)) return;
            new Thread(() -> {
                boolean ok = false;
                try { ok = download(app); } catch (Throwable e) { log("auto download fail " + e); }
                finally { busy.set(false); }
                if (ok) main.post(() -> tryAutoInstall(app));
            }, "fw-apk-dl").start();
        } catch (Throwable e) { log("autoTick fail " + e); }
    }

    /** 화면 스레드에서. 게임 중(패널을 최근 2분 안에 썼으면)이면 설치하지 않고 나중에 다시 */
    private static void tryAutoInstall(Context app) {
        try {
            if (!autoOn(app) || readyCode(app) == 0) return;
            if (Build.VERSION.SDK_INT < 31) return;                           // 12 미만은 늘 확인 창이 떠서 자동 설치 안 함 (띠에서 눌러 설치)
            if (sp(app).getLong("autoNeedsTap", 0) == readyCode(app)) return; // 이 판은 확인이 필요하다고 이미 나옴 → 띠에서 직접
            if (!app.getPackageManager().canRequestPackageInstalls()) return;
            if (Prefs.saver && !charging(app)) return; // 절전 모드: 충전 중일 때만 자동 설치 (화면이 꺼질 때마다 다시 확인됨)
            OverlayService s = OverlayService.running;
            if (s == null) return; // 버블을 끈 뒤에는 자동 설치하지 않음 (다음에 켤 때)
            long off = s.screenOffMs();
            if (off < 0) return; // 화면이 켜져 있으면 설치 안 함 — 화면이 꺼지면(SCREEN_OFF) 다시 예약됨
            long wait = Math.max(SCREEN_OFF_MS - off, IDLE_MS - s.panelIdleMs());
            if (wait > 0) { s.scheduleAutoInstall(wait + 1000); return; }
            commit(app, true);
        } catch (Throwable e) { log("tryAutoInstall fail " + e); }
    }

    private static boolean charging(Context c) {
        try { return ((android.os.BatteryManager) c.getSystemService(Context.BATTERY_SERVICE)).isCharging(); } catch (Exception e) { return true; }
    }

    private static boolean unmetered(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable e) { return false; }
    }

    // ---------------- 받기 + 확인 ----------------

    /** 고정 주소에서 받아 확인까지. 통과하면 true (파일은 apkFile 에 남음), 아니면 파일을 지우고 false */
    private static boolean download(Context app) throws Exception {
        File dst = apkFile(app);
        File dir = dst.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("폴더를 만들지 못함");
        File part = new File(dir, "MyTFT.apk.part");
        part.delete();
        HttpURLConnection h = (HttpURLConnection) new URL(APK_URL).openConnection();
        h.setInstanceFollowRedirects(true); // github.com → objects.githubusercontent.com (https → https)
        h.setConnectTimeout(10000);
        h.setReadTimeout(20000);
        h.setRequestProperty("User-Agent", "MyTFT-app");
        h.setUseCaches(false);
        try {
            if (h.getResponseCode() != 200) throw new Exception("HTTP " + h.getResponseCode());
            if (!"https".equals(h.getURL().getProtocol())) throw new Exception("https 아님");
            long total = 0;
            try (InputStream in = h.getInputStream(); OutputStream o = new FileOutputStream(part)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_BYTES) throw new Exception("파일이 너무 큼");
                    o.write(buf, 0, n);
                }
            }
            log("downloaded " + total + " bytes");
        } catch (Exception e) {
            part.delete();
            throw e;
        } finally { h.disconnect(); }

        long code = verify(app, part);
        if (code <= 0) { part.delete(); dst.delete(); sp(app).edit().remove("dlCode").apply(); return false; }
        dst.delete();
        if (!part.renameTo(dst)) { part.delete(); throw new Exception("이름 바꾸기 실패"); }
        sp(app).edit().putLong("dlCode", code).apply();
        log("verified code=" + code);
        return true;
    }

    /** 패키지 이름·판 번호·서명 확인. 통과하면 판 번호, 아니면 0 */
    @SuppressWarnings("deprecation")
    private static long verify(Context app, File f) {
        try {
            PackageManager pm = app.getPackageManager();
            int flag = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
            PackageInfo arc = pm.getPackageArchiveInfo(f.getAbsolutePath(), flag);
            if (arc == null) { log("verify: 읽을 수 없는 파일"); return 0; }
            if (!app.getPackageName().equals(arc.packageName)) { log("verify: 패키지 다름 " + arc.packageName); return 0; }
            long code = Build.VERSION.SDK_INT >= 28 ? arc.getLongVersionCode() : arc.versionCode;
            if (code <= Updater.myVersionCode(app)) { log("verify: 판 번호가 지금보다 크지 않음 " + code); return 0; }
            Set<String> mine = certs(pm.getPackageInfo(app.getPackageName(), flag));
            Set<String> theirs = certs(arc);
            if (mine.isEmpty()) { log("verify: 지금 앱 서명을 못 읽음"); return 0; }
            if (theirs.isEmpty()) {
                // 일부 기기는 받은 파일의 v2/v3 서명을 여기서 못 읽음. 같은 패키지 업데이트는 시스템이 서명이 같아야만 설치하므로 계속
                log("verify: 받은 파일 서명을 못 읽음 — 설치 단계의 시스템 서명 검사에 맡김");
                return code;
            }
            if (!mine.containsAll(theirs)) { log("verify: 서명 다름"); return 0; }
            return code;
        } catch (Throwable e) { log("verify fail " + e); return 0; }
    }

    @SuppressWarnings("deprecation")
    private static Set<String> certs(PackageInfo pi) {
        Set<String> out = new HashSet<>();
        if (pi == null) return out;
        Signature[] sigs = null;
        if (Build.VERSION.SDK_INT >= 28 && pi.signingInfo != null) {
            sigs = pi.signingInfo.hasMultipleSigners() ? pi.signingInfo.getApkContentsSigners() : pi.signingInfo.getSigningCertificateHistory();
        }
        if (sigs == null) sigs = pi.signatures;
        if (sigs != null) for (Signature s : sigs) if (s != null) out.add(s.toCharsString());
        return out;
    }

    // ---------------- 설치 (PackageInstaller 세션) ----------------

    private static final java.util.concurrent.atomic.AtomicBoolean committing = new java.util.concurrent.atomic.AtomicBoolean(false);

    /**
     * 어느 스레드에서 불러도 됨. auto=true 면 확인 창이 필요할 때 띄우지 않고 띠에서 직접 누르게 둠.
     * 서명 확인·세션에 파일 복사(수십 MB)는 백그라운드 스레드에서, 세션 commit 만 화면 스레드에서 (화면이 멈추지 않게)
     */
    private static void commit(Context app, boolean auto) {
        if (!committing.compareAndSet(false, true)) { log("commit: 이미 진행 중"); return; }
        new Thread(() -> {
            PackageInstaller.Session session = null;
            int id = -1;
            try {
                File f = apkFile(app);
                if (readyCode(app) == 0) throw new Exception("받아 둔 파일 없음");
                if (verify(app, f) <= 0) { f.delete(); throw new Exception("다시 확인에서 탈락"); }
                PackageInstaller pi = app.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                p.setAppPackageName(app.getPackageName());
                p.setSize(f.length());
                if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                id = pi.createSession(p);
                session = pi.openSession(id);
                try (InputStream in = new FileInputStream(f); OutputStream o = session.openWrite("base.apk", 0, f.length())) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                    session.fsync(o);
                }
                final PackageInstaller.Session ss = session; final int sid = id;
                main.post(() -> commitOnMain(app, ss, sid, auto));
            } catch (Throwable e) {
                committing.set(false);
                log("commit fail " + e);
                try { if (session != null) session.abandon(); } catch (Throwable ignored) {}
                if (!auto) main.post(() -> { toast(app, "앱에서 설치하지 못해 브라우저로 엽니다"); openBrowser(app); });
            }
        }, "fw-apk-commit").start();
    }

    /** 화면 스레드: 파일을 다 넣은 세션을 실제로 설치에 넘김 */
    private static void commitOnMain(Context app, PackageInstaller.Session session, int id, boolean auto) {
        try {
            // 설치하면 이 프로세스가 끝나므로, 버블이 켜져 있었는지 미리 적어 둠 (업데이트 뒤 다시 켜기)
            sp(app).edit().putBoolean("reopenBubble", OverlayService.running != null).commit();
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            Intent cb = new Intent(app, UpdateReceiver.class).setAction(ACTION_RESULT).putExtra("auto", auto);
            PendingIntent pend = PendingIntent.getBroadcast(app, 7001, cb, flags);
            session.commit(pend.getIntentSender());
            session.close();
            log("commit session=" + id + " auto=" + auto);
            if (!auto) toast(app, "설치하는 중…");
        } catch (Throwable e) {
            log("commit fail " + e);
            try { session.abandon(); } catch (Throwable ignored) {}
            if (!auto) { toast(app, "앱에서 설치하지 못해 브라우저로 엽니다"); openBrowser(app); }
        } finally { committing.set(false); }
    }

    /** 설치 결과 (UpdateReceiver 가 부름) */
    @SuppressWarnings("deprecation")
    static void onResult(Context ctx, Intent i) {
        Context app = ctx.getApplicationContext();
        try {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            boolean auto = i.getBooleanExtra("auto", false);
            String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            log("result status=" + status + " auto=" + auto + " msg=" + msg);
            switch (status) {
                case PackageInstaller.STATUS_PENDING_USER_ACTION: {
                    if (auto) {
                        // 게임 중 갑자기 창이 뜨지 않게: 자동일 때는 띄우지 않고 이 판은 띠에서 직접 누르게
                        int sid = i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
                        try { if (sid >= 0) app.getPackageManager().getPackageInstaller().abandonSession(sid); } catch (Throwable ignored) {}
                        sp(app).edit().putLong("autoNeedsTap", readyCode(app)).apply();
                        return;
                    }
                    Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirm == null) throw new Exception("확인 창 없음");
                    app.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    toast(app, "「업데이트」를 눌러 주세요");
                    return;
                }
                case PackageInstaller.STATUS_SUCCESS:
                    toast(app, "MyTFT 를 업데이트했습니다");
                    return;
                case PackageInstaller.STATUS_FAILURE_ABORTED:
                    if (!auto) toast(app, "업데이트를 취소했습니다");
                    return;
                default:
                    if (status == PackageInstaller.STATUS_FAILURE_CONFLICT || status == PackageInstaller.STATUS_FAILURE_INVALID
                            || status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE) {
                        apkFile(app).delete(); // 이 파일로는 다시 해도 안 됨
                        sp(app).edit().remove("dlCode").apply();
                    }
                    if (auto) return;
                    toast(app, "설치 실패 — 브라우저로 엽니다");
                    openBrowser(app);
            }
        } catch (Throwable e) {
            log("onResult fail " + e);
            if (!i.getBooleanExtra("auto", false)) openBrowser(app);
        }
    }

    /** 업데이트로 바뀐 뒤 (MY_PACKAGE_REPLACED): 받아 둔 파일 지우고, 켜져 있던 버블을 다시 켬 */
    static void onReplaced(Context ctx) {
        Context app = ctx.getApplicationContext();
        try {
            apkFile(app).delete();
            SharedPreferences sp = sp(app);
            boolean reopen = sp.getBoolean("reopenBubble", false) || sp.getBoolean("bubbleOn", false);
            sp.edit().remove("dlCode").remove("autoNeedsTap").putBoolean("reopenBubble", false).apply();
            log("replaced reopen=" + reopen);
            if (!reopen || !Settings.canDrawOverlays(app) || OverlayService.running != null) return;
            // 서비스는 포그라운드 서비스(startForeground). MY_PACKAGE_REPLACED 는 백그라운드 시작 제한의 예외
            app.startForegroundService(new Intent(app, OverlayService.class));
        } catch (Throwable e) { log("onReplaced fail " + e); }
    }

    private static void toast(Context app, String s) {
        main.post(() -> { try { Toast.makeText(app, s, Toast.LENGTH_SHORT).show(); } catch (Throwable ignored) {} });
    }
}
