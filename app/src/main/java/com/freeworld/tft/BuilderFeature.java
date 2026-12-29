package com.freeworld.tft;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 「빌더」 탭: 챔피언을 담고 별·아이템을 달면 특성 단계를 계산하고, 담은 챔피언과 가장 많이 겹치는 통계 조합을 보여 줍니다.
 * 4줄×7칸 육각 배치판: 담은 챔피언은 모두 판 위에 있음 — 목록에서 누르면 빈 칸에 바로 놓임(autoCell), 끌면 판 안에서 옮김(겹치면 자리 바꿈).
 * 판의 챔피언을 누르면 빼기(되돌리기), 길게 누르면 별·아이템 편집.
 * 특성 계산은 판 위치와 무관하게 담은 챔피언 전체 기준.
 * 담은 구성은 이름을 붙여 여러 개 저장합니다 (SharedPreferences "fw_builder" 의 JSON).
 * 모양은 기존 화면 것을 그대로: 챔피언 고르기 = 유닛 탭 격자, 특성 = 조합 목록의 특성 칩, 조합 줄 = 조합 목록 줄(Panel.compRow),
 * 저장·불러오기 판 = 랭크 고르기 판, 검색칸 = 아이템·유닛 탭 검색칸(Panel.nameFilter).
 */
final class BuilderFeature {
    static final String ID = "builder";
    static final String LABEL = "빌더";
    static final int MAX = 12;       // 담을 수 있는 칸
    static final int MAX_ITEMS = 3;  // 칸마다 아이템
    private static final String SP = "fw_builder";

    /** cell = 판 칸 (1~28, 조합 데이터 pos 와 같은 번호 — 1~7 이 맨 뒷줄(아래), 22~28 이 맨 앞줄(위)), 0 = 아직 칸 없음(옛 저장 등) → placeAll 이 빈 칸에 놓음 */
    static final class Slot { String u; int star = 1; int cell; final List<String> items = new ArrayList<>(); }

    // 패널을 닫았다 열어도 남게 static. 앱을 다시 켜면 저장소의 "cur" 에서 읽음
    private static final List<Slot> slots = new ArrayList<>();
    private static boolean loaded = false;
    private static String curName = "";     // 불러오거나 저장한 이름 (저장 칸 기본값)
    private static int editIdx = -1;        // 편집 중인 칸 (-1 = 챔피언 고르기)
    private static String box = null;       // 펼친 판: save / load / clear
    private static String confirmDel = null; // 지우기 확인 중인 저장 이름
    private static int poolCost = 0;        // 챔피언 고르기 가격 필터 (유닛 탭과 따로)
    private static String itemCat = "all";  // 아이템 고르기 종류
    private static int scrollY = 0;
    private static boolean jumpLower = false; // 다시 그린 뒤 편집·판 위치로 스크롤
    private static Slot undoSlot = null;     // 방금 뺀 챔피언 (되돌리기용)
    private static int undoIdx = -1;
    private static long undoUntil = 0;      // 되돌리기 글자 단추를 보여 줄 시각까지
    private static final long UNDO_MS = 3000;

    private final Panel p;
    private ScrollView sv;
    private LinearLayout traitBox, simBox, editInner, undoBar;
    private TextView countLine;
    private LinearLayout rootV;   // 끄는 초상화를 그릴 덮개(overlay)의 주인
    private HexBoard board;
    private final Handler main = new Handler(Looper.getMainLooper());

    BuilderFeature(Panel p) { this.p = p; }

    // ================= 상징 아이템 → 특성 =================

    // 뒤 스레드(조합 찾기·가치 계산)와 화면이 함께 쓰는 표: 새 표를 따로 다 만든 뒤 한 번에 바꿔 끼움 — 읽는 쪽은 늘 완성된 표만 봄 (12-28 사용자)
    private static volatile Data embFor;
    private static volatile Map<String, String> embTrait = new HashMap<>();
    private static volatile Map<String, Integer> poolTraitN = new HashMap<>(); // 특성별 챔피언 수 (특수 특성 알아보기용)

    /**
     * 상징 아이템이 주는 특성. 1) 데이터의 조합별 상징 통계(아이템, 특성) 짝을 씀 — 특성 이름이 챔피언 쪽과 대소문자만 다르면
     *  (예: 비치 팝 DA_Oceansong19 ↔ 챔피언 DA_OceanSong19) 챔피언 쪽 이름으로 맞춤. 서로 다른 특성으로 나오면 버림.
     * 2) 짝이 없는 상징은 아이템 이름이 정확히 「특성 이름 + " 상징"」이고 그런 특성이 하나뿐일 때만.
     */
    private static void buildEmblems(Data d) {
        if (embFor == d) return;
        synchronized (BuilderFeature.class) { // 두 스레드가 같이 만들지 않게 (12-28 사용자)
            if (embFor == d) return;
            Map<String, String> et = new HashMap<>();
            Map<String, Integer> pn = new HashMap<>();
            buildEmblems(d, et, pn);
            embTrait = et; poolTraitN = pn;
            embFor = d; // 표를 다 바꾼 뒤에 표시 (먼저 하면 다른 스레드가 빈 표를 씀)
        }
    }

    private static void buildEmblems(Data d, Map<String, String> embTrait, Map<String, Integer> poolTraitN) {
        Set<String> used = new HashSet<>();
        for (String u : d.unitInfo.keySet()) {
            Data.Unit du = d.units.get(u);
            if (du == null) continue;
            for (String t : du.traits) { used.add(t); Integer n = poolTraitN.get(t); poolTraitN.put(t, n == null ? 1 : n + 1); }
        }
        Map<String, String> seen = new HashMap<>();
        Set<String> conflict = new HashSet<>();
        for (Data.Comp c : d.comps) for (Data.Emb e : c.embl) {
            if (e.trait == null || e.item == null || !d.items.containsKey(e.item)) continue;
            String t = canon(e.trait, used);
            if (t == null) continue;
            String old = seen.put(e.item, t);
            if (old != null && !old.equals(t)) conflict.add(e.item);
        }
        for (String k : conflict) seen.remove(k);
        embTrait.putAll(seen);
        for (Data.Item it : d.items.values()) {
            if (!it.emblem || embTrait.containsKey(it.api) || conflict.contains(it.api) || it.name == null || !it.name.endsWith(" 상징")) continue;
            String nm = it.name.substring(0, it.name.length() - 3);
            String hit = null;
            int n = 0;
            for (String t : used) { Data.Trait dt = d.traits.get(t); if (dt != null && nm.equals(dt.name)) { hit = t; n++; } }
            if (n == 1) embTrait.put(it.api, hit);
        }
    }

    /** 상징 아이템이 주는 특성 (스미치 해금 화면도 씀). 모르면 null */
    static String emblemTrait(Data d, String item) { buildEmblems(d); return embTrait.get(item); }

    /** 지금 빌더에 담은 칸들 (스미치 해금 화면의 「빌더에서 가져오기」) */
    static List<Slot> current(Context c) { load(c); return new ArrayList<>(slots); }

    private static String canon(String t, Set<String> used) {
        if (used.contains(t)) return t;
        for (String u : used) if (u.equalsIgnoreCase(t)) return u;
        return null;
    }

    // ================= 특성 계산 =================

    static final class TraitRow { Data.Trait t; int count, lv, next; boolean special; }

    /** 켜진 단계: 기준 수 이하인 마지막 단계. 같은 수가 이어지면(특수 조건 단계) 앞 단계로 봄 — 조합 데이터의 단계와 맞춰 확인함 */
    static int level(int[] bp, int c) {
        int l = 0;
        for (int i = 0; i < bp.length; i++) if (bp[i] <= c && (l == 0 || bp[i] != bp[l - 1])) l = i + 1;
        return l;
    }

