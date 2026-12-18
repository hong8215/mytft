package com.freeworld.tft;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 「정보」 탭: 레벨별 상점 확률, 기물 개수, 레벨업 경험치, 골드(라운드·이자·연승/연패), 증강 등급 확률, (있으면) 증강별 라운드 성적.
 * data.json 의 info 칸이 있을 때만 탭이 보입니다 (옛 데이터는 탭 없음).
 * 모양은 기존 화면 것을 그대로: 위 고르기 = 아이템 탭의 chipRow, 묶음 = 상세 화면의 card(제목 막대), 개수 = statStrip, 설명 = note.
 * 게임 고정 수치라 랭크 선택의 영향을 받지 않습니다.
 */
final class InfoFeature {
    static final String ID = "info";
    static final String LABEL = "정보";

    private final Panel p;

    InfoFeature(Panel p) { this.p = p; }

    static boolean available(Data d) {
        if (d == null || d.info == null) return false;
        for (String k : new String[]{"shop", "xp", "pool", "gold", "aug", "augRound"}) if (d.info.has(k)) return true;
        return false;
    }

    /** 위 고르기: 자료가 있는 묶음만 */
    private List<String[]> tabs(JSONObject in) {
        List<String[]> t = new ArrayList<>();
        if (in.has("shop") || in.has("pool")) t.add(new String[]{"shop", "상점 확률"});
        if (in.has("xp")) t.add(new String[]{"xp", "경험치"});
        if (in.has("gold")) t.add(new String[]{"gold", "골드"});
        if (in.has("aug")) t.add(new String[]{"aug", "증강 등급"});
        if (in.has("augRound")) t.add(new String[]{"augRound", "증강 라운드"});
        return t;
    }

