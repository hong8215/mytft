package com.freeworld.tft;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 빌더 → 「스미치」: 스미치 해금 도우미 (lolchess.gg /set19/smeech-unlock 과 같은 계산, 계산은 SmeechSolver).
 * 스미치 해금 조건 = 9레벨에서 고유 특성이 아닌 특성 9개 이상 활성화.
 *  - 위(고정): 목표 카드(스미치 초상 + 진행 막대 n/9) · 내 배치 9칸(누르면 빼기, K/DA 별 고르기) · 특성 칩
 *  - 아래(스크롤): 챔피언 고르기(코스트 칩 + 검색, 해금 유닛 자물쇠) → 보유 상징(+/−) → 추천 조건 토글 → 추천 조합 12개
 * 모양은 빌더와 같은 도우미: card·chip·IconRow(unitEntry, 별, 상징 배지)·특성 칩(Ui.traitColor)·nameFilter.
 * 상태는 앱이 켜져 있는 동안만 (static) 남음.
 */
final class SmeechFeature {
    static final String ID = "smeech"; // Prefs.screen 값

    private final Panel p;
    private static final Handler main = new Handler(Looper.getMainLooper());

    // ---- 고른 것 ----
    private static final List<String> board = new ArrayList<>();          // 내 배치 (같은 챔피언 없음)
    private static final Map<String, Integer> stars = new HashMap<>();   // K/DA 챔피언 별 (기본 2)
    private static final Map<String, Integer> emb = new LinkedHashMap<>(); // 특성 → 보유 상징 수
    private static boolean collab, incLocked, c4 = true, c5 = true, c7, embOpen;
    private static int poolCost = 0, scrollY = 0;

    // ---- 계산 결과 (조건 글자 → 결과) ----
    private static String resKey, runKey;
    private static List<SmeechSolver.Result> res;
    private static List<String> resRemoved; // 교체 추천: 결과마다 뺀 챔피언 (없으면 null)
    private static boolean resCut;
    private static int seq;

    // ---- 이번 데이터에서 만든 규칙 (데이터가 바뀌면 다시) ----
    private static Data modelFor;
    private static final List<SmeechSolver.Rule> rules = new ArrayList<>();
    private static final Map<String, Integer> ruleIdx = new HashMap<>();
    private static final Map<String, Integer> unlockLv = new HashMap<>();  // 해금 유닛 → 요구 레벨 (없으면 0)
    private static final Map<String, String> embItem = new LinkedHashMap<>(); // 특성 → 상징 아이템 (이름순)
    private static final List<String> catalog = new ArrayList<>();       // 고를 수 있는 챔피언 (코스트·이름순)
    private static String smeechApi;

    private LinearLayout goalBox, boardBox, traitBox, embBox, recBox;
    private static boolean collabOpen;   // 콜라보 챔피언 고르기 판을 펼쳤는지
    private static String collabApi;     // 콜라보 특성 키 (없으면 null)
    private static final List<String> collabPool = new ArrayList<>(); // 콜라보가 될 수 있는 챔피언 (코스트 순)
    private ScrollView sv;

    SmeechFeature(Panel p) { this.p = p; }

    static boolean available(Data d) { return d != null && smeech(d) != null; }

    private static String smeech(Data d) {
        for (String u : d.unitInfo.keySet()) if (u.contains("Smeech") && d.units.containsKey(u)) return u;
        return null;
    }

    // ================= 규칙 만들기 =================

    /**
     * 특성 규칙: 챔피언이 가진 특성 중 고유 특성(단계가 하나이고 기준 1명)을 뺀 것, 첫 단계 기준 수 이상이면 활성.
     * K/DA 는 별 레벨 합, 콜라보는 토글. 해금 레벨은 보상표 해금 조건 글의 「요구 사항: N레벨」.
     */
    private static void build(Data d) {
        if (modelFor == d) return;
        modelFor = d;
        rules.clear(); ruleIdx.clear(); unlockLv.clear(); embItem.clear(); catalog.clear();
        smeechApi = smeech(d);
        Set<String> used = new LinkedHashSet<>();
        for (String u : d.unitInfo.keySet()) {
            Data.Unit du = d.units.get(u);
            if (du == null) continue;
            catalog.add(u);
            used.addAll(Arrays.asList(du.traits));
        }
        List<String> ts = new ArrayList<>(used);
        Collections.sort(ts);
        for (String t : ts) {
            Data.Trait dt = d.traits.get(t);
            if (dt == null || dt.bp.length == 0 || dt.bp[0] <= 0) continue;
            if (unique(dt)) continue;
            SmeechSolver.Rule r = new SmeechSolver.Rule();
            r.api = t; r.min = dt.bp[0]; r.kda = t.contains("KDA"); r.collab = t.contains("Collab");
            ruleIdx.put(t, rules.size());
            rules.add(r);
        }
        // 콜라보: 판마다 정해지는 챔피언 묶음. 고른 챔피언(Prefs.collabPick, 콜라보 탭과 같이 씀)에 이 특성을 붙여 셈
        collabApi = null; collabPool.clear();
        for (String t : d.traits.keySet()) if (t.contains("Collab")) collabApi = t;
        if (collabApi != null && !ruleIdx.containsKey(collabApi)) {
            Data.Trait dt = d.traits.get(collabApi);
            if (dt.bp.length > 0 && dt.bp[0] > 0 && !unique(dt)) {
                SmeechSolver.Rule r = new SmeechSolver.Rule();
                r.api = collabApi; r.min = dt.bp[0]; r.collab = true;
                ruleIdx.put(collabApi, rules.size());
                rules.add(r);
            }
        }
        Set<String> cp = new LinkedHashSet<>();
        for (Data.Collab c : d.collabs) for (String u : c.units) if (d.units.containsKey(u)) cp.add(u);
        collabPool.addAll(cp);
        Collections.sort(collabPool, (x, y) -> { Data.Unit ux = d.units.get(x), uy = d.units.get(y); return ux.cost != uy.cost ? ux.cost - uy.cost : ux.name.compareTo(uy.name); });
        Pattern lv = Pattern.compile("요구 사항:\\s*(\\d+)\\s*레벨");
        JSONArray pg = d.rewardPages;
        for (int i = 0; pg != null && i < pg.length(); i++) {
            JSONArray ul = pg.optJSONObject(i).optJSONArray("unlock");
            for (int j = 0; ul != null && j < ul.length(); j++) {
                JSONObject o = ul.optJSONObject(j);
                if (o == null || o.optString("u").isEmpty()) continue;
                Matcher m = lv.matcher(o.optString("d"));
                unlockLv.put(o.optString("u"), m.find() ? Integer.parseInt(m.group(1)) : 0);
            }
        }
        List<Data.Item> es = DeckFinderFeature.emblems(d);
        for (Data.Item it : es) {
            String t = BuilderFeature.emblemTrait(d, it.api);
            if (t != null && ruleIdx.containsKey(t) && !embItem.containsKey(t)) embItem.put(t, it.api);
        }
        Collections.sort(catalog, (x, y) -> {
            Data.Unit ux = d.units.get(x), uy = d.units.get(y);
            return ux.cost != uy.cost ? ux.cost - uy.cost : ux.name.compareTo(uy.name);
        });
    }

