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
 * 위 묶음들은 data.json 의 info 칸이 있을 때만 보이고, 피해량·라운드·단축키는 앱 안 상수라 늘 보입니다 (12-29 사용자).
 * 모양은 기존 화면 것을 그대로: 위 고르기 = 아이템 탭의 chipRow, 묶음 = 상세 화면의 card(제목 막대), 개수 = statStrip, 설명 = note.
 * 게임 고정 수치라 랭크 선택의 영향을 받지 않습니다.
 */
final class InfoFeature {
    static final String ID = "info";
    static final String LABEL = "정보";

    private final Panel p;

    InfoFeature(Panel p) { this.p = p; }

    /** 피해량·라운드·단축키 묶음은 앱 안 상수라 자료(info)가 없어도 늘 보임 → 자료만 받았으면 탭을 보임 (12-29 사용자) */
    static boolean available(Data d) {
        return d != null;
    }

    /** 위 고르기: 자료가 있는 묶음 + 늘 있는 고정 묶음(피해량·라운드·단축키) (12-29 사용자) */
    private List<String[]> tabs(JSONObject in) {
        List<String[]> t = new ArrayList<>();
        if (in != null) {
            if (in.has("shop") || in.has("pool")) t.add(new String[]{"shop", "상점 확률"});
            if (in.has("xp")) t.add(new String[]{"xp", "경험치"});
            if (in.has("gold")) t.add(new String[]{"gold", "골드"});
            if (in.has("aug")) t.add(new String[]{"aug", "증강 등급"});
            if (in.has("augRound")) t.add(new String[]{"augRound", "증강 라운드"});
        }
        t.add(new String[]{"dmg", "피해량"});
        t.add(new String[]{"rounds", "라운드"});
        t.add(new String[]{"keys", "단축키"});
        t.add(new String[]{"basics", "운영 기초"}); // (12-30 사용자)
        return t;
    }

