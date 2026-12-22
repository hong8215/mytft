package com.freeworld.tft;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 앱 아이콘을 누르면 곧바로 위젯을 띄우고 닫힙니다. 권한이 없을 때만 안내 화면을 보여줍니다. */
public class MainActivity extends Activity {
    static final String ACTION_PICK_BUBBLE = "com.freeworld.tft.PICK_BUBBLE";
    private static final int REQ_PICK = 7;
    private static final int REQ_NOTIFY = 8;
    private boolean askedPermission;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        if (ACTION_PICK_BUBBLE.equals(getIntent().getAction())) {
            // 버블 사진 고르기: 시스템 사진 선택기를 띄움 (저장소 권한 필요 없음)
            Intent pick = android.os.Build.VERSION.SDK_INT >= 33
                    ? new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES)
                    : new Intent(Intent.ACTION_GET_CONTENT).setType("image/*");
            try { startActivityForResult(pick, REQ_PICK); } catch (Exception e) { finish(); }
            return;
        }
        if (Settings.canDrawOverlays(this)) { launch(); return; }
        Ui.setTheme(true);
        LinearLayout l = Ui.col(this);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(Ui.BG);
        l.setPadding(Ui.dp(32), Ui.dp(32), Ui.dp(32), Ui.dp(32));
        TextView t1 = Ui.text(this, "MyTFT", 22, Ui.TX, true);
        TextView t2 = Ui.text(this, "게임 위에 추천 메타를 띄우려면\n'다른 앱 위에 표시' 권한이 한 번 필요합니다.", 15, Ui.TX2, false);
        t1.setGravity(Gravity.CENTER);
        t2.setGravity(Gravity.CENTER);
        t2.setLineSpacing(0, 1.3f);
        TextView btn = Ui.text(this, "권한 허용하러 가기", 16, 0xFFFFFFFF, true);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(Ui.dp(24), Ui.dp(14), Ui.dp(24), Ui.dp(14));
        btn.setBackground(Ui.round(Ui.AC, 8));
        btn.setOnClickListener(v -> openPermission());
        l.addView(t1);
        l.addView(Ui.space(this, 1, 16));
        l.addView(t2);
        l.addView(Ui.space(this, 1, 28));
        l.addView(btn);
        setContentView(l);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK && res == RESULT_OK && data != null && data.getData() != null) {
            try { saveBubble(data.getData()); android.widget.Toast.makeText(this, "버블 사진을 바꿨습니다", android.widget.Toast.LENGTH_SHORT).show(); }
            catch (Exception e) { android.widget.Toast.makeText(this, "사진을 불러오지 못했습니다", android.widget.Toast.LENGTH_SHORT).show(); }
            if (OverlayService.running != null) OverlayService.running.reloadBubble();
        }
        finish();
        overridePendingTransition(0, 0);
    }

    /** 고른 사진을 가운데 기준 정사각형 256px로 잘라 앱 안에 저장 */
    private void saveBubble(Uri uri) throws Exception {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) { android.graphics.BitmapFactory.decodeStream(in, null, o); }
        int ss = 1;
        while (Math.min(o.outWidth, o.outHeight) / (ss * 2) >= 256) ss *= 2;
        o.inJustDecodeBounds = false; o.inSampleSize = ss;
        android.graphics.Bitmap bm;
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) { bm = android.graphics.BitmapFactory.decodeStream(in, null, o); }
        if (bm == null) throw new Exception("decode");
        int side = Math.min(bm.getWidth(), bm.getHeight());
        android.graphics.Bitmap sq = android.graphics.Bitmap.createBitmap(bm, (bm.getWidth() - side) / 2, (bm.getHeight() - side) / 2, side, side);
        android.graphics.Bitmap out = android.graphics.Bitmap.createScaledBitmap(sq, 256, 256, true);
        try (java.io.FileOutputStream fo = new java.io.FileOutputStream(OverlayService.customBubble(this))) { out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fo); }
    }

    private void openPermission() {
        askedPermission = true;
        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
    }

    @Override protected void onResume() {
        super.onResume();
        if (askedPermission && Settings.canDrawOverlays(this)) launch();
    }

    /**
     * 안드로이드 13+: 알림 권한을 처음 한 번만 물음 (상주 알림의 「종료」 단추·설치 결과를 보이려면 필요).
     * 거절해도 앱은 그대로 켜짐. 물었으면 true (결과가 오면 onRequestPermissionsResult 에서 마저 켬)
     */
    private boolean askNotifyOnce() {
        if (true) return false; // 12-22 사용자: 「실행 중」 알림이 「앱 위에 표시됨」 알림과 두 개 떠서 불편 → 묻지 않음 (예전처럼)
        if (android.os.Build.VERSION.SDK_INT < 33) return false;
        android.content.SharedPreferences sp = Updater.sp(this);
        if (sp.getBoolean("askedNotify", false)) return false;
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return false;
        sp.edit().putBoolean("askedNotify", true).apply();
        try { requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY); return true; }
        catch (Exception e) { return false; }
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_NOTIFY) { asking = false; startOverlay(); }
    }

    private boolean asking; // 알림 권한 창을 띄운 중 (닫힐 때 onResume 으로 다시 들어와도 결과를 기다림)

    private void launch() {
        if (asking) return;
        if (askNotifyOnce()) { asking = true; return; }
        startOverlay();
    }

    private boolean started; // 권한 창이 닫힐 때 onResume·결과 둘 다 와도 한 번만 켬

    private void startOverlay() {
        if (started) return;
        started = true;
        Intent i = new Intent(this, OverlayService.class);
        if (OverlayService.running != null) i.setAction(OverlayService.ACTION_OPEN);
        startForegroundService(i);
        finish();
        overridePendingTransition(0, 0);
    }
}
