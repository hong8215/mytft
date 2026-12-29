package com.freeworld.tft;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 버블(접힌 상태)과 패널(펼친 상태)을 게임 위에 띄우는 서비스 */
public class OverlayService extends Service {
    static final String ACTION_OPEN = "com.freeworld.tft.OPEN";
    static final String ACTION_STOP = "com.freeworld.tft.STOP";
    static OverlayService running;

    WindowManager wm;
    private BubbleView bubble;
    private WindowManager.LayoutParams bp;
    private View closeTarget;
    private WindowManager.LayoutParams cp;
    Panel panel;
    long lastOutsideClose = 0;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        running = this;
        Ui.init(this);
        Icons.init(this);
        Prefs.load(this);
        Ui.setTheme(Prefs.theme); Ui.setAccent(Prefs.accent);
        Ui.setScale(Prefs.uiScale);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        startAsForeground();
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return; }
        addBubble();
        Updater.sp(this).edit().putBoolean("bubbleOn", true).apply(); // 업데이트 뒤 버블을 다시 켤지 (UpdateInstaller.onReplaced)
        // 자동 업데이트 설치는 화면이 꺼진 뒤에만 (게임 중 설치 방지): 꺼지면 30초 뒤 시도, 켜지면 예약 취소
        try {
            android.content.IntentFilter sf = new android.content.IntentFilter(Intent.ACTION_SCREEN_OFF);
            sf.addAction(Intent.ACTION_SCREEN_ON);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenRx, sf, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(screenRx, sf);
            screenRxOn = true;
        } catch (Exception e) { android.util.Log.w("FWInstall", "screen receiver fail " + e); }
        // 데이터와 조합 목록 첫 화면 아이콘을 미리 백그라운드에서 읽어 두면 첫 펼침이 빠릅니다 (한 번만, 이후 작업 없음)
        // 아이콘 풀기는 가장 낮은 우선순위로 (게임과 CPU 를 다투지 않게)
        // (12-29 사용자: 켤 때 느림) 켜자마자 큰 파일 읽기가 버블·시작 화면과 CPU 를 다퉜음 → 3초 뒤, 처음부터 낮은 우선순위로
        ui.postDelayed(preload, PRELOAD_DELAY_MS);
        ui.postDelayed(releaseData, RELEASE_AFTER_MS); // 켜 놓고 패널을 안 열면 미리 읽은 데이터도 내림
        // 최신 데이터 확인 (앱을 켤 때. 1시간에 한 번까지). 패널을 열 때는 checkApp 이 새 데이터가 있을 때만 받음
        autoUpdate();
        // 내 아이디·즐겨찾기 새 판 확인: 패널을 열지 않아도 화면이 켜져 있는 동안 15분마다
        RankerMine.start(this);
    }

    /** 데이터를 내렸음(dropAll) — 패널을 다시 열 때까지 미리 읽지 않음 (12-29 사용자: 켤 때 느림) */
    private boolean released;

    /** 새 데이터를 받은 뒤: 토스트·띠·알림 문구·열린 패널 다시 그리기 */
    private final Updater.Done onData = (msg, changed) -> {
        if (!changed) return;
        android.widget.Toast.makeText(this, "MyTFT: " + msg, android.widget.Toast.LENGTH_LONG).show();
        Prefs.banner = msg;
        startAsForeground(); // 알림 문구에 새 데이터 날짜 표시
        if (panel != null) panel.reloadData();
        // (12-29 사용자: 켤 때 느림) 닫혀 있으면 새 데이터를 지금 낮은 우선순위로 미리 읽고 아이콘도 다시 풀어 둠 — 예전엔 다음에 열 때 화면이 기다림.
        // 데이터를 이미 내렸으면(released) 읽지 않음: 내림 예약이 없어 메모리를 계속 붙잡게 됨
        else if (!released) { Icons.unwarm(); preloadData("fw-data-update"); }
    };

    // ---- 데이터 미리 읽기 (12-29 사용자: 켤 때 느림) ----
    private static final long PRELOAD_DELAY_MS = 3000;
    private final Runnable preload = () -> preloadData("fw-data");
    /** 미리 읽는 스레드 id (0 = 없음) — 패널이 먼저 열려 같은 데이터를 기다리면 우선순위를 올려 줌 (boostPreload) */
    private static volatile int preloadTid;

    /** 데이터와 첫 화면 아이콘을 백그라운드에서 낮은 우선순위로 읽어 둠 */
    private void preloadData(String name) {
        Context app = getApplicationContext();
        new Thread(() -> {
            preloadTid = android.os.Process.myTid();
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            Data d;
            try { d = Data.get(app); } finally { preloadTid = 0; }
            Icons.warm(d); // 아이콘 풀기는 가장 낮은 우선순위로 (warm 이 스스로 낮춤)
            // 읽는 사이 데이터를 내렸으면(15분·메모리 부족) 방금 읽은 것도 다시 내림 — 내림 예약이 이미 지나 계속 붙잡지 않게
            ui.post(() -> { if (released && panel == null) { Data.reset(); Icons.trim(); } });
        }, name).start();
    }

    /** 패널이 데이터를 기다릴 때 부름: 미리 읽는 스레드가 같은 잠금(Data.get)을 쥐고 낮은 우선순위로 읽는 중이면 보통으로 올림 */
    static void boostPreload() {
        int t = preloadTid;
        if (t != 0) try { android.os.Process.setThreadPriority(t, android.os.Process.THREAD_PRIORITY_DEFAULT); } catch (Exception ignored) {}
    }

    /** 앱을 켤 때마다 호출. 실제 통신은 Updater가 1시간에 한 번까지만 함 */
    void autoUpdate() { Updater.check(this, false, onData); }

    private void startAsForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel("fw", "오버레이 위젯", NotificationManager.IMPORTANCE_MIN);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, OverlayService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getService(this, 2, new Intent(this, OverlayService.class).setAction(ACTION_OPEN), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "fw")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("MyTFT 실행 중")
                .setContentText("데이터 " + Updater.currentLabel(this) + " · 버블을 눌러 확인하세요")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "종료", stop).build())
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, n);
    }

    /** 화면을 찍는 잠깐 동안 버블·패널을 숨김 (게임 화면만 찍히게) */
    void hideOverlays(boolean hide) {
        int vis = hide ? View.INVISIBLE : View.VISIBLE;
        if (bubble != null) bubble.setVisibility(vis);
        if (panel != null && panel.rootView() != null) panel.rootView().setVisibility(vis);
        hideQuitMenu();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(a)) { stopSelf(); return START_NOT_STICKY; }
        if (ACTION_OPEN.equals(a)) openPanel();
        autoUpdate(); // 이미 실행 중인 상태에서 앱 아이콘을 다시 눌러도 확인
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        running = null;
        if (Settings.canDrawOverlays(this)) Updater.sp(this).edit().putBoolean("bubbleOn", false).apply(); // 사용자가 끈 것 (업데이트로 죽을 땐 여기 안 옴)
        closePanel();
        ui.removeCallbacks(autoInstall); // closePanel 이 다시 건 것까지 지움 (끈 뒤엔 자동 설치 안 함)
        ui.removeCallbacks(preload); // (12-29 사용자: 켤 때 느림) 3초 안에 끄면 미리 읽기도 안 함
        ui.removeCallbacks(releaseData); // 끈 뒤 늦게 돌아 다시 켠 서비스의 데이터를 내리지 않게 (Data·Icons 는 프로세스에 하나)
        RankerMine.stop();
        if (screenRxOn) { try { unregisterReceiver(screenRx); } catch (Exception ignored) {} screenRxOn = false; }
        dropHidden();
        hideQuitMenu();
        try { if (bubble != null) wm.removeView(bubble); } catch (Exception ignored) {}
        try { if (closeTarget != null && closeTarget.getParent() != null) wm.removeView(closeTarget); } catch (Exception ignored) {}
        Icons.trim();
        Prefs.save();
        super.onDestroy();
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        // 폴더블은 안쪽/바깥 화면의 화면 밀도가 다를 수 있음: 바뀌면 버블 크기와 패널을 다시 맞춤
        float nd = c.densityDpi > 0 ? c.densityDpi / 160f : getResources().getDisplayMetrics().density;
        if (Math.abs(nd - Ui.density) > 0.01f) {
            Ui.density = nd;
            if (bubble != null) { int s = bubblePx(); bp.width = s; bp.height = s; bubble.face = null; }
            if (panel != null) panel.densityChanged();
        }
        placeBubble();
        if (panel != null) panel.relayout();
        // 회전 직후에는 화면 크기가 늦게 바뀌는 기기가 있어 한 번 더 맞춤
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> { placeBubble(); if (panel != null) panel.relayout(); }, 350);
    }

    static int overlayType() { return WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY; }

    Point screen() {
        Point p = new Point();
        // 폴더블: 접고 펼 때 서비스의 창 정보가 늦게 바뀌는 기기가 있어, 실제 화면(디스플레이) 크기를 먼저 씀
        try {
            android.view.Display d = ((android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE)).getDisplay(android.view.Display.DEFAULT_DISPLAY);
            if (d != null) { d.getRealSize(p); if (p.x > 0 && p.y > 0) return minusSideCutout(p); }
        } catch (Exception ignored) {}
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Rect r = wm.getMaximumWindowMetrics().getBounds();
            p.set(r.width(), r.height());
        } else {
            wm.getDefaultDisplay().getRealSize(p);
        }
        return p;
    }

    /**
     * 카메라 구멍(컷아웃)이 화면의 긴 쪽 옆면에 있으면 (폴더블 안쪽 화면 등) 오버레이 창의 x=0 이 그만큼 안쪽에서 시작함.
     * 창 좌표로 쓸 수 있는 폭에서 그만큼 빼서 패널이 화면 밖으로 밀려나지 않게 함
     */
    private Point minusSideCutout(Point p) {
        if (Build.VERSION.SDK_INT >= 30 && p.x < p.y) {
            try {
                android.graphics.Insets c = wm.getCurrentWindowMetrics().getWindowInsets().getInsets(android.view.WindowInsets.Type.displayCutout());
                p.x -= c.left + c.right;
            } catch (Exception ignored) {}
        }
        return p;
    }

    /** 지금 보이는 상태바(위)와 내비게이션바(아래) 높이. 게임처럼 숨겨져 있으면 0 */
    int[] verticalBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets in = wm.getCurrentWindowMetrics().getWindowInsets()
                    .getInsets(android.view.WindowInsets.Type.systemBars());
            return new int[]{in.top, in.bottom};
        }
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return new int[]{id > 0 ? getResources().getDimensionPixelSize(id) : 0, 0};
    }

    /** 오버레이 창 좌표로 쓸 수 있는 영역 (상태바/내비게이션바 제외) */
    Point usable() { Point p = screen(); int[] b = verticalBars(); p.y -= b[0] + b[1]; return p; }

    int bubblePx() { return Ui.rawDp(new int[]{32, 42, 52, 62}[Math.max(0, Math.min(3, Prefs.bubbleSize))]); }

    // ---------------- 버블 ----------------

    private void addBubble() {
        bubble = new BubbleView(this);
        int s = bubblePx();
        bp = new WindowManager.LayoutParams(s, s, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        bp.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= 28) bp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        wm.addView(bubble, bp);
        placeBubble();
    }

    void resizeBubble() {
        if (bubble == null) return;
        bp.width = bp.height = bubblePx();
        wm.updateViewLayout(bubble, bp);
        bubble.invalidate();
        placeBubble();
    }

    /** 저장된 위치(화면 비율)대로 버블을 놓음. 화면이 회전해도 같은 느낌의 자리에 옴 */
    private void placeBubble() {
        if (bubble == null) return;
        Point sc = usable();
        int s = bubblePx();
        float fx = Prefs.bubbleX >= 0 ? Prefs.bubbleX / 10000f : 0f, fy = Prefs.bubbleY >= 0 ? Prefs.bubbleY / 10000f : 0.33f;
        bp.x = Math.round(fx * Math.max(0, sc.x - s));
        bp.y = Math.round(fy * Math.max(0, sc.y - s));
        try { wm.updateViewLayout(bubble, bp); } catch (Exception ignored) {}
    }

    /** 끌어 놓은 자리를 화면 안으로 맞추고 비율로 저장 */
    private void dropBubble() {
        Point sc = usable();
        int s = bubblePx();
        bp.x = Math.max(0, Math.min(sc.x - s, bp.x));
        bp.y = Math.max(0, Math.min(sc.y - s, bp.y));
        Prefs.bubbleX = Math.round(10000f * bp.x / Math.max(1, sc.x - s));
        Prefs.bubbleY = Math.round(10000f * bp.y / Math.max(1, sc.y - s));
        placeBubble();
    }

    boolean bubbleOnLeft() { return bp == null || bp.x + bubblePx() / 2 < screen().x / 2; }
    int bubbleTop() { return bp == null ? 0 : bp.y; }
    int bubbleRightEdge() { return bp == null ? 0 : bp.x + bubblePx(); }
    int bubbleLeftEdge() { return bp == null ? 0 : bp.x; }

    private TextView closeCircle, closeLabel;
    private boolean closeHot;

    /** 버블을 끄는 동안 화면 아래에 뜨는 종료 표시: 빨간 원 + 글씨. 버블이 가까이 오면 커지고 '놓으면 종료' */
    private void showCloseTarget(boolean show) {
        if (show) {
            if (closeTarget == null) {
                LinearLayout box = new LinearLayout(this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setGravity(Gravity.CENTER_HORIZONTAL);
                box.setClipChildren(false); box.setClipToPadding(false); // 커질 때 잘리지 않게
                box.setPadding(Ui.rawDp(24), Ui.rawDp(12), Ui.rawDp(24), Ui.rawDp(8));
                closeCircle = new TextView(this);
                closeCircle.setText("✕");
                closeCircle.setTextColor(0xFFFFFFFF);
                closeCircle.setTextSize(26);
                closeCircle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                closeCircle.setGravity(Gravity.CENTER);
                android.graphics.drawable.GradientDrawable cd = new android.graphics.drawable.GradientDrawable();
                cd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                cd.setColor(0xFFE5484D);
                cd.setStroke(Ui.rawDp(3), 0xFFFFFFFF);
                closeCircle.setBackground(cd);
                closeCircle.setElevation(Ui.rawDp(6));
                box.addView(closeCircle, new LinearLayout.LayoutParams(Ui.rawDp(64), Ui.rawDp(64)));
                closeLabel = new TextView(this);
                closeLabel.setText("여기로 끌어 종료");
                closeLabel.setTextColor(0xFFFFFFFF);
                closeLabel.setTextSize(14);
                closeLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                closeLabel.setPadding(Ui.rawDp(12), Ui.rawDp(5), Ui.rawDp(12), Ui.rawDp(5));
                closeLabel.setBackground(Ui.round(0xE6000000, 14));
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-2, -2);
                ll.topMargin = Ui.rawDp(8);
                box.addView(closeLabel, ll);
                closeTarget = box;
                cp = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
                cp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                cp.y = Ui.rawDp(16);
            }
            setCloseHot(false);
            if (closeTarget.getParent() == null) wm.addView(closeTarget, cp);
        } else if (closeTarget != null && closeTarget.getParent() != null) {
            wm.removeView(closeTarget);
        }
    }

    private void setCloseHot(boolean hot) {
        if (closeCircle == null || hot == closeHot) return;
        closeHot = hot;
        float s = hot ? 1.25f : 1f;
        closeCircle.animate().scaleX(s).scaleY(s).setDuration(120).start();
        closeLabel.setText(hot ? "놓으면 종료" : "여기로 끌어 종료");
        if (hot) closeTarget.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
    }

    /** 손가락이 종료 표시(빨간 원 또는 글씨) 위에 있는지: 화면에 실제로 그려진 위치로 판단 */
    private boolean nearCloseTarget(float rawX, float rawY) {
        if (closeCircle != null && closeCircle.isAttachedToWindow()) {
            int[] p = new int[2];
            closeCircle.getLocationOnScreen(p);
            float cx = p[0] + closeCircle.getWidth() / 2f, cy = p[1] + closeCircle.getHeight() / 2f;
            if (Math.hypot(rawX - cx, rawY - cy) < Ui.rawDp(32 + 40)) return true; // 원 + 여유 40dp
            closeLabel.getLocationOnScreen(p);
            int m = Ui.rawDp(20);
            return rawX > p[0] - m && rawX < p[0] + closeLabel.getWidth() + m && rawY > p[1] - m && rawY < p[1] + closeLabel.getHeight() + m;
        }
        Point sc = screen();
        return Math.abs(rawX - sc.x / 2f) < Ui.dp(110) && rawY > sc.y - Ui.dp(150);
    }

    /** 사용자가 고른 버블 사진 (없으면 기본 강아지) */
    static java.io.File customBubble(Context c) { return new java.io.File(c.getFilesDir(), "bubble.png"); }

    void reloadBubble() { if (bubble != null) { bubble.face = null; bubble.invalidate(); } }

    // ---------------- 길게 눌러 종료 ----------------
    private TextView quitMenu;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable hideQuit = this::hideQuitMenu;

    private void showQuitMenu() {
        hideQuitMenu();
        quitMenu = new TextView(this) {
            @Override public boolean dispatchTouchEvent(MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) { hideQuitMenu(); return true; }
                return super.dispatchTouchEvent(e);
            }
        };
        quitMenu.setText("✕  앱 종료");
        quitMenu.setTextColor(0xFFFFFFFF);
        quitMenu.setTextSize(14);
        quitMenu.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        quitMenu.setGravity(Gravity.CENTER);
        quitMenu.setPadding(Ui.rawDp(16), Ui.rawDp(10), Ui.rawDp(16), Ui.rawDp(10));
        quitMenu.setBackground(Ui.round(0xEEE5484D, 22));
        quitMenu.setOnClickListener(v -> stopSelf());
        WindowManager.LayoutParams q = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        q.gravity = Gravity.TOP | Gravity.START;
        int s = bubblePx();
        boolean left = bubbleOnLeft();
        q.x = left ? bp.x + s + Ui.rawDp(8) : Math.max(0, bp.x - Ui.rawDp(130));
        q.y = bp.y + s / 2 - Ui.rawDp(20);
        try { wm.addView(quitMenu, q); } catch (Exception ignored) { quitMenu = null; }
        ui.postDelayed(hideQuit, 5000);
    }

    private void hideQuitMenu() {
        ui.removeCallbacks(hideQuit);
        if (quitMenu != null) { try { wm.removeView(quitMenu); } catch (Exception ignored) {} quitMenu = null; }
    }

    final class BubbleView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        android.graphics.Bitmap face; // 버블 모양으로 미리 그려 둔 그림 (매번 다시 그리지 않아 가벼움)
        private float downX, downY; private int startX, startY; private boolean dragging, longPressed;
        private final int slop;
        private final Runnable onLong = () -> { longPressed = true; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); showQuitMenu(); };

        BubbleView(Context c) { super(c); slop = ViewConfiguration.get(c).getScaledTouchSlop(); }

        private android.graphics.Bitmap loadSource(int want) {
            java.io.File cf = customBubble(getContext());
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            if (cf.exists()) {
                android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeFile(cf.getAbsolutePath());
                if (bm != null) return bm;
            }
            int id = getResources().getIdentifier("bubble", "drawable", OverlayService.class.getPackage().getName()); // 그림은 원래 이름(com.freeworld.tft) 아래에 있음 — 설치 이름(getPackageName)으로 찾으면 못 찾음
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeResource(getResources(), id, o);
            int ss = 1;
            while (o.outWidth / (ss * 2) >= want) ss *= 2;
            o.inJustDecodeBounds = false; o.inSampleSize = ss;
            return android.graphics.BitmapFactory.decodeResource(getResources(), id, o);
        }

        private void buildFace() {
            int w = getWidth();
            if (w <= 0) return;
            android.graphics.Bitmap src = loadSource(Math.max(64, w * 2));
            face = android.graphics.Bitmap.createBitmap(w, w, android.graphics.Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(face);
            float r = w / 2f;
            // 기본 그림은 MyTFT 아이콘(금색 테두리 원) — 흰 바탕·파란 테두리 없이 원에 꽉 채움. 고른 사진만 예전처럼
            boolean custom = customBubble(getContext()).exists();
            if (custom) { p.setStyle(Paint.Style.FILL); p.setColor(0xFFFFFFFF); c.drawCircle(r, r, r - Ui.rawDp(1), p); }
            if (src == null && !custom) { // 그림을 못 찾아도 버튼이 투명해지지 않게 금색 원을 그림
                p.setStyle(Paint.Style.FILL); p.setColor(0xFF0B1330); c.drawCircle(r, r, r, p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(r * 0.16f); p.setColor(0xFFE0A93A); c.drawCircle(r, r, r * 0.9f, p);
            }
            if (src != null) {
                c.save();
                android.graphics.Path clip = new android.graphics.Path();
                clip.addCircle(r, r, custom ? r - Ui.rawDp(2.5f) : r, android.graphics.Path.Direction.CW);
                c.clipPath(clip);
                android.graphics.Rect sr = new android.graphics.Rect(0, 0, src.getWidth(), src.getHeight());
                c.drawBitmap(src, sr, new android.graphics.RectF(0, 0, w, w), p);
                c.restore();
                src.recycle();
            }
            if (custom) {
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.rawDp(2)); p.setColor(0xFF5B9BFF);
                c.drawCircle(r, r, r - Ui.rawDp(1.5f), p);
            }
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { face = null; }

        @Override protected void onDraw(Canvas c) {
            if (face == null) buildFace();
            if (face != null) c.drawBitmap(face, 0, 0, null);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX(); downY = e.getRawY(); startX = bp.x; startY = bp.y; dragging = false; longPressed = false;
                    hideQuitMenu();
                    postDelayed(onLong, 550);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!dragging && !longPressed && Math.hypot(dx, dy) > slop) { dragging = true; removeCallbacks(onLong); showCloseTarget(true); }
                    if (dragging) {
                        bp.x = (int) (startX + dx); bp.y = (int) (startY + dy);
                        wm.updateViewLayout(this, bp);
                        setCloseHot(nearCloseTarget(e.getRawX(), e.getRawY()));
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(onLong);
                    if (longPressed) return true; // 길게 눌러 종료 메뉴를 띄운 경우
                    if (dragging) {
                        showCloseTarget(false);
                        if (nearCloseTarget(e.getRawX(), e.getRawY())) { stopSelf(); return true; }
                        dropBubble();
                        Prefs.save();
                        if (panel != null) panel.relayout();
                    } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                        // 패널 바깥 터치로 방금 닫혔다면 다시 열지 않음
                        if (System.currentTimeMillis() - lastOutsideClose < 350) return true;
                        togglePanel();
                    }
                    return true;
            }
            return super.onTouchEvent(e);
        }
    }

    // ---------------- 패널 ----------------

    void togglePanel() { if (panel != null) closePanel(); else openPanel(); }

    // 패널을 닫고 한동안 다시 열지 않으면 통계 데이터와 아이콘을 메모리에서 내림 (게임에 메모리를 돌려줌)
    // 다시 열면 잠깐 "불러오는 중"이 보인 뒤 그대로 이어서 씀 (고른 랭크·탭은 Prefs 에 남아 있음)
    // 예전 1분: 게임 중 라운드마다 패널을 열면 매번 data.json(2.5MB)을 다시 읽어 한 번에 약 80MB 를 만들고 버려 GC 로 게임이 끊겼음.
    // → 한 판(약 30~40분) 동안 자주 여는 경우를 생각해 15분으로. 대신 휴대폰 메모리가 모자라다는 신호(onTrimMemory)가 오면 바로 내림
    // 닫아 둔 패널 화면(hidden)도 옛 데이터를 붙잡고 있으므로 데이터를 내릴 때 같이 버림
    private final Runnable releaseData = () -> { if (panel == null) dropAll(); };

    /** 데이터를 내릴 때 같이 버릴 것: 닫아 둔 화면·통계 데이터·아이콘 캐시·순위 탭 참조와 찾아 둔 사람 */
    private void dropAll() {
        dropHidden();
        released = true; // (12-29 사용자: 켤 때 느림) 다시 열 때까지 새 데이터를 미리 읽지 않음
        Data.reset();
        Icons.trim(); // 미리 풀어 둔 표시(warmed)도 같이 되돌림 — 다시 읽을 때 아이콘도 백그라운드에서 다시 풂
        RankerMine.clearLive();
        LeaderboardFeature.dropCache();
    }
    private static final long RELEASE_AFTER_MS = 15 * 60_000;

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // 게임이 메모리를 더 써야 할 때 (RUNNING_LOW·CRITICAL = 기기 메모리 부족, BACKGROUND 이상 = 우리 프로세스가 정리 대상).
        // UI_HIDDEN(20)은 시작 화면(MainActivity)이 닫힐 때마다 오는 신호라 제외 — 넣으면 미리 읽은 데이터를 곧바로 버림.
        // 안드로이드 14+ 는 RUNNING_* 신호를 보내지 않음 → 그때는 15분 타이머만으로 내림. 패널이 열려 있으면 쓰는 중이라 그대로 둠
        if (level >= TRIM_MEMORY_RUNNING_LOW && level != TRIM_MEMORY_UI_HIDDEN && panel == null) {
            ui.removeCallbacks(releaseData);
            dropAll();
        }
    }

    // 닫은 패널은 버리지 않고 창에서만 떼어 둠: 다시 누르면 새로 만들지 않고 그대로 붙여 바로 보여 줌
    // (바뀐 게 있을 때만 다시 그림 — Panel.show). 데이터를 내릴 때(15분·메모리 부족) 같이 버림
    private Panel hidden;

    private void dropHidden() { if (hidden != null) { hidden.close(); hidden = null; RankerMine.clearLive(); } }

    // 앱 안 자동 업데이트: 화면이 꺼지고 30초 지난 뒤에만 설치 (게임 중 설치 방지). 패널도 닫힌 지 2분 넘어야 함
    private long lastPanelUseMs = System.currentTimeMillis();
    private final Runnable autoInstall = () -> UpdateInstaller.autoTick(this);
    private long screenOffAt = 0; // 화면이 꺼진 시각 (켜져 있으면 0)
    private boolean screenRxOn;
    private final android.content.BroadcastReceiver screenRx = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                screenOffAt = System.currentTimeMillis();
                scheduleAutoInstall(UpdateInstaller.SCREEN_OFF_MS + 1000);
            } else {
                screenOffAt = 0;
                ui.removeCallbacks(autoInstall);
                RankerMine.onScreenOn(c); // 꺼져 있는 동안 건너뛴 새 판 확인: 15분 지났으면 지금 한 번
            }
        }
    };

    /** 화면이 꺼진 뒤 지난 시간. 켜져 있으면 -1 */
    long screenOffMs() {
        try {
            if (((android.os.PowerManager) getSystemService(POWER_SERVICE)).isInteractive()) return -1;
        } catch (Exception e) { return -1; }
        return screenOffAt == 0 ? 0 : System.currentTimeMillis() - screenOffAt;
    }

    /** 패널을 마지막으로 쓴 뒤 지난 시간. 패널이 열려 있으면 0 */
    long panelIdleMs() { return panel != null ? 0 : System.currentTimeMillis() - lastPanelUseMs; }

    void scheduleAutoInstall(long delayMs) {
        ui.removeCallbacks(autoInstall);
        ui.postDelayed(autoInstall, Math.max(1000, delayMs));
    }

    void openPanel() {
        if (panel != null || bubble == null) return;
        released = false;
        ui.removeCallbacks(releaseData);
        ui.removeCallbacks(autoInstall);
        lastPanelUseMs = System.currentTimeMillis();
        // 「다른 앱 위에 표시」 권한을 끈 뒤 버블·알림 「열기」를 누르면 창을 못 붙여 앱이 꺼졌음: 안내하고 서비스를 정리 (12-28 사용자)
        if (!Settings.canDrawOverlays(this)) { overlayDenied(); return; }
        try {
            if (hidden != null) { panel = hidden; hidden = null; panel.show(); }
            else { panel = new Panel(this); panel.open(); }
        } catch (RuntimeException e) { panel = null; overlayDenied(); return; }
        // 패널을 열 때 새 앱 판을 가볍게 확인 (3분에 한 번까지). version.json 의 데이터가 지금 것보다 새로우면 데이터도 받음
        Updater.checkApp(this, () -> { if (panel != null) panel.render(); }, onData);
    }

    /** 창을 못 붙임(권한 꺼짐 등): 안내 후 버블 서비스 끔 (12-28 사용자) */
    private void overlayDenied() {
        android.widget.Toast.makeText(this, "MyTFT: 「다른 앱 위에 표시」 권한이 꺼져 있어 버블을 닫았어요. 앱에서 권한을 켠 뒤 다시 시작하세요", android.widget.Toast.LENGTH_LONG).show();
        stopSelf();
    }

    void closePanel() {
        if (panel == null) return;
        panel.hide();
        hidden = panel;
        panel = null;
        // 아이콘 캐시는 비우지 않음 (닫아 둔 화면이 어차피 아이콘을 들고 있음). 15분 뒤·메모리 부족 때 데이터와 같이 비움
        Prefs.save();
        ui.removeCallbacks(releaseData);
        ui.postDelayed(releaseData, RELEASE_AFTER_MS);
        lastPanelUseMs = System.currentTimeMillis();
    }
}
