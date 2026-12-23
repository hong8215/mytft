package com.freeworld.tft;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 시즌 전용 기능: 콜라보 (세트 19). 목록·상세·챔피언 고르기 화면.
 * data.json 의 season.features 에 "collab" 이 있고 콜라보 데이터가 있을 때만 탭이 보입니다.
 * Panel 은 available / renderList / hasDetail / renderDetail 만 부르고, Data 는 랭크를 바꿀 때 applyRanks 를 부릅니다.
 */
final class CollabFeature {
    static final String ID = "collab";
    static final String LABEL = "콜라보";
    static final int COLOR = 0xFFFF5FA2; // 콜라보 유닛 표시색 (유닛 가격 색과 겹치지 않는 분홍)

    private final Panel p;
    private boolean grid = false; // 콜라보 챔피언 고르기 판을 펼쳤는지

    CollabFeature(Panel p) { this.p = p; }

    /** 이번 데이터에서 콜라보 탭을 보일지: 시즌 기능 목록에 있고 데이터도 있을 때만 */
    static boolean available(Data d) { return d != null && d.hasFeature(ID) && !d.collabs.isEmpty(); }

    /** 묶음을 가리키는 키: 유닛 이름을 정렬해 이음 (수집기 tools/season/features/collab.mjs 의 collabKey 와 같음) */
    private static String key(String[] units) {
        String[] u = units.clone();
        Arrays.sort(u);
        return String.join("|", u);
    }

    /** 처음 읽은 값 (랭크별 통계가 없는 묶음은 이 값으로 되돌림) */
    private static final class Base { String tier; float avg, f; int n; float[] bpAvg, bpF, bpTop4; }

    /**
     * 고른 랭크들의 콜라보 통계를 더해 다시 계산 (Data.applyRanks 가 부름).
     * 랭크별 원값: 묶음마다 [묶음이 있던 판, 활성 판, 활성 등수 합, [단계별 [판, 등수 합, 1등, 순방]...]]
     */
    static void applyRanks(Data d, List<String> tiers) {
        for (Data.Collab c : d.collabs) {
            if (c.base == null) {
                Base b = new Base(); b.tier = c.tier; b.avg = c.avg; b.f = c.f; b.n = c.n;
                b.bpAvg = c.bpAvg.clone(); b.bpF = c.bpF.clone(); b.bpTop4 = c.bpTop4.clone();
                c.base = b;
            }
            String k = key(c.units);
            long group = 0, n = 0, sum = 0;
            int m = c.bpM.length;
            long[] bc = new long[m], bs = new long[m], bt = new long[m];
            for (String t : tiers) {
                Data.RankPart p = d.rankParts.get(t);
                org.json.JSONObject f = p == null || p.feat == null ? null : p.feat.optJSONObject(ID);
                org.json.JSONArray a = f == null ? null : f.optJSONArray(k);
                if (a == null) continue;
                group += a.optLong(0); n += a.optLong(1); sum += a.optLong(2);
                org.json.JSONArray bp = a.optJSONArray(3);
                for (int i = 0; bp != null && i < m && i < bp.length(); i++) {
                    org.json.JSONArray x = bp.optJSONArray(i);
                    if (x == null) continue;
                    bc[i] += x.optLong(0); bs[i] += x.optLong(1); bt[i] += x.optLong(3);
                }
            }
            Base b = (Base) c.base;
            if (n == 0 || group == 0) { // 고른 랭크에서 이 묶음 통계가 없음: 처음 값
                c.tier = b.tier; c.avg = b.avg; c.f = b.f; c.n = 0;
                c.bpAvg = b.bpAvg.clone(); c.bpF = b.bpF.clone(); c.bpTop4 = b.bpTop4.clone();
                continue;
            }
            c.n = (int) n; c.avg = sum / (float) n; c.f = n / (float) group; c.tier = Data.tierOf(c.avg);
            for (int i = 0; i < m; i++) {
                c.bpAvg[i] = bc[i] > 0 ? bs[i] / (float) bc[i] : 0;
                c.bpTop4[i] = bc[i] > 0 ? bt[i] / (float) bc[i] : 0;
                c.bpF[i] = bc[i] / (float) group;
            }
        }
    }

