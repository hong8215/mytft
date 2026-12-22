package com.freeworld.tft;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 「증강 비교」: 게임 밖에서 조합(조합 상세) 또는 빌더에서 짠 판을 정해 두고, 증강 2~3개를 눌러 그 조합에 어느 증강이 좋은지 비교.
 *  - 위: 고른 조합(또는 빌더 판 → 가장 많이 겹치는 통계 조합 3개) 요약
 *  - 가운데: 담은 증강 비교 표 (이 조합 근거 · 전체 근거 · 가장 좋은 것에 「추천」, 이 조합 자료가 없으면 흐리게)
 *  - 아래: 등급·라운드 칩 + 검색칸 + 증강 칩 (누르면 담기/빼기)
 * 자료 순서:
 *  ① 이 조합 자료 — 통계 사이트 추천 등급(Comp.recAug S·A), 프로 추천 등급(Comp.pro.tierAugs), 영웅 증강(Comp.heroAug)
 *  ② 조합+증강 조건 조회 — lolchess 덱 찾기 서버는 유닛·아이템·특성 조건만 받고 증강 조건·증강 칸이 없어(12-22 시험) 쓰지 않음
 *  ③ 전체 자료 — 전문가 티어(augTier) + 증강 통계(augStat: 평균 등수·판 수, 데이터에 있을 때만)
 * 모양은 증강 탭·3개 비교(AugPickFeature)와 같은 도우미·색만 씀
 */
final class CompAugFeature {
    static final String ID = "compaug";          // Prefs.screen 값

    private final Panel p;
    /** 대상: 조합 id (조합 상세에서) 또는 빌더 판 유닛 (빌더에서). 둘 중 하나 */
    static String compId;
    static List<String> board;
    /** 담은 증강 (최대 3) — 대상이 바뀌면 비움 */
    static final List<String> picked = new ArrayList<>();
    static String rarity = "all", round = "all";
    private static String forKey = "";

    private LinearLayout cmpBox;

    CompAugFeature(Panel p) { this.p = p; }

    /** 조합 상세 → 이 조합으로 */
    static void forComp(String id) { setTarget(id, null); }

    /** 빌더 → 지금 판의 유닛으로 */
    static void forBoard(Collection<String> units) { setTarget(null, new ArrayList<>(new LinkedHashSet<>(units))); }

    private static void setTarget(String id, List<String> units) {
        String k = id != null ? "c:" + id : "b:" + units;
        compId = id; board = units;
        if (!k.equals(forKey)) { picked.clear(); forKey = k; }
    }

    static boolean ready(Data d) { return d != null && ((compId != null && d.byId.containsKey(compId)) || (board != null && !board.isEmpty())); }

    // ================= 자료 =================

    /** 비교에 쓰는 통계 조합과 무게 (조합 상세 = 그 조합 1개, 빌더 = 겹친 유닛 비율) */
    private static final class Ref { Data.Comp c; float w; int ov; }

    private List<Ref> refs() {
        Data d = p.data;
        List<Ref> out = new ArrayList<>();
        if (compId != null) {
            Data.Comp c = d.byId.get(compId);
            if (c != null) { Ref r = new Ref(); r.c = c; r.w = 1f; r.ov = c.units.length; out.add(r); }
            return out;
        }
        Set<String> mine = new LinkedHashSet<>(board);
        for (Data.Comp c : d.comps) {
            if (c.situ && !Prefs.situ && !Prefs.pins.contains(c.id)) continue; // 빌더 「비슷한 통계 조합」과 같은 규칙
            Set<String> cu = new LinkedHashSet<>(Arrays.asList(c.units));
            int ov = 0;
            for (String u : cu) if (mine.contains(u)) ov++;
            if (ov == 0) continue;
            Ref r = new Ref(); r.c = c; r.ov = ov; r.w = ov / (float) Math.max(cu.size(), mine.size());
            out.add(r);
        }
        Collections.sort(out, (a, b) -> a.ov != b.ov ? b.ov - a.ov : Float.compare(a.c.avg, b.c.avg));
        // 겹친 수가 2개 이상인 것만 (없으면 맨 위 1개), 최대 3개
        List<Ref> top = new ArrayList<>();
        for (Ref r : out) if (top.size() < 3 && (r.ov >= 2 || top.isEmpty())) top.add(r);
        return top;
    }

    /** 이 조합에서 그 증강의 근거 하나 (글자 + 점수 덜기) */
    private static final class Ev { String label; float bonus; }

