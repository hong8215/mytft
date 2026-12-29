package com.freeworld.tft;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * 아이템 탭 → 아이템 상세 (챔피언별로 이 아이템을 들었을 때의 성적), 증강 탭 → 증강 상세 (게임 자료의 설명 + 통계).
 * 모양은 유닛 화면(Panel.renderUnit)과 같은 도우미만 씀. 뒤로 가기는 다른 상세처럼 목록으로 돌아감 (목록 위치는 그대로)
 */
final class ItemAugFeature {
    static final String ITEM = "item", AUG = "aug";   // Prefs.screen 값

    private final Panel p;
    /** 지금 보는 아이템·증강 (메모리에만, 패널을 닫았다 열어도 유지) */
    static String itemPick, augPick;

    ItemAugFeature(Panel p) { this.p = p; }

    boolean hasItem() { return itemPick != null && p.data.items.containsKey(itemPick); }
    boolean hasAug() { return augPick != null && p.data.augs.containsKey(augPick); }

    // ================= 화면 쌓기 (아이템·증강·챔피언·조합 상세를 서로 오가고, 뒤로 가기는 쌓인 순서대로) =================

    /** 떠나온 화면 하나: 무엇을 보고 있었는지 + 스크롤 위치 */
    private static final class Snap {
        String screen, compId, tab, level, embPick, unitPick, itemPick, augPick; int boardPick;
        String mode;     // 떠날 때의 탭 (증강 상세 → 보상표 탭처럼 탭이 바뀌는 이동에서 뒤로 가면 원래 탭으로) (12-28 사용자)
        int scrollY = -1, listPos = -1, listTop;
        Object ranker;   // 순위 탭 상세: (사람, 판) — LeaderboardFeature.snapshot/restore
    }
    private static final List<Snap> stack = new ArrayList<>();

    /**
     * 상세에서 목록 화면의 탭으로 건너뛴 경우(증강 상세 「보상표 보기」) 그 탭 이름: 이 탭 목록에 있는 동안은 쌓인 것을 두고
     * 뒤로 가기로 떠나온 상세로 돌아감. 다른 탭을 누르면 예전처럼 비움 (12-28 사용자)
     */
    private static String listBack;

    /** 목록으로 돌아갔으면 쌓인 것을 비움 (Panel.render 에서 부름) */
    static void clearStack() { stack.clear(); listBack = null; RewardsFeature.backPages.clear(); }

    /** 목록 화면이지만 상세에서 건너뛰어 온 탭이라 쌓인 것을 지켜야 하는지 (12-28 사용자) */
    static boolean listBackHere() { return listBack != null && listBack.equals(Prefs.mode) && !stack.isEmpty(); }

    /** 증강 상세 → 그 증강의 보상표 (보상표 탭 · 증강 보상표 · 그 항목). 뒤로 가기 = 증강 상세 (12-28 사용자) */
    void openRewardPage(String pageId) {
        if (pageId == null || pageId.isEmpty()) return;
        push();
        RewardsFeature.backPages.clear();
        Prefs.mode = RewardsFeature.ID; Prefs.rewardSide = "augment"; Prefs.rewardTab = pageId; Prefs.screen = "list";
        listBack = RewardsFeature.ID;
        p.render();
    }

    /** 지금 화면을 쌓음 (다른 화면으로 가기 직전에) */
    void push() {
        Snap s = new Snap();
        s.screen = Prefs.screen; s.compId = Prefs.compId; s.tab = Prefs.tab; s.level = Prefs.level; s.embPick = Prefs.embPick;
        s.boardPick = Prefs.boardPick; s.unitPick = Prefs.unitPick; s.itemPick = itemPick; s.augPick = augPick;
        s.mode = Prefs.mode;
        s.ranker = LeaderboardFeature.snapshot();
        View sc = firstScroller(p.rootView());
        if (sc instanceof ScrollView) s.scrollY = sc.getScrollY();
        else if (sc instanceof ListView) {
            ListView lv = (ListView) sc;
            s.listPos = lv.getFirstVisiblePosition();
            View c0 = lv.getChildAt(0);
            s.listTop = c0 == null ? 0 : c0.getTop() - lv.getPaddingTop();
        }
        stack.add(s);
        if (stack.size() > 30) stack.remove(0); // 끝없이 오가도 메모리가 늘지 않게
    }

