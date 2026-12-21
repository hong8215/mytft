package com.freeworld.tft;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;

/** 투명 화면: 화면 캡처 허락 창만 띄우고 결과를 ScreenCapture 에 넘긴 뒤 바로 닫힘 */
public class CaptureActivity extends Activity {
    private static final int REQ = 11;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b != null) return; // 화면이 돌아 다시 만들어진 경우: 허락 창은 이미 떠 있음
        MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        try {
            // 14+: 「앱 하나만」이 아니라 전체 화면으로 고정 (게임 화면을 찍어야 하므로)
            Intent i = Build.VERSION.SDK_INT >= 34
                    ? m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                    : m.createScreenCaptureIntent();
            startActivityForResult(i, REQ);
        } catch (Exception e) {
            ScreenCapture.denied("허락 창을 띄우지 못했습니다");
            close();
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ) return;
        // 이 화면이 앞에 있는 동안 포그라운드 서비스 종류를 바꿔야 해서 닫기 전에 넘김
        if (res == RESULT_OK && data != null) ScreenCapture.granted(this, res, data);
        else ScreenCapture.denied("화면 캡처를 허락하지 않았습니다");
        close();
    }

    @Override protected void onDestroy() {
        // 결과 없이 닫힘 (다른 앱이 덮는 등): 기다리던 것을 실패로 정리
        if (isFinishing()) ScreenCapture.cancelPending();
        super.onDestroy();
    }

    private void close() {
        finish();
        overridePendingTransition(0, 0);
    }
}