    /** 조합 1개에서 증강 근거들 (통계 추천 → 프로 추천 → 영웅 증강) */
    private static List<Ev> evidence(Data.Comp c, String api) {
        List<Ev> l = new ArrayList<>();
        for (int i = 0; i < c.recAug.length; i++) if (api.equals(c.recAug[i])) {
            Ev e = new Ev(); String t = c.recAugTier[i] == null ? "" : c.recAugTier[i];
            e.label = "통계 추천 " + t; e.bonus = "S".equals(t) ? 2.0f : 1.2f; l.add(e); break;
        }
        Ev pro = null;
        if (c.pro != null) for (Data.Pro pr : c.pro) for (int t = 0; t < pr.tierAugs.length; t++) {
            if (!Arrays.asList(pr.tierAugs[t]).contains(api)) continue;
            float b = Math.max(0.3f, 1.6f - 0.5f * t);
            if (pro == null || b > pro.bonus) { pro = new Ev(); pro.bonus = b; pro.label = "프로 추천 " + (t < pr.tierLabel.length ? pr.tierLabel[t] : (t + 1) + "순위"); }
        }
        if (pro != null) l.add(pro);
        if (api.equals(c.heroAug)) { Ev e = new Ev(); e.label = "영웅 증강"; e.bonus = 1.5f; l.add(e); }
        return l;
    }

    /** 한 증강의 비교 결과 */
    private static final class Row {
        String api, tier; Data.AugStat st;
        List<String> comp = new ArrayList<>();   // 이 조합 근거 글자들
        float compBonus;                          // 이 조합 근거 점수 (클수록 좋음)
        float score;                              // 낮을수록 좋음
    }

    private Row row(String api, List<Ref> rs) {
        Row r = new Row();
        r.api = api; r.tier = tierOf(api); r.st = p.data.augStats.get(api);
        for (Ref rf : rs) {
            List<Ev> ev = evidence(rf.c, api);
            if (ev.isEmpty()) continue;
            float best = 0; int n = 0;
            for (Ev e : ev) { best = Math.max(best, e.bonus); n++; }
            float b = (best + 0.3f * (n - 1)) * rf.w;
            r.compBonus = Math.max(r.compBonus, b);
            StringBuilder sb = new StringBuilder();
            for (Ev e : ev) { if (sb.length() > 0) sb.append(" · "); sb.append(e.label); }
            r.comp.add(compId != null ? sb.toString() : rf.c.name + ": " + sb);
        }
        float s = tierRank(r.tier) > 4 ? 2.5f : tierRank(r.tier);
        if (r.st != null && r.st.n >= 100) s += (r.st.avg - 4.4f) * 3f; // 전체 평균 등수가 있으면 반영
        r.score = s - r.compBonus;
        return r;
    }

    private String tierOf(String api) {
        for (Data.AugTier t : p.data.augTiers) if (t.aug.equals(api)) return t.tier;
        Data.Aug a = p.data.augs.get(api);
        return a == null || a.tier == null ? "" : a.tier;
    }

    private static int tierRank(String t) { int i = "SABCD".indexOf(t == null || t.isEmpty() ? "?" : t.substring(0, 1)); return i < 0 ? 9 : i; }

    /** 2개 이상 담았을 때 점수가 가장 낮은(좋은) 줄, 같으면 -1 */
    private static int best(List<Row> rows) {
        if (rows.size() < 2) return -1;
        int bi = -1; float bv = Float.MAX_VALUE;
        for (int i = 0; i < rows.size(); i++) {
            float v = rows.get(i).score;
            if (v < bv - 1e-4f) { bv = v; bi = i; }
            else if (Math.abs(v - bv) <= 1e-4f) bi = -2;
        }
        return bi >= 0 ? bi : -1;
    }

    // ================= 화면 =================

