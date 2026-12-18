package com.freeworld.tft;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * 시즌 전용 기능: 보상표 (세트 19 — 특성·기물별 무작위 보상). 위에서 표를 고르면 단계별 확률과 보상이 보임.
 * data.json 의 season.features 에 "rewards" 가 있고 표 자료가 있을 때만 탭이 보입니다.
 * 자료는 수집기가 tools/season/set19-rewards.json(손으로 관리)을 게임 데이터와 맞춰 넣습니다.
 * 랭크와 무관한 고정 자료라 랭크 선택의 영향을 받지 않습니다.
 */
final class RewardsFeature {
    static final String ID = "rewards";
    static final String LABEL = "보상표";

    private final Panel p;

    RewardsFeature(Panel p) { this.p = p; }

    /** 이번 데이터에서 보상표 탭을 보일지: 시즌 기능 목록에 있고 표 자료도 있을 때만 */
    static boolean available(Data d) { return d != null && d.hasFeature(ID) && d.rewardTables != null && d.rewardTables.length() > 0; }

    void renderList(LinearLayout v) {
        Data data = p.data;
        JSONArray tables = data.rewardTables;
        JSONObject cur = tables.optJSONObject(0);
        for (int i = 0; i < tables.length(); i++) if (tables.optJSONObject(i).optString("id").equals(Prefs.rewardTab)) cur = tables.optJSONObject(i);
        final String curId = cur.optString("id");

        // 표 고르기: 아이콘 + 이름 (넘치면 다음 줄로 — 한 줄 가로 밀기면 폭에 따라 뒤쪽 표가 잘려 안 보임)
        Widgets.Flow pick = new Widgets.Flow(p.ctx, 6, 6);
        pick.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(6));
        for (int i = 0; i < tables.length(); i++) {
            JSONObject t = tables.optJSONObject(i);
            String id = t.optString("id");
            boolean on = id.equals(curId);
            LinearLayout b = Ui.row(p.ctx);
            b.setGravity(Gravity.CENTER_VERTICAL);
            b.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(12), Ui.dp(5));
            b.setBackground(on ? Ui.round(Ui.AC_SOFT, 999) : Ui.round(Ui.BG2, 999));
            Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 24, false);
            JSONObject icn = t.optJSONObject("icon");
            if (icn != null && !icn.optString("t").isEmpty()) {
                Widgets.IconRow.E e = new Widgets.IconRow.E(); e.b = Icons.get('t', icn.optString("t")); ic.es.add(e);
            } else if (icn != null && !icn.optString("u").isEmpty()) ic.es.add(Widgets.unitEntry(data, icn.optString("u"), null, null, null));
            b.addView(ic);
            TextView n = Ui.line(p.ctx, t.optString("name"), 13, on ? Ui.AC : Ui.TX2, on);
            n.setPadding(Ui.dp(6), 0, 0, 0);
            b.addView(n);
            b.setOnClickListener(x -> { Prefs.rewardTab = id; p.render(); });
            pick.addView(b);
        }
        v.addView(pick);

        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = Ui.col(p.ctx);
        body.setPadding(Ui.dp(10), Ui.dp(2), Ui.dp(10), Ui.dp(14));
        sv.addView(body);
        JSONArray desc = cur.optJSONArray("desc");
        if (desc != null) for (int i = 0; i < desc.length(); i++) body.addView(p.note("· " + desc.optString(i)), Ui.margins(Ui.lp(-1, -2), 2, 0, 2, 2));
        JSONArray groups = cur.optJSONArray("groups");
        for (int g = 0; groups != null && g < groups.length(); g++) {
            JSONObject grp = groups.optJSONObject(g);
            TextView gt = Ui.line(p.ctx, grp.optString("title"), 13.5f, Ui.TX, true);
            gt.setPadding(Ui.dp(2), Ui.dp(12), 0, Ui.dp(6));
            body.addView(gt);
            JSONArray tiers = grp.optJSONArray("tiers");
            for (int k = 0; tiers != null && k < tiers.length(); k++) body.addView(tier(tiers.optJSONObject(k)), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        }
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
    }

    /** 보상표 한 단계: 왼쪽 단계 이름, 오른쪽 확률별 보상 */
    private View tier(JSONObject tier) {
        Data data = p.data;
        LinearLayout card = Ui.row(p.ctx);
        card.setPadding(Ui.dp(12), Ui.dp(9), Ui.dp(10), Ui.dp(9));
        card.setBackground(Ui.round(Ui.CARD, 10));
        LinearLayout left = Ui.col(p.ctx);
        left.addView(Ui.text(p.ctx, tier.optString("label"), 13.5f, Ui.MID, true));
        if (!tier.optString("sub").isEmpty()) left.addView(Ui.text(p.ctx, tier.optString("sub"), 11.5f, Ui.TX2, false));
        JSONArray cu = tier.optJSONArray("cu");
        if (cu != null) {
            Widgets.Flow f = new Widgets.Flow(p.ctx, 2, 2);
            for (int i = 0; i < cu.length(); i++) {
                Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 22, false);
                ic.es.add(Widgets.unitEntry(data, cu.optString(i), null, null, null));
                f.addView(ic);
            }
            left.addView(f, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
        }
        card.addView(left, new LinearLayout.LayoutParams(Ui.dp(p.widthDp >= 520 ? 150 : 108), -2));
        LinearLayout right = Ui.col(p.ctx);
        JSONArray rows = tier.optJSONArray("rows");
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            LinearLayout line = Ui.row(p.ctx);
            line.setGravity(Gravity.CENTER_VERTICAL);
            String head = row.has("p") ? pctLabel(row.optDouble("p")) : row.optString("label");
            if (!head.isEmpty()) {
                TextView h = Ui.line(p.ctx, head, 12, row.has("p") ? Ui.AC : Ui.TX2, true);
                h.setMinWidth(Ui.dp(row.has("p") ? 46 : 0));
                h.setPadding(0, 0, Ui.dp(6), 0);
                line.addView(h);
            }
            Widgets.Flow f = new Widgets.Flow(p.ctx, 5, 4);
            JSONArray r = row.optJSONArray("r");
            for (int j = 0; r != null && j < r.length(); j++) f.addView(chip(r.optJSONObject(j)));
            line.addView(f, Ui.lpw(0, -2, 1));
            right.addView(line, Ui.margins(Ui.lp(-1, -2), 0, i == 0 ? 0 : 4, 0, 0));
            if (!row.optString("note").isEmpty()) {
                TextView n = Ui.text(p.ctx, "※ " + row.optString("note"), 11, Ui.TX2, false);
                n.setPadding(Ui.dp(52), Ui.dp(2), 0, 0);
                right.addView(n);
            }
        }
        card.addView(right, Ui.lpw(0, -2, 1));
        return card;
    }

    private static String pctLabel(double v) {
        double x = v * 100;
        if (Math.abs(x - Math.round(x)) < 0.05) return Math.round(x) + "%";
        if (Math.abs(x - 33.3) < 0.1) return "33.3%";
        return String.format(Locale.ROOT, "%.1f%%", x);
    }

    /** 보상 한 칸: 아이콘 + 이름 (+ ×개수) */
    private View chip(JSONObject o) {
        Data data = p.data;
        LinearLayout c = Ui.row(p.ctx);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(8), Ui.dp(3));
        c.setBackground(Ui.round(Ui.BG2, 7));
        int n = o.optInt("n", 1);
        String name;
        if (o.has("g")) {
            name = o.optInt("g") + " 골드";
            TextView t = Ui.line(p.ctx, "● " + name, 12, Ui.MID, true);
            t.setPadding(Ui.dp(5), Ui.dp(2), 0, Ui.dp(2));
            c.addView(t);
            return c;
        }
        Widgets.IconRow ic = null;
        if (o.has("i")) {
            ic = new Widgets.IconRow(p.ctx, 22, false); ic.es.add(Widgets.itemEntry(data, o.optString("i"), null));
            name = p.itemName(o.optString("i"));
        } else if (o.has("u")) {
            ic = new Widgets.IconRow(p.ctx, 22, false); ic.es.add(Widgets.unitEntry(data, o.optString("u"), null, null, null));
            name = p.unitName(o.optString("u"));
        } else name = o.optString("t");
        if (ic != null) c.addView(ic);
        TextView t = Ui.line(p.ctx, name + (n > 1 ? " ×" + n : ""), 12, Ui.TX, false);
        t.setPadding(Ui.dp(ic == null ? 5 : 4), Ui.dp(2), 0, Ui.dp(2));
        c.addView(t);
        JSONArray of = o.optJSONArray("of");
        if (of != null) {
            Widgets.IconRow us = new Widgets.IconRow(p.ctx, 20, false);
            for (int i = 0; i < of.length(); i++) us.es.add(Widgets.unitEntry(data, of.optString(i), null, null, null));
            TextView ch = Ui.line(p.ctx, " 중", 11, Ui.TX2, false);
            c.addView(us, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
            c.addView(ch);
        }
        return c;
    }
}
