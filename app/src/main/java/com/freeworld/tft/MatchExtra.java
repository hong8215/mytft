package com.freeworld.tft;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 판 상세 위 칩 「순위 / 라운드 상세 / 라운드 그래프 / 리롤 분석 / 로비 정찰」.
 *  - 라운드 자료: lolchess 판 펼치기 「라운드 상세」와 같은 GET /summoners/{지역}/{이름-태그}/matches/{지역}/{matchId}/details?season={시즌}
 *    → matchRounds[] = {round, roundType{type PVP/PVE/Carousel}, outcome victory/defeat, streaks, rank, health, level, gold, reroll, opponent,
 *       rosters[[이름, 순위, 체력, 레벨]×8], shops, boards, damages}. DAK.GG 데스크톱 앱으로 기록한 판만 있음 (없으면 404 「summoner」/「match」 → 「자료 없음」)
 *  - 로비 정찰: 이 판 로비 7명 / 진행 중 게임(내 아이디로 GET /rpc/spectator/{지역}/{이름-태그}, retryAfter 면 기다렸다 같은 주소 다시 — 웹과 같음) / 직접 입력(이름#태그 여러 줄, 최대 7명)
 *    사람마다 /profile + /matches 1쪽(10판) = 요청 2개, 동시 3명까지
 */
final class MatchExtra {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService pool = Executors.newFixedThreadPool(3);
    static String tab = "rank";          // rank / round / graph / reroll / scout
    static boolean graphRank;           // 라운드 그래프: false = 체력, true = 순위

    /** 한 판의 라운드 자료 (그 사람 기준). 열쇠 = 지역/판/이름-태그 */
    private static final class Det { JSONArray rounds; boolean loading, none; String err; }
    private static final Map<String, Det> dets = new HashMap<>();

    private static String detKey(LeaderboardFeature.Match m) { return m.region + "/" + m.id + "/" + norm(m.name + "-" + m.tag); }

    /** 판 상세 그리기 중간에 부름: 칩 줄을 넣고, 「순위」가 아니면 그 칩 내용을 그리고 true (원래 참가자 목록은 건너뜀) */
    static boolean draw(Panel p, LeaderboardFeature.Match m, LinearLayout box, Runnable refresh) {
        Det d = dets.get(detKey(m));
        if (d == null) { if (dets.size() > 30) dets.clear(); d = new Det(); dets.put(detKey(m), d); }
        load(m, d, refresh);
        String none = d.none ? " · 없음" : "";
        String[][] opts = {{"rank", "순위"}, {"round", "라운드 상세" + none}, {"graph", "라운드 그래프" + none}, {"reroll", "리롤 분석" + none}, {"scout", "로비 정찰"}};
        LinearLayout chips = p.chipRow(opts, tab, i -> tab = opts[i][0]);
        // 라운드 자료가 없는 판: 라운드 상세·그래프·리롤 칩을 흐리게 (자료가 없다고 확인된 때만. 불러오는 중·오류는 그대로)
        if (d.none) for (int i = 1; i <= 3 && i < chips.getChildCount(); i++) chips.getChildAt(i).setAlpha(0.4f);
        box.addView(p.hscroll(chips), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        if ("rank".equals(tab)) return false;
        if ("scout".equals(tab)) { Scout.draw(p, m, box, refresh); return true; }
        // 라운드 상세 위 「판 돌아보기」: 라운드 자료가 있을 때만 (12-30 사용자)
        if ("round".equals(tab) && !d.loading && d.err == null && !d.none && d.rounds != null && d.rounds.length() > 0) review(p, m, d.rounds, box);
        LinearLayout c = p.card(box, "round".equals(tab) ? "라운드 상세" : "graph".equals(tab) ? "라운드 그래프" : "리롤 분석", who(m) + " 기준 · lolchess.gg 자료");
        if (d.loading) { c.addView(p.note("라운드 자료 불러오는 중…")); return true; }
        if (d.err != null) {
            c.addView(p.note(d.err));
            TextView again = Ui.primary(p.ctx, "다시 시도");
            Det fd = d;
            again.setOnClickListener(x -> { fd.err = null; load(m, fd, refresh); refresh.run(); });
            c.addView(again, Ui.margins(Ui.lp(-2, -2), 0, 8, 0, 0));
            return true;
        }
        if (d.none || d.rounds == null || d.rounds.length() == 0) {
            c.addView(p.note("자료 없음 — 라운드 자료는 그 사람이 DAK.GG 데스크톱 앱으로 기록한 판에만 있습니다."));
            return true;
        }
        if ("round".equals(tab)) rounds(p, m, d.rounds, c);
        else if ("graph".equals(tab)) graph(p, m, d.rounds, c);
        else reroll(p, d.rounds, c);
        return true;
    }

    private static String who(LeaderboardFeature.Match m) {
        JSONObject s = m.mePuuid == null ? null : m.sum.get(m.mePuuid);
        return s != null && !s.optString("gameName").isEmpty() ? s.optString("gameName") : m.name;
    }

    private static void load(LeaderboardFeature.Match m, Det d, Runnable refresh) {
        if (d.loading || d.rounds != null || d.none || d.err != null) return;
        d.loading = true;
        new Thread(() -> {
            JSONArray got = null; String err = null; boolean none = false;
            try {
                JSONObject o = get(LeaderboardFeature.SUM + m.region + "/" + enc(m.name + "-" + m.tag) + "/matches/" + m.region + "/" + m.id + "/details?season=" + enc(m.season));
                got = o.optJSONArray("matchRounds");
                if (got == null || got.length() == 0) none = true;
            } catch (Exception e) {
                if (e instanceof java.io.IOException && "HTTP 404".equals(e.getMessage())) none = true;
                else err = errText(e);
            }
            final JSONArray fg = got; final String fe = err; final boolean fn = none;
            main.post(() -> { d.loading = false; d.rounds = fg; d.err = fe; d.none = fn; refresh.run(); });
        }, "fw-match-rounds").start();
    }

    // ================= 라운드 상세 =================

    private static String typeName(JSONObject r) {
        JSONObject rt = r.optJSONObject("roundType");
        String t = rt == null ? "" : rt.optString("type");
        switch (r.optString("type")) {
            case "Carousel": return "공동 선택";
            case "Encounter": return "시작";
            case "Krugs": return "돌거북";
            case "Wolves": return "늑대";
            case "Raptors": return "칼날부리";
            case "Augment": return "증강";
        }
        // 자료 맨 위 설명대로 roundType.type 이 PVP/PVE/Carousel 이면 공동 선택도 거기서 (예전엔 맨 위 type 만 봐서 빈칸)
        if ("Carousel".equalsIgnoreCase(t)) return "공동 선택";
        return "PVE".equals(t) ? "크립" : "";
    }

    private static void rounds(Panel p, LeaderboardFeature.Match m, JSONArray rs, LinearLayout c) {
        Context x = p.ctx;
        // 맨 위 요약: 승 / 패 / 연승 최고 / 받은 피해 합
        int win = 0, lose = 0, maxStreakW = 0, dmg = 0, prevHp = 100;
        for (int i = 0; i < rs.length(); i++) {
            JSONObject r = rs.optJSONObject(i); if (r == null) continue;
            if ("victory".equals(r.optString("outcome"))) { win++; maxStreakW = Math.max(maxStreakW, r.optInt("streaks", 1)); }
            else if ("defeat".equals(r.optString("outcome"))) lose++;
            int hp = r.optInt("health", prevHp);
            if (hp < prevHp) dmg += prevHp - Math.max(0, hp);
            prevHp = hp;
        }
        c.addView(p.statStrip(new String[][]{{String.valueOf(win), "이긴 라운드"}, {String.valueOf(lose), "진 라운드"}, {maxStreakW > 1 ? maxStreakW + "연승" : "-", "최고 연승"}, {String.valueOf(dmg), "받은 피해"}},
                new int[]{Ui.GOOD, Ui.BAD, Ui.TX, Ui.TX}));
        LinearLayout hd = Ui.row(x);
        hd.setPadding(0, Ui.dp(10), 0, Ui.dp(4));
        hd.addView(cell(x, "라운드", 42, Ui.TX3, false));
        hd.addView(cell(x, "결과", 34, Ui.TX3, false));
        hd.addView(Ui.line(x, "상대", 10.5f, Ui.TX3, false), Ui.lpw(0, -2, 1));
        hd.addView(cell(x, "피해", 34, Ui.TX3, true));
        hd.addView(cell(x, "체력", 34, Ui.TX3, true));
        hd.addView(cell(x, "골드", 34, Ui.TX3, true));
        hd.addView(cell(x, "레벨", 30, Ui.TX3, true));
        c.addView(hd);
        prevHp = 100;
        for (int i = 0; i < rs.length(); i++) {
            JSONObject r = rs.optJSONObject(i); if (r == null) continue;
            int hp = r.optInt("health", prevHp), lost = prevHp - Math.max(0, hp);
            prevHp = hp;
            String oc = r.optString("outcome");
            LinearLayout row = Ui.row(x);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(4), 0, Ui.dp(4));
            boolean stageStart = r.optString("round").endsWith("-1");
            if (stageStart && i > 0) { View sep = new View(x); sep.setBackgroundColor(Ui.LN); c.addView(sep, Ui.lp(-1, Math.max(1, Ui.dp(0.5f)))); }
            row.addView(cell(x, r.optString("round"), 42, Ui.TX, true));
            if ("victory".equals(oc) || "defeat".equals(oc)) {
                boolean w = "victory".equals(oc);
                int st = r.optInt("streaks", 0);
                TextView t = Ui.tag(x, (w ? "승" : "패") + (st > 1 ? st : ""), w ? Ui.GOOD : Ui.BAD);
                LinearLayout tw = Ui.row(x); tw.addView(t);
                row.addView(tw, Ui.lp(Ui.dp(34), -2));
            } else row.addView(cell(x, "-", 34, Ui.TX3, false));
            String opp = r.optString("opponent");
            String tn = typeName(r);
            String os = !opp.isEmpty() ? "vs " + opp : tn;
            if (!opp.isEmpty() && "증강".equals(tn)) os += " · 증강";
            row.addView(Ui.line(x, os, 11.5f, opp.isEmpty() ? Ui.TX3 : Ui.TX2, false), Ui.lpw(0, -2, 1));
            row.addView(cell(x, lost > 0 ? "-" + lost : "", 34, Ui.BAD, true));
            row.addView(cell(x, String.valueOf(Math.max(0, hp)), 34, Ui.TX, true));
            row.addView(cell(x, r.has("gold") ? String.valueOf(r.optInt("gold")) : "", 34, Ui.STAR, true));
            row.addView(cell(x, r.has("level") ? String.valueOf(r.optInt("level")) : "", 30, Ui.TX2, true));
            c.addView(row);
        }
        TextView n = p.note("체력·골드·레벨은 그 라운드 시작 때 값, 피해는 앞 라운드보다 줄어든 체력. 상대 이름은 태그 없이 옴.");
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11 * Ui.scale);
        n.setPadding(0, Ui.dp(8), 0, 0);
        c.addView(n);
    }

    // ================= 판 돌아보기 (12-30 사용자) =================
    // 라운드 자료만으로 짚을 수 있는 것만 3~5줄: 레벨 시점 · 체력 크게 준 곳 · 리롤 가장 많이 · 골드 쌓아 둔 곳 · 이자 못 챙긴 곳

    private static void review(Panel p, LeaderboardFeature.Match m, JSONArray rs, LinearLayout box) {
        List<String[]> out = new ArrayList<>(); // [머리 글자, 내용, 색 구분 g/b/n]
        // 이 판 조합의 레벨업 시점(앱 조합 자료에 있으면) → 없으면 흔한 기준 (InfoFeature.LEVEL_STD)
        Data.Comp comp = myComp(p, m);
        int[][] std = InfoFeature.LEVEL_STD;
        String stdName = "흔한 기준";
        if (comp != null && comp.levelUpLv != null && comp.levelUpLv.length > 0) {
            List<int[]> l = new ArrayList<>();
            for (int i = 0; i < comp.levelUpLv.length; i++) {
                int o = InfoFeature.roundOrd(comp.levelUpAt[i]);
                if (o < 0) continue;
                String[] a = comp.levelUpAt[i].split("-");
                int st = Integer.parseInt(a[0].trim()), rd = Integer.parseInt(a[1].trim());
                l.add(new int[]{comp.levelUpLv[i], st, rd, st, rd});
            }
            if (!l.isEmpty()) { std = l.toArray(new int[0][]); stdName = comp.name + " 권장"; }
        }
        // 라운드 순번 · 레벨 · 골드 · 리롤 · 체력
        int lastOrd = -1, hp0 = 100, lowRollTotal = 0;
        boolean hasLv = false, hasGold = false;
        for (int i = 0; i < rs.length(); i++) {
            JSONObject r = rs.optJSONObject(i); if (r == null) continue;
            lastOrd = Math.max(lastOrd, InfoFeature.roundOrd(r.optString("round")));
            if (r.has("level")) hasLv = true;
            if (r.has("gold")) hasGold = true;
            if (r.has("level") && r.optInt("level") <= 7) lowRollTotal += r.optInt("reroll", 0);
        }
        // 1) 레벨: 기준보다 가장 많이 늦은 것 하나 (2라운드 이상 늦을 때만). 조합을 모르고 낮은 레벨에서 많이 돌린 판(리롤 덱으로 보임)은 비교 안 함
        boolean rerollDeck = comp == null && lowRollTotal >= 15;
        if (hasLv && !rerollDeck) {
            int worst = 0; String worstText = null;
            for (int[] sd : std) {
                int lv = sd[0], late = InfoFeature.roundOrd(sd[3], sd[4]);
                if (lv < 4 || lv > 9) continue;
                int reached = -1; String at = null;
                for (int i = 0; i < rs.length(); i++) {
                    JSONObject r = rs.optJSONObject(i); if (r == null || !r.has("level")) continue;
                    if (r.optInt("level") >= lv) { reached = InfoFeature.roundOrd(r.optString("round")); at = r.optString("round"); break; }
                }
                String base = stdName.equals("흔한 기준") ? InfoFeature.levelStdText(sd) : sd[1] + "-" + sd[2];
                if (reached >= 0) {
                    int gap = reached - late;
                    if (gap >= 2 && gap > worst) { worst = gap; worstText = lv + "레벨 " + at + " — " + stdName + "(" + base + ")보다 " + gap + "라운드 늦음"; }
                } else if (lastOrd - late >= 2 && lastOrd - late > worst) {
                    worst = lastOrd - late; worstText = lv + "레벨 못 감 — " + stdName + " " + base;
                }
            }
            if (worstText != null) out.add(new String[]{"레벨", worstText, "b"});
            else out.add(new String[]{"레벨", "레벨업 시점이 " + stdName + "과 비슷하거나 빠름", "g"});
        }
        // 2) 체력 크게 준 곳 3개 (라운드 상세 표의 「피해」 칸과 같은 기준)
        List<Object[]> drops = new ArrayList<>();
        for (int i = 0; i < rs.length(); i++) {
            JSONObject r = rs.optJSONObject(i); if (r == null) continue;
            int hp = r.optInt("health", hp0), lost = hp0 - Math.max(0, hp);
            hp0 = hp;
            if (lost > 0) drops.add(new Object[]{r.optString("round"), lost});
        }
        if (!drops.isEmpty()) {
            Collections.sort(drops, (a, b) -> (Integer) b[1] - (Integer) a[1]);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < drops.size() && i < 3; i++) sb.append(i > 0 ? " · " : "").append(drops.get(i)[0]).append(" −").append(drops.get(i)[1]);
            out.add(new String[]{"체력", "크게 준 곳 " + sb, "b"});
        }
        // 3) 리롤 가장 많이 한 라운드
        int peak = 0, total = 0; JSONObject pr = null;
        for (int i = 0; i < rs.length(); i++) {
            JSONObject r = rs.optJSONObject(i); if (r == null) continue;
            int n = r.optInt("reroll", 0); total += n;
            if (n > peak) { peak = n; pr = r; }
        }
        if (pr != null) out.add(new String[]{"리롤", "가장 많이 " + pr.optString("round") + " " + peak + "회" + (pr.has("level") ? " (" + pr.optInt("level") + "레벨)" : "") + " · 판 전체 " + total + "회", "n"});
        // 4) 골드: 50 이상 쌓아 둔 라운드 / 2~3 스테이지 10 미만(이자 0) 라운드
        if (hasGold) {
            int over = 0, low = 0; String firstOver = null, firstLow = null;
            for (int i = 0; i < rs.length(); i++) {
                JSONObject r = rs.optJSONObject(i); if (r == null || !r.has("gold")) continue;
                String rd = r.optString("round");
                int g = r.optInt("gold");
                if (g >= 50) { over++; if (firstOver == null) firstOver = rd; }
                int o = InfoFeature.roundOrd(rd);
                if (o >= InfoFeature.roundOrd(2, 1) && o < InfoFeature.roundOrd(4, 1) && g < 10) { low++; if (firstLow == null) firstLow = rd; }
            }
            if (over >= 3) out.add(new String[]{"골드", "50골드 넘게 쌓아 둔 라운드 " + over + "개 (" + firstOver + "부터) — 이자는 5에서 멈춤", "n"});
            if (low >= 3) out.add(new String[]{"이자", "2~3 스테이지에 10골드 미만으로 시작한 라운드 " + low + "개 (" + firstLow + "부터) — 이자 0", "b"});
        }
        if (out.isEmpty()) return;
        LinearLayout c = p.card(box, "판 돌아보기", who(m) + " 기준 · 라운드 자료로 자동 짚기");
        Context x = p.ctx;
        for (int i = 0; i < out.size() && i < 5; i++) {
            String[] e = out.get(i);
            LinearLayout row = Ui.row(x);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(3), 0, Ui.dp(3));
            TextView t = Ui.tag(x, e[0], "g".equals(e[2]) ? Ui.GOOD : "b".equals(e[2]) ? Ui.BAD : Ui.TX2);
            t.setGravity(Gravity.CENTER);
            row.addView(t, Ui.margins(Ui.lp(Ui.dp(40), -2), 0, 0, 8, 0));
            row.addView(Ui.line(x, e[1], 12.5f, Ui.TX, false), Ui.lpw(0, -2, 1));
            c.addView(row);
        }
        TextView n = p.note((rerollDeck ? "낮은 레벨에서 많이 돌린 판이라 레벨 비교는 뺌. " : "")
                + "레벨 비교 = " + (stdName.equals("흔한 기준") ? "흔한 기준(정보 탭 「운영 기초」)" : "이 판 조합의 앱 자료") + ". 체력·골드·레벨은 그 라운드 시작 때 값.");
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11 * Ui.scale);
        n.setPadding(0, Ui.dp(6), 0, 0);
        c.addView(n);
    }

    /** 이 판 내 덱 → 가장 비슷한 앱 조합 (RankerMine.matchComp, 없으면 null) (12-30 사용자) */
    private static Data.Comp myComp(Panel p, LeaderboardFeature.Match m) {
        if (p.data == null || m.data == null || m.mePuuid == null) return null;
        JSONArray ps = m.data.optJSONArray("participants");
        if (ps != null) for (int i = 0; i < ps.length(); i++) {
            JSONObject pt = ps.optJSONObject(i);
            if (pt != null && m.mePuuid.equals(pt.optString("puuid"))) return RankerMine.matchComp(p.data, pt);
        }
        return null;
    }

    private static TextView cell(Context x, String s, int wDp, int color, boolean right) {
        TextView t = Ui.line(x, s, 11.5f, color, false);
        t.setGravity(right ? Gravity.END : Gravity.START);
        t.setLayoutParams(Ui.lp(Ui.dp(wDp), -2));
        return t;
    }

    // ================= 라운드 그래프 =================

    static final int[] COLORS = {0xFF4FA3FF, 0xFFFF6B6B, 0xFF5BD68A, 0xFFFFC145, 0xFFB06BEA, 0xFF3FD1D1, 0xFFFF8FD0, 0xFFB0B4BE};

    private static void graph(Panel p, LeaderboardFeature.Match m, JSONArray rs, LinearLayout c) {
        // rosters 가 있는 라운드만 x 축. 사람 = 이름 (태그 없음)
        List<String> xs = new ArrayList<>();
        LinkedHashMap<String, List<int[]>> per = new LinkedHashMap<>(); // 이름 → [x 순번, 체력, 순위]
        for (int i = 0; i < rs.length(); i++) {
            JSONObject r = rs.optJSONObject(i); if (r == null) continue;
            JSONArray ro = r.optJSONArray("rosters");
            if (ro == null || ro.length() == 0) continue;
            int xi = xs.size(); xs.add(r.optString("round"));
            for (int k = 0; k < ro.length(); k++) {
                JSONArray e = ro.optJSONArray(k); if (e == null) continue;
                String n = e.optString(0);
                List<int[]> l = per.get(n);
                if (l == null) { l = new ArrayList<>(); per.put(n, l); }
                l.add(new int[]{xi, Math.max(0, e.optInt(2)), e.optInt(1)});
            }
        }
        if (xs.size() < 2 || per.isEmpty()) { c.addView(p.note("자료 없음 — 이 판에는 라운드별 8명 체력 자료가 없습니다.")); return; }
        String me = who(m);
        // 마지막 라운드 순위 순으로 정렬 → 색 고정
        List<String> names = new ArrayList<>(per.keySet());
        Collections.sort(names, (a, b) -> last(per.get(a))[2] - last(per.get(b))[2]);
        String[][] opts = {{"hp", "체력"}, {"rank", "순위"}};
        c.addView(p.chipRow(opts, graphRank ? "rank" : "hp", i -> graphRank = i == 1), Ui.margins(Ui.lp(-2, -2), 0, 2, 0, 6));
        Graph g = new Graph(p.ctx);
        g.xs = xs; g.rankMode = graphRank;
        for (int i = 0; i < names.size(); i++) {
            String n = names.get(i);
            g.series.add(per.get(n));
            g.colors.add(COLORS[i % COLORS.length]);
            g.mine.add(norm(n).equals(norm(me)));
            g.names.add(n);
        }
        c.addView(g, Ui.lp(-1, Ui.dp(190)));
        // 범례: 색 · 이름 · 마지막 체력
        LinearLayout lg = Ui.col(p.ctx);
        lg.setPadding(0, Ui.dp(6), 0, 0);
        LinearLayout row = null;
        for (int i = 0; i < names.size(); i++) {
            if (i % 2 == 0) { row = Ui.row(p.ctx); lg.addView(row); }
            int[] l = last(per.get(names.get(i)));
            boolean mine = g.mine.get(i);
            LinearLayout it = Ui.row(p.ctx);
            it.setGravity(Gravity.CENTER_VERTICAL);
            it.setPadding(0, Ui.dp(2), 0, Ui.dp(2));
            View sw = new View(p.ctx); sw.setBackground(Ui.round(g.colors.get(i), 2));
            it.addView(sw, Ui.margins(Ui.lp(Ui.dp(mine ? 14 : 10), Ui.dp(mine ? 4 : 3)), 0, 0, 5, 0));
            it.addView(Ui.line(p.ctx, names.get(i), 11.5f, mine ? Ui.TX : Ui.TX2, mine), Ui.lpw(0, -2, 1));
            it.addView(Ui.line(p.ctx, l[1] + "  ", 11, Ui.TX3, false));
            row.addView(it, Ui.lpw(0, -2, 1));
        }
        c.addView(lg);
        TextView n = p.note("그래프를 누르면 그 라운드 값. 굵은 선 = " + me + ". 순위 = 그 라운드 체력 순위.");
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11 * Ui.scale);
        n.setPadding(0, Ui.dp(6), 0, 0);
        c.addView(n);
    }

    private static int[] last(List<int[]> l) { return l.get(l.size() - 1); }

    /** 8명 꺾은선 (체력 0~100 또는 순위 1~8, 순위는 위가 1등) */
    static final class Graph extends View {
        List<String> xs = new ArrayList<>(), names = new ArrayList<>();
        final List<List<int[]>> series = new ArrayList<>();
        final List<Integer> colors = new ArrayList<>();
        final List<Boolean> mine = new ArrayList<>();
        boolean rankMode;
        int sel = -1;
        private final Paint pn = new Paint(Paint.ANTI_ALIAS_FLAG), tx = new Paint(Paint.ANTI_ALIAS_FLAG);

        Graph(Context c) { super(c); }

        private float sp(float v) { return v * getResources().getDisplayMetrics().scaledDensity * Ui.scale; }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float l = Ui.dp(24), r = Ui.dp(6), t = Ui.dp(sel >= 0 ? 16 : 6), b = Ui.dp(18);
            float gw = w - l - r, gh = h - t - b;
            int n = xs.size();
            tx.setTextSize(sp(9.5f));
            tx.setColor(Ui.TX3);
            pn.setStyle(Paint.Style.STROKE);
            pn.setStrokeWidth(Math.max(1, Ui.dp(0.5f)));
            pn.setColor(Ui.LN);
            int[] ticks = rankMode ? new int[]{1, 4, 8} : new int[]{0, 50, 100};
            for (int v : ticks) {
                float y = yOf(v, t, gh);
                cv.drawLine(l, y, w - r, y, pn);
                tx.setTextAlign(Paint.Align.RIGHT);
                cv.drawText(String.valueOf(v), l - Ui.dp(4), y + sp(3.5f), tx);
            }
            // x 라벨: 스테이지 첫 라운드(x-1)만
            tx.setTextAlign(Paint.Align.CENTER);
            for (int i = 0; i < n; i++) {
                String s = xs.get(i);
                if (!s.endsWith("-1") && i != 0) continue;
                cv.drawText(s, xOf(i, l, gw, n), h - Ui.dp(4), tx);
            }
            // 선: 내 선은 맨 나중에 굵게
            for (int pass = 0; pass < 2; pass++) for (int k = 0; k < series.size(); k++) {
                boolean me = mine.get(k);
                if ((pass == 1) != me) continue;
                List<int[]> sr = series.get(k);
                Path path = new Path();
                for (int i = 0; i < sr.size(); i++) {
                    int[] e = sr.get(i);
                    float x = xOf(e[0], l, gw, n), y = yOf(rankMode ? e[2] : e[1], t, gh);
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                pn.setColor(colors.get(k));
                pn.setAlpha(me || sel < 0 ? 255 : 200);
                pn.setStrokeWidth(Ui.dp(me ? 3f : 1.3f));
                cv.drawPath(path, pn);
            }
            pn.setAlpha(255);
            if (sel >= 0 && sel < n) {
                float x = xOf(sel, l, gw, n);
                pn.setColor(Ui.TX3); pn.setStrokeWidth(Math.max(1, Ui.dp(0.7f)));
                cv.drawLine(x, t, x, t + gh, pn);
                StringBuilder sb = new StringBuilder(xs.get(sel));
                for (int k = 0; k < series.size(); k++) if (mine.get(k)) for (int[] e : series.get(k)) if (e[0] == sel) sb.append("  체력 ").append(e[1]).append(" · ").append(e[2]).append("위");
                tx.setColor(Ui.TX); tx.setTextAlign(Paint.Align.LEFT);
                cv.drawText(sb.toString(), l, t - Ui.dp(5), tx);
                Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
                for (int k = 0; k < series.size(); k++) for (int[] e : series.get(k)) if (e[0] == sel) {
                    dot.setColor(colors.get(k));
                    cv.drawCircle(x, yOf(rankMode ? e[2] : e[1], t, gh), Ui.dp(mine.get(k) ? 3.5f : 2.2f), dot);
                }
            }
        }

        private float xOf(int i, float l, float gw, int n) { return l + (n <= 1 ? 0 : gw * i / (n - 1)); }
        private float yOf(int v, float t, float gh) {
            return rankMode ? t + gh * (v - 1) / 7f : t + gh * (1 - Math.max(0, Math.min(100, v)) / 100f);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int n = xs.size();
            if (n < 2) return false;
            float l = Ui.dp(24), gw = getWidth() - l - Ui.dp(6);
            int i = Math.round((e.getX() - l) / gw * (n - 1));
            sel = Math.max(0, Math.min(n - 1, i));
            getParent().requestDisallowInterceptTouchEvent(e.getActionMasked() != MotionEvent.ACTION_UP);
            invalidate();
            if (e.getActionMasked() == MotionEvent.ACTION_UP) performClick();
            return true;
        }

        @Override public boolean performClick() { return super.performClick(); }
    }

    // ================= 리롤 분석 =================

    private static void reroll(Panel p, JSONArray rs, LinearLayout c) {
        Context x = p.ctx;
        int total = 0, peak = 0; String peakR = "-";
        Map<String, Integer> byStage = new LinkedHashMap<>();
        for (int i = 0; i < rs.length(); i++) {
            JSONObject r = rs.optJSONObject(i); if (r == null) continue;
            int n = r.optInt("reroll", 0);
            total += n;
            if (n > peak) { peak = n; peakR = r.optString("round"); }
            String st = r.optString("round");
            st = st.contains("-") ? st.substring(0, st.indexOf('-')) : st;
            byStage.put(st, (byStage.containsKey(st) ? byStage.get(st) : 0) + n);
        }
        c.addView(p.statStrip(new String[][]{{String.valueOf(total), "리롤 횟수"}, {String.valueOf(total * 2), "리롤 골드"}, {peak > 0 ? peakR : "-", "가장 많이 돌린 라운드"}},
                new int[]{Ui.TX, Ui.STAR, Ui.TX}));
        if (total == 0) { c.addView(p.note("이 판에는 리롤 기록이 없습니다.")); return; }
        // 스테이지별 막대
        LinearLayout sc = Ui.col(x);
        sc.setPadding(0, Ui.dp(10), 0, Ui.dp(4));
        sc.addView(Ui.line(x, "스테이지별", 11, Ui.TX3, true));
        int max = 1;
        for (int v : byStage.values()) max = Math.max(max, v);
        for (Map.Entry<String, Integer> e : byStage.entrySet()) {
            if (e.getValue() == 0) continue;
            sc.addView(bar(x, e.getKey() + " 스테이지", e.getValue(), max, e.getValue() + "회 · " + e.getValue() * 2 + "골드"));
        }
        c.addView(sc);
        // 라운드별 줄
        LinearLayout hd = Ui.row(x);
        hd.setPadding(0, Ui.dp(8), 0, Ui.dp(4));
        hd.addView(cell(x, "라운드", 42, Ui.TX3, false));
        hd.addView(Ui.line(x, "리롤", 10.5f, Ui.TX3, false), Ui.lpw(0, -2, 1));
        hd.addView(cell(x, "쓴 골드", 46, Ui.TX3, true));
        hd.addView(cell(x, "남은 골드", 52, Ui.TX3, true));
        hd.addView(cell(x, "레벨", 30, Ui.TX3, true));
        c.addView(hd);
        int maxR = Math.max(1, peak);
        for (int i = 0; i < rs.length(); i++) {
            JSONObject r = rs.optJSONObject(i); if (r == null) continue;
            int n = r.optInt("reroll", 0);
            if (n <= 0) continue;
            LinearLayout row = Ui.row(x);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(3), 0, Ui.dp(3));
            row.addView(cell(x, r.optString("round"), 42, Ui.TX, true));
            LinearLayout bw = Ui.row(x); bw.setGravity(Gravity.CENTER_VERTICAL);
            View b = new View(x); b.setBackground(Ui.round(Ui.AC, 3));
            bw.addView(b, Ui.lp(Math.max(Ui.dp(3), Ui.dp(90) * n / maxR), Ui.dp(8)));
            bw.addView(Ui.line(x, " " + n + "회", 11, Ui.TX2, false));
            row.addView(bw, Ui.lpw(0, -2, 1));
            row.addView(cell(x, String.valueOf(n * 2), 46, Ui.STAR, true));
            row.addView(cell(x, r.has("gold") ? String.valueOf(r.optInt("gold")) : "", 52, Ui.TX, true));
            row.addView(cell(x, r.has("level") ? String.valueOf(r.optInt("level")) : "", 30, Ui.TX2, true));
            c.addView(row);
        }
        TextView n = p.note("리롤 1회 = 2골드로 계산. 남은 골드·레벨은 그 라운드 시작 때 값.");
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11 * Ui.scale);
        n.setPadding(0, Ui.dp(8), 0, 0);
        c.addView(n);
    }

    private static View bar(Context x, String label, int v, int max, String right) {
        LinearLayout row = Ui.row(x);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(3), 0, Ui.dp(3));
        row.addView(cell(x, label, 70, Ui.TX2, false));
        LinearLayout bw = Ui.row(x);
        View b = new View(x); b.setBackground(Ui.round(Ui.AC, 3));
        bw.addView(b, Ui.lp(Math.max(Ui.dp(3), Ui.dp(120) * v / max), Ui.dp(9)));
        row.addView(bw, Ui.lpw(0, -2, 1));
        row.addView(Ui.line(x, right, 11, Ui.TX, false));
        return row;
    }

    // ================= 로비 정찰 =================

    static final class Scout {
        static String src = "lobby";           // lobby (이 판 7명) / live (진행 중 게임) / input (직접 입력)
        static String input = "";
        static final List<String[]> inputList = new ArrayList<>();   // [지역, 이름, 태그]
        /** 진행 중 게임 찾기 결과 */
        static boolean liveLoading; static String liveMsg; static final List<String[]> liveList = new ArrayList<>(); static long liveAt;
        static String liveKey; // 내 아이디가 여럿일 때 고른 것 (없으면 첫 번째)
        static final class Card { String r, n, t; JSONObject lg; List<JSONObject> games; boolean loading; String err; long at; }
        static final Map<String, Card> cards = new HashMap<>();

        static void draw(Panel p, LeaderboardFeature.Match m, LinearLayout box, Runnable refresh) {
            String[][] opts = {{"lobby", "이 판 로비"}, {"live", "진행 중 게임"}, {"input", "직접 입력"}};
            box.addView(p.chipRow(opts, src, i -> src = opts[i][0]), Ui.margins(Ui.lp(-2, -2), 0, 0, 0, 8));
            List<String[]> list = new ArrayList<>();
            String region = m.region;
            if ("lobby".equals(src)) {
                if (m.data == null) {
                    // 판 상세를 못 받았으면 「다시 시도」 (지우면 다시 그릴 때 loadMatch 가 다시 받음) (12-28 사용자)
                    if (m.err != null && !m.loading) LeaderboardFeature.errorBox(p, box, m.err, () -> { m.err = null; refresh.run(); });
                    else box.addView(p.note(m.loading ? "판 상세 불러오는 중…" : "판 상세를 먼저 불러와야 합니다."));
                    return;
                }
                JSONArray ps = m.data.optJSONArray("participants");
                if (ps != null) for (int i = 0; i < ps.length(); i++) {
                    JSONObject pt = ps.optJSONObject(i); if (pt == null) continue;
                    String pu = pt.optString("puuid");
                    if (pu.equals(m.mePuuid)) continue;
                    JSONObject s = m.sum.get(pu);
                    if (s == null || s.optString("gameName").isEmpty()) continue;
                    list.add(new String[]{region, s.optString("gameName"), s.optString("tagLine")});
                }
            } else if ("live".equals(src)) {
                List<RankerMine.Id> mines = RankerMine.mines(p.ctx);
                RankerMine.Id me = liveKey == null ? null : RankerMine.mineOf(p.ctx, liveKey);
                if (me == null && !mines.isEmpty()) me = mines.get(0);
                LinearLayout c = p.card(box, "진행 중 게임", me == null ? "「내 아이디」가 없습니다" : "내 아이디 " + me.show());
                if (me == null) {
                    c.addView(p.note("사람 상세에서 「내 아이디로」를 눌러 저장하거나, 「직접 입력」에 로비 사람을 넣으세요."));
                    return;
                }
                if (mines.size() > 1) { // 어느 아이디로 찾을지
                    LinearLayout pick = Ui.row(p.ctx);
                    for (RankerMine.Id i : mines) {
                        TextView ch = Ui.chip(p.ctx, i.n, i.key().equals(me.key()));
                        String k = i.key();
                        ch.setOnClickListener(x -> { if (!liveLoading && !k.equals(liveKey)) { liveKey = k; liveAt = 0; liveMsg = null; liveList.clear(); refresh.run(); } });
                        pick.addView(ch, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
                    }
                    c.addView(p.hscroll(pick), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
                }
                final RankerMine.Id fme = me;
                // 찾은 지 2분 지났으면 다시 찾음 (몇 시간 전 결과를 계속 보여 주던 것) (12-28 사용자)
                if (!liveLoading && (liveAt == 0 || System.currentTimeMillis() - liveAt > 2 * 60_000L)) findLive(fme, refresh);
                if (liveLoading) { c.addView(p.note("진행 중 게임 찾는 중… (lolchess 관전 자료)")); return; }
                if (liveMsg != null) c.addView(p.note(liveMsg));
                TextView again = Ui.button(p.ctx, "다시 찾기");
                again.setOnClickListener(x -> { liveAt = 0; findLive(fme, refresh); refresh.run(); });
                c.addView(again, Ui.margins(Ui.lp(-2, -2), 0, 8, 0, 0));
                list.addAll(liveList);
                region = me.r;
            } else {
                inputBox(p, box, m.region, refresh);
                list.addAll(inputList);
            }
            if (list.isEmpty()) return;
            for (String[] w : list) {
                Card cd = card(w[0], w[1], w[2], refresh);
                cardView(p, box, cd);
            }
        }

        private static void inputBox(Panel p, LinearLayout box, String region, Runnable refresh) {
            LinearLayout c = p.card(box, "로비 사람 넣기", "이름#태그 한 줄에 한 명 · 최대 7명 · 붙여넣기 됨");
            EditText e = new EditText(p.ctx);
            e.setText(input);
            e.setMinLines(3);
            e.setMaxLines(8);
            e.setGravity(Gravity.TOP | Gravity.START);
            e.setBackground(Ui.round(Ui.BG2, 8));
            e.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(8), Ui.dp(6));
            e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13 * Ui.scale);
            e.setTextColor(Ui.TX);
            e.setHintTextColor(Ui.TX3);
            e.setHint("이름#KR1\n이름#태그\n…");
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
            e.setOnTouchListener((x, ev) -> { if (ev.getActionMasked() == MotionEvent.ACTION_UP) p.startTyping(e); return false; });
            e.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence q, int a, int b, int c2) {}
                public void onTextChanged(CharSequence q, int a, int b, int c2) {}
                public void afterTextChanged(android.text.Editable q) { input = q.toString(); }
            });
            c.addView(e, Ui.lp(-1, -2));
            LinearLayout br = Ui.row(p.ctx);
            TextView go = Ui.primary(p.ctx, "정찰");
            go.setOnClickListener(x -> {
                input = e.getText().toString();
                inputList.clear();
                for (String line : input.split("[\\n,;]")) {
                    String s = line.trim();
                    if (s.isEmpty()) continue;
                    int k = s.lastIndexOf('#');
                    String n = k > 0 ? s.substring(0, k).trim() : s, t = k > 0 ? s.substring(k + 1).trim() : LeaderboardFeature.defaultTag(region);
                    if (n.isEmpty() || t.isEmpty()) continue;
                    inputList.add(new String[]{region, n, t});
                    if (inputList.size() >= 7) break;
                }
                p.hideKeyboard();
                refresh.run();
            });
            br.addView(go);
            TextView clr = Ui.button(p.ctx, "지우기");
            clr.setOnClickListener(x -> { input = ""; inputList.clear(); e.setText(""); refresh.run(); });
            br.addView(clr, Ui.margins(Ui.lp(-2, -2), 8, 0, 0, 0));
            c.addView(br, Ui.margins(Ui.lp(-2, -2), 0, 8, 0, 0));
            if (!inputList.isEmpty()) {
                TextView n = p.note("태그를 안 쓰면 " + LeaderboardFeature.defaultTag(region) + " 로 찾습니다.");
                n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11 * Ui.scale);
                n.setPadding(0, Ui.dp(6), 0, 0);
                c.addView(n);
            }
        }

        /** 진행 중 게임: GET /rpc/spectator/{지역}/{이름-태그}. retryAfter(ms) 가 오면 기다렸다 다시 (최대 6번). spectator 가 없으면 게임 중 아님.
         *  (lolchess 프로필 화면과 같은 호출 — 이름 칸은 spectator.participants[].summoner.gameName/tagLine) */
        private static void findLive(RankerMine.Id me, Runnable refresh) {
            liveLoading = true; liveMsg = null;
            new Thread(() -> {
                String msg = null; List<String[]> out = new ArrayList<>();
                try {
                    // 웹 관전 화면과 같은 순서: 같은 주소를 부르고, retryAfter(ms) 가 오면 그만큼 기다렸다 같은 주소를 다시 부름.
                    // 끝 응답에 spectator 가 있으면 게임 중, retryAfter·spectator 둘 다 없으면({shard, name} 만) 게임 중 아님
                    JSONObject o = null;
                    for (int k = 0; k < 6; k++) {
                        o = get(LeaderboardFeature.SUM.replace("/summoners/", "/rpc/spectator/") + me.r + "/" + enc(me.n + "-" + me.t));
                        long ra = o.optLong("retryAfter", 0);
                        if (ra <= 0) break;
                        Thread.sleep(Math.max(500, Math.min(5000, ra)));
                    }
                    JSONObject sp = o == null ? null : o.optJSONObject("spectator");
                    if (sp == null && o != null && o.optLong("retryAfter", 0) > 0) msg = "아직 확인 중입니다. 잠시 뒤 다시 눌러 주세요.";
                    else if (sp == null) msg = "지금 진행 중인 게임이 없습니다. (게임이 시작되고 1~2분 뒤부터 잡힘)";
                    else {
                        JSONArray ps = sp.optJSONArray("participants");
                        int unknown = 0;
                        if (ps != null) for (int i = 0; i < ps.length(); i++) {
                            JSONObject x = ps.optJSONObject(i); if (x == null) continue;
                            // lolchess 화면과 같이 participants[].summoner.gameName / tagLine (없으면 summoner.name)
                            JSONObject su = x.optJSONObject("summoner");
                            if (su != null) x = su;
                            String n = x.optString("gameName", ""), t = x.optString("tagLine", "");
                            if (n.isEmpty()) n = x.optString("name", "");
                            String rid = x.optString("riotId", "");
                            if (n.isEmpty() && rid.contains("#")) { n = rid.substring(0, rid.lastIndexOf('#')); t = rid.substring(rid.lastIndexOf('#') + 1); }
                            if (n.isEmpty()) { unknown++; continue; }
                            if (norm(n).equals(norm(me.n)) && norm(t).equals(norm(me.t))) continue;
                            out.add(new String[]{me.r, n, t});
                        }
                        msg = "진행 중 게임 " + (out.size() + unknown) + "명" + (unknown > 0 ? " (이름 모르는 " + unknown + "명 빠짐)" : "");
                    }
                } catch (Exception e) { msg = e instanceof java.io.IOException && "HTTP 404".equals(e.getMessage()) ? "lolchess 에 없는 이름입니다." : errText(e); }
                final String fm = msg;
                main.post(() -> { liveLoading = false; liveAt = System.currentTimeMillis(); liveMsg = fm; liveList.clear(); liveList.addAll(out); refresh.run(); });
            }, "fw-scout-live").start();
        }

        private static Card card(String r, String n, String t, Runnable refresh) {
            String k = LeaderboardFeature.Who.key(r, n, t);
            Card c = cards.get(k);
            if (c == null) { if (cards.size() > 60) cards.clear(); c = new Card(); c.r = r; c.n = n; c.t = t; cards.put(k, c); }
            if (!c.loading && c.err == null && (c.at == 0 || System.currentTimeMillis() - c.at > LeaderboardFeature.CACHE_MS)) {
                c.loading = true;
                Card fc = c;
                pool.execute(() -> {
                    JSONObject lg = null; List<JSONObject> games = new ArrayList<>(); String err = null;
                    try {
                        String base = LeaderboardFeature.SUM + r + "/" + enc(n + "-" + t);
                        JSONObject prof = get(base + "/profile?hl=ko");
                        JSONArray ls = prof.optJSONArray("summonerLeagues");
                        if (ls != null) for (int i = 0; i < ls.length(); i++) {
                            JSONObject o = ls.optJSONObject(i);
                            if (o != null && o.optInt("queueId") == 1100 && (lg == null || o.optString("season").compareTo(lg.optString("season")) >= 0)) lg = o;
                        }
                        JSONObject su = prof.optJSONObject("summoner");
                        String pu = su == null ? null : su.optString("puuid", null);
                        JSONObject g = get(base + "/matches?hl=ko&page=1&size=10");
                        if (pu == null) { // 프로필에 없으면 이름으로
                            JSONArray ss = g.optJSONArray("summoners");
                            if (ss != null) for (int i = 0; i < ss.length(); i++) {
                                JSONObject s = ss.optJSONObject(i);
                                if (s != null && norm(s.optString("gameName")).equals(norm(n)) && norm(s.optString("tagLine")).equals(norm(t))) { pu = s.optString("puuid"); break; }
                            }
                        }
                        JSONArray ms = g.optJSONArray("matches");
                        if (ms != null && pu != null) for (int i = 0; i < ms.length(); i++) {
                            JSONArray ps = ms.optJSONObject(i) == null ? null : ms.optJSONObject(i).optJSONArray("participants");
                            if (ps != null) for (int k2 = 0; k2 < ps.length(); k2++) {
                                JSONObject x = ps.optJSONObject(k2);
                                if (x != null && pu.equals(x.optString("puuid"))) { x.put("queueId", ms.optJSONObject(i).optInt("queueId")); games.add(x); break; }
                            }
                        }
                    } catch (Exception e) { err = e instanceof java.io.IOException && "HTTP 404".equals(e.getMessage()) ? "lolchess 에 없는 이름" : errText(e); }
                    final JSONObject flg = lg; final String fe = err;
                    main.post(() -> { fc.loading = false; fc.err = fe; fc.lg = flg; fc.games = games; fc.at = System.currentTimeMillis(); refresh.run(); });
                });
            }
            return c;
        }

        private static void cardView(Panel p, LinearLayout box, Card cd) {
            Context x = p.ctx;
            LinearLayout c = p.card(box, null, null);
            LinearLayout top = Ui.row(x);
            top.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout nc = Ui.col(x);
            LinearLayout nr = Ui.row(x);
            nr.addView(Ui.line(x, cd.n, 13.5f, Ui.TX, true));
            nr.addView(Ui.line(x, " #" + cd.t, 10.5f, Ui.TX3, false));
            nc.addView(nr);
            LinearLayout sr = Ui.row(x);
            sr.setPadding(0, Ui.dp(2), 0, 0);
            if (cd.loading && cd.games == null) sr.addView(Ui.line(x, "불러오는 중…", 11.5f, Ui.TX3, false));
            else if (cd.err != null) {
                sr.addView(Ui.line(x, cd.err + "  ", 11.5f, Ui.BAD, false));
                TextView again = Ui.line(x, "다시", 11.5f, Ui.AC, true);
                again.setOnClickListener(v -> { cd.err = null; cd.at = 0; p.render(); });
                sr.addView(again);
            } else if (cd.lg != null) {
                String tr = cd.lg.optString("tier");
                String ts = LeaderboardFeature.tierShort(tr, cd.lg.optString("rank"));
                if (!tr.isEmpty()) top.addView(LeaderboardFeature.emblemView(x, tr, cd.lg.optString("rank"), 28), Ui.margins(Ui.lp(Ui.dp(28), Ui.dp(28)), 0, 0, 8, 0));
                sr.addView(Ui.line(x, (ts.isEmpty() ? tr : ts) + "  ", 11.5f, LeaderboardFeature.tierColor(tr), true));
                if (cd.lg.has("leaguePoints")) sr.addView(Ui.line(x, String.format(Locale.ROOT, "%,d LP", cd.lg.optInt("leaguePoints")), 11.5f, Ui.TX2, false));
            } else sr.addView(Ui.line(x, "랭크 없음", 11.5f, Ui.TX3, false));
            nc.addView(sr);
            top.addView(nc, Ui.lpw(0, -2, 1));
            // 오른쪽: 최근 10판 평균 등수
            if (cd.games != null && !cd.games.isEmpty()) {
                float sum = 0; int top4 = 0;
                for (JSONObject g : cd.games) { int pl = g.optInt("placement"); sum += pl; if (pl <= 4) top4++; }
                float avg = sum / cd.games.size();
                LinearLayout rc = Ui.col(x);
                rc.setGravity(Gravity.END);
                rc.addView(Ui.line(x, String.format(Locale.ROOT, "%.2f", avg), 16, LeaderboardFeature.avgPlaceColor(avg), true));
                rc.addView(Ui.line(x, "최근 " + cd.games.size() + "판 평균 · 순방 " + top4, 10, Ui.TX3, false));
                top.addView(rc);
            }
            c.addView(top);
            if (cd.games == null || cd.games.isEmpty()) return;
            // 최근 등수 점
            LinearLayout dots = Ui.row(x);
            dots.setPadding(0, Ui.dp(6), 0, 0);
            for (JSONObject g : cd.games) {
                int pl = g.optInt("placement");
                TextView d = Ui.line(x, String.valueOf(pl), 10.5f, LeaderboardFeature.placeColor(pl), true);
                d.setGravity(Gravity.CENTER);
                d.setBackground(Ui.roundStroke(Ui.BG2, LeaderboardFeature.placeColor(pl), 10));
                dots.addView(d, Ui.margins(Ui.lp(Ui.dp(20), Ui.dp(20)), 0, 0, 3, 0));
            }
            c.addView(dots);
            // 자주 하는 조합 2개: 판마다 가장 높은 단계 특성(같으면 유닛 수 많은 것) → 많이 나온 순
            Map<String, int[]> cnt = new LinkedHashMap<>();
            for (JSONObject g : cd.games) {
                JSONObject best = mainTrait(g);
                if (best == null) continue;
                String key = best.optString("name");
                int[] v = cnt.get(key);
                if (v == null) { v = new int[2]; cnt.put(key, v); }
                v[0]++; v[1] = Math.max(v[1], best.optInt("num_units"));
            }
            List<Map.Entry<String, int[]>> es = new ArrayList<>(cnt.entrySet());
            Collections.sort(es, (a, b) -> b.getValue()[0] - a.getValue()[0]);
            if (!es.isEmpty()) {
                LinearLayout cr = new Widgets.WrapRow(x, false); // 좁으면 둘째 조합 태그를 다음 줄로
                cr.setGravity(Gravity.CENTER_VERTICAL);
                cr.setPadding(0, Ui.dp(6), 0, 0);
                cr.addView(Ui.line(x, "자주 하는 조합  ", 11, Ui.TX3, false));
                for (int i = 0; i < es.size() && i < 2; i++) {
                    Data.Trait dt = p.data == null ? null : p.data.traits.get(es.get(i).getKey());
                    String nm = dt == null ? es.get(i).getKey().replaceAll("^[A-Za-z]+\\d*_", "").replaceAll("\\d+$", "") : dt.name;
                    cr.addView(Ui.tag(x, nm + " ×" + es.get(i).getValue()[0], i == 0 ? Ui.AC : Ui.TX2), Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
                }
                c.addView(cr);
            }
            // 최근 덱 (가장 최근 판)
            JSONObject b = boardOf(cd.games.get(0));
            TextView lt = Ui.line(x, "최근 덱 · #" + cd.games.get(0).optInt("placement"), 11, Ui.TX3, false);
            lt.setPadding(0, Ui.dp(6), 0, Ui.dp(2));
            c.addView(lt);
            DeckFinderFeature df = deckView(p);
            c.addView(df.traitChips(b.optJSONArray("traits")));
            c.addView(df.units(b), Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
        }

        // 패널마다 하나 (예전엔 정적 칸에 패널을 붙잡아 두어, 서비스를 끈 뒤에도 끈 패널·서비스가 메모리에 남았음)
        private static DeckFinderFeature deckView(Panel p) { if (p.matchDeck == null) p.matchDeck = new DeckFinderFeature(p); return p.matchDeck; }

        private static JSONObject mainTrait(JSONObject g) {
            JSONArray tr = g.optJSONArray("traits");
            JSONObject best = null;
            if (tr != null) for (int i = 0; i < tr.length(); i++) {
                JSONObject t = tr.optJSONObject(i);
                if (t == null || t.optInt("style") <= 0) continue;
                if (best == null || t.optInt("style") > best.optInt("style") || (t.optInt("style") == best.optInt("style") && t.optInt("num_units") > best.optInt("num_units"))) best = t;
            }
            return best;
        }

        /** LeaderboardFeature.boardOf 와 같은 변환 (참가 정보 → 상징 덱 보드 모양) */
        private static JSONObject boardOf(JSONObject g) {
            JSONObject board = new JSONObject();
            try {
                JSONArray cs = new JSONArray(), ts = new JSONArray();
                JSONArray us = g.optJSONArray("units");
                if (us != null) for (int i = 0; i < us.length(); i++) {
                    JSONObject u = us.optJSONObject(i); if (u == null) continue;
                    JSONObject o = new JSONObject();
                    o.put("key", u.optString("character_id"));
                    o.put("tier", u.optInt("tier", 1));
                    JSONArray its = u.optJSONArray("items");
                    if (its != null) o.put("items", its);
                    cs.put(o);
                }
                JSONArray tr = g.optJSONArray("traits");
                if (tr != null) for (int i = 0; i < tr.length(); i++) {
                    JSONObject t = tr.optJSONObject(i); if (t == null) continue;
                    JSONObject o = new JSONObject();
                    o.put("key", t.optString("name"));
                    o.put("style", t.optInt("style"));
                    o.put("numUnits", t.optInt("num_units"));
                    ts.put(o);
                }
                board.put("champions", cs);
                board.put("traits", ts);
            } catch (Exception ignore) {}
            return board;
        }
    }

    // ================= 요청 =================

    private static String norm(String s) { return s == null ? "" : s.replace(" ", "").toLowerCase(Locale.ROOT); }

    private static String enc(String s) {
        try { return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20"); }
        catch (Exception e) { return s; }
    }

    private static String errText(Exception e) {
        if (e instanceof UnknownHostException) return "인터넷에 연결되어 있지 않습니다.";
        if (e instanceof SocketTimeoutException) return "응답이 너무 늦습니다 (30초).";
        if (e instanceof java.io.IOException) return e.getMessage() != null && e.getMessage().startsWith("HTTP") ? "lolchess 자료 서버 오류 (" + e.getMessage() + ")" : "불러오지 못했습니다. 인터넷 연결을 확인하세요.";
        return "받은 자료를 읽지 못했습니다 (모양이 바뀌었을 수 있음).";
    }

    private static JSONObject get(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setConnectTimeout(10000);
            h.setReadTimeout(30000);
            h.setRequestProperty("Accept", "application/json");
            h.setRequestProperty("Origin", "https://lolchess.gg");
            h.setRequestProperty("Referer", "https://lolchess.gg/");
            int code = h.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            try (InputStream in = h.getInputStream()) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
                return new JSONObject(bo.toString("UTF-8"));
            }
        } finally { h.disconnect(); }
    }
}