    void render() {
        Data d = p.data;
        List<Ref> rs = refs();
        LinearLayout v = Ui.col(p.ctx);

        // 머리줄: ‹ 증강 비교 / 대상 … ✕
        LinearLayout h = p.header();
        h.addView(p.circleBtn("‹", x -> p.goBack()), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        LinearLayout nc = Ui.col(p.ctx);
        nc.addView(Ui.line(p.ctx, "증강 비교", 16, Ui.TX, true));
        String who = compId != null && !rs.isEmpty() ? rs.get(0).c.name : "빌더 판 (" + (board == null ? 0 : board.size()) + "명)";
        TextView sub = Ui.line(p.ctx, who + " · 아래에서 2~3개 눌러 담기", 11, Ui.TX2, false);
        sub.setPadding(0, Ui.dp(3), 0, 0);
        nc.addView(sub);
        h.addView(nc, Ui.lpw(0, -2, 1));
        h.addView(p.circleBtn("✕", x -> p.svc.closePanel()));
        v.addView(h);

        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = Ui.col(p.ctx);
        body.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        sv.addView(body);

        // 고른 조합 요약
        summary(body, rs);

        // 비교 표
        cmpBox = Ui.col(p.ctx);
        body.addView(cmpBox);

        // 증강 고르기: 등급·라운드 칩 + 검색칸 + 칩
        LinearLayout pc = p.card(body, "증강 고르기", "누르면 담기 · 다시 누르면 빼기 · 최대 3개");
        String[][] rar = {{"all", "전체 등급"}, {"silver", "실버"}, {"gold", "골드"}, {"prismatic", "프리즘"}};
        String[][] rnd = {{"all", "전체 라운드"}, {"2-1", "2-1"}, {"3-2", "3-2"}, {"4-2", "4-2"}};
        LinearLayout f1 = p.chipRow(rar, rarity, i -> rarity = rar[i][0]);
        View sep = new View(p.ctx); sep.setBackgroundColor(Ui.LN);
        f1.addView(sep, Ui.margins(Ui.lp(Math.max(1, Ui.dp(1)), Ui.dp(18)), 3, 0, 8, 0));
        LinearLayout r2 = p.chipRow(rnd, round, i -> round = rnd[i][0]);
        while (r2.getChildCount() > 0) { View c = r2.getChildAt(0); r2.removeViewAt(0); f1.addView(c); }
        pc.addView(p.hscroll(f1));
        pc.addView(p.nameFilter("증강 이름 검색 (초성 가능)"), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        Widgets.Flow grid = new Widgets.Flow(p.ctx, 5, 5);
        pc.addView(grid, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
        TextView empty = p.note("조건에 맞는 증강이 없습니다.");
        pc.addView(empty);
        p.tierRefresh = () -> drawGrid(grid, empty, rs);
        p.tierRefresh.run();

        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
        drawCompare(rs);
        if (d.augs.isEmpty()) empty.setText("이 데이터에는 증강이 없습니다.");
    }

    /** 위 요약: 조합 1개면 티어·이름·유닛·통계, 빌더면 판 유닛 + 참고한 통계 조합 */
    private void summary(LinearLayout body, List<Ref> rs) {
        Data d = p.data;
        if (compId != null && !rs.isEmpty()) {
            Data.Comp c = rs.get(0).c;
            LinearLayout cd = p.card(body, null, null);
            LinearLayout t = Ui.row(p.ctx);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.addView(Ui.badge(p.ctx, c.tier));
            t.addView(Ui.line(p.ctx, "  " + c.name, 14, Ui.TX, true), Ui.lpw(0, -2, 1));
            cd.addView(t);
            Widgets.IconRow ur = Widgets.units(p.ctx, d, c.units, 26, false, new java.util.HashSet<>(Arrays.asList(c.stars)), null, null);
            ur.tap = p.nav();
            cd.addView(p.hscroll(ur), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
            TextView st = Ui.line(p.ctx, "평균 " + Ui.f2(c.avg) + " · " + String.format(Locale.ROOT, "%,d", c.n) + "판 · 승률 " + Ui.pct(c.win) + " · 순방 " + Ui.pct0(c.top4), 11.5f, Ui.TX2, false);
            st.setPadding(0, Ui.dp(5), 0, 0);
            cd.addView(st);
            return;
        }
        LinearLayout cd = p.card(body, "빌더 판", "가장 많이 겹치는 통계 조합의 증강 자료를 씀");
        Widgets.IconRow ur = Widgets.units(p.ctx, d, board.toArray(new String[0]), 24, false, null, null, null);
        ur.tap = p.nav();
        cd.addView(p.hscroll(ur));
        if (rs.isEmpty()) { cd.addView(p.note("담은 챔피언이 들어간 통계 조합이 없어 전체 증강 자료로만 비교합니다.")); return; }
        Set<String> mine = new LinkedHashSet<>(board);
        for (Ref r : rs) {
            LinearLayout rr = Ui.row(p.ctx);
            rr.setGravity(Gravity.CENTER_VERTICAL);
            rr.setPadding(0, Ui.dp(6), 0, 0);
            rr.addView(Ui.badge(p.ctx, r.c.tier));
            rr.addView(Ui.line(p.ctx, "  " + r.c.name, 12.5f, Ui.TX, true), Ui.lpw(0, -2, 1));
            rr.addView(Ui.line(p.ctx, "겹침 " + r.ov + "명 · 평균 " + Ui.f2(r.c.avg), 11, Ui.TX2, false));
            rr.setOnClickListener(x -> p.openComp(r.c.id));
            cd.addView(rr);
        }
    }

    /** 담은 증강 비교 표 (검색칸·스크롤은 그대로 두고 이 칸만 다시 그림) */
    private void drawCompare(List<Ref> rs) {
        if (cmpBox == null) return;
        cmpBox.removeAllViews();
        Data d = p.data;
        LinearLayout cd = p.card(cmpBox, "비교", picked.isEmpty() ? null : "가장 좋은 것에 「추천」 · 누르면 설명");
        if (picked.isEmpty()) { cd.addView(p.note("아래에서 증강을 2~3개 누르면 이 조합 기준으로 비교합니다.")); return; }
        List<Row> rows = new ArrayList<>();
        for (String a : picked) rows.add(row(a, rs));
        int bi = best(rows);
        for (int i = 0; i < rows.size(); i++) cd.addView(rowView(rows.get(i), i == bi), Ui.margins(Ui.lp(-1, -2), 0, i == 0 ? 2 : 6, 0, 0));
        // 기준 안내
        boolean anyStat = false;
        for (Row r : rows) if (r.st != null) anyStat = true;
        String basis = "이 조합 근거 = 통계 사이트·프로 추천 등급 (조합별 증강 평균 등수는 원본 자료에 없음)"
                + (anyStat ? " · 전체 = " + Data.rankName(d.augStatRank) + " 최근 " + d.augStatDays + "일 증강 통계" : " · 전체 = 전문가 티어");
        TextView b = Ui.text(p.ctx, basis, 10.5f, Ui.TX3, false);
        b.setPadding(Ui.dp(2), Ui.dp(8), 0, 0);
        cd.addView(b);
    }

    private View rowView(Row r, boolean best) {
        Data.Aug da = p.data.augs.get(r.api);
        String name = da == null ? r.api : da.name;
        LinearLayout c = Ui.col(p.ctx);
        c.setPadding(Ui.dp(8), Ui.dp(7), Ui.dp(6), Ui.dp(8));
        c.setBackground(best ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 10) : Ui.round(Ui.BG2, 10));
        boolean noComp = r.comp.isEmpty();
        // 1줄: 아이콘 · 이름 · 티어 · 추천 · ✕
        LinearLayout r1 = Ui.row(p.ctx);
        r1.setGravity(Gravity.CENTER_VERTICAL);
        Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 28, false);
        Widgets.IconRow.E en = new Widgets.IconRow.E();
        en.b = p.augIcon(r.api); en.label = name; en.border = Panel.rarityColor(da == null ? "" : da.rarity);
        ic.es.add(en);
        r1.addView(ic);
        TextView nm = Ui.line(p.ctx, " " + name, 13, Ui.TX, true);
        r1.addView(nm, Ui.lpw(0, -2, 1));
        if (best) r1.addView(Ui.tag(p.ctx, "추천", Ui.GOOD), Ui.margins(Ui.lp(-2, -2), 4, 0, 0, 0));
        if (!r.tier.isEmpty()) r1.addView(Ui.tag(p.ctx, r.tier, Ui.tierColor(r.tier)), Ui.margins(Ui.lp(-2, -2), 4, 0, 0, 0));
        TextView x = Ui.line(p.ctx, "✕", 12, Ui.TX3, false);
        x.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(3), Ui.dp(2));
        x.setOnClickListener(v -> { picked.remove(r.api); refresh(); });
        r1.addView(x);
        c.addView(r1);
        // 2줄: 이 조합
        if (noComp) {
            c.addView(kv("이 조합", "자료 없음 (추천 목록에 없음)", Ui.TX3));
        } else for (String s : r.comp) c.addView(kv("이 조합", s, Ui.AC));
        // 3줄: 전체 — 평균 등수·판 수·전체 평균(4.5) 대비, 없으면 티어만
        if (r.st != null) {
            float diff = r.st.avg - 4.5f;
            String ds = (diff <= 0 ? "−" : "+") + Ui.f2(Math.abs(diff));
            c.addView(kv("전체", "평균 " + Ui.f2(r.st.avg) + " · " + String.format(Locale.ROOT, "%,d", r.st.n) + "판 · 평균 4.50 대비 " + ds,
                    r.st.n < 100 ? Ui.TX3 : Ui.avgColor(r.st.avg)));
        } else c.addView(kv("전체", r.tier.isEmpty() ? "자료 없음" : "전문가 티어 " + r.tier + " (평균 등수 자료 없음)", Ui.TX2));
        if (noComp) c.setAlpha(0.6f); // 이 조합 자료가 없으면 흐리게
        c.setOnClickListener(v -> p.openAug(r.api));
        return c;
    }

    private View kv(String k, String val, int color) {
        LinearLayout r = Ui.row(p.ctx);
        r.setGravity(Gravity.TOP);
        r.setPadding(Ui.dp(2), Ui.dp(4), 0, 0);
        TextView kt = Ui.line(p.ctx, k, 10.5f, Ui.TX3, true);
        r.addView(kt, Ui.lp(Ui.dp(46), -2));
        r.addView(Ui.text(p.ctx, val, 11.5f, color, false), Ui.lpw(0, -2, 1));
        return r;
    }

    /** 증강 칩 격자: 이 조합 근거가 있는 것 먼저 → 티어 순. 담긴 것은 파란 테두리 (증강 탭 augChip 과 같은 모양) */
    private void drawGrid(Widgets.Flow grid, TextView empty, List<Ref> rs) {
        grid.removeAllViews();
        Data d = p.data;
        Map<String, Float> bonus = new HashMap<>();
        Map<String, String> tiers = new HashMap<>();
        Set<String> heroes = new LinkedHashSet<>();
        for (Ref r : rs) if (r.c.heroAug != null) heroes.add(r.c.heroAug);
        Map<String, String[]> rounds = new HashMap<>();
        for (Data.AugTier t : d.augTiers) rounds.put(t.aug, t.rounds);
        List<String> list = new ArrayList<>();
        for (Data.Aug a : d.augs.values()) {
            if (a.api.contains("HeroAugment") && !heroes.contains(a.api)) continue; // 영웅 증강은 이 조합 것만
            if (!"all".equals(rarity) && !rarity.equals(a.rarity)) continue;
            if (!"all".equals(round)) {
                String[] rd = rounds.get(a.api);
                if (rd == null || !Arrays.asList(rd).contains(round)) continue;
            }
            if (!p.nameMatch(a.name)) continue;
            list.add(a.api);
            tiers.put(a.api, tierOf(a.api));
            float b = 0;
            for (Ref r : rs) for (Ev e : evidence(r.c, a.api)) b = Math.max(b, e.bonus * r.w);
            bonus.put(a.api, b);
        }
        Collections.sort(list, (x, y) -> {
            int c = Float.compare(bonus.get(y), bonus.get(x));
            if (c != 0) return c;
            int t = tierRank(tiers.get(x)) - tierRank(tiers.get(y));
            if (t != 0) return t;
            return d.augs.get(x).name.compareTo(d.augs.get(y).name);
        });
        for (String api : list) {
            Data.Aug da = d.augs.get(api);
            boolean in = picked.contains(api);
            LinearLayout chip = Ui.row(p.ctx);
            int rc = Panel.rarityColor(da.rarity);
            chip.setBackground(in ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 7) : Ui.roundStroke((rc & 0x00FFFFFF) | 0x22000000, (rc & 0x00FFFFFF) | 0x99000000, 7));
            chip.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(8), Ui.dp(3));
            Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 26, false);
            Widgets.IconRow.E en = new Widgets.IconRow.E();
            en.b = p.augIcon(api); en.label = da.name; en.border = rc;
            ic.es.add(en);
            chip.addView(ic);
            chip.addView(Ui.line(p.ctx, " " + da.name, 12.5f, in ? Ui.AC : Ui.TX, in));
            String t = tiers.get(api);
            if (t != null && !t.isEmpty()) chip.addView(Ui.line(p.ctx, "  " + t, 11, Ui.tierColor(t), true));
            if (bonus.get(api) > 0) chip.addView(Ui.line(p.ctx, " ★", 11, Ui.AC, true)); // 이 조합 추천에 있음
            chip.setOnClickListener(x -> toggle(api));
            grid.addView(chip);
        }
        empty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void toggle(String api) {
        if (picked.contains(api)) picked.remove(api);
        else if (picked.size() >= 3) { p.toast("3개까지 비교합니다. 표의 ✕ 로 빼 주세요"); return; }
        else picked.add(api);
        refresh();
    }

    /** 비교 표 + 격자 테두리만 다시 그림 (검색칸·스크롤 그대로) */
    private void refresh() {
        drawCompare(refs());
        if (p.tierRefresh != null) p.tierRefresh.run();
    }
}