    /** 담은 챔피언(같은 챔피언은 한 번)과 상징으로 특성마다 몇 명인지 세어 단계를 붙임. 켜진 것 → 하나만 더 넣으면 켜지는 것 → 나머지 */
    private List<TraitRow> traitRows() {
        Data data = p.data;
        Map<String, Set<String>> per = new LinkedHashMap<>(); // 챔피언 → 특성 (상징 포함)
        for (Slot s : slots) {
            Set<String> ts = per.get(s.u);
            if (ts == null) {
                ts = new HashSet<>();
                Data.Unit du = data.units.get(s.u);
                if (du != null) ts.addAll(Arrays.asList(du.traits));
                per.put(s.u, ts);
            }
            for (String it : s.items) { String t = embTrait.get(it); if (t != null) ts.add(t); }
        }
        Map<String, Integer> cnt = new LinkedHashMap<>();
        for (Set<String> ts : per.values()) for (String t : ts) { Integer n = cnt.get(t); cnt.put(t, n == null ? 1 : n + 1); }
        List<TraitRow> rows = new ArrayList<>();
        for (Map.Entry<String, Integer> e : cnt.entrySet()) {
            Data.Trait t = data.traits.get(e.getKey());
            if (t == null || t.bp.length == 0) continue;
            if (t.bp.length == 1 && t.bp[0] <= 1) continue; // 고유 특성(1명) — 기존 특성 칩처럼 뺌
            TraitRow r = new TraitRow();
            r.t = t; r.count = e.getValue(); r.lv = level(t.bp, r.count);
            for (int b : t.bp) if (b > r.count) { r.next = b; break; }
            boolean dup = false;
            for (int i = 1; i < t.bp.length; i++) if (t.bp[i] == t.bp[i - 1]) dup = true;
            Integer pn = poolTraitN.get(t.api);
            r.special = dup || t.bp[t.bp.length - 1] > (pn == null ? 0 : pn) + 3; // 챔피언 수만으로는 못 채우는 단계가 있는 특성
            rows.add(r);
        }
        Collections.sort(rows, (a, b) -> {
            boolean aa = on(a), bb = on(b);
            if (aa != bb) return aa ? -1 : 1;
            if (aa) {
                int sa = a.t.st[a.lv - 1], sb = b.t.st[b.lv - 1];
                if (sa != sb) return sb - sa;
                return b.t.bp[b.lv - 1] - a.t.bp[a.lv - 1];
            }
            int na = a.next == 0 ? 99 : a.next - a.count, nb = b.next == 0 ? 99 : b.next - b.count;
            if (na != nb) return na - nb;
            return b.count - a.count;
        });
        return rows;
    }

    /** 켜진 것으로 보여 줄지: 1명 단계(하트스틸 1 등)는 기존 특성 칩처럼 켜진 것으로 치지 않음 */
    /**
     * 켜졌는지: 1명짜리 고유 특성(단계가 1 하나뿐)만 뺌. 하트스틸·R&B 처럼 1명부터 켜지고 단계가 더 있는 특성은 1명이어도 켜진 색 (12-29 사용자)
     */
    private static boolean on(TraitRow r) { return r.lv >= 1 && r.t.st.length >= r.lv && (r.t.bp[r.lv - 1] > 1 || r.t.bp.length > 1); }

    // ================= 화면 =================

