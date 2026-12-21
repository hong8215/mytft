package com.freeworld.tft;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 화면 한 장 찍기 (접근성 서비스의 takeScreenshot, 안드로이드 11+). 시험 기능: 증강 고르기 화면 인식용.
 *  - 사용자가 설정 → 접근성에서 MyTFT 를 켜 두면, '인식'을 누를 때만 한 장 찍음 (허락 창·화면 공유 표시 없음)
 *  - 접근성 이벤트는 하나도 받지 않음 (res/xml/a11y_capture.xml) → 평소에는 아무 일도 하지 않음
 *  - 찍는 동안 버블·패널을 잠깐 숨겨 게임 화면만 찍히게 함
 */
public class CaptureA11yService extends AccessibilityService {
    /** 결과: px = ARGB 픽셀 (실패면 null 과 err). 백그라운드 스레드에서 불림 */
    interface Done { void got(int[] px, int w, int h, String err); }

    /** 화면을 복사할 크기 (긴 변). 인식은 세로 540 으로 줄여 쓰므로 이 정도면 충분 (예전 방식과 같은 크기) */
    private static final int MAX_LONG = 1280;
    /** 버블·패널을 숨긴 뒤 화면에 반영될 때까지 기다리는 시간 */
    private static final long HIDE_WAIT_MS = 150;

    private static final Handler main = new Handler(Looper.getMainLooper());
    /** 찍은 화면을 픽셀로 바꾸는 스레드 (찍을 때만 일함) */
    private static final ExecutorService bg = Executors.newSingleThreadExecutor(r -> new Thread(r, "fw-capture"));

    /** 켜져(연결돼) 있으면 그 서비스, 꺼져 있으면 null */
    private static volatile CaptureA11yService inst;
    private static boolean busy;

    /** 안드로이드 11 이상인지 (이 방식은 11부터 됨) */
    static boolean supported() { return Build.VERSION.SDK_INT >= 30; }

    /** 설정 → 접근성에서 켜져 있는지 */
    static boolean on() { return supported() && inst != null; }

    @Override protected void onServiceConnected() { inst = this; }

    @Override public boolean onUnbind(Intent intent) { inst = null; return super.onUnbind(intent); }

    @Override public void onDestroy() { if (inst == this) inst = null; super.onDestroy(); }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { /* 받지 않음 */ }

    @Override public void onInterrupt() {}

    /** 화면 한 장 (main 스레드에서 부름). 켜져 있지 않으면 바로 실패로 알림 */
    static void capture(OverlayService svc, Done cb) {
        CaptureA11yService s = inst;
        if (!supported()) { cb.got(null, 0, 0, "안드로이드 11 이상에서만 됩니다"); return; }
        if (s == null) { cb.got(null, 0, 0, "접근성 서비스가 꺼져 있습니다"); return; }
        if (busy) { cb.got(null, 0, 0, "이미 찍는 중입니다"); return; }
        busy = true;
        svc.hideOverlays(true);
        main.postDelayed(() -> shoot(s, svc, cb), HIDE_WAIT_MS);
    }

    private static void shoot(CaptureA11yService s, OverlayService svc, Done cb) {
        if (Build.VERSION.SDK_INT < 30) { finish(cb, null, 0, 0, "안드로이드 11 이상에서만 됩니다"); return; }
        try {
            s.takeScreenshot(Display.DEFAULT_DISPLAY, bg, new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult r) {
                    // 찍힌 즉시 버블·패널을 다시 보이게 하고, 픽셀 변환은 이 백그라운드 스레드에서
                    main.post(() -> svc.hideOverlays(false));
                    int[] px = null; int w = 0, h = 0;
                    HardwareBuffer hb = r.getHardwareBuffer();
                    try {
                        ColorSpace cs = r.getColorSpace();
                        Bitmap hw = Bitmap.wrapHardwareBuffer(hb, cs != null ? cs : ColorSpace.get(ColorSpace.Named.SRGB));
                        Bitmap sw = hw == null ? null : hw.copy(Bitmap.Config.ARGB_8888, false);
                        if (hw != null) hw.recycle();
                        hb.close(); hb = null; // 화면 버퍼는 복사 뒤 바로 돌려줌
                        if (sw != null) {
                            Bitmap sc = scaleDown(sw);
                            w = sc.getWidth(); h = sc.getHeight();
                            px = new int[w * h];
                            sc.getPixels(px, 0, w, 0, 0, w, h);
                            if (sc != sw) sc.recycle();
                            sw.recycle();
                        }
                    } catch (Throwable e) {
                        px = null;
                    } finally {
                        if (hb != null) try { hb.close(); } catch (Throwable ignored) {}
                    }
                    finish(cb, px, w, h, px == null ? "찍은 화면을 읽지 못했습니다" : null);
                }

                @Override public void onFailure(int code) {
                    main.post(() -> svc.hideOverlays(false));
                    finish(cb, null, 0, 0, failText(code));
                }
            });
        } catch (Throwable e) {
            svc.hideOverlays(false);
            finish(cb, null, 0, 0, "화면을 찍지 못했습니다 (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** 긴 변이 MAX_LONG 보다 크면 비율 그대로 줄임 */
    private static Bitmap scaleDown(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        float f = (float) MAX_LONG / Math.max(w, h);
        if (f >= 1f) return b;
        return Bitmap.createScaledBitmap(b, Math.max(2, Math.round(w * f)), Math.max(2, Math.round(h * f)), true);
    }

    private static String failText(int code) {
        switch (code) {
            case ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT: return "너무 빨리 눌렀습니다. 잠시 뒤 다시 눌러 주세요";
            case ERROR_TAKE_SCREENSHOT_SECURE_WINDOW: return "보안 화면이라 찍을 수 없습니다";
            case ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS: return "접근성 서비스의 화면 찍기 권한이 없습니다. 접근성에서 MyTFT 를 껐다 켜 주세요";
            default: return "화면을 찍지 못했습니다 (" + code + ")";
        }
    }

    private static void finish(Done cb, int[] px, int w, int h, String err) {
        main.post(() -> busy = false);
        cb.got(px, w, h, err);
    }
}
