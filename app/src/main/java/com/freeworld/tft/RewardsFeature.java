package com.freeworld.tft;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

/**
 * 시즌 전용 기능: 보상표 (특성·챔피언·조우자·증강별 무작위 보상).
 * data.json 의 season.features 에 "rewards" 가 있고 표 자료가 있을 때만 탭이 보입니다.
 * - 새 형식(rewards.pages): lolchess 보상표 그대로 — 시즌 보상표/증강 보상표 → 메뉴 묶음 → 항목 → 본문(제목·글·표)
 * - 옛 형식(rewards.tables): 손으로 관리하던 tools/season/set19-rewards.json — 지금처럼 단계별 카드
 * 모양은 기존 것을 그대로: 위 고르기 = 아이템 탭 chipRow, 항목 = 지금 보상표의 알약 버튼(Flow), 단계 = 지금 보상표 카드.
 * 랭크와 무관한 고정 자료라 랭크 선택의 영향을 받지 않습니다.
 */
final class RewardsFeature {
    static final String ID = "rewards";
    static final String LABEL = "보상표";

    private final Panel p;

    RewardsFeature(Panel p) { this.p = p; }

    /** 이번 데이터에서 보상표 탭을 보일지: 시즌 기능 목록에 있고 표 자료도 있을 때만 */
    static boolean available(Data d) { return d != null && d.hasFeature(ID) && (has(d.rewardPages) || has(d.rewardTables)); }

    private static boolean has(JSONArray a) { return a != null && a.length() > 0; }

    /** 설정 화면 「조합 수」 줄에 쓰는 표 개수 */
    static int count(Data d) { return has(d.rewardPages) ? d.rewardPages.length() : has(d.rewardTables) ? d.rewardTables.length() : 0; }

    void renderList(LinearLayout v) {
        if (has(p.data.rewardPages)) { renderPages(v); return; }
        renderTables(v);
    }

    // ================= 새 형식: lolchess 보상표 =================

    private static String sideName(String s) { return "augment".equals(s) ? "증강 보상표" : "시즌 보상표"; }

    private void renderPages(LinearLayout v) {
        JSONArray pages = p.data.rewardPages;
        // 쪽(시즌/증강) → 묶음 → 항목, 메뉴 순서 그대로
        Map<String, Map<String, List<JSONObject>>> sides = new LinkedHashMap<>();
        for (int i = 0; i < pages.length(); i++) {
            JSONObject pg = pages.optJSONObject(i);
            sides.computeIfAbsent(pg.optString("side", "season"), k -> new LinkedHashMap<>())
                    .computeIfAbsent(pg.optString("grp"), k -> new ArrayList<>()).add(pg);
        }
        if (!sides.containsKey(Prefs.rewardSide)) Prefs.rewardSide = sides.keySet().iterator().next();
        Map<String, List<JSONObject>> groups = sides.get(Prefs.rewardSide);
        JSONObject cur = null;
        for (List<JSONObject> l : groups.values()) for (JSONObject pg : l) {
            if (cur == null) cur = pg;
            if (pg.optString("id").equals(Prefs.rewardTab)) cur = pg;
        }
        final String curId = cur.optString("id");

        if (sides.size() > 1) {
            String[][] opts = new String[sides.size()][];
            int k = 0;
            for (String s : sides.keySet()) opts[k++] = new String[]{s, sideName(s)};
            LinearLayout top = Ui.col(p.ctx);
            top.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(4));
            top.addView(p.hscroll(p.chipRow(opts, Prefs.rewardSide, i -> { Prefs.rewardSide = opts[i][0]; Prefs.rewardTab = ""; })));
            v.addView(top);
        }

