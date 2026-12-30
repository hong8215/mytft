package com.freeworld.tft;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 게임 위에 뜨는 패널. 처음 열 때 만들고, 닫으면 창에서만 떼어 두었다가 다시 열 때 그대로 보여 줍니다 (데이터를 내릴 때 같이 버림). */
final class Panel {
    final OverlayService svc;   // 시즌 기능 화면(CollabFeature 등)이 같이 씀
    final Context ctx;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Root root;
    private WindowManager.LayoutParams lp;
    private boolean focusable = false;
    Data data;
    int widthDp = 420;
    private int heightDp = 700;
    /** 세로가 낮은 패널 (가로로 든 휴대폰, 폴더블 바깥 화면): 위쪽 조작부를 줄여 내용이 보이게 */
    boolean shortH() { return heightDp < 540; }
    /**
     * 좁은 패널 (글자 「아주 크게」·「크게」를 고른 휴대폰 세로, 작은 가로 패널): 한 줄에 다 안 들어가는 줄을 두 줄로 나눔.
     * 「보통」(배율 0.88)에서는 360dp 휴대폰도 폭이 395 이상이라 해당 없음 → 보통 화면은 그대로
     */
    /** 좁은 패널: 둘째 줄로 내리는 기준. 380 → 420 (12-22 「크게」 에서도 깨짐 — 411dp 폰 「크게」 ≈ 396) */
    boolean narrow() { return widthDp < 380 || (Ui.scale > 0.9f && widthDp < 420); } // 「보통」은 전과 같게

    /** 시즌 전용 기능 화면 (세트 19: 콜라보). 데이터의 season.features 에 있을 때만 탭이 보임 */
    private final CollabFeature collab = new CollabFeature(this);
    /** 시즌 전용 기능: 보상표 (세트 19). 데이터의 season.features 에 "rewards" 가 있을 때만 탭이 보임 */
    private final RewardsFeature rewards = new RewardsFeature(this);
    private final InfoFeature info = new InfoFeature(this);
    private final ChangesFeature changes = new ChangesFeature(this);
    /** 「순위」 탭: 지역별 순위표 + 챌린저·그랜드마스터 컷 (LeaderboardFeature, lolchess 순위표 자료) */
    private final LeaderboardFeature leaderboard = new LeaderboardFeature(this);
    /** 빌더: 챔피언·별·아이템을 담아 특성 단계와 비슷한 통계 조합을 봄 (늘 보임) */
    private final BuilderFeature builder = new BuilderFeature(this);
    /** 아이템·증강 상세 + 화면 쌓기 (아이템·증강·챔피언·조합 상세를 서로 오가고 뒤로 가기는 쌓인 순서대로) */
    private final ItemAugFeature itemAug = new ItemAugFeature(this);
    /** 증강 탭 「3개 비교」 (AugPickFeature) */
    private final AugPickFeature augPick = new AugPickFeature(this);
    /** 아이템 탭 「상징 덱」 (DeckFinderFeature, lolchess 상징 덱 탐색기 자료) */
    private final DeckFinderFeature deckFinder = new DeckFinderFeature(this);
    /** 빌더 「스미치」: 스미치 해금 도우미 (SmeechFeature, lolchess 스미치 해금과 같은 계산) */
    private final SmeechFeature smeech = new SmeechFeature(this);
    /** 순위 탭 판 상세(MatchExtra)의 덱 그리기 도우미 — 패널과 같이 버려짐 */
    DeckFinderFeature matchDeck;
    void openSmeech() { itemAug.push(); Prefs.screen = SmeechFeature.ID; Prefs.tierQuery = ""; render(); }
    /** 조합 상세·빌더 「증강 비교」 (CompAugFeature): 조합 id 또는 빌더 판 유닛 — 뒤로 가기로 돌아옴 */
    private final CompAugFeature compAug = new CompAugFeature(this);
    // 설정 「업데이트 노트」·「주요 기능」, 새 판 받은 뒤 한 번 「이번 판에서 바뀐 것」
    private final NotesFeature notes = new NotesFeature(this);
    void openCompAug(String compId, java.util.Collection<String> units) {
        if (compId != null) CompAugFeature.forComp(compId); else CompAugFeature.forBoard(units);
        itemAug.push(); Prefs.screen = CompAugFeature.ID; Prefs.tierQuery = ""; render();
    }
    /** 순위 탭: 사람 상세 (최근 10판) — 뒤로 가기로 순위표로 */
    void openRanker() { itemAug.push(); Prefs.screen = LeaderboardFeature.DETAIL; render(); }
    View rootView() { return root; }
    void openItem(String api) { itemAug.openItem(api); }
    void openAug(String api) { itemAug.openAug(api); }
    void openUnit(String u) { itemAug.openUnit(u); }
    void goBack() { itemAug.goBack(); }
    /** 아이콘 줄에 붙이면 유닛·아이템·증강 아이콘을 눌러 그 화면으로 */
    Widgets.IconRow.Tap nav() { return itemAug.nav; }

    Panel(OverlayService s) { svc = s; ctx = s; wm = s.wm; }

    // ================= 창 관리 =================