    /** 고유 특성: 단계가 하나뿐이고 기준이 1명 (lolchess 규칙: 첫 단계가 gold·min 1·max 없음·단계 1개) */
    static boolean unique(Data.Trait t) { return t.bp.length == 1 && t.bp[0] <= 1; }

    private static SmeechSolver.U unitOf(Data d, String api, double w) {
        Data.Unit du = d.units.get(api);
        SmeechSolver.U u = new SmeechSolver.U();
        u.api = api; u.cost = du.cost; u.weight = w;
        u.slots = api.contains("BaronNashor") ? 2 : 1;
        u.akali = api.contains("Akali");
        List<Integer> rs = new ArrayList<>();
        for (String t : du.traits) { Integer k = ruleIdx.get(t); if (k != null) { rs.add(k); if (rules.get(k).kda) u.kda = true; } }
        if (collabApi != null && Prefs.collabPick.contains(api)) { Integer k = ruleIdx.get(collabApi); if (k != null && !rs.contains(k)) rs.add(k); }
        u.rules = new int[rs.size()];
        for (int k = 0; k < u.rules.length; k++) u.rules[k] = rs.get(k);
        return u;
    }

    /** 콜라보 챔피언을 안 골랐을 때만 스위치로 「켜졌다고 봄」. 고르면 고른 챔피언 수로 실제로 셈 */
    private boolean collabAssumed() { return collab && p.data.hasFeature("collab") && Prefs.collabPick.isEmpty(); }

    private static int slotsOf(String api) { return api.contains("BaronNashor") ? 2 : 1; }
    private static int usedSlots() { int s = 0; for (String u : board) s += slotsOf(u); return s; }

    /** 이 챔피언을 배치에 넣을 수 없는 까닭 (넣을 수 있으면 null) — lolchess 와 같은 네 가지 */
    private String reason(String u) {
        if (u.equals(smeechApi)) return "스미치는 해금 전에 배치할 수 없습니다";
        Integer lv = unlockLv.get(u);
        if (lv != null && lv > 9) return lv + "레벨에 해금할 수 있습니다";
        if (u.contains("Akali")) for (String b : board) if (b.contains("Akali")) return "아칼리는 한 종류만 배치할 수 있습니다";
        if (usedSlots() + slotsOf(u) > SmeechSolver.SLOTS) return "빈칸이 부족합니다";
        return null;
    }

    private SmeechSolver solver() {
        int[] e = new int[rules.size()];
        for (Map.Entry<String, Integer> x : emb.entrySet()) { Integer k = ruleIdx.get(x.getKey()); if (k != null) e[k] = x.getValue(); }
        return new SmeechSolver(rules, e, collabAssumed());
    }

    private List<SmeechSolver.U> boardUnits() {
        List<SmeechSolver.U> l = new ArrayList<>();
        for (String u : board) if (p.data.units.containsKey(u)) l.add(unitOf(p.data, u, 0));
        return l;
    }

    // ================= 화면 =================