    /** 뒤로: 쌓인 화면으로 (없으면 목록). Panel 의 ‹ 버튼과 휴대폰 뒤로 가기가 같이 씀 */
    void goBack() {
        if (stack.isEmpty()) { Prefs.screen = "list"; p.render(); return; }
        Snap s = stack.remove(stack.size() - 1);
        Prefs.screen = s.screen; Prefs.compId = s.compId; Prefs.tab = s.tab; Prefs.level = s.level; Prefs.embPick = s.embPick;
        Prefs.boardPick = s.boardPick; Prefs.unitPick = s.unitPick; itemPick = s.itemPick; augPick = s.augPick;
        if (s.mode != null) Prefs.mode = s.mode; // 탭이 바뀌는 이동(보상표 보기)에서 돌아오면 원래 탭 (12-28 사용자)
        listBack = null;
        LeaderboardFeature.restore(s.ranker);
        p.render();
        // 조합 상세 「선택지」 탭은 왼쪽 목록이 스스로 위치를 지킴(keptScroll), 조합 목록은 Prefs.listPos 로 지킴
        if ("detail".equals(s.screen) && "options".equals(s.tab)) return;
        View sc = firstScroller(p.rootView());
        if (sc instanceof ScrollView && s.scrollY > 0) { int y = s.scrollY; sc.post(() -> sc.scrollTo(0, y)); }
        else if (sc instanceof ListView && s.listPos > 0) { ListView lv = (ListView) sc; int pos = s.listPos, top = s.listTop; lv.post(() -> { if (pos < lv.getCount()) lv.setSelectionFromTop(pos, top); }); }
    }

    /** 화면에서 가장 바깥의 세로 스크롤 (가로 스크롤 줄은 제외) */
    private static View firstScroller(View root) {
        if (root == null) return null;
        List<View> q = new ArrayList<>();
        q.add(root);
        for (int i = 0; i < q.size(); i++) {
            View v = q.get(i);
            if (v instanceof ScrollView || v instanceof ListView) return v;
            if (v instanceof android.view.ViewGroup) { android.view.ViewGroup g = (android.view.ViewGroup) v; for (int k = 0; k < g.getChildCount(); k++) q.add(g.getChildAt(k)); }
        }
        return null;
    }

    /** 지금 화면과 같은 것을 또 누르면 쌓지 않음 */
    private boolean same(String screen, String cur, String api) { return screen.equals(Prefs.screen) && api.equals(cur); }

    void openItem(String api) {
        if (api == null || !p.data.items.containsKey(api) || same(ITEM, itemPick, api)) return;
        push(); itemPick = api; Prefs.screen = ITEM; p.render();
    }

    void openAug(String api) {
        if (api == null || !p.data.augs.containsKey(api) || same(AUG, augPick, api)) return;
        push(); augPick = api; Prefs.screen = AUG; p.render();
    }

    void openUnit(String u) {
        if (u == null || !p.data.units.containsKey(u) || same("unit", Prefs.unitPick, u)) return;
        push(); Prefs.unitPick = u; Prefs.screen = "unit"; p.render();
    }

    /** 아이콘 줄(IconRow.tap)에 붙이는 공통 동작: 유닛 → 유닛 화면, 아이템 → 아이템 상세, 증강 → 증강 상세 */
    final Widgets.IconRow.Tap nav = (kind, api) -> {
        if (kind == 'u') openUnit(api);
        else if (kind == 'i') openItem(api);
        else if (kind == 'a') openAug(api);
    };

    private static String catName(String c) {
        switch (c == null ? "" : c) {
            case "craft": return "완성 아이템";
            case "radiant": return "찬란한 아이템";
            case "artifact": return "유물";
            case "emblem": return "상징";
            case "support": return "서포트";
            case "component": return "재료";
            default: return "기타";
        }
    }

    private static String rarityName(String r) {
        switch (r == null ? "" : r) {
            case "silver": return "실버";
            case "gold": return "골드";
            case "prismatic": return "프리즘";
            default: return "";
        }
    }

    /** 수집 기준 (예: 「에메랄드+ 최근 3일」) */
    static String basis(String rank, int days) {
        return Data.rankName(rank) + " 최근 " + days + "일";
    }

