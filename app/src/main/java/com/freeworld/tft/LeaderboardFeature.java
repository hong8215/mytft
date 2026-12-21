package com.freeworld.tft;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 「순위」 탭: 서버(지역)별 랭크 순위표 + 챌린저·그랜드마스터 컷 (lolchess.gg 순위표와 같은 자료).
 *  - 자료: lolchess 순위표 화면이 부르는 자료 서버 GET /leaderboards/summoners/{지역}?tier=ALL&queueId=1100&page=N (인증 없음, 한 쪽 100명, 최대 2000명)
 *  - 컷: 같은 응답의 summonerTierCutoffs (lolchess 화면도 이 값을 그대로 「○○○ LP」로 보여 줌). 순위표 마지막 챌린저 LP 로 계산하면
 *    티어가 하루 한 번만 바뀌어 틀리므로 계산하지 않고 받은 값을 씀
 *  - 고른 지역은 작은 저장소에 남김 (기본 한국). 같은 지역은 5분 동안 다시 받지 않음
 * 모양은 기존 화면 도우미만: chipRow·card·statStrip·note, 로딩/오류 상자는 상징 덱(DeckFinderFeature)과 같은 모양
 */
final class LeaderboardFeature {
    static final String ID = "ranking";          // Prefs.mode 값
    static final String LABEL = "순위";
    static final String API = "https://tft.dakgg.io/api/v1/leaderboards/summoners/";
    static final long CACHE_MS = 5 * 60 * 1000L;
    /** 자료 서버 지역 id → 이름 (lolchess 지역 목록과 같은 것) */
    static final String[][] REGIONS = {
            {"kr", "한국"}, {"jp1", "일본"}, {"na1", "북미"}, {"euw1", "서유럽"}, {"eun1", "북동유럽"},
            {"sg2", "동남아"}, {"tw2", "대만"}, {"vn2", "베트남"}, {"oc1", "오세아니아"}, {"br1", "브라질"},
            {"la1", "라틴 북부"}, {"la2", "라틴 남부"}, {"tr1", "튀르키예"}, {"me1", "중동"}, {"ru", "러시아"}};

    private final Panel p;
    private static final Handler main = new Handler(Looper.getMainLooper());

    static String region;

    private static final class Res {
        int chal = -1, gm = -1, total;
        long updatedAt, at;
        final List<JSONObject> rows = new ArrayList<>();
    }
    private static final Map<String, Res> cache = new HashMap<>();
    private static String loadingKey, errKey, errMsg;
    private static boolean loadingMore;
    private static int seq;

    private LinearLayout box;

