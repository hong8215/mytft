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
 *
 * 검색 (지역 칩 아래 검색칸, Panel.nameFilter 그대로):
 *  - 글자를 치면 이미 받은 순위표에서 이름 부분 일치(대소문자 무시, 초성 가능, 「이름#태그」면 태그 앞부분까지)로 곧바로 걸러 보임
 *  - 엔터나 「찾기」: lolchess 프로필 화면이 부르는 GET /summoners/{지역}/{이름-태그}/profile (인증 없음, 순위표 밖 사람도 됨)
 *    → 티어·LP·지역 순위(rating.tier.rank)·시즌 판수. 404 면 lolchess 처럼 /rpc/summoner-sync/by-name 으로 한 번 갱신을 부탁하고 다시 봄.
 *    자료 서버가 오류면 순위표 2000위(20쪽)를 다 받아 그 안에서 찾음. 같은 사람은 5분 동안 다시 받지 않음
 *  - 태그를 안 쓰면 자동으로 붙이지 않고 받은 순위표에서만 거름 (lolchess 로 찾기는 「이름#태그」일 때만)
 * 상세 (순위표 줄·찾은 사람 카드를 누르면, 뒤로 가기로 돌아옴):
 *  - GET /summoners/{지역}/{이름-태그}/matches?page=1&size=10 (lolchess 프로필 「최근 게임」과 같은 자료) → 최근 10판
 *    등수·게임 종류·레벨·○시간 전·특성 칩·챔피언 초상(별·아이템)·증강 — 칩/초상 줄은 상징 덱 카드(DeckFinderFeature)의 것을 그대로 씀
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
    private LinearLayout dbox;
    private final DeckFinderFeature df;   // 특성 칩·챔피언 초상 줄을 빌려 씀

    // ---- 검색·상세 ----
    static final String DETAIL = "ranker";       // Prefs.screen 값 (사람 상세)
    static final String SUM = "https://tft.dakgg.io/api/v1/summoners/";
    /** 한 사람: 프로필(티어·LP·지역 순위) + 최근 10판. 열쇠 = 지역/소문자 이름-태그 */
    static final class Who {
        String region, name, tag, puuid, showName, showTag;
        boolean tagGuessed;           // 태그를 안 써서 지역 기본 태그로 찾음
        JSONObject profile;           // /profile 응답
        JSONObject boardRow; int boardRank = -1; // 순위표 줄에서 열었거나, 자료 서버 오류로 순위표에서 찾은 경우
        List<JSONObject> games;       // 내 참가 정보 + 게임 정보 (queueId, gameCreatedAt, gameLength)
        boolean notFound, scanned, loading, gamesLoading;
        String err, gamesErr;
        long at, gamesAt;
        static String key(String r, String n, String t) { return r + "/" + (n + "-" + t).replace(" ", "").toLowerCase(Locale.ROOT); }
    }
    private static final Map<String, Who> people = new HashMap<>();
    static Who pick;                  // 상세 화면에 띄운 사람

    LeaderboardFeature(Panel p) { this.p = p; df = new DeckFinderFeature(p); }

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
        View sb = p.nameFilter("이름#태그 검색 (엔터로 lolchess 에서 찾기)");
        if (sb instanceof LinearLayout && ((LinearLayout) sb).getChildAt(1) instanceof android.widget.EditText)
            ((android.widget.EditText) ((LinearLayout) sb).getChildAt(1)).setOnEditorActionListener((x, a, e) -> { p.hideKeyboard(); search(); return true; });
        top.addView(sb, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        p.tierRefresh = () -> { if (box != null && box.isAttachedToWindow()) draw(); };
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
        String q = Prefs.tierQuery.trim();
        if (!q.isEmpty()) searchBox(q);
        Res r = current(k);
        if (r == null) {
            if (k.equals(errKey)) errorBox(errMsg, () -> { errKey = null; ensure(false); draw(); });
            else loadingBox("불러오는 중…");
            return;
        }

        if (!q.isEmpty()) { filtered(r, q); return; }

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
        r.setOnClickListener(x -> { // 누르면 그 사람 최근 10판
            Who w = who(region, o.optString("gameName"), o.optString("tagLine"));
            if (w.puuid == null) w.puuid = o.optString("puuid", null);
            if (w.showName == null) { w.showName = o.optString("gameName"); w.showTag = o.optString("tagLine"); }
            if (w.profile == null) { w.boardRow = o; w.boardRank = no; }
            open(w);
        });
        return r;
    }

    private static String lp(int v) { return v < 0 ? "-" : String.format(Locale.ROOT, "%,d LP", v); }

    static String tierName(String t) {
        switch (t) {
            case "CHALLENGER": return "챌린저";
            case "GRANDMASTER": return "그랜드마스터";
            case "MASTER": return "마스터";
            case "DIAMOND": return "다이아몬드";
            default: return Data.tierName(t);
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

    private void loadingBox(String s) { loadingBox(box, s); }

    private void loadingBox(LinearLayout parent, String s) {
        LinearLayout row = Ui.row(p.ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(4), Ui.dp(10), Ui.dp(4), Ui.dp(10));
        android.widget.ProgressBar pb = new android.widget.ProgressBar(p.ctx);
        pb.setIndeterminate(true);
        row.addView(pb, Ui.margins(Ui.lp(Ui.dp(20), Ui.dp(20)), 0, 0, 8, 0));
        row.addView(Ui.line(p.ctx, s, 12.5f, Ui.TX2, false));
        parent.addView(row);
    }

    private void errorBox(String msg, Runnable retry) { errorBox(box, msg, retry); }

    private void errorBox(LinearLayout parent, String msg, Runnable retry) {
        LinearLayout c = Ui.col(p.ctx);
        c.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(12), Ui.dp(10));
        c.setBackground(Ui.round((Ui.BAD & 0x00FFFFFF) | 0x1C000000, 8));
        c.addView(Ui.text(p.ctx, msg == null ? "불러오지 못했습니다." : msg, 12.5f, Ui.TX, false));
        TextView again = Ui.primary(p.ctx, "다시 시도");
        again.setOnClickListener(x -> retry.run());
        c.addView(again, Ui.margins(Ui.lp(-2, -2), 0, 8, 0, 0));
        parent.addView(c, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 4));
    }

    // ================= 검색 =================

    /** 태그를 안 썼을 때 쓰는 지역 기본 태그 */
    static String defaultTag(String r) {
        switch (r) {
            case "kr": return "KR1"; case "jp1": return "JP1"; case "na1": return "NA1"; case "euw1": return "EUW"; case "eun1": return "EUNE";
            case "oc1": return "OCE"; case "br1": return "BR1"; case "la1": return "LAN"; case "la2": return "LAS"; case "tr1": return "TR1";
            case "ru": return "RU"; case "me1": return "ME1"; case "sg2": return "SG2"; case "tw2": return "TW2"; case "vn2": return "VN2";
            default: return r.toUpperCase(Locale.ROOT);
        }
    }

    /** 검색어 → {이름, 태그(안 썼으면 null)} */
    private static String[] parse(String q) {
        int i = q.indexOf('#');
        String n = (i < 0 ? q : q.substring(0, i)).trim();
        String t = i < 0 ? "" : q.substring(i + 1).trim();
        return new String[]{n, t.isEmpty() ? null : t};
    }

    private static String norm(String s) { return s == null ? "" : s.replace(" ", "").toLowerCase(Locale.ROOT); }

    private static Who who(String r, String n, String t) {
        String k = Who.key(r, n, t);
        Who w = people.get(k);
        if (w == null) {
            if (people.size() > 60) people.clear(); // 끝없이 찾아도 메모리가 늘지 않게
            w = new Who(); w.region = r; w.name = n; w.tag = t;
            people.put(k, w);
        }
        return w;
    }

    /** 프로필(또는 순위표에서 찾은 결과)이 5분 안의 것 */
    private static boolean fresh(Who w) {
        return w.at > 0 && System.currentTimeMillis() - w.at < CACHE_MS && (w.profile != null || w.notFound || w.boardRow != null);
    }

    /** 엔터·「찾기」: 지금 검색어의 사람을 lolchess 에서 찾음 */
    private void search() {
        String[] nt = parse(Prefs.tierQuery.trim());
        if (nt[0].isEmpty()) return;
        // 태그는 자동으로 붙이지 않음 (12-21 사용자): 태그가 없으면 받은 순위표에서만 거름
        if (nt[1] == null || nt[1].isEmpty()) { p.toast("「이름#태그」로 쓰면 순위표 밖 사람도 찾습니다"); return; }
        Who w = who(region, nt[0], nt[1]);
        w.tagGuessed = false;
        w.err = null;
        loadProfile(w);
        if (box != null && box.isAttachedToWindow()) draw();
    }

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

    private static boolean is404(Exception e) { return e instanceof java.io.IOException && "HTTP 404".equals(e.getMessage()); }

    /** 프로필 받기. 404 면 lolchess 처럼 갱신을 한 번 부탁하고 3초 뒤 다시, 자료 서버 오류면 순위표 2000위에서 찾음 */
    private void loadProfile(Who w) {
        if (w.loading || fresh(w) || w.err != null) return;
        w.loading = true;
        new Thread(() -> {
            JSONObject got = null; boolean nf = false; String err = null;
            JSONObject brow = null; int brank = -1; Res full = null; boolean scanned = false;
            String path = SUM + w.region + "/" + enc(w.name + "-" + w.tag);
            try {
                try { got = get(path + "/profile?hl=ko"); }
                catch (Exception e) {
                    if (!is404(e)) throw e;
                    try { get("https://tft.dakgg.io/api/v1/rpc/summoner-sync/by-name/" + w.region + "/" + enc(w.name + "-" + w.tag) + "?web=1"); } catch (Exception ignore) {}
                    Thread.sleep(3000);
                    try { got = get(path + "/profile?hl=ko"); }
                    catch (Exception e2) { if (is404(e2)) nf = true; else throw e2; }
                }
            } catch (Exception e) {
                err = errText(e);
                // 프로필 자료를 못 받으면 순위표 2000위(20쪽)를 받아 그 안에서 찾음
                try {
                    full = new Res();
                    for (int pg = 1; pg <= 20; pg++) {
                        JSONObject o = get(API + w.region + "?hl=ko&tier=ALL&queueId=1100&page=" + pg);
                        if (pg == 1) {
                            JSONObject m = o.optJSONObject("meta");
                            if (m != null) { full.total = m.optInt("totalCount"); full.updatedAt = m.optLong("updatedAt"); }
                            JSONArray cs = o.optJSONArray("summonerTierCutoffs");
                            if (cs != null) for (int i = 0; i < cs.length(); i++) {
                                JSONObject c = cs.optJSONObject(i);
                                if (c == null) continue;
                                if ("CHALLENGER".equals(c.optString("tier"))) full.chal = c.optInt("leaguePoints", -1);
                                else if ("GRANDMASTER".equals(c.optString("tier"))) full.gm = c.optInt("leaguePoints", -1);
                            }
                        }
                        JSONArray rs = o.optJSONArray("summonerRankings");
                        if (rs == null || rs.length() == 0) break;
                        for (int i = 0; i < rs.length(); i++) { JSONObject x = rs.optJSONObject(i); if (x != null) full.rows.add(x); }
                    }
                    full.at = System.currentTimeMillis();
                    scanned = true;
                    for (int i = 0; i < full.rows.size(); i++) {
                        JSONObject x = full.rows.get(i);
                        if (norm(x.optString("gameName")).equals(norm(w.name)) && (w.tagGuessed || norm(x.optString("tagLine")).equals(norm(w.tag)))) { brow = x; brank = i + 1; break; }
                    }
                } catch (Exception ignore) { full = null; }
            }
            final JSONObject fg = got; final boolean fnf = nf; final String fe = err; final JSONObject fb = brow; final int fr = brank; final Res ff = full; final boolean fs = scanned;
            main.post(() -> {
                w.loading = false;
                if (ff != null) { Res cur = cache.get(w.region); if (cur == null || cur.rows.size() < ff.rows.size()) cache.put(w.region, ff); }
                if (fg != null) {
                    w.profile = fg; w.notFound = false; w.at = System.currentTimeMillis();
                    JSONObject sm = fg.optJSONObject("summoner");
                    if (sm != null) { w.puuid = sm.optString("puuid", w.puuid); w.showName = sm.optString("gameName", null); w.showTag = sm.optString("tagLine", null); }
                } else if (fnf) { w.notFound = true; w.scanned = false; w.at = System.currentTimeMillis(); }
                else if (fs) {
                    if (fb != null) { w.boardRow = fb; w.boardRank = fr; w.puuid = fb.optString("puuid", w.puuid); w.showName = fb.optString("gameName"); w.showTag = fb.optString("tagLine"); }
                    else w.notFound = true;
                    w.scanned = true; w.at = System.currentTimeMillis();
                } else w.err = fe;
                refresh();
            });
        }, "fw-ranker").start();
    }

    /** 최근 10판 받기 (lolchess 「최근 게임」과 같은 자료) */
    private void loadGames(Who w) {
        if (w.gamesLoading || w.gamesErr != null || w.notFound) return;
        if (w.games != null && System.currentTimeMillis() - w.gamesAt < CACHE_MS) return;
        w.gamesLoading = true;
        new Thread(() -> {
            List<JSONObject> out = null; String err = null; String pu = w.puuid;
            try {
                JSONObject g = get(SUM + w.region + "/" + enc(w.name + "-" + w.tag) + "/matches?hl=ko&page=1&size=10");
                if (pu == null) { // 프로필 없이 열었으면 응답의 참가자 이름으로 나를 찾음
                    JSONArray ss = g.optJSONArray("summoners");
                    if (ss != null) for (int i = 0; i < ss.length(); i++) {
                        JSONObject s = ss.optJSONObject(i);
                        if (s != null && norm(s.optString("gameName")).equals(norm(w.name)) && norm(s.optString("tagLine")).equals(norm(w.tag))) { pu = s.optString("puuid"); break; }
                    }
                }
                JSONArray ms = g.optJSONArray("matches");
                if (ms == null) throw new org.json.JSONException("matches");
                out = new ArrayList<>();
                for (int i = 0; i < ms.length(); i++) {
                    JSONObject m = ms.optJSONObject(i);
                    JSONArray ps = m == null ? null : m.optJSONArray("participants");
                    if (ps == null) continue;
                    for (int k = 0; k < ps.length(); k++) {
                        JSONObject x = ps.optJSONObject(k);
                        if (x == null || pu == null || !pu.equals(x.optString("puuid"))) continue;
                        JSONObject me = new JSONObject(x.toString());
                        me.put("queueId", m.optInt("queueId"));
                        me.put("gameCreatedAt", m.optLong("gameCreatedAt"));
                        me.put("gameLength", m.optInt("gameLength"));
                        out.add(me);
                        break;
                    }
                }
            } catch (Exception e) { err = is404(e) ? "lolchess 에 없는 이름입니다." : errText(e); out = null; }
            final List<JSONObject> fo = out; final String fe = err; final String fp = pu;
            main.post(() -> {
                w.gamesLoading = false;
                if (fo != null) { w.games = fo; w.gamesAt = System.currentTimeMillis(); if (w.puuid == null) w.puuid = fp; }
                else w.gamesErr = fe;
                refresh();
            });
        }, "fw-ranker-games").start();
    }

    private void refresh() {
        if (alive()) draw();
        else if (aliveDetail()) drawDetail();
    }

    private boolean aliveDetail() {
        return DETAIL.equals(Prefs.screen) && dbox != null && dbox.isAttachedToWindow() && p.rootView() != null;
    }

    /** 순위표 줄이 검색어와 맞는지: 태그를 안 쓰면 이름 부분 일치(초성 가능), 「이름#태그」면 이름 부분 일치 + 태그 앞부분 일치 */
    private boolean rowMatch(JSONObject o, String[] nt) {
        String n = o.optString("gameName");
        if (nt[1] == null) return p.nameMatch(n);
        return norm(n).contains(norm(nt[0])) && norm(o.optString("tagLine")).startsWith(norm(nt[1]));
    }

    /** 검색칸 아래: 찾은 사람 카드 / 찾는 중 / 오류 / 「찾기」 단추 */
    private void searchBox(String q) {
        String[] nt = parse(q);
        if (nt[0].isEmpty()) return;
        if (nt[1] == null || nt[1].isEmpty()) { // 태그 없음: 찾기 단추 없이 안내만 (태그 자동으로 안 붙임)
            TextView n = p.note("「이름#태그」로 쓰면 순위표 밖 사람도 찾습니다 · 아래는 받은 순위표에서 이름이 맞는 사람");
            n.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11 * Ui.scale);
            n.setTextColor(Ui.TX3);
            box.addView(n, Ui.margins(Ui.lp(-1, -2), 2, 0, 2, 8));
            return;
        }
        String tag = nt[1];
        Who w = people.get(Who.key(region, nt[0], tag));
        if (w != null && w.loading) { loadingBox(box, "lolchess 에서 「" + nt[0] + "#" + tag + "」 찾는 중…"); return; }
        if (w != null && w.err != null) { errorBox(box, w.err, () -> { w.err = null; loadProfile(w); draw(); }); return; }
        if (w != null && fresh(w)) { resultCard(w); return; }
        TextView b = Ui.primary(p.ctx, "「" + nt[0] + "#" + tag + "」 찾기");
        b.setOnClickListener(x -> { p.hideKeyboard(); search(); });
        box.addView(b, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 8));
    }

    /** 찾은 사람 카드: 이름#태그 / 티어·LP / 지역 순위 · 시즌 요약. 누르면 상세 */
    private void resultCard(Who w) {
        LinearLayout c = p.card(box, "찾은 사람", regionName(w.region) + " 서버 · 누르면 최근 10판");
        if (w.notFound) {
            c.addView(p.note(w.scanned
                    ? "2000위 안에 없습니다. (lolchess 프로필 자료를 받지 못해 순위표에서만 찾음)"
                    : "lolchess 에 「" + w.name + "#" + w.tag + "」 이(가) 없습니다. 이름과 태그를 확인하세요."));
            return;
        }
        String[] s = summary(w);
        LinearLayout r = Ui.row(p.ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(4), 0, Ui.dp(2));
        LinearLayout nc = Ui.col(p.ctx);
        LinearLayout nr = Ui.row(p.ctx);
        nr.addView(Ui.line(p.ctx, w.showName != null ? w.showName : w.name, 14, Ui.TX, true));
        nr.addView(Ui.line(p.ctx, " #" + (w.showTag != null ? w.showTag : w.tag), 11, Ui.TX3, false));
        nc.addView(nr);
        LinearLayout sr = Ui.row(p.ctx);
        sr.addView(Ui.line(p.ctx, s[0], 12, tierColor(s[4]), true));
        if (!s[1].isEmpty()) sr.addView(Ui.line(p.ctx, "  " + s[1], 12, Ui.TX, true));
        sr.setPadding(0, Ui.dp(2), 0, 0);
        nc.addView(sr);
        if (!s[3].isEmpty()) { TextView t = Ui.line(p.ctx, s[3], 11, Ui.TX2, false); t.setPadding(0, Ui.dp(2), 0, 0); nc.addView(t); }
        r.addView(nc, Ui.lpw(0, -2, 1));
        if (!s[2].isEmpty()) r.addView(Ui.line(p.ctx, s[2], 13, Ui.AC, true), Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        r.addView(Ui.line(p.ctx, "  ›", 16, Ui.TX3, false));
        r.setOnClickListener(x -> open(w));
        c.addView(r);
    }

    /** 사람 요약 {티어 글자, LP, 지역 순위, 시즌 요약 한 줄, 티어 코드} — 프로필 또는 순위표 줄에서 */
    private static String[] summary(Who w) {
        String tier = "", rank = "", sub = "";
        int lpv = -1, rk = -1, plays = 0, wins = 0, tops = 0; String avg = null; double pct = -1;
        JSONObject lg = league(w.profile);
        if (lg != null) {
            tier = lg.optString("tier"); rank = lg.optString("rank"); lpv = lg.optInt("leaguePoints", -1);
            plays = lg.optInt("plays"); wins = lg.optInt("wins"); tops = lg.optInt("tops"); avg = lg.optString("avgPlacement", null);
            JSONObject rt = lg.optJSONObject("rating"), tr = rt == null ? null : rt.optJSONObject("tier");
            if (tr != null) { rk = tr.optInt("rank", -1); pct = tr.optDouble("percent", -1); }
        } else if (w.boardRow != null) {
            JSONObject o = w.boardRow;
            tier = o.optString("tier"); rank = o.optString("rank"); lpv = o.optInt("leaguePoints", -1);
            plays = o.optInt("plays"); wins = o.optInt("wins"); tops = o.optInt("tops"); rk = w.boardRank;
        }
        if (tier.isEmpty()) return new String[]{"이번 시즌 랭크 기록 없음", "", "", "", ""};
        boolean apex = "MASTER".equals(tier) || "GRANDMASTER".equals(tier) || "CHALLENGER".equals(tier);
        String tn = tierName(tier) + (apex || rank.isEmpty() ? "" : " " + rank);
        StringBuilder sb = new StringBuilder();
        if (plays > 0) {
            sb.append("시즌 ").append(plays).append("판");
            if (avg != null && !avg.isEmpty()) sb.append(" · 평균 ").append(avg);
            sb.append(" · 1등 ").append(wins).append(" · 순방 ").append(tops).append(" (").append(Math.round(tops * 100f / plays)).append("%)");
        }
        if (pct >= 0) sb.append(sb.length() > 0 ? " · " : "").append("상위 ").append(pct < 0.01 ? "0.01" : String.format(Locale.ROOT, pct < 1 ? "%.2f" : "%.1f", pct)).append("%");
        return new String[]{tn, lpv < 0 ? "" : String.format(Locale.ROOT, "%,d LP", lpv), rk > 0 ? String.format(Locale.ROOT, "%,d위", rk) : "", sb.toString(), tier};
    }

    /** 프로필의 랭크(queueId 1100) 리그 — 지금 시즌 것 하나 */
    private static JSONObject league(JSONObject prof) {
        JSONArray ls = prof == null ? null : prof.optJSONArray("summonerLeagues");
        JSONObject best = null;
        if (ls != null) for (int i = 0; i < ls.length(); i++) {
            JSONObject o = ls.optJSONObject(i);
            if (o != null && o.optInt("queueId") == 1100 && (best == null || o.optString("season").compareTo(best.optString("season")) >= 0)) best = o;
        }
        return best;
    }

    /** 검색어가 있을 때 순위표: 맞는 줄만 (원래 순위 그대로) */
    private void filtered(Res r, String q) {
        String[] nt = parse(q);
        String k = region;
        List<Integer> hit = new ArrayList<>();
        for (int i = 0; i < r.rows.size(); i++) if (rowMatch(r.rows.get(i), nt)) hit.add(i);
        LinearLayout lc = p.card(box, "순위표에서", "받은 " + String.format(Locale.ROOT, "%,d", r.rows.size()) + "명 중 " + hit.size() + "명");
        if (hit.isEmpty()) lc.addView(p.note("받은 순위표에 없습니다." + (r.rows.size() < r.total ? " 아래 「더 보기」로 더 받거나 위 「찾기」로 찾으세요." : "")));
        for (int j = 0; j < hit.size() && j < 100; j++) {
            if (j > 0) {
                View sep = new View(p.ctx); sep.setBackgroundColor(Ui.LN);
                lc.addView(sep, Ui.lp(-1, Math.max(1, Ui.dp(0.5f))));
            }
            lc.addView(row(hit.get(j) + 1, r.rows.get(hit.get(j))));
        }
        if (hit.size() > 100) lc.addView(p.note("앞 100명만 보임 · 더 자세히 쓰세요"));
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

    // ================= 상세 (최근 10판) =================

    private void open(Who w) {
        pick = w;
        p.hideKeyboard();
        p.openRanker();
    }

    void renderDetail() {
        Who w = pick;
        LinearLayout v = Ui.col(p.ctx);
        LinearLayout h = p.header();
        h.addView(p.circleBtn("‹", x -> p.goBack()), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        LinearLayout nc = Ui.col(p.ctx);
        LinearLayout nr = Ui.row(p.ctx);
        nr.addView(Ui.line(p.ctx, w.showName != null ? w.showName : w.name, 16, Ui.TX, true));
        nr.addView(Ui.line(p.ctx, " #" + (w.showTag != null ? w.showTag : w.tag), 12, Ui.TX3, false));
        nc.addView(nr);
        TextView sub = Ui.line(p.ctx, regionName(w.region) + " 서버 · lolchess.gg 자료", 11, Ui.TX2, false);
        sub.setPadding(0, Ui.dp(3), 0, 0);
        nc.addView(sub);
        h.addView(nc, Ui.lpw(0, -2, 1));
        h.addView(p.circleBtn("✕", x -> p.svc.closePanel()));
        v.addView(h);

        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        dbox = Ui.col(p.ctx);
        dbox.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        sv.addView(dbox);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
        drawDetail();
    }

    private void drawDetail() {
        Who w = pick;
        if (w == null || dbox == null) return;
        dbox.removeAllViews();
        loadProfile(w);
        loadGames(w);

        // 랭크 카드
        LinearLayout rc = p.card(dbox, "랭크", "이번 시즌 랭크 게임");
        if (w.profile != null || w.boardRow != null) {
            String[] s = summary(w);
            if (s[4].isEmpty()) rc.addView(p.note(s[0]));
            else {
                rc.addView(p.statStrip(new String[][]{{s[0], "티어"}, {s[1].isEmpty() ? "-" : s[1], "LP"}, {s[2].isEmpty() ? "-" : s[2], "지역 순위"}},
                        new int[]{tierColor(s[4]), Ui.TX, Ui.AC}));
                if (!s[3].isEmpty()) {
                    TextView n = p.note(s[3]);
                    n.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11.5f * Ui.scale);
                    n.setPadding(0, Ui.dp(8), 0, 0);
                    rc.addView(n);
                }
            }
        } else if (w.loading) loadingBox(rc, "불러오는 중…");
        else if (w.notFound) rc.addView(p.note(w.scanned ? "2000위 안에 없습니다." : "lolchess 에 없는 이름입니다."));
        else if (w.err != null) errorBox(rc, w.err, () -> { w.err = null; drawDetail(); });

        // 최근 10판
        LinearLayout gc = p.card(dbox, "최근 10판", "랭크·일반 모두 · lolchess 「최근 게임」과 같은 자료");
        if (w.games != null) {
            if (w.games.isEmpty()) { gc.addView(p.note("최근 게임이 없습니다.")); return; }
            int sum = 0, wins = 0, tops = 0;
            for (JSONObject g : w.games) { int pl = g.optInt("placement"); sum += pl; if (pl == 1) wins++; if (pl <= 4) tops++; }
            float avg = sum / (float) w.games.size();
            gc.addView(p.statStrip(new String[][]{{Ui.f2(avg), "평균 등수"}, {wins + "번", "1등"}, {tops + "번", "순방 (4등 안)"}},
                    new int[]{Ui.avgColor(avg), placeColor(1), placeColor(4)}));
            for (JSONObject g : w.games) {
                View sep = new View(p.ctx); sep.setBackgroundColor(Ui.LN);
                gc.addView(sep, Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(0.5f))), 0, 8, 0, 0));
                gc.addView(gameView(g));
            }
        } else if (w.gamesLoading) loadingBox(gc, "최근 게임 불러오는 중…");
        else if (w.gamesErr != null) errorBox(gc, w.gamesErr, () -> { w.gamesErr = null; drawDetail(); });
        else if (w.notFound) gc.addView(p.note("자료가 없습니다."));
    }

    private static String queueName(int q) {
        switch (q) {
            case 1100: return "랭크";
            case 1090: return "일반";
            case 1130: return "초고속 모드";
            case 1160: return "더블 업";
            default: return "기타 게임";
        }
    }

    /** 판 등수 색: 1등 초록 · 2~4등(순방) 파랑 · 5~8등 회색 */
    static int placeColor(int pl) { return pl == 1 ? Ui.GOOD : pl >= 2 && pl <= 4 ? Ui.AC : Ui.TX3; }

    /** 한 판: 「#등수 · 랭크 · 레벨 9 · 3시간 전 · 32분」 + 특성 칩 + 챔피언 초상(별·아이템) + 증강 */
    private View gameView(JSONObject g) {
        LinearLayout c = Ui.col(p.ctx);
        c.setPadding(0, Ui.dp(8), 0, Ui.dp(2));
        LinearLayout top = Ui.row(p.ctx);
        top.setGravity(Gravity.CENTER_VERTICAL);
        int pl = g.optInt("placement");
        top.addView(Ui.line(p.ctx, "#" + pl, 15, placeColor(pl), true), Ui.margins(Ui.lp(-2, -2), 0, 0, 8, 0));
        List<String> info = new ArrayList<>();
        info.add(queueName(g.optInt("queueId")));
        if (g.optInt("level") > 0) info.add("레벨 " + g.optInt("level"));
        if (g.optLong("gameCreatedAt") > 0) info.add(DeckFinderFeature.ago(g.optLong("gameCreatedAt")));
        if (g.optInt("gameLength") > 0) info.add(Math.round(g.optInt("gameLength") / 60f) + "분");
        top.addView(Ui.line(p.ctx, String.join(" · ", info), 12, Ui.TX2, false), Ui.lpw(0, -2, 1));
        c.addView(top);

        // 상징 덱 카드의 보드 모양으로 바꿔 같은 칩·초상 줄을 씀
        JSONObject board = new JSONObject();
        try {
            JSONArray cs = new JSONArray(), ts = new JSONArray();
            JSONArray us = g.optJSONArray("units");
            if (us != null) for (int i = 0; i < us.length(); i++) {
                JSONObject u = us.optJSONObject(i);
                if (u == null) continue;
                JSONObject o = new JSONObject();
                o.put("key", u.optString("character_id"));
                o.put("tier", u.optInt("tier", 1));
                JSONArray its = u.optJSONArray("items");
                if (its != null) o.put("items", its);
                cs.put(o);
            }
            JSONArray tr = g.optJSONArray("traits");
            if (tr != null) for (int i = 0; i < tr.length(); i++) {
                JSONObject t = tr.optJSONObject(i);
                if (t == null) continue;
                JSONObject o = new JSONObject();
                o.put("key", t.optString("name"));
                o.put("style", t.optInt("style"));
                o.put("numUnits", t.optInt("num_units"));
                ts.put(o);
            }
            board.put("champions", cs);
            board.put("traits", ts);
        } catch (Exception ignore) {}
        c.addView(df.traitChips(board.optJSONArray("traits")), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        c.addView(df.units(board), Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));

        JSONArray ag = g.optJSONArray("augments");
        if (ag != null && ag.length() > 0) {
            Widgets.IconRow ar = new Widgets.IconRow(p.ctx, 26, false);
            ar.oneLine = true;
            ar.smallNames = true;
            ar.tap = p.nav();
            for (int i = 0; i < ag.length(); i++) {
                String api = ag.optString(i);
                if (api.isEmpty()) continue;
                Widgets.IconRow.E e = new Widgets.IconRow.E();
                e.b = Icons.get('a', api);
                Data.Aug da = p.data.augs.get(api);
                e.label = da == null ? api : da.name;
                e.border = Ui.LN;
                e.kind = 'a'; e.api = api;
                ar.es.add(e);
            }
            c.addView(ar, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        }
        return c;
    }
}