    /** 앱 안 상수로 넣은 묶음인지 (자료 info 와 무관) (12-29 사용자) */
    private static boolean fixedTab(String cur) {
        return "dmg".equals(cur) || "rounds".equals(cur) || "keys".equals(cur) || "basics".equals(cur); // 운영 기초 (12-30 사용자)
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
        if (!"augRound".equals(cur) && !"keys".equals(cur) && !"basics".equals(cur)) top.addView(hint); // 단축키·운영 기초는 고정 수치가 아니라 안내 줄 뺌 (12-29·12-30 사용자)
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
            case "dmg": damage(body); break;
            case "rounds": rounds(body); break;
            case "keys": hotkeys(body); break;
            case "basics": basics(body); break; // (12-30 사용자)
        }
        if (fixedTab(cur)) {
            // 고정 묶음: 맨 아래 기준 세트 한 줄 + 출처 (지금 자료가 다른 세트면 같이 알려 줌) (12-29 사용자)
            int ds = p.data.seasonSet;
            String base = "세트 " + FIXED_SET + " 기준" + (ds > 0 && ds != FIXED_SET ? " (지금 자료는 세트 " + ds + ")" : "") + " · 패치로 바뀔 수 있음";
            TextView n = p.note(base + "\n출처: " + ("basics".equals(cur) ? BASICS_SRC : FIXED_SRC)); // 운영 기초는 흔한 기준 정리 (12-30 사용자)
            n.setPadding(Ui.dp(4), Ui.dp(2), 0, 0);
            body.addView(n);
        } else {
            JSONObject src = in.optJSONObject("src");
            String s = src == null ? "" : srcLine(src, cur);
            if (!s.isEmpty()) {
                TextView n = p.note("출처: " + s);
                n.setPadding(Ui.dp(4), Ui.dp(2), 0, 0);
                body.addView(n);
            }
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

    // ---------------- 고정 묶음: 피해량 · 라운드 · 단축키 (12-29 사용자) ----------------
    // 사람이 가이드 페이지를 읽고 옮겨 적은 상수 (자동 수집 아님). 세트가 바뀌면 손으로 고침 (12-29 사용자)

    private static final int FIXED_SET = 19;
    private static final String FIXED_SRC = "공식 패치 노트 · lolchess.gg · op.gg 가이드";

    /** 스테이지별 기본 피해 {스테이지, 피해}. 8 이상은 150 (12-29 사용자) */
    private static final int[][] STAGE_DMG = {{1, 0}, {2, 2}, {3, 6}, {4, 7}, {5, 10}, {6, 12}, {7, 17}, {8, 150}};

    private void damage(LinearLayout body) {
        LinearLayout c0 = p.card(body, "피해량 공식", "전투에서 졌을 때 받는 피해");
        TextView f = Ui.line(p.ctx, "스테이지 기본 피해 + 살아남은 적 유닛 수 × 1", 13, Ui.TX, true);
        f.setPadding(0, Ui.dp(2), 0, Ui.dp(6));
        c0.addView(f);
        c0.addView(p.statStrip(new String[][]{{"1", "적 유닛 1기당"}, {"무관", "별·코스트"}}, new int[]{Ui.AC, Ui.TX2}));
        TextView n0 = p.note("살아남은 유닛은 별·코스트와 상관없이 1기당 1씩 더해짐 (14.8 패치부터)");
        n0.setPadding(0, Ui.dp(6), 0, 0);
        c0.addView(n0);

        LinearLayout c = p.card(body, "스테이지별 기본 피해", "적이 3기·6기 남았을 때 예시");
        c.addView(tableRow("스테이지", new String[]{"기본", "+3기", "+6기"}, null, true));
        for (int i = 0; i < STAGE_DMG.length; i++) {
            int st = STAGE_DMG[i][0], b = STAGE_DMG[i][1];
            if (i > 0) c.addView(Ui.divider(p.ctx));
            String name = st >= 8 ? st + "~" : String.valueOf(st);
            c.addView(tableRow(name, new String[]{String.valueOf(b), String.valueOf(b + 3), String.valueOf(b + 6)},
                    new int[]{Ui.TX, Ui.TX2, Ui.TX2}, false));
        }
    }

    /** 라운드 칸 종류: 조우 · 미니언(PvE) · PvP · 증강(고른 뒤 PvP) · 공동 선택 · 몬스터(PvE) (12-29 사용자) */
    private static final String R_ENC = "조우", R_MIN = "미니언", R_PVP = "PvP", R_AUG = "증강", R_CAR = "초밥", R_MON = "PvE";

    /** 스테이지마다 1~7 라운드 종류 (1 스테이지는 4라운드까지) (12-29 사용자) */
    private static String[] roundsOf(int stage) {
        if (stage == 1) return new String[]{R_ENC, R_MIN, R_MIN, R_MIN, "", "", ""};
        String[] r = {R_PVP, R_PVP, R_PVP, R_CAR, R_PVP, R_PVP, R_MON};
        if (stage == 2) r[0] = R_AUG;
        if (stage == 3 || stage == 4) r[1] = R_AUG;
        return r;
    }

    private int roundColor(String k) {
        if (R_AUG.equals(k)) return Ui.AC;
        if (R_CAR.equals(k)) return Ui.MID;
        if (R_MON.equals(k) || R_MIN.equals(k) || R_ENC.equals(k)) return Ui.GOOD;
        return Ui.TX2;
    }

    private void rounds(LinearLayout body) {
        LinearLayout c0 = p.card(body, "주요 라운드", null);
        c0.addView(p.statStrip(new String[][]{{"2-1", "첫 증강"}, {"3-2", "둘째 증강"}, {"4-2", "셋째 증강"}},
                new int[]{Ui.AC, Ui.AC, Ui.AC}));
        View gap = new View(p.ctx);
        c0.addView(gap, Ui.lp(-1, Ui.dp(6)));
        c0.addView(p.statStrip(new String[][]{{"X-4", "공동 선택 (2~)"}, {"X-7", "몬스터 PvE (2~)"}},
                new int[]{Ui.MID, Ui.GOOD}));

        LinearLayout c = p.card(body, "스테이지-라운드 표", "가로 = 라운드 번호");
        c.addView(tableRow("스테이지", new String[]{"1", "2", "3", "4", "5", "6", "7"}, null, true));
        for (int st = 1; st <= 7; st++) {
            String[] cells = roundsOf(st);
            int[] cc = new int[cells.length];
            for (int k = 0; k < cells.length; k++) cc[k] = roundColor(cells[k]);
            if (st > 1) c.addView(Ui.divider(p.ctx));
            c.addView(tableRow(String.valueOf(st), cells, cc, false));
        }
        TextView n = p.note("조우 = 1-1 시작 조우 · 미니언 = 1-2~1-4 PvE · 초밥 = 공동 선택(회전 초밥)\n증강 = 증강을 고른 뒤 그 라운드는 PvP 전투 · PvE = 몬스터 전투\n8 스테이지 이후도 같은 순서로 이어짐");
        n.setPadding(0, Ui.dp(6), 0, 0);
        c.addView(n);
    }

    /** 단축키 {키들(「,」로 나눔), 하는 일} — PC 기본값 (12-29 사용자) */
    private static final String[][] KEYS_MAIN = {
            {"D", "상점 새로고침"},
            {"F", "경험치 구매"},
            {"E", "마우스를 올린 챔피언 판매"},
            {"W", "필드에 배치 / 대기석으로 되돌림"},
            {"1,Q", "다른 플레이어 보기 (시계 방향)"},
            {"3,R", "다른 플레이어 보기 (반시계 방향)"},
            {"2,Space", "내 꼬마 전설이로 화면 이동"},
    };
    private static final String[][] KEYS_ETC = {
            {"Tab", "정보창 켜기 / 끄기"},
            {"A", "상대 정보창 켜기 / 끄기"},
            {".", "정보 탭 바꾸기"},
    };

    private void hotkeys(LinearLayout body) {
        keyCard(body, "기본 단축키", "PC 롤토체스 기본값", KEYS_MAIN);
        keyCard(body, "그 밖의 키", null, KEYS_ETC);
    }

    private void keyCard(LinearLayout body, String title, String hint, String[][] rows) {
        LinearLayout c = p.card(body, title, hint);
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) c.addView(Ui.divider(p.ctx));
            LinearLayout line = Ui.row(p.ctx);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(0, Ui.dp(5), 0, Ui.dp(5));
            LinearLayout tags = Ui.row(p.ctx);
            for (String k : rows[i][0].split(",")) {
                TextView t = Ui.tag(p.ctx, k, Ui.AC);
                t.setGravity(Gravity.CENTER);
                tags.addView(t, Ui.margins(Ui.lp(Ui.dp(k.length() > 1 ? 52 : 30), -2), 0, 0, 3, 0));
            }
            line.addView(tags, Ui.lp(Ui.dp(92), -2));
            line.addView(Ui.line(p.ctx, rows[i][1], 12.5f, Ui.TX, false), Ui.lpw(0, -2, 1));
            c.addView(line);
        }
    }

    // ---------------- 고정 묶음: 운영 기초 (12-30 사용자) ----------------
    // 흔히 쓰는 운영 기준을 앱 말로 짧게 정리한 것 (정답 아님, 대략). 판 돌아보기(MatchExtra.review)도 LEVEL_STD 를 같이 씀 (12-30 사용자)

    private static final String BASICS_SRC = "흔히 쓰는 운영 기준을 앱에서 정리 (대략 · 판마다 다름)";

    /** 레벨 흔한 기준 {레벨, 이른 스테이지, 이른 라운드, 늦은 스테이지, 늦은 라운드} — 빠른 8 운영 기준. 8레벨은 4-2~5-1 (12-30 사용자) */
    static final int[][] LEVEL_STD = {{4, 2, 1, 2, 1}, {5, 2, 5, 2, 5}, {6, 3, 2, 3, 2}, {7, 4, 1, 4, 1}, {8, 4, 2, 5, 1}};

    /** "4-2" → 게임 안 라운드 순번 (1 스테이지는 4라운드, 그 뒤는 7라운드씩). 못 읽으면 -1 (12-30 사용자) */
    static int roundOrd(String s) {
        if (s == null) return -1;
        int k = s.indexOf('-');
        if (k <= 0) return -1;
        try { return roundOrd(Integer.parseInt(s.substring(0, k).trim()), Integer.parseInt(s.substring(k + 1).trim())); }
        catch (NumberFormatException e) { return -1; }
    }

    static int roundOrd(int stage, int round) { return stage <= 1 ? round - 1 : 4 + (stage - 2) * 7 + (round - 1); }

    /** 레벨 흔한 기준 글자: "4-2~5-1" 또는 "4-1" (12-30 사용자) */
    static String levelStdText(int[] r) {
        String a = r[1] + "-" + r[2], b = r[3] + "-" + r[4];
        return a.equals(b) ? a : a + "~" + b;
    }

    private void basics(LinearLayout body) {
        LinearLayout c0 = p.card(body, "레벨 흔한 기준", "빠른 8레벨 운영 · 대략");
        c0.addView(tableRow("레벨", new String[]{"라운드"}, null, true));
        for (int i = 0; i < LEVEL_STD.length; i++) {
            if (i > 0) c0.addView(Ui.divider(p.ctx));
            c0.addView(tableRow("Lv " + LEVEL_STD[i][0], new String[]{levelStdText(LEVEL_STD[i])}, new int[]{Ui.AC}, false));
        }
        TextView n0 = p.note("체력이 넉넉하고 연승 중이면 조금 늦춰도 되고, 체력이 급하면 한 라운드 당겨서 올림. 판 돌아보기의 「레벨」 줄도 이 표로 비교함");
        n0.setPadding(0, Ui.dp(6), 0, 0);
        c0.addView(n0);

        LinearLayout c1 = p.card(body, "리롤 덱 (낮은 레벨 리롤)", "주력 코스트에 맞춰 머무는 레벨 · 대략");
        c1.addView(tableRow("주력", new String[]{"머무는 레벨", "돌리기 시작"}, null, true));
        String[][] rr = {{"1코", "5레벨", "2-5~3-1"}, {"2코", "6레벨", "3-1~3-2"}, {"3코", "7레벨", "3-5~4-1"}};
        for (int i = 0; i < rr.length; i++) {
            if (i > 0) c1.addView(Ui.divider(p.ctx));
            c1.addView(tableRow(rr[i][0], new String[]{rr[i][1], rr[i][2]}, new int[]{Ui.costColor(i + 1), Ui.TX}, false));
        }
        TextView n1 = p.note("그 레벨에서 그 코스트가 가장 잘 나와서 머묾. 50골드 위로 남는 만큼만 돌리면(슬로우 롤) 이자는 지키면서 찾을 수 있음. 3성이 다 되면 레벨을 올려 덱을 마무리");
        n1.setPadding(0, Ui.dp(6), 0, 0);
        c1.addView(n1);

        LinearLayout c2 = p.card(body, "빠른 8레벨", "4코스트 주력 덱의 흔한 흐름 · 대략");
        c2.addView(p.statStrip(new String[][]{{"4-1", "7레벨 · 버티기"}, {"4-2", "8레벨 · 크게 리롤"}}, new int[]{Ui.AC, Ui.AC}));
        TextView n2 = p.note("2~3 스테이지는 이자를 모으며 레벨만 맞춤 → 4-1 7레벨에서 약하면 조금 돌려 버팀 → 4-2 8레벨에서 크게 돌려 주력 4코를 찾음. 체력이 넉넉하면 5-1 에 8레벨로 미루기도 함");
        n2.setPadding(0, Ui.dp(6), 0, 0);
        c2.addView(n2);

        LinearLayout c3 = p.card(body, "이자 · 연승/연패", null);
        c3.addView(p.statStrip(new String[][]{{"10골드당 1", "이자"}, {"최대 5", "50골드부터"}}, new int[]{Ui.STAR, Ui.STAR}));
        TextView n3 = p.note("라운드가 끝날 때 가진 골드로 이자를 줌 → 10·20·30·40·50 바로 위에서 멈추면 손해가 적음. 50골드 넘게 쌓아 두면 이자는 더 늘지 않음\n"
                + "연승·연패가 이어지면 보너스 골드가 붙음 → 어중간하게 끊기면 손해. 연패는 골드를 받지만 체력을 잃으니 체력을 보고 언제 끊을지 정함. 정확한 골드 숫자는 「골드」 묶음 참고");
        n3.setPadding(0, Ui.dp(6), 0, 0);
        c3.addView(n3);
    }
}