    /** 상세 화면을 그릴 수 있는지 (기능이 꺼졌거나 번호가 범위를 벗어나면 목록으로) */
    boolean hasDetail() { return available(p.data) && Prefs.collabIdx >= 0 && Prefs.collabIdx < p.data.collabs.size(); }

    private View cell(String u) {
        boolean on = Prefs.collabPick.contains(u);
        LinearLayout cell = Ui.col(p.ctx);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(0, Ui.dp(5), 0, Ui.dp(4));
        if (on) cell.setBackground(Ui.round((COLOR & 0x00FFFFFF) | 0x2E000000, 9));
        Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 38, true);
        Widgets.IconRow.E e = Widgets.unitEntry(p.data, u, null, null, null);
        if (on) { e.hl = true; e.hlColor = COLOR; }
        ic.es.add(e);
        cell.addView(ic, Ui.lp(-2, -2)); // 기본(가로 꽉 참)이면 아이콘이 칸 왼쪽에 붙고 고른 배경만 오른쪽으로 남음
        cell.setOnClickListener(x -> { if (!Prefs.collabPick.remove(u)) Prefs.collabPick.add(u); p.render(); }); // 스크롤 위치는 그대로
        return cell;
    }

    void renderList(LinearLayout v) {
        Data data = p.data;
        // 내 게임의 콜라보 챔피언을 고르면 그 챔피언이 들어간 묶음만 보여줌 (여러 명 선택 가능)
        List<String> champs = new ArrayList<>();
        for (Data.Collab c : data.collabs) for (String u : c.units) if (!champs.contains(u)) champs.add(u);
        Collections.sort(champs, (x, y) -> {
            Data.Unit ux = data.units.get(x), uy = data.units.get(y);
            int cx = ux == null ? 0 : ux.cost, cy = uy == null ? 0 : uy.cost;
            return cx != cy ? cx - cy : p.unitName(x).compareTo(p.unitName(y));
        });
        // 고른 챔피언이 있으면: 고른 챔피언과 같은 묶음에 들어가는 챔피언만 남김 (고른 챔피언은 맨 앞)
        if (!Prefs.collabPick.isEmpty()) {
            Set<String> ok = new HashSet<>();
            for (Data.Collab c : data.collabs) if (Arrays.asList(c.units).containsAll(Prefs.collabPick)) ok.addAll(Arrays.asList(c.units));
            List<String> kept = new ArrayList<>();
            for (String u : champs) if (Prefs.collabPick.contains(u)) kept.add(u);
            for (String u : champs) if (!Prefs.collabPick.contains(u) && ok.contains(u)) kept.add(u);
            champs = kept;
        }
        // 고르기 판은 목록 머리에 넣어 목록과 함께 스크롤 (판이 커져도 목록이 좁아지지 않음)
        LinearLayout top = Ui.col(p.ctx);
        top.setPadding(Ui.dp(2), 0, Ui.dp(2), Ui.dp(6));
        LinearLayout hr = Ui.row(p.ctx);
        hr.setGravity(Gravity.CENTER_VERTICAL);
        hr.setPadding(Ui.dp(2), 0, 0, Ui.dp(2));
        hr.addView(Ui.line(p.ctx, Prefs.collabPick.isEmpty() ? "내 게임의 콜라보 챔피언 고르기" : "고른 챔피언 " + Prefs.collabPick.size() + "명", 12.5f, Ui.TX, true), Ui.lpw(0, -2, 1));
        TextView tog = Ui.line(p.ctx, grid ? "접기 ▴" : "전체 보기 ▾", 12, Ui.TX2, true);
        tog.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(6), Ui.dp(6));
        tog.setOnClickListener(x -> { grid = !grid; Prefs.listPos = 0; Prefs.listTop = 0; p.render(); });
        if (!Prefs.collabPick.isEmpty()) {
            TextView clr = Ui.line(p.ctx, "선택 해제", 12, Ui.AC, true);
            clr.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(6), Ui.dp(6));
            clr.setOnClickListener(x -> { Prefs.collabPick.clear(); Prefs.listPos = 0; Prefs.listTop = 0; p.render(); });
            hr.addView(clr);
        }
        hr.addView(tog);
        top.addView(hr);
        // 같은 너비 칸으로 채운 격자: 칸 전체가 눌리는 곳이라 손가락으로 누르기 쉬움
        if (grid) {
            int cols = Math.max(5, Math.min(10, (p.widthDp - 20) / 58));
            LinearLayout gridL = Ui.col(p.ctx);
            LinearLayout rowL = null;
            for (int i = 0; i < champs.size(); i++) {
                if (i % cols == 0) { rowL = Ui.row(p.ctx); gridL.addView(rowL, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 4)); }
                rowL.addView(cell(champs.get(i)), Ui.margins(Ui.lpw(0, -2, 1), 2, 0, 2, 0));
            }
            if (rowL != null) for (int k = champs.size() % cols; k > 0 && k < cols; k++) rowL.addView(new View(p.ctx), Ui.margins(Ui.lpw(0, 1, 1), 2, 0, 2, 0));
            top.addView(gridL, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        } else {
            // 접힌 상태: 가로로 넘기는 한 줄. 고른 챔피언을 맨 앞에
            List<String> order = new ArrayList<>();
            for (String u : champs) if (Prefs.collabPick.contains(u)) order.add(u);
            for (String u : champs) if (!Prefs.collabPick.contains(u)) order.add(u);
            LinearLayout strip = Ui.row(p.ctx);
            for (String u : order) strip.addView(cell(u), Ui.margins(Ui.lp(Ui.dp(56), -2), 0, 0, 4, 0));
            top.addView(p.hscroll(strip), Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
        }

        List<Integer> rows = new ArrayList<>();
        for (int i = 0; i < data.collabs.size(); i++) if (Arrays.asList(data.collabs.get(i).units).containsAll(Prefs.collabPick)) rows.add(i);
        // 고른 랭크 기준 평균 등수 순 (번호 「콜라보 N」은 그대로 둬서 상세와 맞음)
        Collections.sort(rows, (x, y) -> Float.compare(data.collabs.get(x).avg, data.collabs.get(y).avg));
        TextView cnt = Ui.line(p.ctx, (Prefs.collabPick.isEmpty() ? "콜라보 묶음 " + rows.size() + "개" : "고른 챔피언이 모두 들어간 묶음 " + rows.size() + "개")
                + (data.multiRank() ? " · " + data.selLabel() + " 기준" : ""), 11.5f, Ui.TX3, false);
        cnt.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(4), Ui.dp(2));
        top.addView(cnt);

        ListView lv = new ListView(p.ctx);
        lv.setDivider(null);
        lv.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        lv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        lv.setPadding(Ui.dp(8), 0, Ui.dp(8), Ui.dp(8));
        lv.setClipToPadding(false);
        lv.addHeaderView(top, null, false);
        lv.setAdapter(new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public Object getItem(int i) { return data.collabs.get(rows.get(i)); }
            public long getItemId(int i) { return rows.get(i); }
            public View getView(int i, View conv, ViewGroup parent) {
                // 줄 모양은 그대로, 스크롤할 때 뷰를 새로 만들지 않고 다시 씀 (Holder)
                int idx = rows.get(i);
                Data.Collab c = data.collabs.get(idx);
                RowHolder h;
                if (conv == null || !(conv.getTag() instanceof RowHolder)) {
                    h = new RowHolder();
                    FrameLayout wrap = new FrameLayout(p.ctx);
                    wrap.setPadding(0, 0, 0, Ui.dp(6));
                    LinearLayout cardV = Ui.col(p.ctx);
                    cardV.setBackground(Ui.round(Ui.CARD, 12));
                    cardV.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(6));
                    LinearLayout topr = Ui.row(p.ctx);
                    h.badge = Ui.badge(p.ctx, c.tier);
                    topr.addView(h.badge);
                    LinearLayout nc = Ui.col(p.ctx);
                    nc.setPadding(Ui.dp(9), 0, Ui.dp(6), 0);
                    h.name = Ui.line(p.ctx, "", 14, Ui.TX, true);
                    nc.addView(h.name);
                    h.st = Ui.line(p.ctx, "", 10.5f, Ui.TX2, false);
                    h.st.setPadding(0, Ui.dp(3), 0, 0);
                    nc.addView(h.st);
                    topr.addView(nc, Ui.lpw(0, -2, 1));
                    LinearLayout stc = Ui.col(p.ctx);
                    stc.setGravity(Gravity.END);
                    h.av = Ui.line(p.ctx, "", 17, Ui.TX, true);
                    h.av.setGravity(Gravity.END);
                    stc.addView(h.av);
                    h.t4 = Ui.line(p.ctx, "", 10.5f, Ui.TX2, false);
                    h.t4.setGravity(Gravity.END);
                    stc.addView(h.t4);
                    topr.addView(stc);
                    cardV.addView(topr);
                    h.ur = Widgets.units(p.ctx, data, new String[0], 32, true, null, null, Prefs.collabPick);
                    cardV.addView(h.ur, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
                    wrap.addView(cardV);
                    wrap.setTag(h);
                    conv = wrap;
                } else h = (RowHolder) conv.getTag();
                h.badge.setText(c.tier);
                h.badge.setBackground(Ui.round(Ui.tierColor(c.tier), 7));
                h.name.setText("콜라보 " + (idx + 1));
                h.st.setText("활성 시 등장 " + Ui.pct(c.f) + " · " + String.format(Locale.ROOT, "%,d", c.n) + "판");
                h.av.setText(Ui.f2(c.avg));
                h.av.setTextColor(Ui.avgColor(c.avg));
                if (c.bpTop4.length > 0) { h.t4.setText("순방 " + Ui.pct0(c.bpTop4[0])); h.t4.setVisibility(View.VISIBLE); }
                else h.t4.setVisibility(View.GONE);
                h.ur.es.clear();
                for (String u : c.units) h.ur.es.add(Widgets.unitEntry(data, u, null, null, Prefs.collabPick));
                for (Widgets.IconRow.E e : h.ur.es) if (e.hl) e.hlColor = COLOR;
                h.ur.requestLayout(); h.ur.invalidate();
                return conv;
            }
        });
        lv.setOnItemClickListener((pa, x, pos, id) -> { if (pos < lv.getHeaderViewsCount()) return; Prefs.collabIdx = rows.get(pos - lv.getHeaderViewsCount()); Prefs.collabLv = -1; Prefs.screen = ID; p.render(); });
        v.addView(lv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
        if (Prefs.listPos <= rows.size()) lv.setSelectionFromTop(Prefs.listPos, Prefs.listTop);
        lv.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView a2, int st) {}
            public void onScroll(AbsListView a2, int first, int vis, int total) { if (vis > 0) { Prefs.listPos = first; View c0 = a2.getChildAt(0); Prefs.listTop = c0 == null ? 0 : c0.getTop() - a2.getPaddingTop(); } }
        });
    }

    private static final class RowHolder { TextView badge, name, st, av, t4; Widgets.IconRow ur; }

    void renderDetail() {
        Data data = p.data;
        Data.Collab c = data.collabs.get(Prefs.collabIdx);
        LinearLayout v = Ui.col(p.ctx);
        LinearLayout h = p.header();
        h.addView(p.circleBtn("‹", x -> { Prefs.screen = "list"; p.render(); }), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        h.addView(Ui.badge(p.ctx, c.tier));
        TextView name = Ui.line(p.ctx, "콜라보 " + (Prefs.collabIdx + 1), 16, Ui.TX, true);
        name.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
        h.addView(name, Ui.lpw(0, -2, 1));
        h.addView(p.circleBtn("✕", x -> p.svc.closePanel()));
        v.addView(h);

        LinearLayout b = p.bodyCol();
        float t4 = c.bpTop4.length > 0 ? c.bpTop4[0] : 0;
        b.addView(p.statStrip(new String[][]{{Ui.f2(c.avg), "평균 등수"}, {Ui.pct0(t4), "순방률"}, {Ui.pct(c.f), "활성 비율"}},
                new int[]{Ui.avgColor(c.avg), Ui.TX, Ui.TX}), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));

        LinearLayout cu = p.card(b, "콜라보 유닛", "이 묶음의 유닛이 콜라보 특성을 얻음 (분홍 테두리)");
        Widgets.IconRow cur = Widgets.units(p.ctx, data, c.units, 42, true, null, null, new HashSet<>(Arrays.asList(c.units)));
        for (Widgets.IconRow.E e : cur.es) e.hlColor = COLOR;
        cu.addView(cur);

        LinearLayout bp = p.card(b, "몇 명 모아야 할까", null);
        for (int i = 0; i < c.bpM.length; i++) {
            LinearLayout r = Ui.row(p.ctx);
            r.setPadding(0, Ui.dp(5), 0, Ui.dp(5));
            r.addView(Ui.line(p.ctx, c.bpM[i] + "명 이상", 14, Ui.TX, true), Ui.lpw(0, -2, 1));
            r.addView(Ui.line(p.ctx, "평균 ", 12, Ui.TX2, false));
            r.addView(Ui.line(p.ctx, Ui.f2(c.bpAvg[i]), 14, Ui.avgColor(c.bpAvg[i]), true));
            r.addView(Ui.line(p.ctx, "   순방 " + Ui.pct0(c.bpTop4[i]) + "   비율 " + Ui.pct(c.bpF[i]), 12, Ui.TX2, false));
            bp.addView(r);
        }

        if (c.lv.length > 0) {
            LinearLayout lc = p.card(b, "레벨별 대표 구성", "숫자 = 그 레벨에서 쓰는 비율");
            int sel = Prefs.collabLv;
            boolean ok = false;
            for (Data.CollabLv l : c.lv) if (l.lv == sel) ok = true;
            if (!ok) { sel = c.lv[0].lv; for (Data.CollabLv l : c.lv) if (l.lv == 8) sel = 8; }
            LinearLayout tabs = Ui.row(p.ctx);
            for (Data.CollabLv l : c.lv) {
                final int L = l.lv;
                tabs.addView(p.pickCard("Lv " + l.lv, "평균 " + Ui.f2(l.avg), l.lv == sel, x -> { Prefs.collabLv = L; p.render(); }), Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
            }
            lc.addView(p.hscroll(tabs));
            for (Data.CollabLv l : c.lv) {
                if (l.lv != sel) continue;
                Set<String> col = new HashSet<>(Arrays.asList(c.units));
                Widgets.IconRow r = new Widgets.IconRow(p.ctx, 40, true);
                for (int i = 0; i < l.u.length; i++) {
                    Widgets.IconRow.E e = Widgets.unitEntry(data, l.u[i], null, null, col);
                    if (e.hl) e.hlColor = COLOR;
                    e.sub = Ui.pct0(l.f[i]);
                    r.es.add(e);
                }
                lc.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 10, 0, 0));
                lc.addView(p.note("분홍 테두리 = 콜라보 유닛 · " + String.format(Locale.ROOT, "%,d", l.n) + "판 기준"));
            }
        }

        LinearLayout pc = p.card(b, "함께 많이 쓰는 유닛", "위: 채용률 · 아래: 평균 등수");
        Set<String> col = new HashSet<>(Arrays.asList(c.units));
        Widgets.IconRow pr = new Widgets.IconRow(p.ctx, 38, true);
        for (Data.Stat s : c.play) {
            Widgets.IconRow.E e = Widgets.unitEntry(data, s.api, null, null, col);
            if (e.hl) e.hlColor = COLOR;
            e.label = Ui.pct0(s.p);
            e.sub = Ui.f2(s.avg);
            e.subColor = Ui.avgColor(s.avg);
            pr.es.add(e);
        }
        pc.addView(pr);

        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(b);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
    }
}
