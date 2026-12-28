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

    /**
     * 단계 카드 왼쪽 이름 칸 폭 (「1050 열광」·「125,000 블링」). 108·150dp → 72dp 로 줄여 오른쪽 아이콘 격자에 폭을 줌 (12-22).
     * 글자 크기 배율과 칸 폭(Ui.dp)이 같이 커져 「보통·크게·아주 크게」 모두 같은 비율: 가장 긴 낱말(「스테이지」 13.5sp 약 57dp)도 한 줄에 들어가고,
     * 「1,000,000 블링」처럼 긴 이름은 낱말 사이에서 두 줄로 내려감
     */
    private static final int STEP_MAX = 150; // 단계 이름 칸을 넓혀도 여기까지 (보상 격자 자리 남기기, 12-28 사용자)
    private static final int STEP_W = 62; // 12-22 오후: 72 → 62, 보상 이름 한 줄 자리

    /** 이번 데이터에서 보상표 탭을 보일지: 시즌 기능 목록에 있고 표 자료도 있을 때만 */
    static boolean available(Data d) { return d != null && d.hasFeature(ID) && (has(d.rewardPages) || has(d.rewardTables)); }

    private static boolean has(JSONArray a) { return a != null && a.length() > 0; }

    /** 증강 api 의 보상표 항목 id (증강 보상표 쪽 · 아이콘 a 가 그 증강). 없으면 null — 증강 상세 「보상표 보기」 (12-28 사용자) */
    static String augPageId(Data d, String api) {
        if (!available(d) || !has(d.rewardPages) || api == null) return null;
        for (int i = 0; i < d.rewardPages.length(); i++) {
            JSONObject pg = d.rewardPages.optJSONObject(i);
            if (pg == null || !"augment".equals(pg.optString("side"))) continue;
            JSONObject ic = pg.optJSONObject("icon");
            if (ic != null && api.equals(ic.optString("a")) && !pg.optString("id").isEmpty()) return pg.optString("id");
        }
        return null;
    }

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
        if ("augment".equals(Prefs.rewardSide)) groups = byRarity(groups);
        JSONObject cur = null;
        for (List<JSONObject> l : groups.values()) for (JSONObject pg : l) {
            if (cur == null) cur = pg;
            if (pg.optString("id").equals(Prefs.rewardTab)) cur = pg;
        }
        final String curId = cur.optString("id");
        shownPills.clear(); shownPages.clear(); shownId = curId; // 알약을 누르면 본문만 바꾸려고 적어 둠 (12-28 사용자)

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
                shownPills.put(pg.optString("id"), pl); shownPages.put(pg.optString("id"), pg);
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
        shownBody = body; shownSv = sv;
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
    }

    /** 지금 그린 보상표 화면: 알약(id → 칸) · 항목(id → 자료) · 고른 항목 · 본문 칸 (12-28 사용자) */
    private final Map<String, View> shownPills = new java.util.HashMap<>();
    private final Map<String, JSONObject> shownPages = new java.util.HashMap<>();
    private String shownId;
    private LinearLayout shownBody;
    private ScrollView shownSv;

    /**
     * 알약을 누름: 예전엔 패널 전체(머리줄·탭·알약 줄)를 다시 만듦 → 알약 두 개 모양만 바꾸고 본문만 다시 그림.
     * 그려 둔 화면이 아니면(다른 화면으로 갔다 옴 등) 예전처럼 전체 (12-28 사용자)
     */
    /** 증강 상세 「보상표 보기」로 온 뒤 알약으로 옮겨 다닌 항목들: 뒤로 가기 = 앞 항목, 다 돌아가면 증강 상세 (12-28 사용자) */
    static final java.util.ArrayList<String> backPages = new java.util.ArrayList<>();

    /** 뒤로 가기: 앞에 본 항목이 있으면 그리로 (Panel.back) */
    boolean backPage() {
        if (backPages.isEmpty() || !ItemAugFeature.listBackHere()) { backPages.clear(); return false; }
        showPage(backPages.remove(backPages.size() - 1), false);
        return true;
    }

    private void showPage(String id) { showPage(id, true); }

    private void showPage(String id, boolean record) {
        String prev = Prefs.rewardTab;
        if (record && ItemAugFeature.listBackHere() && prev != null && !prev.equals(id)) { backPages.add(prev); if (backPages.size() > 30) backPages.remove(0); }
        Prefs.rewardTab = id;
        JSONObject pg = shownPages.get(id);
        if (pg == null || shownBody == null || shownSv == null || !shownBody.isAttachedToWindow() || !RewardsFeature.ID.equals(Prefs.mode)) { p.render(); return; }
        if (id.equals(shownId)) return;
        pillStyle(shownPills.get(shownId), false);
        pillStyle(shownPills.get(id), true);
        shownId = id;
        shownBody.removeAllViews();
        renderPage(pg, shownBody);
        shownSv.scrollTo(0, 0); // 새로 그릴 때처럼 본문 맨 위부터
    }

    /** 알약 켜짐·꺼짐 모양만 (pill 과 같은 배경·글자색·굵기) (12-28 사용자) */
    private static void pillStyle(View pl, boolean on) {
        if (!(pl instanceof LinearLayout) || ((LinearLayout) pl).getChildCount() == 0) return;
        LinearLayout b = (LinearLayout) pl;
        b.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 999) : Ui.roundStroke(Ui.BG2, Ui.BG2, 999));
        View last = b.getChildAt(b.getChildCount() - 1);
        if (last instanceof TextView) {
            TextView n = (TextView) last;
            n.setTextColor(on ? Ui.AC : Ui.TX2);
            n.setTypeface(on ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT);
        }
    }

    /**
     * 증강 보상표: 실버 → 골드 → 프리즘 묶음으로 나누고 묶음 안은 가나다순 (12-28 사용자 「섞여서 보임」).
     * 등급을 모르는 항목(「증강체 확률」 등)은 맨 앞 묶음에 원래 순서대로
     */
    private Map<String, List<JSONObject>> byRarity(Map<String, List<JSONObject>> groups) {
        String[][] order = {{"silver", "실버"}, {"gold", "골드"}, {"prismatic", "프리즘"}};
        Map<String, List<JSONObject>> out = new LinkedHashMap<>();
        List<JSONObject> other = new ArrayList<>();
        Map<String, List<JSONObject>> by = new java.util.HashMap<>();
        for (List<JSONObject> l : groups.values()) for (JSONObject pg : l) {
            JSONObject ic = pg.optJSONObject("icon");
            Data.Aug a = ic == null ? null : p.data.augs.get(ic.optString("a"));
            String r = a == null || a.rarity == null ? "" : a.rarity;
            boolean known = false;
            for (String[] o : order) if (o[0].equals(r)) known = true;
            if (known) by.computeIfAbsent(r, k -> new ArrayList<>()).add(pg); else other.add(pg);
        }
        if (!other.isEmpty()) out.put("증강체", other);
        for (String[] o : order) {
            List<JSONObject> l = by.get(o[0]);
            if (l == null) continue;
            l.sort((x, y) -> ko.compare(x.optString("name"), y.optString("name")));
            out.put(o[1], l);
        }
        return out.isEmpty() ? groups : out;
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
        b.setOnClickListener(x -> showPage(id)); // 본문만 다시 (12-28 사용자)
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
                String st = b.optString("t");
                body.addView(stepCard(st, nx.optJSONObject("tb").optJSONArray("rows"), labelW(st)), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
                i++;
                continue;
            }
            // 「목표 점수/보상」처럼 왼쪽이 단계인 2칸 표 → 줄마다 단계 카드
            if (b.has("tb") && isStepTable(b.optJSONObject("tb"))) {
                JSONArray rws = b.optJSONObject("tb").optJSONArray("rows");
                int lw = stepW(rws); // 한 표 안의 카드들은 같은 칸 폭 — 보상 시작 줄이 맞게
                for (int k = 0; k < rws.length(); k++) {
                    JSONArray rw = rws.optJSONArray(k);
                    JSONArray one = new JSONArray().put(new JSONArray().put(new JSONArray()).put(rw.optJSONArray(1)));
                    body.addView(stepCard(cellText(rw.optJSONArray(0)), one, lw), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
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
                else if (loadingText(b.optString("p"))) continue; // 원본 화면이 불러오는 동안 띄우는 글(「특성과 챔피언을 불러오는 중입니다.」)은 본문이 아님 (12-28 사용자)
                else body.addView(p.note(b.optString("p")), Ui.margins(Ui.lp(-1, -2), 2, 0, 2, 4));
            } else if (b.has("li")) body.addView(liRow(b), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
            else if (b.has("rw")) {
                LinearLayout card = Ui.row(p.ctx);
                card.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(8), Ui.dp(9));
                card.setBackground(Ui.round(Ui.CARD, 10));
                card.addView(grid(b.optJSONArray("rw")), Ui.lpw(0, -2, 1));
                body.addView(card, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
            } else if (b.has("tb")) body.addView(table(b.optJSONObject("tb")), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        }
        String up = pg.optString("up");
        body.addView(footer((up.isEmpty() ? "" : "최근 업데이트 " + up + " · ") + "lolchess"));
    }

    /** 불러오는 중 안내 글인지 (짧은 한 줄이 「…불러오는 중입니다.」 / 「로딩 중…」 으로 끝남). 수집(tools/lolchess.mjs LOADING_RE)과 같은 기준 (12-28 사용자) */
    private static final java.util.regex.Pattern LOADING = java.util.regex.Pattern.compile("^.{0,30}(불러오는|읽어 ?오는|로딩)\\s*중(입니다)?\\s*[.…]*$");
    static boolean loadingText(String s) { return s != null && s.length() <= 40 && LOADING.matcher(s.trim()).matches(); }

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
    private View stepCard(String label, JSONArray rows) { return stepCard(label, rows, Ui.dp(STEP_W)); }

    /** 단계 이름 칸 폭: 표의 이름이 모두 62dp 에 들어가면 62dp, 아니면 가장 긴 이름이 한 줄로 들어가는 폭 (세라핀 「인디 → 떠오르는 별 | 보상」 한 줄, 12-28 사용자) */
    private int stepW(JSONArray rws) {
        TextView probe = stepLabel("", false);
        float mx = 0;
        for (int k = 0; rws != null && k < rws.length(); k++) {
            JSONArray rw = rws.optJSONArray(k);
            if (rw != null) mx = Math.max(mx, probe.getPaint().measureText(cellText(rw.optJSONArray(0))));
        }
        int need = (int) Math.ceil(mx) + Ui.dp(10); // 오른쪽 여백 4dp + 넉넉히
        return Math.min(Ui.dp(STEP_MAX), Math.max(Ui.dp(STEP_W), need));
    }

    /** 단계 이름 하나의 칸 폭 (「같은 코스트 3장」 처럼 62dp 에서 2~4줄로 꺾이던 이름도 한 줄로, 단 STEP_MAX 까지) */
    private int labelW(String label) {
        int need = (int) Math.ceil(stepLabel("", false).getPaint().measureText(label)) + Ui.dp(10);
        return Math.min(Ui.dp(STEP_MAX), Math.max(Ui.dp(STEP_W), need));
    }

    private View stepCard(String label, JSONArray rows, int leftW) {
        LinearLayout card = Ui.row(p.ctx);
        card.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(8), Ui.dp(9));
        card.setBackground(Ui.round(Ui.CARD, 10));
        card.setGravity(Gravity.TOP); // 단계 글자는 묶음 맨 위 (가운데에 뜨면 어느 보상과 짝인지 헷갈림)
        boolean only = rows.length() == 1;
        TextView sl = stepLabel(label, !only);
        // 넓힌 칸에 들어가면 한 줄 (STEP_MAX 를 넘는 아주 긴 이름만 꺾임)
        card.addView(sl, new LinearLayout.LayoutParams(leftW, -2));
        LinearLayout right = Ui.col(p.ctx);
        // 확률 칸 폭은 이 카드에서 가장 긴 글에 맞춤: 「31.6% (Base)」처럼 46dp 를 넘는 글이 있으면 줄마다 아이콘 시작점이 어긋났음 (12-28 사용자)
        List<String> heads = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) heads.add(cellText(rows.optJSONArray(i).optJSONArray(0)));
        int pw = pctW(heads);
        for (int i = 0; i < rows.length(); i++) {
            JSONArray rw = rows.optJSONArray(i);
            String pct = cellText(rw.optJSONArray(0));
            LinearLayout line = groupLine(!only);
            if (!pct.isEmpty() && !(only && pct.equals("100%"))) line.addView(pctHead(pct, true, pw));
            JSONArray rwd = rw.optJSONArray(rw.length() - 1);
            line.addView(rwd == null ? new View(p.ctx) : grid(rwd), Ui.lpw(0, -2, 1));
            right.addView(line, Ui.margins(Ui.lp(-1, -2), 0, i == 0 ? 0 : 6, 0, 0));
        }
        card.addView(right, Ui.lpw(0, -2, 1));
        return card;
    }

    /** 단계 이름: 첫 아이콘 줄과 같은 높이에서 세로 가운데 (묶음 칸이면 칸 안쪽 여백만큼 내림) */
    private TextView stepLabel(String label, boolean boxed) {
        TextView t = Ui.text(p.ctx, label, 13.5f, Ui.MID, true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinHeight(Ui.dp(ICON_ROW_H));
        t.setPadding(0, boxed ? Ui.dp(GROUP_PAD) : 0, Ui.dp(4), 0);
        return t;
    }

    private View footer(String s) {
        TextView n = p.note("출처: " + s);
        n.setPadding(Ui.dp(2), Ui.dp(8), 0, 0);
        return n;
    }

    /** 목록 항목 (시작 조우자 등): 값 태그 + 이름 + 설명 — 보상표 카드 모양 */
    private View liRow(JSONObject b) {
        LinearLayout card = Ui.col(p.ctx);
        card.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(8), Ui.dp(9));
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
        card.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(8), Ui.dp(9));
        card.setBackground(Ui.round(Ui.CARD, 10));
        boolean probTable = n == 2 && head != null && head.length() == 2 && "확률".equals(head.optString(0));
        if (probTable) {
            // 머리줄 오른쪽이 「보상」이 아니면(재결합 공연 「보상 10 가치」·「보상 16 가치」) 두 표를 가르는 글이 그것뿐 → 카드 맨 위 작은 제목으로 (12-28 사용자)
            String h1 = head.optString(1);
            if (!h1.isEmpty() && !"보상".equals(h1)) {
                TextView ht = Ui.line(p.ctx, h1, 11, Ui.TX3, true);
                ht.setPadding(0, 0, 0, Ui.dp(3));
                card.addView(ht);
            }
            List<String> heads = new ArrayList<>();
            for (int i = 0; i < rows.length(); i++) heads.add(cellText(rows.optJSONArray(i).optJSONArray(0)));
            int pw = pctW(heads); // 한 표 안 확률 칸 폭을 가장 긴 글에 맞춤 (12-28 사용자)
            for (int i = 0; i < rows.length(); i++) {
                JSONArray r = rows.optJSONArray(i);
                LinearLayout line = Ui.row(p.ctx);
                line.setGravity(Gravity.TOP);
                line.addView(pctHead(cellText(r.optJSONArray(0)), true, pw));
                line.addView(grid(r.optJSONArray(1)), Ui.lpw(0, -2, 1));
                card.addView(line, Ui.margins(Ui.lp(-1, -2), 0, i == 0 ? 0 : 4, 0, 0));
            }
            return card;
        }
        View cards = noteCards(head, rows);
        if (cards != null) return cards;
        int avail = p.widthDp - 44;
        final int GAP = 12; // 칸 사이 간격(dp): 긴 조건 글과 보상이 붙어 보이지 않게 (예: 트위스티드 페이트 특수 패)
        // 칸마다 정렬 하나로 (머리줄도 같게): 짧은 글(숫자·「2%」 등)만 있는 칸은 가운데, 긴 글이 있는 칸은 왼쪽 + 줄 위 맞춤
        // (예전엔 머리줄·글 칸은 오른쪽, 보상 칸은 왼쪽이라 「2%」와 「2」, 머리줄 「1 2 3」이 서로 다른 자리였음 — 12-22 고풍)
        boolean[] longCol = new boolean[n];
        boolean anyLong = false;
        for (int i = 0; rows != null && i < rows.length(); i++) for (int k = 1; k < n; k++) {
            JSONArray c = rows.optJSONArray(i).optJSONArray(k);
            if (c == null) continue;
            boolean textOnly = true;
            for (int j = 0; j < c.length(); j++) if (!c.optJSONObject(j).has("s")) textOnly = false;
            if (!textOnly || cellText(c).length() > 8) { longCol[k] = true; anyLong = true; }
        }
        int colW = Math.max(64, (avail - GAP * Math.max(0, n - 1)) / Math.max(1, n));
        boolean wide = colW * n + GAP * Math.max(0, n - 1) > avail;
        if (wide) colW = 72;
        // 「이름 | 긴 설명」 두 칸 표(예: 두루마리 | 효과): 이름 칸 104dp, 나머지는 설명
        boolean nameDesc = !wide && n == 2 && longCol[1];
        // 칸마다 가장 넓은 보상 칩 폭(px): 칩은 한 줄이라 칸이 좁으면 「2코스트 챔…」·「무작위 조합 아…」처럼 잘림
        // (챔피언 공중 보급·예상된 예상 밖의 결과·치트 코드·트위스티드 페이트 특수 패) → 그 칸만 칩 폭까지 넓히고, 넘치면 가로로 밀기 (12-28 사용자)
        int[] need = new int[n];
        for (int i = 0; rows != null && i < rows.length(); i++) for (int k = 0; k < n; k++) {
            JSONArray c = rows.optJSONArray(i).optJSONArray(k);
            if (c == null || (c.length() == 1 && c.optJSONObject(0).has("s"))) continue; // 글자 칸은 줄바꿈되니 그대로
            for (int j = 0; j < c.length(); j++) {
                JSONObject o = c.optJSONObject(j);
                View pv = o.has("s") ? Ui.line(p.ctx, o.optString("s"), 12, Ui.TX2, false) : chip(o);
                pv.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                need[k] = Math.max(need[k], pv.getMeasuredWidth());
            }
        }
        int availPx = Ui.dp(avail), gapPx = Ui.dp(GAP);
        int nameW = Math.max(Ui.dp(104), need[0]);
        if (nameDesc && nameW + gapPx + need[1] > availPx) nameDesc = false;
        int[] colPx = new int[n];
        int sum = gapPx * Math.max(0, n - 1);
        for (int k = 0; k < n; k++) { colPx[k] = Math.max(Ui.dp(colW), need[k]); sum += colPx[k]; }
        if (!nameDesc && sum > availPx) wide = true;
        LinearLayout grid = Ui.col(p.ctx);
        if (head != null && head.length() > 0) {
            LinearLayout hr = Ui.row(p.ctx);
            hr.setPadding(0, 0, 0, Ui.dp(6));
            for (int k = 0; k < n; k++) {
                TextView t = Ui.text(p.ctx, head.optString(k), 11, Ui.TX3, false);
                t.setGravity(colGravity(k, longCol));
                hr.addView(t, colLp(k, n, colPx, GAP, nameDesc, nameW));
            }
            grid.addView(hr);
        }
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONArray r = rows.optJSONArray(i);
            if (i > 0) grid.addView(Ui.divider(p.ctx));
            LinearLayout line = Ui.row(p.ctx);
            line.setGravity(anyLong ? Gravity.TOP : Gravity.CENTER_VERTICAL);
            line.setPadding(0, Ui.dp(5), 0, Ui.dp(5));
            for (int k = 0; k < n; k++) {
                JSONArray c = r.optJSONArray(k);
                View cell;
                if (c == null) cell = new View(p.ctx); // 위 칸과 합친 칸
                else if (c.length() == 1 && c.optJSONObject(0).has("s")) {
                    TextView t = Ui.text(p.ctx, c.optJSONObject(0).optString("s"), 12.5f, k == 0 ? Ui.TX2 : Ui.TX, k == 0);
                    t.setGravity(colGravity(k, longCol));
                    if (k > 0 && longCol[k]) t.setLineSpacing(0, 1.2f);
                    cell = t;
                } else cell = parts(c, false);
                line.addView(cell, colLp(k, n, colPx, GAP, nameDesc, nameW));
            }
            grid.addView(line);
        }
        if (wide) card.addView(p.hscroll(grid)); else card.addView(grid);
        return card;
    }

    private static int colGravity(int k, boolean[] longCol) { return k == 0 || longCol[k] ? Gravity.START : Gravity.CENTER_HORIZONTAL; }

    /** 칸 폭은 px: 칸마다 다를 수 있음 (보상 칩이 넓은 칸만 넓힘, 12-28 사용자) */
    private static LinearLayout.LayoutParams colLp(int k, int n, int[] colPx, int gap, boolean nameDesc, int nameW) {
        if (nameDesc) return k == 0 ? Ui.margins(Ui.lp(nameW, -2), 0, 0, gap, 0) : Ui.lpw(0, -2, 1);
        return Ui.margins(Ui.lp(colPx[k], -2), 0, 0, k < n - 1 ? gap : 0, 0);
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
            card.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(8), Ui.dp(9));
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
            card.setGravity(Gravity.TOP);
            View right = rw == null ? new View(p.ctx) : grid(rw);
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
            line.setPadding(Ui.dp(6), Ui.dp(GROUP_PAD), Ui.dp(6), Ui.dp(GROUP_PAD));
        }
        return line;
    }

    /** 묶음 칸 안쪽 위아래 여백 (dp) */
    private static final int GROUP_PAD = 4;
    /** 아이콘 줄 높이 (dp): 아이콘 30 + IconRow 위아래 2·2. 확률·단계 글자를 이 높이 안 세로 가운데에 둬 아이콘과 같은 줄로 보이게 */
    private static final int ICON = 30, ICON_ROW_H = ICON + 4;

    /** 묶음 맨 위 왼쪽 확률 글: 첫 아이콘 줄과 같은 높이 안에서 세로 가운데 (위에 붙어 아이콘과 높이가 안 맞던 것, 12-22) */
    private TextView pctHead(String s, boolean pct) { return pctHead(s, pct, Ui.dp(pct ? 46 : 0)); }

    /** minW = 확률 칸 최소 폭 (한 카드 안은 pctW 로 같게) (12-28 사용자) */
    private TextView pctHead(String s, boolean pct, int minW) {
        TextView h = Ui.line(p.ctx, s, 12, pct ? Ui.AC : Ui.TX2, true);
        h.setMinWidth(minW);
        h.setMinHeight(Ui.dp(ICON_ROW_H));
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(0, 0, Ui.dp(6), 0);
        return h;
    }

    /** 한 카드(표) 안 확률 칸 폭: 가장 긴 확률 글 + 오른쪽 여백, 최소 46dp (예전 고정 폭) (12-28 사용자) */
    private int pctW(List<String> heads) {
        TextView probe = pctHead("", true, 0);
        float mx = 0;
        for (String s : heads) if (s != null) mx = Math.max(mx, probe.getPaint().measureText(s));
        return Math.max(Ui.dp(46), (int) Math.ceil(mx) + probe.getPaddingLeft() + probe.getPaddingRight());
    }

    /** 보상표 한 단계: 왼쪽 단계 이름, 오른쪽 확률별 보상 */
    private View tier(JSONObject tier) {
        Data data = p.data;
        LinearLayout card = Ui.row(p.ctx);
        card.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(8), Ui.dp(9));
        card.setBackground(Ui.round(Ui.CARD, 10));
        card.setGravity(Gravity.TOP);
        LinearLayout left = Ui.col(p.ctx);
        JSONArray rows0 = tier.optJSONArray("rows");
        left.addView(stepLabel(tier.optString("label"), rows0 != null && rows0.length() > 1));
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
        card.addView(left, new LinearLayout.LayoutParams(Ui.dp(STEP_W), -2));
        LinearLayout right = Ui.col(p.ctx);
        JSONArray rows = rows0;
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            LinearLayout line = groupLine(rows.length() > 1);
            String head = row.has("p") ? pctLabel(row.optDouble("p")) : row.optString("label");
            if (!head.isEmpty()) line.addView(pctHead(head, row.has("p")));
            JSONArray r = row.optJSONArray("r");
            line.addView(grid(r), Ui.lpw(0, -2, 1));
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

    // ================= 보상 아이콘 격자 (12-22) =================

    /** 「또는」 처럼 보상 사이를 잇는 짧은 글: 격자 한 칸에 글자로 (순서에 뜻이 있어 이런 글이 있는 묶음은 정렬하지 않음) */
    private static boolean connector(String s) {
        String t = s.trim();
        return t.length() <= 3 || t.equalsIgnoreCase("or") || t.equals("또는") || t.equals("및");
    }

    /**
     * 보상 칸 조각 → 아이콘 격자: 보상마다 아이콘(30dp, 테두리) + 아래 이름 두 줄까지, 개수는 아이콘 오른쪽 아래 「x3」, 별은 아이콘 위.
     * 한 줄 3칸 같은 폭. 「4코스트 챔피언 ×1」 같은 묶음 제목 글은 격자 위 따로 한 줄(작은 회색 글).
     * 묶음 안 보상 순서는 rewardOrder 하나로 (골드 → 아이템 → 도구 → 챔피언 → 그 밖)
     */
    private View grid(JSONArray a) {
        if (a == null) return new View(p.ctx);
        if (a.length() == 1 && a.optJSONObject(0).has("s")) { // 글자 하나뿐인 칸 (숫자 등)
            TextView t = Ui.text(p.ctx, a.optJSONObject(0).optString("s"), 12.5f, Ui.TX, false);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setMinHeight(Ui.dp(ICON_ROW_H));
            return t;
        }
        boolean starRoom = false;
        for (int j = 0; j < a.length(); j++) if (a.optJSONObject(j).optInt("st") > 1) starRoom = true;
        LinearLayout out = Ui.col(p.ctx);
        // 제목 글을 기준으로 묶음을 나눔: {제목(없으면 null), 조각들}
        List<Object[]> segs = new ArrayList<>();
        Object[] cur = {null, new ArrayList<JSONObject>()};
        segs.add(cur);
        for (int j = 0; j < a.length(); j++) {
            JSONObject o = a.optJSONObject(j);
            if (o.has("s") && !connector(o.optString("s"))) { cur = new Object[]{o.optString("s"), new ArrayList<JSONObject>()}; segs.add(cur); }
            else ((List<JSONObject>) cur[1]).add(o);
        }
        for (Object[] sg : segs) {
            @SuppressWarnings("unchecked") List<JSONObject> l = (List<JSONObject>) sg[1];
            if (sg[0] != null) {
                TextView h = Ui.text(p.ctx, (String) sg[0], 11, Ui.TX3, true); // 줄바꿈 허용: 한 줄이면 「트위스티드 페이트 3~5장 보유 시 보상…」으로 잘림 (12-28 사용자)
                h.setPadding(0, out.getChildCount() == 0 ? 0 : Ui.dp(6), 0, Ui.dp(3));
                out.addView(h);
            }
            if (l.isEmpty()) continue;
            boolean joined = false;
            for (JSONObject o : l) if (o.has("s")) joined = true;
            if (!joined) l.sort(rewardOrder);
            Widgets.Grid g = new Widgets.Grid(p.ctx, 1, 3, 4, 6); // 늘 한 줄 3칸
            for (JSONObject o : l) g.addView(o.has("s") ? connectorCell(o.optString("s"), starRoom) : o.has("of") ? chip(o) : cell(o, starRoom)); // 「○○ 중」(손 json)은 글자 칩 그대로
            out.addView(g, Ui.lp(-1, -2));
        }
        return out;
    }

    private View connectorCell(String s, boolean starRoom) {
        TextView t = Ui.line(p.ctx, s, 11, Ui.TX3, true);
        t.setGravity(Gravity.CENTER);
        // 격자가 칸을 줄 높이(아이콘 + 아래 이름)로 늘려서, 글자만 두면 「OR」가 아이콘 가운데보다 아래(이름 쪽)에 뜸
        // → 아이콘 줄 높이 상자에 담아 위에 붙임, 별 자리가 있으면 그만큼 내림 (더블 업 선물 무기고, 12-28 사용자)
        LinearLayout c = Ui.col(p.ctx);
        c.addView(t, Ui.margins(Ui.lp(-1, Ui.dp(ICON_ROW_H)), 0, starRoom ? 8 : 0, 0, 0));
        return c;
    }

    /** 보상 한 칸 (격자): 아이콘 + 「x개수」 + 아래 이름 */
    private View cell(JSONObject o, boolean starRoom) {
        LinearLayout c = Ui.col(p.ctx);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        Widgets.IconRow ic = new Widgets.IconRow(p.ctx, ICON, false);
        ic.starRoom = starRoom;
        Widgets.IconRow.E e = entry(o);
        ic.es.add(e);
        if (e.api != null) ic.tap = p.nav(); // 챔피언 → 유닛 화면, 아이템 → 아이템 상세
        android.widget.FrameLayout fr = new android.widget.FrameLayout(p.ctx);
        fr.addView(ic, new android.widget.FrameLayout.LayoutParams(-2, -2));
        int n = o.optInt("n", 1);
        if (n > 1) {
            TextView x = Ui.line(p.ctx, "x" + n, 9.5f, 0xFFFFFFFF, true);
            x.setPadding(Ui.dp(3), 0, Ui.dp(3), 0);
            x.setBackground(Ui.round(0xD915161A, 4));
            android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            lp.bottomMargin = Ui.dp(2); // IconRow 아래 여백 2dp 위 = 아이콘 오른쪽 아래 모서리
            fr.addView(x, lp);
        }
        c.addView(fr, Ui.lp(-2, -2)); // 아이콘 크기만큼만 — 기본(칸 폭 전체)이면 아이콘이 왼쪽에 붙고 「x2」가 칸 오른쪽 끝으로 감 (12-28 사용자)
        TextView nm = Ui.text(p.ctx, rewardName(o), 10.5f, Ui.TX2, false);
        nm.setGravity(Gravity.CENTER_HORIZONTAL);
        nm.setSingleLine(true); // 「같은 코스트 3장」이 두 줄로 갈라져 읽기 힘듦(12-22) → 한 줄, 넘치면 글자 크기를 줄임
        int mx = Math.round(nm.getTextSize()); // 글자 크기 설정(보통·크게) 그대로가 최대
        nm.setAutoSizeTextTypeUniformWithConfiguration(Math.round(mx * 0.75f), mx, 1, android.util.TypedValue.COMPLEX_UNIT_PX);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nm.setPadding(Ui.dp(1), Ui.dp(1), Ui.dp(1), 0);
        c.addView(nm, Ui.lp(-1, -2));
        return c;
    }

    private static final java.util.regex.Pattern TIER_CHAMP = java.util.regex.Pattern.compile("^(서로 다른 )?(\\d)단계( 콜라보)?( 챔피언)?$");
    private static final java.util.regex.Pattern EMBLEM_KEY = java.util.regex.Pattern.compile("^(DA_\\w+?\\d*)_Emblem$");

    /** 대상이 정해지지 않은 보상의 코스트 (「5단계 챔피언」 = 5코스트, 수집 자료 c). 없으면 0 */
    private static int costOf(JSONObject o) {
        if (o.optInt("c") > 0) return o.optInt("c");
        java.util.regex.Matcher m = TIER_CHAMP.matcher(o.optString("t"));
        return m.matches() ? m.group(2).charAt(0) - '0' : 0;
    }

    /**
     * 보이는 이름: 원본 「5단계 챔피언」은 무엇인지 모르겠다고 해서(12-22) 앱 낱말대로 「3성 5코스트 챔피언」 (별 수는 수집 자료 st, 없으면 1성이라 안 붙임).
     * 게임 데이터에 없는 상징 키(DA_Prodigy19_Emblem)는 「신동 상징」
     */
    private String rewardName(JSONObject o) {
        String t = o.optString("t");
        if (o.has("g")) return t.isEmpty() ? o.optInt("g") + " 골드" : t;
        if (o.has("u")) return t.isEmpty() ? p.unitName(o.optString("u")) : t;
        if (o.has("i")) return t.isEmpty() ? p.itemName(o.optString("i")) : t;
        java.util.regex.Matcher m = TIER_CHAMP.matcher(t);
        if (m.matches()) {
            int st = o.optInt("st");
            return (m.group(1) == null ? "" : m.group(1)) + (st > 1 ? st + "성 " : "") + m.group(2) + "코스트" + (m.group(3) == null ? "" : m.group(3)) + " 챔피언";
        }
        java.util.regex.Matcher em = EMBLEM_KEY.matcher(t);
        if (em.matches()) { Data.Trait tr = p.data.traits.get(em.group(1)); if (tr != null) return tr.name + " 상징"; }
        return t;
    }

    /** 원본 보상 글 → 앱 assets/icons/r 대표 그림 (수집 자료에 r 이 없던 옛 데이터용. 새 데이터는 수집기가 r 을 넣음) */
    private static final Map<String, String> ICON_BY_NAME = new java.util.HashMap<>();
    static {
        String[][] m = {
                {"무작위 조합 아이템", "random_loot"}, {"무작위 조합 아이템 1종", "random_loot"}, {"서로 다른 무작위 조합 아이템", "random_loot"},
                {"무작위 완성 아이템", "random_completed_item"}, {"무작위 유물", "artifact"}, {"무작위 전략가 아이템", "random_tacticians_item"},
                {"무작위 상징", "random_emblem"}, {"찬란한 아이템", "radiant_item"}, {"무작위 찬란한 아이템", "radiant_item"},
                {"완성 아이템 모루", "anvil_completed"}, {"조합 아이템 모루", "anvil_component"}, {"유물 모루", "anvil_artifact"},
                {"상점 새로고침", "reroll"}, {"경험치", "exp"}, {"황금 알", "golden_egg"}, {"블루 구체", "pve_orb_blue"}, {"실버 구체", "pve_orb_silver"},
                {"소형 챔피언 복제기", "tiny_champion_duplicater"}, {"챔피언 복제기", "champion_duplicater"}, {"하급 챔피언 복제기", "lesser_champion_duplicater"},
                {"자석 제거기", "item_remover"}, {"황금 자석 제거기", "golden_item_remover"}, {"재조합기", "reforger"},
                {"행운의 아이템 상자", "lucky_item_chest"}, {"찬란한 행운의 아이템 상자", "radiant_lucky_item_chest"}, {"걸작 업그레이드", "masterwork_upgrade"},
                {"모든 현재 아이템이 찬란한 아이템으로 변환", "radiant_conversion_all"}};
        for (String[] x : m) ICON_BY_NAME.put(x[0], x[1]);
    }

    private static String iconKey(JSONObject o) {
        if (!o.optString("r").isEmpty()) return o.optString("r");
        if (o.has("g") || o.optString("t").endsWith(" 골드")) return "gold"; // 동전 더미 (원본 ico-gold)
        int c = costOf(o);
        if (c > 0) return c + "cost_unit";
        return ICON_BY_NAME.get(o.optString("t"));
    }

    private Widgets.IconRow.E entry(JSONObject o) {
        Data data = p.data;
        Widgets.IconRow.E e;
        if (o.has("u")) e = Widgets.unitEntry(data, o.optString("u"), null, null, null);
        else if (o.has("i")) {
            e = Widgets.itemEntry(data, o.optString("i"), null);
            if (e.b == null) { String k = iconKey(o); if (k != null) e.b = Icons.get('r', k); }
        } else {
            e = new Widgets.IconRow.E();
            String t = o.optString("t"), k = iconKey(o);
            if (k != null) e.b = Icons.get('r', k);
            java.util.regex.Matcher em = EMBLEM_KEY.matcher(t);
            if (e.b == null && em.matches()) e.b = Icons.get('t', em.group(1)); // 게임 데이터에 없는 상징: 특성 그림
            int c = costOf(o);
            e.border = c > 0 ? Ui.costColor(c) : t.contains("찬란한") ? Widgets.RADIANT : Ui.LN;
        }
        e.stars = o.optInt("st");
        e.label = rewardName(o); // 그림이 없으면 IconRow 가 칸 안에 이름 앞 두 글자를 씀
        return e;
    }

    /** 정렬 큰 갈래: 0 골드 · 1 아이템 · 2 아이템 도구(제거기·복제기·재조합기 등) · 3 챔피언 · 4 그 밖 */
    private int rewardGroup(JSONObject o) {
        String n = rewardName(o), i = o.optString("i");
        if (o.has("g") || n.endsWith(" 골드")) return 0;
        if (i.contains("Consumable_") || i.contains("Reforger") || i.contains("Masterwork") || n.contains("제거기") || n.contains("복제기") || n.contains("재조합기") || n.contains("업그레이드") || n.contains("변환")) return 2;
        if (o.has("u") || costOf(o) > 0 || n.endsWith("챔피언")) return 3;
        if (o.has("i") || n.contains("아이템") || n.contains("상징") || n.contains("유물") || n.contains("모루")) return 1;
        return 4;
    }

    /** 아이템 안 순서: 0 일반 · 1 찬란한 · 2 상징 · 3 전략가·유물 */
    private int itemKind(JSONObject o) {
        String n = rewardName(o), i = o.optString("i");
        if (i.contains("Tacticians") || i.contains("Artifact") || n.contains("전략가") || n.contains("유물")) return 3;
        if (i.contains("Emblem") || n.contains("상징")) return 2;
        if (Widgets.isRadiant(i, n) || n.contains("찬란한")) return 1;
        return 0;
    }

    private int champCost(JSONObject o) {
        if (o.has("u")) { Data.Unit u = p.data.units.get(o.optString("u")); return u == null ? 9 : u.cost; }
        int c = costOf(o);
        return c > 0 ? c : 9;
    }

    private final java.text.Collator ko = java.text.Collator.getInstance(Locale.KOREAN);

    /** 묶음 안 보상 순서 (한곳): 골드(적은 것부터) → 아이템(일반·찬란·상징·전략가/유물, 이름순) → 도구 → 챔피언(코스트·별 낮은 것부터) → 그 밖 */
    private final java.util.Comparator<JSONObject> rewardOrder = (a, b) -> {
        int ga = rewardGroup(a), gb = rewardGroup(b);
        if (ga != gb) return ga - gb;
        if (ga == 0 && a.has("g") && b.has("g")) return a.optInt("g") - b.optInt("g");
        if (ga == 1) { int ka = itemKind(a), kb = itemKind(b); if (ka != kb) return ka - kb; }
        if (ga == 3) { int ca = champCost(a), cb = champCost(b); if (ca != cb) return ca - cb; if (a.optInt("st") != b.optInt("st")) return a.optInt("st") - b.optInt("st"); }
        return ko.compare(rewardName(a), rewardName(b));
    };

    /** 보상 한 칸: 아이콘 + 이름 (+ ×개수) */
    private View chip(JSONObject o) {
        Data data = p.data;
        LinearLayout c = Ui.row(p.ctx);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(8), Ui.dp(3));
        c.setBackground(Ui.round(Ui.BG2, 7));
        int n = o.optInt("n", 1);
        // 아이콘·이름은 격자 칸과 같은 규칙 (골드는 동전 아이콘, 「5단계 챔피언」은 「5코스트 챔피언」). 아이콘이 없으면 글자만 — 높이는 아이콘 칩과 같게
        Widgets.IconRow.E e = entry(o);
        Widgets.IconRow ic = null;
        if (e.b != null) { ic = new Widgets.IconRow(p.ctx, 22, false); ic.es.add(e); c.addView(ic); }
        else c.setMinimumHeight(Ui.dp(22 + 4 + 6));
        TextView t = Ui.line(p.ctx, rewardName(o) + (n > 1 ? " ×" + n : ""), 12, o.has("g") ? Ui.MID : Ui.TX, false);
        t.setPadding(Ui.dp(ic == null ? 5 : 4), 0, 0, 0);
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
