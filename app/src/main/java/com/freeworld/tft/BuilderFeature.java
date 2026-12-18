package com.freeworld.tft;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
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
 * 「빌더」 탭: 챔피언을 담고 별·아이템을 달면 특성 단계를 계산하고, 담은 챔피언과 가장 많이 겹치는 통계 조합을 보여 줍니다 (배치판 없음).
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

    static final class Slot { String u; int star = 1; final List<String> items = new ArrayList<>(); }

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

    private final Panel p;
    private ScrollView sv;
    private LinearLayout slotBox, traitBox, simBox, editInner;
    private TextView countLine;

    BuilderFeature(Panel p) { this.p = p; }

    // ================= 상징 아이템 → 특성 =================

    private static Data embFor;
    private static final Map<String, String> embTrait = new HashMap<>();
    private static final Map<String, Integer> poolTraitN = new HashMap<>(); // 특성별 챔피언 수 (특수 특성 알아보기용)

    /**
     * 상징 아이템이 주는 특성. 1) 데이터의 조합별 상징 통계(아이템, 특성) 짝을 씀 — 특성 이름이 챔피언 쪽과 대소문자만 다르면
     *  (예: 비치 팝 DA_Oceansong19 ↔ 챔피언 DA_OceanSong19) 챔피언 쪽 이름으로 맞춤. 서로 다른 특성으로 나오면 버림.
     * 2) 짝이 없는 상징은 아이템 이름이 정확히 「특성 이름 + " 상징"」이고 그런 특성이 하나뿐일 때만.
     */
    private static void buildEmblems(Data d) {
        if (embFor == d) return;
        embFor = d;
        embTrait.clear();
        poolTraitN.clear();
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
    private static boolean on(TraitRow r) { return r.lv >= 1 && r.t.st.length >= r.lv && r.t.bp[r.lv - 1] > 1; }

    // ================= 화면 =================

    void renderList(LinearLayout v) {
        Context ctx = p.ctx;
        Data data = p.data;
        load(ctx);
        buildEmblems(data);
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
        TextView sb = "save".equals(box) ? Ui.primary(ctx, "저장 ▴") : Ui.button(ctx, "저장");
        sb.setOnClickListener(x -> openBox("save"));
        head.addView(sb, Ui.margins(Ui.lp(-2, -2), 4, 0, 6, 0));
        TextView lb = "load".equals(box) ? Ui.primary(ctx, "불러오기 ▴") : Ui.button(ctx, "불러오기 ▾");
        lb.setOnClickListener(x -> openBox("load"));
        head.addView(lb);
        v.addView(head);

        slotBox = Ui.col(ctx);
        traitBox = Ui.col(ctx);
        simBox = Ui.col(ctx);
        LinearLayout body = Ui.col(ctx);
        body.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        // 보통 화면: 담은 칸·특성은 위에 고정, 아래만 스크롤. 낮은 화면: 모두 스크롤
        LinearLayout fixedTop = shortH ? body : v;
        int side = shortH ? 2 : 10;
        fixedTop.addView(slotBox, Ui.margins(Ui.lp(-1, -2), side, 0, side, 4));
        fixedTop.addView(traitBox, Ui.margins(Ui.lp(-1, -2), side, 0, side, 6));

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
        if (jumpLower) { jumpLower = false; s.post(() -> { scrollY = shortH ? lower.getTop() : 0; s.scrollTo(0, scrollY); }); }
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
        drawSlots();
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

    // ---- 담은 칸 ----

    private void drawSlots() {
        Context ctx = p.ctx;
        slotBox.removeAllViews();
        if (slots.isEmpty()) {
            slotBox.addView(p.note("아래 목록에서 챔피언을 누르면 여기에 담깁니다 (최대 " + MAX + "칸). 담은 챔피언을 누르면 별·아이템을 고르거나 뺄 수 있습니다."));
            return;
        }
        // 같은 너비 칸 격자 (콜라보 챔피언 고르기 판과 같은 모양)
        int cols = Math.max(5, Math.min(MAX, (p.widthDp - 20) / 58));
        LinearLayout rowL = null;
        for (int i = 0; i < slots.size(); i++) {
            if (i % cols == 0) { rowL = Ui.row(ctx); rowL.setGravity(Gravity.TOP); slotBox.addView(rowL, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 4)); }
            rowL.addView(slotCell(i), Ui.margins(Ui.lpw(0, -2, 1), 2, 0, 2, 0));
        }
        if (rowL != null) for (int k = slots.size() % cols; k > 0 && k < cols; k++) rowL.addView(new View(ctx), Ui.margins(Ui.lpw(0, 1, 1), 2, 0, 2, 0));
    }

    private View slotCell(int i) {
        Context ctx = p.ctx;
        Slot s = slots.get(i);
        boolean on = i == editIdx;
        LinearLayout cell = Ui.col(ctx);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(0, Ui.dp(5), 0, Ui.dp(4));
        if (on) cell.setBackground(Ui.round(Ui.AC_SOFT, 9));
        Widgets.IconRow ic = new Widgets.IconRow(ctx, 38, true);
        Widgets.IconRow.E e = Widgets.unitEntry(p.data, s.u, null, null, null);
        e.stars = s.star;
        e.hl = on;
        if (!s.items.isEmpty()) {
            e.items = new Bitmap[s.items.size()];
            for (int k = 0; k < e.items.length; k++) e.items[k] = Icons.get('i', s.items.get(k));
        }
        for (String it : s.items) { String t = embTrait.get(it); if (t != null) { e.badge = Icons.get('t', t); break; } } // 상징 표시 (사용자 지정 화면과 같은 작은 원)
        ic.es.add(e);
        cell.addView(ic);
        cell.setOnClickListener(x -> {
            editIdx = on ? -1 : i;
            box = null;
            Prefs.tierQuery = "";
            jumpLower = true;
            p.render();
        });
        return cell;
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
        LinearLayout c = p.card(lower, "챔피언 고르기", "누르면 담김 · 같은 챔피언 여러 번 가능");
        c.addView(p.nameFilter("챔피언 이름 검색"));
        String[][] costs = {{"0", "전체"}, {"1", "1코"}, {"2", "2코"}, {"3", "3코"}, {"4", "4코"}, {"5", "5코"}};
        c.addView(p.hscroll(p.chipRow(costs, String.valueOf(poolCost), i -> poolCost = Integer.parseInt(costs[i][0]))), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        LinearLayout list = Ui.col(ctx);
        c.addView(list, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 0));
        List<String> us = new ArrayList<>(data.unitInfo.keySet());
        Collections.sort(us, (x, y) -> {
            Data.Unit ux = data.units.get(x), uy = data.units.get(y);
            int cx = ux == null ? 0 : ux.cost, cy = uy == null ? 0 : uy.cost;
            return cx != cy ? cx - cy : p.unitName(x).compareTo(p.unitName(y));
        });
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
                Widgets.IconRow ic = new Widgets.IconRow(ctx, 38, true);
                ic.es.add(Widgets.unitEntry(data, u, null, null, mine)); // 담은 챔피언 = 파란 테두리
                ic.setOnClickListener(x -> addUnit(u));
                fl.addView(ic);
                shown++;
            }
            if (shown == 0) list.addView(p.note("조건에 맞는 챔피언이 없습니다."));
        };
    }

    private void addUnit(String u) {
        if (slots.size() >= MAX) { p.toast("최대 " + MAX + "칸까지 담을 수 있습니다"); return; }
        Slot s = new Slot();
        s.u = u;
        slots.add(s);
        refresh(true);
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
        rm.setOnClickListener(x -> { slots.remove((int) editIdx); editIdx = -1; Prefs.tierQuery = ""; saveCur(ctx); p.render(); });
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
        ic.addView(p.hscroll(p.chipRow(cats, itemCat, i -> itemCat = cats[i][0])), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        LinearLayout list = Ui.col(ctx);
        ic.addView(list, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 0));
        Map<String, List<String>> byCat = new LinkedHashMap<>();
        for (String[] k : cats) if (!"all".equals(k[0])) byCat.put(k[0], new ArrayList<>());
        for (Data.ItemTier t : data.itemTiers) {
            List<String> l = byCat.get(t.cat);
            if (l != null && data.items.containsKey(t.item) && !l.contains(t.item)) l.add(t.item);
        }
        for (List<String> l : byCat.values()) Collections.sort(l, (x, y) -> p.itemName(x).compareTo(p.itemName(y)));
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
                    Widgets.IconRow r = new Widgets.IconRow(ctx, 34, true);
                    Widgets.IconRow.E e = Widgets.itemEntry(data, it, null);
                    e.hl = have.contains(it); // 이 챔피언이 든 아이템 = 파란 테두리
                    r.es.add(e);
                    r.setOnClickListener(x -> addItem(it));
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
            LinearLayout bt = buttons("비우기", true, () -> { slots.clear(); editIdx = -1; curName = ""; box = null; scrollY = 0; saveCur(ctx); p.render(); });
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
        for (Slot s : sl) {
            if (!p.data.units.containsKey(s.u)) { dropped++; continue; } // 시즌이 바뀌어 없는 챔피언
            s.items.retainAll(p.data.items.keySet());
            if (slots.size() < MAX) slots.add(s);
        }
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
        Set<String> stars = new HashSet<>(Arrays.asList(comp.stars));
        for (String u : comp.units) {
            if (slots.size() >= MAX) break;
            Slot s = new Slot();
            s.u = u;
            s.star = stars.contains(u) ? 3 : 2;
            Data.Build[] bs = comp.builds.get(u);
            if (bs != null && bs.length > 0 && bs[0].n >= comp.bn * 0.03f && bs[0].items.length >= 2) // Widgets.unitEntry 와 같은 기준
                for (String it : bs[0].items) if (s.items.size() < MAX_ITEMS) s.items.add(it);
            slots.add(s);
        }
        curName = comp.name;
        editIdx = -1; box = null; confirmDel = null; scrollY = 0;
        saveCur(c);
        Prefs.mode = ID;
        Prefs.screen = "list";
        Prefs.tierQuery = "";
    }

    // ================= 저장소 (SharedPreferences "fw_builder") =================
    // cur = 지금 담은 칸 [{u, s(별), i[아이템]}], curName, saves = [{name, t(저장 시각), slots}] (최근 것이 앞)

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences(SP, Context.MODE_PRIVATE); }

    private static JSONArray toJson(List<Slot> ss) {
        JSONArray a = new JSONArray();
        for (Slot s : ss) {
            JSONObject o = new JSONObject();
            try { o.put("u", s.u); o.put("s", s.star); o.put("i", new JSONArray(s.items)); } catch (Exception ignored) {}
            a.put(o);
        }
        return a;
    }

    private static List<Slot> fromJson(JSONArray a) {
        List<Slot> r = new ArrayList<>();
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || o.optString("u").isEmpty()) continue;
            Slot s = new Slot();
            s.u = o.optString("u");
            s.star = Math.max(1, Math.min(3, o.optInt("s", 1)));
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