        // 메뉴: 원래 앱처럼 위에 고정된 가로 한 줄 (묶음 이름 + 항목 알약). 본문만 아래에서 스크롤 —
        // 내려가 있어도 다른 항목을 바로 누를 수 있고, 고른 항목은 파란 테두리로 늘 보임
        LinearLayout strip = Ui.row(p.ctx);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        View[] sel = new View[1];
        boolean firstGroup = true;
        for (Map.Entry<String, List<JSONObject>> e : groups.entrySet()) {
            TextView gt = Ui.line(p.ctx, e.getKey(), 11.5f, Ui.TX2, true);
            gt.setPadding(Ui.dp(firstGroup ? 0 : 8), 0, Ui.dp(6), 0);
            firstGroup = false;
            strip.addView(gt);
            for (JSONObject pg : e.getValue()) {
                boolean on = pg.optString("id").equals(curId);
                View pl = pill(pg.optString("id"), pg.optString("name"), pg.optJSONObject("icon"), on);
                if (on) sel[0] = pl;
                strip.addView(pl, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
            }
        }
        android.widget.HorizontalScrollView hs = p.hscroll(strip);
        hs.setHorizontalFadingEdgeEnabled(true); // 오른쪽에 더 있다는 것이 보이게
        hs.setFadingEdgeLength(Ui.dp(24));
        hs.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(6));
        hs.setClipToPadding(false);
        v.addView(hs);
        // 고른 항목이 화면 밖이면 보이는 곳으로 (왼쪽에 앞 항목 조금 남김)
        hs.post(() -> { if (sel[0] != null) hs.scrollTo(Math.max(0, sel[0].getLeft() - Ui.dp(60)), 0); });
        View divider = Ui.divider(p.ctx);
        v.addView(divider, Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(1))), 10, 0, 10, 0));

        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = Ui.col(p.ctx);
        body.setPadding(Ui.dp(10), Ui.dp(2), Ui.dp(10), Ui.dp(14));
        sv.addView(body);
        renderPage(cur, body);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
    }

    /** 항목 알약: 아이콘(있으면) + 이름 — 옛 보상표의 표 고르기 버튼과 같은 모양 */
    private View pill(String id, String name, JSONObject icn, boolean on) {
        Data data = p.data;
        LinearLayout b = Ui.row(p.ctx);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(Ui.dp(icn == null ? 12 : 8), Ui.dp(5), Ui.dp(12), Ui.dp(5));
        b.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 999) : Ui.roundStroke(Ui.BG2, Ui.BG2, 999)); // 고른 것은 「시즌 보상표」 칩처럼 파란 테두리(두께 같아 크기 그대로)
        TextView n = Ui.line(p.ctx, name, 13, on ? Ui.AC : Ui.TX2, on);
        if (icn != null) {
            // 아이콘은 그림 한 장을 글자 줄 높이 그대로: 아이콘 있는 알약과 글자만 있는 알약(해금 조건 등)의 높이가 같음
            // (IconRow 는 위아래 여백·별 자리를 더해 알약이 두꺼워져서 쓰지 않음)
            android.graphics.Bitmap bm = null;
            if (!icn.optString("t").isEmpty()) bm = Icons.get('t', icn.optString("t"));
            else if (!icn.optString("u").isEmpty()) bm = Icons.get('u', icn.optString("u"));
            else if (!icn.optString("a").isEmpty()) bm = p.augIcon(icn.optString("a"));
            if (bm != null) {
                android.widget.ImageView iv = new android.widget.ImageView(p.ctx);
                iv.setImageBitmap(bm);
                iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                iv.setClipToOutline(true);
                iv.setBackground(Ui.round(Ui.BG2, 4));
                int lh = n.getLineHeight();
                b.addView(iv, new LinearLayout.LayoutParams(lh, lh));
                n.setPadding(Ui.dp(6), 0, 0, 0);
            }
        }
        b.addView(n);
        b.setOnClickListener(x -> { Prefs.rewardTab = id; p.render(); });
        return b;
    }

    /** 한 항목의 본문 */
    private void renderPage(JSONObject pg, LinearLayout body) {
        if (pg.has("hand")) { // lolchess 를 못 받아 손 json 표로 대신한 항목
            handTable(pg.optJSONObject("hand"), body);
            body.addView(footer("손으로 정리한 표 (lolchess 를 못 받아 대신)"));
            return;
        }
        if ("aug".equals(pg.optString("info"))) { // 증강 등급 확률은 정보 탭 자료로
            if (!new InfoFeature(p).augCards(body)) body.addView(p.note("자료가 없습니다."));
            body.addView(footer("정보 탭 「증강 등급」과 같은 자료"));
            return;
        }
        if (pg.has("unlock")) { unlock(pg.optJSONArray("unlock"), body); body.addView(footer("lolchess")); return; }
        JSONArray bl = pg.optJSONArray("b");
        for (int i = 0; bl != null && i < bl.length(); i++) {
            JSONObject b = bl.optJSONObject(i);
            // 「제목 + 확률/보상 표」(하이퍼팝 5 열광, True Damage 30 블링 …) → 원래 보상표처럼 단계 카드 한 장
            JSONObject nx = i + 1 < bl.length() ? bl.optJSONObject(i + 1) : null;
            if (b.has("h") && nx != null && isPctTable(nx.optJSONObject("tb"))) {
                body.addView(stepCard(b.optString("t"), nx.optJSONObject("tb").optJSONArray("rows")), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
                i++;
                continue;
            }
            // 「목표 점수/보상」처럼 왼쪽이 단계인 2칸 표 → 줄마다 단계 카드
            if (b.has("tb") && isStepTable(b.optJSONObject("tb"))) {
                JSONArray rws = b.optJSONObject("tb").optJSONArray("rows");
                for (int k = 0; k < rws.length(); k++) {
                    JSONArray rw = rws.optJSONArray(k);
                    JSONArray one = new JSONArray().put(new JSONArray().put(new JSONArray()).put(rw.optJSONArray(1)));
                    body.addView(stepCard(cellText(rw.optJSONArray(0)), one), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
                }
                continue;
            }
            if (b.has("h")) {
                int h = b.optInt("h");
                TextView t = Ui.line(p.ctx, b.optString("t"), h <= 3 ? 13.5f : 12.5f, h <= 3 ? Ui.TX : Ui.TX2, true);
                t.setPadding(Ui.dp(2), Ui.dp(h <= 3 ? 12 : 8), 0, Ui.dp(h <= 3 ? 6 : 4));
                body.addView(t);
            } else if (b.has("p")) {
                if (b.has("li")) body.addView(liRow(b), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
                else body.addView(p.note(b.optString("p")), Ui.margins(Ui.lp(-1, -2), 2, 0, 2, 4));
            } else if (b.has("li")) body.addView(liRow(b), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
            else if (b.has("rw")) {
                LinearLayout card = Ui.row(p.ctx);
                card.setPadding(Ui.dp(12), Ui.dp(9), Ui.dp(10), Ui.dp(9));
                card.setBackground(Ui.round(Ui.CARD, 10));
                card.addView(parts(b.optJSONArray("rw"), false), Ui.lpw(0, -2, 1));
                body.addView(card, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
            } else if (b.has("tb")) body.addView(table(b.optJSONObject("tb")), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        }
        String up = pg.optString("up");
        body.addView(footer((up.isEmpty() ? "" : "최근 업데이트 " + up + " · ") + "lolchess"));
    }

    private static boolean isPctTable(JSONObject tb) {
        if (tb == null) return false;
        JSONArray h = tb.optJSONArray("head"), rows = tb.optJSONArray("rows");
        return h != null && h.length() == 2 && "확률".equals(h.optString(0)) && "보상".equals(h.optString(1)) && rows != null && rows.length() > 0;
    }

    private static boolean isStepTable(JSONObject tb) {
        if (tb == null) return false;
        JSONArray h = tb.optJSONArray("head"), rows = tb.optJSONArray("rows");
        if (h == null || h.length() != 2 || !"보상".equals(h.optString(1)) || "확률".equals(h.optString(0)) || rows == null || rows.length() == 0) return false;
        for (int k = 0; k < rows.length(); k++) {
            JSONArray rw = rows.optJSONArray(k);
            if (rw == null || rw.length() != 2 || cellText(rw.optJSONArray(0)).isEmpty() || cellText(rw.optJSONArray(0)).length() > 14) return false;
        }
        return true;
    }

    /** 원래 보상표 단계 카드: 왼쪽 단계 이름, 오른쪽 확률별 보상 (확률이 100% 한 줄뿐이면 확률 글은 뺌) */
    private View stepCard(String label, JSONArray rows) {
        LinearLayout card = Ui.row(p.ctx);
        card.setPadding(Ui.dp(12), Ui.dp(9), Ui.dp(10), Ui.dp(9));
        card.setBackground(Ui.round(Ui.CARD, 10));
        card.addView(Ui.text(p.ctx, label, 13.5f, Ui.MID, true), new LinearLayout.LayoutParams(Ui.dp(p.widthDp >= 520 ? 150 : 108), -2));
        LinearLayout right = Ui.col(p.ctx);
        boolean only = rows.length() == 1;
        for (int i = 0; i < rows.length(); i++) {
            JSONArray rw = rows.optJSONArray(i);
            String pct = cellText(rw.optJSONArray(0));
            LinearLayout line = groupLine(!only);
            if (!pct.isEmpty() && !(only && pct.equals("100%"))) line.addView(pctHead(pct, true));
            JSONArray rwd = rw.optJSONArray(rw.length() - 1);
            line.addView(rwd == null ? new View(p.ctx) : parts(rwd, false), Ui.lpw(0, -2, 1));
            right.addView(line, Ui.margins(Ui.lp(-1, -2), 0, i == 0 ? 0 : 6, 0, 0));
        }
        card.addView(right, Ui.lpw(0, -2, 1));
        return card;
    }

    private View footer(String s) {
        TextView n = p.note("출처: " + s);
        n.setPadding(Ui.dp(2), Ui.dp(8), 0, 0);
        return n;
    }

    /** 목록 항목 (시작 조우자 등): 값 태그 + 이름 + 설명 — 보상표 카드 모양 */
    private View liRow(JSONObject b) {
        LinearLayout card = Ui.col(p.ctx);
        card.setPadding(Ui.dp(12), Ui.dp(9), Ui.dp(10), Ui.dp(9));
        card.setBackground(Ui.round(Ui.CARD, 10));
        LinearLayout top = Ui.row(p.ctx);
        top.addView(Ui.text(p.ctx, b.optString("li"), 13.5f, Ui.TX, true), Ui.lpw(0, -2, 1));
        if (!b.optString("v").isEmpty()) top.addView(Ui.line(p.ctx, b.optString("v"), 12, Ui.AC, true));
        card.addView(top);
        if (!b.optString("p").isEmpty()) { TextView d = p.note(b.optString("p")); d.setPadding(0, Ui.dp(3), 0, 0); card.addView(d); }
        return card;
    }

    /** 보상 칸 조각들: 보상은 칩, 사이 글자(「OR」 등)는 글자 그대로 */
    private View parts(JSONArray a, boolean end) {
        Widgets.Flow f = new Widgets.Flow(p.ctx, 5, 4);
        if (a == null) return f;
        if (a.length() == 1 && a.optJSONObject(0).has("s")) { // 글자 하나뿐인 칸 (숫자 등)
            TextView t = Ui.text(p.ctx, a.optJSONObject(0).optString("s"), 12.5f, Ui.TX, false);
            if (end) t.setGravity(Gravity.END);
            return t;
        }
        for (int j = 0; j < a.length(); j++) {
            JSONObject o = a.optJSONObject(j);
            if (o.has("s")) { TextView t = Ui.line(p.ctx, o.optString("s"), 12, Ui.TX2, false); t.setPadding(0, Ui.dp(4), 0, 0); f.addView(t); }
            else f.addView(chip(o));
        }
        return f;
    }

    /** 표: 「확률 | 보상」 두 칸이면 지금 보상표의 단계 카드 줄 모양, 그 밖은 머리줄 + 칸 (넓으면 가로로 밀기) */
    private View table(JSONObject tb) {
        JSONArray head = tb.optJSONArray("head"), rows = tb.optJSONArray("rows");
        int n = head == null ? 0 : head.length();
        for (int i = 0; rows != null && i < rows.length(); i++) n = Math.max(n, rows.optJSONArray(i).length());
        LinearLayout card = Ui.col(p.ctx);
        card.setPadding(Ui.dp(12), Ui.dp(9), Ui.dp(10), Ui.dp(9));
        card.setBackground(Ui.round(Ui.CARD, 10));
        boolean probTable = n == 2 && head != null && head.length() == 2 && "확률".equals(head.optString(0));
        if (probTable) {
            for (int i = 0; i < rows.length(); i++) {
                JSONArray r = rows.optJSONArray(i);
                LinearLayout line = Ui.row(p.ctx);
                line.setGravity(Gravity.CENTER_VERTICAL);
                TextView h = Ui.line(p.ctx, cellText(r.optJSONArray(0)), 12, Ui.AC, true);
                h.setMinWidth(Ui.dp(46));
                h.setPadding(0, 0, Ui.dp(6), 0);
                line.addView(h);
                line.addView(parts(r.optJSONArray(1), false), Ui.lpw(0, -2, 1));
                card.addView(line, Ui.margins(Ui.lp(-1, -2), 0, i == 0 ? 0 : 4, 0, 0));
            }
            return card;
        }
        View cards = noteCards(head, rows);
        if (cards != null) return cards;
        int avail = p.widthDp - 44;
        final int GAP = 12; // 칸 사이 간격(dp): 긴 조건 글과 보상이 붙어 보이지 않게 (예: 트위스티드 페이트 특수 패)
        int colW = Math.max(64, (avail - GAP * Math.max(0, n - 1)) / Math.max(1, n));
        boolean wide = colW * n + GAP * Math.max(0, n - 1) > avail;
        if (wide) colW = 72;
        LinearLayout grid = Ui.col(p.ctx);
        if (head != null && head.length() > 0) {
            LinearLayout hr = Ui.row(p.ctx);
            hr.setPadding(0, 0, 0, Ui.dp(6));
            for (int k = 0; k < n; k++) {
                TextView t = Ui.text(p.ctx, head.optString(k), 11, Ui.TX3, false);
                if (k > 0) t.setGravity(Gravity.END);
                hr.addView(t, Ui.margins(Ui.lp(Ui.dp(colW), -2), 0, 0, k < n - 1 ? GAP : 0, 0));
            }
            grid.addView(hr);
        }
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONArray r = rows.optJSONArray(i);
            if (i > 0) grid.addView(Ui.divider(p.ctx));
            LinearLayout line = Ui.row(p.ctx);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(0, Ui.dp(5), 0, Ui.dp(5));
            for (int k = 0; k < n; k++) {
                JSONArray c = r.optJSONArray(k);
                View cell;
                if (c == null) cell = new View(p.ctx); // 위 칸과 합친 칸
                else if (k == 0 && c.length() == 1 && c.optJSONObject(0).has("s")) cell = Ui.text(p.ctx, c.optJSONObject(0).optString("s"), 12.5f, Ui.TX2, true);
                else cell = parts(c, k > 0);
                line.addView(cell, Ui.margins(Ui.lp(Ui.dp(colW), -2), 0, 0, k < n - 1 ? GAP : 0, 0));
            }
            grid.addView(line);
        }
        if (wide) card.addView(p.hscroll(grid)); else card.addView(grid);
        return card;
    }

    /** 「이름 + 조건」 칸이 있는 표 (예: 트위스티드 페이트 특수 패) → 원래 보상표처럼 줄마다 카드:
     *  왼쪽 「1. 조커 한가득」 + 조건 글 + 조건에 나온 챔피언 초상화, 오른쪽 보상. 그런 표가 아니면 null */
    private View noteCards(JSONArray head, JSONArray rows) {
        if (rows == null || rows.length() == 0) return null;
        int nameCol = -1;
        JSONArray r0 = rows.optJSONArray(0);
        for (int k = 0; r0 != null && k < r0.length(); k++) {
            JSONArray c = r0.optJSONArray(k);
            if (c != null && c.length() == 1 && c.optJSONObject(0).has("d")) { nameCol = k; break; }
        }
        if (nameCol < 0) return null;
        LinearLayout out = Ui.col(p.ctx);
        for (int i = 0; i < rows.length(); i++) {
            JSONArray r = rows.optJSONArray(i);
            JSONArray nc = r.optJSONArray(nameCol);
            if (nc == null || nc.length() == 0) return null;
            JSONObject no = nc.optJSONObject(0);
            String pre = nameCol > 0 ? cellText(r.optJSONArray(0)) : "";
            String label = (pre.isEmpty() ? "" : pre + ". ") + no.optString("s");
            String cond = no.optString("d");
            JSONArray rw = r.optJSONArray(r.length() - 1);
            LinearLayout card = Ui.row(p.ctx);
            card.setPadding(Ui.dp(12), Ui.dp(9), Ui.dp(10), Ui.dp(9));
            card.setBackground(Ui.round(Ui.CARD, 10));
            LinearLayout left = Ui.col(p.ctx);
            left.addView(Ui.text(p.ctx, label, 13.5f, Ui.MID, true));
            if (!cond.isEmpty()) left.addView(Ui.text(p.ctx, cond, 11.5f, Ui.TX2, false));
            // 조건 글에 이름이 그대로 나온 챔피언만 초상화로 (긴 이름부터, 겹치는 이름은 한 번만)
            List<String> cu = condUnits(cond);
            if (!cu.isEmpty()) {
                Widgets.Flow f = new Widgets.Flow(p.ctx, 2, 2);
                for (String u : cu) {
                    Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 22, false);
                    ic.es.add(Widgets.unitEntry(p.data, u, null, null, null));
                    f.addView(ic);
                }
                left.addView(f, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
            }
            card.addView(left, new LinearLayout.LayoutParams(Ui.dp(p.widthDp >= 520 ? 150 : 108), -2));
            View right = rw == null ? new View(p.ctx) : parts(rw, false);
            card.addView(right, Ui.margins(Ui.lpw(0, -2, 1), 10, 0, 0, 0));
            out.addView(card, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, i == rows.length() - 1 ? 0 : 6));
        }
        return out;
    }

    private List<String> condUnits(String cond) {
        List<String> out = new ArrayList<>();
        if (cond.isEmpty()) return out;
        List<Data.Unit> us = new ArrayList<>(p.data.units.values());
        us.sort((a, b) -> b.name.length() - a.name.length());
        String rest = cond;
        Set<String> seen = new HashSet<>();
        for (Data.Unit u : us) {
            if (u.cost <= 0 || u.name.isEmpty() || seen.contains(u.name)) continue;
            int at = rest.indexOf(u.name);
            if (at < 0) continue;
            seen.add(u.name);
            out.add(u.api);
            rest = rest.substring(0, at) + " " + rest.substring(at + u.name.length());
        }
        // 조건 글에 나온 순서대로
        final String c0 = cond;
        out.sort((a, b) -> c0.indexOf(p.data.units.get(a).name) - c0.indexOf(p.data.units.get(b).name));
        return out;
    }

    private static String cellText(JSONArray c) {
        if (c == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < c.length(); i++) { JSONObject o = c.optJSONObject(i); String t = o.has("s") ? o.optString("s") : o.optString("t"); if (!t.isEmpty()) b.append(b.length() > 0 ? " " : "").append(t); }
        return b.toString();
    }

    /** 챔피언 해금 조건: 코스트 고르기 → 챔피언별 조건 */
    private void unlock(JSONArray list, LinearLayout body) {
        TreeSet<Integer> costs = new TreeSet<>();
        for (int i = 0; i < list.length(); i++) costs.add(list.optJSONObject(i).optInt("c"));
        if (!costs.contains(Prefs.rewardCost)) Prefs.rewardCost = costs.first();
        String[][] opts = new String[costs.size()][];
        int k = 0;
        for (int c : costs) opts[k++] = new String[]{String.valueOf(c), c + "코스트"};
        body.addView(p.hscroll(p.chipRow(opts, String.valueOf(Prefs.rewardCost), i -> Prefs.rewardCost = Integer.parseInt(opts[i][0]))), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        LinearLayout card = Ui.col(p.ctx);
        card.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(10), Ui.dp(6));
        card.setBackground(Ui.round(Ui.CARD, 10));
        boolean first = true;
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o.optInt("c") != Prefs.rewardCost) continue;
            if (!first) card.addView(Ui.divider(p.ctx));
            first = false;
            LinearLayout r = Ui.row(p.ctx);
            r.setGravity(Gravity.TOP);
            r.setPadding(0, Ui.dp(7), 0, Ui.dp(7));
            if (!o.optString("u").isEmpty()) {
                Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 32, false);
                ic.es.add(Widgets.unitEntry(p.data, o.optString("u"), null, null, null));
                r.addView(ic, Ui.margins(Ui.lp(-2, -2), 0, 0, 8, 0));
            }
            LinearLayout col = Ui.col(p.ctx);
            col.addView(Ui.line(p.ctx, o.optString("n"), 13.5f, Ui.costColor(o.optInt("c")), true));
            TextView d = p.note(o.optString("d"));
            d.setPadding(0, Ui.dp(2), 0, 0);
            col.addView(d);
            r.addView(col, Ui.lpw(0, -2, 1));
            card.addView(r);
        }
        body.addView(card);
    }

    // ================= 옛 형식: 손으로 관리하던 표 =================

    /** 손 json 표 하나 (설명 + 묶음별 단계 카드) */
    private void handTable(JSONObject cur, LinearLayout body) {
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
    }

    private void renderTables(LinearLayout v) {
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
            b.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 999) : Ui.roundStroke(Ui.BG2, Ui.BG2, 999)); // 고른 것은 「시즌 보상표」 칩처럼 파란 테두리(두께 같아 크기 그대로)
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
        handTable(cur, body);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
    }

    /** 확률 한 묶음 줄: 묶음이 여럿이면 옅은 상자로 나눠 어디서 어디까지가 한 보상인지 보이게 (12-22) */
    private LinearLayout groupLine(boolean boxed) {
        LinearLayout line = Ui.row(p.ctx);
        line.setGravity(Gravity.TOP);
        if (boxed) {
            line.setBackground(Ui.round(Ui.BG, 8)); // 카드보다 한 톤 어둡게 — 안의 칩은 그대로 보임
            line.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(6), Ui.dp(6));
        }
        return line;
    }

    /** 묶음 맨 위 왼쪽 확률 글 (보상 첫 줄 칩 높이에 맞춤) */
    private TextView pctHead(String s, boolean pct) {
        TextView h = Ui.line(p.ctx, s, 12, pct ? Ui.AC : Ui.TX2, true);
        h.setMinWidth(Ui.dp(pct ? 46 : 0));
        h.setPadding(0, Ui.dp(7), Ui.dp(6), 0);
        return h;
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
            LinearLayout line = groupLine(rows.length() > 1);
            String head = row.has("p") ? pctLabel(row.optDouble("p")) : row.optString("label");
            if (!head.isEmpty()) line.addView(pctHead(head, row.has("p")));
            Widgets.Flow f = new Widgets.Flow(p.ctx, 5, 4);
            JSONArray r = row.optJSONArray("r");
            for (int j = 0; r != null && j < r.length(); j++) f.addView(chip(r.optJSONObject(j)));
            line.addView(f, Ui.lpw(0, -2, 1));
            right.addView(line, Ui.margins(Ui.lp(-1, -2), 0, i == 0 ? 0 : 6, 0, 0));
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
            name = o.has("t") ? o.optString("t") : o.optInt("g") + " 골드";
            TextView t = Ui.line(p.ctx, "● " + name, 12, Ui.MID, true);
            t.setPadding(Ui.dp(5), Ui.dp(2), 0, Ui.dp(2));
            c.addView(t);
            return c;
        }
        Widgets.IconRow ic = null;
        if (o.has("i")) {
            ic = new Widgets.IconRow(p.ctx, 22, false); ic.es.add(Widgets.itemEntry(data, o.optString("i"), null));
            name = o.has("t") ? o.optString("t") : p.itemName(o.optString("i"));
        } else if (o.has("u")) {
            ic = new Widgets.IconRow(p.ctx, 22, false); ic.es.add(Widgets.unitEntry(data, o.optString("u"), null, null, null));
            name = o.has("t") ? o.optString("t") : p.unitName(o.optString("u"));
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
