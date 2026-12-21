package com.freeworld.tft;

import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Display;

import java.nio.ByteBuffer;

/**
 * 화면 한 장 찍기 (MediaProjection). 시험 기능: 증강 고르기 화면 인식용.
 *  - 처음 한 번만 허락 창(CaptureActivity)을 띄움. 허락을 받으면 앱이 꺼질 때까지 같은 MediaProjection 을 다시 씀
 *    (안드로이드 14+ 는 허락 한 번에 MediaProjection·가상 화면을 하나씩만 만들 수 있어, 만든 것을 계속 들고 있음)
 *  - 평소에는 가상 화면에 그릴 곳(Surface)을 떼어 두어 화면을 복사하지 않음 → 찍을 때만 잠깐 붙임.
 *    받는 곳(ImageReader)도 찍을 때만 만들고 다 읽으면 닫음 (평소 버퍼 메모리 0)
 *  - 찍는 동안 버블·패널을 잠깐 숨겨 게임 화면만 찍히게 함
 *  - 사용자가 상태 표시줄에서 공유를 멈추거나 서비스가 끝나면 모두 풀고, 다음에 다시 물음
 */
final class ScreenCapture {
    /** 결과: px = ARGB 픽셀 (실패면 null 과 err). 백그라운드 스레드에서 불림 */
    interface Done { void got(int[] px, int w, int h, String err); }

    /** 화면을 복사할 크기 (긴 변). 인식은 세로 540 으로 줄여 쓰므로 이 정도면 충분 */
    private static final int MAX_LONG = 1280;

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static MediaProjection mp;
    private static VirtualDisplay vd;
    private static ImageReader ir;
    private static HandlerThread th;
    private static Handler bg;
    private static final Object lock = new Object();
    private static Image latest;
    private static int curW, curH;
    private static Done pending;
    private static boolean busy;

    static boolean ready() { return mp != null; }

    /** 화면 한 장. 허락이 없으면 허락 창부터 (main 스레드에서 부름) */
    static void capture(OverlayService svc, Done cb) {
        if (busy) { cb.got(null, 0, 0, "이미 찍는 중입니다"); return; }
        if (mp != null) { busy = true; grab(svc, cb, 0); return; }
        pending = cb;
        busy = true;
        try {
            svc.startActivity(new Intent(svc, CaptureActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS));
        } catch (Exception e) {
            finish(cb, null, 0, 0, "허락 창을 띄우지 못했습니다");
        }
    }

