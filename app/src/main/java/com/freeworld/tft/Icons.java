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
    private static final Set<String> missing = java.util.Collections.synchronizedSet(new HashSet<>()); // 미리 풀기 스레드와 같이 씀
    private static final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    static void init(Context c) {
        if (am == null) am = c.getApplicationContext().getAssets();
        if (dl == null) dl = Updater.iconDir(c.getApplicationContext());
    }

    /** 내려받은 아이콘이 있으면 그것을, 없으면 앱에 들어 있는 아이콘을 엶 */
    private static InputStream open(char type, String api) throws java.io.IOException {
        String name = api.toLowerCase(Locale.ROOT) + ".webp";
        java.io.File f = dl == null ? null : new java.io.File(dl, type + "/" + name);
        if (f != null && f.exists()) return new java.io.FileInputStream(f);
        return am.open("icons/" + type + "/" + name);
    }

    /** type: 'u' 유닛, 'i' 아이템, 't' 특성, 'a' 증강 */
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
        try (InputStream in = open('a', api)) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            o.inMutable = true;
            b = BitmapFactory.decodeStream(in, null, o);
        } catch (Exception e) { b = null; }
        if (b == null) { missing.add(key); return null; }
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
        }
        cache.put(key, b);
        return b;
    }

    private static int[] rgb(int c) { return new int[]{(c >> 16) & 255, (c >> 8) & 255, c & 255}; }

    static void trim() { cache.evictAll(); }

    private static boolean warmed;

    /**
     * 조합 목록 첫 화면에 보일 유닛·아이템 아이콘을 미리 풀어 둠 (버블을 처음 눌렀을 때 버벅임 방지).
     * 앱이 켜져 있는 동안 한 번만. 게임과 CPU 를 다투지 않게 가장 낮은 우선순위로 돎 (부르는 스레드의 우선순위를 낮춤 — 전용 스레드에서만 부를 것)
     */
    static void warm(Data d) {
        synchronized (Icons.class) { if (d == null || warmed) return; warmed = true; }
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
        } catch (Exception ignored) {}
    }
}