    /** 지금 고른 랭크·기간이 수집 기준과 같은지 */
    boolean sameBasis(String rank, int days) {
        String sel = p.data.multiRank() ? p.data.selLabel() : Data.rankName(p.data.rank);
        return sel.equals(Data.rankName(rank)) && p.data.days == days;
    }

    // ================= 아이템 상세 =================

    void renderItem() {
        Data d = p.data;
        String api = itemPick;
        Data.Item di = d.items.get(api);
        Data.ItemTier t = null;
        for (Data.ItemTier x : d.itemTiers) if (x.item.equals(api)) { t = x; break; }
        LinearLayout v = Ui.col(p.ctx);

        // 머리줄: ‹ 아이콘 이름 / 종류·등급 … ✕
        LinearLayout h = p.header();
        h.addView(p.circleBtn("‹", x -> goBack()), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 34, false);
        ic.es.add(Widgets.itemEntry(d, api, null));
        h.addView(ic);
        LinearLayout nc = Ui.col(p.ctx);
        nc.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
        nc.addView(Ui.line(p.ctx, di.name, 16, Ui.TX, true));
        StringBuilder sub = new StringBuilder(t == null ? "" : catName(t.cat)); // 재료는 아래 「재료」 카드에
        if (sub.length() > 0) {
            TextView tt = Ui.line(p.ctx, sub, 11, Ui.TX2, false);
            tt.setPadding(0, Ui.dp(3), 0, 0);
            nc.addView(tt);
        }
        h.addView(nc, Ui.lpw(0, -2, 1));
        if (t != null && !t.hidden) h.addView(Ui.badge(p.ctx, t.tier), Ui.margins(Ui.lp(Ui.dp(28), Ui.dp(28)), 0, 0, 8, 0));
        h.addView(p.circleBtn("✕", x -> p.svc.closePanel()));
        v.addView(h);

        LinearLayout b = p.bodyCol();
        // 전체 성적: 아이템 탭과 같은 숫자 (고른 랭크·기간을 따름)
        if (t != null) {
            b.addView(p.statStrip(new String[][]{{Ui.f2(t.avg), "평균 등수"}, {Ui.pct(t.win), "승률"}, {Ui.pct(t.top4), "순방률"}, {String.format(Locale.ROOT, "%,d", t.n), "판 수"}},
                    new int[]{Ui.avgColor(t.avg), Ui.TX, Ui.TX, Ui.TX}), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 2));
            String sel = d.multiRank() ? d.selLabel() : Data.rankName(d.rank);
            b.addView(p.note(sel + " 최근 " + d.days + "일 · 아이템 탭과 같은 기준"), Ui.margins(Ui.lp(-1, -2), 4, 0, 0, 8));
        }
        // 효과: 능력치 줄 + 설명 (게임 자료 원문)
        if (!di.stat.isEmpty() || !di.desc.isEmpty()) {
            LinearLayout ec = p.card(b, "효과", null);
            if (!di.stat.isEmpty()) {
                TextView st = Ui.text(p.ctx, di.stat, 12, Ui.TX, true);
                ec.addView(st, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, di.desc.isEmpty() ? 0 : 6));
            }
            if (!di.desc.isEmpty()) ec.addView(p.note(di.desc));
        }
        // 챔피언별 성적 (평균 등수 순)
        Data.ItemUnit[] us = d.itemUnits.get(api);
        String hint = us == null ? null : "누르면 챔피언 · " + basis(d.itemUnitsRank, d.itemUnitsDays);
        if (di.cp.length > 0) {
            // 재료: 누르면 그 재료의 상세
            LinearLayout rc = p.card(b, "재료", "누르면 그 아이템");
            Widgets.IconRow cr = new Widgets.IconRow(p.ctx, 28, true);
            for (String c : di.cp) cr.es.add(Widgets.itemEntry(d, c, null));
            cr.tap = nav;
            rc.addView(cr);
        }
        LinearLayout uc = p.card(b, "챔피언별 성적", hint);
        if (us == null || us.length == 0) {
            uc.addView(p.note(d.itemUnits.isEmpty() ? "챔피언별 성적이 이 데이터에 없습니다. 새 데이터를 받으면 보입니다." : "이 아이템을 20판 이상 든 챔피언이 없습니다."));
        } else {
            if (!sameBasis(d.itemUnitsRank, d.itemUnitsDays))
                uc.addView(p.note("챔피언별 성적은 고른 랭크·기간과 상관없이 " + basis(d.itemUnitsRank, d.itemUnitsDays) + " 기준입니다."), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
            uc.addView(p.note("등급: 이 챔피언이 이 아이템을 들면 평균 등수가 얼마나 좋아지는지 · 비중: 이 아이템을 든 판 중 이 챔피언"), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
            List<Data.ItemUnit> rows = new ArrayList<>(Arrays.asList(us));
            // 숫자 색: 조합 목록과 같은 규칙 — 이 아이템의 챔피언들 가운데 위 1/3 초록 · 중간 노랑 · 아래 1/3 빨강
            cuts = new float[3][];
            int n = rows.size();
            for (int k = 0; k < 3; k++) {
                float[] vs = new float[n];
                for (int i = 0; i < n; i++) { Data.ItemUnit x = rows.get(i); vs[i] = k == 0 ? x.share : k == 1 ? x.win : x.top4; }
                Arrays.sort(vs);
                cuts[k] = n < 3 ? null : new float[]{vs[n / 3], vs[(2 * n) / 3]};
            }
            // 정렬 칩: 평균 등수 · 등급 높은 순 · 판 수 — 누르면 아래 줄만 다시 (12-29 사용자)
            LinearLayout sortRow = Ui.row(p.ctx);
            LinearLayout list = Ui.col(p.ctx);
            List<TextView> chips = new ArrayList<>();
            for (String[] so : UNIT_SORTS) {
                TextView ch = Ui.chip(p.ctx, so[1], so[0].equals(unitSort));
                ch.setOnClickListener(x -> {
                    if (so[0].equals(unitSort)) return;
                    unitSort = so[0];
                    for (int i = 0; i < chips.size(); i++) Ui.chipStyle(chips.get(i), UNIT_SORTS[i][1], UNIT_SORTS[i][0].equals(unitSort));
                    fillUnitRows(list, rows);
                });
                chips.add(ch);
                sortRow.addView(ch, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
            }
            uc.addView(sortRow, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
            uc.addView(list, Ui.lp(-1, -2));
            fillUnitRows(list, rows);
        }
        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(b);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
    }

    private float[][] cuts = new float[3][];

    /** 챔피언별 성적 정렬 (앱을 켜 둔 동안 유지) (12-29 사용자) */
    static String unitSort = "avg";
    static final String[][] UNIT_SORTS = {{"avg", "평균 등수"}, {"tier", "등급 높은 순"}, {"n", "판 수"}};

    private static int tierRank(String t) { int i = t == null ? -1 : "SABCD".indexOf(t); return i < 0 ? 9 : i; }

    private void fillUnitRows(LinearLayout list, List<Data.ItemUnit> rows) {
        List<Data.ItemUnit> rs = new ArrayList<>(rows);
        if ("tier".equals(unitSort)) rs.sort((x, y) -> tierRank(x.tier) != tierRank(y.tier) ? Integer.compare(tierRank(x.tier), tierRank(y.tier)) : Float.compare(x.avg, y.avg));
        else if ("n".equals(unitSort)) rs.sort((x, y) -> Integer.compare(y.n, x.n));
        else rs.sort((x, y) -> Float.compare(x.avg, y.avg));
        list.removeAllViews();
        for (Data.ItemUnit u : rs) {
            if (!p.data.units.containsKey(u.unit)) continue;
            View ur = unitRow(u);
            ur.setOnClickListener(x -> openUnit(u.unit));
            list.addView(ur, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 5));
        }
    }

    private int statColor(int k, float v) {
        float[] cut = cuts[k];
        if (cut == null) return Ui.TX;
        return v >= cut[1] ? Ui.GOOD : v >= cut[0] ? Ui.OKAY : Ui.BAD;
    }

    /** 「이름 숫자」에서 숫자만 색·굵게 (조합 목록의 statPart 와 같은 모양) */
    private static void statPart(android.text.SpannableStringBuilder sb, String label, String num, int color) {
        sb.append(label);
        int st = sb.length();
        sb.append(num);
        sb.setSpan(new android.text.style.ForegroundColorSpan(color), st, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), st, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** 챔피언 한 줄: [등급] 아이콘 이름 / 판 수·비중 … 평균 등수 / 승률·순방률 / 등수 변화 */
    private View unitRow(Data.ItemUnit u) {
        LinearLayout r = Ui.row(p.ctx);
        r.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(6), Ui.dp(5));
        r.setBackground(Ui.round(Ui.BG2, 8));
        TextView bd = Ui.badge(p.ctx, u.tier);
        bd.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
        r.addView(bd);
        Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 32, false);
        ic.es.add(Widgets.unitEntry(p.data, u.unit, null, null, null));
        r.addView(ic, Ui.margins(Ui.lp(-2, -2), 6, 0, 8, 0));
        LinearLayout mid = Ui.col(p.ctx);
        mid.addView(Ui.line(p.ctx, p.unitName(u.unit), 13.5f, Ui.TX, true));
        android.text.SpannableStringBuilder sb1 = new android.text.SpannableStringBuilder(String.format(Locale.ROOT, "%,d판 · ", u.n));
        statPart(sb1, "비중 ", Ui.pct(u.share), statColor(0, u.share));
        TextView s1 = Ui.line(p.ctx, sb1, 10.5f, Ui.TX3, false);
        s1.setPadding(0, Ui.dp(2), 0, 0);
        mid.addView(s1);
        r.addView(mid, Ui.lpw(0, -2, 1));
        LinearLayout st = Ui.col(p.ctx);
        st.setGravity(Gravity.END);
        TextView a = Ui.line(p.ctx, Ui.f2(u.avg), 15, Ui.avgColor(u.avg), true);
        a.setGravity(Gravity.END);
        st.addView(a);
        android.text.SpannableStringBuilder sb2 = new android.text.SpannableStringBuilder();
        statPart(sb2, "승률 ", Ui.pct(u.win), statColor(1, u.win));
        sb2.append(" · ");
        statPart(sb2, "순방률 ", Ui.pct0(u.top4), statColor(2, u.top4));
        TextView s2 = Ui.line(p.ctx, sb2, 10.5f, Ui.TX2, false);
        s2.setGravity(Gravity.END);
        st.addView(s2);
        TextView s3 = Ui.line(p.ctx, "등수 변화 " + (u.delta > 0 ? "+" : "") + Ui.f2(u.delta), 10, Ui.TX3, false);
        s3.setGravity(Gravity.END);
        st.addView(s3);
        r.addView(st, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        return r;
    }

    // ================= 증강 상세 =================

    void renderAug() {
        Data d = p.data;
        String api = augPick;
        Data.Aug da = d.augs.get(api);
        Data.AugTier at = null;
        for (Data.AugTier x : d.augTiers) if (x.aug.equals(api)) { at = x; break; }
        LinearLayout v = Ui.col(p.ctx);

        // 머리줄: ‹ 아이콘 이름 / 등급·라운드·유형 [티어] ✕
        LinearLayout h = p.header();
        h.addView(p.circleBtn("‹", x -> goBack()), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 34, false);
        Widgets.IconRow.E en = new Widgets.IconRow.E();
        en.b = p.augIcon(api); en.label = da.name; en.border = Panel.rarityColor(da.rarity);
        ic.es.add(en);
        h.addView(ic);
        LinearLayout nc = Ui.col(p.ctx);
        nc.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
        nc.addView(Ui.line(p.ctx, da.name, 16, Ui.TX, true));
        StringBuilder sub = new StringBuilder(rarityName(da.rarity));
        if (at != null) {
            if (at.rounds.length > 0) sub.append(sub.length() > 0 ? " · " : "").append(String.join("/", at.rounds));
            for (String tg : at.tags) sub.append(sub.length() > 0 ? " · " : "").append(Panel.tagName(tg));
        }
        if (sub.length() > 0) {
            TextView tt = Ui.line(p.ctx, sub, 11, Ui.TX2, false);
            tt.setPadding(0, Ui.dp(3), 0, 0);
            nc.addView(tt);
        }
        h.addView(nc, Ui.lpw(0, -2, 1));
        String tier = at != null ? at.tier : da.tier;
        if (tier != null && !tier.isEmpty()) h.addView(Ui.badge(p.ctx, tier), Ui.margins(Ui.lp(Ui.dp(28), Ui.dp(28)), 0, 0, 8, 0));
        h.addView(p.circleBtn("✕", x -> p.svc.closePanel()));
        v.addView(h);

        LinearLayout b = p.bodyCol();
        // 통계 (있을 때만). 원본이 오류를 내 못 받은 데이터면 설명만
        Data.AugStat s = d.augStats.get(api);
        if (s != null) {
            b.addView(p.statStrip(new String[][]{{Ui.f2(s.avg), "평균 등수"}, {Ui.pct(s.win), "승률"}, {Ui.pct(s.top4), "순방률"}, {Ui.pct(s.pick), "선택률"}},
                    new int[]{Ui.avgColor(s.avg), Ui.TX, Ui.TX, Ui.TX}), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 2));
            StringBuilder pk = new StringBuilder(basis(d.augStatRank, d.augStatDays) + String.format(Locale.ROOT, " · %,d판", s.n));
            String[] nth = {"첫 증강", "둘째 증강", "셋째 증강"};
            for (int i = 0; i < s.picks.length && i < 3; i++) if (s.picks[i] > 0) pk.append(" · ").append(nth[i]).append(' ').append(Ui.f2(s.picks[i]));
            b.addView(p.note(pk.toString()), Ui.margins(Ui.lp(-1, -2), 4, 0, 0, 8));
        }
        LinearLayout dc = p.card(b, "설명", at != null ? "티어는 전문가 티어표" : null);
        dc.addView(p.note(da.desc.isEmpty() ? "이 데이터에는 설명이 없습니다. 새 데이터를 받으면 보입니다." : da.desc));
        if (s == null) dc.addView(p.note("증강 통계(평균 등수 등)는 지금 받지 못해 설명만 보여 줍니다."), Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
        // 이 증강의 보상표가 있으면(보상표 · 증강 보상표 항목 중 아이콘이 이 증강) 바로 가기 단추 (12-28 사용자)
        String rp = RewardsFeature.augPageId(d, api);
        if (rp != null) {
            TextView go = Ui.button(p.ctx, "보상표 보기");
            go.setOnClickListener(x -> openRewardPage(rp));
            dc.addView(go, Ui.margins(Ui.lp(-2, -2), 0, 8, 0, 0));
        }

        // 프로가 이 증강을 등급표에 넣은 덱 (조합 상세 「프로 증강 & 팁」과 같은 자료)
        List<Data.Comp> cs = new ArrayList<>();
        List<String> lbl = new ArrayList<>();
        for (Data.Comp c : d.comps) {
            String best = null;
            for (Data.Pro pr : c.pro) for (int i = 0; i < pr.tierAugs.length; i++)
                if (Arrays.asList(pr.tierAugs[i]).contains(api) && (best == null || pr.tierLabel[i].compareTo(best) < 0)) best = pr.tierLabel[i];
            if (best != null) { cs.add(c); lbl.add(best); }
        }
        if (!cs.isEmpty()) {
            LinearLayout pc = p.card(b, "프로가 추천한 덱", cs.size() + "개 · 오른쪽 = 프로 등급 · 누르면 이동");
            for (int i = 0; i < cs.size(); i++) {
                Data.Comp c = cs.get(i);
                LinearLayout r = Ui.row(p.ctx);
                r.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(6));
                r.setBackground(Ui.round(Ui.BG2, 8));
                r.addView(Ui.badge(p.ctx, c.tier));
                LinearLayout mc = Ui.col(p.ctx);
                mc.setPadding(Ui.dp(8), 0, Ui.dp(6), 0);
                mc.addView(Ui.line(p.ctx, c.name, 13, Ui.TX, true));
                Widgets.IconRow ur = new Widgets.IconRow(p.ctx, 24, false);
                ur.oneLine = true;
                for (String x : c.units) ur.es.add(Widgets.unitEntry(d, x, new HashSet<>(Arrays.asList(c.stars)), null, null));
                mc.addView(ur, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
                r.addView(mc, Ui.lpw(0, -2, 1));
                LinearLayout st = Ui.col(p.ctx);
                st.setGravity(Gravity.END);
                TextView a1 = Ui.line(p.ctx, Ui.f2(c.avg), 15, Ui.avgColor(c.avg), true);
                a1.setGravity(Gravity.END);
                st.addView(a1);
                TextView a2 = Ui.line(p.ctx, "프로 " + lbl.get(i), 10.5f, Ui.tierColor(lbl.get(i)), true);
                a2.setGravity(Gravity.END);
                st.addView(a2);
                r.addView(st);
                r.setOnClickListener(x -> p.openComp(c.id));
                pc.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 5));
            }
        }
        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(b);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
    }
}