    /** CaptureActivity: 허락함. 안드로이드 14+ 는 getMediaProjection 전에 「화면 녹화」 종류의 포그라운드 서비스여야 함 */
    static void granted(Context c, int code, Intent data) {
        Done cb = pending; pending = null;
        OverlayService svc = OverlayService.running;
        if (cb == null) { busy = false; return; }
        if (svc == null) { finish(cb, null, 0, 0, "MyTFT 가 꺼져 있습니다"); return; }
        try {
            svc.setProjecting(true);
            MediaProjectionManager mpm = (MediaProjectionManager) c.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            mp = mpm.getMediaProjection(code, data);
            if (mp == null) throw new IllegalStateException("null");
            th = new HandlerThread("fw-capture");
            th.start();
            bg = new Handler(th.getLooper());
            // 14+: 가상 화면을 만들기 전에 콜백을 등록해야 함
            mp.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { main.post(ScreenCapture::release); }
            }, main);
            Point sz = targetSize(svc);
            curW = sz.x; curH = sz.y;
            ir = newReader(curW, curH);
            // 그릴 곳 없이 만들어 둠 (찍을 때만 붙임)
            vd = mp.createVirtualDisplay("MyTFT-capture", curW, curH, svc.getResources().getDisplayMetrics().densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, bg);
        } catch (Exception e) {
            release();
            finish(cb, null, 0, 0, "화면 캡처를 시작하지 못했습니다 (" + e.getClass().getSimpleName() + ")");
            return;
        }
        grab(svc, cb, 700); // 허락 창이 사라질 시간
    }

    /** CaptureActivity: 거절함 */
    static void denied(String why) {
        Done cb = pending; pending = null;
        if (cb != null) finish(cb, null, 0, 0, why);
        else busy = false;
    }

    /** 허락 창이 결과 없이 닫힘 */
    static void cancelPending() { if (pending != null) denied("화면 캡처 허락이 취소되었습니다"); }

    private static ImageReader newReader(int w, int h) {
        ImageReader r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3);
        r.setOnImageAvailableListener(rd -> {
            Image im = null;
            try { im = rd.acquireLatestImage(); } catch (Exception ignored) {}
            if (im == null) return;
            synchronized (lock) { if (latest != null) latest.close(); latest = im; }
        }, bg);
        return r;
    }

    /** 실제 화면 비율 그대로, 긴 변 MAX_LONG 이하 */
    private static Point targetSize(Context c) {
        Point p = new Point();
        Display d = ((DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE)).getDisplay(Display.DEFAULT_DISPLAY);
        d.getRealSize(p);
        float f = Math.min(1f, (float) MAX_LONG / Math.max(p.x, p.y));
        return new Point(Math.max(2, Math.round(p.x * f) & ~1), Math.max(2, Math.round(p.y * f) & ~1));
    }

    private static void grab(OverlayService svc, Done cb, long extraDelay) {
        if (mp == null || vd == null) { finish(cb, null, 0, 0, "화면 캡처가 멈췄습니다. 다시 눌러 주세요"); return; }
        svc.hideOverlays(true);
        try {
            // 화면이 돌았으면 크기를 맞춤 (가상 화면은 다시 만들 수 없어 크기만 바꿈)
            Point sz = targetSize(svc);
            if (sz.x != curW || sz.y != curH) {
                ImageReader old = ir; ir = null;
                curW = sz.x; curH = sz.y;
                vd.resize(curW, curH, svc.getResources().getDisplayMetrics().densityDpi);
                if (old != null) old.close();
            }
            // 받는 곳(ImageReader)은 찍을 때마다 새로 만들고, 다 읽으면 닫음 (take) — 평소에 화면 크기 버퍼 최대 3장(약 9MB)을 들고 있지 않게
            if (ir == null) ir = newReader(curW, curH);
            synchronized (lock) { if (latest != null) { latest.close(); latest = null; } }
            vd.setSurface(ir.getSurface());
        } catch (Exception e) {
            svc.hideOverlays(false);
            finish(cb, null, 0, 0, "화면을 찍지 못했습니다");
            return;
        }
        main.postDelayed(() -> take(svc, cb, 0), 400 + extraDelay);
    }

    private static void take(OverlayService svc, Done cb, int tries) {
        Image im;
        synchronized (lock) { im = latest; latest = null; }
        if (im == null && tries < 4 && vd != null) { main.postDelayed(() -> take(svc, cb, tries + 1), 200); return; }
        try { if (vd != null) vd.setSurface(null); } catch (Exception ignored) {}
        svc.hideOverlays(false);
        // 이번 받는 곳은 떼어 내 다 읽은 뒤 닫음 (Image 를 읽기 전에 닫으면 픽셀이 사라지므로 읽은 뒤에)
        ImageReader used = ir; ir = null;
        if (im == null) { closeReader(used); finish(cb, null, 0, 0, "화면이 찍히지 않았습니다. 다시 눌러 주세요"); return; }
        Image img = im;
        Handler h0 = bg;
        Runnable read = () -> {
            int[] px; int w = 0, h = 0;
            try {
                w = img.getWidth(); h = img.getHeight();
                Image.Plane pl = img.getPlanes()[0];
                ByteBuffer buf = pl.getBuffer();
                int ps = pl.getPixelStride(), rs = pl.getRowStride();
                px = new int[w * h];
                byte[] row = new byte[rs];
                for (int y = 0; y < h; y++) {
                    buf.position(y * rs);
                    buf.get(row, 0, Math.min(rs, buf.remaining()));
                    for (int x = 0; x < w; x++) {
                        int o = x * ps;
                        px[y * w + x] = 0xFF000000 | ((row[o] & 255) << 16) | ((row[o + 1] & 255) << 8) | (row[o + 2] & 255);
                    }
                }
            } catch (Exception e) { px = null; }
            finally { img.close(); closeReader(used); }
            int fw = w, fh = h; int[] fp = px;
            finish(cb, fp, fw, fh, fp == null ? "찍은 화면을 읽지 못했습니다" : null);
        };
        // 그 사이 공유가 멈춰 스레드가 끝났으면 여기서 실패로 알림
        if (h0 == null || !h0.post(read)) { img.close(); closeReader(used); finish(cb, null, 0, 0, "화면 캡처가 멈췄습니다. 다시 눌러 주세요"); }
    }

    private static void closeReader(ImageReader r) {
        if (r == null) return;
        synchronized (lock) { if (latest != null) { latest.close(); latest = null; } } // 이 받는 곳에서 늦게 온 장면
        try { r.close(); } catch (Exception ignored) {}
    }

    private static void finish(Done cb, int[] px, int w, int h, String err) {
        busy = false;
        cb.got(px, w, h, err);
    }

    /** 모두 풀기 (공유 멈춤·서비스 끝). 다음에 찍을 때 다시 물음 */
    static void release() {
        synchronized (lock) { if (latest != null) { latest.close(); latest = null; } }
        try { if (vd != null) vd.release(); } catch (Exception ignored) {}
        vd = null;
        try { if (ir != null) ir.close(); } catch (Exception ignored) {}
        ir = null;
        MediaProjection m = mp; mp = null;
        try { if (m != null) m.stop(); } catch (Exception ignored) {}
        if (th != null) th.quitSafely();
        th = null;
        busy = false;
        OverlayService svc = OverlayService.running;
        if (svc != null) svc.setProjecting(false);
    }
}