    void render() {
        Context ctx = p.ctx;
        build(p.data);
        board.retainAll(p.data.units.keySet());
        emb.keySet().retainAll(embItem.keySet());
        LinearLayout v = Ui.col(ctx);

        LinearLayout h = p.header();
        h.addView(p.circleBtn("‹", x -> { Prefs.tierQuery = ""; p.goBack(); }), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        LinearLayout nc = Ui.col(ctx);
        nc.addView(Ui.line(ctx, "스미치 해금", 16, Ui.TX, true));
        TextView sub = Ui.line(ctx, "9칸 안에서 특성 9개를 켜는 조합 추천 (lolchess 스미치 해금과 같은 계산)", 11, Ui.TX2, false);
        sub.setPadding(0, Ui.dp(3), 0, 0);
        nc.addView(sub);
        h.addView(nc, Ui.lpw(0, -2, 1));
        h.addView(p.circleBtn("✕", x -> p.svc.closePanel()));
        v.addView(h);

        LinearLayout body = Ui.col(ctx);
        body.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        // 보통 화면: 목표·배치·특성은 위에 고정. 낮은 화면: 모두 스크롤 (빌더와 같음)
        boolean shortH = p.shortH();
        LinearLayout top = Ui.col(ctx);
        top.setPadding(shortH ? 0 : Ui.dp(8), 0, shortH ? 0 : Ui.dp(8), Ui.dp(4));
        goalBox = Ui.col(ctx);
        boardBox = Ui.col(ctx);
        traitBox = Ui.col(ctx);
        top.addView(goalBox);
        top.addView(boardBox, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        top.addView(traitBox, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        if (shortH) body.addView(top, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8)); else v.addView(top);

        options(body); // 조건 칩은 맨 위: 해금 챔피언 포함은 고르기 목록에도 적용
        pool(body);
        embBox = Ui.col(ctx);
        body.addView(embBox, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        recBox = Ui.col(ctx);
        body.addView(recBox);

        sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(body);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
        refresh();
        ScrollView s = sv;
        int y = scrollY;
        s.post(() -> s.scrollTo(0, y));
        s.setOnScrollChangeListener((vv, x, ny, ox, oy) -> scrollY = ny);
    }

    /** 배치·상징·조건이 바뀜: 목표·배치·특성·상징·고르기 목록·추천을 다시 (검색칸·키보드는 그대로) */
    private void refresh() {
        SmeechSolver.Eval ev = solver().eval(boardUnits(), stars);
        drawGoal(ev);
        drawBoard(ev);
        drawTraits(ev);
        drawEmblems();
        if (p.tierRefresh != null) p.tierRefresh.run();
        drawRecs(ev);
    }

    // ---- 목표 카드: 스미치 초상 + 조건 + n/9 + 9칸 막대 ----

    private void drawGoal(SmeechSolver.Eval ev) {
        Context ctx = p.ctx;
        goalBox.removeAllViews();
        LinearLayout c = Ui.card(ctx);
        LinearLayout r = Ui.row(ctx);
        Widgets.IconRow ic = new Widgets.IconRow(ctx, 40, false);
        ic.es.add(Widgets.unitEntry(p.data, smeechApi, null, null, null));
        r.addView(ic, Ui.margins(Ui.lp(-2, -2), 0, 0, 10, 0));
        LinearLayout tc = Ui.col(ctx);
        LinearLayout t1 = Ui.row(ctx);
        t1.addView(Ui.tag(ctx, "9레벨", Ui.AC), Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
        t1.addView(Ui.line(ctx, "고유 특성이 아닌 특성 9개 이상 활성화", 12.5f, Ui.TX, true), Ui.lpw(0, -2, 1));
        tc.addView(t1);
        // 진행 막대 9칸
        LinearLayout meter = Ui.row(ctx);
        for (int k = 0; k < SmeechSolver.GOAL; k++) {
            View b = new View(ctx);
            b.setBackground(Ui.round(k < ev.n ? Ui.AC : Ui.BG3, 1));
            meter.addView(b, Ui.margins(Ui.lpw(0, Ui.dp(5), 1), 0, 0, k == SmeechSolver.GOAL - 1 ? 0 : 3, 0));
        }
        tc.addView(meter, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
        r.addView(tc, Ui.lpw(0, -2, 1));
        TextView n = Ui.line(ctx, Math.min(ev.n, 99) + " / " + SmeechSolver.GOAL, 18, ev.n >= SmeechSolver.GOAL ? Ui.GOOD : Ui.AC, true);
        n.setPadding(Ui.dp(10), 0, 0, 0);
        r.addView(n);
        c.addView(r);
        goalBox.addView(c);
    }

    // ---- 내 배치 9칸 ----

    private void drawBoard(SmeechSolver.Eval ev) {
        Context ctx = p.ctx;
        boardBox.removeAllViews();
        LinearLayout c = Ui.card(ctx);
        c.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(12), Ui.dp(10));
        LinearLayout hr = Ui.row(ctx);
        hr.addView(Ui.line(ctx, "내 배치 " + usedSlots() + "/" + SmeechSolver.SLOTS, 13, Ui.TX, true), Ui.lpw(0, -2, 1));
        TextView imp = Ui.line(ctx, "빌더에서 가져오기", 12, Ui.AC, false);
        imp.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), Ui.dp(4));
        imp.setOnClickListener(x -> importBuilder());
        hr.addView(imp);
        if (!board.isEmpty()) {
            TextView clr = Ui.line(ctx, "초기화", 12, Ui.TX2, false);
            clr.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(2), Ui.dp(4));
            clr.setOnClickListener(x -> { board.clear(); stars.clear(); refresh(); });
            hr.addView(clr);
        }
        c.addView(hr);
        // 9칸: 챔피언(누르면 빼기, K/DA 는 별), 내셔 남작은 「2칸」 칸을 하나 더, 빈 칸은 빈 상자. 상징 단 챔피언은 오른쪽 위 특성 아이콘
        Map<Integer, String> badge = new HashMap<>();
        for (int[] pl : ev.placements) badge.put(pl[1], rules.get(pl[0]).api);
        Widgets.IconRow row = new Widgets.IconRow(ctx, 40, false);
        row.oneLine = true;
        row.smallNames = true;
        row.tap = (k, api) -> { if (api != null && board.remove(api)) { stars.remove(api); refresh(); } };
        for (int i = 0; i < board.size(); i++) {
            String u = board.get(i);
            Widgets.IconRow.E e = Widgets.unitEntry(p.data, u, null, null, null);
            e.stars = starOf(u);
            String b = badge.get(i);
            if (b != null) e.badge = Icons.get('t', b);
            row.es.add(e);
            if (slotsOf(u) == 2) { Widgets.IconRow.E x = new Widgets.IconRow.E(); x.label = "2칸"; x.border = Ui.BG3; row.es.add(x); }
        }
        while (row.es.size() < SmeechSolver.SLOTS) { Widgets.IconRow.E x = new Widgets.IconRow.E(); x.border = Ui.BG3; row.es.add(x); }
        c.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
        // K/DA 별 고르기 (K/DA 는 별 레벨 합으로 셈)
        Widgets.Flow sf = null;
        for (String u : board) {
            Data.Unit du = p.data.units.get(u);
            if (du == null || !isKda(du)) continue;
            if (sf == null) sf = new Widgets.Flow(ctx, 8, 5);
            LinearLayout sr = Ui.row(ctx);
            sr.addView(Ui.line(ctx, du.name + " ", 11.5f, Ui.TX2, false));
            for (int s = 1; s <= 3; s++) {
                final int st = s;
                TextView ch = Ui.chip(ctx, s + "성", starOf(u) == s);
                ch.setPadding(Ui.dp(7), Ui.dp(3), Ui.dp(7), Ui.dp(3));
                ch.setOnClickListener(x -> { stars.put(u, st); refresh(); });
                sr.addView(ch, Ui.margins(Ui.lp(-2, -2), 0, 0, 3, 0));
            }
            sf.addView(sr);
        }
        if (sf != null) c.addView(sf, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        TextView hint = Ui.text(ctx, board.isEmpty() ? "아래에서 지금 배치한 챔피언을 고르세요 · 누르면 빼기" : "누르면 빼기 · K/DA 는 별 레벨 합으로 셈", 11, Ui.TX3, false);
        hint.setPadding(0, Ui.dp(5), 0, 0);
        c.addView(hint);
        boardBox.addView(c);
    }

    private static boolean isKda(Data.Unit du) { for (String t : du.traits) if (t.contains("KDA")) return true; return false; }
    private int starOf(String u) {
        Data.Unit du = p.data.units.get(u);
        if (du == null || !isKda(du)) return 0;
        Integer s = stars.get(u);
        return s == null ? 2 : s;
    }

    private void importBuilder() {
        List<BuilderFeature.Slot> sl = BuilderFeature.current(p.ctx);
        if (sl.isEmpty()) { p.toast("빌더에 담은 챔피언이 없습니다"); return; }
        board.clear(); stars.clear(); emb.clear();
        int skip = 0;
        for (BuilderFeature.Slot s : sl) {
            if (board.contains(s.u)) continue;
            if (!p.data.units.containsKey(s.u) || reason(s.u) != null) { skip++; continue; }
            board.add(s.u);
            if (isKda(p.data.units.get(s.u))) stars.put(s.u, s.star);
            for (String it : s.items) {
                String t = BuilderFeature.emblemTrait(p.data, it);
                if (t != null && embItem.containsKey(t)) { Integer n = emb.get(t); emb.put(t, n == null ? 1 : n + 1); }
            }
        }
        p.toast(skip > 0 ? "가져왔습니다 (넣을 수 없는 챔피언 " + skip + "명은 뺌)" : "빌더에서 가져왔습니다");
        refresh();
    }

    // ---- 특성 칩 (빌더와 같은 모양: 켜진 것 = 단계 색, 아닌 것 = 「지금/기준 이름」) ----

    private void drawTraits(SmeechSolver.Eval ev) {
        Context ctx = p.ctx;
        traitBox.removeAllViews();
        if (board.isEmpty() && !collabAssumed()) return;
        Widgets.Flow f = new Widgets.Flow(ctx, 5, 5);
        List<Integer> ids = new ArrayList<>();
        for (int t = 0; t < rules.size(); t++) if (ev.count[t] > 0 || ev.active[t]) ids.add(t);
        Collections.sort(ids, (a, b) -> ev.active[a] != ev.active[b] ? (ev.active[a] ? -1 : 1) : ev.count[b] - ev.count[a]);
        for (int t : ids) f.addView(traitChip(rules.get(t), ev.count[t], ev.active[t], true));
        traitBox.addView(f);
        TextView n = Ui.text(ctx, "고유 특성(챔피언 1명 전용)은 셈에서 빠집니다 · 상징은 그 특성이 없는 챔피언에게 +1", 11, Ui.TX3, false);
        n.setPadding(Ui.dp(2), Ui.dp(5), 0, 0);
        traitBox.addView(n);
    }

    private TextView traitChip(SmeechSolver.Rule r, int count, boolean act, boolean showNext) {
        Data.Trait t = p.data.traits.get(r.api);
        String name = t == null ? r.api : t.name;
        String s;
        int bg;
        if (r.collab && collabAssumed()) { s = name + " (켬)"; bg = Ui.traitColor(1); }
        else if (act) {
            int lv = t == null ? 1 : BuilderFeature.level(t.bp, count);
            s = count + " " + name;
            bg = Ui.traitColor(t == null || lv < 1 ? 1 : t.st[lv - 1]);
        } else { s = count + "/" + r.min + " " + name; bg = Ui.BG2; }
        TextView tv = Ui.line(p.ctx, s, showNext ? 12 : 11, act || bg != Ui.BG2 ? 0xFF15161A : Ui.TX2, act);
        tv.setPadding(Ui.dp(showNext ? 8 : 6), Ui.dp(showNext ? 4 : 3), Ui.dp(showNext ? 8 : 6), Ui.dp(showNext ? 4 : 3));
        tv.setBackground(Ui.round(bg, showNext ? 6 : 5));
        return tv;
    }

    // ---- 챔피언 고르기 (빌더 챔피언 고르기와 같은 모양) ----

    private void pool(LinearLayout body) {
        Context ctx = p.ctx;
        Data data = p.data;
        LinearLayout c = p.card(body, "챔피언 고르기", "누르면 배치에 넣기·빼기 · 자물쇠 = 해금 유닛");
        c.addView(p.nameFilter("챔피언, 특성 검색"));
        String[][] costs = {{"0", "전체"}, {"1", "1코"}, {"2", "2코"}, {"3", "3코"}, {"4", "4코"}, {"5", "5코"}, {"7", "7코"}};
        LinearLayout cr = Ui.row(ctx);
        LinearLayout list = Ui.col(ctx);
        for (String[] k : costs) {
            TextView ch = Ui.chip(ctx, k[1], String.valueOf(poolCost).equals(k[0]));
            ch.setOnClickListener(x -> { poolCost = Integer.parseInt(k[0]); for (int i = 0; i < cr.getChildCount(); i++) { TextView o = (TextView) cr.getChildAt(i); boolean on = costs[i][0].equals(k[0]); o.setTextColor(on ? Ui.AC : Ui.TX2); o.setTypeface(on ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT); o.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 16) : Ui.roundStroke(Ui.BG2, Ui.BG2, 16)); } if (p.tierRefresh != null) p.tierRefresh.run(); });
            cr.addView(ch, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        c.addView(p.hscroll(cr), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        c.addView(list, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 0));
        // 챔피언을 넣고 뺄 때마다 초상화 94칸을 새로 만들던 것을, 빌더 챔피언 고르기처럼 만든 칸을 다시 쓰고 파란 테두리·흐림만 바꿈 (12-28 사용자)
        Map<String, Widgets.IconRow> cells = new HashMap<>();
        p.tierRefresh = () -> {
            list.removeAllViews();
            Set<String> mine = new HashSet<>(board);
            int lastCost = -1, shown = 0;
            Widgets.Flow fl = null;
            for (String u : catalog) {
                Data.Unit du = data.units.get(u);
                if (du == null || (poolCost != 0 && du.cost != poolCost) || !match(du)) continue;
                if (!incLocked && data.locked.contains(u) && !mine.contains(u)) continue; // 「해금 챔피언 포함」 끔 = 목록에서도 숨김 (이미 넣은 것은 보임)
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
                    Widgets.IconRow.E e = Widgets.unitEntry(data, u, null, null, mine); // 넣은 챔피언 = 파란 테두리
                    ic.es.add(e);
                    ic.setOnClickListener(x -> toggle(u));
                    cells.put(u, ic);
                } else {
                    boolean hl = mine.contains(u);
                    if (ic.es.get(0).hl != hl) { ic.es.get(0).hl = hl; ic.invalidate(); }
                    if (ic.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) ic.getParent()).removeView(ic); // 앞 목록에서 떼어 다시 씀
                }
                String why = mine.contains(u) ? null : reason(u);
                ic.setAlpha(why != null && !why.startsWith("빈칸") ? 0.35f : 1f); // 넣을 수 없는 챔피언 (스미치·10레벨 해금·아칼리 겹침)
                fl.addView(ic);
                shown++;
            }
            if (shown == 0) list.addView(p.note("조건에 맞는 챔피언이 없습니다."));
        };
    }