    void renderList(LinearLayout v) {
        Context ctx = p.ctx;
        Data data = p.data;
        load(ctx);
        buildEmblems(data);
        if (placeAll(data)) saveCur(ctx); // 옛 저장·가져오기로 칸이 없는 챔피언은 빈 칸에 놓음
        if (editIdx >= slots.size()) editIdx = -1;
        editInner = null;
        boolean shortH = p.shortH();

        // 머리: 담은 수 · 비우기 · 저장 · 불러오기
        LinearLayout head = Ui.row(ctx);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(12), 0, Ui.dp(10), Ui.dp(6));
        countLine = Ui.line(ctx, "", 12.5f, Ui.TX, true);
        head.addView(countLine, Ui.lpw(0, -2, 1));
        if (!slots.isEmpty()) {
            TextView clr = Ui.line(ctx, "비우기", 12, Ui.TX2, false);
            clr.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(8), Ui.dp(6));
            clr.setOnClickListener(x -> openBox("clear"));
            head.addView(clr);
        }
        if (SmeechFeature.available(data)) {
            // 스미치 해금 도우미 (lolchess 「스미치 해금」과 같은 계산): 따로 화면, 뒤로 가기로 빌더에 돌아옴
            TextView smb = Ui.button(ctx, "스미치");
            smb.setOnClickListener(x -> p.openSmeech());
            head.addView(smb, Ui.margins(Ui.lp(-2, -2), 4, 0, 0, 0));
        }
        TextView sb = "save".equals(box) ? Ui.primary(ctx, "저장 ▴") : Ui.button(ctx, "저장");
        sb.setOnClickListener(x -> openBox("save"));
        head.addView(sb, Ui.margins(Ui.lp(-2, -2), 4, 0, 6, 0));
        TextView lb = "load".equals(box) ? Ui.primary(ctx, "불러오기 ▴") : Ui.button(ctx, "불러오기 ▾");
        lb.setOnClickListener(x -> openBox("load"));
        head.addView(lb);
        // 좁은 패널(글자 「아주 크게」 등): 단추 4개(약 255dp)에 밀려 「담은 챔피언 n/12」가 「담…」로 잘리면 단추 위 줄로 올림
        int btnW = 0;
        for (int i = 1; i < head.getChildCount(); i++) btnW += Ui.wrapW(head.getChildAt(i));
        int cntW = (int) countLine.getPaint().measureText("담은 챔피언 " + MAX + "/" + MAX);
        if (Ui.dp(p.widthDp - 22) - btnW < cntW) {
            head.removeView(countLine);
            head.addView(new View(ctx), 0, Ui.lpw(0, 1, 1)); // 단추는 오른쪽 그대로
            countLine.setPadding(Ui.dp(12), 0, Ui.dp(10), Ui.dp(4));
            v.addView(countLine);
        }
        v.addView(head);

        traitBox = Ui.col(ctx);
        simBox = Ui.col(ctx);
        LinearLayout body = Ui.col(ctx);
        body.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        // 보통 화면: 특성·되돌리기는 위에 고정, 판부터 스크롤. 낮은 화면: 모두 스크롤. 어느 쪽이든 되돌리기 줄은 판 바로 위
        LinearLayout fixedTop = shortH ? body : v;
        int side = shortH ? 2 : 10;
        rootV = v;
        fixedTop.addView(traitBox, Ui.margins(Ui.lp(-1, -2), side, 0, side, 6));
        undoBar = Ui.row(ctx);
        undoBar.setGravity(Gravity.CENTER_VERTICAL);
        fixedTop.addView(undoBar, Ui.margins(Ui.lp(-1, -2), side, 0, side, 2));

        // 배치판: 늘 보임 (비어 있어도). 특성 목록 아래, 스크롤 되는 쪽 맨 위
        LinearLayout bb = Ui.col(ctx);
        bb.setGravity(Gravity.CENTER_HORIZONTAL);
        board = new HexBoard(ctx);
        bb.addView(board, Ui.lp(-1, -2));
        TextView bh = Ui.text(ctx, slots.isEmpty() ? "아래 목록에서 챔피언을 누르면 판의 빈 칸에 놓입니다 (최대 " + MAX + "명)"
                : "끌어서 옮기기 (다른 챔피언 칸에 놓으면 자리 바꿈)\n누르면 빼기 · 길게 누르면 별·아이템", 11, Ui.TX3, false);
        bh.setGravity(Gravity.CENTER);
        bh.setPadding(0, Ui.dp(4), 0, 0);
        bb.addView(bh, Ui.lp(-1, -2));
        body.addView(bb, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));

        LinearLayout lower = Ui.col(ctx);
        body.addView(lower);
        p.tierRefresh = null;
        if (box != null) lower.addView(boxView(), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        else if (editIdx >= 0) editor(lower);
        else pool(lower);
        body.addView(simBox, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));

        sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(body);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
        refresh(false);
        ScrollView s = sv;
        // 편집·판을 열면 그 자리로 (배치판이 위에 있어서 보통 화면에서도 lower 위치로)
        if (jumpLower) { jumpLower = false; s.post(() -> { scrollY = lower.getTop(); s.scrollTo(0, scrollY); }); }
        else { int y = scrollY; s.post(() -> s.scrollTo(0, y)); }
        s.setOnScrollChangeListener((vv, x, ny, ox, oy) -> scrollY = ny);
    }

    private void openBox(String b) {
        box = b.equals(box) ? null : b;
        confirmDel = null;
        editIdx = -1;
        Prefs.tierQuery = "";
        jumpLower = true;
        p.render();
    }

    /** 담은 칸·특성·비슷한 조합·편집 칸·아래 목록 강조를 다시 그림 (검색칸·키보드는 그대로) */
    private void refresh(boolean persist) {
        if (persist) saveCur(p.ctx);
        countLine.setText("담은 챔피언 " + slots.size() + "/" + MAX);
        drawUndo();
        if (board != null) board.invalidate();
        drawTraits();
        drawSimilar();
        if (editInner != null && editIdx >= 0) drawEditor();
        if (p.tierRefresh != null) p.tierRefresh.run();
    }

    private Set<String> mine() {
        Set<String> s = new LinkedHashSet<>();
        for (Slot x : slots) s.add(x.u);
        return s;
    }

    // ---- 자동 배치 (목록에서 담기 · 옛 저장 · 가져오기) ----

    private static Data prefFor;
    private static final Map<String, int[]> prefCells = new HashMap<>(); // 챔피언 → 자주 서는 칸 (많은 순)

    /** 조합 상세 배치 자료(조합마다 pos: 챔피언 → 선호 칸 순서)를 모아 챔피언별 자주 서는 칸 순위를 만듦. 앞 순서일수록 점수 큼 */
    private static void buildPrefs(Data d) {
        if (prefFor == d) return;
        prefFor = d;
        prefCells.clear();
        Map<String, float[]> sc = new HashMap<>();
        for (Data.Comp c : d.comps) {
            if (c.pos == null) continue;
            for (Map.Entry<String, int[]> e : c.pos.entrySet()) {
                int[] cl = e.getValue();
                if (cl == null) continue;
                float[] a = sc.get(e.getKey());
                if (a == null) { a = new float[29]; sc.put(e.getKey(), a); }
                for (int k = 0; k < cl.length; k++) if (cl[k] >= 1 && cl[k] <= 28) a[cl[k]] += cl.length - k;
            }
        }
        for (Map.Entry<String, float[]> e : sc.entrySet()) {
            float[] a = e.getValue();
            List<Integer> l = new ArrayList<>();
            for (int c = 1; c <= 28; c++) if (a[c] > 0) l.add(c);
            Collections.sort(l, (x, y) -> Float.compare(a[y], a[x]));
            int[] r = new int[l.size()];
            for (int k = 0; k < r.length; k++) r[k] = l.get(k);
            if (r.length > 0) prefCells.put(e.getKey(), r);
        }
    }

    /**
     * 이 챔피언을 놓을 빈 칸. 1) 배치 자료에서 자주 서는 칸 중 빈 칸 (많은 순)
     * 2) 다 찼으면 가장 자주 서는 칸에서 가까운 빈 칸 — 같은 줄 먼저, 그다음 가까운 줄 (근접형은 앞줄, 원거리는 뒷줄에 모임)
     * 3) 배치 자료가 없으면 앞줄(22~28) 왼쪽부터. 빈 칸이 없으면 0
     */
    private static int autoCell(Data d, String u, Set<Integer> taken) {
        int base = 22;
        if (d != null) {
            buildPrefs(d);
            int[] pref = prefCells.get(u);
            if (pref != null) {
                for (int c : pref) if (!taken.contains(c)) return c;
                base = pref[0];
            }
        }
        int br = (base - 1) / 7, bc = (base - 1) % 7, best = 0, bk = Integer.MAX_VALUE;
        for (int c = 1; c <= 28; c++) {
            if (taken.contains(c)) continue;
            int k = Math.abs((c - 1) / 7 - br) * 10 + Math.abs((c - 1) % 7 - bc);
            if (k < bk) { bk = k; best = c; }
        }
        return best;
    }

    /** 칸이 없거나(0) 겹친 챔피언을 빈 칸에 놓음. 바꾼 것이 있으면 true */
    private static boolean placeAll(Data d) {
        boolean ch = false;
        Set<Integer> taken = new HashSet<>();
        for (Slot s : slots) {
            if (s.cell >= 1 && s.cell <= 28 && taken.add(s.cell)) continue;
            if (s.cell != 0) { s.cell = 0; ch = true; }
        }
        for (Slot s : slots) {
            if (s.cell != 0) continue;
            int c = autoCell(d, s.u, taken);
            if (c == 0) continue;
            s.cell = c;
            taken.add(c);
            ch = true;
        }
        return ch;
    }

    // ---- 빼기 · 되돌리기 ----

    /** 담은 챔피언 하나를 뺌 (누르기). 바로 위에 「되돌리기」 글자 단추를 3초 보여 줌 */
    private void removeSlot(int i) {
        if (i < 0 || i >= slots.size()) return;
        undoSlot = slots.remove(i);
        undoIdx = i;
        undoUntil = System.currentTimeMillis() + UNDO_MS;
        boolean full = false;
        if (editIdx == i) { editIdx = -1; full = true; }
        else if (editIdx > i) editIdx--;
        if (full || slots.isEmpty()) { Prefs.tierQuery = ""; saveCur(p.ctx); p.render(); }
        else refresh(true);
    }

    private void undoRemove() {
        Slot s = undoSlot;
        undoSlot = null;
        undoUntil = 0;
        if (s == null) return;
        if (slots.size() >= MAX) { p.toast("최대 " + MAX + "칸이라 되돌릴 수 없습니다"); refresh(false); return; }
        if (s.cell != 0 && slotAt(s.cell) >= 0) s.cell = 0; // 그 사이 다른 챔피언이 그 칸에 놓였으면 다른 빈 칸으로
        int at = Math.max(0, Math.min(undoIdx, slots.size()));
        slots.add(at, s);
        placeAll(p.data);
        if (editIdx >= at) editIdx++;
        if (slots.size() == 1) { saveCur(p.ctx); p.render(); } else refresh(true); // 빈 판에서 되돌리면 머리의 「비우기」·판 안내가 바뀌도록 다시 그림
    }

    private void drawUndo() {
        if (undoBar == null) return;
        undoBar.removeAllViews();
        long left = undoUntil - System.currentTimeMillis();
        if (undoSlot == null || left <= 0) { undoBar.setVisibility(View.GONE); return; }
        undoBar.setVisibility(View.VISIBLE);
        Context ctx = p.ctx;
        undoBar.addView(Ui.line(ctx, p.unitName(undoSlot.u) + " 뺌", 12, Ui.TX2, false), Ui.lpw(0, -2, 1));
        TextView u = Ui.line(ctx, "되돌리기", 12, Ui.AC, true);
        u.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(4), Ui.dp(4));
        u.setOnClickListener(x -> undoRemove());
        undoBar.addView(u);
        LinearLayout bar = undoBar;
        bar.postDelayed(() -> { if (System.currentTimeMillis() >= undoUntil && bar == undoBar) { undoSlot = null; bar.removeAllViews(); bar.setVisibility(View.GONE); } }, left + 50);
    }

    // ---- 끌기 · 누르기 · 길게 누르기 (배치판) ----

    /** 이 칸(1~28)에 놓인 담은 챔피언 번호, 없으면 -1 */
    private static int slotAt(int cell) {
        for (int i = 0; i < slots.size(); i++) if (slots.get(i).cell == cell) return i;
        return -1;
    }

    /**
     * 손가락 하나의 동작을 누르기 / 길게 누르기 / 끌기로 나눔. touch slop 이상 움직이면 끌기,
     * 움직이지 않고 길게 누르면 편집, 그 밖은 누르기(빼기).
     * 끄는 동안: 초상화가 손가락 위를 따라오고(rootV 덮개), 놓일 판 칸을 AC 테두리로 표시.
     */
    private final class Drag {
        int src = -1;
        float x0, y0;
        boolean dragging, longDone;
        Drawable ghost;
        final Runnable longPress = () -> {
            if (dragging || src < 0 || src >= slots.size()) return;
            longDone = true;
            if (rootV != null) rootV.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            editIdx = src;
            box = null;
            Prefs.tierQuery = "";
            jumpLower = true;
            p.render();
        };

        boolean touch(View v, MotionEvent e, int slot) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    src = slot; x0 = e.getRawX(); y0 = e.getRawY(); dragging = false; longDone = false;
                    if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true); // 스크롤이 끌기를 가로채지 않게
                    main.postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (longDone) return true;
                    float dx = e.getRawX() - x0, dy = e.getRawY() - y0;
                    if (!dragging && Math.hypot(dx, dy) > ViewConfiguration.get(p.ctx).getScaledTouchSlop()) {
                        dragging = true;
                        main.removeCallbacks(longPress);
                        startGhost();
                        if (board != null) { board.dragSrc = src; board.invalidate(); }
                    }
                    if (dragging) { moveGhost(e.getRawX(), e.getRawY()); markTarget(e.getRawX(), e.getRawY()); }
                    return true;
                case MotionEvent.ACTION_UP:
                    main.removeCallbacks(longPress);
                    if (longDone) return true;
                    if (dragging) { float rx = e.getRawX(), ry = e.getRawY(); end(); drop(src, rx, ry); }
                    else { int s = src; v.post(() -> removeSlot(s)); }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    main.removeCallbacks(longPress);
                    end();
                    if (board != null) board.invalidate();
                    return true;
            }
            return true;
        }

        private void startGhost() {
            if (rootV == null || src < 0 || src >= slots.size()) return;
            Slot s = slots.get(src);
            Bitmap b = Icons.get('u', s.u);
            Data.Unit du = p.data.units.get(s.u);
            int border = du == null ? Ui.LN : Ui.costColor(du.cost);
            boolean lock = p.data.locked.contains(s.u);
            ghost = new Drawable() {
                final Paint f = new Paint(Paint.ANTI_ALIAS_FLAG), st = new Paint(Paint.ANTI_ALIAS_FLAG), bp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
                final RectF r = new RectF();
                final Path clip = new Path();
                { st.setStyle(Paint.Style.STROKE); st.setStrokeWidth(Ui.dp(2)); st.setColor(border); f.setColor(Ui.CARD); }
                @Override public void draw(Canvas c) {
                    r.set(getBounds());
                    float rad = Ui.dp(8);
                    clip.reset(); clip.addRoundRect(r, rad, rad, Path.Direction.CW);
                    c.drawRoundRect(r, rad, rad, f);
                    if (b != null) { c.save(); c.clipPath(clip); c.drawBitmap(b, null, r, bp); c.restore(); }
                    c.drawRoundRect(r, rad, rad, st);
                    if (lock) { float w = r.width(); Widgets.drawLock(c, r.left + w * 0.2f, r.top + w * 0.2f, w * 0.36f); } // 해금 유닛 (IconRow 초상화와 같은 자리·크기)
                }
                @Override public void setAlpha(int a) { }
                @Override public void setColorFilter(ColorFilter cf) { }
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            };
            rootV.getOverlay().add(ghost);
        }

        private void moveGhost(float rx, float ry) {
            if (ghost == null || rootV == null) return;
            int[] o = new int[2];
            rootV.getLocationOnScreen(o);
            int sz = Ui.dp(44);
            int cx = (int) rx - o[0], cy = (int) ry - o[1] - Ui.dp(34); // 손가락에 가리지 않게 조금 위
            ghost.setBounds(cx - sz / 2, cy - sz / 2, cx + sz / 2, cy + sz / 2);
            rootV.invalidate();
        }

        private void markTarget(float rx, float ry) {
            int cell = board == null ? 0 : board.cellAtRaw(rx, ry);
            if (board != null && board.dropCell != cell) { board.dropCell = cell; board.invalidate(); }
        }

        private void end() {
            dragging = false;
            if (ghost != null && rootV != null) { rootV.getOverlay().remove(ghost); rootV.invalidate(); }
            ghost = null;
            if (board != null) { board.dragSrc = -1; board.dropCell = 0; }
        }
    }

    /** 끌어 놓기: 판 칸이면 그 칸으로 (다른 챔피언이 있으면 서로 자리 바꿈), 판 밖이면 취소 (원래 자리 그대로, 빠지지 않음) */
    private void drop(int si, float rx, float ry) {
        if (si < 0 || si >= slots.size()) { refresh(false); return; }
        Slot s = slots.get(si);
        int cell = board == null ? 0 : board.cellAtRaw(rx, ry);
        boolean changed = false;
        if (cell > 0) {
            int other = slotAt(cell);
            if (other != si) {
                if (other >= 0) slots.get(other).cell = s.cell; // 자리 바꿈
                s.cell = cell;
                changed = true;
            }
        }
        // 판 뷰가 이 손가락 처리 중이라 다시 그리기는 다음 차례로
        boolean ch = changed;
        main.post(() -> refresh(ch));
    }

    // ---- 육각 배치판 ----

    /** 4줄×7칸 육각 배치판. 칸 모양·번호는 조합 상세 배치(Widgets.Board)와 같음: 표시 칸 y(0~27, 위쪽 줄부터) → 데이터 칸 Widgets.Board.cellOf(y), 홀수 줄(2·4번째)은 반 칸 오른쪽 */
    private final class HexBoard extends View {
        private final Path[] hex = new Path[28];
        private final RectF[] box = new RectF[28];
        private final float[] cx = new float[28], cy = new float[28];
        private float hw, hh;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG),
                bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect src = new Rect();
        private final RectF r = new RectF();
        private final Drag drag = new Drag();
        int dragSrc = -1;   // 끄는 중인 담은 챔피언 (판 위 자리는 흐리게)
        int dropCell = 0;   // 놓일 칸 (AC 테두리)
        private int touchSlot = -1;

        HexBoard(Context c) {
            super(c);
            stroke.setStyle(Paint.Style.STROKE);
            txt.setTextAlign(Paint.Align.CENTER);
            txt.setFakeBoldText(true);
        }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            if (MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED) w = Ui.dp(300);
            w = Math.min(w, Ui.dp(400)); // 넓은 패널에서 너무 커지지 않게. 좁으면 패널 폭에 맞춰 7칸이 한 줄에
            float hw = w / 7.5f, hh = hw * 1.1547f;
            setMeasuredDimension(w, (int) (hh + 3 * hh * 0.75f + Ui.dp(4)));
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            hw = w / 7.5f; hh = hw * 1.1547f;
            float gap = Ui.dp(1.2f);
            for (int y = 0; y < 28; y++) {
                int b = y / 7, col = y % 7;
                cx[y] = hw / 2 + col * hw + (b % 2) * hw / 2;
                cy[y] = Ui.dp(2) + hh / 2 + b * hh * 0.75f;
                float rw = hw / 2 - gap, rh = hh / 2 - gap;
                Path pa = new Path();
                pa.moveTo(cx[y], cy[y] - rh);
                pa.lineTo(cx[y] + rw, cy[y] - rh / 2);
                pa.lineTo(cx[y] + rw, cy[y] + rh / 2);
                pa.lineTo(cx[y], cy[y] + rh);
                pa.lineTo(cx[y] - rw, cy[y] + rh / 2);
                pa.lineTo(cx[y] - rw, cy[y] - rh / 2);
                pa.close();
                hex[y] = pa;
                box[y] = new RectF(cx[y] - rw, cy[y] - rh, cx[y] + rw, cy[y] + rh);
            }
        }

        /** 이 뷰 안 좌표 → 데이터 칸(1~28), 칸 밖이면 0 */
        int cellAt(float x, float y) {
            if (hex[0] == null) return 0;
            int best = -1;
            float bd = Float.MAX_VALUE;
            for (int i = 0; i < 28; i++) { float d = (x - cx[i]) * (x - cx[i]) + (y - cy[i]) * (y - cy[i]); if (d < bd) { bd = d; best = i; } }
            return best >= 0 && bd <= (hw * 0.58f) * (hw * 0.58f) ? Widgets.Board.cellOf(best) : 0;
        }

        int cellAtRaw(float rx, float ry) {
            if (!isShown()) return 0;
            int[] o = new int[2];
            getLocationOnScreen(o);
            return cellAt(rx - o[0], ry - o[1]);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                int cell = cellAt(e.getX(), e.getY());
                touchSlot = cell == 0 ? -1 : slotAt(cell);
                if (touchSlot < 0) return false; // 빈 칸은 그냥 지나감 (스크롤 됨)
            }
            if (touchSlot < 0) return false;
            boolean r = drag.touch(this, e, touchSlot);
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) touchSlot = -1;
            return r;
        }

        @Override protected void onDraw(Canvas c) {
            if (hex[0] == null) return;
            Data data = p.data;
            for (int y = 0; y < 28; y++) {
                int cell = Widgets.Board.cellOf(y);
                int si = slotAt(cell);
                fill.setColor(Ui.BG2);
                c.drawPath(hex[y], fill);
                boolean target = cell == dropCell && dragSrc >= 0;
                if (si < 0) {
                    stroke.setColor(target ? Ui.AC0 : Ui.LN); // 판은 강조색 설정과 상관없이 테마 기본색
                    stroke.setStrokeWidth(Ui.dp(target ? 2.4f : 1));
                    c.drawPath(hex[y], stroke);
                    continue;
                }
                Slot s = slots.get(si);
                Data.Unit du = data == null ? null : data.units.get(s.u);
                int alpha = si == dragSrc ? 90 : 255;
                bmp.setAlpha(alpha);
                Bitmap b = Icons.get('u', s.u);
                c.save();
                c.clipPath(hex[y]);
                if (b != null) {
                    src.set(0, 0, b.getWidth(), b.getHeight());
                    r.set(box[y]);
                    float d = (r.height() - r.width()) / 2;
                    r.inset(-d, 0);
                    c.drawBitmap(b, src, r, bmp);
                } else if (du != null && du.name != null) {
                    txt.setColor(Ui.TX2); txt.setTextSize(Math.min(Ui.dp(11), hw * 0.26f));
                    c.drawText(du.name.length() > 2 ? du.name.substring(0, 2) : du.name, cx[y], cy[y] + txt.getTextSize() * 0.35f, txt);
                }
                c.restore();
                // 별: 위쪽 안에 어두운 작은 띠 + 별 수만큼
                float ts = Math.min(Ui.dp(9), hw * 0.22f);
                String st = s.star >= 3 ? "★★★" : s.star == 2 ? "★★" : "★";
                txt.setTextSize(ts);
                float tw = txt.measureText(st);
                float sy = box[y].top + hh * 0.30f;
                fill.setColor((Ui.BG & 0x00FFFFFF) | 0xB0000000);
                r.set(cx[y] - tw / 2 - Ui.dp(2), sy - ts, cx[y] + tw / 2 + Ui.dp(2), sy + ts * 0.25f);
                c.drawRoundRect(r, Ui.dp(3), Ui.dp(3), fill);
                txt.setColor(du == null ? Ui.STAR : Ui.costColor(du.cost)); // 별 = 테두리(코스트) 색
                txt.setAlpha(alpha);
                c.drawText(st, cx[y], sy, txt);
                txt.setAlpha(255);
                // 아이템: 아래쪽 안에 작은 아이콘 (최대 3)
                int n = s.items.size();
                if (n > 0) {
                    float isz = Math.min(Ui.dp(14), hw * 0.28f), g = Ui.dp(1);
                    float total = n * isz + (n - 1) * g, x = cx[y] - total / 2, iy = cy[y] + hh * 0.27f - isz;
                    for (String it : s.items) {
                        r.set(x, iy, x + isz, iy + isz);
                        fill.setColor(Ui.CARD);
                        c.drawRoundRect(r, Ui.dp(2), Ui.dp(2), fill);
                        Bitmap ib = Icons.get('i', it);
                        if (ib != null) { src.set(0, 0, ib.getWidth(), ib.getHeight()); c.drawBitmap(ib, src, r, bmp); }
                        x += isz + g;
                    }
                }
                bmp.setAlpha(255);
                boolean sel = si == editIdx;
                stroke.setColor(target || sel ? Ui.AC0 : du == null ? Ui.LN : Ui.costColor(du.cost));
                stroke.setStrokeWidth(Ui.dp(target || sel ? 2.6f : 1.6f));
                c.drawPath(hex[y], stroke);
                // 해금 유닛: 초상화 왼쪽 위 자물쇠 (칸 폭의 0.36배, 가운데는 왼쪽 위에서 0.2배 안쪽 — IconRow 와 같은 비율)
                if (data != null && data.locked.contains(s.u)) {
                    float w = box[y].width();
                    Widgets.drawLock(c, box[y].left + w * 0.2f, box[y].top + w * 0.2f, w * 0.36f);
                }
            }
        }
    }

    // ---- 특성 ----

    private void drawTraits() {
        Context ctx = p.ctx;
        traitBox.removeAllViews();
        if (slots.isEmpty()) return;
        List<TraitRow> rows = traitRows();
        Widgets.Flow f = new Widgets.Flow(ctx, 5, 5);
        boolean anySpecial = false;
        for (TraitRow r : rows) {
            // 기존 특성 칩과 같은 모양: 켜진 것 = 단계 색 바탕 + 「기준 수 이름」, 아직 안 켜진 것 = 옅은 바탕 + 「지금/다음 이름」
            boolean act = on(r);
            String mark = r.special ? "*" : "";
            if (r.special) anySpecial = true;
            String s = act ? r.t.bp[r.lv - 1] + " " + r.t.name + mark + (r.next > 0 ? "  " + r.count + "/" + r.next : "")
                    : r.count + "/" + r.next + " " + r.t.name + mark;
            TextView tv = Ui.line(ctx, s, 12, act ? 0xFF15161A : Ui.TX2, act);
            tv.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), Ui.dp(4));
            tv.setBackground(Ui.round(act ? Ui.traitColor(r.t.st[r.lv - 1]) : Ui.BG2, 6));
            f.addView(tv);
        }
        traitBox.addView(f);
        TextView n = Ui.text(ctx, "같은 챔피언은 한 번만 셉니다 · 상징은 그 특성 +1" + (anySpecial ? "\n* 게임 안 조건으로 단계가 바뀔 수 있는 특성 (여기서는 챔피언 수로만 셈)" : ""), 11, Ui.TX3, false);
        n.setPadding(Ui.dp(2), Ui.dp(5), 0, 0);
        traitBox.addView(n);
    }

    // ---- 비슷한 통계 조합 ----

    private void drawSimilar() {
        Context ctx = p.ctx;
        Data data = p.data;
        simBox.removeAllViews();
        String basis = (data.multiRank() ? data.selLabel() : Data.rankName(data.rank)) + " 최근 " + data.days + "일 기준";
        LinearLayout t = Ui.title(ctx, "비슷한 통계 조합", "겹친 챔피언 수 순 · " + basis);
        t.setPadding(Ui.dp(4), Ui.dp(4), 0, Ui.dp(8));
        simBox.addView(t);
        Set<String> mine = mine();
        if (mine.isEmpty()) { simBox.addView(p.note("챔피언을 담으면 가장 많이 겹치는 통계 조합을 보여 줍니다.")); return; }
        // 증강 비교: 지금 판(겹치는 통계 조합 자료)으로 증강 2~3개 비교 (CompAugFeature)
        t.setGravity(Gravity.CENTER_VERTICAL);
        TextView augCmp = Ui.button(ctx, "증강 비교");
        augCmp.setOnClickListener(x -> p.openCompAug(null, mine));
        t.addView(augCmp, Ui.margins(Ui.lp(-2, -2), 6, 0, 4, 0));
        List<Object[]> hits = new ArrayList<>();
        for (Data.Comp c : data.comps) {
            if (c.situ && !Prefs.situ && !Prefs.pins.contains(c.id)) continue; // 조합 목록의 「상황별 조합」 설정을 따름
            int ov = 0;
            for (String u : new LinkedHashSet<>(Arrays.asList(c.units))) if (mine.contains(u)) ov++;
            if (ov > 0) hits.add(new Object[]{c, ov});
        }
        Collections.sort(hits, (a, b) -> (int) a[1] != (int) b[1] ? (int) b[1] - (int) a[1] : Float.compare(((Data.Comp) a[0]).avg, ((Data.Comp) b[0]).avg));
        if (hits.isEmpty()) { simBox.addView(p.note("담은 챔피언이 들어간 통계 조합이 없습니다.")); return; }
        for (int i = 0; i < Math.min(3, hits.size()); i++) {
            Data.Comp c = (Data.Comp) hits.get(i)[0];
            View row = p.compRow(c, null, mine, p::render); // 조합 목록 줄 그대로 (파란 테두리 = 담은 챔피언)
            row.setOnClickListener(x -> p.openComp(c.id));
            simBox.addView(row, Ui.lp(-1, -2));
        }
    }

    // ---- 챔피언 고르기 ----

    private void pool(LinearLayout lower) {
        Context ctx = p.ctx;
        Data data = p.data;
        LinearLayout c = p.card(lower, "챔피언 고르기", "누르면 판의 빈 칸에 놓임 · 같은 챔피언 여러 번 가능");
        c.addView(p.nameFilter("챔피언 이름 검색"));
        String[][] costs = Panel.costChips(data);
        // 가격 칩: 칩 모양과 고르기 목록만 다시 (예전엔 빌더 전체 — 판·특성·비슷한 조합까지). 스크롤은 예전처럼 그 자리
        c.addView(p.hscroll(p.chipRowQuick(costs, String.valueOf(poolCost), i -> poolCost = Integer.parseInt(costs[i][0]), false)), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        LinearLayout list = Ui.col(ctx);
        c.addView(list, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 0));
        List<String> us = p.unitOrder(); // 유닛 탭과 같은 순서 (코스트 → 이름), 데이터당 한 번만 정렬
        // 챔피언을 담을 때마다 초상화 94칸을 새로 만들던 것을, 이 목록 안에서는 만든 칸을 다시 쓰고 파란 테두리만 바꿈
        // 빌더 전체를 다시 그릴 때(처음 담기·판 바꾸기 등)도 같은 데이터·화면 크기·테마면 만든 칸을 그대로 씀 (예전엔 지역 변수라 94칸을 새로) (12-28 사용자)
        String cellKey = System.identityHashCode(data) + "|" + System.identityHashCode(ctx) + "|" + Ui.density + "|" + Ui.scale + "|" + Prefs.theme + "/" + Prefs.accent;
        if (!cellKey.equals(poolCellsKey)) { poolCells.clear(); poolCellsKey = cellKey; }
        Map<String, Widgets.IconRow> cells = poolCells;
        p.tierRefresh = () -> {
            list.removeAllViews();
            Set<String> mine = mine();
            int lastCost = -1, shown = 0;
            Widgets.Flow fl = null;
            for (String u : us) {
                Data.Unit du = data.units.get(u);
                if (du == null || (poolCost != 0 && du.cost != poolCost) || !p.nameMatch(du.name)) continue;
                if (du.cost != lastCost) {
                    lastCost = du.cost;
                    TextView h = Ui.line(ctx, du.cost + "코스트", 12, Ui.costColor(du.cost), true);
                    h.setPadding(0, Ui.dp(shown == 0 ? 6 : 10), 0, Ui.dp(4));
                    list.addView(h);
                    fl = new Widgets.Flow(ctx, 6, 6);
                    list.addView(fl);
                }
                Widgets.IconRow ic = cells.get(u);
                if (ic == null) {
                    ic = new Widgets.IconRow(ctx, 38, true);
                    ic.es.add(Widgets.unitEntry(data, u, null, null, mine)); // 담은 챔피언 = 파란 테두리
                    ic.setOnClickListener(x -> addUnit(u));
                    cells.put(u, ic);
                } else {
                    boolean hl = mine.contains(u);
                    if (ic.es.get(0).hl != hl) { ic.es.get(0).hl = hl; ic.invalidate(); }
                    if (ic.getParent() instanceof ViewGroup) ((ViewGroup) ic.getParent()).removeView(ic);
                }
                fl.addView(ic);
                shown++;
            }
            if (shown == 0) list.addView(p.note("조건에 맞는 챔피언이 없습니다."));
        };
    }

    /** 챔피언 고르기 칸 (유닛 → 초상 칸)과 만든 기준(데이터·화면 크기·테마) — 빌더를 다시 그려도 다시 씀 (12-28 사용자) */
    private final Map<String, Widgets.IconRow> poolCells = new HashMap<>();
    private String poolCellsKey;

    private void addUnit(String u) {
        if (slots.size() >= MAX) { p.toast("최대 " + MAX + "칸까지 담을 수 있습니다"); return; }
        Slot s = new Slot();
        s.u = u;
        slots.add(s);
        placeAll(p.data); // 자주 서는 칸 → 같은 줄 가까운 칸 → 앞줄
        if (slots.size() == 1) { saveCur(p.ctx); p.render(); } // 처음 담으면 머리의 「비우기」·판 안내가 바뀌도록 다시 그림
        else refresh(true);
    }

    // ---- 편집 (별·아이템·빼기) ----

    private void editor(LinearLayout lower) {
        Context ctx = p.ctx;
        Data data = p.data;
        Slot s = slots.get(editIdx);
        LinearLayout c = p.card(lower, p.unitName(s.u) + " 편집", "아이템 " + MAX_ITEMS + "개까지 · 상징은 그 특성 +1");
        editInner = Ui.col(ctx);
        c.addView(editInner);
        LinearLayout bt = Ui.row(ctx);
        bt.setGravity(Gravity.CENTER_VERTICAL);
        TextView rm = Ui.button(ctx, "빼기");
        rm.setTextColor(Ui.BAD);
        rm.setOnClickListener(x -> removeSlot(editIdx)); // 되돌리기 글자 단추가 뜸
        bt.addView(rm);
        bt.addView(new View(ctx), Ui.lpw(0, 1, 1));
        TextView ok = Ui.primary(ctx, "완료");
        ok.setOnClickListener(x -> { editIdx = -1; Prefs.tierQuery = ""; p.render(); });
        bt.addView(ok);
        c.addView(bt, Ui.margins(Ui.lp(-1, -2), 0, 10, 0, 0));

        // 아이템 고르기: 완성·상징·찬란·유물·서포트 (재료·소모품 제외), 아이템 탭과 같은 검색칸·종류 칩
        LinearLayout ic = p.card(lower, "아이템 고르기", "누르면 달림");
        ic.addView(p.nameFilter("아이템 이름 검색"));
        String[][] cats = {{"all", "전체"}, {"craft", "완성"}, {"emblem", "상징"}, {"radiant", "찬란"}, {"artifact", "유물"}, {"support", "서포트"}};
        ic.addView(p.hscroll(p.chipRowQuick(cats, itemCat, i -> itemCat = cats[i][0], false)), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        LinearLayout list = Ui.col(ctx);
        ic.addView(list, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 0));
        Map<String, List<String>> byCat = new LinkedHashMap<>();
        for (String[] k : cats) if (!"all".equals(k[0])) byCat.put(k[0], new ArrayList<>());
        for (Data.ItemTier t : data.itemTiers) {
            List<String> l = byCat.get(t.cat);
            if (l != null && data.items.containsKey(t.item) && !l.contains(t.item)) l.add(t.item);
        }
        for (List<String> l : byCat.values()) Collections.sort(l, (x, y) -> p.itemName(x).compareTo(p.itemName(y)));
        // 아이템을 달 때마다 아이콘 칸을 전부 새로 만들던 것을, 만든 칸을 다시 쓰고 파란 테두리만 바꿈
        Map<String, Widgets.IconRow> cells = new HashMap<>();
        p.tierRefresh = () -> {
            list.removeAllViews();
            if (editIdx < 0 || editIdx >= slots.size()) return;
            Set<String> have = new HashSet<>(slots.get(editIdx).items);
            int shown = 0;
            for (String[] k : cats) {
                List<String> l = byCat.get(k[0]);
                if (l == null || (!"all".equals(itemCat) && !itemCat.equals(k[0]))) continue;
                Widgets.Flow fl = null;
                for (String it : l) {
                    if (!p.nameMatch(p.itemName(it))) continue;
                    if (fl == null) {
                        TextView h = Ui.line(ctx, k[1], 12, Ui.TX2, true);
                        h.setPadding(0, Ui.dp(shown == 0 ? 6 : 10), 0, Ui.dp(4));
                        list.addView(h);
                        fl = new Widgets.Flow(ctx, 6, 6);
                        list.addView(fl);
                    }
                    Widgets.IconRow r = cells.get(it);
                    boolean hl = have.contains(it); // 이 챔피언이 든 아이템 = 파란 테두리
                    if (r == null) {
                        r = new Widgets.IconRow(ctx, 34, true);
                        Widgets.IconRow.E e = Widgets.itemEntry(data, it, null);
                        e.hl = hl;
                        r.es.add(e);
                        r.setOnClickListener(x -> addItem(it));
                        cells.put(it, r);
                    } else {
                        if (r.es.get(0).hl != hl) { r.es.get(0).hl = hl; r.invalidate(); }
                        if (r.getParent() instanceof ViewGroup) ((ViewGroup) r.getParent()).removeView(r);
                    }
                    fl.addView(r);
                    shown++;
                }
            }
            if (shown == 0) list.addView(p.note("조건에 맞는 아이템이 없습니다."));
        };
    }

    private void drawEditor() {
        Context ctx = p.ctx;
        Slot s = slots.get(editIdx);
        editInner.removeAllViews();
        LinearLayout sr = Ui.row(ctx);
        sr.setGravity(Gravity.CENTER_VERTICAL);
        sr.addView(Ui.line(ctx, "별", 12, Ui.TX2, true), Ui.margins(Ui.lp(-2, -2), 2, 0, 10, 0));
        for (int k = 1; k <= 3; k++) {
            final int star = k;
            TextView c = Ui.chip(ctx, k + "성", s.star == k);
            c.setOnClickListener(x -> { s.star = star; refresh(true); });
            sr.addView(c, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        editInner.addView(sr);
        LinearLayout ir = Ui.row(ctx);
        ir.setGravity(Gravity.TOP);
        ir.addView(Ui.line(ctx, "아이템", 12, Ui.TX2, true), Ui.margins(Ui.lp(-2, -2), 2, 6, 10, 0));
        if (s.items.isEmpty()) {
            TextView n = p.note("아래에서 아이템을 누르면 달립니다.");
            n.setPadding(0, Ui.dp(6), 0, 0);
            ir.addView(n, Ui.lpw(0, -2, 1));
        } else {
            // 단 아이템: 증강 칩과 같은 모양 (아이콘 + 이름), 누르면 뺌
            Widgets.Flow f = new Widgets.Flow(ctx, 6, 6);
            for (int k = 0; k < s.items.size(); k++) {
                final int idx = k;
                String it = s.items.get(k);
                LinearLayout chip = Ui.row(ctx);
                chip.setBackground(Ui.round(Ui.BG2, 8));
                chip.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(9), Ui.dp(4));
                Widgets.IconRow ic = new Widgets.IconRow(ctx, 22, false);
                ic.es.add(Widgets.itemEntry(p.data, it, null));
                chip.addView(ic);
                chip.addView(Ui.line(ctx, " " + p.itemName(it) + "  ✕", 12.5f, Ui.TX, false));
                chip.setOnClickListener(x -> { s.items.remove(idx); refresh(true); });
                f.addView(chip);
            }
            ir.addView(f, Ui.margins(Ui.lpw(0, -2, 1), 0, 2, 0, 0));
        }
        editInner.addView(ir, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
    }

    private void addItem(String it) {
        if (editIdx < 0 || editIdx >= slots.size()) return;
        Slot s = slots.get(editIdx);
        if (s.items.size() >= MAX_ITEMS) { p.toast("아이템은 " + MAX_ITEMS + "개까지 달 수 있습니다. 단 아이템을 눌러 빼세요"); return; }
        String t = embTrait.get(it);
        if (t != null && s.items.contains(it)) { p.toast("같은 상징은 한 챔피언에 하나만 달 수 있습니다"); return; } // 게임 규칙 (12-23 사용자)
        Data.Unit du = p.data.units.get(s.u);
        if (t != null && du != null && Arrays.asList(du.traits).contains(t)) p.toast("이미 가진 특성이라 +1 되지 않습니다");
        s.items.add(it);
        refresh(true);
    }

    // ---- 저장 · 불러오기 · 비우기 판 (랭크 고르기 판과 같은 모양) ----

    private View boxView() {
        Context ctx = p.ctx;
        LinearLayout b = Ui.col(ctx);
        b.setBackground(Ui.roundStroke(Ui.POP, Ui.LN, 10));
        b.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(8), Ui.dp(6));
        if ("clear".equals(box)) {
            b.addView(Ui.line(ctx, "담은 챔피언 " + slots.size() + "명을 모두 뺄까요?", 12.5f, Ui.TX, true), Ui.margins(Ui.lp(-2, -2), 2, 2, 0, 0));
            LinearLayout bt = buttons("비우기", true, () -> { slots.clear(); undoSlot = null; editIdx = -1; curName = ""; box = null; scrollY = 0; saveCur(ctx); p.render(); });
            b.addView(bt);
        } else if ("save".equals(box)) {
            TextView hd = Ui.line(ctx, "이름을 붙여 저장 · 같은 이름이면 덮어씀", 11.5f, Ui.TX2, true);
            hd.setPadding(Ui.dp(2), 0, 0, Ui.dp(6));
            b.addView(hd);
            if (slots.isEmpty()) {
                b.addView(p.note("먼저 챔피언을 담으세요."));
                b.addView(buttons(null, false, null));
                return b;
            }
            LinearLayout sb = Ui.row(ctx);
            sb.setBackground(Ui.round(Ui.BG2, 10));
            sb.setPadding(Ui.dp(10), Ui.dp(2), Ui.dp(4), Ui.dp(2));
            EditText et = new EditText(ctx);
            et.setSingleLine(true);
            et.setBackground(null);
            et.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
            et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f * Ui.scale);
            et.setTextColor(Ui.TX);
            et.setHintTextColor(Ui.TX3);
            et.setHint("저장할 이름");
            et.setText(curName.isEmpty() ? defaultName(ctx) : curName);
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            et.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
            et.setOnTouchListener((x, e) -> { if (e.getActionMasked() == MotionEvent.ACTION_UP) p.startTyping(et); return false; });
            et.setOnEditorActionListener((x, a, e) -> {
                if (a == EditorInfo.IME_ACTION_DONE || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER && e.getAction() == KeyEvent.ACTION_DOWN)) { doSave(et.getText().toString()); return true; }
                return false;
            });
            sb.addView(et, Ui.lpw(0, -2, 1));
            TextView clr = Ui.line(ctx, "지우기", 12, Ui.TX2, false);
            clr.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(8), Ui.dp(6));
            clr.setOnClickListener(x -> et.setText(""));
            sb.addView(clr);
            b.addView(sb);
            b.addView(buttons("저장", false, () -> doSave(et.getText().toString())));
        } else {
            List<JSONObject> ss = saves(ctx);
            TextView hd = Ui.line(ctx, ss.isEmpty() ? "저장한 빌드가 없습니다" : "저장한 빌드 " + ss.size() + "개 · 누르면 불러옴 (지금 담은 것은 바뀜)", 11.5f, Ui.TX2, true);
            hd.setPadding(Ui.dp(2), 0, 0, Ui.dp(4));
            b.addView(hd);
            SimpleDateFormat df = new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT);
            for (JSONObject o : ss) {
                String name = o.optString("name");
                List<Slot> sl = fromJson(o.optJSONArray("slots"));
                LinearLayout r = Ui.row(ctx);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(4), Ui.dp(5));
                r.setBackground(Ui.round(Ui.BG2, 8));
                if (name.equals(confirmDel)) {
                    // 지우기 확인
                    r.addView(Ui.line(ctx, "「" + name + "」 저장을 지울까요?", 12.5f, Ui.TX, true), Ui.lpw(0, -2, 1));
                    TextView no = Ui.button(ctx, "취소");
                    no.setOnClickListener(x -> { confirmDel = null; p.render(); });
                    r.addView(no, Ui.margins(Ui.lp(-2, -2), 6, 0, 6, 0));
                    TextView yes = Ui.button(ctx, "지우기");
                    yes.setTextColor(Ui.BAD);
                    yes.setOnClickListener(x -> { deleteSave(ctx, name); confirmDel = null; p.toast("지웠습니다"); p.render(); });
                    r.addView(yes);
                } else {
                    LinearLayout mc = Ui.col(ctx);
                    LinearLayout nr = Ui.row(ctx);
                    nr.addView(Ui.line(ctx, name, 13, Ui.TX, true), Ui.lpw(0, -2, 1));
                    nr.addView(Ui.line(ctx, "  " + sl.size() + "명 · " + df.format(new Date(o.optLong("t"))), 10.5f, Ui.TX3, false));
                    mc.addView(nr);
                    Widgets.IconRow ur = new Widgets.IconRow(ctx, 24, false);
                    ur.oneLine = true;
                    for (Slot x : sl) { Widgets.IconRow.E e = Widgets.unitEntry(p.data, x.u, null, null, null); e.stars = x.star; ur.es.add(e); }
                    mc.addView(ur, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
                    r.addView(mc, Ui.lpw(0, -2, 1));
                    TextView del = Ui.line(ctx, "지우기", 12, Ui.TX2, false);
                    del.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(6), Ui.dp(8));
                    del.setOnClickListener(x -> { confirmDel = name; p.render(); });
                    r.addView(del);
                    r.setOnClickListener(x -> loadSave(ctx, name, sl));
                }
                b.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 5));
            }
            b.addView(buttons(null, false, null));
        }
        return b;
    }

    /** 판 아래 단추 줄: 오른쪽에 [취소] [동작]. 동작이 없으면 [닫기]만 */
    private LinearLayout buttons(String act, boolean danger, Runnable r) {
        Context ctx = p.ctx;
        LinearLayout bt = Ui.row(ctx);
        bt.setGravity(Gravity.CENTER_VERTICAL);
        bt.setPadding(0, Ui.dp(6), 0, 0);
        bt.addView(new View(ctx), Ui.lpw(0, 1, 1));
        TextView cancel = Ui.button(ctx, act == null ? "닫기" : "취소");
        cancel.setOnClickListener(x -> { box = null; confirmDel = null; p.render(); });
        bt.addView(cancel, Ui.margins(Ui.lp(-2, -2), 0, 0, act == null ? 0 : 6, 0));
        if (act != null) {
            TextView ok = danger ? Ui.button(ctx, act) : Ui.primary(ctx, act);
            if (danger) ok.setTextColor(Ui.BAD);
            ok.setOnClickListener(x -> r.run());
            bt.addView(ok);
        }
        return bt;
    }

    private void doSave(String raw) {
        String name = raw.trim();
        if (name.isEmpty()) { p.toast("이름을 넣으세요"); return; }
        if (slots.isEmpty()) { p.toast("먼저 챔피언을 담으세요"); return; }
        boolean over = putSave(p.ctx, name);
        curName = name;
        box = null;
        saveCur(p.ctx);
        p.toast((over ? "덮어썼습니다: " : "저장했습니다: ") + name);
        p.render();
    }

    private void loadSave(Context ctx, String name, List<Slot> sl) {
        int dropped = 0;
        slots.clear();
        undoSlot = null;
        for (Slot s : sl) {
            if (!p.data.units.containsKey(s.u)) { dropped++; continue; } // 시즌이 바뀌어 없는 챔피언
            s.items.retainAll(p.data.items.keySet());
            if (slots.size() < MAX) slots.add(s);
        }
        placeAll(p.data); // 옛 저장(칸 없음)은 빈 칸에 자동 배치
        curName = name;
        box = null;
        editIdx = -1;
        scrollY = 0;
        saveCur(ctx);
        p.toast(dropped > 0 ? "불러왔습니다 (이번 데이터에 없는 챔피언 " + dropped + "명은 뺌)" : "불러왔습니다: " + name);
        p.render();
    }

    private String defaultName(Context ctx) {
        Set<String> names = new HashSet<>();
        for (JSONObject o : saves(ctx)) names.add(o.optString("name"));
        int n = names.size() + 1;
        while (names.contains("빌드 " + n)) n++;
        return "빌드 " + n;
    }

    // ================= 조합 상세 → 빌더 =================

    /** 조합의 최종 덱을 빌더에 담음: 3성 목표 유닛은 3성, 나머지는 2성. 아이템은 상세 화면 덱 줄에 보이는 것(가장 많이 쓴 조합)과 같게 */
    static void importComp(Context c, Data d, Data.Comp comp) {
        load(c);
        slots.clear();
        undoSlot = null;
        Set<String> stars = new HashSet<>(Arrays.asList(comp.stars));
        for (String u : comp.units) {
            if (slots.size() >= MAX) break;
            Slot s = new Slot();
            s.u = u;
            s.star = stars.contains(u) ? 3 : 2;
            String[] its = Widgets.compItems(comp, u); // 덱 줄(Widgets.unitEntry)과 같은 아이템
            if (its != null) for (String it : its) if (s.items.size() < MAX_ITEMS) s.items.add(it);
            slots.add(s);
        }
        // 배치: 조합 상세 배치판(Widgets.Board)과 같은 방식 — 덱 순서대로, 유닛마다 선호 칸(pos) 중 비어 있는 첫 칸
        Set<Integer> taken = new HashSet<>();
        for (Slot s : slots) {
            int[] cells = comp.pos == null ? null : comp.pos.get(s.u);
            if (cells == null) continue;
            for (int cl : cells) if (cl >= 1 && cl <= 28 && taken.add(cl)) { s.cell = cl; break; }
        }
        placeAll(d); // 이 조합 배치에 자리가 없거나 다 찬 챔피언은 자동 배치 규칙으로
        curName = comp.name;
        editIdx = -1; box = null; confirmDel = null; scrollY = 0;
        saveCur(c);
        Prefs.mode = ID;
        Prefs.screen = "list";
        Prefs.tierQuery = "";
    }

    // ================= 저장소 (SharedPreferences "fw_builder") =================
    // cur = 지금 담은 칸 [{u, s(별), i[아이템], c(판 칸 1~28)}], curName, saves = [{name, t(저장 시각), slots}] (최근 것이 앞)

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences(SP, Context.MODE_PRIVATE); }

    private static JSONArray toJson(List<Slot> ss) {
        JSONArray a = new JSONArray();
        for (Slot s : ss) {
            JSONObject o = new JSONObject();
            try { o.put("u", s.u); o.put("s", s.star); o.put("i", new JSONArray(s.items)); if (s.cell > 0) o.put("c", s.cell); } catch (Exception ignored) {}
            a.put(o);
        }
        return a;
    }

    /** 옛 저장("c" 없음)은 칸 0 으로 읽고, 칸 번호가 틀리거나 겹치면 뒤의 것도 0 — 화면에 열 때 placeAll 이 빈 칸에 놓음 */
    private static List<Slot> fromJson(JSONArray a) {
        List<Slot> r = new ArrayList<>();
        Set<Integer> taken = new HashSet<>();
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || o.optString("u").isEmpty()) continue;
            Slot s = new Slot();
            s.u = o.optString("u");
            s.star = Math.max(1, Math.min(3, o.optInt("s", 1)));
            int c = o.optInt("c", 0);
            s.cell = c >= 1 && c <= 28 && taken.add(c) ? c : 0;
            JSONArray it = o.optJSONArray("i");
            for (int k = 0; it != null && k < it.length() && s.items.size() < MAX_ITEMS; k++) s.items.add(it.optString(k));
            r.add(s);
        }
        return r;
    }

    private static void load(Context c) {
        if (loaded) return;
        loaded = true;
        SharedPreferences s = sp(c);
        try { slots.clear(); slots.addAll(fromJson(new JSONArray(s.getString("cur", "[]")))); } catch (Exception ignored) {}
        while (slots.size() > MAX) slots.remove(slots.size() - 1);
        curName = s.getString("curName", "");
    }

    private static void saveCur(Context c) {
        sp(c).edit().putString("cur", toJson(slots).toString()).putString("curName", curName).apply();
    }

    private static List<JSONObject> saves(Context c) {
        List<JSONObject> r = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp(c).getString("saves", "[]"));
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i); if (o != null) r.add(o); }
        } catch (Exception ignored) {}
        return r;
    }

    private static void writeSaves(Context c, List<JSONObject> l) {
        JSONArray a = new JSONArray();
        for (JSONObject o : l) a.put(o);
        sp(c).edit().putString("saves", a.toString()).apply();
    }

    /** 이름으로 저장 (같은 이름은 덮어쓰고 맨 앞으로). 덮어썼으면 true */
    private static boolean putSave(Context c, String name) {
        List<JSONObject> l = saves(c);
        boolean over = false;
        for (int i = l.size() - 1; i >= 0; i--) if (name.equals(l.get(i).optString("name"))) { l.remove(i); over = true; }
        JSONObject o = new JSONObject();
        try { o.put("name", name); o.put("t", System.currentTimeMillis()); o.put("slots", toJson(slots)); } catch (Exception ignored) {}
        l.add(0, o);
        writeSaves(c, l);
        return over;
    }

    private static void deleteSave(Context c, String name) {
        List<JSONObject> l = saves(c);
        for (int i = l.size() - 1; i >= 0; i--) if (name.equals(l.get(i).optString("name"))) l.remove(i);
        writeSaves(c, l);
    }
}
