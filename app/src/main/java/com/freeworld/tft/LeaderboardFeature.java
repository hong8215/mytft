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
 *  - 태그 없이 이름만 쓰고 엔터·「찾기」: lolchess 검색 화면이 부르는 GET /summoners-by-riotid/{이름} (전 서버, 많아야 20명, meta.totalCount = 전체 수)
 *    → 지금 지역 + 이름이 같은 사람(대소문자·띄어쓰기 무시)만. 1명이면 바로 그 사람 카드, 여러 명이면 「이름#태그 · 티어 LP」 목록에서 고름.
 *    자료 서버 오류면 순위표 2000위 안에서 같은 이름을 모두 찾음 (2000위 밖은 「이름#태그」로). 입력 중 자동완성은 하지 않음 (요청이 많아짐). 같은 검색은 5분 캐시
 * 상세 (순위표 줄·찾은 사람 카드를 누르면, 뒤로 가기로 돌아옴):
 *  - GET /summoners/{지역}/{이름-태그}/matches?page=N&size=10 (lolchess 프로필 「최근 게임」과 같은 자료) → 최근 n판, 맨 아래 「더 보기」로 다음 10판
 *    등수·게임 종류·레벨·○시간 전·특성 칩·챔피언 초상(별·아이템)·증강 — 칩/초상 줄은 상징 덱 카드(DeckFinderFeature)의 것을 그대로 씀
 *  - 맨 위 「시즌 N 종합」: /profile 의 summonerLeagues(1100) — 티어·LP·rating.{tier,wins,winrate,tops,toprate,plays}.percent(상위 %)·rating.tier.rank(순위).
 *    「다른 모드」는 같은 목록의 1130(초고속)·1160(더블 업)
 *  - 「티어 변화」: GET /summoners/{지역}/{이름-태그}/league-logs?queueId=1100&season=&page=1&size=100&sort=desc (lolchess 「LP 변화 추이」) → 20/50/100판 꺾은선
 *  - GET /summoners/{지역}/{이름-태그}/overviews → 랭크(1100) 「last20」 묶음 = lolchess 「최근 20 매치 랭크 통계」 (챔피언·시너지·아이템)
 *  - 한 판을 누르면 판 상세: GET /summoners/{지역}/{이름-태그}/matches/{지역}/{matchId}?season={시즌} (lolchess 판 펼치기와 같은 자료) → 8명 등수 순
 *    뒤로 가기는 ItemAugFeature 화면 쌓기에 (사람, 판) 을 같이 넣어 돌아옴 (snapshot/restore)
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
    private static boolean loadingMore, errMore; // errMore = 오류가 「더 보기」(2쪽 이후)에서 남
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
        long errAt, gamesErrAt;       // 오류가 난 시각 — 「내 아이디」 카드가 잠시 뒤 다시 받게 (12-28 사용자)
        long at, gamesAt;
        int gamesPage, gamesTotal = -1; boolean gamesEnd, moreLoading; String moreErr;   // 「더 보기」 쪽 넘김
        JSONObject ov; boolean ovLoading; String ovErr; long ovAt;                      // 최근 20판 랭크 통계 (overviews last20)
        JSONArray logs; boolean logsLoading; String logsErr; long logsAt; int graphSel = -1; // 티어 그래프 (league-logs, 최근 판부터)
        List<Integer> rank20; boolean rank20Loading; String rank20Err; long rank20At, rank20ErrAt; // 최근 20판 등수 (랭크만, 최근 것부터) (12-29 사용자)
        static String key(String r, String n, String t) { return r + "/" + (n + "-" + t).replace(" ", "").toLowerCase(Locale.ROOT); }
    }
    private static final Map<String, Who> people = new HashMap<>();
    static Who pick;                  // 상세 화면에 띄운 사람

    /** 태그 없이 이름으로 찾은 결과 (지금 지역 + 같은 이름만). 열쇠 = 지역/소문자 이름 */
    private static final class Names {
        final List<JSONObject> hits = new ArrayList<>();
        int total; boolean loading, board; String err; long at;
    }
    private static final Map<String, Names> names = new HashMap<>();

    /** 데이터를 내릴 때 (OverlayService.releaseData): 찾아 둔 사람·이름 검색 결과를 버림. 상세 화면에 띄운 사람(pick)은 남김 */
    static void dropCache() { people.clear(); names.clear(); keepPick(); dropPages20(""); } // 보관한 matches 쪽도 (12-29 사용자: 켤 때 느림)

    /** 상세에 띄운 사람은 목록에 다시 넣음: 빠져 있으면 새 판 확인(onNewGames)이 못 찾아 새 판이 반영 안 됐음 (12-28 사용자) */
    private static void keepPick() { if (pick != null) people.put(Who.key(pick.region, pick.name, pick.tag), pick); }
    static final String BY_NAME = "https://tft.dakgg.io/api/v1/summoners-by-riotid/";

    /** 판 상세 (한 판의 8명) */
    static final class Match {
        String region, name, tag, season, mePuuid; long id;
        JSONObject seed;              // 최근 전적 목록의 내 줄 (등수·게임 종류·시각·길이·패치)
        JSONObject data;              // match
        final Map<String, JSONObject> sum = new HashMap<>(), lg = new HashMap<>();
        boolean loading; String err; long at;
    }
    private static final Map<String, Match> matches = new HashMap<>();
    static Match pickMatch;           // 판 상세를 띄웠으면 (아니면 사람 상세)
    private static Object[] pendingPrev;
    static String statTab = "champ"; static boolean statAll;
    static int graphN = 50;           // 티어 그래프: 최근 몇 판 (20/50/100)

    /** 화면 쌓기(ItemAugFeature.push)가 부름: 떠나기 전의 (사람, 판) */
    static Object snapshot() {
        Object[] o = pendingPrev != null ? pendingPrev : new Object[]{pick, pickMatch};
        pendingPrev = null;
        return o;
    }

    /** 뒤로 가기(ItemAugFeature.goBack)가 부름 */
    static void restore(Object o) {
        if (!(o instanceof Object[])) return;
        Object[] a = (Object[]) o;
        pick = (Who) a[0]; pickMatch = (Match) a[1];
    }

    LeaderboardFeature(Panel p) { this.p = p; df = new DeckFinderFeature(p); RankerMine.setLive(this); }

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

    private void ensure(boolean wantMore) {
        String k = region;
        Res have = current(k);
        if (!wantMore && have != null) return;
        // 5분이 지나 받은 순위표가 버려졌으면 「더 보기」도 첫 쪽부터 (예전엔 첫 쪽을 「더 보기」로 받아 받은 시각이 0 → 곧바로 또 받음)
        final boolean more = wantMore && have != null;
        if (k.equals(loadingKey)) return;
        if (!more && k.equals(errKey) && !errMore) return; // 오류는 「다시 시도」를 눌러야 다시 (「더 보기」 오류는 첫 쪽 다시 받기를 막지 않음)
        int page = more ? have.rows.size() / 100 + 1 : 1;
        loadingKey = k; loadingMore = more; errKey = null; errMsg = null; errMore = false;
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
                if (fe == null && rs == null) { errKey = k; errMore = more; errMsg = "받은 자료를 읽지 못했습니다 (모양이 바뀌었을 수 있음)."; }
                else if (fe != null) { errKey = k; errMore = more; errMsg = fe; }
                else {
                    Res r = more ? have : new Res();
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

    static JSONObject get(String url) throws Exception { return new JSONObject(getText(url)); }

    private static String getText(String url) throws Exception {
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
                return bo.toString("UTF-8");
            }
        } finally { h.disconnect(); }
    }

    // ---- matches?size=20 한 쪽 공유 (12-29 사용자: 켤 때 느림) ----
    // 「최근 20판 등수」(loadRank20)와 「조합 성향」(RankerMine.loadTend)이 같은 사람의 같은 쪽을 따로 두 번 받았음
    // → 받은 글자를 5분 보관해 같이 쓰고, 받는 중인 쪽은 끝날 때까지 기다려 같은 결과를 씀. 고치는 쪽이 있어 부르는 쪽마다 새로 읽은 JSON 을 줌
    private static final class Page20 { String body; Exception err; boolean done; long at; }
    private static final Map<String, Page20> pages20 = new HashMap<>();

    /** 사람(지역·이름·태그)의 matches?page=N&size=20 */
    static JSONObject matches20(String region, String name, String tag, int page) throws Exception {
        String k = Who.key(region, name, tag) + "#" + page;
        Page20 pg; boolean mine = false;
        synchronized (pages20) {
            pg = pages20.get(k);
            if (pg != null && pg.done && System.currentTimeMillis() - pg.at >= CACHE_MS) pg = null;
            if (pg == null) {
                if (pages20.size() > 12) { java.util.Iterator<Page20> it = pages20.values().iterator(); while (it.hasNext()) if (it.next().done) it.remove(); } // 한 쪽이 수십~백 KB 라 몇 사람 몫만
                pg = new Page20(); pages20.put(k, pg); mine = true;
            }
        }
        if (mine) {
            String body = null; Exception ex = null;
            try { body = getText(SUM + region + "/" + enc(name + "-" + tag) + "/matches?hl=ko&page=" + page + "&size=20"); }
            catch (Exception e) { ex = e; }
            synchronized (pages20) {
                pg.body = body; pg.err = ex; pg.done = true; pg.at = System.currentTimeMillis();
                if (ex != null && pages20.get(k) == pg) pages20.remove(k); // 오류는 보관하지 않음 (다음에 다시 받음)
                pages20.notifyAll();
            }
        } else synchronized (pages20) { while (!pg.done) pages20.wait(); }
        if (pg.err != null) throw pg.err;
        return new JSONObject(pg.body);
    }

    /** 새 판이 생긴 사람: 보관한 쪽을 버림 (열쇠 = Who.key, 빈 글자면 모두) */
    static void dropPages20(String whoKey) {
        synchronized (pages20) {
            java.util.Iterator<Map.Entry<String, Page20>> it = pages20.entrySet().iterator();
            while (it.hasNext()) { Map.Entry<String, Page20> e = it.next(); if (e.getValue().done && (whoKey.isEmpty() || e.getKey().startsWith(whoKey + "#"))) it.remove(); }
        }
    }

    private boolean alive() {
        return ID.equals(Prefs.mode) && "list".equals(Prefs.screen) && box != null && box.isAttachedToWindow() && p.rootView() != null;
    }

    // ================= 화면 =================

    void renderList(LinearLayout v) {
        loadPrefs();
        RankerMine.badge = false; // 순위 탭을 열었으니 새 판 점은 끔
        LinearLayout top = Ui.col(p.ctx);
        top.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(4));
        top.addView(p.hscroll(p.chipRowQuick(REGIONS, region, i -> { // 지역 칩: 칩 모양과 순위표만 다시 (예전엔 패널 전체)
            region = REGIONS[i][0];
            sp(p.ctx).edit().putString("region", region).apply();
        })));
        View sb = p.nameFilter("이름 또는 이름#태그 (엔터로 lolchess 에서 찾기)");
        if (sb instanceof LinearLayout && ((LinearLayout) sb).getChildAt(1) instanceof android.widget.EditText)
            ((android.widget.EditText) ((LinearLayout) sb).getChildAt(1)).setOnEditorActionListener((x, a, e) -> { p.hideKeyboard(); search(); return true; });
        top.addView(sb, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        p.tierRefresh = () -> { if (box != null && box.isAttachedToWindow()) draw(); };
        v.addView(top);

        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        listRoot = Ui.col(p.ctx);
        listRoot.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        sv.addView(listRoot);
        box = listRoot; topSlot = null; // 칸은 draw 가 새로 만듦 (12-29 사용자: 켤 때 느림)
        p.tierScroller = sv; // 지역을 바꾸면 예전처럼 맨 위로
        listSv = sv;
        if (backY > 0) { int y = backY; backY = 0; sv.post(() -> sv.scrollTo(0, y)); } // 상세에서 돌아오면 보던 자리로 (12-23 사용자)
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
        draw();
    }

    // (12-29 사용자: 켤 때 느림) 응답(내 아이디 프로필·최근 판 등)이 올 때마다 목록 전체(순위표 100줄+)를 지우고 다시 붙였음
    // → 위 칸(내 아이디·검색)과 순위표 칸을 나눠 바뀐 칸만 다시 그림 (상세 화면의 slot 방식). 그리는 동안 box = 그 칸
    private LinearLayout listRoot, topSlot, boardSlot;
    private String topSig, boardSig;

    private void draw() {
        if (topSlot == null || topSlot.getParent() != listRoot) {
            listRoot.removeAllViews();
            topSlot = Ui.col(p.ctx); boardSlot = Ui.col(p.ctx);
            listRoot.addView(topSlot, Ui.lp(-1, -2));
            listRoot.addView(boardSlot, Ui.lp(-1, -2));
            topSig = null; boardSig = null;
        }
        ensure(false);
        String k = region;
        String q = Prefs.tierQuery.trim();
        String ts = q.isEmpty() ? mineSig() : null; // 검색 칸은 몇 줄뿐이라 매번 다시
        if (ts == null || !ts.equals(topSig)) {
            topSig = ts; box = topSlot;
            topSlot.removeAllViews();
            if (!q.isEmpty()) searchBox(q);
            else mineCards();
        }
        box = boardSlot;
        String bs = boardSig(k, q);
        if (bs.equals(boardSig)) return; // 순위표 자료·상태가 같음: 그대로 둠
        boardSig = bs;
        boardSlot.removeAllViews();
        drawBoard(k, q);
    }

    /** 화면 모양(글자 크기·테마 색) — 바뀌면 줄·칸을 다시 만듦 */
    private static String uiSig() {
        return Ui.scale + "/" + Ui.dp(100) + "/" + Ui.TX + "/" + Ui.TX2 + "/" + Ui.TX3 + "/" + Ui.AC + "/" + Ui.STAR + "/" + Ui.BAD + "/" + Ui.LN + "/" + Ui.BG2;
    }

    /** 내 아이디 카드·즐겨찾기 칩에 보이는 것 — 같으면 위 칸을 다시 그리지 않음. 받기 시작(오류 지우기·프로필·최근 판)은 매번 그대로 (12-29 사용자: 켤 때 느림) */
    private String mineSig() {
        StringBuilder sb = new StringBuilder(uiSig());
        for (RankerMine.Id me : RankerMine.mines(p.ctx)) {
            Who w = whoOf(me);
            clearOldErr(w); loadProfile(w); loadGames(w);
            sb.append('|').append(me.r).append('/').append(me.n).append('#').append(me.t).append(' ')
              .append(id(w.profile)).append(id(w.boardRow)).append(w.boardRank).append(w.loading).append(w.notFound).append(w.err != null)
              .append(id(w.games)).append(w.games == null ? 0 : w.games.size()).append(w.gamesLoading);
        }
        sb.append("|fav");
        for (RankerMine.Id f : RankerMine.favs(p.ctx)) sb.append('|').append(f.al).append(f.n);
        return sb.toString();
    }

    /** 순위표 칸에 보이는 것: 받은 순위표·줄 수·컷·갱신 시각·받는 중/오류·검색어 */
    private String boardSig(String k, String q) {
        Res r = current(k), old = cache.get(k);
        return uiSig() + "|" + k + "|" + q + "|" + id(r) + "|" + id(old)
                + (old == null ? "" : "|" + old.rows.size() + "|" + old.total + "|" + old.chal + "|" + old.gm + "|" + (old.updatedAt > 0 ? DeckFinderFeature.ago(old.updatedAt) : ""))
                + "|" + k.equals(loadingKey) + "|" + loadingMore + "|" + k.equals(errKey) + "|" + errMore + "|" + errMsg;
    }

    /** 순위표 칸 (예전 draw 의 아래쪽 그대로) */
    private void drawBoard(String k, String q) {
        Res r = current(k);
        boolean stale = false;
        if (r == null) {
            // 5분이 지나 다시 받는 동안(또는 그게 실패했을 때)은 옛 목록을 그대로 보여 줌 —
            // 예전엔 「불러오는 중」 상자만 그려 상세에서 돌아온 자리(backY)가 맨 위로 튐 (12-28 사용자)
            Res old = cache.get(k);
            boolean firstErr = k.equals(errKey) && !errMore;
            if (old != null && !old.rows.isEmpty() && (k.equals(loadingKey) || firstErr)) {
                r = old; stale = true;
                if (firstErr) errorBox(errMsg, () -> { errKey = null; ensure(false); draw(); });
            } else {
                if (firstErr) errorBox(errMsg, () -> { errKey = null; ensure(false); draw(); });
                else loadingBox("불러오는 중…");
                return;
            }
        }

        if (!q.isEmpty()) { filtered(r, q, stale); return; }

        // 컷 카드
        String when = r.updatedAt > 0 ? DeckFinderFeature.ago(r.updatedAt) + " 갱신" : null;
        LinearLayout cc = p.card(box, "티어 컷", regionName(k) + " 서버" + (when == null ? "" : " · " + when) + (stale && k.equals(loadingKey) ? " · 새로 받는 중…" : ""));
        cc.addView(p.statStrip(new String[][]{{lp(r.chal), "챌린저 컷"}, {lp(r.gm), "그랜드마스터 컷"}},
                new int[]{tierColor("CHALLENGER"), tierColor("GRANDMASTER")}));
        TextView n = p.note("lolchess.gg 순위표의 컷과 같은 값 · 5분마다 다시 받음");
        n.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11 * Ui.scale);
        n.setTextColor(Ui.TX3);
        // 새로고침: 5분을 기다리지 않고 지금 순위표를 다시 받음 (12-28 사용자)
        LinearLayout nrow = Ui.row(p.ctx);
        nrow.setPadding(0, Ui.dp(8), 0, 0);
        nrow.addView(n, Ui.lpw(0, -2, 1));
        TextView rf = Ui.button(p.ctx, "새로고침");
        rf.setOnClickListener(x -> refreshBoard());
        nrow.addView(rf, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        cc.addView(nrow);

        // 순위 목록
        LinearLayout lc = p.card(box, "순위표", "상위 " + String.format(Locale.ROOT, "%,d", Math.max(r.total, r.rows.size())) + "명 · LP 순");
        if (r.rows.isEmpty()) {
            lc.addView(p.note("순위표가 비어 있습니다 (시즌 초에는 아직 없을 수 있음)."));
            return;
        }
        for (int i = 0; i < r.rows.size(); i++) {
            if (i > 0) lc.addView(sep(), Ui.lp(-1, Math.max(1, Ui.dp(0.5f))));
            lc.addView(cachedRow(r, i + 1, r.rows.get(i))); // 받아 둔 줄은 다시 만들지 않고 붙이기만 (12-28 사용자)
        }
        if (!stale) moreArea(r, k); // 옛 목록을 보이는 중엔 「더 보기」 없음 (첫 쪽부터 다시 받는 중)
    }

    /** 구분선 한 줄 */
    private View sep() {
        View sep = new View(p.ctx); sep.setBackgroundColor(Ui.LN);
        return sep;
    }

    /** 목록 맨 아래: 더 불러오는 중 / 「더 보기」 오류 / 「더 보기」 단추 (순위표·검색 결과 같이 씀) */
    private void moreArea(Res r, String k) {
        if (r.rows.size() >= r.total) return;
        if (k.equals(loadingKey)) loadingBox("더 불러오는 중…");
        else if (k.equals(errKey)) errorBox(errMsg, () -> { errKey = null; ensure(true); draw(); });
        else {
            TextView more = Ui.button(p.ctx, "더 보기 (" + r.rows.size() + " / " + r.total + ")");
            more.setOnClickListener(x -> {
                ensure(true);
                // 전체를 다시 그리지 않고 단추 자리(맨 아래)만 「더 불러오는 중…」으로 — 다 받으면 그때 한 번만 그림 (12-28 사용자)
                if (k.equals(loadingKey) && more.getParent() == box) { box.removeView(more); loadingBox("더 불러오는 중…"); }
                else draw();
            });
            box.addView(more, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 4));
        }
    }

    /** 순위 줄 재사용: 지역마다 (받은 순위표, 줄 자료 → 줄 View). 순위표를 새로 받거나 화면 모양(테마·글자 크기)이 바뀌면 버림 (12-28 사용자) */
    private static final class RowCache {
        Res res;
        final Map<JSONObject, View> views = new java.util.IdentityHashMap<>();
    }
    private final Map<String, RowCache> rowCache = new HashMap<>();
    private String rowSig;

    /** 같은 줄 자료면 전에 만든 View 를 떼어 와 다시 씀 (줄당 뷰 약 13개를 매번 새로 만들던 것) (12-28 사용자) */
    private View cachedRow(Res r, int no, JSONObject o) {
        String sig = uiSig();
        if (!sig.equals(rowSig)) { rowCache.clear(); rowSig = sig; }
        RowCache c = rowCache.get(region);
        if (c == null || c.res != r) {
            if (c == null && rowCache.size() >= 3) rowCache.clear(); // 지역을 여럿 돌아도 메모리가 늘지 않게
            c = new RowCache(); c.res = r;
            rowCache.put(region, c);
        }
        View v = c.views.get(o);
        if (v == null) { v = row(no, o); c.views.put(o, v); }
        else if (v.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) v.getParent()).removeView(v);
        return v;
    }

    /** 순위표 새로고침: 지금 지역의 받아 둔 순위표를 버리고 첫 쪽부터 다시 받음 */
    private void refreshBoard() {
        if (region.equals(loadingKey)) { p.toast("불러오는 중입니다"); return; }
        cache.remove(region); errKey = null; errMsg = null; errMore = false;
        // 「내 아이디」 카드도 오류를 지워 다시 받게 (12-28 사용자)
        for (RankerMine.Id me : RankerMine.mines(p.ctx)) {
            Who w = people.get(Who.key(me.r, me.n, me.t));
            if (w != null) { w.err = null; w.gamesErr = null; }
        }
        p.toast("순위표를 새로 불러옵니다");
        if (listSv != null) listSv.scrollTo(0, 0);
        draw();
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
        sr.setGravity(Gravity.CENTER_VERTICAL);
        String div = o.optString("rank");
        sr.addView(emblem(tier, div, 18), Ui.margins(Ui.lp(Ui.dp(18), Ui.dp(18)), 0, 0, 4, 0));
        // 다이아 이하(순위표가 작은 서버)는 단계도 — 이름 검색 줄·찾은 사람 카드와 같게 「Diamond II」
        sr.addView(Ui.line(p.ctx, tierName(tier) + (apex(tier) || div.isEmpty() ? "" : " " + div), 11, tierColor(tier), true));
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

    /** 순위·전적의 티어 이름은 lolchess 처럼 영어 (Emerald, Challenger …) — 12-22 사용자 */
    static String tierName(String t) {
        if (t == null || t.isEmpty()) return "";
        switch (t) {
            case "GRANDMASTER": return "Grandmaster";
            case "UNRANKED": return "Unranked";
            default: return t.substring(0, 1) + t.substring(1).toLowerCase(Locale.ROOT);
        }
    }

    /** 티어 글자 색 (엠블럼 색과 어울리게, 어두운·밝은 화면 모두 읽히는 정도) */
    static int tierColor(String t) {
        switch (t == null ? "" : t) {
            case "CHALLENGER": return Ui.STAR;
            case "GRANDMASTER": return Ui.BAD;
            case "MASTER": return 0xFFB06BEA;
            case "DIAMOND": return 0xFF5A8DEB;
            case "EMERALD": return 0xFF22B573;
            case "PLATINUM": return 0xFF3AAFA9;
            case "GOLD": return 0xFFD4A23A;
            case "SILVER": return 0xFF95A3B3;
            case "BRONZE": return 0xFFB0754E;
            case "IRON": return 0xFF8A7F7A;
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

    private void errorBox(LinearLayout parent, String msg, Runnable retry) { errorBox(p, parent, msg, retry); }

    /** 실패 상자 — 로비 정찰(MatchExtra)도 같은 모양으로 씀 (12-28 사용자) */
    static void errorBox(Panel p, LinearLayout parent, String msg, Runnable retry) {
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

    static Who who(String r, String n, String t) {
        String k = Who.key(r, n, t);
        Who w = people.get(k);
        if (w == null) {
            if (people.size() > 60) { people.clear(); keepPick(); } // 끝없이 찾아도 메모리가 늘지 않게 (상세에 띄운 사람은 남김, 12-28 사용자)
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
        // 태그는 자동으로 붙이지 않음 (12-21 사용자): 태그가 없으면 lolchess 이름 검색으로 같은 이름을 모두 찾음
        if (nt[1] == null || nt[1].isEmpty()) {
            Names ns = names.get(nameKey(region, nt[0]));
            if (ns != null && ns.err != null) ns.err = null;
            loadNames(region, nt[0]);
            if (box != null && box.isAttachedToWindow()) draw();
            return;
        }
        Who w = who(region, nt[0], nt[1]);
        w.tagGuessed = false;
        w.err = null;
        loadProfile(w);
        if (box != null && box.isAttachedToWindow()) draw();
    }

    static String enc(String s) {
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
                    full = scanBoard(w.region);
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
                if (ff != null) keepFirstPage(w.region, ff); // 2,000줄을 화면 순위표에 넣지 않음 (12-29 사용자: 켤 때 느림)
                if (fg != null) {
                    w.profile = fg; w.notFound = false; w.at = System.currentTimeMillis();
                    JSONObject sm = fg.optJSONObject("summoner");
                    if (sm != null) { w.puuid = sm.optString("puuid", w.puuid); w.showName = sm.optString("gameName", null); w.showTag = sm.optString("tagLine", null); }
                } else if (fnf) { w.notFound = true; w.scanned = false; w.at = System.currentTimeMillis(); }
                else if (fs) {
                    if (fb != null) { w.boardRow = fb; w.boardRank = fr; w.puuid = fb.optString("puuid", w.puuid); w.showName = fb.optString("gameName"); w.showTag = fb.optString("tagLine"); }
                    else w.notFound = true;
                    w.scanned = true; w.at = System.currentTimeMillis();
                } else { w.err = fe; w.errAt = System.currentTimeMillis(); }
                refresh();
            });
        }, "fw-ranker").start();
    }

    /** 찾기용으로 받은 순위표 2000위(scanBoard)는 화면 순위표에 다 넣지 않음: 받아 둔 게 없거나 5분이 지났을 때만 첫 쪽(100명)을 넣어
     *  「더 보기」는 예전처럼 쪽 단위로 — 예전엔 2,000줄이 들어가 순위 탭을 열면 2,000줄을 한 번에 그렸음 (12-29 사용자: 켤 때 느림) */
    private static void keepFirstPage(String region, Res full) {
        if (current(region) != null || region.equals(loadingKey) || full.rows.isEmpty()) return;
        Res r = new Res();
        r.chal = full.chal; r.gm = full.gm; r.updatedAt = full.updatedAt; r.at = full.at;
        r.total = Math.max(full.total, full.rows.size());
        r.rows.addAll(full.rows.subList(0, Math.min(100, full.rows.size())));
        cache.put(region, r);
    }

    /** 순위표 2000위(20쪽)를 모두 받음 (자료 서버 프로필·검색이 안 될 때만) */
    private static Res scanBoard(String region) throws Exception {
        Res full = new Res();
        for (int pg = 1; pg <= 20; pg++) {
            JSONObject o = get(API + region + "?hl=ko&tier=ALL&queueId=1100&page=" + pg);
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
        return full;
    }

    private static String nameKey(String r, String n) { return r + "/" + norm(n); }

    private static boolean fresh(Names ns) { return ns != null && ns.at > 0 && System.currentTimeMillis() - ns.at < CACHE_MS; }

    /** 태그 없이 이름만: lolchess 이름 검색 → 지금 지역의 같은 이름. 안 되면 순위표 2000위에서 같은 이름 */
    private void loadNames(String region, String name) {
        String k = nameKey(region, name);
        Names have = names.get(k);
        if (have != null && (have.loading || fresh(have) || have.err != null)) return;
        if (names.size() > 30) names.clear();
        Names ns = new Names();
        ns.loading = true;
        names.put(k, ns);
        new Thread(() -> {
            List<JSONObject> hits = new ArrayList<>(); int total = 0; boolean board = false; String err = null; Res full = null;
            try {
                JSONObject d = get(BY_NAME + enc(name));
                JSONObject m = d.optJSONObject("meta");
                total = m == null ? 0 : m.optInt("totalCount");
                JSONArray ss = d.optJSONArray("summoners");
                if (ss == null) throw new org.json.JSONException("summoners");
                for (int i = 0; i < ss.length(); i++) {
                    JSONObject s = ss.optJSONObject(i);
                    if (s != null && region.equalsIgnoreCase(s.optString("shard")) && norm(s.optString("gameName")).equals(norm(name))) hits.add(s);
                }
            } catch (Exception e) {
                if (is404(e)) total = 0; // 없는 이름
                else {
                    err = errText(e);
                    try { // 자료 서버 오류: 순위표 2000위 안에서 같은 이름
                        full = scanBoard(region);
                        for (int i = 0; i < full.rows.size(); i++) {
                            JSONObject x = full.rows.get(i);
                            if (!norm(x.optString("gameName")).equals(norm(name))) continue;
                            JSONObject c = new JSONObject(x.toString());
                            c.put("_rank", i + 1);
                            hits.add(c);
                        }
                        board = true; err = null;
                    } catch (Exception ignore) { full = null; }
                }
            }
            final List<JSONObject> fh = hits; final int ft = total; final boolean fb = board; final String fe = err; final Res ff = full;
            main.post(() -> {
                ns.loading = false;
                if (ff != null) keepFirstPage(region, ff); // 2,000줄을 화면 순위표에 넣지 않음 (12-29 사용자: 켤 때 느림)
                if (fe != null) ns.err = fe;
                else {
                    ns.hits.addAll(fh); ns.total = ft; ns.board = fb; ns.at = System.currentTimeMillis();
                    if (fh.size() == 1) loadProfile(whoFrom(region, fh.get(0), fb)); // 한 명이면 바로 그 사람
                }
                refresh();
            });
        }, "fw-ranker-names").start();
    }

    /** 이름 검색 결과 한 줄 → 사람 (검색 자료면 puuid, 순위표 자료면 순위 줄도 같이) */
    private static Who whoFrom(String region, JSONObject o, boolean board) {
        Who w = who(region, o.optString("gameName"), o.optString("tagLine"));
        if (w.puuid == null) w.puuid = o.optString("puuid", null);
        if (w.showName == null) { w.showName = o.optString("gameName"); w.showTag = o.optString("tagLine"); }
        if (board && w.profile == null) {
            w.boardRow = o; w.boardRank = o.optInt("_rank", -1);
            w.scanned = true; w.notFound = false;
            if (w.at == 0) w.at = System.currentTimeMillis();
        }
        return w;
    }

    /** matches 한 쪽 받기 → 내 참가 정보 + 게임 정보. res[0] = 전체 판 수(모르면 -1), res[1] = 받은 판 수 */
    private static List<JSONObject> fetchGames(Who w, int page, int[] res, String[] pu) throws Exception {
        JSONObject g = get(SUM + w.region + "/" + enc(w.name + "-" + w.tag) + "/matches?hl=ko&page=" + page + "&size=10");
        JSONObject meta = g.optJSONObject("meta");
        res[0] = meta == null ? -1 : meta.optInt("totalCount", -1);
        if (pu[0] == null) { // 프로필 없이 열었으면 응답의 참가자 이름으로 나를 찾음
            JSONArray ss = g.optJSONArray("summoners");
            if (ss != null) for (int i = 0; i < ss.length(); i++) {
                JSONObject s = ss.optJSONObject(i);
                if (s != null && norm(s.optString("gameName")).equals(norm(w.name)) && norm(s.optString("tagLine")).equals(norm(w.tag))) { pu[0] = s.optString("puuid"); break; }
            }
        }
        JSONArray ms = g.optJSONArray("matches");
        if (ms == null) throw new org.json.JSONException("matches");
        res[1] = ms.length();
        List<JSONObject> out = new ArrayList<>();
        for (int i = 0; i < ms.length(); i++) {
            JSONObject m = ms.optJSONObject(i);
            JSONArray ps = m == null ? null : m.optJSONArray("participants");
            if (ps == null) continue;
            for (int k = 0; k < ps.length(); k++) {
                JSONObject x = ps.optJSONObject(k);
                if (x == null || pu[0] == null || !pu[0].equals(x.optString("puuid"))) continue;
                JSONObject me = new JSONObject(x.toString());
                me.put("queueId", m.optInt("queueId"));
                me.put("gameCreatedAt", m.optLong("gameCreatedAt"));
                me.put("gameLength", m.optInt("gameLength"));
                me.put("matchId", m.optLong("matchId"));
                me.put("season", m.optString("season"));
                me.put("patchVersion", m.optString("patchVersion"));
                out.add(me);
                break;
            }
        }
        return out;
    }

    /** 최근 10판 받기 (lolchess 「최근 게임」과 같은 자료). 5분이 지나면 「더 보기」로 몇 쪽을 받았든 첫 쪽부터 다시 (12-28 사용자) */
    private void loadGames(Who w) {
        if (w.gamesLoading || w.moreLoading || w.gamesErr != null || w.notFound) return; // 「더 보기」 받는 중이면 끝난 뒤에
        if (w.games != null && System.currentTimeMillis() - w.gamesAt < CACHE_MS) return;
        w.gamesLoading = true;
        new Thread(() -> {
            List<JSONObject> out = null; String err = null; String[] pu = {w.puuid}; int[] res = new int[2];
            try { out = fetchGames(w, 1, res, pu); }
            catch (Exception e) { err = is404(e) ? "lolchess 에 없는 이름입니다." : errText(e); out = null; }
            final List<JSONObject> fo = out; final String fe = err; final String fp = pu[0];
            main.post(() -> {
                w.gamesLoading = false;
                if (fo != null) {
                    w.games = fo; w.gamesAt = System.currentTimeMillis(); w.gamesPage = 1; w.gamesTotal = res[0];
                    w.gamesEnd = res[1] < 10 || (res[0] >= 0 && res[0] <= 10); w.moreErr = null;
                    if (w.puuid == null) w.puuid = fp;
                }
                else { w.gamesErr = fe; w.gamesErrAt = System.currentTimeMillis(); }
                refresh();
            });
        }, "fw-ranker-games").start();
    }

    /** 「더 보기」: 다음 10판 */
    private void loadMore(Who w) {
        if (w.moreLoading || w.gamesEnd || w.games == null || w.gamesLoading) return;
        w.moreLoading = true; w.moreErr = null;
        int page = w.gamesPage + 1;
        new Thread(() -> {
            List<JSONObject> out = null; String err = null; String[] pu = {w.puuid}; int[] res = new int[2];
            try { out = fetchGames(w, page, res, pu); }
            catch (Exception e) { err = errText(e); out = null; }
            final List<JSONObject> fo = out; final String fe = err;
            main.post(() -> {
                w.moreLoading = false;
                // 받는 사이 새 판 확인·새로 받기로 첫 쪽부터 다시 받게 됐으면 이 쪽은 버림 (12-28 사용자)
                if (w.games == null || w.gamesPage != page - 1) { refresh(); return; }
                if (fo != null) {
                    java.util.Set<Long> have = new java.util.HashSet<>();
                    for (JSONObject g : w.games) have.add(g.optLong("matchId"));
                    for (JSONObject g : fo) if (have.add(g.optLong("matchId"))) w.games.add(g);
                    w.gamesPage = page;
                    if (res[0] >= 0) w.gamesTotal = res[0];
                    w.gamesEnd = res[1] < 10 || (w.gamesTotal >= 0 && page * 10 >= w.gamesTotal);
                } else w.moreErr = fe;
                refresh();
            });
        }, "fw-ranker-more").start();
    }

    /** 최근 20판 랭크 통계: overviews 의 랭크(1100)·가장 최근 시즌·「last20」 묶음 */
    private void loadOverview(Who w) {
        if (w.ovLoading || w.ovErr != null || w.notFound) return;
        if (w.ovAt > 0 && System.currentTimeMillis() - w.ovAt < CACHE_MS) return;
        w.ovLoading = true;
        new Thread(() -> {
            JSONObject got = null; String err = null;
            try {
                JSONObject d = get(SUM + w.region + "/" + enc(w.name + "-" + w.tag) + "/overviews?hl=ko");
                JSONArray os = d.optJSONArray("summonerSeasonOverviews");
                if (os == null) throw new org.json.JSONException("overviews");
                JSONObject best = null;
                for (int i = 0; i < os.length(); i++) {
                    JSONObject o = os.optJSONObject(i);
                    if (o != null && o.optInt("queueId") == 1100 && (best == null || o.optString("season").compareTo(best.optString("season")) > 0)) best = o;
                }
                JSONArray st = best == null ? null : best.optJSONArray("matchStats");
                if (st != null) for (int i = 0; i < st.length(); i++) {
                    JSONObject s = st.optJSONObject(i);
                    if (s != null && "last20".equals(s.optString("key"))) { got = s; break; }
                }
            } catch (Exception e) { err = is404(e) ? "lolchess 에 없는 이름입니다." : errText(e); }
            final JSONObject fg = got; final String fe = err;
            main.post(() -> {
                w.ovLoading = false;
                if (fe != null) w.ovErr = fe;
                else { w.ov = fg; w.ovAt = System.currentTimeMillis(); }
                refresh();
            });
        }, "fw-ranker-ov").start();
    }

    /** 티어 그래프 자료: lolchess 「LP 변화 추이」와 같은 GET /summoners/{지역}/{이름-태그}/league-logs?queueId=1100&season=&page=1&size=100&sort=desc
     *  한 줄 = [시각(ms), 티어, 단계, LP, 시즌 판수, 순방 수], 최근 것부터 (size 보다 1개 더 옴 = 그 앞 상태). 프로필을 받은 뒤에 시즌을 붙여 부름 */
    private void loadLogs(Who w) {
        if (w.logsLoading || w.logsErr != null || w.notFound) return;
        if (w.logsAt > 0 && System.currentTimeMillis() - w.logsAt < CACHE_MS) return;
        if (w.profile == null && w.boardRow == null) return;
        JSONObject lg = league(w.profile);
        String season = lg == null ? "" : lg.optString("season", "");
        w.logsLoading = true;
        new Thread(() -> {
            JSONArray got = null; String err = null;
            try {
                JSONObject d = get(SUM + w.region + "/" + enc(w.name + "-" + w.tag) + "/league-logs?queueId=1100"
                        + (season.isEmpty() ? "" : "&season=" + enc(season)) + "&page=1&size=100&sort=desc");
                got = d.optJSONArray("summonerLeagueLogs");
                if (got == null) throw new org.json.JSONException("league-logs");
            } catch (Exception e) { err = is404(e) ? "lolchess 에 없는 이름입니다." : errText(e); }
            final JSONArray fg = got; final String fe = err;
            main.post(() -> {
                w.logsLoading = false;
                if (fe != null) w.logsErr = fe;
                else { w.logs = fg; w.logsAt = System.currentTimeMillis(); w.graphSel = -1; }
                refresh();
            });
        }, "fw-ranker-lp").start();
    }

    private boolean rank20RetryPosted;

    /** 최근 20판 등수 (랭크): matches?size=20 을 쪽 넘겨 랭크(1100) 판의 내 등수만 모음 (RankerMine.loadTend 와 같은 방식).
     *  많아야 3쪽, 20판 모이면 멈춤. 첫 랭크 판과 시즌이 다른 판이 나오면 거기서 끊음 (= 이번 시즌만).
     *  오류는 RETRY_MS 뒤에 지우고 다시 받음 (clearOldErr 와 같은 방식) (12-29 사용자) */
    private void loadRank20(Who w) {
        if (w.rank20Loading || w.notFound) return;
        long now = System.currentTimeMillis();
        if (w.rank20Err != null) {
            if (now - w.rank20ErrAt >= RETRY_MS) w.rank20Err = null;
            else {
                if (!rank20RetryPosted) {
                    rank20RetryPosted = true;
                    main.postDelayed(() -> { rank20RetryPosted = false; if (aliveDetail() && pickMatch == null) drawDetail(); }, RETRY_MS - (now - w.rank20ErrAt) + 50);
                }
                return;
            }
        }
        if (w.rank20 != null && now - w.rank20At < CACHE_MS) return;
        w.rank20Loading = true;
        String known = w.puuid;
        new Thread(() -> {
            List<Integer> got = new ArrayList<>(); String err = null; String pu = known;
            try {
                String season = null; boolean stop = false;
                for (int page = 1; page <= 3 && got.size() < 20 && !stop; page++) {
                    JSONObject g = matches20(w.region, w.name, w.tag, page); // 조합 성향과 같은 쪽을 같이 씀 (12-29 사용자: 켤 때 느림)
                    if (pu == null) pu = RankerMine.puuidOf(g, w.name, w.tag);
                    JSONArray ms = g.optJSONArray("matches");
                    if (ms == null) throw new org.json.JSONException("matches");
                    for (int i = 0; i < ms.length() && got.size() < 20; i++) {
                        JSONObject m = ms.optJSONObject(i);
                        if (m == null || m.optInt("queueId") != 1100) continue;
                        String se = m.optString("season");
                        if (season == null) season = se;
                        else if (!se.isEmpty() && !season.isEmpty() && !se.equals(season)) { stop = true; break; }
                        JSONArray ps = m.optJSONArray("participants");
                        if (ps != null && pu != null) for (int k = 0; k < ps.length(); k++) {
                            JSONObject x = ps.optJSONObject(k);
                            if (x != null && pu.equals(x.optString("puuid"))) { int pl = x.optInt("placement"); if (pl >= 1 && pl <= 8) got.add(pl); break; }
                        }
                    }
                    if (ms.length() < 20) break;
                }
            } catch (Exception e) { err = is404(e) ? "lolchess 에 없는 이름입니다." : errText(e); }
            final String fe = err; final String fp = pu;
            main.post(() -> {
                w.rank20Loading = false;
                if (fe != null) { w.rank20Err = fe; w.rank20ErrAt = System.currentTimeMillis(); }
                else { w.rank20 = got; w.rank20At = System.currentTimeMillis(); if (w.puuid == null && fp != null) w.puuid = fp; }
                refresh();
            });
        }, "fw-ranker-rank20").start();
    }

    /** 판 상세 받기 */
    private void loadMatch(Match m) {
        if (m.loading || m.err != null || m.data != null) return;
        m.loading = true;
        new Thread(() -> {
            JSONObject got = null; String err = null;
            try {
                got = get(SUM + m.region + "/" + enc(m.name + "-" + m.tag) + "/matches/" + m.region + "/" + m.id + "?season=" + enc(m.season) + "&hl=ko");
                if (got.optJSONObject("match") == null) throw new org.json.JSONException("match");
            } catch (Exception e) { err = is404(e) ? "lolchess 에 이 판 자료가 없습니다." : errText(e); got = null; }
            final JSONObject fg = got; final String fe = err;
            main.post(() -> {
                m.loading = false;
                if (fg != null) {
                    m.data = fg.optJSONObject("match"); m.at = System.currentTimeMillis();
                    JSONArray ss = fg.optJSONArray("summoners");
                    if (ss != null) for (int i = 0; i < ss.length(); i++) { JSONObject s = ss.optJSONObject(i); if (s != null) m.sum.put(s.optString("puuid"), s); }
                    JSONArray ls = fg.optJSONArray("summonerLeagues");
                    if (ls != null) for (int i = 0; i < ls.length(); i++) {
                        JSONObject l = ls.optJSONObject(i);
                        if (l != null && (l.optInt("queueId") == 1100 || !m.lg.containsKey(l.optString("puuid")))) m.lg.put(l.optString("puuid"), l);
                    }
                } else m.err = fe;
                refresh();
            });
        }, "fw-ranker-match").start();
    }

    void refresh() {
        if (alive()) draw();
        else if (aliveDetail()) { if (pickMatch != null) drawMatch(); else drawDetail(); }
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
        if (nt[1] == null || nt[1].isEmpty()) { nameBox(nt[0]); return; } // 태그 없음: 같은 이름 모두 (태그 자동으로 안 붙임)
        String tag = nt[1];
        Who w = people.get(Who.key(region, nt[0], tag));
        if (w != null && w.loading) { loadingBox(box, "lolchess 에서 「" + nt[0] + "#" + tag + "」 찾는 중…"); return; }
        if (w != null && w.err != null) { errorBox(box, w.err, () -> { w.err = null; loadProfile(w); draw(); }); return; }
        if (w != null && fresh(w)) { resultCard(w); return; }
        TextView b = Ui.primary(p.ctx, "「" + nt[0] + "#" + tag + "」 찾기");
        b.setOnClickListener(x -> { p.hideKeyboard(); search(); });
        box.addView(b, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 8));
    }

    /** 태그 없이 이름만 썼을 때: 찾기 단추 / 찾는 중 / 1명이면 그 사람 카드 / 여러 명이면 고르는 목록 */
    private void nameBox(String name) {
        Names ns = names.get(nameKey(region, name));
        if (ns != null && ns.loading) { loadingBox(box, "lolchess 에서 「" + name + "」 찾는 중…"); return; }
        if (ns != null && ns.err != null) { errorBox(box, ns.err, () -> { ns.err = null; loadNames(region, name); draw(); }); return; }
        if (!fresh(ns)) {
            TextView b = Ui.primary(p.ctx, "「" + name + "」 찾기 (같은 이름 모두)");
            b.setOnClickListener(x -> { p.hideKeyboard(); search(); });
            box.addView(b, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 8));
            return;
        }
        String outside = ns.board ? "lolchess 이름 검색 자료를 받지 못해 순위표 2000위 안에서만 찾음 · 2000위 밖 사람은 「이름#태그」로 쓰세요." : null;
        if (ns.hits.size() == 1) {
            Who w = whoFrom(region, ns.hits.get(0), ns.board);
            if (w.loading) loadingBox(box, "불러오는 중…");
            else if (w.err != null) errorBox(box, w.err, () -> { w.err = null; loadProfile(w); draw(); });
            else if (fresh(w)) resultCard(w);
            else { loadProfile(w); loadingBox(box, "불러오는 중…"); }
            if (outside != null) { TextView n = p.note(outside); n.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11 * Ui.scale); n.setTextColor(Ui.TX3); box.addView(n, Ui.margins(Ui.lp(-1, -2), 2, 0, 2, 8)); }
            return;
        }
        LinearLayout c = p.card(box, ns.hits.isEmpty() ? "찾은 사람" : "같은 이름 " + ns.hits.size() + "명",
                regionName(region) + " 서버" + (ns.hits.isEmpty() ? "" : " · 누르면 최근 전적"));
        if (ns.hits.isEmpty()) {
            c.addView(p.note(ns.board ? "2000위 안에 「" + name + "」 이(가) 없습니다. 2000위 밖 사람은 「이름#태그」로 쓰세요."
                    : "lolchess 에 " + regionName(region) + " 서버 「" + name + "」 이(가) 없습니다."
                      + (ns.total > 20 ? " 이름이 같은 사람이 많아(전 서버 " + String.format(Locale.ROOT, "%,d", ns.total) + "명) 다 보지 못했을 수 있습니다 — 「이름#태그」로 쓰세요." : "")));
            return;
        }
        for (int i = 0; i < ns.hits.size(); i++) {
            if (i > 0) { View sep = new View(p.ctx); sep.setBackgroundColor(Ui.LN); c.addView(sep, Ui.lp(-1, Math.max(1, Ui.dp(0.5f)))); }
            c.addView(nameRow(ns.hits.get(i), ns.board));
        }
        String tail = outside != null ? outside
                : ns.total > 20 ? "이름이 같은 사람이 전 서버에 " + String.format(Locale.ROOT, "%,d", ns.total) + "명 — lolchess 가 20명까지만 알려 줘서 빠진 사람은 「이름#태그」로 쓰세요." : null;
        if (tail != null) { TextView n = p.note(tail); n.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11 * Ui.scale); n.setTextColor(Ui.TX3); n.setPadding(0, Ui.dp(6), 0, 0); c.addView(n); }
    }

    /** 같은 이름 목록 한 줄: 이름#태그 / 티어(·레벨) … LP › */
    private View nameRow(JSONObject o, boolean board) {
        LinearLayout r = Ui.row(p.ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(7), 0, Ui.dp(7));
        String tier, rank; int lpv;
        if (board) { tier = o.optString("tier"); rank = o.optString("rank"); lpv = o.optInt("leaguePoints", -1); }
        else {
            JSONObject lg = null;
            JSONArray ls = o.optJSONArray("summonerLeagues");
            if (ls != null) for (int i = 0; i < ls.length(); i++) { JSONObject x = ls.optJSONObject(i); if (x != null && x.optInt("queueId") == 1100) lg = x; }
            tier = lg == null ? "" : lg.optString("tier"); rank = lg == null ? "" : lg.optString("rank"); lpv = lg == null ? -1 : lg.optInt("leaguePoints", -1);
        }
        LinearLayout nc = Ui.col(p.ctx);
        LinearLayout nr = Ui.row(p.ctx);
        nr.addView(Ui.line(p.ctx, o.optString("gameName", "?"), 13, Ui.TX, true));
        nr.addView(Ui.line(p.ctx, " #" + o.optString("tagLine"), 11, Ui.TX3, false));
        nc.addView(nr);
        LinearLayout sr = Ui.row(p.ctx);
        // 상세와 같은 표기 (12-28 사용자)
        sr.addView(Ui.line(p.ctx, tier.isEmpty() ? "랭크 기록 없음" : tierLabel(tier, rank), 11, tier.isEmpty() ? Ui.TX3 : tierColor(tier), true));
        if (board && o.optInt("_rank") > 0) sr.addView(Ui.line(p.ctx, "  " + String.format(Locale.ROOT, "%,d위", o.optInt("_rank")), 11, Ui.TX2, false));
        else if (o.optInt("summonerLevel") > 0) sr.addView(Ui.line(p.ctx, "  레벨 " + o.optInt("summonerLevel"), 11, Ui.TX2, false));
        sr.setPadding(0, Ui.dp(2), 0, 0);
        nc.addView(sr);
        r.addView(nc, Ui.lpw(0, -2, 1));
        if (lpv >= 0 && !tier.isEmpty()) r.addView(Ui.line(p.ctx, String.format(Locale.ROOT, "%,d LP", lpv), 13, Ui.TX, true), Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        r.addView(Ui.line(p.ctx, "  ›", 16, Ui.TX3, false));
        r.setOnClickListener(x -> open(whoFrom(region, o, board)));
        return r;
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
    static String[] summary(Who w) {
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
        String tn = tierLabel(tier, rank); // 상세와 같은 함수: 「배치 전」 등 같은 표기 (12-28 사용자)
        StringBuilder sb = new StringBuilder();
        if (plays > 0) {
            sb.append("시즌 ").append(plays).append("판");
            if (avg != null && !avg.isEmpty()) sb.append(" · 평균 ").append(avg);
            sb.append(" · 1등 ").append(wins).append(" · 순방 ").append(tops).append(" (").append(Math.round(tops * 100f / plays)).append("%)");
        }
        if (pct >= 0) sb.append(sb.length() > 0 ? " · " : "").append(topPct(pct)); // 상세와 같은 「상위 3.863%」 (12-28 사용자)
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
    private void filtered(Res r, String q, boolean stale) {
        String[] nt = parse(q);
        String k = region;
        List<Integer> hit = new ArrayList<>();
        for (int i = 0; i < r.rows.size(); i++) if (rowMatch(r.rows.get(i), nt)) hit.add(i);
        LinearLayout lc = p.card(box, "순위표에서", "받은 " + String.format(Locale.ROOT, "%,d", r.rows.size()) + "명 중 " + hit.size() + "명");
        if (hit.isEmpty()) lc.addView(p.note("받은 순위표에 없습니다." + (r.rows.size() < r.total ? " 아래 「더 보기」로 더 받거나 위 「찾기」로 찾으세요." : "")));
        for (int j = 0; j < hit.size() && j < 100; j++) {
            if (j > 0) lc.addView(sep(), Ui.lp(-1, Math.max(1, Ui.dp(0.5f))));
            lc.addView(cachedRow(r, hit.get(j) + 1, r.rows.get(hit.get(j)))); // 글자를 칠 때마다 줄을 새로 만들지 않음 (12-28 사용자)
        }
        if (hit.size() > 100) lc.addView(p.note("앞 100명만 보임 · 더 자세히 쓰세요"));
        if (!stale) moreArea(r, k);
    }

    // ================= 상세 (최근 10판) =================

    /** 순위 목록 스크롤 (상세로 갈 때 위치를 적어 두고, 돌아와 목록을 그릴 때 한 번 되돌림) */
    private ScrollView listSv; private static int backY;

    void open(Who w) {
        if (listSv != null && listSv.isAttachedToWindow()) backY = listSv.getScrollY();
        pendingPrev = new Object[]{pick, pickMatch}; // 화면 쌓기에 떠나기 전 상태를 넣음 (snapshot)
        pick = w; pickMatch = null; statAll = false;
        p.hideKeyboard();
        p.openRanker();
    }

    /** 최근 전적의 한 판을 누르면: 그 판 상세 */
    private void openMatch(Who w, JSONObject g) {
        long id = g.optLong("matchId");
        if (id <= 0) return;
        String k = w.region + "/" + id;
        Match m = matches.get(k);
        if (m == null) {
            if (matches.size() > 40) matches.clear();
            m = new Match(); matches.put(k, m);
            m.region = w.region; m.id = id; m.season = g.optString("season");
            m.name = w.name; m.tag = w.tag;
        }
        m.seed = g; m.mePuuid = g.optString("puuid", w.puuid);
        if (m.err != null) m.err = null;
        pendingPrev = new Object[]{pick, pickMatch};
        pickMatch = m;
        p.openRanker();
    }

    void renderDetail() {
        if (pickMatch != null) { renderMatch(); return; }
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
        // 새로고침 버튼은 뺌 — 그림이 「<」로 나와 뒤로 가기와 헷갈리고 잘 안 먹힘 (12-28 사용자)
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

    private void reload(Who w) {
        if (w.loading || w.gamesLoading || w.ovLoading || w.logsLoading) { p.toast("불러오는 중입니다"); return; }
        w.at = 0; w.err = null; w.gamesAt = 0; w.gamesPage = Math.min(w.gamesPage, 1); w.gamesErr = null; w.ovAt = 0; w.ovErr = null; w.logsAt = 0; w.logsErr = null;
        w.rank20At = 0; w.rank20Err = null; // 최근 20판 등수도 새로 (12-29 사용자)
        RankerMine.dropTend(Who.key(w.region, w.name, w.tag));
        p.toast("새로 불러옵니다");
        drawDetail();
    }

    /**
     * 상세 카드별 칸 (즐겨찾기 줄 · 시즌 종합 · 티어 변화 · 최근 20판 등수 · 다른 모드 · 통계 · 조합 성향 · 최근 판)과 각 칸을 마지막으로 그린 조건.
     * 예전엔 프로필·게임·종합·티어 기록 응답이 하나 올 때마다 상세 전체를 지우고 다시 그림 → 조건이 바뀐 칸만 다시 그림.
     * 조건 글자에는 그 카드가 읽는 값(받은 자료 객체·받는 중·오류·고른 칩)을 모두 넣음 — 빠뜨리면 그 칸이 안 바뀌니 카드를 고치면 여기도 (12-28 사용자)
     */
    private static final int SLOT_N = 8;
    private final LinearLayout[] slots = new LinearLayout[SLOT_N];
    private final String[] slotSig = new String[SLOT_N];
    private LinearLayout slotsFor;
    private Who slotsWho;

    private static String id(Object o) { return o == null ? "-" : Integer.toHexString(System.identityHashCode(o)); }

    /** 칸 i 의 조건이 그대로면 두고, 바뀌었으면 그 칸만 비우고 draw 로 다시 (카드 함수들은 dbox 에 붙이므로 잠깐 칸으로 바꿔 둠) (12-28 사용자) */
    private void slot(int i, String sig, Runnable draw) {
        if (sig.equals(slotSig[i])) return;
        LinearLayout root = dbox;
        slots[i].removeAllViews();
        slotSig[i] = null;
        dbox = slots[i];
        try { draw.run(); } finally { dbox = root; }
        slotSig[i] = sig;
    }

    private void drawDetail() {
        Who w = pick;
        if (w == null || dbox == null) return;
        if (slotsFor != dbox || slotsWho != w) { // 새 상세 화면(또는 다른 사람): 칸을 새로 만듦 (12-28 사용자)
            dbox.removeAllViews();
            for (int i = 0; i < SLOT_N; i++) { slots[i] = Ui.col(p.ctx); slotSig[i] = null; dbox.addView(slots[i], Ui.lp(-1, -2)); }
            slotsFor = dbox; slotsWho = w;
        }
        loadProfile(w);
        loadGames(w);
        loadOverview(w);
        loadLogs(w);
        loadRank20(w);
        // 조합 성향: 카드를 그릴 때 받기를 시작하던 것 — 칸을 다시 안 그려도 받기는 시작되게 먼저 (조건에 받는 중이 들어감) (12-28 사용자)
        RankerMine.Tend tt = p.data == null || w.notFound ? null : RankerMine.tend(w);
        boolean me = RankerMine.isMe(p.ctx, w);
        RankerMine.Id fav = RankerMine.fav(p.ctx, w);
        if (tt != null && (me || fav != null || tt.at > 0 || tt.loading || tt.err != null || !tt.games.isEmpty())) RankerMine.loadTend(w, RankerMine.tendN, this::tendRedraw);
        String nf = w.notFound + "|" + w.scanned;

        slot(0, nf + "|" + me + "|" + (fav != null) + "|" + (fav != null && fav.al), () -> mineButtons(w));
        // 시즌 종합: 랭크 게임 카드 + 지표 6칸 → 티어 그래프 → 다른 모드
        slot(1, nf + "|" + id(w.profile) + "|" + id(w.boardRow) + "|" + w.boardRank + "|" + w.loading + "|" + w.err, () -> seasonCard(w));
        slot(2, nf + "|" + graphN + "|" + id(w.logs) + "|" + w.logsLoading + "|" + w.logsErr + "|" + w.loading + "|" + (w.profile == null) + "|" + (w.boardRow == null) + "|" + (w.err == null), () -> graphCard(w));
        // 최근 20판 등수 (랭크) — 티어 그래프 다음 (12-29 사용자)
        slot(3, nf + "|" + id(w.rank20) + "|" + w.rank20Loading + "|" + w.rank20Err, () -> rank20Card(w));
        slot(4, id(w.profile), () -> otherModes(w));
        slot(5, nf + "|" + id(w.ov) + "|" + w.ovLoading + "|" + w.ovErr + "|" + (w.ovAt > 0) + "|" + statTab + "|" + statAll, () -> statsCard(w));
        slot(6, tt == null ? nf + "|" + id(p.data) : nf + "|" + id(p.data) + "|" + id(tt) + "|" + tt.at + "|" + tt.loading + "|" + tt.err + "|" + tt.games.size()
                + "|" + RankerMine.tendN + "|" + RankerMine.tendAll + "|" + me + "|" + (fav != null), () -> tendCard(w));
        // 최근 n판 (「더 보기」로 10판씩 더)
        slot(7, nf + "|" + id(w.games) + "|" + (w.games == null ? 0 : w.games.size()) + "|" + w.gamesLoading + "|" + w.gamesErr + "|" + w.moreLoading + "|" + w.moreErr
                + "|" + w.gamesEnd + "|" + w.gamesTotal, () -> gamesCard(w));
    }

    /** 최근 n판 카드 (예전 drawDetail 끝부분 그대로) (12-28 사용자) */
    private void gamesCard(Who w) {
        int n = w.games == null ? 10 : w.games.size();
        LinearLayout gc = p.card(dbox, "최근 " + n + "판", "랭크·일반 모두 · 누르면 판 상세");
        if (w.games != null) {
            if (w.games.isEmpty()) { gc.addView(p.note("최근 게임이 없습니다.")); return; }
            int sum = 0, wins = 0, tops = 0;
            for (JSONObject g : w.games) { int pl = g.optInt("placement"); sum += pl; if (pl == 1) wins++; if (pl <= 4) tops++; }
            float avg = sum / (float) w.games.size();
            // 최근 10판 등수 동그라미 줄은 뺌 — 위 「최근 20판 등수 (랭크)」 카드와 겹침 (12-29 사용자)
            gc.addView(p.statStrip(new String[][]{{Ui.f2(avg), "평균 등수"}, {wins + "번", "1등"}, {tops + "번", "순방 (4등 안)"}},
                    new int[]{avgPlaceColor(avg), placeColor(1), placeColor(4)}));
            for (JSONObject g : w.games) {
                View sep = new View(p.ctx); sep.setBackgroundColor(Ui.LN);
                gc.addView(sep, Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(0.5f))), 0, 8, 0, 0));
                View gv = gameView(g);
                gv.setOnClickListener(x -> openMatch(w, g));
                gc.addView(gv);
            }
            if (!w.gamesEnd) {
                if (w.moreLoading) loadingBox(gc, "다음 10판 불러오는 중…");
                else if (w.moreErr != null) errorBox(gc, w.moreErr, () -> { w.moreErr = null; loadMore(w); drawDetail(); });
                else {
                    TextView more = Ui.button(p.ctx, "더 보기" + (w.gamesTotal > 0 ? " (" + w.games.size() + " / " + w.gamesTotal + ")" : ""));
                    more.setOnClickListener(x -> { loadMore(w); drawDetail(); });
                    gc.addView(more, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
                }
            }
        } else if (w.gamesLoading) loadingBox(gc, "최근 게임 불러오는 중…");
        else if (w.gamesErr != null) errorBox(gc, w.gamesErr, () -> { w.gamesErr = null; drawDetail(); });
        else if (w.notFound) gc.addView(p.note("자료가 없습니다."));
    }

    /** 최근 20판 등수 (랭크) 카드 — lolchess 프로필의 같은 이름 카드처럼:
     *  평균 등수·1등·순방 → 등수 네모 20칸 (10개씩 두 줄, 최근 것이 왼쪽 위) → #1~#8 등수별 막대그래프 (12-29 사용자) */
    private void rank20Card(Who w) {
        if (w.notFound) return;
        List<Integer> r = w.rank20;
        LinearLayout c = p.card(dbox, "최근 20판 등수 (랭크)", r != null && !r.isEmpty() && r.size() < 20 ? "랭크 " + r.size() + "판" : null);
        if (r == null) {
            if (w.rank20Err != null) errorBox(c, w.rank20Err, () -> { w.rank20Err = null; drawDetail(); });
            else loadingBox(c, "최근 랭크 판 불러오는 중…");
            return;
        }
        if (r.isEmpty()) { c.addView(p.note("이번 시즌 랭크 게임이 없습니다.")); return; }
        int sum = 0, wins = 0, tops = 0;
        int[] cnt = new int[9];
        for (int pl : r) { sum += pl; if (pl == 1) wins++; if (pl <= 4) tops++; cnt[pl]++; }
        float avg = sum / (float) r.size();
        c.addView(p.statStrip(new String[][]{{Ui.f2(avg), "평균 등수"}, {wins + "번", "1등"}, {tops + "번", "순방 (TOP4)"}},
                new int[]{avgPlaceColor(avg), placeColor(1), placeColor(4)}));
        // 등수 네모: 10개씩 두 줄 (줄 사이 간격은 줄에 — 내 아이디 카드 동그라미와 같은 까닭)
        for (int row = 0; row * 10 < r.size(); row++) {
            LinearLayout rr = Ui.row(p.ctx);
            rr.setGravity(Gravity.CENTER_VERTICAL);
            for (int i = row * 10; i < r.size() && i < row * 10 + 10; i++)
                rr.addView(placeBox(r.get(i)), Ui.margins(Ui.lp(Ui.dp(22), Ui.dp(22)), i == row * 10 ? 0 : 3, 0, 0, 0));
            c.addView(rr, Ui.margins(Ui.lp(-2, -2), 0, row == 0 ? 10 : 3, 0, 0));
        }
        // 등수별 막대그래프 — 폭이 좁아 표 아래 전체 폭으로
        c.addView(new PlaceBars(p.ctx, cnt), Ui.margins(Ui.lp(-1, Ui.dp(110)), 0, 12, 0, 0));
    }

    /** 등수 칸 채움색: 1등 초록 · 2~4등 파랑 · 5~8등 회색 (네모·막대·판 줄 띠 같이 씀) (12-29 사용자) */
    static int placeFill(int pl) { return pl == 1 ? Ui.GOOD : pl >= 2 && pl <= 4 ? Ui.AC : PLACE_GRAY; }
    private static final int PLACE_GRAY = 0xFFB7BCC5;

    /** 채움색 위 글자색: 흰색이 기본, 밝은 채움(회색 칸·회색 테마의 연한 초록 등)은 어두운 글자 (12-29 사용자) */
    static int onFill(int fill) {
        int r = (fill >> 16) & 0xFF, g = (fill >> 8) & 0xFF, b = fill & 0xFF;
        return (0.299f * r + 0.587f * g + 0.114f * b) > 170 ? 0xFF1E2228 : 0xFFFFFFFF;
    }

    /** 등수 네모 하나: 채운 둥근 네모(4dp) + 등수 숫자 (12-29 사용자) */
    private TextView placeBox(int pl) {
        int f = placeFill(pl);
        TextView d = Ui.line(p.ctx, String.valueOf(pl), 11, onFill(f), true);
        d.setGravity(Gravity.CENTER);
        d.setIncludeFontPadding(false);
        d.setPadding(0, 0, 0, 0);
        d.setBackground(Ui.round(f, 4));
        return d;
    }

    /** #1~#8 등수별 세로 막대: 높이 = 그 등수 횟수, 막대 위 횟수 · 아래 「#n」 (12-29 사용자) */
    private static final class PlaceBars extends View {
        private final int[] cnt;
        private final android.graphics.Paint fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint txt = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF rc = new android.graphics.RectF();

        PlaceBars(Context c, int[] cnt) {
            super(c);
            this.cnt = cnt;
            txt.setTextAlign(android.graphics.Paint.Align.CENTER);
            txt.setTextSize(Ui.dp(10.5f));
        }

        @Override protected void onDraw(android.graphics.Canvas cv) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            int max = 1;
            for (int i = 1; i <= 8; i++) max = Math.max(max, cnt[i]);
            float labelH = Ui.dp(16), numH = Ui.dp(14);
            float base = h - labelH, top = numH, colW = w / 8f, barW = Math.min(colW * 0.56f, Ui.dp(26));
            android.graphics.Paint.FontMetrics fm = txt.getFontMetrics();
            fill.setColor(Ui.LN);
            cv.drawRect(0, base, w, base + Math.max(1, Ui.dp(1)), fill); // 바닥 선
            for (int i = 1; i <= 8; i++) {
                float cx = colW * (i - 0.5f);
                float bh = cnt[i] == 0 ? 0 : Math.max(Ui.dp(3), (base - top) * cnt[i] / max);
                if (bh > 0) {
                    fill.setColor(placeFill(i));
                    rc.set(cx - barW / 2, base - bh, cx + barW / 2, base);
                    cv.drawRoundRect(rc, Ui.dp(3), Ui.dp(3), fill);
                }
                txt.setFakeBoldText(true);
                txt.setColor(cnt[i] == 0 ? Ui.TX3 : Ui.TX);
                cv.drawText(String.valueOf(cnt[i]), cx, base - bh - Ui.dp(3) - fm.descent, txt);
                txt.setFakeBoldText(false);
                txt.setColor(Ui.TX2);
                cv.drawText("#" + i, cx, base + Ui.dp(3) - fm.ascent, txt);
            }
        }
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

        JSONObject board = boardOf(g);
        c.addView(df.traitChips(board.optJSONArray("traits")), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        c.addView(df.units(board), Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
        augRow(c, g);
        // 왼쪽 등수 색 띠 (판 줄 높이 전체): 1등 초록 · 2~4등 파랑 · 5~8등 회색 — lolchess 「최근 게임」처럼 한눈에 (12-29 사용자)
        LinearLayout o = Ui.row(p.ctx);
        View band = new View(p.ctx);
        band.setBackground(Ui.round(placeFill(pl), 2));
        LinearLayout.LayoutParams bl = Ui.margins(Ui.lp(Ui.dp(4), -1), 0, 8, 8, 2); // 위아래는 판 줄 안쪽 여백(8·2)에 맞춤
        o.addView(band, bl);
        o.addView(c, Ui.lpw(0, -2, 1));
        return o;
    }

    /** 참가 정보 → 상징 덱 카드의 보드 모양 (같은 칩·초상 줄을 쓰려고) */
    private static JSONObject boardOf(JSONObject g) {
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
        return board;
    }

    /** 증강 줄 (있을 때만) */
    private void augRow(LinearLayout c, JSONObject g) {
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
    }

    // ================= 시즌 종합 · 티어 그래프 · 다른 모드 =================

    /** 전적 화면 평균 등수 색: 1점대 초록 · 2~4점대 파랑 · 5점 이상 회색 (Ui.avgColor 는 다른 탭 것이라 따로 둠) */
    static int avgPlaceColor(float a) { return a < 2f ? Ui.GOOD : a < 5f ? Ui.AC : Ui.TX3; }

    /** 엠블럼 대신 쓰는 티어 색 (랭크·더블 업 티어, 초고속 모드 색 등급) */
    static int emblemColor(String t) {
        switch (t == null ? "" : t) {
            case "IRON": return 0xFF7A6A62;
            case "BRONZE": return 0xFFA9714F;
            case "SILVER": return 0xFF9AAAB4;
            case "GOLD": return 0xFFE0B04A;
            case "PLATINUM": return 0xFF3FB8A9;
            case "EMERALD": return 0xFF2DB36E;
            case "DIAMOND": return 0xFF5E8FEF;
            case "MASTER": return 0xFFB06BEA;
            case "GRANDMASTER": return 0xFFE5534F;
            case "CHALLENGER": return 0xFFF2C94C;
            case "GRAY": return 0xFF8A8F98;
            case "GREEN": return 0xFF3FB36B;
            case "BLUE": return 0xFF4A8BE0;
            case "PURPLE": return 0xFFA06BE0;
            case "ORANGE": return 0xFFF08A3A;
            default: return Ui.BG3;
        }
    }

    private static boolean apex(String t) { return "MASTER".equals(t) || "GRANDMASTER".equals(t) || "CHALLENGER".equals(t); }

    /** 「에메랄드 IV」, 마스터 이상은 단계 없이. 초고속 모드 색 등급은 「하이퍼」 등 */
    static String tierLabel(String t, String rank) {
        switch (t == null ? "" : t) {
            case "ORANGE": return "하이퍼";
            case "PURPLE": return "보라";
            case "BLUE": return "파랑";
            case "GREEN": return "초록";
            case "GRAY": return "회색";
            case "UNRANKED": case "": return "배치 전";
        }
        return tierName(t) + (apex(t) || rank == null || rank.isEmpty() ? "" : " " + rank);
    }

    /** 원 안 글자 (E4, M …). 초고속 모드는 첫 글자 */
    private static String emblemText(String t, String rank) {
        String s = tierShort(t, rank);
        return s.isEmpty() ? tierLabel(t, rank).substring(0, 1) : s;
    }

    /** 티어 엠블럼 그림 (lolchess 와 같은 그림). 받기 전·실패 시 티어 색 원 + 짧은 티어 글자 */
    private View emblem(String t, String rank, float sizeDp) { return emblemView(p.ctx, t, rank, sizeDp); }

    static View emblemView(Context ctx, String t, String rank, float sizeDp) {
        return TierEmblem.view(ctx, t, emblemText(t, rank), emblemColor(t), sizeDp);
    }

    /** 백분위 「상위 3.863%」 (1% 아래는 소수 셋째, 그 위는 둘째 자리까지) */
    private static String topPct(double v) {
        java.math.BigDecimal b = new java.math.BigDecimal(v).setScale(v < 10 ? 3 : 2, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
        return "상위 " + b.toPlainString() + "%";
    }

    private static double pctOf(JSONObject rating, String k) {
        JSONObject o = rating == null ? null : rating.optJSONObject(k);
        return o == null ? -1 : o.optDouble("percent", -1);
    }

    /** 지표 한 칸: 이름 / 값 / 얇은 막대(상위일수록 길게) / 「상위 13.99%」. 백분위가 없으면 값만 */
    private View metricCell(String label, String value, int color, float barFrac, double pct) {
        LinearLayout c = Ui.col(p.ctx);
        c.setBackground(Ui.round(Ui.BG2, 10));
        c.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(8));
        boolean accent = color == Ui.GOOD || color == Ui.AC; // lolchess 처럼 승리=초록, Top4=파랑 (이름·값·막대 모두), 나머지는 글자색 막대
        c.addView(Ui.line(p.ctx, label, 10.5f, accent ? color : Ui.TX2, accent));
        TextView v = Ui.line(p.ctx, value, 15.5f, color, true);
        v.setPadding(0, Ui.dp(3), 0, 0);
        c.addView(v);
        if (barFrac >= 0) {
            float f = Math.max(0.02f, Math.min(1f, barFrac));
            LinearLayout bar = Ui.row(p.ctx);
            bar.setBackground(Ui.round(Ui.BG3, 2));
            View on = new View(p.ctx);
            on.setBackground(Ui.round(accent ? color : Ui.TX, 2));
            bar.addView(on, Ui.lpw(0, -1, f));
            if (f < 1) bar.addView(new View(p.ctx), Ui.lpw(0, -1, 1 - f));
            c.addView(bar, Ui.margins(Ui.lp(-1, Ui.dp(3)), 0, 6, 0, 0));
        }
        if (pct >= 0) c.addView(Ui.line(p.ctx, topPct(pct), 10, Ui.TX3, false), Ui.margins(Ui.lp(-2, -2), 0, 4, 0, 0));
        return c;
    }

    /** lolchess 「시즌 19 종합」: 랭크 게임 카드(엠블럼·티어 LP·상위 %·지역 순위) + 지표 6칸(승리·승률·Top4·Top4 비율·게임 수·평균 등수) */
    private void seasonCard(Who w) {
        JSONObject lg = league(w.profile);
        String season = lg == null ? "" : lg.optString("season");
        String sn = season.startsWith("set") ? season.substring(3) : "";
        LinearLayout rc = p.card(dbox, sn.isEmpty() ? "시즌 종합" : "시즌 " + sn + " 종합", "랭크 게임");
        if (w.profile == null && w.boardRow == null) {
            if (w.loading) loadingBox(rc, "불러오는 중…");
            else if (w.notFound) rc.addView(p.note(w.scanned ? "2000위 안에 없습니다." : "lolchess 에 없는 이름입니다."));
            else if (w.err != null) errorBox(rc, w.err, () -> { w.err = null; drawDetail(); });
            return;
        }
        String tier = "", rank = ""; int lpv = -1, plays = 0, wins = 0, tops = 0, rk = -1; float avg = -1; JSONObject rt = null;
        if (lg != null) {
            tier = lg.optString("tier"); rank = lg.optString("rank"); lpv = lg.optInt("leaguePoints", -1);
            plays = lg.optInt("plays"); wins = lg.optInt("wins"); tops = lg.optInt("tops");
            try { avg = Float.parseFloat(lg.optString("avgPlacement", "-1")); } catch (Exception ignore) {}
            rt = lg.optJSONObject("rating");
            JSONObject tr = rt == null ? null : rt.optJSONObject("tier");
            if (tr != null) rk = tr.optInt("rank", -1);
        } else if (w.boardRow != null) {
            JSONObject o = w.boardRow;
            tier = o.optString("tier"); rank = o.optString("rank"); lpv = o.optInt("leaguePoints", -1);
            plays = o.optInt("plays"); wins = o.optInt("wins"); tops = o.optInt("tops"); rk = w.boardRank;
        }
        if (tier.isEmpty()) { rc.addView(p.note("이번 시즌 랭크 기록 없음")); return; }
        // 랭크 게임 카드
        LinearLayout top = Ui.row(p.ctx);
        top.addView(emblem(tier, rank, 64), Ui.margins(Ui.lp(Ui.dp(64), Ui.dp(64)), 0, 0, 10, 0));
        LinearLayout tc = Ui.col(p.ctx);
        LinearLayout tl = Ui.row(p.ctx);
        tl.addView(Ui.line(p.ctx, tierLabel(tier, rank), 16, tierColor(tier), true));
        if (lpv >= 0) tl.addView(Ui.line(p.ctx, String.format(Locale.ROOT, "  %,d LP", lpv), 13, Ui.TX2, true));
        tc.addView(tl);
        double tp = pctOf(rt, "tier");
        List<String> sub = new ArrayList<>();
        if (tp >= 0) sub.add(topPct(tp));
        if (rk > 0) sub.add(String.format(Locale.ROOT, "%,d위", rk));
        if (!sub.isEmpty()) tc.addView(Ui.line(p.ctx, String.join(" | ", sub), 11.5f, Ui.TX2, false), Ui.margins(Ui.lp(-2, -2), 0, 4, 0, 0));
        top.addView(tc, Ui.lpw(0, -2, 1));
        rc.addView(top);
        if (plays <= 0) return;
        // 지표 6칸 (2열 3줄)
        View[] cells = {
                // 막대 = 보이는 숫자 그대로 (승리·승률 → 승률, Top4·Top4 비율 → 순방률, 게임 수 → 꽉, 평균 등수 → 1등일수록 길게) — 12-22 「바가 수치랑 안 맞다」
                metricCell("승리", String.valueOf(wins), Ui.GOOD, wins / (float) plays, pctOf(rt, "wins")),
                metricCell("승률", String.format(Locale.ROOT, "%.1f%%", wins * 100f / plays), Ui.TX, wins / (float) plays, pctOf(rt, "winrate")),
                metricCell("Top4", String.valueOf(tops), Ui.AC, tops / (float) plays, pctOf(rt, "tops")),
                metricCell("Top4 비율", String.format(Locale.ROOT, "%.1f%%", tops * 100f / plays), Ui.TX, tops / (float) plays, pctOf(rt, "toprate")),
                metricCell("게임 수", String.format(Locale.ROOT, "%,d", plays), Ui.TX, 1f, pctOf(rt, "plays")),
                metricCell("평균 등수", avg > 0 ? "#" + Ui.f2(avg) : "-", avg > 0 ? avgPlaceColor(avg) : Ui.TX, avg > 0 ? (8 - avg) / 7f : -1f, -1)};
        for (int i = 0; i < cells.length; i += 2) {
            LinearLayout r = Ui.row(p.ctx);
            r.setGravity(Gravity.TOP);
            r.addView(cells[i], Ui.margins(Ui.lpw(0, -1, 1), 0, 0, 6, 0));
            r.addView(cells[i + 1], Ui.lpw(0, -1, 1));
            rc.addView(r, Ui.margins(Ui.lp(-1, -2), 0, i == 0 ? 10 : 6, 0, 0));
        }
    }

    private static final int[] GRAPH_NS = {20, 50, 100};

    /** lolchess 「LP 변화 추이」: 최근 20/50/100판 티어·LP 꺾은선 (league-logs) */
    private void graphCard(Who w) {
        if (w.notFound) return;
        LinearLayout gc = p.card(dbox, "티어 변화", "랭크 · 최근 " + graphN + "판");
        LinearLayout tabs = Ui.row(p.ctx);
        for (int n : GRAPH_NS) {
            TextView c = Ui.chip(p.ctx, n + "판", n == graphN);
            c.setOnClickListener(x -> { if (graphN != n) { graphN = n; w.graphSel = -1; drawDetail(); } });
            tabs.addView(c, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        gc.addView(tabs, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        if (w.logs == null) {
            if (w.logsLoading || (w.logsErr == null && (w.loading || (w.profile == null && w.boardRow == null && w.err == null)))) loadingBox(gc, "LP 기록 불러오는 중…");
            else if (w.logsErr != null) errorBox(gc, w.logsErr, () -> { w.logsErr = null; drawDetail(); });
            else gc.addView(p.note("LP 기록을 받지 못했습니다."));
            return;
        }
        // 최근 graphN 판 + 그 앞 상태 1개 → 오래된 것부터
        List<long[]> pts = new ArrayList<>(); List<String> labs = new ArrayList<>();
        int lim = Math.min(w.logs.length(), graphN + 1);
        for (int i = lim - 1; i >= 0; i--) {
            JSONArray e = w.logs.optJSONArray(i);
            if (e == null) continue;
            String t = e.optString(1), r = e.optString(2); int lp = e.optInt(3);
            int v = ProfileViews.value(t, r, lp);
            if (v < 0) continue;
            pts.add(new long[]{e.optLong(0), v});
            labs.add(tierLabel(t, r) + " " + lp + " LP");
        }
        if (pts.size() < 2) { gc.addView(p.note(pts.isEmpty() ? "이번 시즌 LP 기록이 없습니다." : "LP 기록이 아직 하나뿐입니다.")); return; }
        long[] ts = new long[pts.size()]; int[] vs = new int[pts.size()];
        for (int i = 0; i < ts.length; i++) { ts[i] = pts.get(i)[0]; vs[i] = (int) pts.get(i)[1]; }
        if (w.graphSel >= ts.length) w.graphSel = -1;
        ProfileViews.TierGraph g = new ProfileViews.TierGraph(p.ctx, ts, vs, labs.toArray(new String[0]), w.graphSel, i -> w.graphSel = i);
        gc.addView(g, Ui.lp(-1, Ui.dp(170)));
        int d = vs[vs.length - 1] - vs[0];
        TextView n = p.note("이 구간 " + (d > 0 ? "+" : "") + d + " LP · 점을 누르거나 옆으로 끌면 그때 티어");
        n.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11 * Ui.scale);
        n.setPadding(0, Ui.dp(6), 0, 0);
        gc.addView(n);
    }

    /** 다른 모드 (초고속 모드·더블 업): 프로필의 summonerLeagues. 없으면 「기록 없음」 */
    private void otherModes(Who w) {
        if (w.profile == null) return;
        LinearLayout mc = p.card(dbox, "다른 모드", "이번 시즌");
        int[][] qs = {{1130}, {1160}};
        JSONArray ls = w.profile.optJSONArray("summonerLeagues");
        for (int k = 0; k < qs.length; k++) {
            int q = qs[k][0];
            JSONObject best = null;
            if (ls != null) for (int i = 0; i < ls.length(); i++) {
                JSONObject o = ls.optJSONObject(i);
                if (o != null && o.optInt("queueId") == q && (best == null || o.optString("season").compareTo(best.optString("season")) >= 0)) best = o;
            }
            LinearLayout r = Ui.row(p.ctx);
            r.setPadding(0, Ui.dp(k == 0 ? 0 : 6), 0, 0);
            r.addView(Ui.line(p.ctx, queueName(q), 12, Ui.TX2, false), Ui.lp(Ui.dp(74), -2));
            String t = best == null ? "" : best.optString("tier");
            if (t.isEmpty() || "UNRANKED".equals(t)) { r.addView(Ui.line(p.ctx, "기록 없음", 11.5f, Ui.TX3, false)); mc.addView(r); continue; }
            String rank = best.optString("rank");
            r.addView(emblem(t, rank, 28), Ui.margins(Ui.lp(Ui.dp(28), Ui.dp(28)), 0, 0, 7, 0));
            boolean turbo = q == 1130;
            int lp = best.optInt("leaguePoints", -1);
            r.addView(Ui.line(p.ctx, tierLabel(t, rank) + (lp >= 0 ? String.format(Locale.ROOT, " %,d", lp) + (turbo ? "점" : " LP") : ""), 12.5f, tierColor(t), true));
            int pl = best.optInt("plays");
            if (pl > 0) {
                String avg = best.optString("avgPlacement", "");
                r.addView(Ui.line(p.ctx, "  " + pl + "판" + (avg.isEmpty() ? "" : " · 평균 #" + avg), 11, Ui.TX3, false), Ui.lpw(0, -2, 1));
            }
            mc.addView(r);
        }
    }

    // ================= 최근 20판 랭크 통계 =================

    private static final String[][] STAT_TABS = {{"champ", "챔피언"}, {"trait", "시너지"}, {"item", "아이템"}};

    /** lolchess 「최근 20 매치 랭크 통계」: 챔피언·시너지·아이템 칩으로 바꿔 보는 표, 각 5개 + 「전체 보기」 */
    private void statsCard(Who w) {
        String hint = w.ov != null ? "랭크 " + w.ov.optInt("plays") + "판 · lolchess 와 같은 자료" : "랭크 게임만";
        LinearLayout sc = p.card(dbox, "최근 20판 랭크 통계", hint);
        if (w.ov == null) {
            if (w.ovLoading) loadingBox(sc, "통계 불러오는 중…");
            else if (w.ovErr != null) errorBox(sc, w.ovErr, () -> { w.ovErr = null; drawDetail(); });
            else if (w.ovAt > 0) sc.addView(p.note("이번 시즌 랭크 게임이 없습니다."));
            else if (w.notFound) sc.addView(p.note("자료가 없습니다."));
            return;
        }
        LinearLayout tabs = Ui.row(p.ctx);
        String tabName = "챔피언";
        for (String[] t : STAT_TABS) {
            if (t[0].equals(statTab)) tabName = t[1];
            TextView c = Ui.chip(p.ctx, t[1], t[0].equals(statTab));
            c.setOnClickListener(x -> { statTab = t[0]; statAll = false; drawDetail(); });
            tabs.addView(c, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        sc.addView(tabs, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        String arr = "trait".equals(statTab) ? "traitStyleStats" : "item".equals(statTab) ? "itemStats" : "championStats";
        JSONArray a = w.ov.optJSONArray(arr);
        List<JSONObject> l = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i); if (o != null && o.optInt("plays") > 0) l.add(o); }
        java.util.Collections.sort(l, (x, y) -> x.optInt("plays") != y.optInt("plays") ? y.optInt("plays") - x.optInt("plays")
                : Float.compare(x.optInt("placements") / (float) x.optInt("plays"), y.optInt("placements") / (float) y.optInt("plays")));
        if (l.isEmpty()) { sc.addView(p.note("랭크 게임 기록이 없습니다.")); return; }
        // 표 머리줄
        boolean item = "item".equals(statTab);
        LinearLayout hd = Ui.row(p.ctx);
        hd.addView(Ui.line(p.ctx, tabName, 10.5f, Ui.TX3, false), Ui.lpw(0, -2, 1));
        TextView h2 = Ui.line(p.ctx, "게임 수", 10.5f, Ui.TX3, false); h2.setGravity(Gravity.CENTER);
        hd.addView(h2, Ui.lp(Ui.dp(STAT_PLAYS_W), -2));
        TextView h3 = Ui.line(p.ctx, item ? "선호 챔피언" : "평균 등수", 10.5f, Ui.TX3, false); h3.setGravity(Gravity.END);
        hd.addView(h3, Ui.lp(Ui.dp(item ? STAT_CHAMPS_W : STAT_AVG_W), -2));
        sc.addView(hd, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 2));
        int lim = statAll ? l.size() : Math.min(5, l.size());
        for (int i = 0; i < lim; i++) {
            View sep = new View(p.ctx); sep.setBackgroundColor(Ui.LN); sc.addView(sep, Ui.lp(-1, Math.max(1, Ui.dp(0.5f))));
            sc.addView(statRow(l.get(i)));
        }
        if (l.size() > 5) {
            TextView more = Ui.button(p.ctx, statAll ? "접기" : "전체 보기 (" + l.size() + ")");
            more.setOnClickListener(x -> { statAll = !statAll; drawDetail(); });
            sc.addView(more, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        }
    }

    private static final float STAT_PLAYS_W = 44, STAT_AVG_W = 52, STAT_CHAMPS_W = 76;

    /** 특성 단계 짧은 이름 (칩 글자) */
    private static String styleShort(int s) {
        switch (s) { case 1: return "동"; case 2: return "은"; case 3: return "금"; case 4: return "프리즘"; default: return "고유"; }
    }

    /** 표 한 줄 — 챔피언: [초상 이름] [게임 수] [평균 등수] / 시너지: [흰 실루엣 아이콘 이름 … 단계 육각 배지+횟수] [게임 수] [평균 등수]
     *  / 아이템: [아이콘 이름] [게임 수] [선호 챔피언 초상 3] */
    private View statRow(JSONObject o) {
        LinearLayout r = Ui.row(p.ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
        String key = o.optString("key");
        int plays = o.optInt("plays");
        float avg = o.optInt("placements") / (float) Math.max(1, plays);
        boolean trait = "trait".equals(statTab), item = "item".equals(statTab);
        LinearLayout nc = Ui.row(p.ctx);
        nc.setGravity(Gravity.CENTER_VERTICAL);
        String name;
        if (trait) {
            Data.Trait dt = p.data.traits.get(key);
            name = dt == null ? key : dt.name;
            android.graphics.Bitmap b = Icons.get('t', key);
            if (b != null) {
                android.widget.ImageView iv = new android.widget.ImageView(p.ctx);
                iv.setImageBitmap(b);
                iv.setColorFilter(Ui.TX, android.graphics.PorterDuff.Mode.SRC_IN); // 흰 실루엣 (밝은 테마에선 글자색)
                nc.addView(iv, Ui.margins(Ui.lp(Ui.dp(18), Ui.dp(18)), 0, 0, 6, 0));
            }
        } else {
            Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 28, false);
            ic.tap = p.nav();
            Widgets.IconRow.E e;
            if (item) {
                e = new Widgets.IconRow.E();
                e.b = Icons.get('i', key); e.border = Ui.LN; e.kind = 'i'; e.api = key;
                name = p.itemName(key);
            } else {
                e = Widgets.unitEntry(p.data, key, null, null, null);
                name = p.unitName(key);
            }
            ic.es.add(e);
            nc.addView(ic, Ui.margins(Ui.lp(Ui.dp(30), -2), 0, 0, 7, 0));
        }
        nc.addView(Ui.line(p.ctx, name, 12.5f, Ui.TX, true), Ui.lpw(0, -2, 1));
        if (trait) { // 단계 육각 배지 + 횟수 (금1 은2 동11 …)
            JSONObject st = o.optJSONObject("styles");
            if (st != null) for (int s = 6; s >= 1; s--) {
                int n = st.optInt(String.valueOf(s));
                if (n <= 0) continue;
                ProfileViews.Hex hx = new ProfileViews.Hex(p.ctx, Ui.traitColor(s));
                hx.setContentDescription(styleShort(s));
                nc.addView(hx, Ui.margins(Ui.lp(Ui.dp(13), Ui.dp(14)), 5, 0, 2, 0));
                nc.addView(Ui.line(p.ctx, String.valueOf(n), 11, Ui.TX2, true));
            }
        }
        r.addView(nc, Ui.lpw(0, -2, 1));
        TextView pv = Ui.line(p.ctx, String.valueOf(plays), 12, Ui.TX2, false);
        pv.setGravity(Gravity.CENTER);
        r.addView(pv, Ui.lp(Ui.dp(STAT_PLAYS_W), -2));
        if (item) { // 선호 챔피언 3
            Widgets.IconRow cr = new Widgets.IconRow(p.ctx, 22, false);
            cr.tap = p.nav();
            JSONArray cs = o.optJSONArray("itemChampionStats");
            if (cs != null) for (int i = 0; i < cs.length() && i < 3; i++) { JSONObject c = cs.optJSONObject(i); if (c != null) cr.es.add(Widgets.unitEntry(p.data, c.optString("key"), null, null, null)); }
            LinearLayout wrap = Ui.row(p.ctx);
            wrap.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            wrap.addView(cr, Ui.lp(-2, -2));
            r.addView(wrap, Ui.lp(Ui.dp(STAT_CHAMPS_W), -2));
        } else {
            TextView av = Ui.line(p.ctx, "#" + Ui.f2(avg), 13, avgPlaceColor(avg), true);
            av.setGravity(Gravity.END);
            r.addView(av, Ui.lp(Ui.dp(STAT_AVG_W), -2));
        }
        return r;
    }

    // ================= 내 아이디 · 즐겨찾기 · 조합 성향 (저장·알림·계산은 RankerMine) =================

    /** 새 판 확인(RankerMine)이 새 판을 찾았을 때: 그 사람 자료를 다시 받게 하고 보이는 화면을 다시 그림 */
    void onNewGames(List<String> keys) {
        for (String k : keys) {
            Who w = people.get(k);
            // 새 판을 찾았다 = 인터넷이 됨: 예전 오류도 지워 다시 받게 (예전엔 err 가 남아 「불러오지 못함」 그대로) (12-28 사용자)
            if (w != null) { w.at = 0; w.gamesAt = 0; w.gamesPage = Math.min(w.gamesPage, 1); w.ovAt = 0; w.logsAt = 0; w.err = null; w.gamesErr = null; w.rank20At = 0; w.rank20Err = null; } // 최근 20판 등수도 (12-29 사용자)
            RankerMine.dropTend(k);
            dropPages20(k); // 보관한 matches 쪽도 버려 새 판이 보이게 (12-29 사용자: 켤 때 느림)
        }
        if (alive()) { RankerMine.badge = false; draw(); }
        else if (aliveDetail() && pickMatch == null) drawDetail();
    }

    private static Who whoOf(RankerMine.Id i) {
        Who w = who(i.r, i.n, i.t);
        if (w.showName == null) { w.showName = i.n; w.showTag = i.t; }
        return w;
    }

    /** 순위표 맨 위: 내 아이디마다 카드(티어·LP·최근 10판 등수 5개씩 두 줄) + 즐겨찾기 칩 줄. 둘 다 없으면 짧은 안내 */
    private void mineCards() {
        List<RankerMine.Id> ms = RankerMine.mines(p.ctx);
        List<RankerMine.Id> fv = RankerMine.favs(p.ctx);
        if (ms.isEmpty() && fv.isEmpty()) {
            TextView n = p.note("사람 상세에서 「내 아이디로」·「☆ 즐겨찾기」를 누르면 여기서 바로 들어갑니다.");
            n.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11 * Ui.scale);
            n.setTextColor(Ui.TX3);
            box.addView(n, Ui.margins(Ui.lp(-1, -2), 2, 0, 2, 8));
            return;
        }
        for (RankerMine.Id me : ms) mineCard(me);
        if (!fv.isEmpty()) {
            LinearLayout chips = Ui.row(p.ctx);
            for (RankerMine.Id f : fv) {
                TextView ch = Ui.chip(p.ctx, (f.al ? "🔔 " : "★ ") + f.n, false);
                ch.setOnClickListener(x -> open(whoOf(f)));
                chips.addView(ch, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
            }
            box.addView(p.hscroll(chips), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        }
    }

    /** 오류 뒤 다시 받기까지 기다리는 시간 — 그릴 때마다 무한히 다시 부르지 않게 (12-28 사용자) */
    private static final long RETRY_MS = 30 * 1000L;
    private boolean retryPosted;

    /** 오류가 난 지 RETRY_MS 가 지났으면 오류를 지워 다시 받게 함. 아직이면 그때 한 번 다시 그리도록 예약 (12-28 사용자) */
    private void clearOldErr(Who w) {
        long now = System.currentTimeMillis();
        if (w.err != null && now - w.errAt >= RETRY_MS) w.err = null;
        if (w.gamesErr != null && now - w.gamesErrAt >= RETRY_MS) w.gamesErr = null;
        if ((w.err != null || w.gamesErr != null) && !retryPosted) {
            retryPosted = true;
            main.postDelayed(() -> { retryPosted = false; if (alive()) draw(); }, RETRY_MS);
        }
    }

    private void mineCard(RankerMine.Id me) {
        Who w = whoOf(me);
        clearOldErr(w); // 인터넷이 한 번 끊겨도 「불러오지 못함」에 머물지 않게 (12-28 사용자)
        loadProfile(w);
        loadGames(w); // matches 1쪽 size=10
        LinearLayout c = p.card(box, "내 아이디", regionName(me.r) + " 서버 · 누르면 상세");
        LinearLayout r = Ui.row(p.ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(2), 0, Ui.dp(2));
        LinearLayout nc = Ui.col(p.ctx);
        LinearLayout nr = Ui.row(p.ctx);
        nr.addView(Ui.line(p.ctx, me.n, 14, Ui.TX, true));
        nr.addView(Ui.line(p.ctx, " #" + me.t, 11, Ui.TX3, false));
        nc.addView(nr);
        LinearLayout sr = Ui.row(p.ctx);
        if (w.profile == null && w.boardRow == null) {
            sr.addView(Ui.line(p.ctx, w.loading ? "불러오는 중…" : w.notFound ? "lolchess 에 없는 이름" : w.err != null ? "불러오지 못함" : "-", 12, Ui.TX3, false));
        } else {
            String[] s = summary(w);
            if (!s[4].isEmpty()) r.addView(emblem(s[4], "", 30), Ui.margins(Ui.lp(Ui.dp(30), Ui.dp(30)), 0, 0, 8, 0));
            sr.addView(Ui.line(p.ctx, s[0], 12, tierColor(s[4]), true));
            if (!s[1].isEmpty()) sr.addView(Ui.line(p.ctx, "  " + s[1], 12, Ui.TX, true));
        }
        sr.setPadding(0, Ui.dp(2), 0, 0);
        nc.addView(sr);
        r.addView(nc, Ui.lpw(0, -2, 1));
        // 최근 10판 등수 동그라미 (랭크·일반 모두, 최근 것이 왼쪽 위) — 5개씩 두 줄, 1등 초록 · 2~4등 파랑 · 5~8등 회색
        LinearLayout dots = Ui.col(p.ctx);
        if (w.games != null && !w.games.isEmpty()) {
            int cnt = Math.min(10, w.games.size());
            for (int row = 0; row * 5 < cnt; row++) {
                LinearLayout dr = Ui.row(p.ctx);
                dr.setGravity(Gravity.CENTER_VERTICAL);
                for (int i = row * 5; i < cnt && i < row * 5 + 5; i++) dr.addView(placeDot(w.games.get(i).optInt("placement")), Ui.margins(Ui.lp(Ui.dp(22), Ui.dp(22)), 3, 0, 0, 0));
                // 줄 사이 간격은 줄(dr)에 줌 — 동그라미에 위 여백 + 세로 가운데 맞춤이 겹치면 아래가 잘림 (12-22)
                dots.addView(dr, Ui.margins(Ui.lp(-2, -2), 0, row == 0 ? 0 : 4, 0, 0));
            }
        }
        else if (w.gamesLoading) dots.addView(Ui.line(p.ctx, "최근 판…", 11, Ui.TX3, false));
        dots.setPadding(0, Ui.dp(2), 0, Ui.dp(3));
        r.addView(dots, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        r.addView(Ui.line(p.ctx, "  ›", 16, Ui.TX3, false));
        r.setOnClickListener(x -> open(w));
        c.addView(r);
    }

    /** 등수 동그라미 하나 (내 아이디 카드 — 사람 상세는 「최근 20판 등수」 네모로 바뀜 (12-29 사용자)): 1등 초록 · 2~4등 파랑 · 5~8등 회색 */
    private TextView placeDot(int pl) {
        TextView d = Ui.line(p.ctx, String.valueOf(pl), 11, placeColor(pl), true);
        d.setGravity(Gravity.CENTER);
        d.setIncludeFontPadding(false); // 글자 위아래 여백 때문에 아래가 잘리던 것 (12-22)
        d.setPadding(0, 0, 0, 0);
        d.setBackground(Ui.roundStroke(Ui.BG2, placeColor(pl), 11));
        return d;
    }

    /** 사람 상세 맨 위 단추: ☆ 즐겨찾기 · (즐겨찾기면) 새 판 알림 · 내 아이디로 */
    private void mineButtons(Who w) {
        if (w.notFound) return;
        boolean me = RankerMine.isMe(p.ctx, w);
        RankerMine.Id f = RankerMine.fav(p.ctx, w);
        LinearLayout r = Ui.row(p.ctx);
        TextView fb = Ui.chip(p.ctx, f != null ? "★ 즐겨찾기" : "☆ 즐겨찾기", f != null);
        fb.setOnClickListener(x -> {
            if (f == null && nameLoading(w)) { p.toast("불러오는 중입니다 · 다 받은 뒤 다시 눌러 주세요"); return; } // 입력한 소문자 이름 그대로 저장되던 것 (12-28 사용자)
            RankerMine.toggleFav(p.ctx, w); drawDetail();
        });
        r.addView(fb, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        if (f != null && !me) {
            TextView ab = Ui.chip(p.ctx, f.al ? "🔔 새 판 알림 켬" : "🔕 새 판 알림", f.al);
            ab.setOnClickListener(x -> {
                RankerMine.toggleAlert(p.ctx, w);
                if (!f.al) p.toast(Prefs.saver ? "절전 모드라 패널을 열 때만 새 판을 확인합니다" : "화면이 켜져 있을 때 15분마다 새 판을 확인합니다"); // 절전 모드면 15분 반복 확인을 안 함 (12-28 사용자)
                drawDetail();
            });
            r.addView(ab, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        TextView mb = Ui.chip(p.ctx, me ? "내 아이디에서 빼기" : "내 아이디로", me);
        mb.setOnClickListener(x -> {
            if (me) { RankerMine.removeMine(p.ctx, RankerMine.idOf(w).key()); p.toast("내 아이디에서 뺐습니다"); }
            else if (nameLoading(w)) { p.toast("불러오는 중입니다 · 다 받은 뒤 다시 눌러 주세요"); return; } // 입력한 소문자 이름 그대로 저장되던 것 (12-28 사용자)
            else if (RankerMine.addMine(p.ctx, w)) p.toast("내 아이디로 정했습니다 · 순위 탭 맨 위에 보이고 새 판을 알려 줍니다");
            else { p.toast("내 아이디는 " + RankerMine.MAX_MINE + "개까지입니다 · 설정 「내 아이디」에서 지운 뒤 다시"); return; }
            drawDetail();
        });
        r.addView(mb);
        dbox.addView(p.hscroll(r), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
    }

    /** 아직 진짜 이름(대소문자)을 못 받음: 받는 중이거나 받기 전 — 이때 저장하면 입력한 글자 그대로 남음 (12-28 사용자) */
    private static boolean nameLoading(Who w) {
        return (w.showName == null || w.showName.isEmpty()) && w.profile == null && w.boardRow == null && w.err == null && !w.notFound;
    }

    private static final int[] TEND_NS = {20, 50};
    private static final float TEND_N_W = 30, TEND_AVG_W = 46, TEND_META_W = 42, TEND_DIFF_W = 46;

    /** 「조합 성향」: 최근 랭크 20/50판의 덱을 앱 조합과 맞춰 조합별 판 수 · 내 평균 · 메타 평균 · 차이 (+ 잘 맞음/보통/피하기) */
    private void tendCard(Who w) {
        if (w.notFound || p.data == null) return;
        RankerMine.Tend t = RankerMine.tend(w);
        int n = RankerMine.tendN;
        LinearLayout c = p.card(dbox, "조합 성향", "랭크 최근 " + n + "판 · 덱을 앱 조합과 맞춤");
        LinearLayout tabs = Ui.row(p.ctx);
        for (int k : TEND_NS) {
            TextView ch = Ui.chip(p.ctx, k + "판", k == n);
            ch.setOnClickListener(x -> { if (RankerMine.tendN != k) { RankerMine.tendN = k; RankerMine.tendAll = false; drawDetail(); } });
            tabs.addView(ch, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        c.addView(tabs, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        // 내 아이디·즐겨찾기는 바로 받고, 다른 사람은 단추를 눌러야 받음 (요청을 아끼려고)
        boolean auto = RankerMine.isMe(p.ctx, w) || RankerMine.fav(p.ctx, w) != null;
        boolean started = t.at > 0 || t.loading || t.err != null || !t.games.isEmpty();
        if (!auto && !started) {
            TextView b = Ui.button(p.ctx, "분석하기 (최근 랭크 판 받기)");
            b.setOnClickListener(x -> { RankerMine.loadTend(w, RankerMine.tendN, this::tendRedraw); drawDetail(); });
            c.addView(b, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 0));
            return;
        }
        RankerMine.loadTend(w, n, this::tendRedraw);
        if (t.loading) { loadingBox(c, "최근 랭크 판 받는 중…"); return; }
        if (t.err != null) { errorBox(c, t.err, () -> { t.err = null; drawDetail(); }); return; }
        List<JSONObject> gs = t.games.subList(0, Math.min(n, t.games.size()));
        if (gs.isEmpty()) { c.addView(p.note("최근 랭크 판이 없습니다.")); return; }
        List<RankerMine.Row> rows = RankerMine.tally(p.data, gs);
        // 머리줄
        LinearLayout hd = Ui.row(p.ctx);
        hd.addView(Ui.line(p.ctx, "조합", 10.5f, Ui.TX3, false), Ui.lpw(0, -2, 1));
        String[] hs = {"판", "내 평균", "메타", "차이"}; float[] ws = {TEND_N_W, TEND_AVG_W, TEND_META_W, TEND_DIFF_W};
        for (int i = 0; i < hs.length; i++) {
            TextView h = Ui.line(p.ctx, hs[i], 10.5f, Ui.TX3, false);
            h.setGravity(i == 0 ? Gravity.CENTER : Gravity.END);
            hd.addView(h, Ui.lp(Ui.dp(ws[i]), -2));
        }
        c.addView(hd, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 2));
        int lim = RankerMine.tendAll ? rows.size() : Math.min(8, rows.size());
        for (int i = 0; i < lim; i++) {
            View sep = new View(p.ctx); sep.setBackgroundColor(Ui.LN); c.addView(sep, Ui.lp(-1, Math.max(1, Ui.dp(0.5f))));
            c.addView(tendRow(rows.get(i)));
        }
        if (rows.size() > 8) {
            TextView more = Ui.button(p.ctx, RankerMine.tendAll ? "접기" : "전체 보기 (" + rows.size() + ")");
            more.setOnClickListener(x -> { RankerMine.tendAll = !RankerMine.tendAll; drawDetail(); });
            c.addView(more, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        }
        // 한 줄 요약: 2판 이상 한 조합 중 메타보다 가장 잘 되는 것 / 가장 안 되는 것(피하기일 때만)
        RankerMine.Row best = null, worst = null;
        for (RankerMine.Row r : rows) {
            if (r.meta < 0 || r.n < 2) continue;
            if (best == null || r.diff() < best.diff()) best = r;
            if (worst == null || r.diff() > worst.diff()) worst = r;
        }
        StringBuilder sb = new StringBuilder();
        if (best != null && best.diff() < 0) sb.append("가장 잘 되는 조합: ").append(best.name).append(" (내 #").append(Ui.f2(best.avg())).append(", 메타보다 ").append(Ui.f2(-best.diff())).append(" 좋음)");
        else sb.append("메타 평균보다 잘 되는 조합(2판 이상)이 없습니다");
        if (worst != null && "피하기".equals(RankerMine.verdict(worst))) sb.append("\n피할 조합: ").append(worst.name).append(" (내 #").append(Ui.f2(worst.avg())).append(", 메타보다 ").append(Ui.f2(worst.diff())).append(" 나쁨)");
        else sb.append("\n피할 조합: 없음");
        TextView sum = p.note(sb.toString());
        sum.setPadding(0, Ui.dp(8), 0, 0);
        c.addView(sum);
        String tail = "메타 = 앱 조합 통계 평균 등수 · 차이가 -0.5 이하면 잘 맞음, +0.5 이상이면 피하기 · 1판뿐인 조합은 판정 안 함"
                + (gs.size() < n ? " · 랭크 판이 " + gs.size() + "판뿐" : "");
        TextView tn = p.note(tail);
        tn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11 * Ui.scale);
        tn.setTextColor(Ui.TX3);
        tn.setPadding(0, Ui.dp(6), 0, 0);
        c.addView(tn);
    }

    private void tendRedraw() { if (aliveDetail() && pickMatch == null) drawDetail(); }

    /** 조합 성향 한 줄: [조합 이름 + 판정] [판] [내 평균] [메타] [차이] */
    private View tendRow(RankerMine.Row r) {
        LinearLayout row = Ui.row(p.ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
        LinearLayout nc = Ui.col(p.ctx);
        nc.addView(Ui.line(p.ctx, r.name, 12.5f, r.meta < 0 ? Ui.TX2 : Ui.TX, true));
        String v = RankerMine.verdict(r);
        if (!v.isEmpty()) nc.addView(Ui.line(p.ctx, v, 10.5f, RankerMine.verdictColor(v), true), Ui.margins(Ui.lp(-2, -2), 0, 2, 0, 0));
        row.addView(nc, Ui.lpw(0, -2, 1));
        TextView nv = Ui.line(p.ctx, String.valueOf(r.n), 12, Ui.TX2, false);
        nv.setGravity(Gravity.CENTER);
        row.addView(nv, Ui.lp(Ui.dp(TEND_N_W), -2));
        float a = r.avg();
        TextView av = Ui.line(p.ctx, "#" + Ui.f2(a), 13, avgPlaceColor(a), true);
        av.setGravity(Gravity.END);
        row.addView(av, Ui.lp(Ui.dp(TEND_AVG_W), -2));
        TextView mv = Ui.line(p.ctx, r.meta < 0 ? "-" : Ui.f2(r.meta), 12, Ui.TX2, false);
        mv.setGravity(Gravity.END);
        row.addView(mv, Ui.lp(Ui.dp(TEND_META_W), -2));
        String ds = r.meta < 0 ? "-" : (r.diff() > 0 ? "+" : "") + Ui.f2(r.diff());
        TextView dv = Ui.line(p.ctx, ds, 12.5f, r.meta < 0 ? Ui.TX3 : RankerMine.verdictColor(v.isEmpty() ? "" : v), true);
        dv.setGravity(Gravity.END);
        row.addView(dv, Ui.lp(Ui.dp(TEND_DIFF_W), -2));
        return row;
    }

    // ================= 판 상세 =================

    private static String mmss(int sec) { return sec <= 0 ? "-" : String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60); }

    /** 마지막 라운드 번호 → 「6-6」 (1단계는 4라운드, 그다음은 단계마다 7라운드) */
    static String roundName(int r) {
        if (r <= 0) return "-";
        if (r <= 4) return "1-" + r;
        return ((r - 5) / 7 + 2) + "-" + ((r - 5) % 7 + 1);
    }

    /** 티어 짧게: 에메랄드 3 → E3, 마스터 → M */
    static String tierShort(String t, String rank) {
        String s;
        switch (t == null ? "" : t) {
            case "CHALLENGER": return "C";
            case "GRANDMASTER": return "GM";
            case "MASTER": return "M";
            case "DIAMOND": s = "D"; break;
            case "EMERALD": s = "E"; break;
            case "PLATINUM": s = "P"; break;
            case "GOLD": s = "G"; break;
            case "SILVER": s = "S"; break;
            case "BRONZE": s = "B"; break;
            case "IRON": s = "I"; break;
            default: return "";
        }
        switch (rank == null ? "" : rank) { case "I": return s + "1"; case "II": return s + "2"; case "III": return s + "3"; case "IV": return s + "4"; default: return s; }
    }

    private void renderMatch() {
        Match m = pickMatch;
        JSONObject g = m.seed;
        LinearLayout v = Ui.col(p.ctx);
        LinearLayout h = p.header();
        h.addView(p.circleBtn("‹", x -> p.goBack()), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        LinearLayout nc = Ui.col(p.ctx);
        LinearLayout nr = Ui.row(p.ctx);
        int pl = g == null ? 0 : g.optInt("placement");
        if (pl > 0) nr.addView(Ui.line(p.ctx, "#" + pl + " ", 16, placeColor(pl), true));
        nr.addView(Ui.line(p.ctx, queueName(g == null ? 0 : g.optInt("queueId")), 16, Ui.TX, true));
        nc.addView(nr);
        Who w = pick;
        String who = w == null ? "" : (w.showName != null ? w.showName : w.name) + "#" + (w.showTag != null ? w.showTag : w.tag) + " · ";
        TextView sub = Ui.line(p.ctx, who + "판 상세 · lolchess.gg 자료", 11, Ui.TX2, false);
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
        drawMatch();
    }

    private void drawMatch() {
        Match m = pickMatch;
        if (m == null || dbox == null) return;
        dbox.removeAllViews();
        loadMatch(m);
        JSONObject g = m.seed != null ? m.seed : new JSONObject();
        JSONObject d = m.data;
        long at = d != null ? d.optLong("gameCreatedAt") : g.optLong("gameCreatedAt");
        int len = d != null ? d.optInt("gameLength") : g.optInt("gameLength");
        String patch = d != null ? d.optString("patchVersion") : g.optString("patchVersion");
        int pl = g.optInt("placement");

        // 맨 위: #등수 게임 종류 | 길이 | ○시간 전 · 일시 (패치)
        LinearLayout ic = p.card(dbox, null, null);
        ic.addView(p.statStrip(new String[][]{{pl > 0 ? "#" + pl : "-", "내 등수"}, {queueName(d != null ? d.optInt("queueId") : g.optInt("queueId")), "게임"}, {mmss(len), "게임 길이"}},
                new int[]{placeColor(pl), Ui.TX, Ui.TX}));
        if (at > 0) {
            String when = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(new java.util.Date(at));
            TextView n = p.note(DeckFinderFeature.ago(at) + " · 일시 " + when + (patch.isEmpty() ? "" : " (v" + patch + ")"));
            n.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11.5f * Ui.scale);
            n.setPadding(0, Ui.dp(8), 0, 0);
            ic.addView(n);
        }
        if (MatchExtra.draw(p, m, dbox, this::refresh)) return; // 칩: 순위 / 라운드 상세 / 라운드 그래프 / 리롤 분석 / 로비 정찰 (MatchExtra)

        LinearLayout pc = p.card(dbox, "참가자 8명", "등수 순 · 이름을 누르면 그 사람 최근 전적");
        if (d != null) {
            JSONArray ps = d.optJSONArray("participants");
            List<JSONObject> l = new ArrayList<>();
            if (ps != null) for (int i = 0; i < ps.length(); i++) { JSONObject x = ps.optJSONObject(i); if (x != null) l.add(x); }
            java.util.Collections.sort(l, (a, b) -> a.optInt("placement") - b.optInt("placement"));
            for (int i = 0; i < l.size(); i++) {
                if (i > 0) { View sep = new View(p.ctx); sep.setBackgroundColor(Ui.LN); pc.addView(sep, Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(0.5f))), 0, 2, 0, 2)); }
                pc.addView(partView(m, l.get(i)));
            }
        } else if (m.loading) loadingBox(pc, "판 상세 불러오는 중…");
        else if (m.err != null) errorBox(pc, m.err, () -> { m.err = null; drawMatch(); });
    }

    /** 참가자 한 명 (두 줄): 위 = 등수 · 이름#태그 / 티어 짧게 · 레벨 … 라운드 · 시간, 아래 = 특성 칩 + 챔피언(별·아이템). 내 줄은 배경 강조 */
    private View partView(Match m, JSONObject pt) {
        String pu = pt.optString("puuid");
        boolean me = m.mePuuid != null && m.mePuuid.equals(pu);
        LinearLayout c = Ui.col(p.ctx);
        c.setPadding(Ui.dp(me ? 6 : 0), Ui.dp(7), Ui.dp(me ? 6 : 0), Ui.dp(6));
        if (me) c.setBackground(Ui.round(Ui.AC_SOFT, 8));
        LinearLayout top = Ui.row(p.ctx);
        top.setGravity(Gravity.CENTER_VERTICAL);
        int pl = pt.optInt("placement");
        TextView pv = Ui.line(p.ctx, "#" + pl, 15, placeColor(pl), true);
        top.addView(pv, Ui.lp(Ui.dp(30), -2));

        JSONObject s = m.sum.get(pu);
        String gn = s == null ? "" : s.optString("gameName"), tl = s == null ? "" : s.optString("tagLine");
        // 한 줄: [티어 배지] 이름 #태그 레벨 n — 예전엔 「D4 · 레벨 10」이 이름 아래 따로 한 줄 (12-29 사용자)
        // 이름이 길면 이름만 줄임표로 줄고 배지·태그·레벨은 다 보이게: 이름은 폭 wrap + 무게 1 (넘칠 때만 이름이 줄어듦), 줄(nr)도 wrap
        LinearLayout nc = Ui.col(p.ctx);
        nc.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout nr = Ui.row(p.ctx);
        nr.setGravity(Gravity.CENTER_VERTICAL);
        JSONObject lg = m.lg.get(pu);
        String ts = lg == null ? "" : tierShort(lg.optString("tier"), lg.optString("rank"));
        if (!ts.isEmpty()) { // 티어 배지: 티어 색 채운 둥근 네모 + 흰 글자 (lolchess 판 상세처럼) (12-29 사용자)
            TextView tb = Ui.line(p.ctx, ts, 10, 0xFFFFFFFF, true);
            tb.setSingleLine(true);
            tb.setIncludeFontPadding(false);
            tb.setGravity(Gravity.CENTER);
            tb.setPadding(Ui.dp(4), Ui.dp(2), Ui.dp(4), Ui.dp(2));
            tb.setBackground(Ui.round(tierColor(lg.optString("tier")), 4));
            nr.addView(tb, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        TextView nv = Ui.line(p.ctx, gn.isEmpty() ? "(이름 없음)" : gn, 13, Ui.TX, true);
        nv.setSingleLine(true);
        nv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nr.addView(nv, Ui.lpw(-2, -2, 1));
        if (!tl.isEmpty()) { TextView tv = Ui.line(p.ctx, " #" + tl, 10.5f, Ui.TX3, false); tv.setSingleLine(true); nr.addView(tv); }
        // 레벨: 꼬마 전설이 초상이 아직 없으니 이름 줄 끝에 글자로 (초상이 생기면 초상 오른쪽 아래 동그라미로) (12-29 사용자)
        if (pt.optInt("level") > 0) { TextView lv = Ui.line(p.ctx, "레벨 " + pt.optInt("level"), 11, Ui.TX2, false); lv.setSingleLine(true); nr.addView(lv, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0)); }
        nc.addView(nr, Ui.lp(-2, -2));
        if (!gn.isEmpty() && !me) nc.setOnClickListener(x -> {
            Who w = who(m.region, gn, tl);
            if (w.puuid == null) w.puuid = pu;
            if (w.showName == null) { w.showName = gn; w.showTag = tl; }
            open(w);
        });
        else if (me && pick != null) nc.setOnClickListener(x -> p.goBack());
        top.addView(nc, Ui.lpw(0, -2, 1));

        LinearLayout rc = Ui.col(p.ctx);
        rc.setGravity(Gravity.END);
        rc.addView(Ui.line(p.ctx, roundName(pt.optInt("lastRound")), 12.5f, Ui.TX, true));
        rc.addView(Ui.line(p.ctx, mmss(pt.optInt("timeEliminated")), 11, Ui.TX2, false));
        top.addView(rc, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        c.addView(top);

        JSONObject board = boardOf(pt);
        c.addView(df.traitChips(board.optJSONArray("traits")), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        c.addView(df.units(board), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        return c;
    }
}