    private boolean match(Data.Unit du) {
        if (p.nameMatch(du.name)) return true;
        if (Prefs.tierQuery.isEmpty()) return true;
        for (String t : du.traits) { Data.Trait dt = p.data.traits.get(t); if (dt != null && p.nameMatch(dt.name)) return true; }
        return false;
    }

    private void toggle(String u) {
        if (board.remove(u)) { stars.remove(u); refresh(); return; }
        String why = reason(u);
        if (why != null) { p.toast(why); return; }
        board.add(u);
        refresh();
    }

    // ---- 보유 상징 ----

    private void drawEmblems() {
        Context ctx = p.ctx;
        embBox.removeAllViews();
        if (embItem.isEmpty()) return;
        LinearLayout c = Ui.card(ctx);
        LinearLayout tr = Ui.row(ctx);
        tr.addView(Ui.title(ctx, "보유 상징", "그 특성이 없는 챔피언에게 달아 +1 (한 명에 3개까지)"), Ui.lpw(0, -2, 1));
        c.addView(tr);
        Widgets.Flow own = new Widgets.Flow(ctx, 6, 6);
        for (Map.Entry<String, Integer> x : emb.entrySet()) {
            String t = x.getKey(), it = embItem.get(t);
            LinearLayout chip = Ui.row(ctx);
            chip.setBackground(Ui.round(Ui.BG2, 8));
            chip.setPadding(Ui.dp(4), Ui.dp(3), Ui.dp(4), Ui.dp(3));
            Widgets.IconRow ic = new Widgets.IconRow(ctx, 22, false);
            ic.es.add(Widgets.itemEntry(p.data, it, null));
            chip.addView(ic);
            chip.addView(Ui.line(ctx, " " + DeckFinderFeature.shortName(p.itemName(it)), 12.5f, Ui.TX, false));
            TextView minus = Ui.line(ctx, "−", 15, Ui.TX, true);
            minus.setPadding(Ui.dp(10), 0, Ui.dp(4), 0);
            minus.setOnClickListener(v -> { int n = emb.get(t) - 1; if (n <= 0) emb.remove(t); else emb.put(t, n); refresh(); });
            chip.addView(minus);
            chip.addView(Ui.line(ctx, String.valueOf(x.getValue()), 12.5f, Ui.AC, true));
            TextView plus = Ui.line(ctx, "+", 15, Ui.TX, true);
            plus.setPadding(Ui.dp(4), 0, Ui.dp(6), 0);
            plus.setOnClickListener(v -> { emb.put(t, emb.get(t) + 1); refresh(); });
            chip.addView(plus);
            own.addView(chip);
        }
        TextView add = embOpen ? Ui.primary(ctx, "상징 추가 ▴") : Ui.button(ctx, "상징 추가 ▾");
        add.setOnClickListener(v -> { embOpen = !embOpen; drawEmblems(); });
        own.addView(add);
        c.addView(own);
        if (embOpen) {
            // 상징 덱 탐색과 같은 칩 격자. 누르면 1개 더함
            Widgets.Flow g = new Widgets.Flow(ctx, 5, 5);
            for (Map.Entry<String, String> x : embItem.entrySet()) {
                String t = x.getKey(), it = x.getValue();
                boolean on = emb.containsKey(t);
                LinearLayout chip = Ui.row(ctx);
                chip.setGravity(Gravity.CENTER_VERTICAL);
                chip.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 8) : Ui.roundStroke(Ui.BG2, Ui.BG2, 8));
                chip.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(9), Ui.dp(3));
                Widgets.IconRow ic = new Widgets.IconRow(ctx, 22, false);
                ic.es.add(Widgets.itemEntry(p.data, it, null));
                chip.addView(ic);
                chip.addView(Ui.line(ctx, " " + DeckFinderFeature.shortName(p.itemName(it)), 12.5f, on ? Ui.AC : Ui.TX, on));
                chip.setOnClickListener(v -> { Integer n = emb.get(t); emb.put(t, n == null ? 1 : n + 1); refresh(); });
                g.addView(chip);
            }
            c.addView(g, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
        }
        embBox.addView(c);
    }

    // ---- 추천 조건 토글 ----

    private void options(LinearLayout body) {
        Context ctx = p.ctx;
        LinearLayout c = p.card(body, "조건", null);
        Widgets.Flow f = new Widgets.Flow(ctx, 5, 6);
        boolean hasCollab = p.data.hasFeature("collab");
        if (hasCollab && Prefs.collabPick.isEmpty()) f.addView(toggleChip("콜라보 시너지 활성화", collab, () -> collab = !collab));
        f.addView(toggleChip("해금 챔피언 포함", incLocked, () -> incLocked = !incLocked));
        f.addView(toggleChip("4코스트 포함", c4, () -> c4 = !c4));
        f.addView(toggleChip("5코스트 포함", c5, () -> c5 = !c5));
        f.addView(toggleChip("7코스트 포함", c7, () -> c7 = !c7));
        c.addView(f);
        if (hasCollab && !collabPool.isEmpty()) {
            // 이번 판 콜라보 챔피언 (골라도 되고 안 골라도 됨)
            LinearLayout hr = Ui.row(ctx);
            hr.setGravity(Gravity.CENTER_VERTICAL);
            int np = Prefs.collabPick.size();
            TextView pick = collabOpen ? Ui.primary(ctx, "콜라보 챔피언 고르기 ▴") : Ui.button(ctx, np == 0 ? "콜라보 챔피언 고르기 ▾" : "콜라보 챔피언 " + np + "명 ▾");
            pick.setOnClickListener(x -> { collabOpen = !collabOpen; scrollY = sv == null ? scrollY : sv.getScrollY(); p.render(); });
            hr.addView(pick);
            if (np > 0) {
                TextView clr = Ui.button(ctx, "지우기");
                clr.setOnClickListener(x -> { Prefs.collabPick.clear(); scrollY = sv == null ? scrollY : sv.getScrollY(); p.render(); });
                hr.addView(clr, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
            }
            c.addView(hr, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
            if (np > 0) {
                Widgets.IconRow pr = new Widgets.IconRow(ctx, 30, false);
                for (String u : Prefs.collabPick) if (p.data.units.containsKey(u)) pr.es.add(Widgets.unitEntry(p.data, u, null, null, null));
                c.addView(pr, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
            }
            if (collabOpen) {
                Widgets.Flow g = new Widgets.Flow(ctx, 5, 5);
                for (String u : collabPool) {
                    Widgets.IconRow ic = new Widgets.IconRow(ctx, 34, true);
                    ic.es.add(Widgets.unitEntry(p.data, u, null, null, Prefs.collabPick)); // 고른 것 = 파란 테두리
                    ic.setOnClickListener(x -> { if (!Prefs.collabPick.remove(u)) Prefs.collabPick.add(u); scrollY = sv == null ? scrollY : sv.getScrollY(); p.render(); });
                    g.addView(ic);
                }
                c.addView(g, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
            }
            String msg = np > 0 ? "고른 콜라보 챔피언에 콜라보 특성을 붙여 셈 (" + (collabApi == null ? 3 : p.data.traits.get(collabApi).bp[0]) + "명부터 켜짐) · 콜라보 탭과 같이 씀"
                    : "안 고르면: 「콜라보 시너지 활성화」 켬 = 콜라보를 활성 특성 1개로 셈";
            TextView n = Ui.text(ctx, msg, 11, Ui.TX3, false);
            n.setPadding(Ui.dp(2), Ui.dp(6), 0, 0);
            c.addView(n);
        }
    }

    private TextView toggleChip(String s, boolean on, Runnable flip) {
        TextView t = Ui.chip(p.ctx, (on ? "✓ " : "") + s, on);
        t.setOnClickListener(x -> { flip.run(); scrollY = sv == null ? scrollY : sv.getScrollY(); p.render(); });
        return t;
    }

    // ---- 추천 조합 ----

    private String key() {
        StringBuilder sb = new StringBuilder();
        for (String u : board) sb.append(u).append(':').append(starOf(u)).append(',');
        sb.append('|').append(emb).append('|').append(collab).append(Prefs.collabPick).append(incLocked).append(c4).append(c5).append(c7);
        return sb.toString();
    }

    private void drawRecs(SmeechSolver.Eval ev) {
        Context ctx = p.ctx;
        recBox.removeAllViews();
        if (ev.n >= SmeechSolver.GOAL) {
            LinearLayout c = p.card(recBox, null, null);
            c.addView(Ui.line(ctx, "특성 조건 달성!", 14, Ui.GOOD, true));
            TextView n = p.note("9레벨에서 스미치를 해금할 수 있습니다.");
            n.setPadding(0, Ui.dp(4), 0, 0);
            c.addView(n);
            return;
        }
        String k = key();
        if (!k.equals(resKey)) {
            LinearLayout t = Ui.title(ctx, "추천 조합", "계산 중…");
            t.setPadding(Ui.dp(4), Ui.dp(4), 0, Ui.dp(8));
            recBox.addView(t);
            compute(k);
            return;
        }
        List<SmeechSolver.Result> rs = res;
        LinearLayout t = Ui.title(ctx, "추천 조합 (" + rs.size() + ")", resRemoved != null ? "교체 추천 · 누르면 내 배치로" : "더할 인원 적은 순 · 누르면 내 배치로");
        t.setPadding(Ui.dp(4), Ui.dp(4), 0, Ui.dp(8));
        recBox.addView(t);
        if (rs.isEmpty()) {
            recBox.addView(p.note(board.isEmpty() ? "현재 조건에서는 9칸 안에 특성 9개를 활성화할 수 없습니다. 조건을 바꿔 보세요."
                    : "현재 조건에서는 9칸 안에 특성 9개를 활성화할 수 없습니다.\n해금 챔피언을 포함하거나 선택한 챔피언을 빼 보세요."));
            return;
        }
        if (resRemoved != null) {
            TextView n = p.note("지금 배치로는 안 됩니다. 아래처럼 한 명을 바꾸면 9레벨에 스미치를 해금할 수 있습니다.");
            n.setPadding(Ui.dp(4), 0, 0, Ui.dp(8));
            recBox.addView(n);
        }
        Set<String> mine = new HashSet<>(board);
        for (int i = 0; i < rs.size(); i++) recBox.addView(recCard(i, rs.get(i), resRemoved == null ? null : resRemoved.get(i), mine), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        TextView foot = Ui.text(ctx, "파란 테두리 = 더할 챔피언 · K/DA 는 2성 기준(★★)" + (resCut ? " · 계산량이 많아 일부만 살핀 결과" : ""), 11, Ui.TX3, false);
        foot.setPadding(Ui.dp(4), 0, 0, Ui.dp(4));
        recBox.addView(foot);
    }

    /** 추천 카드: 「추천 조합 n」 + 「+k명 · 활성 m개」, 활성 특성 칩, 초상화 줄 (고른 것 → 더할 것, 상징 단 챔피언은 배지) */
    private View recCard(int i, SmeechSolver.Result r, String removed, Set<String> mine) {
        Context ctx = p.ctx;
        LinearLayout cardV = Ui.col(ctx);
        cardV.setBackground(Ui.round(Ui.CARD, 12));
        cardV.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(10), Ui.dp(8));
        LinearLayout top = Ui.row(ctx);
        top.addView(Ui.line(ctx, "추천 조합 " + (i + 1), 14, Ui.TX, true), Ui.lpw(0, -2, 1));
        String info = (removed != null ? p.unitName(removed) + " 빼고 " : "") + "+" + r.add.length + "명 · 활성 " + r.ev.n + "개";
        top.addView(Ui.line(ctx, info, 11.5f, Ui.TX2, false));
        cardV.addView(top);
        LinearLayout tr = Ui.row(ctx);
        List<Integer> act = new ArrayList<>();
        for (int t = 0; t < rules.size(); t++) if (r.ev.active[t]) act.add(t);
        Collections.sort(act, (a, b) -> {
            Data.Trait ta = p.data.traits.get(rules.get(a).api), tb = p.data.traits.get(rules.get(b).api);
            int sa = styleOf(ta, r.ev.count[a]), sb = styleOf(tb, r.ev.count[b]);
            return sa != sb ? sb - sa : r.ev.count[b] - r.ev.count[a];
        });
        for (int t : act) tr.addView(traitChip(rules.get(t), r.ev.count[t], true, false), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
        cardV.addView(p.hscroll(tr), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        Map<Integer, String> badge = new HashMap<>();
        for (int[] pl : r.ev.placements) badge.put(pl[1], rules.get(pl[0]).api);
        // 고른 챔피언 + 더할 챔피언 (lolchess 처럼 사이에 「+」). 두 줄 폭을 인원 수 비율로 나눠 아이콘 크기를 같게
        Widgets.IconRow mineRow = new Widgets.IconRow(ctx, 36, false), addRow = new Widgets.IconRow(ctx, 36, false);
        for (Widgets.IconRow ir : new Widgets.IconRow[]{mineRow, addRow}) { ir.oneLine = true; ir.smallNames = true; }
        for (int k = 0; k < r.team.length; k++) {
            String u = r.team[k];
            Widgets.IconRow.E e = Widgets.unitEntry(p.data, u, null, null, null);
            e.stars = starOf(u);
            String b = badge.get(k);
            if (b != null) e.badge = Icons.get('t', b);
            (mine.contains(u) ? mineRow : addRow).es.add(e);
        }
        LinearLayout ur = Ui.row(ctx);
        ur.setGravity(Gravity.CENTER_VERTICAL);
        if (!mineRow.es.isEmpty()) {
            ur.addView(mineRow, Ui.lpw(0, -2, mineRow.es.size()));
            TextView plus = Ui.line(ctx, "+", 15, Ui.TX2, true);
            plus.setPadding(Ui.dp(5), 0, Ui.dp(5), Ui.dp(10));
            ur.addView(plus);
        }
        if (!addRow.es.isEmpty()) ur.addView(addRow, Ui.lpw(0, -2, addRow.es.size()));
        cardV.addView(ur, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
        cardV.setOnClickListener(x -> {
            board.clear();
            board.addAll(Arrays.asList(r.team));
            stars.keySet().retainAll(board);
            p.toast("내 배치에 넣었습니다");
            refresh();
            if (sv != null) sv.post(() -> sv.smoothScrollTo(0, 0));
        });
        return cardV;
    }

    private static int styleOf(Data.Trait t, int count) {
        if (t == null) return 0;
        int lv = BuilderFeature.level(t.bp, count);
        return lv < 1 ? 0 : t.st[lv - 1];
    }

    /** 뒤에서 계산하고 다 되면 추천 칸만 다시 그림. 결과가 없고 고른 챔피언이 있으면 한 명씩 빼 보는 교체 추천 */
    private void compute(String k) {
        if (k.equals(runKey)) return;
        runKey = k;
        int my = ++seq;
        Data d = p.data;
        List<SmeechSolver.U> sel = boardUnits();
        Map<String, Integer> st = new HashMap<>(stars);
        SmeechSolver sol = solver();
        // 챔피언 점수: 같은 코스트 수 ÷ 상점 확률 (lolchess 와 같은 레벨 고르기)
        double[] lo = levelOdds(d);
        int n = catalog.size();
        int[] costs = new int[n];
        boolean[] countable = new boolean[n];
        for (int i = 0; i < n; i++) { String u = catalog.get(i); costs[i] = d.units.get(u).cost; countable[i] = !d.locked.contains(u) || board.contains(u); }
        double[] w = SmeechSolver.weights(costs, countable, lo);
        List<SmeechSolver.U> pool = new ArrayList<>();
        boolean akaliSel = false;
        for (String b : board) if (b.contains("Akali")) akaliSel = true;
        for (int i = 0; i < n; i++) {
            String u = catalog.get(i);
            if (board.contains(u) || u.equals(smeechApi)) continue;
            Integer lv = unlockLv.get(u);
            if (lv != null && lv > 9) continue;
            if (d.locked.contains(u) && !incLocked) continue;
            int c = costs[i];
            if ((c == 4 && !c4) || (c == 5 && !c5) || (c >= 7 && !c7)) continue;
            if (u.contains("Akali") && akaliSel) continue;
            pool.add(unitOf(d, u, w[i]));
        }
        new Thread(() -> {
            List<SmeechSolver.Result> out;
            List<String> removed = null;
            boolean cut;
            try {
                out = sol.solve(sel, st, pool);
                cut = sol.cut;
                if (out.isEmpty() && !sel.isEmpty() && sol.eval(sel, st).n < SmeechSolver.GOAL) {
                    // 교체 추천: 고른 챔피언을 한 명씩 빼고 그 자리를 채우는 조합 (뺀 챔피언은 다시 넣지 않음)
                    List<SmeechSolver.Result> all = new ArrayList<>();
                    Map<SmeechSolver.Result, String> rm = new HashMap<>();
                    sol.budget = Math.max(200_000, 1_500_000 / sel.size());
                    for (SmeechSolver.U x : sel) {
                        List<SmeechSolver.U> s2 = new ArrayList<>(sel);
                        s2.remove(x);
                        List<SmeechSolver.U> p2 = new ArrayList<>();
                        boolean ak = false;
                        for (SmeechSolver.U y : s2) if (y.akali) ak = true;
                        for (SmeechSolver.U y : pool) if (!(y.akali && ak)) p2.add(y);
                        for (SmeechSolver.Result r : sol.solve(s2, st, p2)) { all.add(r); rm.put(r, x.api); }
                        cut |= sol.cut;
                    }
                    out = SmeechSolver.diverse(all, SmeechSolver.SHOW);
                    removed = new ArrayList<>();
                    for (SmeechSolver.Result r : out) removed.add(rm.get(r));
                    if (out.isEmpty()) removed = null;
                }
            } catch (Throwable e) { out = new ArrayList<>(); cut = true; }
            // 더할 인원 적은 순 (같으면 찾기 쉬운 순 그대로). 교체 추천의 뺀 챔피언 목록도 같은 순서로
            Integer[] ord = new Integer[out.size()];
            for (int i = 0; i < ord.length; i++) ord[i] = i;
            final List<SmeechSolver.Result> o0 = out;
            Arrays.sort(ord, (a, b) -> o0.get(a).add.length - o0.get(b).add.length);
            List<SmeechSolver.Result> so = new ArrayList<>();
            List<String> sr = removed == null ? null : new ArrayList<>();
            for (int i : ord) { so.add(out.get(i)); if (sr != null) sr.add(removed.get(i)); }
            out = so; removed = sr;
            List<SmeechSolver.Result> fo = out;
            List<String> fr = removed;
            boolean fc = cut;
            main.post(() -> {
                if (my != seq) return;
                runKey = null;
                resKey = k; res = fo; resRemoved = fr; resCut = fc;
                if (recBox != null && recBox.isAttachedToWindow() && ID.equals(Prefs.screen) && k.equals(key()))
                    drawRecs(solver().eval(boardUnits(), stars));
            });
        }, "smeech").start();
    }

    /** 레벨별 상점 확률(%): 데이터 info.shop([[레벨, [1~5코 비율]]...]), 없으면 lolchess 표. 고른 챔피언으로 레벨을 정함 */
    private double[] levelOdds(Data d) {
        Map<Integer, double[]> t = new HashMap<>();
        JSONArray sh = d.info == null ? null : d.info.optJSONArray("shop");
        for (int i = 0; sh != null && i < sh.length(); i++) {
            JSONArray row = sh.optJSONArray(i);
            JSONArray o = row == null ? null : row.optJSONArray(1);
            if (o == null) continue;
            double[] x = new double[o.length()];
            for (int j = 0; j < x.length; j++) x[j] = o.optDouble(j) * 100;
            t.put(row.optInt(0), x);
        }
        if (t.isEmpty()) {
            double[][] lc = {{100, 0, 0, 0, 0}, {100, 0, 0, 0, 0}, {75, 25, 0, 0, 0}, {55, 30, 15, 0, 0}, {45, 33, 20, 2, 0},
                    {30, 40, 25, 5, 0}, {16, 30, 43, 10, 1}, {15, 20, 32, 30, 3}, {10, 17, 25, 33, 15}, {5, 10, 20, 40, 25}};
            for (int l = 1; l <= 10; l++) t.put(l, lc[l - 1]);
        }
        if (board.isEmpty()) {
            double[] avg = new double[5];
            int m = 0;
            for (int l = 6; l <= 9; l++) { double[] x = t.get(l); if (x == null) continue; m++; for (int j = 0; j < 5 && j < x.length; j++) avg[j] += x[j]; }
            for (int j = 0; j < 5; j++) avg[j] /= Math.max(1, m);
            return avg;
        }
        boolean has5 = false, has4 = false;
        for (String u : board) { Data.Unit du = d.units.get(u); if (du == null) continue; if (du.cost == 5) has5 = true; if (du.cost == 4) has4 = true; }
        int lv = Math.max(has5 ? 8 : has4 ? 7 : 6, usedSlots());
        double[] x = t.get(Math.min(10, lv));
        return x == null ? t.get(9) : x;
    }
}
