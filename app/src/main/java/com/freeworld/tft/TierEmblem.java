package com.freeworld.tft;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 티어 엠블럼 그림 (lolchess 소환사 화면과 같은 그림, cdn.dak.gg).
 * 아이언~챌린저, 초고속 모드 색 등급(orange·purple·blue·green·gray), 배치 전(provisional).
 * 한 번 받으면 앱 저장소(files/tiericons)에 두고 씀. 받기 전·실패 시에는 티어 색 원 + 짧은 글자.
 */
final class TierEmblem {
    private TierEmblem() {}

    private static final String BASE = "https://cdn.dak.gg/tft/images2/tft/tiers/";
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final android.util.LruCache<String, Bitmap> cache = new android.util.LruCache<>(24);
    private static final Map<String, Long> failed = new HashMap<>();           // 못 받은 것 → 실패 시각 (5분 동안 다시 안 받음)
    private static final long RETRY_MS = 5 * 60_000L;
    private static final Map<String, List<Runnable>> waiting = new HashMap<>(); // 받는 중인 것 → 다 받으면 할 일

    /** 그림 이름: challenger … iron, orange … gray, 그 외(배치 전) provisional */
    static String key(String tier) {
        switch (tier == null ? "" : tier) {
            case "CHALLENGER": case "GRANDMASTER": case "MASTER": case "DIAMOND": case "EMERALD":
            case "PLATINUM": case "GOLD": case "SILVER": case "BRONZE": case "IRON":
            case "ORANGE": case "PURPLE": case "BLUE": case "GREEN": case "GRAY":
                return tier.toLowerCase(Locale.ROOT);
            default: return "provisional";
        }
    }

    /**
     * 엠블럼 칸. 그림이 있으면 그림, 없으면 색 원(fallbackText·color)을 먼저 그리고 다 받으면 그림으로 바꿈.
     * 크기는 부르는 쪽 LayoutParams 로 (sizeDp 는 원 안 글자·모서리 계산용)
     */
    static View view(Context ctx, String tier, String fallbackText, int color, float sizeDp) {
        String k = key(tier);
        FrameLayout f = new FrameLayout(ctx);
        ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Bitmap b;
        synchronized (cache) { b = cache.get(k); }
        if (b != null) {
            iv.setImageBitmap(b);
            f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            return f;
        }
        TextView t = Ui.line(ctx, fallbackText, sizeDp * 0.36f, 0xFF15161A, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Ui.round(color, sizeDp / 2));
        f.addView(t, new FrameLayout.LayoutParams(-1, -1));
        f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        load(ctx.getApplicationContext(), k, () -> {
            Bitmap got;
            synchronized (cache) { got = cache.get(k); }
            if (got == null) return;
            iv.setImageBitmap(got);
            t.setVisibility(View.GONE);
        });
        return f;
    }

    /** 저장소 → 없으면 내려받기. 끝나면 메인 스레드에서 done (실패면 안 부름) */
    private static void load(Context app, String k, Runnable done) {
        synchronized (waiting) {
            Long ft = failed.get(k);
            if (ft != null && System.currentTimeMillis() - ft < RETRY_MS) return;
            failed.remove(k);
            List<Runnable> l = waiting.get(k);
            if (l != null) { l.add(done); return; }
            l = new ArrayList<>();
            l.add(done);
            waiting.put(k, l);
        }
        new Thread(() -> {
            Bitmap got = null;
            try {
                File dir = new File(app.getFilesDir(), "tiericons");
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, k + ".png");
                byte[] bytes = null;
                if (f.exists() && f.length() > 0) {
                    try (InputStream in = new java.io.FileInputStream(f)) { bytes = readAll(in); }
                }
                if (bytes == null) {
                    bytes = getBytes(BASE + k + ".png?set=10");
                    File tmp = new File(dir, k + ".tmp");
                    try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(bytes); }
                    if (!tmp.renameTo(f)) tmp.delete();
                }
                got = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                // 그림이 아닌 응답(오류 쪽 등)을 저장했으면 계속 색 원만 보였음: 지워서 다음에 다시 받게 (12-28 사용자)
                if (got == null) f.delete();
            } catch (Throwable ignored) {}
            final Bitmap fb = got;
            main.post(() -> {
                List<Runnable> l;
                synchronized (waiting) {
                    l = waiting.remove(k);
                    if (fb == null) failed.put(k, System.currentTimeMillis());
                }
                if (fb == null || l == null) return;
                synchronized (cache) { cache.put(k, fb); }
                for (Runnable r : l) r.run();
            });
        }, "fw-tiericon").start();
    }

    private static byte[] getBytes(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setConnectTimeout(10000);
            h.setReadTimeout(20000);
            h.setRequestProperty("Accept", "image/*");
            h.setRequestProperty("Referer", "https://lolchess.gg/");
            int code = h.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            try (InputStream in = h.getInputStream()) { return readAll(in); }
        } finally { h.disconnect(); }
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toByteArray();
    }
}
