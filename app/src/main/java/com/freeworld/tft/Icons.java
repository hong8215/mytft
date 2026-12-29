package com.freeworld.tft;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** assets/icons 의 작은 webp 아이콘을 필요할 때만 읽어 메모리에 잠시 보관합니다. */
final class Icons {
    private static AssetManager am;
    private static java.io.File dl; // 내려받은 아이콘 폴더
    private static java.io.File tint; // 등급 색으로 칠해 둔 증강 아이콘 (캐시 폴더 — 한 번 칠하면 다음부터 읽기만)
    private static final Set<String> missing = java.util.Collections.synchronizedSet(new HashSet<>()); // 미리 풀기 스레드와 같이 씀
    // 16MB: 아이콘 전체를 펼치면 약 13.9MB 라 12MB 면 화면을 오갈 때 다시 읽었음 (12-28 사용자)
    private static final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    static void init(Context c) {
        if (am == null) am = c.getApplicationContext().getAssets();
        if (dl == null) dl = Updater.iconDir(c.getApplicationContext());
        if (tint == null) tint = new java.io.File(c.getApplicationContext().getCacheDir(), "augtint");
    }

    /** 내려받은 아이콘이 있으면 그것을, 없으면 앱에 들어 있는 아이콘을 엶 */
    private static InputStream open(char type, String api) throws java.io.IOException {
        String name = api.toLowerCase(Locale.ROOT) + (type == 'r' ? ".png" : ".webp"); // 'r' 보상표 대표 아이콘(골드·모루·복제기 등)은 투명 배경 png
        java.io.File f = dl == null ? null : new java.io.File(dl, type + "/" + name);
        if (f != null && f.exists()) return new java.io.FileInputStream(f);
        return am.open("icons/" + type + "/" + name);
    }