    LeaderboardFeature(Panel p) { this.p = p; }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("leaderboard", Context.MODE_PRIVATE); }

    private void loadPrefs() {
        if (region != null) return;
        region = sp(p.ctx).getString("region", "kr");
        if (regionName(region) == null) region = "kr";
    }

    static String regionName(String id) {
        for (String[] r : REGIONS) if (r[0].equals(id)) return r[1];
        return null;
    }

    // ================= 자료 =================

    private static Res current(String k) {
        Res r = cache.get(k);
        return r != null && System.currentTimeMillis() - r.at < CACHE_MS ? r : null;
    }

    private void ensure(boolean more) {
        String k = region;
        Res have = current(k);
        if (!more && have != null) return;
        if (k.equals(loadingKey)) return;
        if (!more && k.equals(errKey)) return; // 오류는 「다시 시도」를 눌러야 다시
        int page = more && have != null ? have.rows.size() / 100 + 1 : 1;
        loadingKey = k; loadingMore = more; errKey = null; errMsg = null;
        int my = ++seq;
        new Thread(() -> {
            String err = null;
            JSONObject got = null;
            try { got = get(API + k + "?hl=ko&tier=ALL&queueId=1100&page=" + page); }
            catch (UnknownHostException e) { err = "인터넷에 연결되어 있지 않습니다."; }
            catch (SocketTimeoutException e) { err = "응답이 너무 늦습니다 (30초)."; }
            catch (java.io.IOException e) { err = e.getMessage() != null && e.getMessage().startsWith("HTTP") ? "lolchess 자료 서버 오류 (" + e.getMessage() + ")" : "불러오지 못했습니다. 인터넷 연결을 확인하세요."; }
            catch (Exception e) { err = "받은 자료를 읽지 못했습니다 (모양이 바뀌었을 수 있음)."; }
            final String fe = err; final JSONObject fg = got;
            main.post(() -> {
                if (my != seq) return; // 그새 지역을 바꿈
                loadingKey = null;
                JSONArray rs = fg == null ? null : fg.optJSONArray("summonerRankings");
                if (fe == null && rs == null) { errKey = k; errMsg = "받은 자료를 읽지 못했습니다 (모양이 바뀌었을 수 있음)."; }
                else if (fe != null) { errKey = k; errMsg = fe; }
                else {
                    Res r = more && have != null ? have : new Res();
                    JSONObject m = fg.optJSONObject("meta");
                    if (m != null) { r.total = m.optInt("totalCount", r.total); r.updatedAt = m.optLong("updatedAt", r.updatedAt); }
                    JSONArray cs = fg.optJSONArray("summonerTierCutoffs");
                    if (cs != null) for (int i = 0; i < cs.length(); i++) {
                        JSONObject c = cs.optJSONObject(i);
                        if (c == null) continue;
                        if ("CHALLENGER".equals(c.optString("tier"))) r.chal = c.optInt("leaguePoints", -1);
                        else if ("GRANDMASTER".equals(c.optString("tier"))) r.gm = c.optInt("leaguePoints", -1);
                    }
                    for (int i = 0; i < rs.length(); i++) { JSONObject o = rs.optJSONObject(i); if (o != null) r.rows.add(o); }
                    if (rs.length() == 0) r.total = r.rows.size(); // 끝까지 받음
                    if (!more) r.at = System.currentTimeMillis();
                    cache.put(k, r);
                }
                if (alive()) draw();
            });
        }, "fw-leaderboard").start();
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

    private boolean alive() {
        return ID.equals(Prefs.mode) && "list".equals(Prefs.screen) && box != null && box.isAttachedToWindow() && p.rootView() != null;
    }

    // ================= 화면 =================

    void renderList(LinearLayout v) {
        loadPrefs();
        LinearLayout top = Ui.col(p.ctx);
        top.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(4));
        top.addView(p.hscroll(p.chipRow(REGIONS, region, i -> {
            region = REGIONS[i][0];
            sp(p.ctx).edit().putString("region", region).apply();
        })));
        v.addView(top);

        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        box = Ui.col(p.ctx);
        box.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        sv.addView(box);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
        draw();
    }

    private void draw() {
        box.removeAllViews();
        ensure(false);
        String k = region;
        Res r = current(k);
        if (r == null) {
            if (k.equals(errKey)) errorBox(errMsg, () -> { errKey = null; ensure(false); draw(); });
            else loadingBox("불러오는 중…");
            return;
        }

        // 컷 카드
        String when = r.updatedAt > 0 ? DeckFinderFeature.ago(r.updatedAt) + " 갱신" : null;
        LinearLayout cc = p.card(box, "티어 컷", regionName(k) + " 서버" + (when == null ? "" : " · " + when));
        cc.addView(p.statStrip(new String[][]{{lp(r.chal), "챌린저 컷"}, {lp(r.gm), "그랜드마스터 컷"}},
                new int[]{tierColor("CHALLENGER"), tierColor("GRANDMASTER")}));
        TextView n = p.note("lolchess.gg 순위표의 컷과 같은 값 · 5분마다 다시 받음");
        n.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11 * Ui.scale);
        n.setTextColor(Ui.TX3);
        n.setPadding(0, Ui.dp(8), 0, 0);
        cc.addView(n);

        // 순위 목록
        LinearLayout lc = p.card(box, "순위표", "상위 " + String.format(Locale.ROOT, "%,d", Math.max(r.total, r.rows.size())) + "명 · LP 순");
        if (r.rows.isEmpty()) {
            lc.addView(p.note("순위표가 비어 있습니다 (시즌 초에는 아직 없을 수 있음)."));
            return;
        }
        for (int i = 0; i < r.rows.size(); i++) {
            if (i > 0) {
                View sep = new View(p.ctx); sep.setBackgroundColor(Ui.LN);
                lc.addView(sep, Ui.lp(-1, Math.max(1, Ui.dp(0.5f))));
            }
            lc.addView(row(i + 1, r.rows.get(i)));
        }
        if (r.rows.size() < r.total) {
            if (k.equals(loadingKey)) loadingBox("더 불러오는 중…");
            else if (k.equals(errKey)) errorBox(errMsg, () -> { errKey = null; ensure(true); draw(); });
            else {
                TextView more = Ui.button(p.ctx, "더 보기 (" + r.rows.size() + " / " + r.total + ")");
                more.setOnClickListener(x -> { ensure(true); draw(); });
                box.addView(more, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 4));
            }
        }
    }

    /** 한 줄: 순위 · 이름#태그 / 티어 · 판 · 1등 · 순방 · LP */
    private View row(int no, JSONObject o) {
        LinearLayout r = Ui.row(p.ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(7), 0, Ui.dp(7));
        TextView rk = Ui.line(p.ctx, String.valueOf(no), 13, no <= 3 ? Ui.AC : Ui.TX2, true);
        rk.setGravity(Gravity.CENTER);
        r.addView(rk, Ui.lp(Ui.dp(34), -2));

        LinearLayout nc = Ui.col(p.ctx);
        LinearLayout nr = Ui.row(p.ctx);
        nr.addView(Ui.line(p.ctx, o.optString("gameName", "?"), 13, Ui.TX, true));
        String tag = o.optString("tagLine");
        if (!tag.isEmpty()) nr.addView(Ui.line(p.ctx, " #" + tag, 11, Ui.TX3, false));
        nc.addView(nr);
        String tier = o.optString("tier");
        int plays = o.optInt("plays"), wins = o.optInt("wins"), tops = o.optInt("tops");
        StringBuilder sb = new StringBuilder();
        sb.append(plays).append("판 · 1등 ").append(wins).append(" · 순방 ").append(tops);
        if (plays > 0) sb.append(" (").append(Math.round(tops * 100f / plays)).append("%)");
        LinearLayout sr = Ui.row(p.ctx);
        sr.addView(Ui.line(p.ctx, tierName(tier), 11, tierColor(tier), true));
        sr.addView(Ui.line(p.ctx, "  " + sb, 11, Ui.TX2, false));
        sr.setPadding(0, Ui.dp(2), 0, 0);
        nc.addView(sr);
        r.addView(nc, Ui.lpw(0, -2, 1));

        TextView lpv = Ui.line(p.ctx, String.format(Locale.ROOT, "%,d LP", o.optInt("leaguePoints")), 13, Ui.TX, true);
        lpv.setGravity(Gravity.END);
        r.addView(lpv, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        return r;
    }

    private static String lp(int v) { return v < 0 ? "-" : String.format(Locale.ROOT, "%,d LP", v); }

    static String tierName(String t) {
        switch (t) {
            case "CHALLENGER": return "챌린저";
            case "GRANDMASTER": return "그랜드마스터";
            case "MASTER": return "마스터";
            case "DIAMOND": return "다이아몬드";
            default: return t;
        }
    }

    static int tierColor(String t) {
        switch (t) {
            case "CHALLENGER": return Ui.STAR;
            case "GRANDMASTER": return Ui.BAD;
            case "MASTER": return 0xFFB06BEA;
            default: return Ui.TX2;
        }
    }

    private void loadingBox(String s) {
        LinearLayout row = Ui.row(p.ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(4), Ui.dp(10), Ui.dp(4), Ui.dp(10));
        android.widget.ProgressBar pb = new android.widget.ProgressBar(p.ctx);
        pb.setIndeterminate(true);
        row.addView(pb, Ui.margins(Ui.lp(Ui.dp(20), Ui.dp(20)), 0, 0, 8, 0));
        row.addView(Ui.line(p.ctx, s, 12.5f, Ui.TX2, false));
        box.addView(row);
    }

    private void errorBox(String msg, Runnable retry) {
        LinearLayout c = Ui.col(p.ctx);
        c.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(12), Ui.dp(10));
        c.setBackground(Ui.round((Ui.BAD & 0x00FFFFFF) | 0x1C000000, 8));
        c.addView(Ui.text(p.ctx, msg == null ? "불러오지 못했습니다." : msg, 12.5f, Ui.TX, false));
        TextView again = Ui.primary(p.ctx, "다시 시도");
        again.setOnClickListener(x -> retry.run());
        c.addView(again, Ui.margins(Ui.lp(-2, -2), 0, 8, 0, 0));
        box.addView(c, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 4));
    }
}