    /** 바깥 터치와 뒤로 가기를 받는 최상위 뷰 */
    private final class Root extends FrameLayout {
        Root(Context c) { super(c); }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                // 입력 중에는 키보드를 누르는 것도 '바깥 터치'로 오므로 무시
                if (focusable) return true;
                if (Prefs.keepOpen) return true; // 패널 유지: 게임 조작은 그대로 게임으로 가고 패널은 열어 둠
                svc.lastOutsideClose = System.currentTimeMillis();
                svc.closePanel();
                return true;
            }
            // 입력 중 패널 안의 검색칸 밖을 누르면 키보드를 닫음 (누른 곳의 동작은 그대로 실행)
            if (focusable && e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                View f = findFocus();
                View box = f != null && f.getParent() instanceof View ? (View) f.getParent() : f;
                if (box == null || !hit(box, e)) hideKeyboard();
            }
            return super.dispatchTouchEvent(e);
        }

        private boolean hit(View v, MotionEvent e) {
            int[] p = new int[2];
            v.getLocationOnScreen(p);
            float x = e.getRawX(), y = e.getRawY();
            return x >= p[0] && x < p[0] + v.getWidth() && y >= p[1] && y < p[1] + v.getHeight();
        }

        @Override public boolean dispatchKeyEvent(KeyEvent e) {
            if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_UP) {
                back();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
    }

    void open() {
        RankerMine.onPanelOpen(ctx); // 내 아이디·즐겨찾기 새 판 확인 (2분에 한 번까지, 15분 반복 켜기)
        root = new Root(ctx);
        rootBgKey = null; // 새 창: 배경을 다시 입힘
        lp = new WindowManager.LayoutParams(100, 100, OverlayService.overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
        if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        computeLayout();
        wm.addView(root, lp);
        if (Data.loaded()) { data = Data.get(ctx); render(); }
        else {
            setContent(Ui.text(ctx, "  데이터 불러오는 중...", 13, Ui.TX2, false));
            new Thread(() -> {
                OverlayService.boostPreload(); // (12-29 사용자: 켤 때 느림) 미리 읽기가 낮은 우선순위로 같은 데이터를 읽는 중이면 올려 줌
                Data d = Data.get(ctx.getApplicationContext());
                main.post(() -> { if (root != null) { data = d; render(); } });
                Icons.warm(d); // 아이콘도 이 스레드에서 미리 풂 (내린 뒤 다시 읽을 때 화면 스레드가 초상화를 하나씩 풀지 않게, 이미 풀었으면 바로 끝)
            }).start();
        }
    }

    void close() {
        hideKeyboard();
        try { if (root != null && root.isAttachedToWindow()) wm.removeView(root); } catch (Exception ignored) {}
        root = null;
    }

    /** 마지막으로 그렸을 때의 데이터·랭크·기간·화면 밀도·글자 크기·테마 — 다시 열 때 바뀌었는지 비교 */
    private String drawnKey;

    private String drawKey() {
        return Prefs.rank + "|" + Prefs.rankSel + "|" + Prefs.period + "|" + Ui.density + "|" + Ui.scale + "|" + Prefs.theme + "/" + Prefs.accent + "|" + Prefs.opacity
                + "|" + Updater.sp(ctx).getLong("appCode", 0) + "|" + Updater.sp(ctx).getString("noticeId", "") + "|" + RankerMine.badge; // 순위 탭 「●」: 닫혀 있는 동안 새 판이 생겨도 다시 그림 (12-28 사용자) / 닫혀 있는 동안 새 앱 판·공지가 들어오면 다시 그려 「새 버전」 띠가 보이게
    }

    /** 닫기: 만든 화면은 그대로 두고 창에서만 뗌 (OverlayService 가 보관했다가 show 로 다시 붙임) */
    void hide() {
        hideKeyboard();
        // 키보드를 닫은 뒤 늦게 「입력 안 받음」으로 바꾸는 예약은 떼어 낸 창에 하면 오류라 지금 바로 처리 (다시 붙일 때 입력 안 받는 창으로)
        main.removeCallbacks(unfocus);
        focusable = false;
        lp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        try { if (root != null && root.isAttachedToWindow()) wm.removeView(root); } catch (Exception ignored) {}
    }

    /** 다시 열기: 버블 위치·화면 방향에 맞춰 붙이고, 바뀐 게 있을 때만 다시 그림 (스크롤·검색어·뒤로 가기 쌓임은 그대로) */
    void show() {
        RankerMine.onPanelOpen(ctx);
        if (root == null) { open(); return; }
        int old = widthDp; boolean oldShort = shortH();
        computeLayout();
        try { wm.addView(root, lp); } catch (Exception e) { root = null; open(); return; }
        Data cur = Data.peek();
        if (cur == null) { // 새 데이터를 받았거나 기간을 바꿔 데이터를 내렸음: 다시 읽음
            setContent(Ui.text(ctx, "  데이터 불러오는 중...", 13, Ui.TX2, false));
            new Thread(() -> {
                OverlayService.boostPreload(); // (12-29 사용자: 켤 때 느림)
                Data d = Data.get(ctx.getApplicationContext());
                main.post(() -> { if (root != null) { data = d; dict = null; render(); } });
                Icons.warm(d); // (12-29 사용자: 켤 때 느림) 내린 뒤 다시 읽을 때 아이콘도 백그라운드에서
            }).start();
        } else if (cur != data) { data = cur; dict = null; render(); }
        else if (Math.abs(old - widthDp) > 20 || oldShort != shortH() || !drawKey().equals(drawnKey)) render();
    }

    /** 패널이 열린 동안 새 데이터를 받았으면 바로 다시 그림 */
    void reloadData() {
        if (root == null) return;
        new Thread(() -> {
            Data d = Data.get(ctx.getApplicationContext());
            main.post(() -> { if (root != null) { data = d; dict = null; render(); } });
        }).start();
    }

    /** 화면 밀도가 바뀜 (폴더블 접기/펴기): 크기를 다시 계산하고 새로 그림 */
    void densityChanged() {
        if (root == null) return;
        computeLayout();
        try { wm.updateViewLayout(root, lp); } catch (Exception ignored) {}
        if (data != null) render();
    }

    void relayout() {
        if (root == null) return;
        int old = widthDp; boolean oldShort = shortH();
        computeLayout();
        wm.updateViewLayout(root, lp);
        if ((Math.abs(old - widthDp) > 20 || oldShort != shortH()) && data != null) render();
    }

    private void computeLayout() {
        Point sc = svc.screen();
        int m = Ui.rawDp(6);
        boolean land = sc.x > sc.y;
        int[] bars = svc.verticalBars();
        int w, h;
        if (land) {
            float frac = Prefs.panelSize == 0 ? 0.45f : Prefs.panelSize == 2 ? 0.66f : 0.55f;
            w = Math.max(Ui.rawDp(360), (int) (sc.x * frac));
            w = Math.min(w, sc.x - 2 * m);
            h = sc.y - bars[0] - bars[1] - 2 * m;
            lp.y = m; // 창 좌표는 상태바 아래에서 시작
            // 버블이 어디에 있든, 버블을 가리지 않는 쪽에 펼침. 양쪽 다 좁으면 넓은 쪽에 맞춰 겹침
            int right = sc.x - svc.bubbleRightEdge() - 2 * m, left = svc.bubbleLeftEdge() - 2 * m;
            boolean preferRight = svc.bubbleOnLeft();
            if (preferRight ? w <= right : w > left && right > left) lp.x = svc.bubbleRightEdge() + m;
            else if (w <= left) lp.x = svc.bubbleLeftEdge() - w - m;
            else lp.x = right >= left ? svc.bubbleRightEdge() + m : svc.bubbleLeftEdge() - w - m;
            lp.x = Math.max(m, Math.min(sc.x - w - m, lp.x));
        } else {
            w = sc.x - 2 * m;
            float frac = Prefs.panelSize == 0 ? 0.55f : Prefs.panelSize == 2 ? 0.85f : 0.7f;
            h = Math.min((int) (sc.y * frac), sc.y - bars[0] - bars[1] - Ui.rawDp(48));
            lp.x = m;
            // 버블 위/아래 중 넓은 쪽에 펼침. 너무 좁으면 그 공간에 맞게 줄이고, 그래도 좁으면 겹침
            // 창 좌표(버블 포함)는 상태바 아래에서 시작
            int top = m, bottom = sc.y - bars[0] - bars[1] - m;
            int bt = svc.bubbleTop();
            int above = bt - m - top, below = bottom - (bt + svc.bubblePx() + m);
            boolean useBelow = below >= above;
            int room = Math.max(above, below);
            if (room < h && room >= (int) (sc.y * 0.42f)) h = room;
            if (room >= h) lp.y = useBelow ? bt + svc.bubblePx() + m : bt - m - h;
            else lp.y = useBelow ? bottom - h : top;
            lp.y = Math.max(top, Math.min(bottom - h, lp.y));
        }
        lp.width = w; lp.height = h;
        widthDp = (int) (w / (Ui.density * Ui.scale));
        heightDp = (int) (h / (Ui.density * Ui.scale));
    }

    private void setFocusable(boolean f) {
        if (root == null || focusable == f) return;
        focusable = f;
        if (f) lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        else lp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        wm.updateViewLayout(root, lp);
    }

    // 키보드 닫기: 닫으라는 요청은 나중에 처리되는데, 그 전에 창을 「입력 안 받음」으로 바꾸면
    // 안드로이드가 「포커스 없는 창의 요청」이라며 무시해 키보드가 남는다. 그래서 닫은 뒤 조금 있다가 바꾼다.
    private final Runnable unfocus = () -> setFocusable(false);

    void hideKeyboard() {
        if (root == null) return;
        main.removeCallbacks(unfocus);
        InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
        View f = root.findFocus();
        imm.hideSoftInputFromWindow(f != null ? f.getWindowToken() : root.getWindowToken(), 0);
        if (Build.VERSION.SDK_INT >= 30 && root.getWindowInsetsController() != null)
            root.getWindowInsetsController().hide(android.view.WindowInsets.Type.ime());
        if (f != null) f.clearFocus();
        if (focusable) main.postDelayed(unfocus, 250);
    }

    /** 마지막으로 내용을 바꿨을 때의 화면 (다른 화면으로 넘어갈 때만 살짝 나타나게 — 같은 화면 안에서 고르기·검색은 그대로) */
    private String contentKey = "";

    private String contentKey() {
        String s = Prefs.screen;
        if ("list".equals(s)) return s + "|" + Prefs.mode;
        if ("detail".equals(s)) return s + "|" + Prefs.compId;
        if ("unit".equals(s)) return s + "|" + Prefs.unitPick;
        if (ItemAugFeature.ITEM.equals(s)) return s + "|" + ItemAugFeature.itemPick;
        if (ItemAugFeature.AUG.equals(s)) return s + "|" + ItemAugFeature.augPick;
        return s;
    }

    void setContent(View v) {
        root.removeAllViews();
        // 배경은 테마·불투명도가 같으면 다시 만들지 않음
        int bg = (Ui.BG & 0x00FFFFFF) | ((Prefs.opacity * 255 / 100) << 24);
        String bk = bg + "|" + Ui.LN + "|" + Ui.density + "|" + Ui.scale;
        if (!bk.equals(rootBgKey)) {
            root.setBackground(Ui.roundStroke(bg, Ui.LN, 14));
            root.setClipToOutline(true);
            rootBgKey = bk;
        }
        root.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        String k = contentKey();
        if (!k.equals(contentKey)) { contentKey = k; fadeIn(v); }
    }

    private String rootBgKey;

    /** 화면 전환: 내용만 130ms 동안 투명 → 보임 (패널 틀·배경은 그대로). 한 장으로 그려 두고 흐리게 하므로 가벼움 */
    void fadeIn(View v) {
        if (v == null) return;
        v.setAlpha(0f);
        v.animate().alpha(1f).setDuration(130).withLayer().start();
    }

    private void back() {
        if (focusable) { hideKeyboard(); return; }
        if ("list".equals(Prefs.screen)) {
            if (ItemAugFeature.listBackHere()) { if (RewardsFeature.ID.equals(Prefs.mode) && rewards.backPage()) return; itemAug.goBack(); return; } // 증강 상세 「보상표 보기」로 왔으면 증강 상세로 (12-28 사용자)
            svc.closePanel(); return;
        }
        if (NotesFeature.isScreen(Prefs.screen)) { Prefs.screen = NotesFeature.backTo(); render(); return; } // 업데이트 노트·주요 기능: 화면 ‹ 와 같은 곳(설정 또는 목록)으로 (12-28 사용자)
        itemAug.goBack(); // 쌓인 화면이 있으면 그리로, 없으면 목록
    }

    void render() {
        if (root == null || data == null) return;
        drawnKey = drawKey();
        // 키보드가 떠 있을 수 있는 건 입력 중(창이 입력을 받는 상태)일 때뿐: 아니면 키보드 닫기 요청(시스템 호출 2번)을 건너뜀
        if (focusable) hideKeyboard();
        // 검색칸 글자 바꿈 뒤 늦게 도는 목록 갱신·앞 화면의 목록 갱신은 버림 (새 화면이 필요하면 다시 정함)
        main.removeCallbacks(tierRun);
        tierRefresh = null;
        tierScroller = null;
        // 고른 랭크들을 합친 통계 적용 (랭크별 통계가 없는 데이터면 예전처럼 티어 하나). 같은 선택이면 아무것도 안 함
        data.applySelection(Prefs.rankSel, Prefs.rank);
        // 세트가 바뀌었으면 고정 조합·검색을 세트별로 나눔 (지난 세트 것은 보관)
        Prefs.seasonCheck(data.seasonSet);
        // 이번 데이터에 없는 시즌 기능 탭이 골라져 있으면 조합으로 돌림 (시즌이 바뀌어 콜라보가 빠진 경우 등)
        if (CollabFeature.ID.equals(Prefs.mode) && !CollabFeature.available(data)) Prefs.mode = "meta";
        if (RewardsFeature.ID.equals(Prefs.mode) && !RewardsFeature.available(data)) Prefs.mode = "meta";
        if (InfoFeature.ID.equals(Prefs.mode) && !InfoFeature.available(data)) Prefs.mode = "meta"; // info 칸이 없는 옛 데이터
        if (ChangesFeature.ID.equals(Prefs.mode) && !ChangesFeature.available(data)) Prefs.mode = "meta"; // delta 칸이 없는 옛 데이터
        if ("detail".equals(Prefs.screen) && Prefs.compId != null && data.byId.containsKey(Prefs.compId)) renderDetail();
        else if (ACAD_SCREEN.equals(Prefs.screen) && AcademyComps.bySlug(academySet(), Prefs.compId) != null) renderAcademyGuide(); // 짝 없는 TFT Academy 조합 (12-30 사용자)
        else if (CollabFeature.ID.equals(Prefs.screen) && collab.hasDetail()) collab.renderDetail();
        else if ("unit".equals(Prefs.screen) && Prefs.unitPick != null && data.units.containsKey(Prefs.unitPick)) renderUnit();
        else if (ItemAugFeature.ITEM.equals(Prefs.screen) && itemAug.hasItem()) itemAug.renderItem();
        else if (ItemAugFeature.AUG.equals(Prefs.screen) && itemAug.hasAug()) itemAug.renderAug();
        else if (AugPickFeature.ID.equals(Prefs.screen)) augPick.render();
        else if (CompAugFeature.ID.equals(Prefs.screen) && CompAugFeature.ready(data)) compAug.render();
        else if (DeckFinderFeature.ID.equals(Prefs.screen) && DeckFinderFeature.available(data)) deckFinder.render();
        else if (SmeechFeature.ID.equals(Prefs.screen) && SmeechFeature.available(data)) smeech.render();
        else if (LeaderboardFeature.DETAIL.equals(Prefs.screen) && LeaderboardFeature.pick != null) leaderboard.renderDetail();
        else if (NotesFeature.isScreen(Prefs.screen)) notes.render();
        else if ("settings".equals(Prefs.screen)) renderSettings();
        else { Prefs.screen = "list"; if (!ItemAugFeature.listBackHere()) ItemAugFeature.clearStack(); renderList(); } // 상세에서 건너뛴 탭이면 쌓인 것 지킴 (12-28 사용자)
    }

    // ================= 공통 =================

    View circleBtn(String s, View.OnClickListener l) {
        View t = Ui.circle(ctx, s);
        t.setOnClickListener(l);
        return t;
    }

    LinearLayout header() {
        LinearLayout h = Ui.row(ctx);
        h.setPadding(Ui.dp(10), Ui.dp(7), Ui.dp(8), Ui.dp(7));
        return h;
    }

    HorizontalScrollView hscroll(View v) {
        HorizontalScrollView s = new HorizontalScrollView(ctx);
        s.setHorizontalScrollBarEnabled(false);
        s.setOverScrollMode(View.OVER_SCROLL_NEVER);
        s.addView(v);
        return s;
    }

    private Set<String> starSet(Data.Comp c) { return new HashSet<>(Arrays.asList(c.stars)); }

    String unitName(String api) { Data.Unit u = data.units.get(api); return u == null ? api : u.name; }

    String itemName(String api) { Data.Item i = data.items.get(api); return i == null ? api : i.name; }

    /** 카드를 만들어 부모에 붙이고 돌려줌 */
    /** 공지·새 버전 띠: 왼쪽 호박색 막대 + 옅은 바탕. 눈에 띄지만 눈부시지 않게 */
    private View noticeBar(String tag, String text, Runnable onTap, Runnable onClose) {
        int amber = Ui.MID;
        LinearLayout nr = Ui.row(ctx);
        nr.setGravity(Gravity.CENTER_VERTICAL);
        nr.setBackground(Ui.round((amber & 0x00FFFFFF) | (Prefs.dark ? 0x24000000 : 0x1C000000), 8));
        View bar = new View(ctx);
        bar.setBackground(Ui.round(amber, 2));
        nr.addView(bar, Ui.margins(Ui.lp(Ui.dp(3), Ui.dp(18)), 8, 0, 8, 0));
        TextView tg = Ui.line(ctx, tag, 11.5f, amber, true);
        nr.addView(tg, Ui.margins(Ui.lp(-2, -2), 0, 0, 7, 0));
        TextView nt = Ui.text(ctx, text, 12, Ui.TX, false);
        nt.setPadding(0, Ui.dp(7), 0, Ui.dp(7));
        nr.addView(nt, Ui.lpw(0, -2, 1));
        if (onTap != null) {
            nr.setOnClickListener(x -> onTap.run());
            TextView go = Ui.line(ctx, "›", 16, Ui.TX3, false);
            go.setPadding(Ui.dp(6), 0, Ui.dp(onClose == null ? 10 : 2), 0);
            nr.addView(go);
        }
        if (onClose != null) {
            TextView nx = Ui.line(ctx, "닫기", 11.5f, Ui.TX3, false);
            nx.setPadding(Ui.dp(8), Ui.dp(7), Ui.dp(10), Ui.dp(7));
            nx.setOnClickListener(x -> onClose.run());
            nr.addView(nx);
        }
        return nr;
    }

    LinearLayout card(LinearLayout parent, String title, String hint) {
        LinearLayout c = Ui.card(ctx);
        if (title != null) c.addView(Ui.title(ctx, title, hint));
        parent.addView(c, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        return c;
    }

    LinearLayout bodyCol() {
        LinearLayout v = Ui.col(ctx);
        v.setPadding(Ui.dp(8), Ui.dp(8), Ui.dp(8), Ui.dp(4));
        return v;
    }

    TextView note(String s) {
        TextView t = Ui.text(ctx, s, 12, Ui.TX2, false);
        t.setLineSpacing(0, 1.2f);
        return t;
    }

    /** 2단 선택 카드 (레벨 탭 등): 큰 글씨 + 작은 설명, 선택되면 파란 테두리 */
    LinearLayout pickCard(String big, String small, boolean on, View.OnClickListener l) {
        LinearLayout c = Ui.col(ctx);
        c.setGravity(Gravity.CENTER);
        c.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(12), Ui.dp(6));
        c.setMinimumWidth(Ui.dp(58));
        c.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 10) : Ui.roundStroke(Ui.BG2, Ui.BG2, 10));
        TextView a = Ui.line(ctx, big, 13.5f, on ? Ui.AC : Ui.TX, true);
        a.setGravity(Gravity.CENTER);
        c.addView(a);
        if (small != null) {
            TextView b = Ui.line(ctx, small, 10.5f, on ? Ui.AC : Ui.TX3, false);
            b.setGravity(Gravity.CENTER);
            b.setPadding(0, Ui.dp(3), 0, 0);
            c.addView(b);
        }
        c.setOnClickListener(l);
        return c;
    }

    /** 활성 특성 칩 줄 */
    private View traitChips(String[] api, int[] lv) {
        LinearLayout tr = Ui.row(ctx);
        List<int[]> tl = new ArrayList<>();
        for (int i = 0; i < api.length; i++) {
            Data.Trait t = data.traits.get(api[i]);
            int l = lv[i];
            if (t == null || l < 1 || l > t.bp.length || t.bp[l - 1] <= 1) continue;
            tl.add(new int[]{i, t.st[l - 1], t.bp[l - 1]});
        }
        Collections.sort(tl, (a, b) -> b[1] != a[1] ? b[1] - a[1] : b[2] - a[2]);
        for (int[] x : tl) {
            Data.Trait t = data.traits.get(api[x[0]]);
            TextView tv = Ui.line(ctx, x[2] + " " + t.name, 12, 0xFF15161A, true);
            tv.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), Ui.dp(4));
            tv.setBackground(Ui.round(Ui.traitColor(x[1]), 6));
            tr.addView(tv, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        return hscroll(tr);
    }

    /**
     * 증강 칩 묶음: 칩 하나 = 작은 아이콘(등급 테두리) + 전체 이름(+ 통계 등급), 넘치면 줄바꿈 (Widgets.Flow).
     * 이름은 자르지 않고 아주 긴 것만 칩 안에서 두 줄. 누르면 증강 설명. 앱 자료에 없는 증강은 TFT Academy 번역 표의 한글 이름(없으면 영어)으로, 누르기 없음.
     * 조합 상세 선택지 탭 「추천 증강」· TFT Academy 화면 「추천 증강」· 프로 증강 & 팁 탭이 같이 씀 (12-30 사용자)
     * max > 0 이면 그만큼만 보이고 「더 보기 +n」 칩 (누르면 나머지를 그 자리에 펼침)
     */
    private View augChips(List<String> augs, int max) {
        Widgets.Flow f = new Widgets.Flow(ctx, 6, 6);
        List<View> chips = new ArrayList<>();
        for (String a : augs) {
            Data.Aug da = data.augs.get(a);
            String name = da != null ? da.name : data.academyKo.containsKey(a) ? data.academyKo.get(a) : a.replaceFirst("^[A-Z]+_", "");
            LinearLayout chip = Ui.row(ctx);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackground(Ui.round(Ui.BG2, 8));
            chip.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(9), Ui.dp(4));
            Widgets.IconRow ic = new Widgets.IconRow(ctx, 21, false);
            Widgets.IconRow.E e = new Widgets.IconRow.E();
            e.b = augIcon(a);
            e.label = name;
            e.border = da == null ? Ui.BG3 : rarityColor(da.rarity);
            ic.es.add(e);
            chip.addView(ic);
            TextView nm = Ui.text(ctx, name, 11.5f, Ui.TX, false);
            nm.setMaxLines(2);
            nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
            nm.setMaxWidth(Ui.dp(130)); // 좁은 화면에서도 한 줄에 칩 두 개쯤
            chip.addView(nm, Ui.margins(Ui.lp(-2, -2), 5, 0, 0, 0));
            if (da != null && da.tier != null && !da.tier.isEmpty()) chip.addView(Ui.line(ctx, da.tier, 11.5f, Ui.tierColor(da.tier), true), Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
            if (da != null) chip.setOnClickListener(x -> itemAug.openAug(a));
            chips.add(chip);
        }
        int show = max > 0 && chips.size() > max + 1 ? max : chips.size();
        for (int i = 0; i < show; i++) f.addView(chips.get(i));
        if (show < chips.size()) {
            TextView more = Ui.text(ctx, "더 보기 +" + (chips.size() - show), 11.5f, Ui.AC, true);
            more.setBackground(Ui.round(Ui.BG2, 8));
            more.setPadding(Ui.dp(9), Ui.dp(8), Ui.dp(9), Ui.dp(8));
            more.setOnClickListener(x -> { f.removeView(more); for (int i = show; i < chips.size(); i++) f.addView(chips.get(i)); });
            f.addView(more);
        }
        return f;
    }

    private View statCell(String big, String small, int color) {
        LinearLayout cell = Ui.col(ctx);
        cell.setGravity(Gravity.CENTER);
        cell.setBackground(Ui.round(Ui.BG2, 10));
        cell.setPadding(0, Ui.dp(7), 0, Ui.dp(7));
        TextView a1 = Ui.line(ctx, big, 15.5f, color, true), a2 = Ui.line(ctx, small, 10.5f, Ui.TX2, false);
        a1.setGravity(Gravity.CENTER); a2.setGravity(Gravity.CENTER);
        a2.setPadding(0, Ui.dp(3), 0, 0);
        cell.addView(a1); cell.addView(a2);
        return cell;
    }

    LinearLayout statStrip(String[][] cells, int[] colors) {
        LinearLayout grid = Ui.row(ctx);
        for (int i = 0; i < cells.length; i++)
            grid.addView(statCell(cells[i][0], cells[i][1], colors[i]), Ui.margins(Ui.lpw(0, -2, 1), 0, 0, i < cells.length - 1 ? 6 : 0, 0));
        return grid;
    }

    private Widgets.Board boardView(String[] units, Map<String, int[]> pos, Set<String> stars) {
        Widgets.Board b = new Widgets.Board(ctx);
        b.set(data, units, pos, stars);
        b.onUnit = u -> itemAug.openUnit(u); // 배치판 챔피언 누르면 챔피언 정보 (위 챔피언 줄과 같음, 12-29 사용자)
        return b;
    }

    // ================= 목록 화면 =================

    private static final class Entry { String kind, api, name, cho; }
    private List<Entry> dict;
    private EditText edit;
    private Widgets.Flow chipBox;
    private LinearLayout sugBox, recentBox;
    private TextView countLine;
    private ListView list;
    private final List<Data.Comp> shown = new ArrayList<>();
    private final List<Entry> sugs = new ArrayList<>();
    private int sel = 0;
    private CompAdapter adapter;

    private void buildDict() {
        if (dict != null) return;
        dict = new ArrayList<>();
        Set<String> seenNames = new HashSet<>();
        for (Data.Unit u : data.units.values()) add("유닛", u.api, u.name, seenNames);
        for (Data.Trait t : data.traits.values()) add("특성", t.api, t.name, seenNames);
        for (Data.Item i : data.items.values()) add("아이템", i.api, i.name, seenNames);
    }

    private void add(String k, String api, String name, Set<String> seen) {
        if (name == null || name.isEmpty() || !seen.add(k + name)) return;
        Entry e = new Entry(); e.kind = k; e.api = api; e.name = name; e.cho = Hangul.cho(name);
        dict.add(e);
    }

    /** 목록 탭: 조합 / 빌더 / (시즌 기능) / 유닛 / 아이템 / 증강 / (시즌 기능) */
    private List<String[]> modeTabs() {
        List<String[]> ms = new ArrayList<>();
        ms.add(new String[]{"meta", "조합"});
        ms.add(new String[]{BuilderFeature.ID, BuilderFeature.LABEL});
        if (CollabFeature.available(data)) ms.add(new String[]{CollabFeature.ID, CollabFeature.LABEL}); // 시즌 기능: 데이터에 있을 때만
        ms.add(new String[]{"units", "유닛"});
        ms.add(new String[]{"items", "아이템"});
        ms.add(new String[]{"augs", "증강"});
        if (ChangesFeature.available(data)) ms.add(new String[]{ChangesFeature.ID, ChangesFeature.LABEL}); // 어제 대비 변화 (data.json 에 delta 가 있을 때만)
        if (RewardsFeature.available(data)) ms.add(new String[]{RewardsFeature.ID, RewardsFeature.LABEL}); // 시즌 기능: 데이터에 있을 때만
        if (InfoFeature.available(data)) ms.add(new String[]{InfoFeature.ID, InfoFeature.LABEL}); // 늘 보임 (피해량·라운드·단축키는 앱 안 고정값, 나머지 묶음은 info 가 있을 때만 — 12-29 사용자)
        ms.add(new String[]{LeaderboardFeature.ID, RankerMine.tabLabel()}); // 인터넷으로 받는 순위표 (늘 보임, 내 아이디·즐겨찾기 새 판이 있으면 「순위 ●」)
        return ms;
    }

    /** 넓은 화면: 탭 전환을 머리줄에 넣음 */
    boolean roomy() { return widthDp >= 560 || (shortH() && widthDp >= 470); }

    /** 목록 탭 전환 */
    private View modeSwitch() {
        List<String[]> ms = modeTabs();
        LinearLayout seg = Ui.row(ctx);
        seg.setBackground(Ui.round(Ui.BG2, 10));
        seg.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(3), Ui.dp(3));
        // 칸마다 가장 긴 탭 이름이 들어가는 최소 폭을 줌: 자리가 넉넉하면 예전처럼 같은 폭으로 꽉 채우고,
        // 모자라면 (탭이 8개 이상이거나 글자를 크게 한 좁은 화면) 글자가 잘리지 않고 같은 모양 그대로 가로로 넘김
        int minW = 0;
        boolean inHeader = roomy(); // 가로 화면: 머리줄 안에서 탭이 다 보이게 칸을 글자 폭만큼만 (12-22, 순위·변화 탭이 가려졌음)
        if (!inHeader) for (String[] m : ms) minW = Math.max(minW, (int) Ui.line(ctx, m[1], 12.5f, Ui.TX, true).getPaint().measureText(m[1]));
        if (!inHeader) minW += Ui.dp(12);
        TextView onTab = null;
        for (String[] m : ms) {
            boolean on = m[0].equals(Prefs.mode);
            TextView t = Ui.line(ctx, m[1], 12.5f, on ? Ui.TX : Ui.TX2, on);
            t.setGravity(Gravity.CENTER);
            t.setPadding(Ui.dp(inHeader ? 7 : 4), Ui.dp(7), Ui.dp(inHeader ? 7 : 4), Ui.dp(7));
            t.setMinWidth(minW);
            if (on) t.setBackground(Ui.round(Ui.AC, 8));
            if (on) t.setTextColor(Ui.ON_AC);
            if (on) onTab = t;
            t.setOnClickListener(x -> { Prefs.mode = m[0]; Prefs.listPos = 0; Prefs.listTop = 0; Prefs.tierQuery = ""; render(); });
            seg.addView(t, Ui.lpw(-2, -2, 1));
        }
        HorizontalScrollView hs = hscroll(seg);
        hs.setFillViewport(true); // 자리가 남으면 칸을 늘려 꽉 채움
        TextView sel = onTab;
        if (sel != null) hs.post(() -> { if (sel.getRight() > hs.getWidth()) hs.scrollTo(sel.getLeft() - Ui.dp(24), 0); }); // 고른 탭이 가려졌으면 보이게
        return hs;
    }

    // ---- 조합 목록 필터 줄: 칩을 누르면 칩 모양과 목록만 바꿈 ----
    // 예전엔 리롤·정렬·상황별·고정됨 칩 하나에도 머리줄·탭·검색창·필터 줄·목록을 전부 새로 만듦

    private final List<TextView> filterChips = new ArrayList<>();
    private LinearLayout sortBox;
    private TextView situHelp, situQ;

    /** 지금 붙어 있는 화면이 조합 목록(초반 아님)이라 칩·목록만 바꿔도 되는지 */
    private boolean quickFilter() {
        return "list".equals(Prefs.screen) && "meta".equals(Prefs.mode) && list != null && list.getParent() != null
                && root != null && list.isAttachedToWindow() && earlyRefresh == null;
    }

    /** 「?」 단추 모양 (renderList 에서 만든 것과 같게) */
    private void styleSitu(TextView sq) {
        sq.setTextColor(showSituHelp ? Ui.ON_AC : Ui.TX2);
        sq.setBackground(Ui.round(showSituHelp ? Ui.AC : Ui.BG2, 14));
    }

    /** 정렬 단추 글자와 펼친 목록 (고른 것 ✓·파란 굵은 글씨) */
    private void drawSort(TextView sort, String[][] sorts) {
        String label = "평균 등수";
        for (String[] so : sorts) if (so[0].equals(Prefs.sort)) label = so[1];
        sort.setText("정렬: " + label + (sortOpen ? " ▴" : " ▾"));
        for (int i = 0; i < sortBox.getChildCount() && i < sorts.length; i++) {
            TextView o = (TextView) sortBox.getChildAt(i);
            boolean on = sorts[i][0].equals(Prefs.sort);
            o.setText((on ? "✓ " : "") + sorts[i][1]);
            o.setTextColor(on ? Ui.AC : Ui.TX);
            o.setTypeface(on ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT);
        }
        sortBox.setVisibility(sortOpen ? View.VISIBLE : View.GONE);
    }

    private void renderList() {
        buildDict();
        LinearLayout v = Ui.col(ctx);

        // 머리줄: 이름 + 패치/갱신일
        LinearLayout h = header();
        LinearLayout tt = Ui.col(ctx);
        tt.addView(Ui.line(ctx, "MyTFT", 16, Ui.TX, true));
        boolean roomy = roomy();
        // 판 수: 고른 랭크·기간의 전체 판 수 (탭마다 같은 값, 「48만 판」처럼 짧게).
        // 좁은 화면에서는 한 줄 안에 판 수까지 보이게 날짜를 「12-18 15:44」로 줄임
        String when = roomy || data.date.length() < 10 ? data.dateTime() : data.date.substring(5) + (data.time == null || data.time.isEmpty() ? "" : " " + data.time);
        String sub = (data.patch.isEmpty() ? "" : data.patch + " 패치 · ") + when + " 갱신 · " + gameCount(data.selCount()) + " 판";
        TextView st = Ui.line(ctx, sub, 11.5f, Ui.TX2, false);
        st.setPadding(0, Ui.dp(3), 0, 0);
        tt.addView(st);
        if (roomy && shortH()) st.setVisibility(View.GONE); // 낮은 화면: 패치·갱신일은 설정에서
        h.addView(tt, roomy ? Ui.lp(-2, -2) : Ui.lpw(0, -2, 1));
        // 넓으면 전환 버튼을 머리줄에 넣어 세로 공간을 아낌
        if (roomy) h.addView(modeSwitch(), Ui.margins(Ui.lpw(0, -2, 1), 12, 0, 8, 0));
        // 랭크·기간 고르기 (랭크별 통계 / 기간별 통계가 있는 데이터일 때만): 모든 탭에 같이 적용. 둘 다 같은 고르기 판을 엶
        boolean periodsOn = periodsOn();
        String arrow = rankOpen ? " ▴" : " ▾";
        if (periodLoading > 0) {
            TextView lb = Ui.button(ctx, periodLoading + "일 통계 불러오는 중…");
            lb.setEnabled(false);
            h.addView(lb, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
        } else if (data.multiRank() && periodsOn && roomy) {
            // 가로(넓은) 화면: 「마스터+ · 3일 ▾」는 모든 탭에서 같은 자리(MyTFT 아래 작은 단추) — 탭마다 자리가 다르면 찾기 어려움(12-22) — 머리줄 오른쪽에 있으면 탭 끝(변화·순위)이 가려짐(12-22)
            TextView rb = Ui.line(ctx, data.selLabel() + " · " + data.days + "일" + arrow, 11.5f, Ui.TX, true);
            rb.setPadding(Ui.dp(7), Ui.dp(1), Ui.dp(7), Ui.dp(1)); // 머리줄 높이(탭 줄)를 넘지 않게 얇게
            rb.setBackground(Ui.round(Ui.BG2, 6));
            rb.setOnClickListener(x -> toggleRankPicker());
            tt.addView(rb, Ui.margins(Ui.lp(-2, -2), 0, 2, 0, 0));
        } else if (data.multiRank() && periodsOn && widthDp < 460) {
            // 좁은 화면·탭 전환이 머리줄에 들어가는 넓은 화면: 단추 하나로 합침 「에메랄드+ · 3일 ▾」 (같은 고르기 판)
            TextView rb = Ui.button(ctx, data.selLabel() + " · " + data.days + "일" + arrow);
            rb.setOnClickListener(x -> toggleRankPicker());
            h.addView(rb, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
        } else {
            if (data.multiRank()) {
                TextView rb = Ui.button(ctx, "랭크: " + data.selLabel() + arrow);
                rb.setOnClickListener(x -> toggleRankPicker());
                h.addView(rb, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
            }
            if (periodsOn) {
                TextView pb = Ui.button(ctx, "기간: " + data.days + "일" + arrow);
                pb.setOnClickListener(x -> toggleRankPicker());
                h.addView(pb, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
            }
        }
        h.addView(circleBtn("⚙", x -> { Prefs.screen = "settings"; render(); }), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 6, 0));
        h.addView(circleBtn("✕", x -> svc.closePanel()));
        v.addView(h);

        if (!roomy) {
            LinearLayout mw = Ui.col(ctx);
            mw.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(8));
            mw.addView(modeSwitch());
            v.addView(mw);
        }
        if (rankOpen && (data.multiRank() || periodsOn)) v.addView(rankPicker(), Ui.margins(Ui.lp(-1, -2), 10, 0, 10, 8));

        // 새 버전 알림 / 공지 (하루 한 번 받아 오는 작은 파일에 들어 있음)
        android.content.SharedPreferences usp = Updater.sp(ctx);
        long myCode = Updater.myVersionCode(ctx);
        if (usp.getLong("appCode", 0) > myCode && !usp.getString("appUrl", "").isEmpty()) {
            String url = usp.getString("appUrl", "");
            String notes = usp.getString("appNotes", "");
            boolean ready = UpdateInstaller.readyCode(ctx) >= usp.getLong("appCode", 0); // 이미 받아 둠 → 누르면 바로 설치
            v.addView(noticeBar("새 버전", (notes.isEmpty() ? "업데이트가 나왔습니다" : notes) + (ready ? " · 눌러서 설치" : " · 눌러서 받기"),
                    () -> { UpdateInstaller.installNow(ctx, url); svc.closePanel(); }, null),
                    Ui.margins(Ui.lp(-1, -2), 10, 0, 10, 6));
        }
        String nid = usp.getString("noticeId", "");
        if (!nid.isEmpty() && !nid.equals(usp.getString("noticeSeen", ""))) {
            String nurl = usp.getString("noticeUrl", "");
            v.addView(noticeBar("공지", usp.getString("noticeText", ""), nurl.isEmpty() ? null : () -> openUrl(nurl),
                    () -> { usp.edit().putString("noticeSeen", nid).apply(); render(); }), Ui.margins(Ui.lp(-1, -2), 10, 0, 10, 6));
        }
        // 새 세트 시작 알림 (세트가 바뀐 뒤 한 번, 닫으면 사라짐)
        if (data.seasonSet > 0 && Prefs.seasonNote() == data.seasonSet) {
            String sn = "세트 " + data.seasonSet + " 시작";
            if (data.seasonFrom >= 0 && (data.seasonHidden.length > 0 || data.seasonFeatures.isEmpty())) sn += " — 시즌 전용 탭은 준비 중";
            if (data.seasonSys > 0) sn += " · 새 시스템 " + data.seasonSys + "개 확인 중";
            v.addView(noticeBar("새 시즌", sn, null, () -> { Prefs.clearSeasonNote(); render(); }), Ui.margins(Ui.lp(-1, -2), 10, 0, 10, 6));
        }
        if (Prefs.banner != null) {
            TextView bn = Ui.line(ctx, "✓ " + Prefs.banner, 12, Ui.GOOD, true);
            bn.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), Ui.dp(6));
            bn.setBackground(Ui.round((Ui.GOOD & 0x00FFFFFF) | 0x22000000, 8));
            bn.setOnClickListener(x -> { Prefs.banner = null; render(); });
            v.addView(bn, Ui.margins(Ui.lp(-1, -2), 10, 0, 10, 6));
        }
        if (data.loadError != null) { // 데이터를 못 읽었음 (빈 목록): 안내 + 눌러서 다시 읽기
            TextView er = Ui.line(ctx, "! " + data.loadError, 12, Ui.BAD, true);
            er.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), Ui.dp(6));
            er.setBackground(Ui.round((Ui.BAD & 0x00FFFFFF) | 0x22000000, 8));
            er.setOnClickListener(x -> { Data.reset(); setContent(Ui.text(ctx, "  데이터 불러오는 중...", 13, Ui.TX2, false)); reloadData(); });
            v.addView(er, Ui.margins(Ui.lp(-1, -2), 10, 0, 10, 6));
        }
        View wn = notes.whatsNewCard(); // 새 판을 받은 뒤 처음 한 번만
        if (wn != null) v.addView(wn, Ui.margins(Ui.lp(-1, -2), 10, 0, 10, 6));
        if (BuilderFeature.ID.equals(Prefs.mode)) { builder.renderList(v); return; }
        if (CollabFeature.ID.equals(Prefs.mode)) { collab.renderList(v); return; }
        if ("items".equals(Prefs.mode)) { renderItemTiers(v); return; }
        if ("units".equals(Prefs.mode)) { renderUnits(v); return; }
        if ("augs".equals(Prefs.mode)) { renderAugTiers(v); return; }
        if (RewardsFeature.ID.equals(Prefs.mode)) { rewards.renderList(v); return; }
        if (InfoFeature.ID.equals(Prefs.mode)) { info.renderList(v); return; }
        if (ChangesFeature.ID.equals(Prefs.mode)) { changes.renderList(v); return; }
        if (LeaderboardFeature.ID.equals(Prefs.mode)) { leaderboard.renderList(v); return; }
        if (acadMode) { renderAcademyList(v); return; } // 「TFT Academy」를 고른 조합 목록 (12-30 사용자)

        // 검색창
        LinearLayout sb = Ui.row(ctx);
        sb.setBackground(Ui.round(Ui.BG2, 10));
        sb.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(4), Ui.dp(4));
        sb.setMinimumHeight(Ui.dp(38));
        chipBox = new Widgets.Flow(ctx, 5, 5);
        edit = new EditText(ctx);
        edit.setSingleLine(true);
        edit.setBackground(null);
        edit.setPadding(0, Ui.dp(4), 0, Ui.dp(4));
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14 * Ui.scale);
        edit.setTextColor(Ui.TX);
        edit.setHintTextColor(Ui.TX3);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        edit.setMinWidth(Ui.dp(120));
        edit.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        edit.setOnTouchListener((x, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_UP) startTyping();
            return false;
        });
        edit.setOnEditorActionListener((x, a, e) -> {
            if (a == EditorInfo.IME_ACTION_DONE || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER && e.getAction() == KeyEvent.ACTION_DOWN)) {
                if (!sugs.isEmpty()) pick(sugs.get(Math.min(sel, sugs.size() - 1)));
                hideKeyboard(); // 완료 = 추천을 넣고 키보드도 닫음
                return true;
            }
            return false;
        });
        edit.setOnKeyListener((x, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DEL && edit.getText().length() == 0 && !Prefs.chips.isEmpty()) {
                Prefs.chips.remove(Prefs.chips.size() - 1); refreshChips(); refreshList(); return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_DOWN && !sugs.isEmpty()) { sel = (sel + 1) % sugs.size(); drawSugs(); return true; }
            if (code == KeyEvent.KEYCODE_DPAD_UP && !sugs.isEmpty()) { sel = (sel - 1 + sugs.size()) % sugs.size(); drawSugs(); return true; }
            return false;
        });
        edit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { suggest(s.toString()); }
        });
        TextView mag = Ui.line(ctx, "🔍", 13, Ui.TX2, false);
        mag.setPadding(0, 0, Ui.dp(8), 0);
        sb.addView(mag);
        sb.addView(chipBox, Ui.lpw(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView clr = Ui.line(ctx, "지우기", 12, Ui.TX2, false);
        clr.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(8), Ui.dp(6));
        clr.setOnClickListener(x -> { Prefs.chips.clear(); edit.setText(""); refreshChips(); refreshList(); });
        sb.addView(clr);
        sb.setOnClickListener(x -> startTyping());
        mag.setOnClickListener(x -> startTyping());
        LinearLayout sbWrap = shortH() ? Ui.row(ctx) : Ui.col(ctx);
        sbWrap.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(6));
        sbWrap.setGravity(Gravity.CENTER_VERTICAL);
        sbWrap.addView(sb, shortH() ? Ui.lpw(0, -2, 1) : Ui.lp(-1, -2));
        // 낮은 화면: 통계 티어는 검색창 옆 버튼 하나로 (누를 때마다 다음 티어)
        if (shortH() && !data.multiRank() && data.ranks.size() > 1) {
            List<String> rks = new ArrayList<>(data.ranks.keySet());
            String cur = data.ranks.containsKey(Prefs.rank) ? Prefs.rank : data.rank;
            TextView rb = Ui.button(ctx, "통계: " + Data.rankName(cur) + " ⇅");
            rb.setOnClickListener(x -> { Prefs.rank = rks.get((rks.indexOf(cur) + 1) % rks.size()); Prefs.listPos = 0; Prefs.listTop = 0; Prefs.save(); render(); });
            sbWrap.addView(rb, Ui.margins(Ui.lp(-2, -2), 8, 0, 0, 0));
        }
        v.addView(sbWrap);

        sugBox = Ui.col(ctx);
        sugBox.setBackground(Ui.roundStroke(Ui.POP, Ui.LN, 10));
        sugBox.setVisibility(View.GONE);
        v.addView(sugBox, Ui.margins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 10, 0, 10, 6));

        recentBox = Ui.row(ctx);
        recentBox.setVisibility(View.GONE);
        v.addView(recentBox, Ui.margins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 10, 0, 10, 6));

        // 필터 줄
        LinearLayout fr = Ui.row(ctx);
        fr.setPadding(Ui.dp(10), 0, Ui.dp(10), 0);
        boolean earlyOn = !data.earlyStages.isEmpty();
        if ("early".equals(Prefs.filter) && !earlyOn) Prefs.filter = "all";
        boolean earlyMode = "early".equals(Prefs.filter);
        earlyRefresh = null;
        filterChips.clear();
        fr.addView(srcSwitch(false), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0)); // 「통계 / TFT Academy」 (12-30 사용자)
        View srcSep = new View(ctx); srcSep.setBackgroundColor(Ui.LN);
        fr.addView(srcSep, Ui.margins(Ui.lp(Math.max(1, Ui.dp(1)), Ui.dp(20)), 4, 0, 9, 0));
        String[][] fs = earlyOn ? new String[][]{{"all", "전체"}, {"reroll", "리롤"}, {"fast", "빠른 레벨업"}, {"early", "초반"}, {"pinned", "📌 고정됨"}}
                : new String[][]{{"all", "전체"}, {"reroll", "리롤"}, {"fast", "빠른 레벨업"}, {"pinned", "📌 고정됨"}};
        for (String[] f : fs) {
            TextView c = Ui.chip(ctx, f[1], f[0].equals(Prefs.filter));
            filterChips.add(c);
            c.setOnClickListener(x -> {
                boolean wasEarly = "early".equals(Prefs.filter);
                Prefs.filter = f[0]; Prefs.listPos = 0; Prefs.listTop = 0;
                // 「초반」으로 들어가거나 나올 때는 줄 모양(단계 칩·목록 종류)이 달라져 전부 다시 그림
                if (wasEarly || "early".equals(f[0]) || !quickFilter()) { render(); return; }
                for (int i = 0; i < fs.length; i++) Ui.chipStyle(filterChips.get(i), fs[i][1], fs[i][0].equals(Prefs.filter));
                refreshList();
                list.setSelectionFromTop(Prefs.listPos, Prefs.listTop);
            });
            fr.addView(c, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        View sep = new View(ctx); sep.setBackgroundColor(Ui.LN);
        fr.addView(sep, Ui.margins(Ui.lp(Math.max(1, Ui.dp(1)), Ui.dp(20)), 4, 0, 9, 0));
        if (earlyMode) {
            // 초반: 상황별·정렬 대신 단계 고르기
            for (int stg : data.earlyStages.keySet()) {
                TextView c = Ui.chip(ctx, stg + "단계", stg == earlyStage());
                c.setOnClickListener(x -> { earlyStageSel = stg; render(); });
                fr.addView(c, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
            }
        }
        TextView situ = Ui.chip(ctx, (Prefs.situ ? "☑ " : "☐ ") + "상황별 조합", Prefs.situ);
        situ.setOnClickListener(x -> {
            Prefs.situ = !Prefs.situ; Prefs.save();
            if (!quickFilter()) { render(); return; }
            Ui.chipStyle(situ, (Prefs.situ ? "☑ " : "☐ ") + "상황별 조합", Prefs.situ);
            refreshList();
            list.setSelectionFromTop(Prefs.listPos, Prefs.listTop); // 예전과 같이 저장된 위치 그대로
        });
        if (!earlyMode) fr.addView(situ, Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
        TextView sq = Ui.line(ctx, "?", 12, showSituHelp ? Ui.ON_AC : Ui.TX2, true);
        sq.setGravity(Gravity.CENTER);
        sq.setBackground(Ui.round(showSituHelp ? Ui.AC : Ui.BG2, 14));
        sq.setOnClickListener(x -> {
            showSituHelp = !showSituHelp;
            if (situHelp == null || !quickFilter()) { render(); return; }
            styleSitu(sq);
            situHelp.setVisibility(showSituHelp ? View.VISIBLE : View.GONE);
        });
        situQ = sq;
        if (!earlyMode) fr.addView(sq, Ui.margins(Ui.lp(Ui.dp(26), Ui.dp(26)), 0, 0, 8, 0));
        // 상승세: 날짜별 추세가 있는 데이터일 때만
        boolean riseOn = false;
        for (Data.Comp c : data.comps) if (!Float.isNaN(c.rise)) { riseOn = true; break; }
        String[][] sorts = riseOn ? new String[][]{{"avg", "평균 등수"}, {"pick", "픽률"}, {"win", "승률"}, {"top4", "순방률"}, {"rise", "상승세"}}
                : new String[][]{{"avg", "평균 등수"}, {"pick", "픽률"}, {"win", "승률"}, {"top4", "순방률"}};
        String sortLabel = "평균 등수";
        for (String[] s : sorts) if (s[0].equals(Prefs.sort)) sortLabel = s[1];
        // 정렬: 누를 때마다 바뀌는 대신 랭크 단추처럼 「▾」로 펼쳐 고르기
        TextView sort = Ui.button(ctx, "정렬: " + sortLabel + (sortOpen ? " ▴" : " ▾"));
        sort.setOnClickListener(x -> {
            sortOpen = !sortOpen;
            if (sortBox == null || !quickFilter()) { render(); return; }
            drawSort(sort, sorts);
        });
        if (!earlyMode) fr.addView(sort);
        // 통계 티어 고르기 (티어별 통계가 있는 데이터일 때만). 낮은 화면에서는 필터 줄에 이어 붙임
        if (!data.multiRank() && data.ranks.size() > 1 && !shortH()) {
            LinearLayout rr = Ui.row(ctx);
            rr.setPadding(Ui.dp(10), 0, Ui.dp(10), 0);
            rr.setGravity(Gravity.CENTER_VERTICAL);
            rr.addView(Ui.line(ctx, "통계", 12, Ui.TX2, true), Ui.margins(Ui.lp(-2, -2), 2, 0, 8, 0));
            String cur = data.ranks.containsKey(Prefs.rank) ? Prefs.rank : data.rank;
            for (String r : data.ranks.keySet()) {
                TextView c = Ui.chip(ctx, Data.rankName(r), r.equals(cur));
                c.setOnClickListener(x -> { Prefs.rank = r; Prefs.listPos = 0; Prefs.listTop = 0; Prefs.save(); render(); });
                rr.addView(c, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
            }
            v.addView(hscroll(fr));
            v.addView(hscroll(rr), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        } else v.addView(hscroll(fr));
        sortBox = null; situHelp = null;
        if (!earlyMode) {
            // 펼친 정렬 목록: 검색 추천 상자와 같은 모양, 고른 것은 파란 글씨. 늘 만들어 두고 닫혀 있으면 숨김 (펼치기·고르기 때 화면 전체를 다시 안 만듦)
            LinearLayout box = Ui.col(ctx);
            box.setBackground(Ui.roundStroke(Ui.POP, Ui.LN, 10));
            for (String[] so : sorts) {
                boolean on = so[0].equals(Prefs.sort);
                TextView o = Ui.line(ctx, (on ? "✓ " : "") + so[1], 13, on ? Ui.AC : Ui.TX, on);
                o.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(10));
                o.setOnClickListener(x -> {
                    Prefs.sort = so[0]; sortOpen = false; Prefs.listPos = 0; Prefs.listTop = 0; Prefs.save();
                    if (!quickFilter()) { render(); return; }
                    drawSort(sort, sorts);
                    refreshList();
                    list.setSelectionFromTop(Prefs.listPos, Prefs.listTop);
                });
                box.addView(o);
            }
            box.setVisibility(sortOpen ? View.VISIBLE : View.GONE);
            v.addView(box, Ui.margins(Ui.lp(-1, -2), 10, 6, 10, 0));
            sortBox = box;
        }

        {
            TextView help = Ui.text(ctx, "상황별 조합: 특정 증강·상징·아이템이 나왔을 때만 노려 볼 만한 조합입니다.\n체크를 끄면 언제든 쓰기 좋은 기본 조합만 보입니다.", 12, Ui.TX2, false);
            help.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(12), Ui.dp(8));
            help.setBackground(Ui.round(Ui.BG2, 8));
            help.setOnClickListener(x -> {
                showSituHelp = false;
                if (!quickFilter()) { render(); return; }
                help.setVisibility(View.GONE);
                if (situQ != null) styleSitu(situQ);
            });
            help.setVisibility(showSituHelp ? View.VISIBLE : View.GONE);
            v.addView(help, Ui.margins(Ui.lp(-1, -2), 10, 6, 10, 0));
            situHelp = help;
        }

        // 조건 검색 결과 안내 (조건 칩이 있을 때만 보임 — 평소 「N개 조합 · 판 수」 줄은 없앰, 판 수는 머리줄에)
        countLine = Ui.line(ctx, "", 11.5f, Ui.TX3, false);
        countLine.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(12), Ui.dp(4));
        countLine.setVisibility(View.GONE);
        if (!shortH()) v.addView(countLine); // 낮은 화면에서는 목록 머리에 넣어 함께 스크롤
        if (earlyMode) { renderEarly(v); return; }

        list = new ListView(ctx);
        list.setDivider(null);
        list.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setVerticalScrollBarEnabled(true);
        list.setPadding(Ui.dp(8), 0, Ui.dp(8), Ui.dp(8));
        list.setClipToPadding(false);
        adapter = new CompAdapter();
        if (shortH()) {
            // 목록 머리는 숨겨도 자리를 차지하므로 틀(FrameLayout)에 넣어 안의 글만 숨김 → 빈 여백 없음
            countLine.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(4), Ui.dp(4));
            FrameLayout hw = new FrameLayout(ctx);
            hw.addView(countLine);
            list.addHeaderView(hw, null, false);
        }
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, x, pos, id) -> { int i = pos - list.getHeaderViewsCount(); if (i >= 0 && i < shown.size()) openComp(shown.get(i).id); });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView a, int s) {}
            public void onScroll(AbsListView a, int first, int vis, int total) {
                if (vis > 0) { Prefs.listPos = first; View c0 = a.getChildAt(0); Prefs.listTop = c0 == null ? 0 : c0.getTop(); }
            }
        });
        // 필터 줄과 목록 사이 간격(검색창↔필터 줄과 같은 6)은 안쪽 여백이 아니라 바깥 여백으로: 내려도 그대로
        v.addView(list, Ui.margins(Ui.lpw(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1), 0, 6, 0, 0));
        setContent(v);
        refreshChips();
        refreshList();
        list.setSelectionFromTop(Prefs.listPos, Prefs.listTop);
    }

    // ================= 초반 조합 (조합 탭 필터 줄 「초반」 칩) =================

    /** 초반 화면일 때 목록 대신 다시 그리는 일 (검색 조건이 바뀌면 refreshList 가 이걸 부름). 다른 화면이면 null */
    private Runnable earlyRefresh;
    private int earlyStageSel = 2;
    private int earlyStage() { return data.earlyStages.containsKey(earlyStageSel) ? earlyStageSel : data.earlyStages.firstKey(); }

    private void renderEarly(LinearLayout v) {
        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = Ui.col(ctx);
        body.setPadding(Ui.dp(8), 0, Ui.dp(8), Ui.dp(8));
        sv.addView(body);
        earlyRefresh = () -> {
            body.removeAllViews();
            if (shortH()) body.addView(countLine); // 낮은 화면: 조건 안내도 같이 스크롤
            int stg = earlyStage();
            Data.EarlyStage es = data.earlyStages.get(stg);
            Set<String> want = chipUnits();
            List<Data.EarlyBoard> rows = new ArrayList<>();
            for (Data.EarlyBoard b : es.c) if (Arrays.asList(b.u).containsAll(want)) rows.add(b);
            countLine.setVisibility(Prefs.chips.isEmpty() ? View.GONE : View.VISIBLE);
            if (!Prefs.chips.isEmpty()) countLine.setText("유닛 " + want.size() + "명을 모두 포함하는 초반 보드 " + rows.size() + "개"
                    + (Prefs.chips.size() > want.size() ? " · 특성·아이템 조건은 초반 보드에 적용되지 않습니다" : ""));
            TextView nt = note(stg + "단계에 많이 쓰는 보드 · 큰 숫자 = 그 보드로 시작한 판의 최종 평균 등수 · 교전 승률·남은 체력 = " + stg + "단계 교전 기준"
                    + (data.earlyAt.isEmpty() ? "" : " · " + data.earlyAt + " 집계"));
            nt.setPadding(Ui.dp(4), Ui.dp(2), Ui.dp(4), Ui.dp(8));
            body.addView(nt);
            // 숫자 색: 이 단계 보드들 가운데 상위 1/3 초록 · 중간 노랑 · 하위 1/3 빨강 (조합 목록 숫자와 같은 규칙)
            int n = es.c.length;
            float[] w = new float[n], hp = new float[n], sh = new float[n];
            for (int i = 0; i < n; i++) { w[i] = es.c[i].w; hp[i] = es.c[i].hp; sh[i] = share(es.c[i], es); }
            float[] cw = cutsOf(w), ch = cutsOf(hp), cs = cutsOf(sh);
            for (Data.EarlyBoard b : rows) body.addView(earlyRow(b, share(b, es), cw, ch, cs));
            if (rows.isEmpty()) body.addView(note("조건에 맞는 초반 보드가 없습니다."));
        };
        v.addView(sv, Ui.margins(Ui.lpw(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1), 0, 6, 0, 0));
        setContent(v);
        refreshChips();
        earlyRefresh.run();
    }

    /** 그 단계 교전 가운데 이 보드의 비중 */
    private static float share(Data.EarlyBoard b, Data.EarlyStage es) { return es.g > 0 ? b.n / (float) es.g : 0; }

    /** 초반 보드 한 장 (조합 목록 카드와 같은 모양): 초상화(누르면 유닛 화면) | 최종 평균 등수, 아래 교전 승률·남은 체력·비중 */
    private View earlyRow(Data.EarlyBoard b, float share, float[] cw, float[] ch, float[] cs) {
        LinearLayout cardV = Ui.col(ctx);
        cardV.setBackground(Ui.round(Ui.CARD, 12));
        cardV.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(10), Ui.dp(8));
        LinearLayout top = Ui.row(ctx);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Widgets.IconRow ic = new Widgets.IconRow(ctx, 36, false);
        ic.oneLine = true;
        ic.smallNames = true;
        for (int i = 0; i < b.u.length; i++) {
            Widgets.IconRow.E e = Widgets.unitEntry(data, b.u[i], null, null, null);
            if (i < b.s.length && b.s[i] >= 2) e.stars = b.s[i]; // 이 보드에서 가장 많이 쓴 별
            ic.es.add(e);
        }
        ic.tap = itemAug.nav;
        top.addView(ic, Ui.lpw(0, -2, 1));
        LinearLayout st = Ui.col(ctx);
        st.setGravity(Gravity.END);
        TextView big = Ui.line(ctx, Ui.f2(b.avg), 18, Ui.avgColor(b.avg), true);
        big.setGravity(Gravity.END);
        st.addView(big);
        TextView bs = Ui.line(ctx, "최종 평균 등수", 10, Ui.TX3, false);
        bs.setGravity(Gravity.END);
        bs.setPadding(0, Ui.dp(2), 0, 0);
        st.addView(bs);
        top.addView(st, Ui.margins(Ui.lp(-2, -2), 8, 0, 0, 0));
        cardV.addView(top);
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        statPart(sb, "교전 승률 ", Ui.pct(b.w), cutColor(cw, b.w));
        sb.append(" · ");
        statPart(sb, "남은 체력 ", String.format(Locale.ROOT, "%.1f", b.hp), cutColor(ch, b.hp));
        sb.append(" · ");
        statPart(sb, "비중 ", Ui.pct(share), cutColor(cs, share));
        sb.append(String.format(Locale.ROOT, " · %,d교전", b.n));
        TextView stat = Ui.text(ctx, sb, 11, Ui.TX2, false);
        stat.setPadding(0, Ui.dp(6), 0, 0);
        cardV.addView(stat);
        FrameLayout wrap = new FrameLayout(ctx);
        wrap.setPadding(0, 0, 0, Ui.dp(8));
        wrap.addView(cardV);
        return wrap;
    }

    /** 이 검색칸으로 입력 시작 (한 화면에 검색칸이 여럿일 때) */
    void startTyping(EditText e) { edit = e; startTyping(); }

    private void startTyping() {
        main.removeCallbacks(unfocus);
        setFocusable(true);
        main.post(() -> {
            if (edit == null) return;
            edit.requestFocus();
            showIme(edit, 0);
            showRecent();
        });
    }

    /** 키보드 띄우기: 패널 창이 막 「입력 가능」으로 바뀐 직후엔 창 포커스가 아직 없어 키보드 요청이 무시됨
     *  (그래서 한 번 눌러선 안 뜨고 두 번째에 뜨던 것) → 창 포커스가 올 때까지 잠깐씩 기다렸다가 띄움 */
    private void showIme(EditText e, int tries) {
        if (e != edit) return;
        if (!e.hasWindowFocus() && tries < 12) { main.postDelayed(() -> showIme(e, tries + 1), 40); return; }
        if (!e.isFocused()) e.requestFocus();
        InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.showSoftInput(e, InputMethodManager.SHOW_IMPLICIT);
        if (android.os.Build.VERSION.SDK_INT >= 30 && e.getWindowInsetsController() != null) e.getWindowInsetsController().show(android.view.WindowInsets.Type.ime());
    }

    private void showRecent() {
        if (recentBox == null) return;
        recentBox.removeAllViews();
        boolean show = edit.getText().length() == 0 && !Prefs.recent.isEmpty();
        if (show) {
            recentBox.addView(Ui.line(ctx, "최근  ", 12, Ui.TX3, false));
            LinearLayout r = Ui.row(ctx);
            for (String s : Prefs.recent) {
                String[] p = s.split("\\|", 3);
                if (p.length < 3) continue;
                Prefs.Chip c = new Prefs.Chip(p[0], p[1], p[2]);
                if (Prefs.chips.contains(c)) continue;
                // 칩 모양 그대로 + 오른쪽 ✕ (이름 누르면 검색에 넣고, ✕ 누르면 최근에서만 지움)
                LinearLayout pill = Ui.row(ctx);
                pill.setGravity(Gravity.CENTER_VERTICAL);
                pill.setBackground(Ui.roundStroke(Ui.BG2, Ui.BG2, 16));
                TextView t = Ui.line(ctx, c.label, 12.5f, Ui.TX2, false);
                t.setPadding(Ui.dp(11), Ui.dp(5), Ui.dp(4), Ui.dp(5));
                t.setOnClickListener(x -> addChip(c));
                TextView del = Ui.line(ctx, "✕", 11, Ui.TX3, false);
                del.setPadding(Ui.dp(4), Ui.dp(5), Ui.dp(9), Ui.dp(5));
                del.setOnClickListener(x -> { Prefs.recent.remove(s); Prefs.save(); showRecent(); });
                pill.addView(t);
                pill.addView(del);
                r.addView(pill, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
            }
            TextView all = Ui.line(ctx, "모두 지우기", 12, Ui.TX3, false);
            all.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(6), Ui.dp(5));
            all.setOnClickListener(x -> { Prefs.recent.clear(); Prefs.save(); showRecent(); });
            r.addView(all);
            recentBox.addView(hscroll(r));
        }
        recentBox.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void suggest(String q) {
        q = q.trim();
        sugs.clear(); sel = 0;
        if (!q.isEmpty()) {
            boolean ci = Hangul.isCho(q);
            String qn = q.replace(" ", "").toLowerCase(Locale.ROOT);
            List<Object[]> hits = new ArrayList<>();
            for (Entry e : dict) {
                boolean dup = false;
                for (Prefs.Chip c : Prefs.chips) if (c.kind.equals(e.kind) && c.api.equals(e.api)) dup = true;
                if (dup) continue;
                String hay = ci ? e.cho : e.name.replace(" ", "").toLowerCase(Locale.ROOT);
                int idx = hay.indexOf(ci ? q : qn);
                if (idx < 0) continue;
                int kindRank = "유닛".equals(e.kind) ? 0 : "특성".equals(e.kind) ? 1 : 2;
                hits.add(new Object[]{e, idx * 10 + kindRank, e.name.length()});
            }
            Collections.sort(hits, (a, b) -> (int) a[1] != (int) b[1] ? (int) a[1] - (int) b[1] : (int) a[2] - (int) b[2]);
            for (int i = 0; i < Math.min(6, hits.size()); i++) sugs.add((Entry) hits.get(i)[0]);
            Entry custom = new Entry(); custom.kind = "사용자 지정"; custom.api = q; custom.name = q;
            sugs.add(custom);
        }
        drawSugs();
        showRecent();
    }

    private void drawSugs() {
        sugBox.removeAllViews();
        for (int i = 0; i < sugs.size(); i++) {
            Entry e = sugs.get(i);
            LinearLayout r = Ui.row(ctx);
            r.setPadding(Ui.dp(10), Ui.dp(7), Ui.dp(12), Ui.dp(7));
            if (i == sel) r.setBackground(Ui.round(Ui.AC_SOFT, 8));
            char t = "유닛".equals(e.kind) ? 'u' : "특성".equals(e.kind) ? 't' : "아이템".equals(e.kind) ? 'i' : 0;
            if (t != 0) {
                Widgets.IconRow ic = new Widgets.IconRow(ctx, 26, false);
                Widgets.IconRow.E en = new Widgets.IconRow.E();
                en.b = Icons.get(t, e.api); en.label = e.name;
                if (t == 'u') { Data.Unit du = data.units.get(e.api); en.border = du == null ? Ui.LN : Ui.costColor(du.cost); }
                ic.es.add(en);
                r.addView(ic);
                r.addView(Ui.space(ctx, 10, 1));
                r.addView(Ui.line(ctx, e.name, 14, Ui.TX, i == sel), Ui.lpw(0, -2, 1));
            } else {
                r.addView(Ui.line(ctx, "\"" + e.name + "\" 글자 그대로 찾기", 13.5f, Ui.TX, false), Ui.lpw(0, -2, 1));
            }
            r.addView(Ui.tag(ctx, e.kind, Ui.TX2));
            r.setOnClickListener(x -> pick(e));
            sugBox.addView(r);
        }
        sugBox.setVisibility(sugs.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void pick(Entry e) { addChip(new Prefs.Chip(e.kind, e.api, e.name)); }

    private void addChip(Prefs.Chip c) {
        if (!Prefs.chips.contains(c)) Prefs.chips.add(c);
        Prefs.addRecent(c);
        edit.setText("");
        sugs.clear();
        drawSugs();
        refreshChips();
        refreshList();
        showRecent();
    }

    private void refreshChips() {
        chipBox.removeView(edit);
        chipBox.removeAllViews();
        for (Prefs.Chip c : Prefs.chips) {
            TextView t = Ui.line(ctx, ("사용자 지정".equals(c.kind) ? "\"" + c.label + "\"" : c.label) + "  ✕", 12.5f, Ui.ON_AC, true);
            t.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(8), Ui.dp(4));
            t.setBackground(Ui.round(Ui.AC, 14));
            t.setOnClickListener(x -> { Prefs.chips.remove(c); refreshChips(); refreshList(); });
            chipBox.addView(t);
        }
        edit.setHint(Prefs.chips.isEmpty() ? "유닛·특성·아이템 검색" : "조건 추가");
        chipBox.addView(edit);
    }

    private boolean matches(Data.Comp c, Prefs.Chip ch) {
        switch (ch.kind) {
            case "유닛": return c.sUnits.contains(ch.api);
            case "특성": return c.sTraits.contains(ch.api);
            case "아이템": return c.sItems.contains(ch.api);
            default:
                String q = ch.label.replace(" ", "");
                String t = c.sText.replace(" ", "");
                return t.contains(q) || (Hangul.isCho(q) && Hangul.cho(t).contains(q));
        }
    }

    private float sortKey(Data.Comp c) {
        switch (Prefs.sort) {
            case "top4": return -c.top4;
            case "win": return -c.win;
            case "pick": return -c.pick;
            case "rise": return Float.isNaN(c.rise) ? Float.MAX_VALUE : -c.rise; // 추세가 모자란 조합은 맨 아래
            default: return c.avg;
        }
    }

    /** 조합 목록에서 파란 테두리로 강조할 유닛 (검색 칩의 유닛). 칩이 바뀌면 refreshList 가 비움 */
    private Set<String> listHl;

    private void refreshList() {
        if (earlyRefresh != null) { earlyRefresh.run(); return; }
        listHl = null;
        shown.clear();
        for (Data.Comp c : data.comps) {
            boolean pinned = Prefs.pins.contains(c.id);
            if (c.situ && !Prefs.situ && !pinned) continue;
            if ("reroll".equals(Prefs.filter) && !c.lvl.startsWith("lvl")) continue;
            if ("fast".equals(Prefs.filter) && !c.lvl.startsWith("Fast")) continue;
            if ("pinned".equals(Prefs.filter) && !pinned) continue;
            boolean ok = true;
            for (Prefs.Chip ch : Prefs.chips) if (!matches(c, ch)) { ok = false; break; }
            if (ok) shown.add(c);
        }
        Collections.sort(shown, (a, b) -> {
            boolean pa = Prefs.pins.contains(a.id), pb = Prefs.pins.contains(b.id);
            if (pa != pb) return pa ? -1 : 1;
            return Float.compare(sortKey(a), sortKey(b));
        });
        countLine.setVisibility(Prefs.chips.isEmpty() ? View.GONE : View.VISIBLE);
        if (!Prefs.chips.isEmpty()) countLine.setText("조건 " + Prefs.chips.size() + "개를 모두 포함하는 조합 " + shown.size() + "개");
        adapter.notifyDataSetChanged();
        loadAcademyTiers();
    }

    /** 조합 목록의 「Academy S」 배지용: 받아 둔 게 없으면 뒤에서 받고 끝나면 지금 화면을 고침 (6시간 보관, 1분 안 실패는 다시 안 받음) (12-30 사용자) */
    private void loadAcademyTiers() {
        int set = academySet();
        if (set <= 0 || AcademyComps.cached(set) != null || AcademyComps.recentlyFailed(set)) return;
        AcademyComps.load(ctx.getApplicationContext(), set, academyDone); // 받는 중이면 끝날 때 같이 불림
    }

    /** TFT Academy 자료를 다 받았을 때(성공·실패): Academy 목록·조합 상세·Academy 상세는 다시 그리고, 통계 목록은 배지만 고침 */
    private final Runnable academyDone = () -> {
        if (root == null || data == null) return;
        boolean listHere = "list".equals(Prefs.screen) && "meta".equals(Prefs.mode);
        if ((listHere && acadMode) || "detail".equals(Prefs.screen) || ACAD_SCREEN.equals(Prefs.screen)) render();
        else if (listHere && adapter != null) {
            adapter.notifyDataSetChanged();
            TextView ac = this.srcAcadChip; // 필터 줄 「TFT Academy 받는 중…」 단추 글자만 고침 (검색 중일 수 있어 화면은 다시 안 그림)
            if (ac != null) { int set = academySet(); boolean ok = AcademyComps.cached(set) != null; Ui.chipStyle(ac, ok ? "TFT Academy" : "TFT Academy · 다시", false); ac.setAlpha(1f); if (!ok) ac.setTextColor(Ui.AC); }
        }
    };

    /** 짝인 TFT Academy 가이드의 등급 태그 (받아 둔 게 없거나 짝이 없으면 null) */
    private View academyTierTag(Data.Comp c) {
        AcademyComps.Match m = academyMatch(c);
        if (m == null || m.g.tier == null || !m.g.tier.matches("[SABCD]")) return null; // X 등 등급 밖 가이드는 안 붙임
        return Ui.tag(ctx, "Academy " + m.g.tier, Ui.tierColor(m.g.tier));
    }

    private Set<String> chipUnits() {
        Set<String> s = new HashSet<>();
        for (Prefs.Chip c : Prefs.chips) if ("유닛".equals(c.kind)) s.add(c.api);
        return s;
    }

    /** 목록 한 줄 (카드) */
    private final class CompAdapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View conv, ViewGroup parent) {
            // 강조할 유닛 묶음은 목록을 다시 거를 때(refreshList) 한 번만 만듦 — 예전엔 줄을 그릴 때마다 새로 만듦
            if (listHl == null) listHl = chipUnits();
            return compRow(shown.get(i), conv, listHl, Panel.this::refreshList); // 고정 조합이 위로, 「고정됨」 필터도 바로 반영
        }
    }

    /**
     * 조합 목록 한 줄 (목록과 빌더의 「비슷한 통계 조합」이 같이 씀). conv 가 있으면 다시 씀.
     * hl = 파란 테두리로 강조할 유닛, afterPin = 📌 를 누른 뒤 할 일
     */
    View compRow(Data.Comp c, View conv, Set<String> hlUnits, Runnable afterPin) {
        Holder h;
        boolean wideRow = widthDp >= 520;
        if (conv == null && wideRow) {
            // 넓으면 한 줄: [티어] 이름/태그 | 유닛 | 평균·순방·승률
            h = new Holder();
            LinearLayout r = Ui.row(ctx);
            r.setBackground(Ui.round(Ui.CARD, 10));
            r.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(10), Ui.dp(6)); // 위아래 같게 (가운데 맞춤 줄)
            h.badge = Ui.badge(ctx, "S");
            r.addView(h.badge);
            LinearLayout nameCol = Ui.col(ctx);
            nameCol.setPadding(Ui.dp(8), 0, Ui.dp(6), 0);
            h.name = Ui.line(ctx, "", 13, Ui.TX, true);
            h.nameRow = Ui.row(ctx); h.nameRow.setGravity(Gravity.CENTER_VERTICAL);
            h.nameRow.addView(h.name);
            nameCol.addView(h.nameRow);
            h.tags = new Widgets.WrapRow(ctx, false); // 넘치면 둘째 줄 (좁은 패널에서 태그가 배경만 남던 것)
            h.tags.setPadding(0, Ui.dp(3), 0, 0);
            nameCol.addView(h.tags);
            r.addView(nameCol, Ui.lp(Ui.dp(118), -2));
            h.units = new Widgets.IconRow(ctx, 28, false);
            h.units.oneLine = true;
            h.units.smallNames = true; // 초상화·아이템 아래 이름
            LinearLayout uc = Ui.col(ctx);
            uc.addView(h.units);
            h.traits = new Widgets.WrapRow(ctx, true); // 한 줄만: 다 안 들어가는 칩부터 안 그림 (배경만 남던 것)
            uc.addView(h.traits, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
            r.addView(uc, Ui.lpw(0, -2, 1));
            LinearLayout st = Ui.col(ctx);
            st.setGravity(Gravity.END);
            h.avg = Ui.line(ctx, "", 16, Ui.GOOD, true);
            h.avg.setGravity(Gravity.END);
            h.stat = Ui.text(ctx, "", 10.5f, Ui.TX2, false);
            h.stat.setGravity(Gravity.END);
            h.stat.setPadding(0, Ui.dp(2), 0, 0);
            st.addView(h.avg); st.addView(h.stat);
            r.addView(st, Ui.margins(Ui.lp(Ui.dp(66), -2), 6, 0, 0, 0));
            h.pin = pinSlot();
            r.addView(h.pin, Ui.margins(Ui.lp(Ui.dp(40), -1), 2, 0, -6, 0)); // 숫자 칸 오른쪽, 카드 안쪽 여백까지 써서 누르는 폭 40dp
            FrameLayout wrap = new FrameLayout(ctx);
            wrap.setPadding(0, 0, 0, Ui.dp(5));
            wrap.addView(r);
            wrap.setTag(h);
            conv = wrap;
        } else if (conv == null) {
            h = new Holder();
            LinearLayout cardV = Ui.col(ctx);
            cardV.setBackground(Ui.round(Ui.CARD, 12));
            cardV.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(10), Ui.dp(8));
            LinearLayout top = Ui.row(ctx);
            h.badge = Ui.badge(ctx, "S");
            top.addView(h.badge);
            LinearLayout nameCol = Ui.col(ctx);
            nameCol.setPadding(Ui.dp(9), 0, Ui.dp(6), 0);
            h.name = Ui.line(ctx, "", 15, Ui.TX, true);
            h.nameRow = Ui.row(ctx); h.nameRow.setGravity(Gravity.CENTER_VERTICAL);
            h.nameRow.addView(h.name);
            nameCol.addView(h.nameRow);
            h.tags = new Widgets.WrapRow(ctx, false); // 넘치면 둘째 줄 (좁은 패널에서 태그가 배경만 남던 것)
            h.tags.setPadding(0, Ui.dp(4), 0, 0);
            nameCol.addView(h.tags);
            top.addView(nameCol, Ui.lpw(0, -2, 1));
            LinearLayout st = Ui.col(ctx);
            st.setGravity(Gravity.END);
            h.avg = Ui.line(ctx, "", 18, Ui.GOOD, true);
            h.avg.setGravity(Gravity.END);
            h.stat = Ui.line(ctx, "", 11, Ui.TX2, false);
            h.stat.setGravity(Gravity.END);
            h.stat.setEllipsize(null); // 목록 재사용 시 글자 길이가 바뀌어도 잘리지 않게
            h.stat.setPadding(0, Ui.dp(3), 0, 0);
            st.addView(h.avg); st.addView(h.stat);
            top.addView(st);
            h.pin = pinSlot();
            top.addView(h.pin, Ui.margins(Ui.lp(Ui.dp(40), -1), 4, 0, -6, 0)); // 숫자 칸 오른쪽, 이름·숫자 줄 높이 안에서 누르는 폭 40dp
            cardV.addView(top);
            h.units = new Widgets.IconRow(ctx, 36, false);
            h.units.oneLine = true;
            h.units.smallNames = true; // 초상화·아이템 아래 이름
            cardV.addView(h.units, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
            h.traits = new Widgets.WrapRow(ctx, true); // 한 줄만: 다 안 들어가는 칩부터 안 그림 (배경만 남던 것)
            cardV.addView(h.traits, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
            FrameLayout wrap = new FrameLayout(ctx);
            wrap.setPadding(0, 0, 0, Ui.dp(8));
            wrap.addView(cardV);
            wrap.setTag(h);
            conv = wrap;
        } else h = (Holder) conv.getTag();

        boolean pinned = Prefs.pins.contains(c.id);
        h.badge.setText(c.tier);
        h.badge.setBackground(Ui.round(Ui.tierColor(c.tier), 7));
        h.name.setText(c.name);
        h.tags.removeAllViews(); // 고정 여부는 오른쪽 📌 단추가 보여 주므로 「📌 고정」 태그는 뺌
        bindPin(h.pin, c.id, pinned, afterPin);
        h.tags.addView(Ui.tag(ctx, Ui.levelling(c.lvl), Ui.AC), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
        h.tags.addView(Ui.tag(ctx, Ui.diff(c.diff), Ui.diffColor(c.diff)), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
        if (data.isNewComp(c)) h.tags.addView(Ui.tag(ctx, "신규", Ui.GOOD), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0)); // 이번 패치에 처음 나타난 조합 — 기준은 Data.isNewComp (12-30 사용자)
        View at = academyTierTag(c); if (at != null) h.tags.addView(at, Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0)); // TFT Academy 등급 (통계 등급과 나란히, 12-30 사용자)
        while (h.nameRow.getChildCount() > 1) h.nameRow.removeViewAt(0); // 이름은 늘 마지막
        View key = c.situ ? situKey(c, 18, false) : null;
        if (key != null) h.nameRow.addView(key, 0, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        else if (c.situ && !wideRow) h.tags.addView(Ui.tag(ctx, "상황별", Ui.TX2));
        h.units.es.clear();
        Set<String> stars = starSet(c), hl = hlUnits;
        for (String u : c.units) h.units.es.add(Widgets.unitEntry(data, u, stars, c, hl));
        h.units.requestLayout();
        h.units.invalidate();
        bindTraits(h.traits, c);
        h.avg.setText(Ui.f2(c.avg));
        h.avg.setTextColor(Ui.avgColor(c.avg));
        // 통계 사이트와 같은 순서: 평균 등수(위 큰 숫자) → 픽률 → 승률 → 순방률
        // 숫자마다 색: 지금 조합들 가운데 상위 1/3 초록 · 중간 노랑 · 하위 1/3 빨강 (평균 등수 색과 같은 색 묶음). 이름 글자는 그대로 회색
        ensureStatCuts();
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        statPart(sb, "픽률 ", Ui.f2(c.pick), statColor(0, c.pick));
        sb.append(" · ");
        statPart(sb, "승률 ", Ui.pct(c.win), statColor(1, c.win));
        // 좁은 패널: 한 줄(약 185dp)이면 왼쪽 조합 이름 칸이 10~60dp 로 눌려 이름이 「…」만 보임 → 순방률을 둘째 줄로
        sb.append(wideRow || narrow() ? "\n" : " · ");
        statPart(sb, "순방률 ", Ui.pct0(c.top4), statColor(2, c.top4));
        if (!wideRow) h.stat.setSingleLine(!narrow()); // 한 줄 고정이면 줄바꿈이 빈칸으로 바뀌므로 좁을 때만 풂
        h.stat.setText(sb);
        return conv;
    }

    private float[][] statCuts = new float[3][];
    private Object statCutsFor; private float statCutsSum;

    /** 픽률·승률·순방률의 1/3·2/3 경계 (랭크·기간을 바꿔 숫자가 바뀌면 다시 셈) */
    private void ensureStatCuts() {
        float sum = 0;
        for (Data.Comp c : data.comps) sum += c.pick + c.win + c.top4;
        if (statCutsFor == data.comps && sum == statCutsSum && statCuts[0] != null) return;
        statCutsFor = data.comps; statCutsSum = sum;
        int n = data.comps.size();
        for (int k = 0; k < 3; k++) {
            float[] v = new float[n];
            for (int i = 0; i < n; i++) { Data.Comp c = data.comps.get(i); v[i] = k == 0 ? c.pick : k == 1 ? c.win : c.top4; }
            statCuts[k] = cutsOf(v);
        }
    }

    private int statColor(int k, float v) { return cutColor(statCuts[k], v); }

    /** 값들의 1/3·2/3 경계 (3개 미만이면 null). 조합 목록 숫자 색과 같은 규칙을 다른 숫자에도 쓰려고 뺌 */
    static float[] cutsOf(float[] vals) {
        int n = vals.length;
        if (n < 3) return null;
        float[] v = vals.clone();
        Arrays.sort(v);
        return new float[]{v[n / 3], v[(2 * n) / 3]};
    }

    /** 상위 1/3 초록 · 중간 노랑 · 하위 1/3 빨강 (높을수록 좋은 값) */
    static int cutColor(float[] cut, float v) {
        if (cut == null) return Ui.TX;
        return v >= cut[1] ? Ui.GOOD : v >= cut[0] ? Ui.OKAY : Ui.BAD;
    }

    private static void statPart(android.text.SpannableStringBuilder sb, String label, String num, int color) {
        sb.append(label);
        int st = sb.length();
        sb.append(num);
        sb.setSpan(new android.text.style.ForegroundColorSpan(color), st, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), st, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /**
     * 상황별 조합에 필요한 것을 아이콘으로: 영웅 증강 → 필요한 상징 → 프로가 S티어로 꼽은 핵심 증강(최대 2개)
     * 영웅 증강·상징은 데이터에 표시된 조건, 핵심 증강은 프로 증강 티어표 기준
     */
    private View situKey(Data.Comp c, float icon, boolean withLabel) {
        List<Widgets.IconRow.E> es = new ArrayList<>();
        String label = null;
        if (c.heroAug != null && data.augs.get(c.heroAug) != null) {
            Data.Aug a = data.augs.get(c.heroAug);
            Widgets.IconRow.E e = new Widgets.IconRow.E(); e.b = augIcon(c.heroAug); e.border = rarityColor(a.rarity); e.kind = 'a'; e.api = c.heroAug; es.add(e);
            label = "영웅 · " + a.name;
        } else if (c.emblems != null && c.emblems.length > 0) {
            es.add(Widgets.itemEntry(data, c.emblems[0], null));
            label = itemName(c.emblems[0]) + " 필요";
        } else {
            for (Data.Pro p : c.pro) {
                if (p.tierLabel.length == 0 || !"S".equalsIgnoreCase(p.tierLabel[0])) continue;
                List<String> names = new ArrayList<>();
                for (String a : p.tierAugs[0]) {
                    Data.Aug da = data.augs.get(a);
                    if (da == null || a.contains("HeroAugment")) continue;
                    Widgets.IconRow.E e = new Widgets.IconRow.E(); e.b = augIcon(a); e.border = rarityColor(da.rarity); e.kind = 'a'; e.api = a; es.add(e);
                    names.add(da.name);
                    if (es.size() >= 2) break;
                }
                if (!names.isEmpty()) label = "핵심 · " + String.join(", ", names);
                break;
            }
        }
        if (es.isEmpty()) return null;
        LinearLayout r = Ui.row(ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.dp(4), Ui.dp(2), Ui.dp(8), Ui.dp(2));
        r.setBackground(Ui.round((Ui.MID & 0x00FFFFFF) | 0x22000000, 6));
        Widgets.IconRow ic = new Widgets.IconRow(ctx, icon, false);
        ic.es.addAll(es);
        if (withLabel) ic.tap = itemAug.nav; // 조합 상세 머리줄에서만 (목록 줄은 누르면 조합이 열림)
        r.addView(ic);
        if (withLabel) {
            TextView t = Ui.line(ctx, label, 11, Ui.MID, true);
            t.setPadding(Ui.dp(4), 0, 0, 0);
            r.addView(t);
        } else r.setPadding(Ui.dp(3), Ui.dp(2), Ui.dp(3), Ui.dp(2));
        return r;
    }

    private static final class ItemRowHolder { TextView badge, name, a, s2, s3; Widgets.IconRow ic, ur; }

    private static final class Holder { TextView badge, name, avg, stat; LinearLayout tags, nameRow, traits; Widgets.IconRow units; FrameLayout pin; }

    /**
     * 조합 줄의 시너지 칩 (상징 덱 카드와 같은 모양: 「수 이름」, 색 = 특성 단계 색). 켜진 특성만, 높은 단계부터.
     * 수 = 조합 유닛 중 그 특성을 가진 수 + 조합 상징 (별 합으로 세는 특성 등은 단계 기준 수보다 작으면 기준 수)
     * 한 줄로만 (넘치면 잘림) — 목록 줄 누르기가 막히지 않게 가로 스크롤은 안 씀
     */
    private void bindTraits(LinearLayout row, Data.Comp c) {
        row.removeAllViews();
        if (c.traitApi == null || c.traitLv == null) return;
        Map<String, Integer> cnt = new HashMap<>();
        for (String u : c.units) { Data.Unit du = data.units.get(u); if (du != null) for (String t : du.traits) cnt.merge(t, 1, Integer::sum); }
        if (c.emblems != null) for (String e : c.emblems) { String t = BuilderFeature.emblemTrait(data, e); if (t != null) cnt.merge(t, 1, Integer::sum); }
        List<int[]> l = new ArrayList<>(); // {i, style, count}
        for (int i = 0; i < c.traitApi.length && i < c.traitLv.length; i++) {
            int lv = c.traitLv[i];
            Data.Trait dt = data.traits.get(c.traitApi[i]);
            if (lv <= 0 || dt == null || dt.st == null || lv > dt.st.length) continue;
            int n = cnt.getOrDefault(c.traitApi[i], 0);
            if (lv <= dt.bp.length && n < dt.bp[lv - 1]) n = dt.bp[lv - 1];
            l.add(new int[]{i, dt.st[lv - 1], n});
        }
        Collections.sort(l, (a, b) -> a[1] != b[1] ? b[1] - a[1] : b[2] - a[2]);
        for (int[] x : l) {
            Data.Trait dt = data.traits.get(c.traitApi[x[0]]);
            TextView tv = Ui.line(ctx, x[2] + " " + dt.name, 11, 0xFF15161A, true);
            tv.setPadding(Ui.dp(6), Ui.dp(3), Ui.dp(6), Ui.dp(3));
            tv.setBackground(Ui.round(Ui.traitColor(x[1]), 5));
            row.addView(tv, Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
        }
    }

    /** 목록 줄 오른쪽의 고정 단추 자리: 줄 높이만큼 세로로 늘어나 누르기 쉬움 (줄 높이는 늘리지 않음) */
    private FrameLayout pinSlot() {
        FrameLayout f = new FrameLayout(ctx);
        f.setFocusable(false); // 목록 줄 누르기(상세 열기)가 막히지 않게
        f.setContentDescription("고정");
        return f;
    }

    /** 고정 단추: 상세 화면 📌 단추와 같은 값(Prefs.pins)·같은 동작. 고정이면 꽉 찬 단추, 아니면 흐린 테두리 단추. 눌러도 상세는 안 열림 */
    private void bindPin(FrameLayout slot, String id, boolean pinned, Runnable afterPin) {
        slot.removeAllViews();
        TextView b = pinned ? Ui.primary(ctx, "📌") : Ui.button(ctx, "📌");
        b.setPadding(Ui.dp(6), b.getPaddingTop(), Ui.dp(6), b.getPaddingBottom());
        if (!pinned) b.setAlpha(0.45f);
        b.setClickable(false); b.setFocusable(false); // 누름은 자리(slot) 전체가 받음
        slot.addView(b, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        slot.setOnClickListener(x -> {
            Prefs.togglePin(id);
            afterPin.run();
        });
        slot.setFocusable(false);
    }

    // ================= 기간 고르기 (1·3·7일) =================

    private int periodLoading = 0;  // 받는 중인 기간 (0 = 아님)
    private int periodDraft = 3;    // 고르기 판에서 고른 기간 (적용 전)

    /** 기간을 고를 수 있는지: version.json 에 기간 목록이 있을 때만 (옛 데이터면 숨김) */
    private boolean periodsOn() { return Updater.periods(ctx).size() > 1; }

    /** 판 수를 머리줄용으로 짧게: 48만, 1.2만, 9,876 */
    private static String gameCount(long n) {
        if (n >= 100_000) return Math.round(n / 10_000.0) + "만";
        return shortCount(n);
    }

    /** 기간 바꾸기: 받아 둔 파일이 맞으면 바로 다시 읽고, 없으면 받은 뒤 다시 읽음. 실패하면 3일로 돌아가고 짧게 알림 */
    private void changePeriod(int p) {
        if (p == data.days) { render(); return; }
        Context app = ctx.getApplicationContext();
        if (p == data.baseDays || Updater.periodFresh(app, p, data.date, data.time, data.multiRank())) { applyPeriod(p); return; }
        periodLoading = p;
        render();
        Updater.fetchPeriod(app, p, (ok, msg) -> {
            periodLoading = 0;
            if (ok) { applyPeriod(p); return; }
            toast(msg);
            if (data.days != data.baseDays) applyPeriod(data.baseDays); else { Prefs.period = data.baseDays; Prefs.save(); render(); }
        });
    }

    /** 고른 기간으로 데이터를 다시 읽음 (읽는 동안 머리줄 단추에 「불러오는 중」) */
    private void applyPeriod(int p) {
        Prefs.period = p;
        Prefs.save();
        Prefs.listPos = 0; Prefs.listTop = 0;
        Data.resetKeepDetail(); // 기간만 바뀜: 읽어 둔 조합 상세는 새 데이터가 넘겨받음 (12-28 사용자)
        if (root == null) return; // 패널이 닫혔으면 다음에 열 때 읽음
        periodLoading = p;
        render();
        new Thread(() -> {
            Data d = Data.get(ctx.getApplicationContext());
            main.post(() -> {
                periodLoading = 0;
                if (root == null) return;
                if (d.days != p) toast(p + "일 통계를 읽지 못해 " + d.days + "일 통계로 봅니다");
                data = d; dict = null; render();
            });
        }).start();
    }

    // ================= 랭크 고르기 (여러 개 골라 합친 통계) =================

    private boolean sortOpen = false;                                   // 정렬 목록을 펼쳤는지
    private boolean rankOpen = false;                                   // 랭크 고르기 판을 펼쳤는지
    private final java.util.LinkedHashSet<String> rankDraft = new java.util.LinkedHashSet<>(); // 적용 전 고른 것

    private void toggleRankPicker() {
        rankOpen = !rankOpen;
        if (rankOpen) { rankDraft.clear(); rankDraft.addAll(data.selTiers); periodDraft = data.days; }
        render();
    }

    /** 랭크 체크 목록 (랭크별 판 수) + 전체·기본·취소·적용. 적용을 눌러야 바뀜 */
    private View rankPicker() {
        LinearLayout box = Ui.col(ctx);
        box.setBackground(Ui.roundStroke(Ui.POP, Ui.LN, 10));
        box.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(8), Ui.dp(6));
        pickerBox = box;
        fillPicker(box);
        return box;
    }

    /** 펼친 고르기 판 (체크·기간 칩을 누르면 이 판 안만 다시 그림) (12-28 사용자) */
    private LinearLayout pickerBox;

    /**
     * 랭크 체크·기간 칩·전체·기본: 예전엔 패널 전체(머리줄·탭·목록)를 다시 그림 → 고르기 판 안만 다시.
     * 적용 전 고른 것(rankDraft·periodDraft)은 판 안에서만 보이므로 판만 다시 그려도 같음. 판이 화면에 없으면 예전처럼 전체 (12-28 사용자)
     */
    private void redrawPicker() {
        if (pickerBox == null || !rankOpen || !pickerBox.isAttachedToWindow()) { render(); return; }
        pickerBox.removeAllViews();
        fillPicker(pickerBox);
    }

    private void fillPicker(LinearLayout box) {
        // 기간 (기간별 통계가 있을 때만): 칩 하나만 고름, 적용을 눌러야 바뀜
        java.util.List<Integer> pds = Updater.periods(ctx);
        if (pds.size() > 1) {
            LinearLayout pr = Ui.row(ctx);
            pr.setGravity(Gravity.CENTER_VERTICAL);
            pr.setPadding(0, 0, 0, Ui.dp(6));
            pr.addView(Ui.line(ctx, "통계 기간", 11.5f, Ui.TX2, true), Ui.margins(Ui.lp(-2, -2), 2, 0, 8, 0));
            for (int pd : pds) {
                TextView c = Ui.chip(ctx, "최근 " + pd + "일", pd == periodDraft);
                c.setOnClickListener(x -> { periodDraft = pd; redrawPicker(); });
                pr.addView(c, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
            }
            box.addView(pr);
        }
        int cols = Math.max(2, Math.min(5, widthDp / 125));
        LinearLayout rowL = null;
        int i = 0;
        if (data.multiRank()) {
            long sum = 0;
            for (String t : rankDraft) { Data.RankPart p = data.rankParts.get(t); if (p != null) sum += p.g; }
            // 판 수는 지금 기간 기준 (기간을 바꾸면 적용 뒤 머리줄에 새 판 수)
            TextView hd = Ui.line(ctx, "통계에 넣을 랭크 · 고른 판 수 " + String.format(Locale.ROOT, "%,d", sum) + (periodDraft != data.days ? " (최근 " + data.days + "일 기준)" : ""), 11.5f, Ui.TX2, true);
            hd.setPadding(Ui.dp(2), 0, 0, Ui.dp(4));
            box.addView(hd);
            for (String t : Data.TIERS) {
                Data.RankPart p = data.rankParts.get(t);
                if (p == null) continue; // 받지 못한 랭크는 고를 수 없음
                if (i % cols == 0) { rowL = Ui.row(ctx); box.addView(rowL); }
                boolean on = rankDraft.contains(t);
                LinearLayout cell = Ui.row(ctx);
                cell.setGravity(Gravity.CENTER_VERTICAL);
                cell.setPadding(Ui.dp(4), Ui.dp(5), Ui.dp(4), Ui.dp(5));
                if (on) cell.setBackground(Ui.round(Ui.AC_SOFT, 6));
                cell.addView(Ui.line(ctx, (on ? "☑ " : "☐ ") + Data.tierName(t), 12, on ? Ui.AC : Ui.TX, on));
                TextView n = Ui.line(ctx, " " + shortCount(p.g), 10.5f, Ui.TX3, false);
                cell.addView(n);
                cell.setOnClickListener(x -> { if (!rankDraft.remove(t)) rankDraft.add(t); redrawPicker(); });
                rowL.addView(cell, Ui.lpw(0, -2, 1));
                i++;
            }
            if (rowL != null) for (int k = i % cols; k > 0 && k < cols; k++) rowL.addView(new View(ctx), Ui.lpw(0, 1, 1));
        }
        LinearLayout bt = new Widgets.WrapRow(ctx, false); // 좁으면 취소·적용을 다음 줄로 (끝 단추가 눌려 배경만 남지 않게)
        bt.setGravity(Gravity.CENTER_VERTICAL);
        bt.setPadding(0, Ui.dp(6), 0, 0);
        if (data.multiRank()) {
            TextView all = Ui.chip(ctx, "전체", false);
            all.setOnClickListener(x -> { rankDraft.clear(); rankDraft.addAll(data.rankParts.keySet()); redrawPicker(); });
            bt.addView(all, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
            TextView def = Ui.chip(ctx, "기본 (에메랄드+)", false);
            def.setOnClickListener(x -> { rankDraft.clear(); rankDraft.addAll(java.util.Arrays.asList(Data.DEFAULT_TIERS)); redrawPicker(); });
            bt.addView(def, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        bt.addView(new View(ctx), Ui.lpw(0, 1, 1));
        TextView cancel = Ui.button(ctx, "취소");
        cancel.setOnClickListener(x -> { rankOpen = false; render(); });
        bt.addView(cancel, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
        TextView ok = Ui.primary(ctx, "적용");
        ok.setOnClickListener(x -> {
            if (data.multiRank()) {
                if (rankDraft.isEmpty()) { toast("랭크를 하나 이상 고르세요"); return; }
                Prefs.rankSel.clear();
                for (String t : Data.TIERS) if (rankDraft.contains(t)) Prefs.rankSel.add(t);
            }
            Prefs.save();
            rankOpen = false;
            Prefs.listPos = 0; Prefs.listTop = 0;
            // 기간이 바뀌었으면 그 기간 통계를 (필요하면 받아서) 다시 읽음. 고른 랭크는 새 기간에도 그대로 적용됨
            if (periodDraft != data.days) changePeriod(periodDraft); else render();
        });
        bt.addView(ok);
        box.addView(bt);
    }

    /** 판 수를 짧게: 1.2만, 458만 */
    private static String shortCount(long n) {
        if (n >= 10_000_000) return Math.round(n / 10_000.0) + "만";
        if (n >= 10_000) return String.format(Locale.ROOT, "%.1f만", n / 10_000.0);
        return String.format(Locale.ROOT, "%,d", n);
    }


    // ================= 아이템 / 증강 티어 =================

    Runnable tierRefresh;
    /** 검색칸 입력이 멈춘 뒤 한 번 도는 목록 갱신 (render 가 시작되면 취소) */
    private final Runnable tierRun = () -> { if (root != null && tierRefresh != null) tierRefresh.run(); };

    /** 이름 검색칸 (초성 가능). 글자가 바뀌면 목록만 다시 그림 (tierRefresh) */
    View nameFilter(String hint) {
        LinearLayout sb = Ui.row(ctx);
        sb.setBackground(Ui.round(Ui.BG2, 10));
        sb.setPadding(Ui.dp(10), Ui.dp(2), Ui.dp(4), Ui.dp(2));
        TextView mag = Ui.line(ctx, "🔍", 12, Ui.TX2, false);
        mag.setPadding(0, 0, Ui.dp(8), 0);
        sb.addView(mag);
        edit = new EditText(ctx);
        edit.setSingleLine(true);
        edit.setBackground(null);
        edit.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f * Ui.scale);
        edit.setTextColor(Ui.TX);
        edit.setHintTextColor(Ui.TX3);
        edit.setHint(hint);
        edit.setText(Prefs.tierQuery);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        edit.setOnTouchListener((x, e) -> { if (e.getActionMasked() == MotionEvent.ACTION_UP) startTyping(); return false; });
        edit.setOnEditorActionListener((x, a, e) -> { hideKeyboard(); return true; });
        edit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence q, int a, int b, int c) {}
            public void onTextChanged(CharSequence q, int a, int b, int c) {}
            public void afterTextChanged(Editable q) {
                String nq = q.toString().trim();
                if (nq.equals(Prefs.tierQuery)) return; // 한글 조합 중 같은 글자로 여러 번 불려도 한 번만
                Prefs.tierQuery = nq;
                // 글자마다 바로 다시 그리지 않고 입력이 100ms 멈추면 한 번 (한글은 자모마다 불려 「가」 한 글자에 2~3번 다시 그렸음)
                main.removeCallbacks(tierRun);
                main.postDelayed(tierRun, 100);
            }
        });
        sb.addView(edit, Ui.lpw(0, -2, 1));
        TextView clr = Ui.line(ctx, "지우기", 12, Ui.TX2, false);
        clr.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(8), Ui.dp(6));
        clr.setOnClickListener(x -> edit.setText(""));
        sb.addView(clr);
        recentBox = null;
        return sb;
    }

    boolean nameMatch(String name) {
        String q = Prefs.tierQuery.replace(" ", "");
        if (q.isEmpty()) return true;
        String n = name.replace(" ", "");
        return n.toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT)) || (Hangul.isCho(q) && Hangul.cho(n).contains(q));
    }

    /** 아이템·증강·유닛 탭 목록의 스크롤 (필터 칩을 바꾸면 예전처럼 맨 위로). render 가 비움 */
    View tierScroller;

    /**
     * 아이템·증강·유닛 탭 필터 칩 줄: 모양은 chipRow 와 같고, 누르면 칩 모양과 목록(tierRefresh)만 바꿈.
     * 예전엔 칩 하나에 머리줄·탭·검색창·필터 줄까지 전부 새로 만듦. 목록 위치는 예전처럼 맨 위로
     */
    LinearLayout chipRowQuick(String[][] opts, String cur, IntAction act) { return chipRowQuick(opts, cur, act, true); }

    /** toTop = false: 목록 위치를 그대로 둠 (빌더처럼 다시 그려도 스크롤을 지키던 화면) */
    LinearLayout chipRowQuick(String[][] opts, String cur, IntAction act, boolean toTop) {
        LinearLayout r = Ui.row(ctx);
        List<TextView> cs = new ArrayList<>();
        for (int i = 0; i < opts.length; i++) {
            final int k = i;
            TextView c = Ui.chip(ctx, opts[i][1], opts[i][0].equals(cur));
            cs.add(c);
            c.setOnClickListener(x -> {
                act.run(k);
                Runnable tr = tierRefresh;
                View sc = tierScroller;
                if (tr == null || !c.isAttachedToWindow() || (toTop && (sc == null || !sc.isAttachedToWindow()))) { render(); return; }
                for (int j = 0; j < cs.size(); j++) Ui.chipStyle(cs.get(j), opts[j][1], j == k);
                main.removeCallbacks(tierRun);
                tr.run();
                if (!toTop) return;
                if (sc instanceof ListView) ((ListView) sc).setSelection(0); else sc.scrollTo(0, 0);
            });
            r.addView(c, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        return r;
    }

    LinearLayout chipRow(String[][] opts, String cur, IntAction act) {
        LinearLayout r = Ui.row(ctx);
        for (int i = 0; i < opts.length; i++) {
            final int k = i;
            TextView c = Ui.chip(ctx, opts[i][1], opts[i][0].equals(cur));
            c.setOnClickListener(x -> { act.run(k); render(); });
            r.addView(c, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        return r;
    }

    private void renderItemTiers(LinearLayout v) {
        LinearLayout top = Ui.col(ctx);
        top.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(4));
        // 검색칸 옆 「상징 덱」: 상징 1~9개를 모두 단 덱 찾기 (DeckFinderFeature, 뒤로 가기로 이 탭에 돌아옴)
        if (DeckFinderFeature.available(data)) {
            LinearLayout sr = Ui.row(ctx);
            sr.addView(nameFilter("아이템 이름 검색"), Ui.lpw(0, -2, 1));
            TextView df = Ui.primary(ctx, "상징 덱");
            df.setOnClickListener(x -> { itemAug.push(); Prefs.screen = DeckFinderFeature.ID; render(); });
            sr.addView(df, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
            top.addView(sr);
        } else top.addView(nameFilter("아이템 이름 검색"));
        String[][] cats = {{"all", "전체"}, {"craft", "완성"}, {"radiant", "찬란"}, {"artifact", "유물"}, {"emblem", "상징"}, {"support", "서포트"}, {"component", "재료"}, {"etc", "기타"}};
        top.addView(hscroll(chipRowQuick(cats, Prefs.itemCat, i -> Prefs.itemCat = cats[i][0])), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        TextView info = Ui.line(ctx, "평균 등수 순 · 등급은 종류별 순위 (상위 15% S) · " + (data.multiRank() ? data.selLabel() : Data.rankName(data.rank)) + " 최근 " + data.days + "일", 11, Ui.TX3, false);
        info.setPadding(Ui.dp(2), Ui.dp(6), 0, 0);
        top.addView(info);
        v.addView(top);

        List<Data.ItemTier> rows = new ArrayList<>();
        ListView lv = new ListView(ctx);
        lv.setDivider(null);
        lv.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        lv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        lv.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        lv.setClipToPadding(false);
        BaseAdapter ad = new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public Object getItem(int i) { return rows.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View conv, ViewGroup parent) {
                // 줄 모양은 그대로, 스크롤할 때 뷰를 새로 만들지 않고 다시 씀 (예전엔 줄이 보일 때마다 뷰 10여 개를 새로 만듦)
                Data.ItemTier t = rows.get(i);
                ItemRowHolder h;
                if (conv == null || !(conv.getTag() instanceof ItemRowHolder)) {
                    h = new ItemRowHolder();
                    LinearLayout r = Ui.row(ctx);
                    r.setBackground(Ui.round(Ui.CARD, 10));
                    r.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(8), Ui.dp(5)); // 위아래 같게 (가운데 맞춤 줄)
                    h.badge = Ui.badge(ctx, t.tier);
                    h.badge.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
                    r.addView(h.badge);
                    h.ic = new Widgets.IconRow(ctx, 36, false);
                    r.addView(h.ic, Ui.margins(Ui.lp(-2, -2), 6, 0, 8, 0));
                    LinearLayout mid = Ui.col(ctx);
                    h.name = Ui.line(ctx, "", 13.5f, Ui.TX, true);
                    mid.addView(h.name);
                    // 이 아이템을 많이 드는 챔피언 (이름 포함)
                    h.ur = new Widgets.IconRow(ctx, 28, true);
                    h.ur.oneLine = true;
                    h.ur.tap = itemAug.nav; // 챔피언 아이콘 → 유닛 화면 (줄의 나머지를 누르면 아이템 상세)
                    mid.addView(h.ur, Ui.margins(Ui.lp(-1, -2), 0, 3, 0, 0));
                    r.addView(mid, Ui.lpw(0, -2, 1));
                    LinearLayout st = Ui.col(ctx);
                    st.setGravity(Gravity.END);
                    h.a = Ui.line(ctx, "", 15, Ui.TX, true);
                    h.a.setGravity(Gravity.END);
                    st.addView(h.a);
                    h.s2 = Ui.line(ctx, "", 10.5f, Ui.TX2, false);
                    h.s2.setGravity(Gravity.END);
                    st.addView(h.s2);
                    h.s3 = Ui.line(ctx, "", 10, Ui.TX3, false);
                    h.s3.setGravity(Gravity.END);
                    st.addView(h.s3);
                    r.addView(st, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
                    FrameLayout w = new FrameLayout(ctx);
                    w.setPadding(0, 0, 0, Ui.dp(4));
                    w.addView(r);
                    w.setTag(h);
                    conv = w;
                } else h = (ItemRowHolder) conv.getTag();
                h.badge.setText(t.tier);
                h.badge.setBackground(Ui.round(Ui.tierColor(t.tier), 7));
                h.ic.es.clear();
                h.ic.es.add(Widgets.itemEntry(data, t.item, null));
                h.ic.requestLayout(); h.ic.invalidate();
                Data.Item di = data.items.get(t.item);
                h.name.setText(di == null ? t.item : di.name);
                h.ur.es.clear();
                for (String u : t.units) h.ur.es.add(Widgets.unitEntry(data, u, null, null, null));
                h.ur.setVisibility(t.units.length > 0 ? View.VISIBLE : View.GONE);
                h.ur.requestLayout(); h.ur.invalidate();
                h.a.setText(Ui.f2(t.avg));
                h.a.setTextColor(Ui.avgColor(t.avg));
                h.s2.setText("승률 " + Ui.pct0(t.win) + " · 순방률 " + Ui.pct0(t.top4));
                h.s3.setText(String.format(Locale.ROOT, "%,d회", t.n));
                return conv;
            }
        };
        lv.setAdapter(ad);
        tierScroller = lv;
        lv.setOnItemClickListener((pa, x, pos, id) -> { if (pos >= 0 && pos < rows.size()) itemAug.openItem(rows.get(pos).item); });
        tierRefresh = () -> {
            rows.clear();
            for (Data.ItemTier t : data.itemTiers) {
                if (t.hidden) continue; // 고른 랭크에서 100번 미만으로 쓰인 아이템
                if (!"all".equals(Prefs.itemCat) && !Prefs.itemCat.equals(t.cat)) continue;
                Data.Item di = data.items.get(t.item);
                if (!nameMatch(di == null ? t.item : di.name)) continue;
                rows.add(t);
            }
            ad.notifyDataSetChanged();
        };
        tierRefresh.run();
        v.addView(lv, Ui.lpw(-1, 0, 1));
        setContent(v);
    }

    Bitmap augIcon(String api) {
        Data.Aug da = data.augs.get(api);
        return Icons.aug(api, da == null ? null : da.rarity);
    }

    /** 증강 등급 순서: 실버 0 · 골드 1 · 프리즘 2 (모르면 맨 뒤) */
    static int rarityRank(String r) { return "silver".equals(r) ? 0 : "gold".equals(r) ? 1 : "prismatic".equals(r) ? 2 : 3; }

    static int rarityColor(String r) {
        switch (r) {
            case "silver": return 0xFFAEB9C4;
            case "gold": return 0xFFE2B347;
            case "prismatic": return 0xFFC58BFF;
            default: return 0xFF6B707A;
        }
    }

    static String tagName(String t) {
        switch (t) {
            case "combat": return "전투";
            case "econ": return "경제";
            case "items": return "아이템";
            case "scaling": return "성장";
            case "misc": return "기타";
            default: return t;
        }
    }

    /**
     * 증강 탭 칩 (모양은 예전 그대로). 검색 글자 하나·필터 하나 바꿀 때마다 칩 수백 개(뷰 1,000개 넘게)를 새로 만들던 것을
     * 데이터·테마·글자 크기가 같으면 만든 칩을 다시 씀. 패널을 닫으면 패널과 함께 버려짐
     */
    private final Map<String, View> augChips = new java.util.HashMap<>();
    private Object augChipsFor;

    private View augChip(Data.AugTier a) {
        Object key = java.util.Arrays.asList(data, Prefs.theme, Prefs.accent, Ui.scale, Ui.density);
        if (!key.equals(augChipsFor)) { augChips.clear(); augChipsFor = key; }
        View got = augChips.get(a.aug);
        if (got != null) return got;
        Data.Aug da = data.augs.get(a.aug);
        LinearLayout chip = Ui.row(ctx);
        int rc = rarityColor(a.rarity);
        chip.setBackground(Ui.roundStroke((rc & 0x00FFFFFF) | 0x22000000, (rc & 0x00FFFFFF) | 0x99000000, 7));
        chip.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(8), Ui.dp(3));
        Widgets.IconRow ic = new Widgets.IconRow(ctx, 26, false);
        Widgets.IconRow.E en = new Widgets.IconRow.E();
        en.b = augIcon(a.aug); en.label = da.name; en.border = rarityColor(a.rarity);
        ic.es.add(en);
        chip.addView(ic);
        chip.addView(Ui.line(ctx, " " + da.name, 12.5f, Ui.TX, false));
        if (a.tags.length > 0) chip.addView(Ui.line(ctx, "  " + tagName(a.tags[0]), 10, Ui.TX3, false));
        chip.setOnClickListener(x -> itemAug.openAug(a.aug));
        augChips.put(a.aug, chip);
        return chip;
    }

    /**
     * 증강 탭 순서: 같은 티어 안에서는 실버 → 골드 → 프리즘, 그 안에서는 이름 가나다순.
     * 예전엔 검색 글자·필터를 바꿀 때마다 한국어 정렬기(Collator)를 새로 만들어 다시 정렬했음 → 데이터가 같으면 한 번만
     */
    private List<Data.AugTier> augOrder;
    private Object augOrderFor;

    private List<Data.AugTier> augOrder() {
        if (augOrder != null && augOrderFor == data.augTiers) return augOrder;
        java.text.Collator ko = java.text.Collator.getInstance(java.util.Locale.KOREAN);
        List<Data.AugTier> l = new ArrayList<>(data.augTiers);
        Collections.sort(l, (x, y) -> {
            int rx = rarityRank(x.rarity), ry = rarityRank(y.rarity);
            if (rx != ry) return rx - ry;
            Data.Aug ax = data.augs.get(x.aug), ay = data.augs.get(y.aug);
            return ko.compare(ax == null ? x.aug : ax.name, ay == null ? y.aug : ay.name);
        });
        augOrder = l; augOrderFor = data.augTiers;
        return l;
    }

    private void renderAugTiers(LinearLayout v) {
        LinearLayout top = Ui.col(ctx);
        top.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(4));
        // 검색칸 옆 「3개 비교」: 증강 3개 중 하나를 고를 때 나란히 비교 (AugPickFeature, 뒤로 가기로 이 탭에 돌아옴)
        LinearLayout sr = Ui.row(ctx);
        sr.addView(nameFilter("증강 이름 검색"), Ui.lpw(0, -2, 1));
        TextView cmp = Ui.primary(ctx, "3개 비교");
        cmp.setOnClickListener(x -> { itemAug.push(); Prefs.screen = AugPickFeature.ID; render(); });
        sr.addView(cmp, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        top.addView(sr);
        String[][] rar = {{"all", "전체 등급"}, {"silver", "실버"}, {"gold", "골드"}, {"prismatic", "프리즘"}};
        String[][] rnd = {{"all", "전체 라운드"}, {"2-1", "2-1"}, {"3-2", "3-2"}, {"4-2", "4-2"}};
        String[][] tg = {{"all", "전체 유형"}, {"combat", "전투"}, {"econ", "경제"}, {"items", "아이템"}, {"scaling", "성장"}};
        LinearLayout f1 = chipRowQuick(rar, Prefs.augRarity, i -> Prefs.augRarity = rar[i][0]);
        View sep = new View(ctx); sep.setBackgroundColor(Ui.LN);
        f1.addView(sep, Ui.margins(Ui.lp(Math.max(1, Ui.dp(1)), Ui.dp(18)), 3, 0, 8, 0));
        LinearLayout r2 = chipRowQuick(rnd, Prefs.augRound, i -> Prefs.augRound = rnd[i][0]);
        while (r2.getChildCount() > 0) { View c = r2.getChildAt(0); r2.removeViewAt(0); f1.addView(c); }
        top.addView(hscroll(f1), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        top.addView(hscroll(chipRowQuick(tg, Prefs.augTag, i -> Prefs.augTag = tg[i][0])), Ui.margins(Ui.lp(-1, -2), 0, 5, 0, 0));
        if (data.multiRank()) {
            TextView info = Ui.line(ctx, "증강은 전문가 티어표라 랭크 선택과 무관합니다", 11, Ui.TX3, false);
            info.setPadding(Ui.dp(2), Ui.dp(6), 0, 0);
            top.addView(info);
        }
        v.addView(top);

        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = Ui.col(ctx);
        body.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        sv.addView(body);
        tierScroller = sv;
        List<Data.AugTier> lastShown = new ArrayList<>();
        tierRefresh = () -> {
            Map<String, List<Data.AugTier>> by = new LinkedHashMap<>();
            for (String t : new String[]{"S", "A", "B", "C", "D"}) by.put(t, new ArrayList<>());
            int shownN = 0;
            for (Data.AugTier a : augOrder()) { // 미리 (등급 → 이름) 순으로 줄 세운 목록이라 티어별로 나눠 담기만 하면 됨
                if (!"all".equals(Prefs.augRarity) && !Prefs.augRarity.equals(a.rarity)) continue;
                if (!"all".equals(Prefs.augRound) && !Arrays.asList(a.rounds).contains(Prefs.augRound)) continue;
                if (!"all".equals(Prefs.augTag) && !Arrays.asList(a.tags).contains(Prefs.augTag)) continue;
                Data.Aug da = data.augs.get(a.aug);
                if (da == null || !nameMatch(da.name)) continue;
                List<Data.AugTier> l = by.get(a.tier);
                if (l != null) { l.add(a); shownN++; }
            }
            // 보이는 증강이 그대로면 (검색 글자를 더 쳐도 결과가 같을 때 등) 칩 수백 개를 떼었다 붙이지 않음
            List<Data.AugTier> now = new ArrayList<>(shownN);
            for (List<Data.AugTier> l : by.values()) now.addAll(l);
            if (body.getChildCount() > 0 && now.equals(lastShown)) return;
            lastShown.clear(); lastShown.addAll(now);
            body.removeAllViews();
            for (Map.Entry<String, List<Data.AugTier>> e : by.entrySet()) {
                if (e.getValue().isEmpty()) continue;
                LinearLayout row = Ui.row(ctx);
                row.setGravity(Gravity.TOP);
                row.setBackground(Ui.round(Ui.CARD, 10));
                row.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(6));
                TextView b = Ui.badge(ctx, e.getKey());
                row.addView(b);
                Widgets.Flow fl = new Widgets.Flow(ctx, 5, 5);
                for (Data.AugTier a : e.getValue()) {
                    View chip = augChip(a);
                    if (chip.getParent() instanceof ViewGroup) ((ViewGroup) chip.getParent()).removeView(chip); // 앞 목록에서 떼어 다시 씀
                    fl.addView(chip);
                }
                row.addView(fl, Ui.margins(Ui.lpw(0, -2, 1), 8, 0, 0, 0));
                body.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
            }
            if (shownN == 0) body.addView(note("조건에 맞는 증강이 없습니다."));
        };
        tierRefresh.run();
        v.addView(sv, Ui.lpw(-1, 0, 1));
        setContent(v);
    }

    // ================= 콜라보 =================

    /** 유닛 상세 삼신기 정렬 (앱을 켜 둔 동안 유지): 판 수 순 · 평균 등수 순 (12-29 사용자) */
    static String buildSort = "n";
    static final String[][] BUILD_SORTS = {{"n", "판 수 순"}, {"avg", "평균 등수 순"}};

    private void fillBuilds(LinearLayout list, List<Data.Build> src) {
        List<Data.Build> ubs = new ArrayList<>(src);
        if ("avg".equals(buildSort)) ubs.sort((x, y) -> Float.compare(x.avg, y.avg));
        else ubs.sort((x, y) -> Integer.compare(y.n, x.n));
        list.removeAllViews();
        // 거르지 않았고 「전체 보기」 전이면 처음 6개만 · 거른 아이템은 줄 맨 앞에 흐리게, 나머지 두 개를 진하게 (12-30 사용자)
        int show = buildPick == null && !buildAll ? Math.min(BUILD_FIRST, ubs.size()) : ubs.size();
        for (int i = 0; i < show; i++) {
            Data.Build bd = ubs.get(i);
            LinearLayout r = Ui.row(ctx);
            r.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(6), Ui.dp(5));
            if (i == 0) r.setBackground(Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 8));
            // 아이콘 + 아래에 아이템 이름 전체 (아이콘 밑 이름은 잘려서 한 줄로 따로 표시)
            LinearLayout lc = Ui.col(ctx);
            Widgets.IconRow ir = new Widgets.IconRow(ctx, 30, false);
            StringBuilder names = new StringBuilder();
            List<String> rest = new ArrayList<>(Arrays.asList(bd.items));
            boolean picked = buildPick != null && rest.remove(buildPick); // 같은 아이템 두 개면 하나만 뺌
            for (String it : rest) { ir.es.add(Widgets.itemEntry(data, it, null)); names.append(names.length() > 0 ? " · " : "").append(itemName(it)); }
            ir.tap = itemAug.nav;
            if (picked) {
                LinearLayout ln = Ui.row(ctx);
                ln.setGravity(Gravity.CENTER_VERTICAL);
                Widgets.IconRow pr = new Widgets.IconRow(ctx, 22, false);
                pr.es.add(Widgets.itemEntry(data, buildPick, null));
                pr.tap = itemAug.nav;
                pr.setAlpha(0.45f);
                ln.addView(pr);
                ln.addView(Ui.line(ctx, "+", 13, Ui.TX3, true), Ui.margins(Ui.lp(-2, -2), 4, 0, 4, 0));
                ln.addView(ir);
                lc.addView(ln);
            } else lc.addView(ir);
            TextView nm = Ui.text(ctx, names, 11, picked ? Ui.TX : Ui.TX2, picked);
            nm.setPadding(0, Ui.dp(3), 0, 0);
            lc.addView(nm);
            r.addView(lc, Ui.lpw(0, -2, 1));
            LinearLayout st = Ui.col(ctx);
            st.setGravity(Gravity.END);
            TextView a1 = Ui.line(ctx, Ui.f2(bd.avg), 16, Ui.avgColor(bd.avg), true);
            a1.setGravity(Gravity.END);
            st.addView(a1);
            boolean few = bd.n < BUILD_FEW; // 판 수가 적으면 등수가 흔들릴 수 있어 판 수 글자를 흐리게 (12-30 사용자)
            TextView a2 = Ui.line(ctx, String.format(Locale.ROOT, "%,d판", bd.n), 10.5f, few ? Ui.TX3 : Ui.TX2, false);
            if (few) a2.setAlpha(0.6f);
            a2.setGravity(Gravity.END);
            st.addView(a2);
            r.addView(st);
            list.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 4));
        }
    }

    // ================= 유닛 (챔피언별 삼신기·덱) =================

    /** 유닛 탭 순서 (코스트 → 이름). 예전엔 검색 글자·코스트 칩마다 다시 정렬 → 데이터가 같으면 한 번만 */
    private List<String> unitOrder;
    private Object unitOrderFor;

    List<String> unitOrder() {
        if (unitOrder != null && unitOrderFor == data) return unitOrder;
        List<String> us = new ArrayList<>(data.unitInfo.keySet());
        Collections.sort(us, (x, y) -> {
            Data.Unit ux = data.units.get(x), uy = data.units.get(y);
            int cx = ux == null ? 0 : ux.cost, cy = uy == null ? 0 : uy.cost;
            return cx != cy ? cx - cy : unitName(x).compareTo(unitName(y));
        });
        unitOrder = us; unitOrderFor = data;
        return us;
    }

    /**
     * 유닛 탭 초상화 칸 (모양은 예전 그대로). 검색 글자 하나·코스트 칩 하나 바꿀 때마다 60여 칸을 새로 만들던 것을
     * 증강 칩처럼 데이터·테마·글자 크기가 같으면 만든 칸을 다시 씀
     */
    private final Map<String, View> unitCells = new java.util.HashMap<>();
    private Object unitCellsFor;

    private View unitCell(String u) {
        Object key = java.util.Arrays.asList(data, Prefs.theme, Prefs.accent, Ui.scale, Ui.density);
        if (!key.equals(unitCellsFor)) { unitCells.clear(); unitCellsFor = key; }
        View got = unitCells.get(u);
        if (got != null) return got;
        Widgets.IconRow ic = new Widgets.IconRow(ctx, 38, true);
        ic.es.add(Widgets.unitEntry(data, u, null, null, null));
        ic.setOnClickListener(x -> itemAug.openUnit(u));
        unitCells.put(u, ic);
        return ic;
    }

    /** 코스트 칩: 데이터에 있는 코스트만 (7코 등 시즌마다 다름 — 예전엔 1~5코만 있었음, 유닛 탭·빌더 같이 씀, 12-29 사용자) */
    static String[][] costChips(Data data) {
        java.util.TreeSet<Integer> cs = new java.util.TreeSet<>();
        for (Data.Unit du : data.units.values()) if (du.cost > 0) cs.add(du.cost);
        String[][] costs = new String[cs.size() + 1][];
        costs[0] = new String[]{"0", "전체"};
        int i = 1;
        for (int c : cs) costs[i++] = new String[]{String.valueOf(c), c + "코"};
        return costs;
    }

    private void renderUnits(LinearLayout v) {
        LinearLayout top = Ui.col(ctx);
        top.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(4));
        top.addView(nameFilter("챔피언 이름 검색"));
        String[][] costs = costChips(data);
        top.addView(hscroll(chipRowQuick(costs, String.valueOf(Prefs.unitCost), i -> Prefs.unitCost = Integer.parseInt(costs[i][0]))), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        v.addView(top);
        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = Ui.col(ctx);
        body.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(10), Ui.dp(10));
        sv.addView(body);
        tierScroller = sv;
        tierRefresh = () -> {
            body.removeAllViews();
            List<String> us = unitOrder();
            int lastCost = -1, shown = 0;
            Widgets.Flow fl = null;
            for (String u : us) {
                Data.Unit du = data.units.get(u);
                if (du == null || (Prefs.unitCost != 0 && du.cost != Prefs.unitCost) || !nameMatch(du.name)) continue;
                if (du.cost != lastCost) {
                    lastCost = du.cost;
                    TextView h = Ui.line(ctx, du.cost + "코스트", 12, Ui.costColor(du.cost), true);
                    h.setPadding(0, Ui.dp(shown == 0 ? 2 : 10), 0, Ui.dp(4));
                    body.addView(h);
                    fl = new Widgets.Flow(ctx, 6, 6);
                    body.addView(fl);
                }
                View ic = unitCell(u);
                if (ic.getParent() instanceof ViewGroup) ((ViewGroup) ic.getParent()).removeView(ic); // 앞 목록에서 떼어 다시 씀
                fl.addView(ic);
                shown++;
            }
            if (shown == 0) body.addView(note("조건에 맞는 챔피언이 없습니다."));
        };
        tierRefresh.run();
        v.addView(sv, Ui.lpw(-1, 0, 1));
        setContent(v);
    }

    private void renderUnit() {
        String u = Prefs.unitPick;
        Data.Unit du = data.units.get(u);
        Data.UnitInfo ui = data.unitInfo.get(u);
        LinearLayout v = Ui.col(ctx);
        LinearLayout h = header();
        h.addView(circleBtn("‹", x -> itemAug.goBack()), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        Widgets.IconRow ic = new Widgets.IconRow(ctx, 34, false);
        ic.es.add(Widgets.unitEntry(data, u, null, null, null));
        h.addView(ic);
        LinearLayout nc = Ui.col(ctx);
        nc.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
        nc.addView(Ui.line(ctx, du.name, 16, Ui.TX, true));
        StringBuilder tr = new StringBuilder(du.cost + "코스트");
        for (String t : du.traits) { Data.Trait dt = data.traits.get(t); if (dt != null) tr.append(" · ").append(dt.name); }
        TextView tt = Ui.line(ctx, tr, 11, Ui.TX2, false);
        tt.setPadding(0, Ui.dp(3), 0, 0);
        nc.addView(tt);
        h.addView(nc, Ui.lpw(0, -2, 1));
        h.addView(circleBtn("✕", x -> svc.closePanel()));
        v.addView(h);

        LinearLayout b = bodyCol();
        ChampSkill.attach(this, b, u, du.name); // 맨 위 스킬 카드 (자료 못 받으면 안 보임)
        if (ui != null) {
            b.addView(statStrip(new String[][]{{Ui.f2(ui.avg), "평균 등수"}, {Ui.pct(ui.pick), "게임당 등장"}, {String.format(Locale.ROOT, "%,d", ui.n), "분석 판수"}},
                    new int[]{Ui.avgColor(ui.avg), Ui.TX, Ui.TX}), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, data.multiRank() ? 2 : 8));
            if (data.multiRank()) b.addView(note(data.selLabel() + " 기준 · 삼신기·아이템은 전체 랭크 통계"), Ui.margins(Ui.lp(-1, -2), 4, 0, 0, 8));
            // 삼신기: 아이템으로 거르기 · 처음 6개 + 전체 보기 (12-30 사용자)
            LinearLayout bc = card(b, "삼신기", "아이템 3개 조합 · 오른쪽 = 평균 등수 · 판 수가 적으면 등수가 흔들릴 수 있음");
            List<Data.Build> ubs = new ArrayList<>();
            for (Data.Build bd : ui.builds) if (!Data.hasComponent(bd.items)) ubs.add(bd); // 재료가 섞인 벌은 뺌 (12-22)
            if (!u.equals(buildPickUnit)) { buildPickUnit = u; buildPick = null; buildAll = false; } // 다른 유닛으로 오면 거르기 풂
            if (ubs.isEmpty()) bc.addView(note("아이템 3개 조합 통계가 아직 부족합니다."));
            else {
                LinearLayout inner = Ui.col(ctx);
                bc.addView(inner, Ui.lp(-1, -2));
                buildCardRedraw = () -> drawBuildInner(inner, ubs);
                buildCardView = bc;
                buildCardRedraw.run();
            }
            if (ui.niN != null) {
                long tot = 0;
                for (int k = 0; k < 4; k++) tot += ui.niN[k];
                if (tot > 0) {
                    LinearLayout nc2 = card(b, "아이템 개수별 성적", "위 = 평균 등수 · 아래 = 판 비중");
                    String[][] cells = new String[4][];
                    int[] cols = new int[4];
                    for (int k = 0; k < 4; k++) {
                        boolean ok = ui.niN[k] > 0;
                        cells[k] = new String[]{ok ? Ui.f2(ui.niAvg[k]) : "-", "아이템 " + k + "개 · " + Ui.pct0(ui.niN[k] / (float) tot)};
                        cols[k] = ok ? Ui.avgColor(ui.niAvg[k]) : Ui.TX3;
                    }
                    nc2.addView(statStrip(cells, cols));
                    if (!itemAug.sameBasis(data.unitDistRank, data.unitDistDays))
                        nc2.addView(note("고른 랭크·기간과 상관없이 " + ItemAugFeature.basis(data.unitDistRank, data.unitDistDays) + " 기준입니다."), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
                }
            }
            List<String> uis = new ArrayList<>();
            for (String it : ui.items) if (!Data.isComponent(it)) uis.add(it); // 재료는 뺌
            if (!uis.isEmpty()) {
                LinearLayout ic2 = card(b, "자주 드는 아이템", "왼쪽일수록 많이 씀");
                Widgets.IconRow ir = new Widgets.IconRow(ctx, 30, true);
                for (String it : uis) ir.es.add(Widgets.itemEntry(data, it, null));
                ir.tap = itemAug.nav;
                ic2.addView(ir);
            }
            itemStatCard(b, u, ubs); // 아이템별 성적 (12-30 사용자)
        }
        // 이 챔피언을 쓰는 덱
        List<Data.Comp> cs = new ArrayList<>();
        for (Data.Comp c : data.comps) if (Arrays.asList(c.units).contains(u)) cs.add(c);
        Collections.sort(cs, (x, y) -> Float.compare(x.avg, y.avg));
        LinearLayout dc = card(b, "이 챔피언을 쓰는 덱", cs.size() + "개 · 누르면 이동");
        if (cs.isEmpty()) dc.addView(note("메타 덱의 최종 구성에 들어가지 않는 챔피언입니다."));
        Set<String> hl = new HashSet<>(Collections.singletonList(u));
        for (Data.Comp c : cs) {
            LinearLayout r = Ui.row(ctx);
            r.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(6));
            r.setBackground(Ui.round(Ui.BG2, 8));
            r.addView(Ui.badge(ctx, c.tier));
            LinearLayout mc = Ui.col(ctx);
            mc.setPadding(Ui.dp(8), 0, Ui.dp(6), 0);
            mc.addView(Ui.line(ctx, c.name, 13, Ui.TX, true));
            Widgets.IconRow ur = new Widgets.IconRow(ctx, 24, false);
            ur.oneLine = true;
            for (String x : c.units) ur.es.add(Widgets.unitEntry(data, x, starSet(c), null, hl));
            mc.addView(ur, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
            r.addView(mc, Ui.lpw(0, -2, 1));
            r.addView(Ui.line(ctx, Ui.f2(c.avg), 15, Ui.avgColor(c.avg), true));
            r.setOnClickListener(x -> openComp(c.id));
            dc.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 5));
        }
        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(b);
        unitScroll = sv; // 아이템별 성적 줄을 누르면 삼신기 카드로 올리기 (12-30 사용자)
        v.addView(sv, Ui.lpw(-1, 0, 1));
        setContent(v);
    }

    // ---- 유닛 상세: 삼신기 거르기 · 아이템별 성적 (12-30 사용자) ----

    /** 삼신기 거르기: 고른 아이템(null = 안 거름) · 어느 유닛 것인지 · 「전체 보기」를 눌렀는지 (앱을 켜 둔 동안 유지) */
    static String buildPick, buildPickUnit; static boolean buildAll;
    private Runnable buildCardRedraw;
    private View buildCardView;
    private ScrollView unitScroll;
    /** 판 수가 이보다 적은 삼신기 줄은 판 수 글자를 흐리게 */
    private static final int BUILD_FEW = 30;
    /** 거르지 않을 때 처음 보이는 삼신기 줄 수 */
    private static final int BUILD_FIRST = 6;

    /** 삼신기 카드 속: 아이템 거르기 줄 · 정렬 칩 · 줄들 · 전체 보기 */
    private void drawBuildInner(LinearLayout inner, List<Data.Build> ubs) {
        inner.removeAllViews();
        // 거르기 아이콘 줄: 이 유닛 삼신기에 나오는 아이템 (판 수 많은 순)
        Map<String, Integer> cnt = new LinkedHashMap<>();
        for (Data.Build bd : ubs) for (String it : new java.util.LinkedHashSet<>(Arrays.asList(bd.items))) if (!Data.isComponent(it)) cnt.merge(it, bd.n, Integer::sum);
        List<String> its = new ArrayList<>(cnt.keySet());
        its.sort((x, y) -> Integer.compare(cnt.get(y), cnt.get(x)));
        inner.addView(Ui.line(ctx, buildPick == null ? "아이템으로 거르기" : "「" + itemName(buildPick) + "」과 같이 넣을 두 개 · 다시 누르면 풂", 11, Ui.TX2, true), Ui.margins(Ui.lp(-2, -2), 0, 0, 0, 4));
        LinearLayout fr = Ui.row(ctx);
        for (String it : its) {
            boolean on = it.equals(buildPick);
            FrameLayout cell = new FrameLayout(ctx);
            cell.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(3), Ui.dp(3));
            cell.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 8) : null);
            Widgets.IconRow ic = new Widgets.IconRow(ctx, 28, false);
            ic.es.add(Widgets.itemEntry(data, it, null));
            cell.addView(ic);
            if (buildPick != null && !on) cell.setAlpha(0.55f);
            View hit = new View(ctx); // 아이콘이 누르기를 가져가지 않게 위에 덮음 (거르기 전용)
            hit.setOnClickListener(x -> pickBuildItem(on ? null : it));
            cell.addView(hit, new FrameLayout.LayoutParams(-1, -1));
            fr.addView(cell, Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
        }
        inner.addView(hscroll(fr), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        List<Data.Build> src = new ArrayList<>();
        for (Data.Build bd : ubs) if (buildPick == null || Arrays.asList(bd.items).contains(buildPick)) src.add(bd);
        if (src.isEmpty()) { inner.addView(note("이 아이템이 든 삼신기 자료가 아직 부족합니다.")); return; }
        // 정렬 칩: 판 수 순 · 평균 등수 순 — 누르면 아래 줄만 다시 (12-29 사용자)
        LinearLayout sortRow = Ui.row(ctx);
        LinearLayout buildList = Ui.col(ctx);
        List<TextView> chips = new ArrayList<>();
        for (String[] so : BUILD_SORTS) {
            TextView ch = Ui.chip(ctx, so[1], so[0].equals(buildSort));
            ch.setOnClickListener(x -> {
                if (so[0].equals(buildSort)) return;
                buildSort = so[0];
                for (int i = 0; i < chips.size(); i++) Ui.chipStyle(chips.get(i), BUILD_SORTS[i][1], BUILD_SORTS[i][0].equals(buildSort));
                fillBuilds(buildList, src);
            });
            chips.add(ch);
            sortRow.addView(ch, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
        }
        inner.addView(sortRow, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        inner.addView(buildList, Ui.lp(-1, -2));
        fillBuilds(buildList, src);
        if (buildPick == null && !buildAll && src.size() > BUILD_FIRST) {
            TextView more = Ui.button(ctx, "전체 보기 (" + src.size() + "개)");
            more.setOnClickListener(x -> { buildAll = true; buildCardRedraw.run(); });
            inner.addView(more, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
        }
    }

    /** 거르기 아이템 바꾸기: 고르면 정렬을 평균 등수 순으로 (같이 넣을 두 개는 등수로 보는 게 자연스러움) */
    private void pickBuildItem(String it) {
        buildPick = it;
        if (it != null) buildSort = "avg";
        if (buildCardRedraw != null) buildCardRedraw.run();
    }

    // 아이템별 성적: 아이템 상세의 챔피언별 성적(itemUnits)을 이 유닛 기준으로 뒤집음
    static String itemStatSort = "avg";
    static final String[][] ITEM_STAT_SORTS = {{"avg", "평균 등수"}, {"n", "판 수"}, {"tier", "등급"}};
    private static final int ITEM_STAT_FIRST = 10;

    private static int tierRankOf(String t) { int i = t == null || t.isEmpty() ? -1 : "SABCD".indexOf(t); return i < 0 ? 9 : i; }

    private void itemStatCard(LinearLayout b, String u, List<Data.Build> ubs) {
        if (data.itemUnits.isEmpty()) return;
        List<Data.ItemUnit> rows = new ArrayList<>();
        Map<Data.ItemUnit, String> itemOf = new HashMap<>();
        for (Map.Entry<String, Data.ItemUnit[]> e : data.itemUnits.entrySet()) {
            if (Data.isComponent(e.getKey()) || !data.items.containsKey(e.getKey())) continue; // 재료는 뺌
            for (Data.ItemUnit x : e.getValue()) if (u.equals(x.unit)) { rows.add(x); itemOf.put(x, e.getKey()); }
        }
        if (rows.isEmpty()) return;
        Set<String> inBuilds = new HashSet<>();
        for (Data.Build bd : ubs) inBuilds.addAll(Arrays.asList(bd.items));
        LinearLayout cd = card(b, "아이템별 성적", "이 아이템을 들었을 때 · 줄 = 같이 넣을 삼신기 · 아이콘 = 아이템 상세");
        if (!itemAug.sameBasis(data.itemUnitsRank, data.itemUnitsDays))
            cd.addView(note("고른 랭크·기간과 상관없이 " + ItemAugFeature.basis(data.itemUnitsRank, data.itemUnitsDays) + " 기준입니다."), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        LinearLayout sortRow = Ui.row(ctx);
        LinearLayout list = Ui.col(ctx);
        boolean[] all = {false};
        Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            List<Data.ItemUnit> rs = new ArrayList<>(rows);
            if ("n".equals(itemStatSort)) rs.sort((x, y) -> Integer.compare(y.n, x.n));
            else if ("tier".equals(itemStatSort)) rs.sort((x, y) -> tierRankOf(x.tier) != tierRankOf(y.tier) ? Integer.compare(tierRankOf(x.tier), tierRankOf(y.tier)) : Float.compare(x.avg, y.avg));
            else rs.sort((x, y) -> Float.compare(x.avg, y.avg));
            list.removeAllViews();
            int show = all[0] ? rs.size() : Math.min(ITEM_STAT_FIRST, rs.size());
            for (int i = 0; i < show; i++) {
                Data.ItemUnit x = rs.get(i);
                String it = itemOf.get(x);
                View r = itemStatRow(x, it);
                // 줄 누르기: 이 아이템이 든 삼신기가 있으면 위 삼신기 카드를 그 아이템으로 거르고 올라감, 없으면 아이템 상세
                r.setOnClickListener(v0 -> {
                    if (inBuilds.contains(it) && buildCardRedraw != null) {
                        pickBuildItem(it);
                        if (unitScroll != null && buildCardView != null) unitScroll.post(() -> unitScroll.smoothScrollTo(0, Math.max(0, buildCardView.getTop() - Ui.dp(4))));
                    } else itemAug.nav.on('i', it);
                });
                list.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 5));
            }
            if (!all[0] && rs.size() > ITEM_STAT_FIRST) {
                TextView more = Ui.button(ctx, "전체 보기 (" + rs.size() + "개)");
                more.setOnClickListener(v0 -> { all[0] = true; fill[0].run(); });
                list.addView(more, Ui.lp(-1, -2));
            }
        };
        List<TextView> chips = new ArrayList<>();
        for (String[] so : ITEM_STAT_SORTS) {
            TextView ch = Ui.chip(ctx, so[1], so[0].equals(itemStatSort));
            ch.setOnClickListener(x -> {
                if (so[0].equals(itemStatSort)) return;
                itemStatSort = so[0];
                for (int i = 0; i < chips.size(); i++) Ui.chipStyle(chips.get(i), ITEM_STAT_SORTS[i][1], ITEM_STAT_SORTS[i][0].equals(itemStatSort));
                fill[0].run();
            });
            chips.add(ch);
            sortRow.addView(ch, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
        }
        cd.addView(sortRow, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        cd.addView(list, Ui.lp(-1, -2));
        fill[0].run();
    }

    /** 아이템 한 줄: [등급] 아이콘 이름 / 판 수 … 평균 등수 / 등수 변화 (아이템 상세 「챔피언별 성적」 줄과 같은 모양) */
    private View itemStatRow(Data.ItemUnit x, String it) {
        LinearLayout r = Ui.row(ctx);
        r.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(6), Ui.dp(5));
        r.setBackground(Ui.round(Ui.BG2, 8));
        TextView bd = Ui.badge(ctx, x.tier == null || x.tier.isEmpty() ? "-" : x.tier);
        bd.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
        r.addView(bd);
        Widgets.IconRow ic = new Widgets.IconRow(ctx, 32, false);
        ic.es.add(Widgets.itemEntry(data, it, null));
        ic.tap = itemAug.nav; // 아이콘은 늘 아이템 상세
        r.addView(ic, Ui.margins(Ui.lp(-2, -2), 6, 0, 8, 0));
        LinearLayout mid = Ui.col(ctx);
        mid.addView(Ui.line(ctx, itemName(it), 13.5f, Ui.TX, true));
        TextView s1 = Ui.line(ctx, String.format(Locale.ROOT, "%,d판", x.n), 10.5f, Ui.TX3, false);
        s1.setPadding(0, Ui.dp(2), 0, 0);
        mid.addView(s1);
        r.addView(mid, Ui.lpw(0, -2, 1));
        LinearLayout st = Ui.col(ctx);
        st.setGravity(Gravity.END);
        TextView a = Ui.line(ctx, Ui.f2(x.avg), 15, Ui.avgColor(x.avg), true);
        a.setGravity(Gravity.END);
        st.addView(a);
        TextView s3 = Ui.line(ctx, "등수 변화 " + (x.delta > 0 ? "+" : "") + Ui.f2(x.delta), 10, x.delta < 0 ? Ui.GOOD : x.delta > 0 ? Ui.BAD : Ui.TX3, false);
        s3.setGravity(Gravity.END);
        st.addView(s3);
        r.addView(st);
        return r;
    }

    // ================= 상세 화면 =================

    void openComp(String id) {
        if (!"list".equals(Prefs.screen)) itemAug.push(); // 유닛·아이템·증강·다른 조합 상세에서 왔으면 뒤로 가기로 돌아가게
        if (!id.equals(Prefs.compId)) { Prefs.level = "early"; Prefs.tab = "options"; Prefs.boardPick = -1; Prefs.embPick = null; }
        Prefs.compId = id;
        Prefs.screen = "detail";
        render();
    }

    /** 작은 통계 칸 (큰 숫자 + 설명) */
    View statMini(String big, String small, int color) {
        LinearLayout c = Ui.col(ctx);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView a = Ui.line(ctx, big, 14.5f, color, true);
        TextView s = Ui.line(ctx, small, 10, Ui.TX2, false);
        s.setPadding(0, Ui.dp(2), 0, 0);
        c.addView(a); c.addView(s);
        c.setPadding(Ui.dp(6), 0, Ui.dp(6), 0);
        return c;
    }

    /** 조합 상세 칸을 읽고 있는 데이터 (나눈 데이터를 처음 열 때, 없으면 null) */
    private Data detailLoadingFor;

    /** 나눈 데이터: 조합 상세 칸을 처음 열 때 백그라운드에서 읽고 다시 그림 (읽는 동안 「불러오는 중」) */
    private void loadDetailThen() {
        setContent(Ui.text(ctx, "  조합 상세 불러오는 중...", 13, Ui.TX2, false));
        Data d = data;
        if (detailLoadingFor == d) return;
        detailLoadingFor = d;
        new Thread(() -> {
            d.loadDetail(ctx.getApplicationContext());
            main.post(() -> {
                if (detailLoadingFor == d) detailLoadingFor = null;
                if (d.detailError != null) toast(d.detailError);
                if (root != null && data == d) render();
            });
        }, "fw-detail").start();
    }

    private void renderDetail() {
        if (!data.detailReady()) { loadDetailThen(); return; }
        Data.Comp c = data.byId.get(Prefs.compId);
        if (reuseDetailShell(c)) return;
        String shellKey = detailShellKey(c);
        Set<String> stars = starSet(c);
        boolean wide = widthDp >= 460;
        LinearLayout v = Ui.col(ctx);

        // 머리줄: ‹ [S] 이름·태그 … 고정 · 팀코드 · ✕
        LinearLayout h = header();
        h.addView(circleBtn("‹", x -> itemAug.goBack()), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        h.addView(Ui.badge(ctx, c.tier));
        LinearLayout nc = Ui.col(ctx);
        nc.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
        nc.addView(Ui.line(ctx, c.name, 15, Ui.TX, true));
        LinearLayout tags = Ui.row(ctx);
        tags.setPadding(0, Ui.dp(3), 0, 0);
        tags.addView(Ui.tag(ctx, Ui.levelling(c.lvl), Ui.AC), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
        tags.addView(Ui.tag(ctx, Ui.diff(c.diff), Ui.diffColor(c.diff)), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
        if (data.isNewComp(c)) tags.addView(Ui.tag(ctx, "신규", Ui.GOOD), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0)); // 이번 패치에 처음 나타난 조합 (12-30 사용자)
        { View at = academyTierTag(c); if (at != null) tags.addView(at, Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0)); } // TFT Academy 등급
        if (c.situ) { View key = situKey(c, 18, true); tags.addView(key != null ? key : Ui.tag(ctx, "상황별", Ui.TX2)); }
        if (shortH()) {
            TextView sm = Ui.line(ctx, "평균 " + Ui.f2(c.avg) + " · 픽률 " + Ui.f2(c.pick) + " · 승률 " + Ui.pct(c.win) + " · 순방률 " + Ui.pct0(c.top4), 11.5f, Ui.TX2, false);
            tags.addView(sm, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        }
        nc.addView(hscroll(tags));
        h.addView(nc, Ui.lpw(0, -2, 1));
        boolean pinned = Prefs.pins.contains(c.id);
        TextView pin = pinned ? Ui.primary(ctx, "📌 고정됨") : Ui.button(ctx, "📌 고정");
        pin.setOnClickListener(x -> { Prefs.togglePin(c.id); render(); });
        h.addView(pin, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
        TextView code = Ui.primary(ctx, "📋 팀코드");
        code.setOnClickListener(x -> {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("TFT team code", c.code));
            code.setText("✓ 복사됨");
            toast("팀 코드를 복사했습니다. 게임 팀 플래너에 붙여넣으세요");
        });
        h.addView(code, Ui.margins(Ui.lp(-2, -2), 0, 0, 8, 0));
        // 빌더로 가져오기: 최종 덱(별·아이템)을 빌더에 담음. 낮은 화면은 덱 줄이 없어 머리줄에
        TextView toBuilder = Ui.button(ctx, "빌더로");
        toBuilder.setOnClickListener(x -> { BuilderFeature.importComp(ctx, data, c); toast("빌더로 가져왔습니다"); render(); });
        if (shortH()) h.addView(toBuilder, Ui.margins(Ui.lp(-2, -2), 0, 0, 8, 0));
        // 증강 비교: 이 조합에서 증강 2~3개를 골라 비교 (CompAugFeature)
        TextView augCmp = Ui.button(ctx, "증강 비교");
        augCmp.setOnClickListener(x -> openCompAug(c.id, null));
        if (shortH()) h.addView(augCmp, Ui.margins(Ui.lp(-2, -2), 0, 0, 8, 0));
        // 이름 칸이 64dp(15sp 굵은 글자 4자)도 안 남으면 (글자 「아주 크게」·작은 패널) 단추들을 머리줄 아래 줄로 내림.
        // 그대로 두면 이름이 「…」만 남고, 가로 화면(단추 4개)에서는 ✕ 가 패널 밖으로 밀려 안 보임
        List<View> acts = new ArrayList<>(Arrays.asList(pin, code));
        if (shortH()) { acts.add(toBuilder); acts.add(augCmp); }
        int used = Ui.dp(10 + 8 + 34 + 8 + 28 + 34); // 머리줄 좌우 안쪽 여백 · ‹ · 티어 · ✕
        for (View a : acts) used += Ui.wrapW(a);
        Widgets.Flow actsRow = null;
        if (Ui.dp(widthDp) - used < Ui.dp(64)) {
            actsRow = new Widgets.Flow(ctx, 6, 6);
            actsRow.setPadding(Ui.dp(10), 0, Ui.dp(8), Ui.dp(6));
            for (View a : acts) { h.removeView(a); actsRow.addView(a); }
        }
        h.addView(circleBtn("✕", x -> svc.closePanel()));
        v.addView(h);
        if (actsRow != null) v.addView(actsRow);

        // 최종 덱 (별·아이템 포함) + 통계
        LinearLayout deck = wide ? Ui.row(ctx) : Ui.col(ctx);
        deck.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(6));
        AcademyComps.Match acad = academyOn(c);
        // 「TFT Academy」면 그 가이드의 최종 구성(아이템·★3)으로 (12-30 사용자)
        Widgets.IconRow dk = acad != null ? academyUnitsRow(acad.g.units, 30, true) : Widgets.units(ctx, data, c.units, 30, true, stars, c, null);
        dk.tap = itemAug.nav; // 챔피언 → 유닛 화면, 아래 작은 아이템 → 아이템 상세
        deck.addView(dk, wide ? Ui.lpw(0, -2, 1) : Ui.lp(-1, -2));
        LinearLayout st = Ui.row(ctx);
        st.addView(statMini(Ui.f2(c.avg), "평균 등수", Ui.avgColor(c.avg)));
        st.addView(statMini(Ui.f2(c.pick), "픽률", Ui.TX));
        st.addView(statMini(Ui.pct(c.win), "승률", Ui.TX));
        st.addView(statMini(Ui.pct(c.top4), "순방률", Ui.TX));
        if (!shortH()) st.addView(toBuilder, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        if (!shortH()) st.addView(augCmp, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        deck.addView(st, wide ? Ui.lp(-2, -2) : Ui.margins(Ui.lp(-2, -2), 0, 4, 0, 0));
        if (!wide && !shortH()) {
            // 좁은 세로 패널: 숫자 4칸 + 단추 2개(약 360dp)가 한 줄을 넘으면 「증강 비교」가 「…」로 눌림 → 단추만 아랫줄로
            int need = 0;
            for (int i = 0; i < st.getChildCount(); i++) need += Ui.wrapW(st.getChildAt(i));
            if (need > Ui.dp(widthDp - 20)) {
                st.removeView(toBuilder); st.removeView(augCmp);
                LinearLayout br = Ui.row(ctx);
                br.addView(toBuilder, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
                br.addView(augCmp, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
                deck.addView(br, Ui.margins(Ui.lp(-2, -2), 0, 6, 0, 0));
            }
        }
        if (!shortH()) v.addView(deck); // 낮은 화면: 덱은 배치판·유닛 탭에서 보이므로 생략

        // 탭 (밑줄 강조)
        LinearLayout tabs = Ui.row(ctx);
        tabs.setPadding(Ui.dp(4), 0, Ui.dp(4), 0);
        HorizontalScrollView tabsScroll = hscroll(tabs);
        v.addView(tabsScroll);
        v.addView(Ui.divider(ctx));

        // 탭 내용 자리: 탭을 바꾸거나 탭 안에서 고를 때는 이 자리만 다시 채움 (머리줄·덱은 그대로 둠)
        FrameLayout bodyHost = new FrameLayout(ctx);
        v.addView(bodyHost, Ui.lpw(-1, 0, 1));
        detailShell = v; detailTabs = tabs; detailTabsScroll = tabsScroll; detailBody = bodyHost; detailCode = code;
        detailShellKey = shellKey;
        drawDetailTabs(c);
        drawDetailBody(c, null);
        setContent(v);
        // 고른 탭이 가로로 가려져 있으면 보이게 (좁은 화면에서 「카운터」를 고른 뒤 다시 그리면 왼쪽 끝으로 돌아가 안 보이던 것)
        TextView sel = detailTabSel;
        if (sel != null) tabsScroll.post(() -> { if (sel.getRight() > tabsScroll.getWidth()) tabsScroll.scrollTo(sel.getLeft() - Ui.dp(24), 0); });
    }

    // ---- 조합 상세: 머리줄·덱은 두고 탭·내용만 다시 그리기 ----
    // 예전엔 탭을 누르거나 탭 안의 레벨·보드를 고를 때마다 머리줄(단추 폭을 재는 측정 포함)·덱까지 전부 새로 만듦

    private View detailShell;
    private String detailShellKey;
    private LinearLayout detailTabs;
    private HorizontalScrollView detailTabsScroll;
    private FrameLayout detailBody;
    private TextView detailCode, detailTabSel;
    private String detailBodyTab;

    /** 머리줄·덱 모양을 바꾸는 것들: 조합·고정 여부·패널 크기·랭크·기간·테마·글자 크기 (drawnKey) · 데이터 */
    private String detailShellKey(Data.Comp c) {
        AcademyComps.Match am = academyOn(c); // 출처(통계 / TFT Academy)가 바뀌면 덱 줄이 바뀜
        return c.id + "|" + Prefs.pins.contains(c.id) + "|" + widthDp + "|" + heightDp + "|" + drawnKey + "|" + System.identityHashCode(data) + "|" + (am == null ? "-" : am.g.slug);
    }

    /** 지금 붙어 있는 조합 상세 틀을 그대로 쓸 수 있으면 탭·내용만 다시 그리고 true */
    private boolean reuseDetailShell(Data.Comp c) {
        if (detailShell == null || detailShell.getParent() != root || !detailShellKey(c).equals(detailShellKey)) return false;
        if (detailCode != null) detailCode.setText("📋 팀코드"); // 예전처럼 다시 그리면 「✓ 복사됨」은 원래 글자로
        boolean tabChanged = !Prefs.tab.equals(detailBodyTab);
        drawDetailTabs(c);
        drawDetailBody(c, tabChanged ? null : detailBody.getChildAt(0));
        if (tabChanged) fadeIn(detailBody.getChildAt(0));
        return true;
    }

    private void drawDetailTabs(Data.Comp c) {
        String[][] ts = {{"options", "선택지 & 빠른 시작"}, {"items", "유닛 & 아이템"}, {"traits", "특성 & 통계"},
                {"pro", "프로 증강 & 팁"}, {"counters", "카운터"}};
        boolean valid = false;
        for (String[] t : ts) if (t[0].equals(Prefs.tab)) valid = true;
        if (!valid) Prefs.tab = "options";
        detailTabs.removeAllViews();
        detailTabSel = null;
        // 맨 앞 「통계 / TFT Academy」 전환: 짝이 있는 조합에만 (받는 중·실패일 때는 흐린 단추·다시 받기로) (12-30 사용자)
        loadAcademyTiers();
        int aset = academySet();
        boolean noList = AcademyComps.cached(aset) == null;
        if (academyMatch(c) != null || (aset > 0 && noList && (AcademyComps.loading(aset) || AcademyComps.recentlyFailed(aset)))) {
            detailTabs.addView(srcSwitch(true), Ui.margins(Ui.lp(-2, -2), 6, 0, 6, 0));
            View sep = new View(ctx); sep.setBackgroundColor(Ui.LN);
            detailTabs.addView(sep, Ui.margins(Ui.lp(Math.max(1, Ui.dp(1)), Ui.dp(20)), 0, 0, 2, 0));
        }
        if (academyOn(c) != null) {
            // Academy 화면에는 아래 탭이 없음 — 탭 줄 높이는 통계와 같게(안 보이는 탭 하나), 그래야 배치판이 같은 자리에 (12-30 사용자)
            TextView ph = Ui.line(ctx, "선택지", 12.5f, Ui.TX2, false);
            ph.setPadding(Ui.dp(10), Ui.dp(7), Ui.dp(10), Ui.dp(9));
            ph.setVisibility(View.INVISIBLE);
            detailTabs.addView(ph);
            return;
        }
        for (String[] t : ts) {
            boolean on = t[0].equals(Prefs.tab);
            TextView tv = Ui.line(ctx, t[1], 12.5f, on ? Ui.AC : Ui.TX2, on);
            tv.setPadding(Ui.dp(10), Ui.dp(7), Ui.dp(10), Ui.dp(9));
            if (on) { tv.setBackground(Ui.underline(Ui.AC)); detailTabSel = tv; }
            tv.setOnClickListener(x -> { if (t[0].equals(Prefs.tab)) return; Prefs.tab = t[0]; Prefs.boardPick = -1; render(); });
            detailTabs.addView(tv);
        }
    }

    /** 탭 내용. old = 같은 탭을 다시 그릴 때 앞의 내용 (스크롤 위치를 이어 받음 — 예전엔 탭 안에서 고르면 맨 위로 튐) */
    private void drawDetailBody(Data.Comp c, View old) {
        AcademyComps.Match am = academyOn(c);
        if (am != null) { // 「TFT Academy」: 탭 대신 Academy 화면 (12-30 사용자)
            detailBody.removeAllViews();
            detailBody.addView(academyView(am.g), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            detailBodyTab = "academy";
            return;
        }
        View body;
        switch (Prefs.tab) {
            case "items": body = tabItems(c); break;
            case "traits": body = tabTraits(c); break;
            case "pro": body = tabPro(c); break;
            case "counters": body = tabCounters(c); break;
            default: body = tabOptions(c);
        }
        View put;
        if ("options".equals(Prefs.tab)) put = body; // 선택지 탭은 안에서 따로 스크롤 (배치 고정)
        else {
            ScrollView sv = new ScrollView(ctx);
            sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            sv.setFillViewport(true);
            sv.addView(body);
            int y = old instanceof ScrollView ? old.getScrollY() : 0;
            if (y > 0) sv.post(() -> sv.scrollTo(0, y));
            put = sv;
        }
        detailBody.removeAllViews();
        detailBody.addView(put, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        detailBodyTab = Prefs.tab;
    }

    // 선택지 탭 왼쪽 목록의 스크롤 위치 (선택을 바꿔 다시 그려도 그 자리에 머물게)
    private String optScrollKey = "";
    private int optScrollY = 0;

    private ScrollView keptScroll(View content, String key) {
        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(content);
        if (!key.equals(optScrollKey)) { optScrollKey = key; optScrollY = 0; }
        int y = optScrollY;
        if (y > 0) sv.post(() -> sv.scrollTo(0, y));
        sv.setOnScrollChangeListener((vv, x, ny, ox, oy) -> optScrollY = ny);
        return sv;
    }

    private View levelUpRow(Data.Comp c) {
        LinearLayout lvl = Ui.row(ctx);
        lvl.setBaselineAligned(false); lvl.setGravity(Gravity.TOP); // ↻ 기호는 다른 글꼴이라 줄 높이가 달라서, 칸을 위에 맞춤
        for (int i = 0; i < c.levelUpLv.length; i++) {
            int L = c.levelUpLv[i];
            LinearLayout cell = Ui.col(ctx);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView lt = Ui.line(ctx, "Lv " + L, 10.5f, Ui.TX2, true);
            cell.addView(lt);
            TextView at = Ui.line(ctx, c.levelUpAt[i], 12.5f, Ui.AC, true);
            at.setPadding(0, Ui.dp(2), 0, Ui.dp(2));
            cell.addView(at);
            Float rr = c.rerolls.get(L);
            String rs = rr == null || rr < 0.5f ? "-" : "↻" + Math.round(rr) + "회"; // 그 레벨에서 한 판에 리롤한 평균 횟수
            boolean hot = rr != null && rr >= 10;
            cell.addView(Ui.line(ctx, rs, 11.5f, hot ? 0xFFFF9E45 : Ui.TX2, true));
            lvl.addView(cell, Ui.lpw(0, -2, 1));
        }
        return lvl;
    }

    /** 초밥집: 필요한 재료 아이템과 개수 (통계) */
    private View carouselRow(Data.Comp c, float size) {
        List<String> items = new ArrayList<>(), subs = new ArrayList<>();
        for (Data.ItemP p : c.carousel) { items.add(p.item); subs.add("×" + Math.max(1, Math.round(p.p))); }
        return carouselRow(items, subs, size);
    }

    /** 공동 선택 우선순위 줄: 아이템 아이콘 + 아래 작은 글(통계 「×개수」 / TFT Academy 「n순위」). 누르면 아이템 상세 — 두 화면이 같이 씀 */
    private View carouselRow(List<String> items, List<String> subs, float size) {
        Widgets.IconRow car = new Widgets.IconRow(ctx, size, false);
        for (int i = 0; i < items.size(); i++) car.es.add(Widgets.itemEntry(data, items.get(i), i < subs.size() ? subs.get(i) : null));
        car.tap = itemAug.nav;
        return car;
    }

    /** 레벨 탭: 위 "레벨 8", 아래 "40.0%" (그 레벨로 끝낸 비율). 선택되면 파란 글씨 + 밑줄 */
    private View levelTab(String big, String small, boolean on, View.OnClickListener l) {
        LinearLayout t = Ui.col(ctx);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(Ui.dp(7), Ui.dp(5), Ui.dp(7), Ui.dp(8));
        t.addView(Ui.line(ctx, big, 12.5f, on ? Ui.AC : Ui.TX, true));
        if (small != null) {
            TextView s = Ui.line(ctx, small, 10, on ? Ui.AC : Ui.TX3, false);
            s.setPadding(0, Ui.dp(2), 0, 0);
            t.addView(s);
        }
        if (on) t.setBackground(Ui.underline(Ui.AC));
        t.setOnClickListener(l);
        return t;
    }

    private View smallTitle(String s) {
        TextView t = Ui.line(ctx, s, 11.5f, Ui.TX2, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(8), 0, Ui.dp(4));
        return t;
    }

    // ---- 선택지 & 빠른 시작 ----

    private View tabOptions(Data.Comp c) {
        Set<String> stars = starSet(c);
        boolean wide = widthDp >= 460;
        LinearLayout two = wide ? Ui.row(ctx) : Ui.col(ctx);
        two.setGravity(Gravity.TOP);
        two.setPadding(Ui.dp(6), Ui.dp(4), Ui.dp(6), 0);
        LinearLayout leftHead = Ui.col(ctx); // 레벨 탭 (고정)
        LinearLayout left = Ui.col(ctx);     // 조합 목록 (스크롤)
        left.setPadding(0, 0, 0, Ui.dp(6));

        LinearLayout lv = Ui.row(ctx);
        List<String[]> lvTabs = new ArrayList<>();
        lvTabs.add(new String[]{"early", "초반", null});
        for (int L : c.options.keySet()) {
            if (L > 10) continue; // 10레벨까지만
            String pct = "-";
            for (int i = 0; i < c.finalLv.length; i++) if (c.finalLv[i] == L) pct = Ui.pct(c.finalPct[i]);
            lvTabs.add(new String[]{String.valueOf(L), "Lv " + L, pct});
        }
        lvTabs.add(new String[]{"custom", "✦ 사용자 지정", null});
        boolean valid = false;
        for (String[] t : lvTabs) if (t[0].equals(Prefs.level)) valid = true;
        if (!valid) Prefs.level = "early";
        for (String[] t : lvTabs)
            lv.addView(levelTab(t[1], t[2], t[0].equals(Prefs.level), x -> { Prefs.level = t[0]; Prefs.boardPick = -1; render(); }));
        leftHead.addView(hscroll(lv));
        leftHead.addView(Ui.divider(ctx), Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(1))), 0, 0, 0, 4));

        if (!"custom".equals(Prefs.level)) {
            View er = embRecommend(c); if (er != null) left.addView(er);
            View pv = ValueUp.plainCard(this, c); if (pv != null) left.addView(pv); // 밸류업 (상징 없이: 같은 특성 더 비싼 유닛, 없으면 숨김)
            View vu =ValueUp.detailCard(this, c); if (vu != null) left.addView(vu); // 상징 있을 때 밸류업 (캐리 그대로, 한 자리 바꿈)
        }

        String[] boardUnits = c.units;
        if ("early".equals(Prefs.level)) {
            int idx = 0;
            for (Map.Entry<Integer, Data.Early[]> e : c.early.entrySet()) {
                if (e.getValue().length == 0) continue;
                Data.Early best = e.getValue()[0];
                final int myIdx = idx;
                boolean on = Prefs.boardPick == idx;
                LinearLayout r = optionRow("레벨 " + e.getKey(), Widgets.units(ctx, data, best.u, 28, true, stars, null, null),
                        Ui.pct(best.win), "라운드 승률", on, Ui.TX);
                r.setOnClickListener(x -> { Prefs.boardPick = myIdx; render(); });
                left.addView(r);
                if (on) boardUnits = best.u;
                idx++;
            }
            if (idx == 0) left.addView(note("초반 데이터가 없습니다."));
        } else if ("custom".equals(Prefs.level)) {
            boardUnits = customView(c, left, stars, boardUnits);
        } else {
            int L = Integer.parseInt(Prefs.level);
            Data.Opt[] os = c.options.get(L);
            if (os != null) for (int i = 0; i < os.length && i < 6; i++) {
                Data.Opt o = os[i];
                final int k = i;
                boolean on = Prefs.boardPick == i || (Prefs.boardPick < 0 && i == 0);
                LinearLayout r = optionRow(data.optTraits(o), Widgets.units(ctx, data, o.u, 28, true, stars, null, null),
                        Ui.f2(o.avg), "평균 등수", on, Ui.avgColor(o.avg));
                r.setOnClickListener(x -> { Prefs.boardPick = k; render(); });
                left.addView(r);
                if (on) boardUnits = o.u;
            }
        }

        // 배치 (고정) · 그 밖의 정보 (레벨업 · 공동 선택 · 추천 증강)
        LinearLayout boardBox = Ui.col(ctx);
        boardBox.setGravity(Gravity.CENTER_HORIZONTAL);
        fillBoard(boardBox, c, boardUnits, stars); // 「배치」 + 출처 탭(통계 / TFT Academy) + 배치판
        LinearLayout right = Ui.col(ctx);
        right.setGravity(Gravity.CENTER_HORIZONTAL);
        right.setPadding(0, 0, 0, Ui.dp(6));
        right.addView(smallTitle("레벨업: " + Ui.levelling(c.lvl)));
        right.addView(levelUpRow(c), Ui.lp(-1, -2));
        right.addView(smallTitle("공동 선택 우선순위"));
        right.addView(carouselRow(c, 24));
        String[] topAugs = null;
        for (Data.Pro p : c.pro) if (p.tierLabel.length > 0 && p.tierAugs[0].length > 0) { topAugs = p.tierAugs[0]; break; }
        boolean proAugs = topAugs != null;
        if (topAugs == null && c.recAug.length > 0) topAugs = c.recAug; // 프로 추천이 없으면 통계 사이트 추천 (S·A)
        if (topAugs != null) {
            right.addView(smallTitle(proAugs ? "추천 증강 (프로)" : "추천 증강"));
            right.addView(augChips(Arrays.asList(topAugs), shortH() ? 4 : 0)); // TFT Academy 화면과 같은 증강 칩 (낮은 화면은 4개 + 더 보기)
        }

        String key = c.id + "|" + Prefs.level + "|" + Prefs.embPick + "|" + Prefs.customLv;
        if (wide) {
            // 왼쪽: 레벨 탭 고정 + 조합 목록만 스크롤 / 오른쪽: 배치는 맨 위에 고정, 나머지는 그 아래에서 스크롤
            LinearLayout lc = Ui.col(ctx);
            lc.addView(leftHead);
            lc.addView(keptScroll(left, key), Ui.lpw(-1, 0, 1));
            two.addView(lc, Ui.margins(Ui.lpw(0, -1, 1.2f), 0, 0, 8, 0));
            View d = new View(ctx); d.setBackgroundColor(Ui.LN);
            two.addView(d, Ui.lp(Math.max(1, Ui.dp(1)), -1));
            LinearLayout rc = Ui.col(ctx);
            if (shortH()) {
                // 짧은 화면: 배치를 줄여 위에 두고, 바로 아래에 레벨업·리롤·공동 선택 (한눈에)
                boardBox.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
                rc.addView(boardBox); // 배치는 폭에 맞춘 높이만 쓰고(높이가 모자라면 배치가 알아서 작아짐), 남는 곳은 정보
                ScrollView rs = new ScrollView(ctx);
                rs.setOverScrollMode(View.OVER_SCROLL_NEVER);
                rs.setVerticalScrollBarEnabled(false);
                rs.addView(right);
                rc.addView(rs, Ui.lpw(-1, 0, 1));
            } else {
                rc.addView(boardBox);
                ScrollView rs = new ScrollView(ctx);
                rs.setOverScrollMode(View.OVER_SCROLL_NEVER);
                rs.setVerticalScrollBarEnabled(false);
                rs.addView(right);
                rc.addView(rs, Ui.lpw(-1, 0, 1));
            }
            two.addView(rc, Ui.margins(Ui.lpw(0, -1, 1), 8, 0, 0, 0));
        } else {
            // 좁은 화면: 배치와 레벨 탭을 위에 고정, 아래 조합 목록(+ 나머지 정보)만 스크롤
            two.addView(boardBox);
            two.addView(leftHead, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
            LinearLayout body = Ui.col(ctx);
            body.addView(left);
            body.addView(Ui.divider(ctx), Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(1))), 0, 6, 0, 0));
            body.addView(right);
            two.addView(keptScroll(body, key), Ui.lpw(-1, 0, 1));
        }
        return two;
    }

    /** 배치 칸을 채움: 머리줄 한 줄 · 배치판 (통계 선호 칸 + 가장 많이 쓴 아이템). 출처 전환은 상세 탭 줄 맨 앞 단추로 (12-30 사용자) */
    private void fillBoard(LinearLayout box, Data.Comp c, String[] units, Set<String> stars) {
        box.removeAllViews();
        TextView hd = Ui.line(ctx, "배치 · 통계 선호 칸 · 가장 많이 쓴 아이템", 11, Ui.TX2, true);
        hd.setGravity(Gravity.CENTER);
        hd.setSingleLine(true);
        hd.setEllipsize(android.text.TextUtils.TruncateAt.END);
        hd.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(2));
        box.addView(hd, Ui.lp(-1, -2));
        Widgets.Board b = boardView(units, c.pos, stars);
        b.items = statItems(c);
        box.addView(b, Ui.lp(-1, -2));
    }

    /** 통계 탭 아이템: 유닛마다 이 덱 빌드 통계(c.builds) 중 가장 많이 쓴 벌 (재료가 섞인 벌은 건너뜀, 다 섞였으면 첫 벌) */
    private static Map<String, String[]> statItems(Data.Comp c) {
        Map<String, String[]> m = new HashMap<>();
        for (Map.Entry<String, Data.Build[]> e : c.builds.entrySet()) {
            Data.Build[] bs = e.getValue();
            if (bs == null || bs.length == 0) continue;
            Data.Build pick = null;
            for (Data.Build bd : bs) if (bd.items != null && bd.items.length > 0 && !Data.hasComponent(bd.items)) { pick = bd; break; }
            if (pick == null) pick = bs[0];
            if (pick.items != null && pick.items.length > 0) m.put(e.getKey(), pick.items);
        }
        return m;
    }

    /** 앱 데이터의 세트 번호 (TFT Academy 요청용) */
    private int academySet() {
        String s = DeckFinderFeature.season(data);
        if (s == null) return 0;
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); } catch (NumberFormatException e) { return 0; }
    }

    /** 받아 둔 TFT Academy 목록에서 이 조합과 짝인 가이드 (안 받았거나 짝이 없으면 null — 여기서 받지는 않음) */
    private AcademyComps.Match academyMatch(Data.Comp c) {
        return AcademyComps.match(data, c, AcademyComps.cached(academySet()));
    }

    // ---- 출처 전환: 통계 / TFT Academy (조합 목록·조합 상세 같은 설정, 12-30 사용자) ----
    /** 짝 없는 TFT Academy 조합 상세 화면 이름 (Prefs.compId 에 그 가이드의 주소 끝부분) */
    static final String ACAD_SCREEN = "academy";
    /** false = 통계(예전 화면), true = TFT Academy. 앱을 켜 둔 동안 기억 */
    private static boolean acadMode = false;
    private static int acadListY = 0;
    private static String acadInfoKey = "";
    private static int acadInfoY = 0;
    /** 공략 팁 펼침 */
    private static boolean acadTipsOpen = false;
    /** 조합 목록 필터 줄의 「TFT Academy」 단추 (다 받으면 글자만 고침) */
    private TextView srcAcadChip;

    /** 「TFT Academy」를 골랐고 이 조합에 짝이 있으면 그 짝 (아니면 null → 통계 화면) */
    private AcademyComps.Match academyOn(Data.Comp c) {
        return acadMode ? academyMatch(c) : null;
    }

    /** 「통계 / TFT Academy」 단추 둘. 받는 중이면 Academy 흐리게 「받는 중」, 실패면 「다시」(누르면 다시 받음). small = 상세 탭 줄용 작은 단추 */
    private View srcSwitch(boolean small) {
        LinearLayout r = Ui.row(ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int set = academySet();
        boolean ready = AcademyComps.cached(set) != null;
        boolean loading = !ready && AcademyComps.loading(set);
        boolean failed = !ready && !loading && AcademyComps.recentlyFailed(set);
        TextView st = Ui.chip(ctx, "통계", !acadMode || !ready);
        TextView ac = Ui.chip(ctx, loading ? "TFT Academy 받는 중…" : failed ? "TFT Academy · 다시" : "TFT Academy", acadMode && ready);
        for (TextView t : new TextView[]{st, ac}) if (small) { t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11); t.setPadding(Ui.dp(9), Ui.dp(3), Ui.dp(9), Ui.dp(3)); }
        if (!small) srcAcadChip = ac;
        if (loading) ac.setAlpha(0.5f);
        if (failed) ac.setTextColor(Ui.AC);
        st.setOnClickListener(x -> { if (!acadMode) return; acadMode = false; render(); });
        ac.setOnClickListener(x -> {
            if (AcademyComps.loading(set)) return;
            if (acadMode && AcademyComps.cached(set) != null) return;
            acadMode = true;
            if (AcademyComps.cached(set) == null && set > 0) AcademyComps.load(ctx.getApplicationContext(), set, academyDone); // 실패 뒤 누르면 1분 안이라도 다시
            render();
        });
        r.addView(st, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        r.addView(ac, Ui.lp(-2, -2));
        return r;
    }

    /** Academy 유닛 목록 → 아이콘 줄 (아이템·★3 포함, 앱 자료에 없는 유닛은 뺌). 누르면 유닛·아이템 화면 */
    private Widgets.IconRow academyUnitsRow(List<AcademyComps.Unit> us, float size, boolean labels) {
        Widgets.IconRow row = new Widgets.IconRow(ctx, size, labels);
        row.oneLine = true;
        Set<String> three = new HashSet<>();
        for (AcademyComps.Unit u : us) if (u.stars >= 3) three.add(u.api);
        for (AcademyComps.Unit u : us) {
            if (!data.units.containsKey(u.api)) continue;
            Widgets.IconRow.E e = Widgets.unitEntry(data, u.api, three, null, null);
            if (u.items != null && u.items.length > 0) {
                e.items = new Bitmap[u.items.length];
                for (int k = 0; k < u.items.length; k++) e.items[k] = Icons.get('i', u.items[k]);
                e.itemApis = u.items;
            }
            row.es.add(e);
        }
        row.tap = itemAug.nav;
        return row;
    }

    /** TFT Academy 영어 글 → 한글 (수집기가 넣은 academyKo 표. 표에 없는 새 글은 영어 그대로) */
    private String acadKo(String en) {
        if (en == null || en.isEmpty()) return en == null ? "" : en;
        String k = data.academyKo.get(en);
        return k != null ? k : en;
    }

    /** 공략 팁 단계 「Stage 2」 → 「스테이지 2」 (다른 글은 번역 표로) */
    private String acadStage(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^stage\\s*(\\d+)$").matcher(s == null ? "" : s.trim());
        return m.matches() ? "스테이지 " + m.group(1) : acadKo(s);
    }

    /** 난이도 · 스타일 한 줄 (예: 「난이도 보통 · 2코스트 리롤」, 없으면 빈 글자) */
    private String acadStyleLine(AcademyComps.Guide g) {
        String d;
        switch (g.difficulty == null ? "" : g.difficulty.toUpperCase(Locale.ROOT)) {
            case "EASY": d = "쉬움"; break;
            case "MEDIUM": d = "보통"; break;
            case "HARD": d = "어려움"; break;
            default: d = g.difficulty == null ? "" : g.difficulty;
        }
        String st = acadKo(g.style);
        if (d.isEmpty()) return st;
        return st.isEmpty() ? "난이도 " + d : "난이도 " + d + " · " + st;
    }

    private static String augTypeName(String t) {
        switch (t == null ? "" : t.toUpperCase(Locale.ROOT)) {
            case "ITEMS": return "아이템";
            case "ECON": return "경제";
            case "COMBAT": return "전투";
            case "EMBLEM": return "상징";
            case "HERO": return "영웅";
            default: return t;
        }
    }

    /**
     * TFT Academy 화면 (조합 상세 「TFT Academy」·짝 없는 Academy 상세 같이 씀).
     * 통계 「선택지」 탭(tabOptions)과 같은 틀에 데이터만 바꿔 넣음 (12-30 사용자 「한 화면 틀, 데이터만 다르게」):
     *  - 넓은 화면: 왼쪽 = 머리줄(난이도·스타일) 고정 + 출처 전용 칸(초반 구성·유연 유닛·대체 빌드·공략 팁 카드) 스크롤
     *               오른쪽 = 배치(고정) + 공동 선택 우선순위 · 추천 증강 (통계와 같은 제목·같은 그리기 함수·같은 순서)
     *  - 좁은 화면: 배치·머리줄 위에 고정, 아래 (왼쪽 칸 + 구분선 + 오른쪽 칸) 스크롤
     */
    private View academyView(AcademyComps.Guide g) {
        boolean wide = widthDp >= 460;
        String url = AcademyComps.PAGE + g.slug;

        // 배치 (고정) — 머리줄은 fillBoard 와 같은 모양, 누르면 원문
        LinearLayout boardBox = Ui.col(ctx);
        boardBox.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView hd = Ui.line(ctx, "배치 · TFT Academy · " + g.title + " · 원문 ↗", 11, Ui.AC, true);
        hd.setGravity(Gravity.CENTER);
        hd.setSingleLine(true);
        hd.setEllipsize(android.text.TextUtils.TruncateAt.END);
        hd.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(2));
        hd.setOnClickListener(x -> openUrl(url));
        boardBox.addView(hd, Ui.lp(-1, -2));
        Widgets.Board b = boardView(new String[0], null, null);
        Map<Integer, String> cells = new HashMap<>();
        Map<String, String[]> its = new HashMap<>();
        Set<String> st = new HashSet<>();
        for (AcademyComps.Unit u : g.units) {
            if (!data.units.containsKey(u.api)) continue; // 앱 자료에 없는 것(소환물 등)은 그리지 않음
            cells.put(u.cell, u.api);
            if (u.items.length > 0) its.put(u.api, u.items);
            if (u.stars >= 3) st.add(u.api);
        }
        b.setFixed(data, cells, st);
        b.items = its;
        boardBox.addView(b, Ui.lp(-1, -2));

        // 오른쪽: 통계 선택지 탭 오른쪽과 같은 칸·순서 (공동 선택 우선순위 → 추천 증강)
        LinearLayout right = Ui.col(ctx);
        right.setGravity(Gravity.CENTER_HORIZONTAL);
        right.setPadding(0, 0, 0, Ui.dp(6));
        if (!g.itemPrio.isEmpty()) {
            List<String> rk = new ArrayList<>();
            for (int i = 0; i < g.itemPrio.size(); i++) rk.add((i + 1) + "순위"); // Academy 는 개수 대신 순서
            right.addView(smallTitle("공동 선택 우선순위"));
            right.addView(carouselRow(g.itemPrio, rk, 24));
        }
        if (!g.augs.isEmpty() || !g.augTip.isEmpty()) {
            List<String> tn = new ArrayList<>();
            for (String t : g.augTypes) tn.add(augTypeName(t));
            right.addView(smallTitle(tn.isEmpty() ? "추천 증강" : "추천 증강 (" + String.join(" → ", tn) + ")"));
            if (!g.augs.isEmpty()) right.addView(augChips(g.augs, shortH() ? 4 : 0));
            if (!g.augTip.isEmpty()) right.addView(note(acadKo(g.augTip)), Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
        }

        // 왼쪽 머리줄 (고정): 통계의 레벨 탭 자리 — 난이도 · 스타일
        LinearLayout leftHead = Ui.col(ctx);
        String sl = acadStyleLine(g);
        if (!sl.isEmpty()) {
            TextView s = Ui.line(ctx, sl, 12, Ui.TX2, true);
            s.setPadding(Ui.dp(7), Ui.dp(5), Ui.dp(7), Ui.dp(8)); // levelTab 과 같은 안쪽 여백
            leftHead.addView(s);
            leftHead.addView(Ui.divider(ctx), Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(1))), 0, 0, 0, 4));
        }
        // 왼쪽 (스크롤): Academy 에만 있는 칸 — 다른 탭과 같은 카드 틀
        LinearLayout left = Ui.col(ctx);
        left.setPadding(0, 0, 0, Ui.dp(6));
        if (!g.early.isEmpty()) {
            LinearLayout cd = card(left, "초반 구성", "아이템 포함");
            Widgets.IconRow r = academyUnitsRow(g.early, 28, true);
            r.oneLine = false;
            cd.addView(r, Ui.lp(-1, -2));
        }
        if (!g.flex.isEmpty()) {
            LinearLayout cd = card(left, "교체 유닛", "상황에 따라 바꿔 넣는 유닛");
            for (AcademyComps.Flex fx : g.flex) {
                if (!data.units.containsKey(fx.api)) continue;
                LinearLayout r = Ui.row(ctx);
                r.setGravity(Gravity.CENTER_VERTICAL);
                AcademyComps.Unit u = new AcademyComps.Unit();
                u.api = fx.api; u.items = fx.items; u.stars = 1;
                r.addView(academyUnitsRow(Collections.singletonList(u), 28, true), Ui.lp(-2, -2));
                List<String> pn = new ArrayList<>();
                for (String p : fx.preds) pn.add(unitName(p));
                String what = pn.isEmpty() ? "자리가 나면 추가" : String.join(" · ", pn) + " 대신";
                r.addView(Ui.line(ctx, what, 12, Ui.TX2, false), Ui.margins(Ui.lp(-2, -2), 10, 0, 0, 0));
                cd.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 4));
            }
        }
        if (!g.alts.isEmpty()) {
            LinearLayout cd = card(left, "대체 빌드", "유닛에 이 아이템을 줄 때");
            Widgets.IconRow r = academyUnitsRow(g.alts, 28, true);
            r.oneLine = false;
            cd.addView(r, Ui.lp(-1, -2));
        }
        // 공략 팁 (번역 표의 한글, 표에 없는 새 글은 영어 원문. 길면 접기)
        if (!g.tips.isEmpty()) {
            int len = 0, en = 0;
            for (String[] t : g.tips) { len += t[0].length() + t[1].length(); if (!data.academyKo.containsKey(t[1])) en++; }
            boolean longTips = len > 280 || g.tips.size() > 2;
            LinearLayout cd = card(left, "공략 팁", en == 0 ? "자동 번역" : en == g.tips.size() ? "영어 원문" : "자동 번역 · 새 글은 영어 원문");
            LinearLayout tb = Ui.col(ctx);
            cd.addView(tb, Ui.lp(-1, -2));
            TextView more = Ui.line(ctx, "", 12, Ui.AC, true);
            more.setPadding(0, Ui.dp(6), 0, Ui.dp(2));
            Runnable fill = new Runnable() {
                @Override public void run() {
                    tb.removeAllViews();
                    boolean open = !longTips || acadTipsOpen;
                    for (int i = 0; i < g.tips.size() && (open || i < 1); i++) {
                        String[] t = g.tips.get(i);
                        if (!t[0].isEmpty()) tb.addView(Ui.line(ctx, acadStage(t[0]), 11.5f, Ui.TX, true), Ui.margins(Ui.lp(-1, -2), 0, i == 0 ? 0 : 6, 0, 2));
                        TextView tx = note(acadKo(t[1]));
                        if (!open) { tx.setMaxLines(3); tx.setEllipsize(android.text.TextUtils.TruncateAt.END); }
                        tb.addView(tx, Ui.lp(-1, -2));
                    }
                    more.setText(open ? "접기 ▴" : "펼치기 ▾ (" + g.tips.size() + "개)");
                }
            };
            fill.run();
            if (longTips) {
                more.setOnClickListener(x -> { acadTipsOpen = !acadTipsOpen; fill.run(); });
                cd.addView(more, Ui.lp(-2, -2));
            }
        }
        TextView go = Ui.button(ctx, "원문 열기 ↗");
        go.setOnClickListener(x -> openUrl(url));
        LinearLayout gr = Ui.row(ctx);
        gr.addView(go);
        left.addView(gr, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 8));

        if (!g.slug.equals(acadInfoKey)) { acadInfoKey = g.slug; acadInfoY = 0; }
        LinearLayout two = wide ? Ui.row(ctx) : Ui.col(ctx);
        two.setGravity(Gravity.TOP);
        two.setPadding(Ui.dp(6), Ui.dp(4), Ui.dp(6), 0);
        if (wide) {
            LinearLayout lc = Ui.col(ctx);
            lc.addView(leftHead);
            lc.addView(acadScroll(left, true), Ui.lpw(-1, 0, 1));
            two.addView(lc, Ui.margins(Ui.lpw(0, -1, 1.2f), 0, 0, 8, 0));
            View d = new View(ctx); d.setBackgroundColor(Ui.LN);
            two.addView(d, Ui.lp(Math.max(1, Ui.dp(1)), -1));
            LinearLayout rc = Ui.col(ctx);
            rc.addView(boardBox);
            rc.addView(acadScroll(right, false), Ui.lpw(-1, 0, 1));
            two.addView(rc, Ui.margins(Ui.lpw(0, -1, 1), 8, 0, 0, 0));
        } else {
            two.addView(boardBox);
            two.addView(leftHead, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
            LinearLayout body = Ui.col(ctx);
            body.addView(left);
            body.addView(Ui.divider(ctx), Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(1))), 0, 6, 0, 0));
            body.addView(right);
            two.addView(acadScroll(body, true), Ui.lpw(-1, 0, 1));
        }
        return two;
    }

    /** Academy 화면 스크롤 (keep = 다시 그려도 위치 이어 받기) */
    private ScrollView acadScroll(View content, boolean keep) {
        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(content);
        if (keep) {
            int y = acadInfoY;
            if (y > 0) sv.post(() -> sv.scrollTo(0, y));
            sv.setOnScrollChangeListener((vv, x, ny, ox, oy) -> acadInfoY = ny);
        }
        return sv;
    }

    /** 조합 목록 「TFT Academy」: Academy 등급(S·A·B·C·D) 묶음 + 등급 밖은 맨 아래 「등급 없음」. 검색·필터 줄은 숨김 */
    private void renderAcademyList(LinearLayout v) {
        earlyRefresh = null;
        LinearLayout sw = Ui.row(ctx);
        sw.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(6));
        sw.addView(srcSwitch(false));
        v.addView(hscroll(sw));
        int set = academySet();
        List<AcademyComps.Guide> gs = AcademyComps.cached(set);
        if (gs == null) {
            loadAcademyTiers();
            boolean failed = set <= 0 || (!AcademyComps.loading(set) && AcademyComps.recentlyFailed(set));
            TextView m = Ui.text(ctx, set <= 0 ? "TFT Academy 조합을 불러올 수 없습니다"
                    : failed ? "TFT Academy 조합을 받지 못했습니다 · 눌러서 다시" : "TFT Academy 조합 받는 중…", 13, failed ? Ui.AC : Ui.TX2, false);
            m.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(10));
            if (failed && set > 0) m.setOnClickListener(x -> { AcademyComps.load(ctx.getApplicationContext(), set, academyDone); render(); });
            v.addView(m);
            setContent(v);
            return;
        }
        // 가이드마다 짝인 우리 조합: 상세 「TFT Academy」와 같은 기준(그 조합의 가장 비슷한 가이드가 이것)에서 가장 겹치는 것
        Map<AcademyComps.Guide, Data.Comp> ours = new HashMap<>();
        Map<AcademyComps.Guide, Float> best = new HashMap<>();
        for (Data.Comp c : data.comps) {
            AcademyComps.Match m = AcademyComps.match(data, c, gs);
            if (m == null) continue;
            Float b = best.get(m.g);
            if (b == null || m.score > b) { best.put(m.g, m.score); ours.put(m.g, c); }
        }
        String[] order = {"S", "A", "B", "C", "D"};
        LinearLayout body = Ui.col(ctx);
        body.setPadding(Ui.dp(8), 0, Ui.dp(8), Ui.dp(8));
        for (int k = 0; k <= order.length; k++) {
            List<AcademyComps.Guide> grp = new ArrayList<>();
            for (AcademyComps.Guide g : gs) {
                int at = Arrays.asList(order).indexOf(g.tier);
                if (k < order.length ? at == k : at < 0) grp.add(g);
            }
            if (grp.isEmpty()) continue;
            TextView hd = Ui.line(ctx, k < order.length ? order[k] + " 등급" : "등급 없음", 12, k < order.length ? Ui.tierColor(order[k]) : Ui.TX2, true);
            hd.setPadding(Ui.dp(4), Ui.dp(8), Ui.dp(4), Ui.dp(6));
            body.addView(hd);
            for (AcademyComps.Guide g : grp) body.addView(academyRow(g, ours.get(g)), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        }
        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(body);
        int y = acadListY;
        if (y > 0) sv.post(() -> sv.scrollTo(0, y));
        sv.setOnScrollChangeListener((vv, x, ny, ox, oy) -> acadListY = ny);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        setContent(v);
    }

    /** Academy 목록 한 줄: 등급 · 제목 · (짝인 우리 조합 이름) · 우리 평균 등수(없으면 「통계 없음」) · 최종 유닛 */
    private View academyRow(AcademyComps.Guide g, Data.Comp c) {
        LinearLayout cardV = Ui.col(ctx);
        cardV.setBackground(Ui.round(Ui.CARD, 12));
        cardV.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(10), Ui.dp(8));
        LinearLayout top = Ui.row(ctx);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(Ui.badge(ctx, g.tier == null || g.tier.isEmpty() ? "-" : g.tier));
        LinearLayout nc = Ui.col(ctx);
        nc.setPadding(Ui.dp(9), 0, Ui.dp(6), 0);
        TextView nm = Ui.line(ctx, g.title, 15, Ui.TX, true);
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout nr = Ui.row(ctx);
        nr.setGravity(Gravity.CENTER_VERTICAL);
        nr.addView(nm, Ui.lpw(0, -2, 1));
        if (c != null) nr.addView(Ui.tag(ctx, "통계 " + c.tier, Ui.tierColor(c.tier)), Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0)); // 통계 목록의 「Academy S」와 짝 (12-30 사용자)
        nc.addView(nr);
        String sty = acadKo(g.style);
        TextView os = Ui.line(ctx, (c != null ? "우리 조합: " + c.name : "TFT Academy 전용") + (sty.isEmpty() ? "" : " · " + sty), 11, Ui.TX3, false);
        os.setSingleLine(true);
        os.setEllipsize(android.text.TextUtils.TruncateAt.END);
        os.setPadding(0, Ui.dp(3), 0, 0);
        nc.addView(os);
        top.addView(nc, Ui.lpw(0, -2, 1));
        LinearLayout stc = Ui.col(ctx);
        stc.setGravity(Gravity.END);
        TextView a = c != null ? Ui.line(ctx, Ui.f2(c.avg), 15, Ui.avgColor(c.avg), true) : Ui.line(ctx, "통계 없음", 11, Ui.TX3, false);
        a.setGravity(Gravity.END);
        stc.addView(a);
        if (c != null) { TextView s2 = Ui.line(ctx, "평균 등수", 10, Ui.TX3, false); s2.setGravity(Gravity.END); stc.addView(s2); }
        top.addView(stc);
        cardV.addView(top);
        Widgets.IconRow ur = academyUnitsRow(g.units, 32, false);
        ur.smallNames = true;
        ur.tap = null; // 줄 전체 누름 = 상세 열기
        cardV.addView(ur, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
        cardV.setOnClickListener(x -> {
            if (c != null) { acadMode = true; openComp(c.id); } // 짝이 있으면 우리 조합 상세를 「TFT Academy」로
            else openAcademyGuide(g.slug);
        });
        return cardV;
    }

    void openAcademyGuide(String slug) {
        if (!"list".equals(Prefs.screen)) itemAug.push();
        Prefs.compId = slug;
        Prefs.screen = ACAD_SCREEN;
        render();
    }

    /** 짝 없는 TFT Academy 조합 상세: 머리줄(‹ 등급 제목 ✕) · 최종 구성 줄 · Academy 화면 (「통계」 단추 없음) */
    private void renderAcademyGuide() {
        AcademyComps.Guide g = AcademyComps.bySlug(academySet(), Prefs.compId);
        LinearLayout v = Ui.col(ctx);
        LinearLayout h = header();
        h.addView(circleBtn("‹", x -> itemAug.goBack()), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        h.addView(Ui.badge(ctx, g.tier == null || g.tier.isEmpty() ? "-" : g.tier));
        LinearLayout nc = Ui.col(ctx);
        nc.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
        TextView nm = Ui.line(ctx, g.title, 15, Ui.TX, true);
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nc.addView(nm);
        LinearLayout tags = Ui.row(ctx);
        tags.setPadding(0, Ui.dp(3), 0, 0);
        tags.addView(Ui.tag(ctx, "TFT Academy", Ui.AC), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
        tags.addView(Ui.tag(ctx, "우리 통계에 비슷한 조합 없음", Ui.TX2));
        nc.addView(hscroll(tags));
        h.addView(nc, Ui.lpw(0, -2, 1));
        h.addView(circleBtn("✕", x -> svc.closePanel()));
        v.addView(h);
        if (!shortH()) { // 낮은 화면: 구성은 배치판에서 보이므로 생략 (조합 상세와 같게)
            Widgets.IconRow dk = academyUnitsRow(g.units, 30, true);
            LinearLayout deck = Ui.col(ctx);
            deck.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(6));
            deck.addView(dk, Ui.lp(-1, -2));
            v.addView(deck);
        }
        v.addView(Ui.divider(ctx));
        v.addView(academyView(g), Ui.lpw(-1, 0, 1));
        setContent(v);
    }

    /** 추천 상징: 이 조합에서 자주 쓰이고(3% 이상) 평균 등수가 좋은 상징 최대 4개. 누르면 사용자 지정 화면에서 그 상징으로 보기 */
    private View embRecommend(Data.Comp c) {
        if (c.embl == null || c.embl.length == 0) return null;
        List<Data.Emb> list = new ArrayList<>();
        for (Data.Emb e : c.embl) if (e.trait != null && e.p >= 0.03f && e.n >= 100) list.add(e);
        if (list.isEmpty()) return null;
        Collections.sort(list, (a, b) -> Float.compare(a.avg, b.avg));
        LinearLayout box = Ui.col(ctx);
        box.setPadding(Ui.dp(4), Ui.dp(2), Ui.dp(4), Ui.dp(8));
        LinearLayout hd = Ui.row(ctx);
        hd.setGravity(Gravity.CENTER_VERTICAL);
        hd.addView(Ui.line(ctx, "추천 상징", 12, Ui.TX, true));
        hd.addView(Ui.line(ctx, "  평균 등수 · 누르면 상징 낀 구성 보기", 10.5f, Ui.TX3, false));
        box.addView(hd);
        LinearLayout row = Ui.row(ctx);
        row.setPadding(0, Ui.dp(6), 0, 0); // 위 띄움은 줄에: 세로 가운데 줄 안 칸에 위 여백만 주면 칸 아래가 (여백/2)만큼 잘림
        for (int i = 0; i < list.size() && i < 4; i++) {
            Data.Emb e = list.get(i);
            LinearLayout cell = Ui.row(ctx);
            cell.setGravity(Gravity.CENTER_VERTICAL);
            cell.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(10), Ui.dp(5));
            cell.setBackground(Ui.round(Ui.BG2, 8));
            Widgets.IconRow ic = new Widgets.IconRow(ctx, 26, false);
            ic.es.add(Widgets.itemEntry(data, e.item, null));
            cell.addView(ic);
            LinearLayout tx = Ui.col(ctx);
            tx.setPadding(Ui.dp(6), 0, 0, 0);
            Data.Trait dt = data.traits.get(e.trait);
            tx.addView(Ui.line(ctx, dt == null ? e.trait : dt.name, 11.5f, Ui.TX, true));
            String holder = e.holders != null && e.holders.length > 0 ? " · " + unitName(e.holders[0].api) : "";
            TextView sub = Ui.line(ctx, Ui.f2(e.avg) + holder, 11, Ui.avgColor(e.avg), false);
            tx.addView(sub);
            cell.addView(tx);
            cell.setOnClickListener(x -> { Prefs.level = "custom"; Prefs.embPick = e.trait; Prefs.boardPick = -1; render(); });
            row.addView(cell, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
        }
        box.addView(hscroll(row));
        return box;
    }

    private LinearLayout optionRow(String title, View units, String big, String small, boolean on, int bigColor) {
        LinearLayout r = Ui.row(ctx);
        r.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(6), Ui.dp(5));
        r.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 8) : null);
        LinearLayout l = Ui.col(ctx);
        if (title != null && !title.isEmpty()) l.addView(Ui.line(ctx, title, 11.5f, on ? Ui.AC : Ui.TX, true));
        l.addView(units, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
        r.addView(l, Ui.lpw(0, -2, 1));
        LinearLayout s = Ui.col(ctx);
        s.setGravity(Gravity.END);
        TextView bt = Ui.line(ctx, big, 16, bigColor, true);
        bt.setGravity(Gravity.END);
        s.addView(bt);
        TextView st = Ui.line(ctx, small, 10, Ui.TX3, false);
        st.setGravity(Gravity.END);
        st.setPadding(0, Ui.dp(2), 0, 0);
        s.addView(st);
        r.addView(s, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        // 줄 사이 간격을 주려고 한 겹 감쌈. 누르기는 바깥 겹에서 받음
        LinearLayout wrap = Ui.col(ctx);
        wrap.addView(r);
        wrap.setPadding(0, 0, 0, Ui.dp(3));
        return wrap;
    }

    /**
     * 사용자 지정: 레벨과 +1 특성(상징)을 고르면
     * 그 상징을 낀 변형만 평균 등수순으로 보여줌. 상징을 든 유닛에는 특성 아이콘을 붙임.
     */
    private String[] customView(Data.Comp c, LinearLayout left, Set<String> stars, String[] boardUnits) {
        if (!c.options.containsKey(Prefs.customLv) && !c.options.isEmpty()) Prefs.customLv = c.options.containsKey(8) ? 8 : c.options.firstKey();
        LinearLayout top = Ui.row(ctx);
        top.setGravity(Gravity.TOP);
        // 왼쪽 머리칸
        LinearLayout head = Ui.col(ctx);
        head.setGravity(Gravity.END);
        String[] hl = {"+1 특성", "평균 등수", "빈도"};
        int[] hh = {26, 16, 16};
        for (int i = 0; i < 3; i++) {
            TextView t = Ui.line(ctx, hl[i], 10.5f, Ui.TX2, false);
            t.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            head.addView(t, Ui.lp(-2, Ui.dp(hh[i])));
        }
        head.setPadding(0, Ui.dp(3), Ui.dp(6), 0);
        top.addView(head);
        // 상징 특성 열
        LinearLayout cols = Ui.row(ctx);
        cols.setGravity(Gravity.TOP);
        for (Data.Emb e : c.embl) {
            if (e.trait == null) continue;
            boolean on = e.trait.equalsIgnoreCase(Prefs.embPick == null ? "" : Prefs.embPick);
            LinearLayout col = Ui.col(ctx);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(Ui.dp(4), Ui.dp(3), Ui.dp(4), Ui.dp(3));
            col.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 6) : null);
            Widgets.IconRow ic = new Widgets.IconRow(ctx, 22, false);
            Widgets.IconRow.E en = new Widgets.IconRow.E();
            Data.Trait dt = data.traits.get(e.trait);
            en.b = Icons.get('t', e.trait); en.label = dt == null ? "" : dt.name; en.border = on ? Ui.AC : Ui.BG3;
            ic.es.add(en);
            col.addView(ic, Ui.lp(-2, Ui.dp(26)));
            TextView a = Ui.line(ctx, Ui.f2(e.avg), 11.5f, Ui.avgColor(e.avg), true);
            a.setGravity(Gravity.CENTER);
            col.addView(a, Ui.lp(-2, Ui.dp(16)));
            TextView f = Ui.line(ctx, Ui.pct(e.p), 10.5f, Ui.TX2, false);
            f.setGravity(Gravity.CENTER);
            col.addView(f, Ui.lp(-2, Ui.dp(16)));
            col.setOnClickListener(x -> { Prefs.embPick = on ? null : e.trait; Prefs.boardPick = -1; render(); });
            cols.addView(col);
        }
        top.addView(hscroll(cols), Ui.lpw(0, -2, 1));
        // 오른쪽 레벨 선택
        LinearLayout lvs = Ui.col(ctx);
        for (int L : c.options.keySet()) {
            boolean on = L == Prefs.customLv;
            TextView t = Ui.line(ctx, "레벨 " + L, 10.5f, on ? Ui.AC : Ui.TX2, on);
            t.setPadding(Ui.dp(6), Ui.dp(1), Ui.dp(6), Ui.dp(1));
            t.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 4) : Ui.roundStroke(0, Ui.BG3, 4));
            t.setOnClickListener(x -> { Prefs.customLv = L; Prefs.boardPick = -1; render(); });
            lvs.addView(t, Ui.margins(Ui.lp(-2, -2), 0, 0, 0, 3));
        }
        top.addView(lvs, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        left.addView(top, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 6));

        Data.Opt[] os = c.options.get(Prefs.customLv);
        if (os == null) { left.addView(note("이 레벨의 데이터가 없습니다.")); return boardUnits; }
        String pick = Prefs.embPick;
        List<Data.Opt> res = new ArrayList<>();
        for (Data.Opt o : os) {
            if (o.n < 10) continue;
            if (pick != null) { boolean has = false; for (String t : o.e) if (t.equalsIgnoreCase(pick)) has = true; if (!has) continue; }
            res.add(o);
        }
        Collections.sort(res, (a, b) -> Float.compare(a.avg, b.avg));
        // 상징을 주로 드는 유닛 (이 덱 기준)
        List<String> holders = new ArrayList<>();
        if (pick != null) for (Data.Emb e : c.embl) if (pick.equalsIgnoreCase(e.trait)) for (Data.Stat s : e.holders) holders.add(s.api);
        if (pick == null && !res.isEmpty()) left.addView(note("위에서 상징 특성을 누르면 그 상징을 낀 덱만 보입니다."), Ui.margins(Ui.lp(-1, -2), 2, 0, 0, 4));
        for (int i = 0; i < Math.min(8, res.size()); i++) {
            Data.Opt o = res.get(i);
            final int k = i;
            boolean on = Prefs.boardPick == i || (Prefs.boardPick < 0 && i == 0);
            Widgets.IconRow ur = Widgets.units(ctx, data, o.u, 28, true, stars, null, null);
            if (pick != null) {
                String holder = null;
                for (String hu : holders) if (Arrays.asList(o.u).contains(hu)) { holder = hu; break; }
                for (Widgets.IconRow.E e : ur.es) if (holder != null && holder.equals(apiOf(e, o, ur))) e.badge = Icons.get('t', pick);
            }
            LinearLayout r = optionRow(data.optTraits(o), ur, Ui.f2(o.avg), o.n + "판", on, Ui.avgColor(o.avg));
            r.setOnClickListener(x -> { Prefs.boardPick = k; render(); });
            left.addView(r);
            if (on) boardUnits = o.u;
        }
        if (res.isEmpty()) left.addView(note(pick == null ? "이 레벨의 데이터가 없습니다." : "이 레벨에서 이 상징을 쓴 변형이 충분하지 않습니다. 다른 레벨을 골라 보세요."));
        return boardUnits;
    }

    /** 아이콘 줄의 항목이 어떤 유닛인지 (순서가 같음) */
    private static String apiOf(Widgets.IconRow.E e, Data.Opt o, Widgets.IconRow row) {
        int i = row.es.indexOf(e);
        return i >= 0 && i < o.u.length ? o.u[i] : null;
    }

    // ---- 유닛 & 아이템 ----

    private View tabItems(Data.Comp c) {
        LinearLayout b = bodyCol();
        LinearLayout cd = card(b, "유닛별 아이템", "숫자 = 평균 등수 · 사용 비율");
        List<String> order = new ArrayList<>(Arrays.asList(c.units));
        for (String u : c.builds.keySet()) if (!order.contains(u)) order.add(u);
        Set<String> stars = starSet(c);
        int rows = 0;
        for (String u : order) {
            // 재료(B.F. 대검 등)가 섞인 벌은 뺌 — 남는 벌이 없으면 유닛 줄도 뺌 (12-22)
            List<Data.Build> bs = new ArrayList<>();
            Data.Build[] all = c.builds.get(u);
            if (all != null) for (Data.Build bd : all) if (!Data.hasComponent(bd.items)) bs.add(bd);
            if (bs.isEmpty() || rows >= 14) continue;
            if (rows > 0) cd.addView(Ui.divider(ctx), Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(1))), 0, 6, 0, 6));
            rows++;
            LinearLayout r = Ui.row(ctx);
            r.setGravity(Gravity.TOP); // 유닛 칸·아이템 칸 모두 위 맞춤
            r.addView(unitCell(u, stars, 32), Ui.margins(Ui.lp(Ui.dp(56), -2), 0, 0, 6, 0));
            // 같은 폭 칸 격자 (3아이템 기준 92dp, 좁으면 2칸) — 칸 폭이 아이템 수에 따라 달라 줄마다 세로줄이 안 맞던 것 (12-22)
            Widgets.Grid g = new Widgets.Grid(ctx, 92, 3, 6, 6);
            for (Data.Build bd : bs) {
                LinearLayout one = Ui.col(ctx);
                // 3아이템 한 벌을 칸으로 묶어 어디서 어디까지가 한 세트인지 보이게 (12-22, 보상표 묶음 칸과 같은 모양)
                one.setBackground(Ui.round(Ui.BG2, 8));
                one.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(6), Ui.dp(5));
                one.setGravity(Gravity.CENTER_HORIZONTAL); // 아이콘 줄·숫자 모두 칸 가운데
                Widgets.IconRow ir = new Widgets.IconRow(ctx, 24, false);
                for (String it : bd.items) ir.es.add(Widgets.itemEntry(data, it, null));
                ir.tap = itemAug.nav;
                one.addView(ir);
                TextView t = Ui.line(ctx, Ui.f2(bd.avg) + " · " + Ui.pct0((float) bd.n / c.bn), 11, Ui.avgColor(bd.avg), true);
                t.setGravity(Gravity.CENTER);
                t.setPadding(0, Ui.dp(2), 0, 0);
                one.addView(t, Ui.lp(-1, -2));
                g.addView(one);
            }
            r.addView(g, Ui.lpw(0, -2, 1));
            cd.addView(r);
        }
        specialBuildCard(b, c, order, stars); // 유물·찬란한 아이템 대체 빌드 (12-30 사용자)
        LinearLayout ti = card(b, "핵심 아이템", "숫자 = 게임당 개수");
        Widgets.IconRow top = new Widgets.IconRow(ctx, 28, true);
        for (Data.ItemP p : c.topItems) if (!Data.isComponent(p.item)) top.es.add(Widgets.itemEntry(data, p.item, String.format(Locale.ROOT, "%.2f", p.p))); // 재료는 뺌
        top.tap = itemAug.nav;
        ti.addView(top);
        LinearLayout car = card(b, "초밥집 우선순위", "×개수 = 필요한 재료 수");
        car.addView(carouselRow(c, 28));
        if (c.alts.length > 0) {
            LinearLayout al = card(b, "대체 기물", "위: 채용률 · 아래: 평균 등수");
            Widgets.IconRow r = new Widgets.IconRow(ctx, 30, true);
            for (Data.Stat st : c.alts) {
                Widgets.IconRow.E e = Widgets.unitEntry(data, st.api, null, null, null);
                e.label = unitName(st.api) + " " + Ui.pct0(st.p);
                e.sub = Ui.f2(st.avg);
                e.subColor = Ui.avgColor(st.avg);
                r.es.add(e);
            }
            r.tap = itemAug.nav;
            al.addView(r);
        }
        return b;
    }

    /**
     * 유물·찬란한 아이템 대체 빌드 (12-30 사용자): 아이템을 드는 덱 유닛마다
     *  ① 이 덱 빌드 통계(c.builds) 중 유물·찬란이 든 벌 (3아이템 칸, 「유닛별 아이템」과 같은 모양)
     *  ② 아이템 상세의 챔피언별 성적(itemUnits)을 뒤집어 이 유닛이 든 유물·찬란 아이템 (평균 등수 좋은 순 4개, 한 아이템 칸)
     * 구분은 Data.specialKind (아이템 티어 종류 → 없으면 자료 이름 Artifact·Radiant). 둘 다 없으면 카드 안 보임.
     */
    private void specialBuildCard(LinearLayout b, Data.Comp c, List<String> order, Set<String> stars) {
        LinearLayout cd = null;
        int rows = 0;
        for (String u : order) {
            if (rows >= 8) break;
            Data.Build[] all = c.builds.get(u);
            if (all == null) continue; // 이 덱에서 아이템을 드는 유닛만
            List<Data.Build> bs = new ArrayList<>();
            for (Data.Build bd : all) if (!Data.hasComponent(bd.items) && data.hasSpecial(bd.items)) bs.add(bd);
            List<Data.ItemUnit> singles = new ArrayList<>();
            List<String> singleItems = new ArrayList<>();
            for (Map.Entry<String, Data.ItemUnit[]> e : data.itemUnits.entrySet()) {
                if (data.specialKind(e.getKey()) == null) continue;
                for (Data.ItemUnit x : e.getValue()) if (u.equals(x.unit)) { singles.add(x); singleItems.add(e.getKey()); }
            }
            if (bs.isEmpty() && singles.isEmpty()) continue;
            if (cd == null) {
                cd = card(b, "유물·찬란한 아이템 대체", "숫자 = 평균 등수 · 사용 비율(벌) / 판 수(한 개)");
                if (!itemAug.sameBasis(data.itemUnitsRank, data.itemUnitsDays))
                    cd.addView(note("한 개짜리 성적은 고른 랭크·기간과 상관없이 " + ItemAugFeature.basis(data.itemUnitsRank, data.itemUnitsDays) + " 기준입니다."), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
            }
            if (rows > 0) cd.addView(Ui.divider(ctx), Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(1))), 0, 6, 0, 6));
            rows++;
            LinearLayout r = Ui.row(ctx);
            r.setGravity(Gravity.TOP);
            r.addView(unitCell(u, stars, 32), Ui.margins(Ui.lp(Ui.dp(56), -2), 0, 0, 6, 0));
            Widgets.Grid g = new Widgets.Grid(ctx, 92, 3, 6, 6);
            for (Data.Build bd : bs) {
                LinearLayout one = specialCell();
                Widgets.IconRow ir = new Widgets.IconRow(ctx, 24, false);
                for (String it : bd.items) ir.es.add(Widgets.itemEntry(data, it, null));
                ir.tap = itemAug.nav;
                one.addView(ir);
                one.addView(specialNum(Ui.f2(bd.avg) + " · " + Ui.pct0((float) bd.n / c.bn), bd.avg), Ui.lp(-1, -2));
                g.addView(one);
            }
            // 한 개짜리: 평균 등수 좋은 순 4개
            Integer[] idx = new Integer[singles.size()];
            for (int i = 0; i < idx.length; i++) idx[i] = i;
            Arrays.sort(idx, (x, y) -> Float.compare(singles.get(x).avg, singles.get(y).avg));
            for (int k = 0; k < idx.length && k < 4; k++) {
                Data.ItemUnit x = singles.get(idx[k]);
                LinearLayout one = specialCell();
                Widgets.IconRow ir = new Widgets.IconRow(ctx, 24, false);
                ir.es.add(Widgets.itemEntry(data, singleItems.get(idx[k]), null));
                ir.tap = itemAug.nav;
                one.addView(ir);
                one.addView(specialNum(Ui.f2(x.avg) + " · " + String.format(Locale.ROOT, "%,d판", x.n), x.avg), Ui.lp(-1, -2));
                g.addView(one);
            }
            r.addView(g, Ui.lpw(0, -2, 1));
            cd.addView(r);
        }
    }

    private LinearLayout specialCell() {
        LinearLayout one = Ui.col(ctx);
        one.setBackground(Ui.round(Ui.BG2, 8));
        one.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(6), Ui.dp(5));
        one.setGravity(Gravity.CENTER_HORIZONTAL);
        return one;
    }

    private TextView specialNum(String s, float avg) {
        TextView t = Ui.line(ctx, s, 11, Ui.avgColor(avg), true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(2), 0, 0);
        return t;
    }

    /**
     * 유닛 칸: 초상화(별 자리는 별이 없어도 비워 둠 — 줄마다 아이콘 높이가 같게) + 아래 이름 두 줄까지.
     * IconRow 의 이름(초상화 폭에서 「…」)으로는 「그라가…」처럼 잘려서 따로 씀 (12-22)
     */
    private View unitCell(String u, Set<String> stars, float size) {
        LinearLayout uc = Ui.col(ctx);
        uc.setGravity(Gravity.CENTER_HORIZONTAL);
        Widgets.IconRow ur = new Widgets.IconRow(ctx, size, false);
        ur.starRoom = true;
        ur.es.add(Widgets.unitEntry(data, u, stars, null, null));
        ur.tap = itemAug.nav;
        uc.addView(ur);
        TextView un = Ui.text(ctx, unitName(u), 10.5f, Ui.TX2, false);
        un.setGravity(Gravity.CENTER);
        un.setMaxLines(2);
        un.setEllipsize(android.text.TextUtils.TruncateAt.END);
        uc.addView(un, Ui.lp(-1, -2));
        return uc;
    }

    /** 숫자 칸 (랭크별 성적·최종 레벨 분포): 같은 폭 격자 안에서 두 줄 모두 가운데 */
    private LinearLayout statCellBox() {
        LinearLayout cell = Ui.col(ctx);
        cell.setGravity(Gravity.CENTER);
        cell.setBackground(Ui.round(Ui.BG2, 8));
        cell.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(6), Ui.dp(5));
        return cell;
    }

    private static TextView centered(TextView t) { t.setGravity(Gravity.CENTER); return t; }

    // ---- 특성 & 통계 ----

    private View tabTraits(Data.Comp c) {
        LinearLayout b = bodyCol();
        if (c.trDay.length >= 2) {
            int last = c.trDay.length - 1;
            LinearLayout tc0 = card(b, "최근 추세", c.trDay[0] + " ~ " + c.trDay[last] + " · 날짜별");
            tc0.addView(trendRow("평균 등수", c.trAvg, true, Ui.f2(c.trAvg[0]), Ui.f2(c.trAvg[last]), Ui.avgColor(c.trAvg[last])));
            tc0.addView(trendRow("픽률", c.trPick, false, Ui.f2(c.trPick[0]), Ui.f2(c.trPick[last]), Ui.TX));
            tc0.addView(note("출처의 날짜별 집계 · 판이 덜 쌓인 날(오늘 등)은 뺌 · 고른 랭크·기간과 상관없음"), Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
        }
        if (c.rsRank.length > 0) {
            LinearLayout rc = card(b, "랭크별 성적", "위 = 평균 등수 · 아래 = 픽률");
            // 같은 폭 격자 (한 줄 3칸, 좁으면 2칸). 티어 이름은 순위·전적과 같은 영어 + 티어 색, 평균 등수는 등수 색 (12-22)
            Widgets.Grid f = new Widgets.Grid(ctx, 104, 3, 6, 6);
            for (int i = 0; i < c.rsRank.length; i++) {
                LinearLayout cell = statCellBox();
                android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
                statPart(sb, "", LeaderboardFeature.tierName(c.rsRank[i]), LeaderboardFeature.tierColor(c.rsRank[i]));
                sb.append("  ");
                statPart(sb, "", Ui.f2(c.rsAvg[i]), Ui.avgColor(c.rsAvg[i]));
                cell.addView(centered(Ui.line(ctx, sb, 12.5f, Ui.TX, true)), Ui.lp(-1, -2));
                cell.addView(centered(Ui.line(ctx, "픽률 " + Ui.f2(c.rsPick[i]) + String.format(Locale.ROOT, " · %,d판", c.rsN[i]), 11, Ui.TX2, false)), Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 0));
                f.addView(cell);
            }
            rc.addView(f);
        }
        LinearLayout tc = card(b, "특성 단계별 평균 등수", "괄호 = 비율");
        // 뱃지 폭: 이 조합 특성 이름 중 가장 긴 것이 들어가는 만큼 (아이콘 22 + 여백 4·8 + 사이 5), 너무 넓으면 128dp 에서 「…」
        int badgeW = 0;
        for (Data.TraitStat ts : c.traitStats) { Data.Trait t = data.traits.get(ts.trait); if (t != null) badgeW = Math.max(badgeW, Ui.wrapW(Ui.line(ctx, t.name, 13.5f, Ui.TX, true))); }
        badgeW = Math.min(Ui.dp(128), badgeW + Ui.dp(22 + 4 + 8 + 5) + 1);
        for (Data.TraitStat ts : c.traitStats) {
            Data.Trait t = data.traits.get(ts.trait);
            if (t == null) continue;
            int total = 0;
            for (int n : ts.n) total += n;
            if (tc.getChildCount() > 1) tc.addView(Ui.divider(ctx), Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(1))), 0, 6, 0, 6)); // 특성끼리 구분선 (첫 줄 앞은 제목)
            LinearLayout r = Ui.row(ctx);
            r.setGravity(Gravity.TOP); // 특성 뱃지는 첫 칩 줄 높이에 (칩이 여러 줄이면 가운데에 떠서 어느 줄과 짝인지 헷갈림, 12-22)
            // 아이콘 + 특성 이름을 한 뱃지로 묶고 글자는 세로 가운데 (폭 고정이라 줄마다 단계 칸이 같은 자리에서 시작)
            LinearLayout badge = Ui.row(ctx);
            badge.setGravity(Gravity.CENTER_VERTICAL);
            badge.setBackground(Ui.round(Ui.BG2, 8));
            badge.setPadding(Ui.dp(4), Ui.dp(3), Ui.dp(8), Ui.dp(3));
            Widgets.IconRow ic = new Widgets.IconRow(ctx, 22, false);
            Widgets.IconRow.E e = new Widgets.IconRow.E(); e.b = Icons.get('t', t.api); e.label = t.name; e.border = Ui.BG3;
            ic.es.add(e);
            badge.addView(ic);
            TextView tn = Ui.line(ctx, t.name, 13.5f, Ui.TX, true);
            tn.setGravity(Gravity.CENTER_VERTICAL);
            tn.setIncludeFontPadding(false);
            tn.setSingleLine(true);
            tn.setEllipsize(android.text.TextUtils.TruncateAt.END);
            badge.addView(tn, Ui.margins(Ui.lpw(0, -2, 1), 5, 0, 0, 0));
            r.addView(badge, Ui.margins(Ui.lp(badgeW, -2), 0, 0, 8, 0));
            Widgets.Grid f = new Widgets.Grid(ctx, 96, 2, 6, 4); // 단계 칩: 같은 폭 2열 (좁으면 1열)
            for (int i = 0; i < ts.lv.length; i++) {
                int l = ts.lv[i];
                String cnt = l == 0 ? "미활성" : (l <= t.bp.length ? t.bp[l - 1] + "명" : l + "단계");
                TextView lt = Ui.line(ctx, cnt + " " + Ui.f2(ts.avg[i]) + " (" + Math.round(100f * ts.n[i] / Math.max(1, total)) + "%)", 13.5f, Ui.avgColor(ts.avg[i]), true);
                lt.setBackground(Ui.round(Ui.BG2, 6)); // 단계마다 칸으로 나눠 어디까지가 한 단계인지 보이게
                lt.setPadding(Ui.dp(7), Ui.dp(3), Ui.dp(7), Ui.dp(3));
                lt.setGravity(Gravity.CENTER_VERTICAL);
                // 뱃지(아이콘 22dp + 위아래 여백) 높이와 칩 한 줄 높이를 같게 → 뱃지 글자와 첫 칩 글자가 한 줄에 놓임
                lt.setMinHeight(Ui.dp(22 + 4 + 6));
                f.addView(lt);
            }
            r.addView(f, Ui.lpw(0, -2, 1));
            tc.addView(r);
        }
        LinearLayout uc = card(b, "유닛 등장률 · 평균 등수", null);
        Widgets.IconRow us = new Widgets.IconRow(ctx, 30, true);
        for (Data.Stat s : c.unitStats) {
            Widgets.IconRow.E e = Widgets.unitEntry(data, s.api, null, null, null);
            e.label = Ui.pct0(s.p);
            e.sub = Ui.f2(s.avg);
            e.subColor = Ui.avgColor(s.avg);
            us.es.add(e);
        }
        us.tap = itemAug.nav;
        uc.addView(us);
        if (c.finalLv.length > 0) {
            LinearLayout fc = card(b, "최종 레벨 분포", null);
            Widgets.Grid f = new Widgets.Grid(ctx, 104, 3, 6, 6); // 랭크별 성적과 같은 격자
            for (int i = 0; i < c.finalLv.length; i++) {
                LinearLayout cell = statCellBox();
                cell.addView(centered(Ui.line(ctx, "Lv" + c.finalLv[i] + "  " + Math.round(c.finalPct[i] * 100) + "%", 12.5f, Ui.TX, true)), Ui.lp(-1, -2));
                cell.addView(centered(Ui.line(ctx, "평균 " + Ui.f2(c.finalAvg[i]), 11, Ui.avgColor(c.finalAvg[i]), false)), Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 0));
                f.addView(cell);
            }
            fc.addView(f);
        }
        return b;
    }

    /** 추세 한 줄: 이름 | 작은 꺾은선 | 처음 → 마지막 (↑↓). better = 좋아졌는지 (평균 등수는 내려가면 좋음) */
    private View trendRow(String label, float[] vals, boolean lowerBetter, String from, String to, int toColor) {
        LinearLayout r = Ui.row(ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(4), 0, Ui.dp(4));
        r.addView(Ui.line(ctx, label, 12.5f, Ui.TX, true), Ui.lp(Ui.dp(64), -2));
        Widgets.Spark sp = new Widgets.Spark(ctx);
        sp.v = vals; sp.invert = lowerBetter;
        float d = vals[vals.length - 1] - vals[0];
        boolean better = lowerBetter ? d < 0 : d > 0;
        boolean flat = Math.abs(d) < (lowerBetter ? 0.01f : 0.005f);
        sp.color = flat ? Ui.TX2 : better ? Ui.GOOD : Ui.BAD;
        r.addView(sp, Ui.margins(Ui.lpw(0, Ui.dp(26), 1), 0, 0, 10, 0));
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(from + " → ");
        statPart(sb, "", to, toColor);
        sb.append(flat ? "  ―" : d > 0 ? "  ↑" : "  ↓");
        sb.setSpan(new android.text.style.ForegroundColorSpan(sp.color), sb.length() - 1, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        r.addView(Ui.line(ctx, sb, 12, Ui.TX2, false));
        return r;
    }

    // ---- 프로 증강 & 팁 ----

    private View tabPro(Data.Comp c) {
        LinearLayout b = bodyCol();
        stagePlanCard(b, c); // 단계별 운영 계획 (12-30 사용자)
        guideCard(b, c);     // TFT Academy 가이드 단추 (12-30 사용자)
        if (c.recAug.length > 0) {
            // 통계 사이트가 이 조합에 고른 증강 (등급별, 누르면 설명)
            LinearLayout rc = card(b, "추천 증강", "통계 사이트 추천 · 누르면 설명");
            for (String tl : new String[]{"S", "A"}) {
                List<String> list = new ArrayList<>();
                for (int i = 0; i < c.recAug.length; i++) if (tl.equals(c.recAugTier[i])) list.add(c.recAug[i]);
                if (list.isEmpty()) continue;
                LinearLayout tr = Ui.row(ctx);
                tr.setGravity(Gravity.TOP);
                tr.setPadding(0, Ui.dp(3), 0, Ui.dp(3));
                tr.addView(Ui.badge(ctx, tl));
                tr.addView(augChips(list, 0), Ui.margins(Ui.lpw(0, -2, 1), 8, 0, 0, 0));
                rc.addView(tr);
            }
        }
        if (c.pro.length == 0) {
            LinearLayout cd = card(b, "프로 증강 & 팁", null);
            cd.addView(note("이 조합에 연결된 프로 추천이 없습니다."));
            return b;
        }
        boolean wide = widthDp >= 460;
        for (Data.Pro p : c.pro) {
            LinearLayout cd = card(b, p.title.isEmpty() ? "프로 추천" : p.title, p.by.isEmpty() ? null : "by " + p.by);
            LinearLayout two = wide ? Ui.row(ctx) : Ui.col(ctx);
            two.setGravity(Gravity.TOP);
            // 왼쪽: 프로 추천 증강 (비어 있는 등급은 생략)
            LinearLayout augs = Ui.col(ctx);
            augs.addView(Ui.line(ctx, "프로 추천 증강", 11.5f, Ui.TX2, true), Ui.margins(Ui.lp(-2, -2), 0, 0, 0, 4));
            boolean any = false;
            for (int t = 0; t < p.tierLabel.length; t++) {
                if (p.tierAugs[t].length == 0) continue;
                any = true;
                LinearLayout tr = Ui.row(ctx);
                tr.setGravity(Gravity.TOP);
                tr.setPadding(0, Ui.dp(3), 0, Ui.dp(3));
                TextView bd = Ui.badge(ctx, p.tierLabel[t]);
                tr.addView(bd);
                tr.addView(augChips(Arrays.asList(p.tierAugs[t]), 0), Ui.margins(Ui.lpw(0, -2, 1), 8, 0, 0, 0));
                augs.addView(tr);
            }
            if (!any) augs.addView(note("추천 증강 없음"));
            // 오른쪽: 프로 팁
            LinearLayout tips = Ui.col(ctx);
            tips.addView(Ui.line(ctx, "프로 팁", 11.5f, Ui.TX2, true), Ui.margins(Ui.lp(-2, -2), 0, 0, 0, 4));
            TextView n = Ui.text(ctx, p.notes.isEmpty() ? "팁 없음" : p.notes, 12, p.notes.isEmpty() ? Ui.TX3 : Ui.TX, false);
            n.setLineSpacing(0, 1.3f);
            tips.addView(n);
            if (wide) {
                two.addView(augs, Ui.margins(Ui.lpw(0, -2, 1), 0, 0, 10, 0));
                two.addView(tips, Ui.lpw(0, -2, 1));
            } else {
                two.addView(augs);
                two.addView(tips, Ui.margins(Ui.lp(-1, -2), 0, 10, 0, 0));
            }
            cd.addView(two);
        }
        return b;
    }

    // ---- 단계별 운영 계획 (12-30 사용자) ----
    // 우리 자료로만 만든 짧은 문장: 레벨업 시점(levelUpAt) · 리롤이 몰린 레벨(rerolls ≥ 10회) · 3성 목표(stars) ·
    // 초반 구성(early) · 초밥집 재료(carousel) · 첫 캐리의 첫 삼신기(builds) · 가장 많이 끝낸 레벨(finalLv). 자료 없는 칸은 뺌.

    /** 「3-2」 → 3, 「-」·이상한 값 → 0 */
    private static int stageOfRound(String at) {
        if (at == null) return 0;
        int i = at.indexOf('-');
        if (i <= 0) return 0;
        try { return Integer.parseInt(at.substring(0, i)); } catch (Exception e) { return 0; }
    }

    private String namesOf(List<String> apis, boolean item) {
        StringBuilder sb = new StringBuilder();
        for (String a : apis) sb.append(sb.length() > 0 ? "·" : "").append(item ? itemName(a) : unitName(a));
        return sb.toString();
    }

    private void stagePlanCard(LinearLayout b, Data.Comp c) {
        List<List<String>> st = new ArrayList<>();
        for (int s = 0; s <= 5; s++) st.add(new ArrayList<>());
        boolean late = false; // 6단계 이후 일을 5단계 칸에 합쳤는지
        // 레벨업 시점
        Map<Integer, Integer> lvStage = new HashMap<>();
        if (c.levelUpLv != null && c.levelUpAt != null)
            for (int i = 0; i < c.levelUpLv.length && i < c.levelUpAt.length; i++) {
                int s = stageOfRound(c.levelUpAt[i]);
                if (s < 2) continue;
                lvStage.put(c.levelUpLv[i], s);
                if (s > 5) late = true;
                st.get(Math.min(s, 5)).add(c.levelUpAt[i] + " " + c.levelUpLv[i] + "레벨");
            }
        // 리롤이 몰린 레벨
        int rollLv = -1; float rollN = 0;
        for (Map.Entry<Integer, Float> e : c.rerolls.entrySet()) if (e.getValue() >= 10 && e.getValue() > rollN) { rollLv = e.getKey(); rollN = e.getValue(); }
        int rollStage = rollLv > 0 && lvStage.containsKey(rollLv) ? Math.min(lvStage.get(rollLv), 5) : 0;
        // 캐리: 아이템을 드는 덱 유닛 (비싼 순 2명)
        List<String> carries = new ArrayList<>();
        for (String u : c.builds.keySet()) if (Arrays.asList(c.units).contains(u)) carries.add(u);
        List<String> byCost = new ArrayList<>(carries);
        byCost.sort((x, y) -> { Data.Unit a = data.units.get(x), z = data.units.get(y); return Integer.compare(z == null ? 0 : z.cost, a == null ? 0 : a.cost); });
        if (byCost.size() > 2) byCost = byCost.subList(0, 2);
        if (rollStage >= 2) {
            List<String> three = new ArrayList<>();
            for (String s : c.stars) if (three.size() < 3) three.add(s);
            String goal = !three.isEmpty() ? namesOf(three, false) + " 3성 목표" : !byCost.isEmpty() ? namesOf(byCost, false) + " 2성 목표" : "핵심 유닛 모으기";
            st.get(rollStage).add(rollLv + "레벨에서 리롤 (평균 " + Math.round(rollN) + "회) — " + goal);
            for (int s = 3; s < rollStage; s++) st.get(s).add("체력 지키며 골드 모으기");
        }
        // 2단계: 초반 구성 · 초밥집 재료
        for (Map.Entry<Integer, Data.Early[]> e : c.early.entrySet()) {
            if (e.getValue().length == 0) continue;
            List<String> us = new ArrayList<>();
            for (String u : e.getValue()[0].u) if (us.size() < 3) us.add(u);
            if (!us.isEmpty()) st.get(2).add(0, "초반 " + namesOf(us, false) + " 중심으로 시작");
            break;
        }
        if (c.carousel != null && c.carousel.length > 0) {
            List<String> cs = new ArrayList<>();
            for (Data.ItemP p : c.carousel) if (cs.size() < 2) cs.add(p.item);
            st.get(2).add("재료 " + namesOf(cs, true) + " 먼저");
        }
        // 3단계: 첫 캐리 아이템 (재료가 섞인 벌은 뺌)
        if (!carries.isEmpty()) {
            Data.Build[] bs = c.builds.get(carries.get(0));
            if (bs != null) for (Data.Build bd : bs) if (!Data.hasComponent(bd.items) && bd.items.length > 0) {
                st.get(3).add(unitName(carries.get(0)) + "에 " + namesOf(Arrays.asList(bd.items), true));
                break;
            }
        }
        // 마무리 레벨 (가장 많이 끝낸 레벨)
        if (c.finalLv != null && c.finalPct != null) {
            int best = -1;
            for (int i = 0; i < c.finalLv.length && i < c.finalPct.length; i++) if (best < 0 || c.finalPct[i] > c.finalPct[best]) best = i;
            if (best >= 0) {
                Integer s = lvStage.get(c.finalLv[best]);
                if (s != null) st.get(Math.min(s, 5)).add(c.finalLv[best] + "레벨로 마무리 (" + Ui.pct0(c.finalPct[best]) + "가 여기서 끝냄)");
            }
        }
        boolean any = false;
        for (int s = 2; s <= 5; s++) if (!st.get(s).isEmpty()) any = true;
        if (!any) return;
        LinearLayout cd = card(b, "단계별 운영 계획", "이 조합 통계로 만든 안내");
        boolean first = true;
        for (int s = 2; s <= 5; s++) {
            if (st.get(s).isEmpty()) continue;
            LinearLayout r = Ui.row(ctx);
            r.setGravity(Gravity.TOP);
            r.addView(Ui.line(ctx, s == 5 && late ? "5단계~" : s + "단계", 12, Ui.AC, true), Ui.lp(Ui.dp(52), -2));
            TextView t = Ui.text(ctx, String.join(" · ", st.get(s)), 12, Ui.TX, false);
            t.setLineSpacing(0, 1.2f);
            r.addView(t, Ui.lpw(0, -2, 1));
            cd.addView(r, Ui.margins(Ui.lp(-1, -2), 0, first ? 0 : 6, 0, 0));
            first = false;
        }
    }

    // ---- TFT Academy 가이드 (12-30 사용자) ----
    // 조합 이름 → tftacademy.com 조합 가이드 주소 끝부분. 12-30 에 티어리스트 페이지를 한 번 보고 확실히 짝지어지는 것만 손으로 적음
    // (자동 수집 없음). ★패치마다 주소·조합이 바뀌어 낡을 수 있음 — 없는 조합은 티어리스트 페이지로 엶.
    private static final String[][] ACADEMY_GUIDES = {
            {"재주꾼 드레이븐 카이사", "set-19-draven-kaisa"},
            {"신동 말자하", "set-19-malzahar-prodigy"},
            {"학살자 비에고", "set-19-slayer-viego"},
            {"전쟁기계 카서스", "set-19-jugg-karthus"},
    };

    private void guideCard(LinearLayout b, Data.Comp c) {
        String slug = null;
        for (String[] g : ACADEMY_GUIDES) if (g[0].equals(c.name)) slug = g[1];
        AcademyComps.Match am = academyMatch(c); // 배치판 「TFT Academy」 탭에서 받아 둔 짝이 있으면 그 가이드로 (받기는 안 함)
        if (am != null) slug = am.g.slug;
        String url = "https://tftacademy.com/tierlist/comps" + (slug == null ? "" : "/" + slug);
        LinearLayout cd = card(b, "다른 사이트 가이드", slug == null ? "이 조합 가이드는 티어리스트에서 찾기" : "이 조합 가이드");
        TextView go = Ui.button(ctx, "TFT Academy 가이드 ↗");
        go.setOnClickListener(x -> openUrl(url));
        LinearLayout r = Ui.row(ctx);
        r.addView(go);
        cd.addView(r);
    }

    // ---- 카운터 ----

    private View tabCounters(Data.Comp c) {
        LinearLayout b = bodyCol();
        LinearLayout cd = card(b, "이 덱을 힘들게 하는 조합", "누르면 이동");
        cd.addView(note("같은 로비에 있으면 이 덱의 평균 등수가 나빠집니다."), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        for (int i = 0; i < c.counterId.length; i++) {
            Data.Comp o = data.byId.get(c.counterId[i]);
            if (o == null) continue;
            LinearLayout r = Ui.row(ctx);
            r.setPadding(Ui.dp(8), Ui.dp(8), Ui.dp(8), Ui.dp(8));
            r.setBackground(Ui.round(Ui.BG2, 10));
            r.addView(Ui.badge(ctx, o.tier));
            TextView n = Ui.line(ctx, "  " + o.name, 13.5f, Ui.TX, true);
            r.addView(n, Ui.lpw(0, -2, 1));
            float d = c.counterD[i];
            r.addView(Ui.line(ctx, (d >= 0 ? "+" : "") + Ui.f2(d) + "등", 13.5f, d > 0 ? Ui.BAD : Ui.GOOD, true));
            r.addView(Ui.line(ctx, "  ›", 15, Ui.TX3, false));
            r.setOnClickListener(x -> openComp(o.id));
            cd.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        }
        return b;
    }

    // ================= 설정 화면 =================

    private void renderSettings() {
        LinearLayout v = Ui.col(ctx);
        LinearLayout h = header();
        h.addView(circleBtn("‹", x -> { Prefs.screen = "list"; render(); }), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        h.addView(Ui.line(ctx, "설정", 16, Ui.TX, true), Ui.lpw(0, -2, 1));
        h.addView(circleBtn("✕", x -> svc.closePanel()));
        v.addView(h);
        LinearLayout b = bodyCol();

        // 앱 정보: 버전(1.x.y) · 마지막 업데이트(노트 맨 위 판 날짜·시각) + 업데이트 노트·주요 기능
        LinearLayout hc = card(b, "앱 정보", null);
        String vn = Updater.myVersionName(ctx), lu = NotesFeature.lastUpdate(ctx);
        hc.addView(infoRow("버전", vn.isEmpty() ? String.valueOf(Updater.myVersionCode(ctx)) : "v" + vn));
        if (!lu.isEmpty()) hc.addView(infoRow("마지막 업데이트", lu));
        LinearLayout hr = Ui.row(ctx);
        TextView un = Ui.button(ctx, "업데이트 노트");
        un.setOnClickListener(x -> notes.open(NotesFeature.NOTES, "settings"));
        hr.addView(un, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
        TextView fe = Ui.button(ctx, "주요 기능");
        fe.setOnClickListener(x -> notes.open(NotesFeature.FEATURES, "settings"));
        hr.addView(fe);
        hc.addView(hr, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));

        LinearLayout look = card(b, "화면", null);
        look.addView(settingRow("테마", Ui.THEMES, Prefs.theme, i -> { Prefs.theme = i; Prefs.dark = i <= 4; Prefs.gray = i == 3; Ui.setTheme(i); Ui.setAccent(Prefs.accent); }));
        look.addView(settingRow("포인트 색", Ui.ACCENTS, Prefs.accent, i -> { Prefs.accent = i; Ui.setTheme(Prefs.theme); Ui.setAccent(i); }));
        look.addView(settingRow("글자·아이콘", new String[]{"보통", "크게", "아주 크게"}, Prefs.uiScale, i -> { Prefs.uiScale = i; Ui.setScale(i); relayout(); }));
        look.addView(settingRow("패널 크기", new String[]{"작게", "보통", "크게"}, Prefs.panelSize, i -> { Prefs.panelSize = i; relayout(); }));
        int[] ops = {80, 88, 94, 100};
        int oi = 3;
        for (int i = 0; i < ops.length; i++) if (ops[i] == Prefs.opacity) oi = i;
        look.addView(settingRow("불투명도", new String[]{"80%", "88%", "94%", "100%"}, oi, i -> Prefs.opacity = ops[i]));
        look.addView(settingRow("버블 크기", new String[]{"아주 작게", "작게", "보통", "크게"}, Prefs.bubbleSize, i -> { Prefs.bubbleSize = i; svc.resizeBubble(); relayout(); }));
        look.addView(settingRow("외부 화면 클릭 시", new String[]{"패널 닫기", "패널 유지"}, Prefs.keepOpen ? 1 : 0, i -> { Prefs.keepOpen = i == 1; Prefs.save(); }));
        look.addView(rowHint("패널 유지: 게임을 조작해도 패널이 열려 있음 (폴더블 추천)"));
        LinearLayout prOut = Ui.col(ctx); // 좁은 패널: 이름을 위 줄로 (단추 두 개가 이름 칸 옆에 다 안 들어가 「기본 강…」으로 잘림)
        prOut.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
        LinearLayout pr = Ui.row(ctx);
        pr.setGravity(Gravity.CENTER_VERTICAL);
        TextView prName = Ui.line(ctx, "버블 사진", 13.5f, Ui.TX, false);
        if (narrow()) prOut.addView(prName, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 5));
        else pr.addView(prName, Ui.lp(Ui.dp(LABEL_W), -2));
        prOut.addView(pr);
        TextView pick = Ui.button(ctx, "내 사진 고르기");
        pick.setOnClickListener(x -> {
            svc.closePanel();
            ctx.startActivity(new android.content.Intent(ctx, MainActivity.class).setAction(MainActivity.ACTION_PICK_BUBBLE).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        });
        pr.addView(pick, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
        if (OverlayService.customBubble(ctx).exists()) {
            TextView def = Ui.button(ctx, "기본 강아지로");
            def.setOnClickListener(x -> { OverlayService.customBubble(ctx).delete(); svc.reloadBubble(); toast("기본 사진으로 바꿨습니다"); def.setVisibility(View.GONE); });
            pr.addView(def);
        }
        look.addView(prOut);
        look.addView(bullets("버블은 끌어서 원하는 곳에 둘 수 있습니다",
                "버블을 길게 누르면 종료 버튼이 나옵니다",
                "버블을 화면 아래 ✕로 끌어도 종료됩니다"), Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));

        mineSettings(b); // 순위 탭 「내 아이디」

        LinearLayout dc = card(b, "데이터", null);
        // 항목: 값 표 형태로 한 줄씩
        dc.addView(infoRow("패치", data.patch.isEmpty() ? "-" : data.patch));
        dc.addView(infoRow("갱신일", data.dateTime()));
        if (data.multiRank()) {
            dc.addView(infoRow("통계 랭크", data.selLabel() + " · 최근 " + data.days + "일"));
            dc.addView(infoRow("분석된 덱", String.format(Locale.ROOT, "%,d", data.selCount())));
            dc.addView(infoRow("랭크 고르기", "목록 위 '랭크' 단추에서 여러 개 골라 적용 (조합·유닛·아이템·콜라보에 같이 적용)"));
        } else {
            dc.addView(infoRow("기본 통계", Data.rankName(data.rank).replace("+", "") + " 이상 · 최근 " + data.days + "일"));
            dc.addView(infoRow("분석된 덱", String.format(Locale.ROOT, "%,d", data.games)));
            dc.addView(infoRow("조합 통계", "목록 위 '통계'에서 티어 변경 (플래티넘+ ~ 마스터+)"));
        }
        dc.addView(infoRow("조합 수", "메타 " + data.comps.size() + "개" + (CollabFeature.available(data) ? " · " + CollabFeature.LABEL + " " + data.collabs.size() + "개" : "")
                + (RewardsFeature.available(data) ? " · " + RewardsFeature.LABEL + " " + RewardsFeature.count(data) + "개" : "")));
        int bt = ctx.getResources().getIdentifier("build_time", "string", Panel.class.getPackage().getName());
        android.content.SharedPreferences vsp = Updater.sp(ctx);
        long myCode = Updater.myVersionCode(ctx), newCode = vsp.getLong("appCode", 0);
        dc.addView(infoRow("판 번호", myCode + (bt != 0 ? " (" + ctx.getString(bt) + ")" : ""))); // 업데이트 확인용 번호 (화면 버전은 위 「앱 정보」)
        // 최신 판: 마지막으로 확인한 서버 판 번호. 새 판이면 여기서도 바로 받기 (메인 화면 「새 버전」 띠를 못 봤을 때)
        dc.addView(infoRow("최신 판", newCode == 0 ? "아직 확인 안 함 · 「지금 확인」을 누르세요" : newCode > myCode ? newCode + " · 새 판이 있습니다" : newCode + " · 최신입니다"));
        if (newCode > myCode && !vsp.getString("appUrl", "").isEmpty()) {
            TextView get = Ui.primary(ctx, "새 판 받기 (" + newCode + ")");
            String url = vsp.getString("appUrl", "");
            get.setOnClickListener(x -> { UpdateInstaller.installNow(ctx, url); svc.closePanel(); }); // 앱이 직접 받아 설치 (실패하면 브라우저)
            dc.addView(get, Ui.margins(Ui.lp(-2, -2), 0, 4, 0, 4));
        }
        dc.addView(bullets("통계 데이터는 매일 오전 중에 새로 만들어집니다 (GitHub 예약이 늦게 돎)",
                "앱을 켤 때(1시간에 한 번)와 패널을 열 때(3분에 한 번) 새 데이터가 있으면 받아 옵니다",
                "내 아이디·즐겨찾기 새 판 확인은 화면이 켜져 있을 때 15분마다 합니다"), Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 2));
        android.content.SharedPreferences usp = Updater.sp(ctx);
        dc.addView(settingRow("절전 모드", new String[]{"끄기", "켜기"}, Prefs.saver ? 1 : 0, i -> { Prefs.saver = i == 1; Prefs.save(); }));
        dc.addView(rowHint("켜면 내 아이디·즐겨찾기 새 판은 패널을 열 때만 확인하고, 새 판 자동 설치는 충전 중에만 합니다. 끄면 화면이 켜져 있을 때 15분마다 확인합니다."));
        dc.addView(settingRow("자동 업데이트", new String[]{"켜기", "끄기"}, usp.getBoolean("autoUpdate", true) ? 0 : 1,
                i -> usp.edit().putBoolean("autoUpdate", i == 0).apply()), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        dc.addView(settingRow("받는 조건", new String[]{"항상", "Wi-Fi만"}, usp.getBoolean("wifiOnly", false) ? 1 : 0,
                i -> usp.edit().putBoolean("wifiOnly", i == 1).apply()));
        // 새 판을 Wi-Fi 일 때 미리 받아 두고, 패널을 닫고 2분 넘게 안 쓸 때 설치 (게임 중엔 안 함)
        dc.addView(settingRow("자동 업데이트 설치", new String[]{"켜기", "끄기"}, usp.getBoolean("autoInstall", true) ? 0 : 1,
                i -> usp.edit().putBoolean("autoInstall", i == 0).apply()));
        LinearLayout ur = Ui.row(ctx);
        TextView now = Ui.primary(ctx, "지금 확인");
        TextView res = Ui.text(ctx, usp.getString("lastResult", "아직 확인하지 않았습니다"), 12.5f, Ui.TX2, false);
        now.setOnClickListener(x -> {
            res.setText("확인 중...");
            Updater.check(ctx, true, (msg, changed) -> {
                res.setText(msg);
                // 새 data.json 읽기(휴대폰에서 1초 안팎)는 백그라운드에서 — 예전엔 여기서 화면 스레드가 멈췄음
                if (changed) { toast("최신 데이터를 적용했습니다"); reloadData(); }
                else if (usp.getLong("appCode", 0) > Updater.myVersionCode(ctx)) render(); // 새 앱 판 정보가 들어왔으면 「최신 판」 줄·받기 단추를 보이게
            });
        });
        ur.setGravity(Gravity.CENTER_VERTICAL);
        ur.addView(now);
        ur.addView(res, Ui.margins(Ui.lpw(0, -2, 1), 10, 0, 0, 0));
        dc.addView(ur, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));

        TextView quit = Ui.button(ctx, "위젯 종료");
        quit.setTextColor(Ui.BAD);
        quit.setOnClickListener(x -> svc.stopSelf());
        b.addView(quit, Ui.margins(Ui.lp(-2, -2), 0, 4, 0, 14));

        // 제작자 한마디: 데이터 갱신 때 서버(creator.json)에서 바뀜. 나중에 후원 안내 등을 넣을 자리
        String cm = usp.getString("creatorText", "");
        if (cm.isEmpty()) cm = "개인용 앱입니다. 원본 FreeWorld TFT(github.com/freeworldtft) 소스를 고쳐 만들었습니다.";
        LinearLayout cc = card(b, "앱 정보", null);
        TextView ct = Ui.text(ctx, cm, 13.5f, Ui.TX, false);
        ct.setLineSpacing(0, 1.4f);
        ct.setTextIsSelectable(false);
        cc.addView(ct);
        String curl = usp.getString("creatorUrl", "");
        if (!curl.isEmpty()) {
            TextView cl = Ui.button(ctx, usp.getString("creatorLink", "").isEmpty() ? "바로 가기" : usp.getString("creatorLink", ""));
            cl.setOnClickListener(x -> openUrl(curl));
            cc.addView(cl, Ui.margins(Ui.lp(-2, -2), 0, 8, 0, 0));
        }
        View bottomGap = new View(ctx);
        b.addView(bottomGap, Ui.lp(-1, Ui.dp(12)));
        ScrollView sv = new ScrollView(ctx);
        sv.addView(b);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        setContent(v);
    }

    /** 설정 「내 아이디」 카드: 아이디마다 한 줄(이름·서버 · 새 판 알림 켬/끔 · 지우기), 최대 5개 */
    private void mineSettings(LinearLayout b) {
        List<RankerMine.Id> ms = RankerMine.mines(ctx);
        LinearLayout mc = card(b, "내 아이디", "순위 탭 · " + ms.size() + "/" + RankerMine.MAX_MINE);
        if (ms.isEmpty()) {
            LinearLayout r = Ui.row(ctx);
            r.setPadding(0, Ui.dp(4), 0, Ui.dp(4));
            r.addView(Ui.text(ctx, "없음 · 순위 탭에서 사람을 열고 「내 아이디로」", 13, Ui.TX3, false), Ui.lpw(0, -2, 1));
            mc.addView(r);
            return;
        }
        for (RankerMine.Id me : ms) {
            String k = me.key();
            LinearLayout r = Ui.row(ctx);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, Ui.dp(4), 0, Ui.dp(4));
            r.addView(Ui.text(ctx, me.show() + " · " + LeaderboardFeature.regionName(me.r), 13, Ui.TX, false), Ui.lpw(0, -2, 1));
            TextView al = Ui.chip(ctx, me.al ? "🔔 알림 켬" : "🔕 알림 끔", me.al);
            al.setOnClickListener(x -> { RankerMine.setMineAlert(ctx, k, !me.al); render(); });
            r.addView(al, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
            TextView del = Ui.button(ctx, "지우기");
            del.setOnClickListener(x -> { RankerMine.removeMine(ctx, k); render(); });
            r.addView(del, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
            mc.addView(r);
        }
        mc.addView(rowHint("새 판 알림: 화면이 켜져 있을 때 15분마다 · 「방금 판 4등 · +23 LP」" + (ms.size() > 1 ? " (아이디 이름이 앞에 붙음)" : "")));
    }

    interface IntAction { void run(int i); }

    private boolean showSituHelp = false; // 상황별 조합 설명 펼침

    /** 자주 묻는 질문 한 항목: 질문(굵게) + 답 */
    private View faq(String q, String a) {
        LinearLayout c = Ui.col(ctx);
        c.setPadding(0, Ui.dp(4), 0, Ui.dp(8));
        c.addView(Ui.text(ctx, q, 13.5f, Ui.TX, true));
        TextView t = Ui.text(ctx, a, 13, Ui.TX2, false);
        t.setLineSpacing(0, 1.25f);
        t.setPadding(0, Ui.dp(3), 0, 0);
        c.addView(t);
        return c;
    }

    private static final int LABEL_W = 118; // 설정 왼쪽 이름 칸 폭 (dp)

    /** 설정 줄 바로 아래의 짧은 설명 (선택지와 같은 줄 시작) */
    private View rowHint(String s) {
        TextView t = Ui.text(ctx, s, 12, Ui.TX3, false);
        t.setPadding(narrow() ? 0 : Ui.dp(LABEL_W), 0, 0, Ui.dp(4));
        return t;
    }

    /** 안내 글을 '·' 한 줄씩 */
    private View bullets(String... lines) {
        LinearLayout c = Ui.col(ctx);
        for (String l : lines) {
            LinearLayout r = Ui.row(ctx);
            r.setPadding(0, Ui.dp(2), 0, Ui.dp(2));
            r.addView(Ui.line(ctx, "·", 13, Ui.TX3, true), Ui.lp(Ui.dp(14), -2));
            TextView t = Ui.text(ctx, l, 13, Ui.TX2, false);
            t.setLineSpacing(0, 1.25f);
            r.addView(t, Ui.lpw(0, -2, 1));
            c.addView(r);
        }
        return c;
    }

    /** 데이터 정보: 이름 | 값 */
    private View infoRow(String k, String val) {
        LinearLayout r = Ui.row(ctx);
        r.setPadding(0, Ui.dp(4), 0, Ui.dp(4));
        r.addView(Ui.line(ctx, k, 13, Ui.TX3, false), Ui.lp(Ui.dp(LABEL_W), -2));
        r.addView(Ui.text(ctx, val, 13.5f, Ui.TX, false), Ui.lpw(0, -2, 1));
        return r;
    }

    private View settingRow(String label, String[] opts, int on, IntAction act) {
        // 좁은 패널(글자 「아주 크게」 등): 이름 칸 118dp 를 빼면 선택지 칸이 140dp 남짓이라 「아주 크게」 같은 끝 선택지가 밖으로 밀림 → 이름 아래 줄에 선택지
        boolean stack = narrow();
        LinearLayout r = stack ? Ui.col(ctx) : Ui.row(ctx);
        if (!stack) r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
        r.addView(Ui.line(ctx, label, 13.5f, Ui.TX, false), stack ? Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 5) : Ui.lp(Ui.dp(LABEL_W), -2));
        LinearLayout seg = Ui.row(ctx);
        seg.setBackground(Ui.round(Ui.BG2, 9));
        seg.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(3), Ui.dp(3));
        for (int i = 0; i < opts.length; i++) {
            final int k = i;
            boolean sel = i == on;
            TextView c = Ui.line(ctx, opts[i], 12.5f, sel ? Ui.ON_AC : Ui.TX2, sel);
            c.setGravity(Gravity.CENTER);
            c.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(12), Ui.dp(6));
            if (sel) c.setBackground(Ui.round(Ui.AC, 7));
            c.setOnClickListener(x -> { act.run(k); Prefs.save(); render(); });
            seg.addView(c);
        }
        r.addView(hscroll(seg), stack ? Ui.lp(-1, -2) : Ui.lpw(0, -2, 1));
        return r;
    }

    void openUrl(String url) {
        // 구글 플레이 앱 주소면 플레이 스토어 앱으로 바로 (없으면 아래에서 브라우저로)
        android.net.Uri u = android.net.Uri.parse(url);
        if ("play.google.com".equals(u.getHost()) && u.getQueryParameter("id") != null) {
            try {
                ctx.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=" + u.getQueryParameter("id")))
                        .setPackage("com.android.vending").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                svc.closePanel();
                return;
            } catch (Exception ignored) {}
        }
        try {
            ctx.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            svc.closePanel();
        } catch (Exception e) { toast("브라우저를 열 수 없습니다"); }
    }

    void toast(String s) { Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show(); }
}