    /** type: 'u' 유닛, 'i' 아이템, 't' 특성, 'a' 증강, 'r' 보상표 대표 아이콘 */
    static Bitmap get(char type, String api) {
        if (api == null || am == null) return null;
        String key = type + api;
        Bitmap b = cache.get(key);
        if (b != null || missing.contains(key)) return b;
        try (InputStream in = open(type, api)) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            b = BitmapFactory.decodeStream(in, null, o);
        } catch (Exception e) { b = null; }
        if (b == null) missing.add(key); else cache.put(key, b);
        return b;
    }

    /**
     * 캐시에 넣지 않고 한 번만 읽음 (화면 인식처럼 아이콘 수백 개를 한 번 훑는 곳용).
     * 증강 아이콘 361개(72×72)를 캐시에 넣으면 약 7.5MB 로 8MB 캐시가 거의 다 차서, 목록의 유닛·아이템 아이콘이 밀려나 다시 읽게 됨
     */
    static Bitmap peek(char type, String api) {
        if (api == null || am == null) return null;
        String key = type + api;
        Bitmap b = cache.get(key);
        if (b != null || missing.contains(key)) return b;
        try (InputStream in = open(type, api)) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeStream(in, null, o);
        } catch (Exception e) { return null; }
    }

    /**
     * 증강 아이콘은 원본이 모두 보라색 그림이라 등급 색으로 다시 칠함.
     * 밝기에 따라 어두운 색 → 밝은 색으로 바꿔서 실버/골드/프리즘이 한눈에 구분되게 함.
     */
    static Bitmap aug(String api, String rarity) {
        if (api == null || am == null) return null;
        String key = "A" + (rarity == null ? "" : rarity) + api;
        Bitmap b = cache.get(key);
        if (b != null || missing.contains(key)) return b;
        b = tinted(api, rarity, true);
        if (b == null) { missing.add(key); return null; }
        cache.put(key, b);
        return b;
    }

    /** 칠해 둔 파일 (등급별) */
    private static java.io.File tintFile(String api, String rarity) {
        return tint == null ? null : new java.io.File(tint, (rarity == null ? "" : rarity) + "_" + api.toLowerCase(Locale.ROOT) + ".png");
    }

    /**
     * 칠한 증강 아이콘: 칠해 둔 파일이 있으면 읽기만, 없으면 원본을 칠하고 파일로 남김.
     * decode=false 면 파일만 만들고 그림은 돌려주지 않음 (미리 칠하기용, 메모리 캐시에 안 넣음)
     */
    private static Bitmap tinted(String api, String rarity, boolean decode) {
        java.io.File tf = tintFile(api, rarity);
        if (tf != null && tf.exists() && tf.length() > 0) {
            if (!decode) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap got = BitmapFactory.decodeFile(tf.getAbsolutePath(), o);
            if (got != null) return got;
            tf.delete(); // 깨진 파일: 아래에서 다시 칠함
        }
        Bitmap b;
        try (InputStream in = open('a', api)) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            o.inMutable = true;
            b = BitmapFactory.decodeStream(in, null, o);
        } catch (Exception e) { b = null; }
        if (b == null) return null;
        int[] dark, light;
        switch (rarity == null ? "" : rarity) {
            case "silver": dark = rgb(0x1B3354); light = rgb(0xE4F0FF); break;
            case "gold": dark = rgb(0x3D2E05); light = rgb(0xFFD27A); break;
            case "prismatic": dark = rgb(0x4A2BB0); light = rgb(0xFFE6FF); break;
            default: dark = null; light = null;
        }
        if (dark != null) {
            int w = b.getWidth(), h = b.getHeight();
            int[] px = new int[w * h];
            b.getPixels(px, 0, w, 0, 0, w, h);
            for (int i = 0; i < px.length; i++) {
                int c = px[i], a = c >>> 24;
                if (a == 0) continue;
                float l = (0.3f * ((c >> 16) & 255) + 0.59f * ((c >> 8) & 255) + 0.11f * (c & 255)) / 255f;
                l = Math.min(1f, l * 1.6f); // 원본이 어두운 편이라 밝기를 키움
                int r = (int) (dark[0] + (light[0] - dark[0]) * l), g = (int) (dark[1] + (light[1] - dark[1]) * l), bl = (int) (dark[2] + (light[2] - dark[2]) * l);
                px[i] = (a << 24) | (r << 16) | (g << 8) | bl;
            }
            b.setPixels(px, 0, w, 0, 0, w, h);
            if (tf != null) {
                try {
                    if (!tint.exists()) tint.mkdirs();
                    java.io.File tmp = new java.io.File(tint, tf.getName() + ".tmp");
                    try (java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp)) { b.compress(Bitmap.CompressFormat.PNG, 100, fo); }
                    if (!tmp.renameTo(tf)) tmp.delete();
                } catch (Exception ignored) {}
            }
        }
        if (!decode) { b.recycle(); return null; }
        return b;
    }

    private static int[] rgb(int c) { return new int[]{(c >> 16) & 255, (c >> 8) & 255, c & 255}; }

    /** 메모리 캐시와 「없는 아이콘」 목록을 비움 (데이터를 내리거나 바꿀 때 — 새로 받은 아이콘을 다시 찾게) */
    // (12-29 사용자: 켤 때 느림) 비울 때 「미리 풀어 둠」 표시도 되돌림 — 예전엔 비운 뒤 다시 읽어도 warm 이 건너뛰어 화면 스레드가 초상화를 하나씩 풀었음
    static void trim() { cache.evictAll(); missing.clear(); unwarm(); }

    /** 다음 warm 이 다시 풀게 함 (데이터를 다시 읽을 때 — 새로 받은 아이콘도 다시 찾게 「없는 아이콘」 목록도 비움) (12-29 사용자: 켤 때 느림) */
    static void unwarm() { synchronized (Icons.class) { warmed = false; } missing.clear(); }

    private static boolean warmed;

    /**
     * 조합 목록 첫 화면에 보일 유닛·아이템 아이콘을 미리 풀어 둠 (버블을 처음 눌렀을 때 버벅임 방지).
     * 앱이 켜져 있는 동안 한 번만. 게임과 CPU 를 다투지 않게 가장 낮은 우선순위로 돎 (부르는 스레드의 우선순위를 낮춤 — 전용 스레드에서만 부를 것)
     */
    static void warm(Data d) {
        synchronized (Icons.class) { if (d == null || d.loadError != null || warmed) return; warmed = true; }
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_LOWEST);
        try {
            int n = Math.min(20, d.comps.size()); // 첫 화면에 보이는 조합 수보다 조금 넉넉히
            for (int c = 0; c < n; c++) {
                Data.Comp cp = d.comps.get(c);
                if (cp.units == null) continue;
                for (String u : cp.units) {
                    get('u', u);
                    Data.Build[] bs = cp.builds.get(u);
                    if (bs != null && bs.length > 0 && bs[0].items != null) for (String it : bs[0].items) get('i', it);
                }
            }
            // 유닛 탭은 초상화 60~100칸을 한 번에 그려, 처음 열 때 화면 스레드에서 하나씩 풀면 끊김 (72×72 한 장 약 20KB, 100장 약 2MB — 캐시 12MB 안)
            for (String u : new java.util.ArrayList<>(d.unitInfo.keySet())) get('u', u);
            // 증강 아이콘은 등급 색으로 칠하는 데 시간이 걸려 (화면에서 처음 볼 때 끊김) 여기서 미리 칠해 파일로 남김. 메모리 캐시엔 안 넣음
            for (Data.Aug a : d.augs.values()) {
                if (a == null || a.api == null) continue;
                java.io.File tf = tintFile(a.api, a.rarity);
                if (tf != null && !tf.exists()) tinted(a.api, a.rarity, false);
            }
        } catch (Throwable ignored) {}
    }
}