    void renderList(LinearLayout v) {
        JSONObject in = p.data.info;
        List<String[]> ts = tabs(in);
        String cur = ts.get(0)[0];
        for (String[] t : ts) if (t[0].equals(Prefs.infoTab)) cur = t[0];
        final String[][] opts = ts.toArray(new String[0][]);

        LinearLayout top = Ui.col(p.ctx);
        top.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(4));
        top.addView(p.hscroll(p.chipRow(opts, cur, i -> Prefs.infoTab = opts[i][0])));
        TextView hint = Ui.line(p.ctx, "게임 고정 수치라 랭크 선택과 무관합니다", 11, Ui.TX3, false);
        hint.setPadding(Ui.dp(2), Ui.dp(6), 0, 0);
        if (!"augRound".equals(cur)) top.addView(hint);
        v.addView(top);

        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = Ui.col(p.ctx);
        body.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        sv.addView(body);
        switch (cur) {
            case "shop": shop(body, in); break;
            case "xp": xp(body, in); break;
            case "gold": gold(body, in); break;
            case "aug": aug(body, in); break;
            case "augRound": augRound(body, in); break;
        }
        JSONObject src = in.optJSONObject("src");
        String s = src == null ? "" : srcLine(src, cur);
        if (!s.isEmpty()) {
            TextView n = p.note("출처: " + s);
            n.setPadding(Ui.dp(4), Ui.dp(2), 0, 0);
            body.addView(n);
        }
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
    }

    private static String srcLine(JSONObject src, String cur) {
        String[] keys = "shop".equals(cur) ? new String[]{"shop", "pool"} : new String[]{cur};
        List<String> out = new ArrayList<>();
        for (String k : keys) { String x = src.optString(k); if (!x.isEmpty() && !out.contains(x)) out.add(x); }
        return String.join(" · ", out);
    }

    // ---------------- 표 (카드 안 행: 왼쪽 이름 칸, 오른쪽 숫자 정렬) ----------------

    /** 표 한 줄. first = 왼쪽 이름 칸, cells = 오른쪽 숫자 칸들 (colors 가 null 이면 TX) */
    private View tableRow(String first, String[] cells, int[] colors, boolean head) {
        LinearLayout r = Ui.row(p.ctx);
        r.setPadding(0, Ui.dp(head ? 0 : 5), 0, Ui.dp(head ? 6 : 5));
        TextView f = Ui.line(p.ctx, first, head ? 11 : 12.5f, head ? Ui.TX3 : Ui.TX2, !head);
        r.addView(f, Ui.lp(Ui.dp(first.length() > 4 ? 64 : 44), -2));
        for (int i = 0; i < cells.length; i++) {
            TextView t = Ui.line(p.ctx, cells[i], head ? 11 : 12.5f, colors != null ? colors[i] : (head ? Ui.TX3 : Ui.TX), !head || colors != null);
            t.setGravity(Gravity.END);
            r.addView(t, Ui.lpw(0, -2, 1));
        }
        return r;
    }

    private static String pct(double v) {
        double x = v * 100;
        if (Math.abs(x - Math.round(x)) < 0.05) return Math.round(x) + "%";
        return String.format(Locale.ROOT, "%.1f%%", x);
    }

    // ---------------- 상점 확률 · 기물 개수 ----------------

    private void shop(LinearLayout body, JSONObject in) {
        JSONArray shop = in.optJSONArray("shop");
        if (shop != null) {
            LinearLayout c = p.card(body, "레벨별 상점 확률", "코스트별 등장 확률");
            String[] head = new String[5];
            int[] hc = new int[5];
            for (int k = 0; k < 5; k++) { head[k] = (k + 1) + "코"; hc[k] = Ui.costColor(k + 1); }
            c.addView(tableRow("레벨", head, hc, true));
            for (int i = 0; i < shop.length(); i++) {
                JSONArray row = shop.optJSONArray(i);
                JSONArray o = row.optJSONArray(1);
                String[] cells = new String[5];
                int[] cc = new int[5];
                for (int k = 0; k < 5; k++) { double x = o.optDouble(k); cells[k] = pct(x); cc[k] = x > 0 ? Ui.TX : Ui.TX3; }
                if (i > 0) c.addView(Ui.divider(p.ctx));
                c.addView(tableRow("Lv " + row.optInt(0), cells, cc, false));
            }
        }
        JSONArray pool = in.optJSONArray("pool");
        if (pool != null) {
            LinearLayout c = p.card(body, "기물 개수", "한 챔피언당 공용 풀에 있는 수");
            String[][] cells = new String[pool.length()][];
            int[] colors = new int[pool.length()];
            for (int i = 0; i < pool.length(); i++) {
                JSONArray r = pool.optJSONArray(i);
                int cost = r.optInt(0), kinds = r.optInt(2);
                cells[i] = new String[]{String.valueOf(r.optInt(1)), cost + "코스트" + (kinds > 0 ? " · " + kinds + "종" : "")};
                colors[i] = Ui.costColor(cost);
            }
            c.addView(p.statStrip(cells, colors));
        }
    }

    // ---------------- 경험치 ----------------

    private void xp(LinearLayout body, JSONObject in) {
        JSONArray xp = in.optJSONArray("xp");
        LinearLayout c = p.card(body, "레벨업 경험치", "다음 레벨까지");
        c.addView(tableRow("레벨", new String[]{"필요", "누적"}, null, true));
        int sum = 0;
        for (int i = 0; i < xp.length(); i++) {
            JSONArray r = xp.optJSONArray(i);
            sum += r.optInt(1);
            if (i > 0) c.addView(Ui.divider(p.ctx));
            c.addView(tableRow("→ Lv " + r.optInt(0), new String[]{String.valueOf(r.optInt(1)), String.valueOf(sum)}, new int[]{Ui.TX, Ui.TX2}, false));
        }
        TextView n = p.note("누적 = 2레벨부터 그 레벨까지 필요한 경험치 합");
        n.setPadding(0, Ui.dp(6), 0, 0);
        c.addView(n);
    }

    // ---------------- 골드 ----------------

    private void gold(LinearLayout body, JSONObject in) {
        JSONObject g = in.optJSONObject("gold");
        goldCard(body, "라운드 기본 골드", "라운드", g.optJSONArray("round"));
        goldCard(body, "이자", "보유 골드", g.optJSONArray("interest"));
        goldCard(body, "연승·연패 골드", "연승/연패", g.optJSONArray("streak"));
    }

    private void goldCard(LinearLayout body, String title, String keyName, JSONArray rows) {
        if (rows == null || rows.length() == 0) return;
        LinearLayout c = p.card(body, title, null);
        c.addView(tableRow(keyName, new String[]{"골드"}, null, true));
        for (int i = 0; i < rows.length(); i++) {
            JSONArray r = rows.optJSONArray(i);
            int gv = r.optInt(1);
            if (i > 0) c.addView(Ui.divider(p.ctx));
            c.addView(tableRow(r.optString(0), new String[]{gv > 0 ? "+" + gv : "-"}, new int[]{gv > 0 ? Ui.MID : Ui.TX3}, false));
        }
    }

    // ---------------- 증강 등급 ----------------

    private static final String[] TIER_KEY = {"silver", "gold", "prismatic"};
    private static final String[] TIER_NAME = {"실버", "골드", "프리즘"};
    private static int tierIdx(char c) { return c == 'S' ? 0 : c == 'G' ? 1 : 2; }

    /** 보상표 「증강체 확률」 칸에서도 같은 카드를 보여 줌. 자료가 없으면 false */
    boolean augCards(LinearLayout body) {
        if (p.data.info == null || !p.data.info.has("aug")) return false;
        aug(body, p.data.info);
        return true;
    }

    private void aug(LinearLayout body, JSONObject in) {
        JSONArray rows = in.optJSONArray("aug");
        // 라운드별 등급 확률: 조합 확률을 라운드 칸마다 더함
        double[][] by = new double[3][3];
        for (int i = 0; i < rows.length(); i++) {
            JSONObject r = rows.optJSONObject(i);
            String t = r.optString("t");
            for (int s = 0; s < 3 && s < t.length(); s++) by[s][tierIdx(t.charAt(s))] += r.optDouble("p");
        }
        LinearLayout c = p.card(body, "라운드별 등급 확률", null);
        int[] hc = new int[3];
        for (int k = 0; k < 3; k++) hc[k] = Panel.rarityColor(TIER_KEY[k]);
        c.addView(tableRow("라운드", TIER_NAME, hc, true));
        String[] rd = {"2-1", "3-2", "4-2"};
        for (int s = 0; s < 3; s++) {
            String[] cells = new String[3];
            for (int k = 0; k < 3; k++) cells[k] = pct(by[s][k]);
            if (s > 0) c.addView(Ui.divider(p.ctx));
            c.addView(tableRow(rd[s], cells, null, false));
        }

        LinearLayout c2 = p.card(body, "등급 순서 조합", "2-1 → 3-2 → 4-2");
        double max = 0;
        for (int i = 0; i < rows.length(); i++) max = Math.max(max, rows.optJSONObject(i).optDouble("p"));
        for (int i = 0; i < rows.length(); i++) {
            JSONObject r = rows.optJSONObject(i);
            String t = r.optString("t");
            LinearLayout line = Ui.row(p.ctx);
            line.setPadding(0, Ui.dp(4), 0, Ui.dp(4));
            LinearLayout tags = Ui.row(p.ctx);
            for (int s = 0; s < 3 && s < t.length(); s++) {
                int k = tierIdx(t.charAt(s));
                tags.addView(Ui.tag(p.ctx, TIER_NAME[k], Panel.rarityColor(TIER_KEY[k])), Ui.margins(Ui.lp(Ui.dp(46), -2), 0, 0, 3, 0));
                ((TextView) tags.getChildAt(tags.getChildCount() - 1)).setGravity(Gravity.CENTER);
            }
            line.addView(tags);
            // 막대: 가장 흔한 조합을 꽉 찬 길이로
            LinearLayout track = Ui.row(p.ctx);
            View fill = new View(p.ctx);
            fill.setBackground(Ui.round(Ui.AC, 3));
            float w = (float) (max > 0 ? r.optDouble("p") / max : 0);
            track.addView(fill, Ui.lpw(0, Ui.dp(6), Math.max(0.001f, w)));
            track.addView(new View(p.ctx), Ui.lpw(0, Ui.dp(6), Math.max(0.001f, 1 - w)));
            line.addView(track, Ui.margins(Ui.lpw(0, -2, 1), 6, 0, 8, 0));
            TextView pv = Ui.line(p.ctx, pct(r.optDouble("p")), 12.5f, Ui.TX, true);
            pv.setGravity(Gravity.END);
            line.addView(pv, Ui.lp(Ui.dp(46), -2));
            c2.addView(line);
        }
    }

    // ---------------- 증강별 라운드 성적 ----------------

    private void augRound(LinearLayout body, JSONObject in) {
        JSONArray list = in.optJSONArray("augRound");
        TextView hint = p.note("증강을 고른 라운드별 평균 등수 · 전체 랭크 기준 (랭크 선택과 무관)");
        hint.setPadding(Ui.dp(4), 0, 0, Ui.dp(6));
        body.addView(hint);
        String[] rd = {"2-1", "3-2", "4-2"};
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            String api = o.optString("a");
            Data.Aug da = p.data.augs.get(api);
            LinearLayout r = Ui.row(p.ctx);
            r.setBackground(Ui.round(Ui.CARD, 10));
            r.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(8), Ui.dp(5));
            Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 30, false);
            Widgets.IconRow.E en = new Widgets.IconRow.E();
            en.b = p.augIcon(api); en.label = da == null ? api : da.name;
            if (da != null) en.border = Panel.rarityColor(da.rarity);
            ic.es.add(en);
            r.addView(ic);
            r.addView(Ui.line(p.ctx, da == null ? api : da.name, 13, Ui.TX, true), Ui.margins(Ui.lpw(0, -2, 1), 6, 0, 4, 0));
            JSONArray s = o.optJSONArray("s");
            for (int k = 0; k < 3; k++) {
                JSONArray x = s == null ? null : s.optJSONArray(k);
                if (x == null) r.addView(p.statMini("-", rd[k], Ui.TX3));
                else {
                    float avg = (float) x.optDouble(1);
                    r.addView(p.statMini(Ui.f2(avg), rd[k] + " · " + String.format(Locale.ROOT, "%,d", x.optInt(0)), Ui.avgColor(avg)));
                }
            }
            body.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 4));
        }
    }
}
