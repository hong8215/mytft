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
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 아이템 탭 → 「상징 덱」: lolchess.gg 「상징 덱 탐색기」와 같은 자료.
 * 상징을 1~9개 고르면 그 상징을 모두 단 보드의 등수 분포·평균 등수와 덱 목록(덱 통계 / 최근 1위 덱)을 보여 줌.
 *  - 자료는 고를 때마다 휴대폰이 직접 받음 (lolchess 화면이 쓰는 자료 서버에 POST, 인증 없음). 같은 조건은 10분 동안 다시 받지 않음
 *  - 랭크는 자료 서버가 정함 (지금은 다이아+ 고정, 요청에 랭크 칸이 없음) → 앱의 랭크 선택과 무관하다고 적어 둠
 *  - 상징 목록·이름·아이콘은 앱 데이터(아이템 중 emblem)를 씀. 앱 키(DA_…_Emblem)가 자료 서버의 ingameKey 와 같음
 * 「내 아이템」(완성 아이템·재료)을 고르면 조합 탭의 추천 조합에 아이템 점수를 매겨(ItemFit) 상징 없이도 「이 아이템이면 할 만한 덱」을 보여 줌.
 * 모양은 기존 화면 도우미만: card·chip·statStrip·IconRow(별·아이템)·Ui.avgColor·특성 칩 색(Ui.traitColor), 정렬은 조합 탭처럼 「▾」로 펼침
 */
final class DeckFinderFeature {
    static final String ID = "deckfinder";       // Prefs.screen 값
    static final String API = "https://tft.dakgg.io/api/v1/deck-finder";
    static final int MAX = 9, LIMIT = 50; // 자료 서버는 상징 9개 조건도 받음(12-21 4~6개 시험) — 3개로 줄였다가 되돌림 (12-28 사용자: 9개 꽉 차는 일이 거의 없다는 뜻이었음)
    static final long CACHE_MS = 10 * 60 * 1000L;
    static final int[] MIN_PLAYS = {1, 5, 10, 30, 100};   // lolchess 와 같은 고르기
    static final String[][] SORTS = {{"avgPlacement", "평균 등수"}, {"plays", "게임 수"}, {"winRate", "승률"}, {"topRate", "순방률"}};

    private final Panel p;
    private static final Handler main = new Handler(Looper.getMainLooper());

    // 고른 것 (메모리 + 작은 저장소: 패널을 닫았다 열어도 유지)
    /** 고른 상징: api → 개수 (같은 상징을 MAX_EACH 개까지 — 안 고름 → 1개 → 2개 → 빼기). 개수 합이 MAX 까지 (12-28 사용자) */
    static final LinkedHashMap<String, Integer> sel = new LinkedHashMap<>();
    static final int MAX_EACH = 2;
    /** 내 아이템: 아이템 → 개수 (완성 아이템은 1, 재료는 누를 때마다 1~3) */
    static final LinkedHashMap<String, Integer> mine = new LinkedHashMap<>();
    static final int MAX_PART = 3;
    static String view = "all";                  // all = 덱 통계, recent = 최근 1위 덱
    static String sort = "avgPlacement";
    static int minPlays = 10;
    private static boolean loaded, sortOpen;

    /** 받은 결과: 요청 본문(페이지 제외) → 결과 */
    private static final class Res {
        JSONObject meta, summary;
        final List<JSONObject> decks = new ArrayList<>(), recent = new ArrayList<>();
        int filtered, total;
        long at;
    }
    private static final Map<String, Res> cache = new LinkedHashMap<String, Res>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Res> e) { return size() > 20; }
    };
    /** 진행 중 요청 (키), 마지막 오류 (키 → 글) */
    private static String loadingKey;
    private static boolean loadingMore;
    private static String errKey, errMsg;
    private static int seq;

    private Widgets.Flow grid, partGrid, craftGrid;
    private LinearLayout fitBox;
    private TextView mineTitle;
    private LinearLayout resBox;
    private TextView sub, selTitle;
    /** 결과 칸이 지금 그린 조건 (같으면 「내 아이템」 칩 등을 눌러도 덱 카드 50장을 다시 만들지 않음) (12-28 사용자) */
    private String drawnResKey;
    /** 정렬 단추·펼친 정렬 목록 (펼치기·접기는 보였다 숨기기만) (12-28 사용자) */
    private TextView sortBtn;
    private View sortBox;
    /** 그려 둔 덱 카드 (「더 보기」는 뒤에 덧붙임): 덱 자료 · 승률/순방 글자 칸, 덱 수 줄, 맨 아래 칸 (12-28 사용자) */
    private final List<JSONObject> shownDecks = new ArrayList<>();
    private final List<TextView> shownStats = new ArrayList<>();
    private TextView deckCount;
    private LinearLayout tail;
    private Res shownRes;

    DeckFinderFeature(Panel p) { this.p = p; }

    static boolean available(Data d) { return d != null && season(d) != null && !emblems(d).isEmpty(); }

    /** 자료 서버의 시즌 이름 ("set19") */
    static String season(Data d) {
        int n = d.seasonSet;
        if (n <= 0 && d.set != null) {
            String digits = d.set.replaceAll("[^0-9]", "");
            if (!digits.isEmpty()) try { n = Integer.parseInt(digits); } catch (NumberFormatException ignored) {}
        }
        return n > 0 ? "set" + n : null;
    }

    /** 앱 데이터의 상징 (이름순). 데이터가 같으면 한 번 만든 목록을 다시 씀 (바꿀 수 없는 목록) */
    private static Data embFor;
    private static List<Data.Item> embList = Collections.emptyList();
    /** 상징 api → 짧은 이름 (정규식은 데이터당 한 번) (12-28 사용자) */
    private static final Map<String, String> embShort = new java.util.HashMap<>();

    static synchronized List<Data.Item> emblems(Data d) {
        // 예전엔 부를 때마다(패널 render 의 available·상징 하나 누를 때마다) 전체 아이템을 훑고 비교마다 정규식으로 정렬 (12-28 사용자)
        if (d == embFor) return embList;
        List<Data.Item> out = new ArrayList<>();
        embShort.clear();
        for (Data.Item i : d.items.values()) if (i.emblem) { out.add(i); embShort.put(i.api, shortName(i.name)); }
        Collections.sort(out, (a, b) -> embShort.get(a.api).compareTo(embShort.get(b.api)));
        embList = Collections.unmodifiableList(out); embFor = d;
        return embList;
    }

    /** 상징 짧은 이름 (emblems 가 만든 표에서, 없으면 바로 계산) (12-28 사용자) */
    private static synchronized String embShortName(Data.Item it) {
        String n = embShort.get(it.api);
        return n != null ? n : shortName(it.name);
    }

    /** 「재즈 상징」 → 「재즈」 (lolchess 격자처럼 특성 이름만) */
    static String shortName(String n) { return n == null ? "" : n.replaceAll("\\s*상징$", ""); }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("deckfinder", Context.MODE_PRIVATE); }

    private void loadPrefs() {
        if (loaded) return;
        loaded = true;
        SharedPreferences s = sp(p.ctx);
        view = s.getString("view", "all");
        sort = s.getString("sort", "avgPlacement");
        minPlays = s.getInt("minPlays", 10);
        sel.clear();
        // 저장 모양 「api」(1개) 또는 「api:2」(개수) — 예전 저장(개수 없음)도 그대로 1개로 읽힘 (12-28 사용자)
        for (String k : s.getString("sel", "").split(",")) {
            if (k.isEmpty()) continue;
            int i = k.lastIndexOf(':'), n = 1;
            String api = k;
            if (i > 0) { api = k.substring(0, i); try { n = Integer.parseInt(k.substring(i + 1)); } catch (NumberFormatException e) { n = 1; } }
            n = Math.max(1, Math.min(MAX_EACH, Math.min(n, MAX - selTotal())));
            if (selTotal() + n <= MAX) sel.put(api, n);
        }
        mine.clear();
        for (String k : s.getString("items", "").split(",")) {
            int i = k.lastIndexOf(':');
            if (i <= 0) continue;
            try { int n = Integer.parseInt(k.substring(i + 1)); if (n > 0) mine.put(k.substring(0, i), Math.min(MAX_PART, n)); } catch (NumberFormatException ignored) {}
        }
    }

    /** 고른 상징 개수 합 (같은 상징 2개 = 2) (12-28 사용자) */
    static int selTotal() { int t = 0; for (int n : sel.values()) t += n; return t; }

    /** 고른 상징을 개수만큼 펼친 목록 (같은 상징 2개면 두 번 — 밸류업 계산·「상징 1/2 활용」이 개수 기준이 되게) (12-28 사용자) */
    static List<String> selList() {
        List<String> l = new ArrayList<>();
        for (Map.Entry<String, Integer> e : sel.entrySet()) for (int i = 0; i < e.getValue(); i++) l.add(e.getKey());
        return l;
    }

    /** 저장 모양: 1개는 「api」, 2개 이상은 「api:2」 (12-28 사용자) */
    private static String selKey() {
        List<String> l = new ArrayList<>();
        for (Map.Entry<String, Integer> e : sel.entrySet()) l.add(e.getValue() > 1 ? e.getKey() + ":" + e.getValue() : e.getKey());
        return String.join(",", l);
    }

    /** 「api:개수,…」 (저장·계산 다시 할지 판단) */
    private static String mineKey() {
        List<String> l = new ArrayList<>();
        for (Map.Entry<String, Integer> e : mine.entrySet()) l.add(e.getKey() + ":" + e.getValue());
        return String.join(",", l);
    }

    private void savePrefs() {
        sp(p.ctx).edit().putString("view", view).putString("sort", sort).putInt("minPlays", minPlays)
                .putString("sel", selKey()).putString("items", mineKey()).apply();
    }

    // ================= 자료 =================

    /** 요청 본문 (lolchess 화면이 보내는 것과 같은 모양). offset 만 다르게 */
    private String body(int offset) {
        try {
            JSONArray fs = new JSONArray();
            List<String> keys = new ArrayList<>(sel.keySet());
            Collections.sort(keys);
            // 같은 상징 2개 = 그 상징 칸 하나에 minCount 2 (같은 키를 두 번 넣지 않음). 12-28 시험: minCount 2 로 보내면 판 수가 크게 줄어 「2개 단 보드」만 셈 (12-28 사용자)
            for (String k : keys) fs.put(new JSONObject().put("type", "item").put("key", k).put("minCount", sel.get(k)));
            JSONObject filter = new JSONObject().put("type", "all").put("filters", fs);
            boolean rec = "recent".equals(view);
            JSONObject b = new JSONObject();
            b.put("season", season(p.data)).put("filter", filter).put("includeRecent", rec).put("view", rec ? "recent" : "all")
                    .put("sort", rec ? "plays" : sort).put("minPlays", rec ? 1 : minPlays).put("limit", LIMIT).put("offset", offset);
            return b.toString();
        } catch (Exception e) { return ""; }
    }

    private String key() { return body(0); }

    private Res current() {
        Res r = cache.get(key());
        return r != null && System.currentTimeMillis() - r.at < CACHE_MS ? r : null;
    }

    /** 지금 조건 자료가 없으면 받기 시작 (more = 덱 목록 다음 쪽) */
    private void ensure(boolean more) {
        if (sel.isEmpty()) return;
        String k = key();
        Res have = current();
        if (!more && have != null) return;
        if (k.equals(loadingKey)) return;
        if (!more && k.equals(errKey)) return; // 오류는 「다시 시도」를 눌러야 다시
        int offset = more && have != null ? have.decks.size() : 0;
        String b = body(offset);
        loadingKey = k; loadingMore = more; errKey = null; errMsg = null;
        int my = ++seq;
        new Thread(() -> {
            String err = null;
            JSONObject got = null;
            try { got = post(b); }
            catch (UnknownHostException e) { err = "인터넷에 연결되어 있지 않습니다."; }
            catch (SocketTimeoutException e) { err = "응답이 너무 늦습니다 (30초)."; }
            catch (java.io.IOException e) { err = e.getMessage() != null && e.getMessage().startsWith("HTTP") ? "lolchess 자료 서버 오류 (" + e.getMessage() + ")" : "불러오지 못했습니다. 인터넷 연결을 확인하세요."; }
            catch (Exception e) { err = "받은 자료를 읽지 못했습니다 (모양이 바뀌었을 수 있음)."; }
            final String fe = err; final JSONObject fg = got;
            main.post(() -> {
                if (my != seq) return; // 그새 조건을 바꿈
                loadingKey = null;
                if (fe == null && fg != null && "pending".equals(fg.optString("status"))) {
                    errKey = k; errMsg = "lolchess 가 아직 집계 중입니다. 잠시 뒤 다시 시도하세요.";
                } else if (fe != null) { errKey = k; errMsg = fe; }
                else {
                    Res r = more && have != null ? have : new Res();
                    r.meta = fg.optJSONObject("meta"); r.summary = fg.optJSONObject("summary");
                    r.filtered = fg.optInt("filteredDecks"); r.total = fg.optInt("totalDecks");
                    JSONArray ds = fg.optJSONArray("decks"), rw = fg.optJSONArray("recentWins");
                    if (ds != null) for (int i = 0; i < ds.length(); i++) { JSONObject o = ds.optJSONObject(i); if (o != null) r.decks.add(o); }
                    if (!more && rw != null) for (int i = 0; i < rw.length(); i++) { JSONObject o = rw.optJSONObject(i); if (o != null) r.recent.add(o); }
                    r.at = System.currentTimeMillis();
                    cache.put(k, r);
                }
                if (!alive()) return;
                // 「더 보기」: 그려 둔 카드는 두고 새 카드만 뒤에 붙임 (예전엔 카드 50장 + 새 50장을 전부 새로 만듦) (12-28 사용자)
                if (more && have != null && have == shownRes && k.equals(drawnResKey) && tail != null && tail.getParent() == resBox) appendMore(have, k);
                else drawResult();
            });
        }, "fw-deckfinder").start();
    }

    private static JSONObject post(String body) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(API).openConnection();
        try {
            h.setConnectTimeout(10000);
            h.setReadTimeout(30000);
            h.setRequestMethod("POST");
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json");
            h.setRequestProperty("Accept", "application/json");
            h.setRequestProperty("Origin", "https://lolchess.gg");
            h.setRequestProperty("Referer", "https://lolchess.gg/");
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = h.getOutputStream()) { os.write(out); }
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

    /** 이 화면이 아직 떠 있는지 (패널을 닫았거나 다른 화면으로 갔으면 그리지 않음) */
    private boolean alive() {
        return ID.equals(Prefs.screen) && resBox != null && resBox.isAttachedToWindow() && p.rootView() != null;
    }

    // ================= 화면 =================

    void render() {
        loadPrefs();
        LinearLayout v = Ui.col(p.ctx);

        // 머리줄: ‹ 상징 덱 탐색 / 랭크·패치·갱신 … ✕
        LinearLayout h = p.header();
        h.addView(p.circleBtn("‹", x -> p.goBack()), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        LinearLayout nc = Ui.col(p.ctx);
        nc.addView(Ui.line(p.ctx, "상징 덱 탐색", 16, Ui.TX, true));
        sub = Ui.line(p.ctx, "lolchess.gg 자료 · 고른 상징을 모두 단 덱", 11, Ui.TX2, false);
        sub.setPadding(0, Ui.dp(3), 0, 0);
        nc.addView(sub);
        h.addView(nc, Ui.lpw(0, -2, 1));
        h.addView(p.circleBtn("✕", x -> p.svc.closePanel()));
        v.addView(h);

        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = Ui.col(p.ctx);
        body.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        sv.addView(body);

        // 상징 고르기 카드: 제목 「상징 선택 n/3」 + 초기화, 칩 격자
        LinearLayout c = Ui.card(p.ctx);
        LinearLayout tr = Ui.row(p.ctx);
        tr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tt = Ui.title(p.ctx, "상징 선택", "고른 상징을 모두 장착한 덱");
        selTitle = (TextView) tt.getChildAt(1);
        tr.addView(tt, Ui.lpw(0, -2, 1));
        TextView clr = Ui.line(p.ctx, "초기화", 12, Ui.TX2, false);
        clr.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(2), Ui.dp(4));
        clr.setOnClickListener(x -> { sel.clear(); changed(); });
        tr.addView(clr);
        c.addView(tr);
        grid = new Widgets.Flow(p.ctx, 5, 5);
        c.addView(grid, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
        body.addView(c, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));

        // 내 아이템 카드: 상징 카드와 같은 모양. 재료(누를 때마다 개수 +1) / 완성 아이템
        LinearLayout mc = Ui.card(p.ctx);
        LinearLayout mr = Ui.row(p.ctx);
        mr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout mt = Ui.title(p.ctx, "내 아이템", "가진 아이템에 맞는 덱 추천");
        mineTitle = (TextView) mt.getChildAt(1);
        mr.addView(mt, Ui.lpw(0, -2, 1));
        TextView mclr = Ui.line(p.ctx, "초기화", 12, Ui.TX2, false);
        mclr.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(2), Ui.dp(4));
        mclr.setOnClickListener(x -> { mine.clear(); changed(); });
        mr.addView(mclr);
        mc.addView(mr);
        mc.addView(Ui.line(p.ctx, "재료 · 누를 때마다 개수 +1 (" + MAX_PART + "개 다음은 0)", 11, Ui.TX3, false), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 0));
        partGrid = new Widgets.Flow(p.ctx, 5, 5);
        mc.addView(partGrid, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        mc.addView(Ui.line(p.ctx, "완성 아이템", 11, Ui.TX3, false), Ui.margins(Ui.lp(-1, -2), 0, 10, 0, 0));
        craftGrid = new Widgets.Flow(p.ctx, 5, 5);
        mc.addView(craftGrid, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        body.addView(mc, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));

        fitBox = Ui.col(p.ctx);
        body.addView(fitBox);
        resBox = Ui.col(p.ctx);
        body.addView(resBox);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.tierRefresh = null;
        p.setContent(v);
        drawGrid();
        drawMine();
        drawFit();
        drawResult();
    }

    /** 고른 것이 바뀜: 저장 + 격자·결과 다시 */
    private void changed() {
        savePrefs();
        drawGrid();
        drawMine();
        drawFit();
        // 결과(덱 통계) 조건이 그대로면(「내 아이템」만 바꿈 등) 받던 것도 그대로 두고 덱 카드를 다시 만들지 않음 — 정렬 목록만 접음 (12-28 사용자)
        if (resKey().equals(drawnResKey)) {
            if (sortOpen) { sortOpen = false; showSort(); }
            return;
        }
        sortOpen = false;
        seq++; loadingKey = null; // 받던 것은 버림
        drawResult();
    }

    /** 결과 칸이 무엇을 보여 주는지 정하는 조건: 상징이 없으면 안내 글(내 아이템 유무에 따라 다름), 있으면 요청 본문 (12-28 사용자) */
    private String resKey() { return sel.isEmpty() ? "none|" + mine.isEmpty() : key(); }

    /** 정렬 ▾/▴ 와 펼친 목록만 바꿈. 그려 둔 것이 없으면 결과 칸을 다시 그림 (12-28 사용자) */
    private void showSort() {
        if (sortBtn == null || sortBox == null || !sortBtn.isAttachedToWindow()) { drawResult(); return; }
        sortBtn.setText(sortText());
        sortBox.setVisibility(sortOpen ? View.VISIBLE : View.GONE);
    }

    private String sortText() {
        String sortLabel = SORTS[0][1];
        for (String[] so : SORTS) if (so[0].equals(sort)) sortLabel = so[1];
        return "정렬: " + sortLabel + (sortOpen ? " ▴" : " ▾");
    }

    private void drawGrid() {
        grid.removeAllViews();
        int total = selTotal();
        selTitle.setText("상징 선택 " + total + "/" + MAX);
        boolean full = total >= MAX;
        for (Data.Item it : emblems(p.data)) {
            Integer cnt = sel.get(it.api);
            boolean on = cnt != null && cnt > 0;
            LinearLayout chip = Ui.row(p.ctx);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 8) : Ui.roundStroke(Ui.BG2, Ui.BG2, 8));
            chip.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(9), Ui.dp(3));
            Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 22, false);
            ic.es.add(Widgets.itemEntry(p.data, it.api, null));
            chip.addView(ic);
            // 개수는 「내 아이템」 재료 칩처럼 이름 뒤 「×2」 (12-28 사용자)
            chip.addView(Ui.line(p.ctx, " " + (on ? "✓ " : "") + embShortName(it) + (on && cnt > 1 ? " ×" + cnt : ""), 12.5f, on ? Ui.AC : Ui.TX, on));
            if (full && !on) chip.setAlpha(0.4f);
            chip.setOnClickListener(x -> {
                // 누를 때마다: 안 고름 → 1개 → 2개 → 빼기. 개수 합이 MAX 면 더하지 못함 (2개째도 같음) (12-28 사용자)
                int n = sel.containsKey(it.api) ? sel.get(it.api) : 0;
                boolean add = n < MAX_EACH;
                if (add && selTotal() >= MAX) {
                    if (n == 0) { p.toast("상징은 " + MAX + "개까지 고를 수 있습니다"); return; }
                    add = false; // 꽉 찼으면 2개째 대신 빼기
                    p.toast("상징은 " + MAX + "개까지라 ×2 대신 뺐습니다");
                }
                if (add) sel.put(it.api, n + 1); else sel.remove(it.api);
                // 상징 4개 이상이면 판 수가 확 줄어 (4개 ≈ 8판) 최소 표본을 1판으로 (빼도 그대로 둠, 칩으로 다시 바꿀 수 있음)
                if (add && selTotal() >= 4 && minPlays > 1) { minPlays = 1; p.toast("상징이 많아 최소 표본을 1판으로 바꿨습니다"); }
                changed();
            });
            chip.setOnLongClickListener(x -> { p.openItem(it.api); return true; }); // 길게 = 아이템 설명
            grid.addView(chip);
        }
    }

    /** 내 아이템 고르기 칩 (상징 칩과 같은 모양): 재료 = 아이템 티어의 component, 완성 = craft (이름순) */
    private void drawMine() {
        partGrid.removeAllViews();
        craftGrid.removeAllViews();
        int total = 0;
        for (int n : mine.values()) total += n;
        mineTitle.setText("내 아이템" + (total > 0 ? " " + total + "개" : ""));
        List<Data.Item> parts = new ArrayList<>(), crafts = new ArrayList<>();
        for (Data.ItemTier t : p.data.itemTiers) {
            Data.Item it = p.data.items.get(t.item);
            if (it == null) continue;
            if ("component".equals(t.cat)) parts.add(it);
            else if ("craft".equals(t.cat) && ItemFit.crafted(p.data, it.api)) crafts.add(it);
        }
        Collections.sort(parts, (a, b) -> a.name.compareTo(b.name));
        Collections.sort(crafts, (a, b) -> a.name.compareTo(b.name));
        for (Data.Item it : parts) partGrid.addView(mineChip(it, true));
        for (Data.Item it : crafts) craftGrid.addView(mineChip(it, false));
    }

    private View mineChip(Data.Item it, boolean part) {
        Integer cnt = mine.get(it.api);
        boolean on = cnt != null && cnt > 0;
        LinearLayout chip = Ui.row(p.ctx);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 8) : Ui.roundStroke(Ui.BG2, Ui.BG2, 8));
        chip.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(9), Ui.dp(3));
        Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 22, false);
        ic.es.add(Widgets.itemEntry(p.data, it.api, null));
        chip.addView(ic);
        chip.addView(Ui.line(p.ctx, " " + (on ? "✓ " : "") + it.name + (part && on && cnt > 1 ? " ×" + cnt : ""), 12.5f, on ? Ui.AC : Ui.TX, on));
        chip.setOnClickListener(x -> {
            int n = mine.containsKey(it.api) ? mine.get(it.api) : 0;
            n = part ? (n >= MAX_PART ? 0 : n + 1) : (n > 0 ? 0 : 1);
            if (n == 0) mine.remove(it.api); else mine.put(it.api, n);
            changed();
        });
        chip.setOnLongClickListener(x -> { p.openItem(it.api); return true; }); // 길게 = 아이템 설명
        return chip;
    }

    private void drawResult() {
        resBox.removeAllViews();
        drawnResKey = resKey();
        sortBtn = null; sortBox = null; tail = null; deckCount = null; shownRes = null;
        shownDecks.clear(); shownStats.clear();
        if (sel.isEmpty()) {
            sub.setText("lolchess.gg 자료 · 고른 상징을 모두 단 덱");
            TextView n = p.note(mine.isEmpty()
                    ? "위에서 상징을 1~" + MAX + "개 고르면, 그 상징을 모두 단 보드의 등수 분포와 덱 목록을 lolchess.gg 에서 불러옵니다 (인터넷 필요).\n내 아이템만 골라도 조합 탭의 추천 조합 중 그 아이템에 맞는 덱을 보여 줍니다.\n상징·아이템을 길게 누르면 아이템 설명이 열립니다."
                    : "상징을 고르면 그 상징을 모두 단 보드의 덱 통계도 lolchess.gg 에서 불러옵니다.");
            n.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(4), 0);
            resBox.addView(n);
            return;
        }
        ensure(false);
        Res r = current();
        String k = key();
        if (r == null) {
            if (k.equals(errKey)) errorBox(errMsg, () -> { errKey = null; ensure(false); drawResult(); });
            else loadingBox("불러오는 중…");
            return;
        }
        sub.setText(metaLine(r.meta));

        // 전체 보드 통계: 등수 막대 + 4숫자
        JSONObject s = r.summary == null ? new JSONObject() : r.summary;
        LinearLayout sc = p.card(resBox, "조건에 맞는 전체 보드", null);
        sc.addView(placeBars(s.optJSONArray("placements"), 64), Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 8));
        float avg = (float) s.optDouble("avgPlacement", 0);
        sc.addView(p.statStrip(new String[][]{{String.format(Locale.ROOT, "%,d", s.optInt("plays")), "게임 수"}, {Ui.f2(avg), "평균 등수"},
                {Ui.pct((float) s.optDouble("winRate")), "승률"}, {Ui.pct((float) s.optDouble("topRate")), "순방률"}},
                new int[]{Ui.TX, Ui.avgColor(avg), Ui.TX, Ui.TX}));

        // 탭: 덱 통계 / 최근 1위 덱
        LinearLayout tabs = Ui.row(p.ctx);
        String[][] vs = {{"all", "덱 통계"}, {"recent", "최근 1위 덱"}};
        for (String[] t : vs) {
            TextView ch = Ui.chip(p.ctx, t[1], t[0].equals(view));
            ch.setOnClickListener(x -> { if (!view.equals(t[0])) { view = t[0]; changed(); } });
            tabs.addView(ch, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        resBox.addView(p.hscroll(tabs), Ui.margins(Ui.lp(-1, -2), 2, 2, 0, 6));

        if ("recent".equals(view)) { drawRecent(r); return; }

        // 정렬 「▾」 + 최소 표본 칩
        LinearLayout fr = Ui.row(p.ctx);
        fr.setGravity(Gravity.CENTER_VERTICAL);
        TextView sb = Ui.button(p.ctx, sortText());
        // 펼치기·접기: 예전엔 결과 칸(덱 카드 50장)을 통째로 다시 그림 → 목록만 보였다 숨김 (12-28 사용자)
        sb.setOnClickListener(x -> { sortOpen = !sortOpen; showSort(); });
        fr.addView(sb);
        sortBtn = sb;
        View sep = new View(p.ctx); sep.setBackgroundColor(Ui.LN);
        fr.addView(sep, Ui.margins(Ui.lp(Math.max(1, Ui.dp(1)), Ui.dp(20)), 9, 0, 9, 0));
        fr.addView(Ui.line(p.ctx, "최소 표본", 12, Ui.TX2, true), Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
        for (int mp : MIN_PLAYS) {
            TextView ch = Ui.chip(p.ctx, mp + "판+", mp == minPlays);
            ch.setOnClickListener(x -> { if (minPlays != mp) { minPlays = mp; changed(); } });
            fr.addView(ch, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        resBox.addView(p.hscroll(fr), Ui.margins(Ui.lp(-1, -2), 2, 0, 0, 0));
        {
            // 펼친 정렬 목록: 조합 탭과 같은 모양, 고른 것은 파란 글씨. 늘 만들어 두고 접혀 있으면 숨김 (12-28 사용자)
            LinearLayout box = Ui.col(p.ctx);
            box.setBackground(Ui.roundStroke(Ui.POP, Ui.LN, 10));
            for (String[] so : SORTS) {
                boolean on = so[0].equals(sort);
                TextView o = Ui.line(p.ctx, (on ? "✓ " : "") + so[1], 13, on ? Ui.AC : Ui.TX, on);
                o.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(10));
                o.setOnClickListener(x -> { sort = so[0]; changed(); });
                box.addView(o);
            }
            resBox.addView(box, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
            box.setVisibility(sortOpen ? View.VISIBLE : View.GONE);
            sortBox = box;
        }
        TextView cnt = Ui.line(p.ctx, countText(r), 11.5f, Ui.TX3, false);
        cnt.setPadding(Ui.dp(4), Ui.dp(8), 0, Ui.dp(6));
        resBox.addView(cnt);
        deckCount = cnt;
        if (r.decks.isEmpty()) {
            TextView n = p.note("표본이 " + minPlays + "판 이상인 덱이 없습니다. 최소 표본을 낮춰 보세요.");
            n.setPadding(Ui.dp(4), 0, 0, 0);
            resBox.addView(n);
            return;
        }
        float[][] cuts = cutsOf(r);
        for (JSONObject d : r.decks) resBox.addView(deckCard(d, cuts[0], cuts[1]), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        // 맨 아래 칸 (더 보기 / 더 불러오는 중 / 오류): 이 칸만 바꾸고 새 카드는 이 칸 앞에 붙임 (12-28 사용자)
        tail = Ui.col(p.ctx);
        resBox.addView(tail, Ui.lp(-1, -2));
        shownRes = r;
        drawTail(r, k);
    }

    private String countText(Res r) {
        return "덱 " + r.filtered + "개" + (r.total > r.filtered ? " (표본 " + minPlays + "판 미만 " + (r.total - r.filtered) + "개 숨김)" : "");
    }

    /** 승률·순방률 색 기준 (덱 전체의 1/3·2/3 지점) — {승률, 순방률} (12-28 사용자) */
    private static float[][] cutsOf(Res r) {
        float[] wins = new float[r.decks.size()], tops = new float[r.decks.size()];
        for (int i = 0; i < r.decks.size(); i++) { wins[i] = (float) r.decks.get(i).optDouble("winRate"); tops[i] = (float) r.decks.get(i).optDouble("topRate"); }
        return new float[][]{Panel.cutsOf(wins), Panel.cutsOf(tops)};
    }

    /** 맨 아래 칸만 다시 (12-28 사용자) */
    private void drawTail(Res r, String k) {
        if (tail == null) return;
        tail.removeAllViews();
        if (r.decks.size() >= r.filtered) return;
        if (k.equals(loadingKey)) loadingBox(tail, "더 불러오는 중…");
        else if (k.equals(errKey)) errorBox(tail, errMsg, () -> { errKey = null; moreClicked(r, k); });
        else {
            TextView more = Ui.button(p.ctx, "더 보기 (" + r.decks.size() + " / " + r.filtered + ")");
            more.setOnClickListener(x -> moreClicked(r, k));
            tail.addView(more, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 4));
        }
    }

    /** 「더 보기」: 받기 시작하고 맨 아래 칸만 「더 불러오는 중…」으로 (예전엔 카드 50장을 다시 만듦) (12-28 사용자) */
    private void moreClicked(Res r, String k) {
        ensure(true);
        if (r == shownRes && k.equals(drawnResKey) && tail != null && tail.getParent() == resBox) drawTail(r, k);
        else drawResult();
    }

    /** 다음 쪽을 받음: 새 덱만 카드로 만들어 맨 아래 칸 앞에 붙이고, 색 기준이 바뀌니 그려 둔 카드의 승률·순방 글자 색만 고침 (12-28 사용자) */
    private void appendMore(Res r, String k) {
        sub.setText(metaLine(r.meta));
        if (deckCount != null) deckCount.setText(countText(r));
        float[][] cuts = cutsOf(r);
        for (int i = 0; i < shownDecks.size() && i < shownStats.size(); i++) shownStats.get(i).setText(statText(shownDecks.get(i), cuts[0], cuts[1]));
        for (int i = shownDecks.size(); i < r.decks.size(); i++) {
            View cv = deckCard(r.decks.get(i), cuts[0], cuts[1]);
            resBox.addView(cv, resBox.indexOfChild(tail), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        }
        drawTail(r, k);
    }

    /** 계산 결과 (같은 상징·같은 아이템·같은 자료면 다시 계산하지 않음) */
    private static String fitKey;
    private static Data fitData;
    private static List<ItemFit.Fit> fitRes;
    /** 보여 주는 추천 조합 수 (「더 보기」마다 +10, 고른 것이 바뀌면 10) */
    private static int fitShown = 10;

    /**
     * 고른 상징·아이템에 맞는 추천 조합: 앱의 추천 조합(조합 탭) 하나하나에
     *  - 상징: 고른 상징을 달고 밸류업(ValueUp) — 살린 상징 수 ×10 + 올라간 단계 가치 ×2.
     *    코스트가 내려가는 바꿈(「시너지 바꿈 · 코스트 ↓」)으로만 얻는 몫은 ValueUp.W.DOWN 배(0.5)만 (ValueUp.Res.score)
     *  - 아이템: ItemFit 점수 (핵심 아이템 가짐·재료로 만듦 가산, 핵심 없음 감점, 초반용은 0)
     * 합이 큰 순 → 티어 → 평균 등수 순으로 10개 (「더 보기」로 10개씩 더). 카드 위에 맞는 아이템·경고, 아래에 「상징 밸류업」 칸
     */
    /** 뒤에서 계산 중인 추천 조합의 조건 · 차례 (새로 고르면 앞 계산은 버림) */
    private String fitLoading; private volatile int fitSeq; // 뒤 스레드가 읽음 (12-28 사용자)

    private void drawFit() {
        fitBox.removeAllViews();
        if (sel.isEmpty() && mine.isEmpty()) return;
        Data d = p.data;
        List<String> es = selList(), owned = new ArrayList<>(); // 같은 상징 2개면 두 번 (12-28 사용자)
        Map<String, Integer> parts = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : mine.entrySet()) {
            if (ItemFit.crafted(d, e.getKey())) owned.add(e.getKey());
            else parts.put(e.getKey(), e.getValue());
        }
        String key = String.join(",", es) + "|" + mineKey();
        String what = sel.isEmpty() ? "아이템" : mine.isEmpty() ? "상징" : "상징·아이템";
        LinearLayout t = Ui.title(p.ctx, what + "과 맞는 추천 조합", "조합 탭의 추천 조합에서 · 잘 맞는 순");
        t.setPadding(Ui.dp(4), Ui.dp(4), 0, Ui.dp(6));
        fitBox.addView(t);
        if (fitData != d || !key.equals(fitKey)) {
            // 조합 68개 × 밸류업 계산은 휴대폰에서 수백 ms — 화면 스레드에서 하면 상징을 누를 때 바로 안 눌림(12-23 사용자). 뒤에서 계산하고 끝나면 이 칸만 다시 그림
            TextView wait = p.note("맞는 조합 계산 중…");
            wait.setPadding(Ui.dp(4), 0, 0, Ui.dp(8));
            fitBox.addView(wait);
            if (!key.equals(fitLoading) || fitData != d) {
                fitLoading = key;
                int my = ++fitSeq;
                for (String e : es) BuilderFeature.emblemTrait(d, e); // 상징 → 특성 표를 화면 스레드에서 먼저 만들어 둠 (뒤 스레드와 겹치지 않게)
                new Thread(() -> {
                    // 그새 또 고르면(차례 번호가 바뀌면) 조합 하나 끝날 때마다 보고 중간에 그만둠 — 뒤 계산이 줄을 서지 않게 (12-28 사용자)
                    List<ItemFit.Fit> r = ItemFit.fits(d, es, owned, parts, () -> my != fitSeq);
                    if (r == null) return;
                    main.post(() -> {
                        if (my != fitSeq || p.data != d) return; // 그새 또 고름
                        fitRes = r; fitData = d; fitKey = key; fitShown = 10; fitLoading = null;
                        drawFit();
                    });
                }, "deck-fit").start();
            }
            return;
        }
        if (fitRes.isEmpty()) {
            TextView n = p.note("고른 " + what + "과 맞는 추천 조합이 없습니다.");
            n.setPadding(Ui.dp(4), 0, 0, Ui.dp(8));
            fitBox.addView(n);
            return;
        }
        for (int i = 0; i < Math.min(fitShown, fitRes.size()); i++) {
            ItemFit.Fit f = fitRes.get(i);
            Data.Comp c = f.c;
            // 첫 줄: 「상징 1/2 활용 · 가진 아이템 2개 맞음 · 무한의 대검·피바라기」
            List<String> head = new ArrayList<>();
            if (f.v != null) head.add("상징 " + f.v.used + "/" + f.v.total + " 활용" + (f.v.usedDown > 0 ? " (코스트 ↓ 바꿈까지 " + (f.v.used + f.v.usedDown) + "/" + f.v.total + ")" : ""));
            if (f.it != null && !f.it.have.isEmpty()) head.add("가진 아이템 " + f.it.have.size() + "개 맞음 · " + names(f.it.have));
            if (!head.isEmpty()) {
                TextView w = Ui.line(p.ctx, String.join(" · ", head), 11.5f, Ui.AC, true);
                w.setPadding(Ui.dp(4), Ui.dp(2), 0, Ui.dp(3));
                fitBox.addView(w);
            }
            if (f.it != null) {
                if (!f.it.made.isEmpty()) fitLine("재료로 만들 수 있음 · " + madeNames(f.it.made), Ui.TX2, false);
                for (ItemFit.Core k : f.it.missing) // 주 캐리 핵심 = 빨강 (크게 감점), 다른 캐리 = 회색 (조금 감점)
                    if (k.main) fitLine(name(k.item) + " 없음 — 이 덱에 중요 (" + ItemFit.reason(p, k) + ")", Ui.BAD, true);
                    else fitLine(name(k.item) + " 없음 — " + p.unitName(k.unit) + " 핵심 (" + ItemFit.reason(p, k) + ")", Ui.TX2, false);
                if (!f.it.early.isEmpty()) fitLine("초반용 · " + names(f.it.early) + " — 이 덱 최종 아이템엔 드묾 (감점 없음)", Ui.TX3, false);
            }
            View row = p.compRow(c, null, null, this::drawFit);
            row.setOnClickListener(x -> p.openComp(c.id));
            fitBox.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 0));
            if (f.v != null) fitBox.addView(ValueUp.box(p, f.v), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 12));
            else fitBox.addView(Ui.space(p.ctx, 1, 12));
        }
        if (fitRes.size() > fitShown) {
            TextView more = Ui.button(p.ctx, "더 보기 (" + fitShown + " / " + fitRes.size() + ")");
            more.setOnClickListener(x -> { fitShown += 10; drawFit(); });
            fitBox.addView(more, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 12));
        }
    }

    private void fitLine(String s, int color, boolean bold) {
        TextView w = Ui.line(p.ctx, s, 11.5f, color, bold);
        w.setPadding(Ui.dp(4), 0, 0, Ui.dp(3));
        fitBox.addView(w);
    }

    private String name(String api) { Data.Item it = p.data.items.get(api); return it == null ? api : it.name; }

    private String names(List<String> l) { List<String> r = new ArrayList<>(); for (String s : l) r.add(name(s)); return String.join("·", r); }

    /** 「구인수의 격노검(곡궁+쓸데없이 큰 지팡이)」 */
    private String madeNames(List<String> l) {
        List<String> r = new ArrayList<>();
        for (String s : l) {
            Data.Item it = p.data.items.get(s);
            r.add(name(s) + (it != null && it.cp != null && it.cp.length == 2 ? "(" + name(it.cp[0]) + "+" + name(it.cp[1]) + ")" : ""));
        }
        return String.join("·", r);
    }

    private void drawRecent(Res r) {
        TextView cnt = Ui.line(p.ctx, "최근 1위 보드 " + r.recent.size() + "개 (새것부터)", 11.5f, Ui.TX3, false);
        cnt.setPadding(Ui.dp(4), Ui.dp(2), 0, Ui.dp(6));
        resBox.addView(cnt);
        if (r.recent.isEmpty()) {
            TextView n = p.note("이 조건으로 최근에 1위 한 보드가 없습니다.");
            n.setPadding(Ui.dp(4), 0, 0, 0);
            resBox.addView(n);
            return;
        }
        for (JSONObject b : r.recent) resBox.addView(recentCard(b), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
    }

    private void loadingBox(String s) { loadingBox(resBox, s); }

    private void loadingBox(LinearLayout to, String s) {
        LinearLayout row = Ui.row(p.ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(4), Ui.dp(10), Ui.dp(4), Ui.dp(10));
        android.widget.ProgressBar pb = new android.widget.ProgressBar(p.ctx);
        pb.setIndeterminate(true);
        row.addView(pb, Ui.margins(Ui.lp(Ui.dp(20), Ui.dp(20)), 0, 0, 8, 0));
        row.addView(Ui.line(p.ctx, s, 12.5f, Ui.TX2, false));
        to.addView(row);
    }

    private void errorBox(String msg, Runnable retry) { errorBox(resBox, msg, retry); }

    private void errorBox(LinearLayout to, String msg, Runnable retry) {
        LinearLayout c = Ui.col(p.ctx);
        c.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(12), Ui.dp(10));
        c.setBackground(Ui.round((Ui.BAD & 0x00FFFFFF) | 0x1C000000, 8));
        c.addView(Ui.text(p.ctx, msg == null ? "불러오지 못했습니다." : msg, 12.5f, Ui.TX, false));
        TextView again = Ui.primary(p.ctx, "다시 시도");
        again.setOnClickListener(x -> retry.run());
        c.addView(again, Ui.margins(Ui.lp(-2, -2), 0, 8, 0, 0));
        to.addView(c, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 4));
    }

    /** 「다이아+ · 19.2b 패치 · 1시간 전 갱신」 (랭크는 자료 서버가 정함) */
    private static String metaLine(JSONObject m) {
        if (m == null) return "lolchess.gg 자료";
        List<String> parts = new ArrayList<>();
        String tier = m.optString("tier");
        if (!tier.isEmpty()) parts.add(Data.rankName(tier.toUpperCase(Locale.ROOT) + "+"));
        String pv = m.optString("patchVersion");
        if (!pv.isEmpty()) parts.add(pv + " 패치");
        long up = m.optLong("updatedAt");
        if (up > 0) parts.add(ago(up) + " 갱신");
        parts.add("lolchess.gg");
        return String.join(" · ", parts);
    }

    static String ago(long t) {
        long m = Math.max(0, (System.currentTimeMillis() - t) / 60000);
        if (m < 1) return "방금";
        if (m < 60) return m + "분 전";
        if (m < 60 * 24) return (m / 60) + "시간 전";
        return (m / 60 / 24) + "일 전";
    }

    /** 등수 분포 막대 #1~#8: 막대 높이 = 비율, 색 = 등수 색 (평균 등수 색과 같은 묶음) */
    private View placeBars(JSONArray pl, int hDp) {
        LinearLayout row = Ui.row(p.ctx);
        row.setGravity(Gravity.BOTTOM);
        int total = 0, max = 1;
        int[] n = new int[8];
        for (int i = 0; i < 8; i++) { n[i] = pl == null ? 0 : pl.optInt(i); total += n[i]; max = Math.max(max, n[i]); }
        for (int i = 0; i < 8; i++) {
            LinearLayout col = Ui.col(p.ctx);
            col.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
            TextView pc = Ui.line(p.ctx, total == 0 ? "-" : Math.round(n[i] * 100f / total) + "%", 10, Ui.TX2, false);
            pc.setGravity(Gravity.CENTER);
            col.addView(pc, Ui.lp(-1, -2));
            View bar = new View(p.ctx);
            bar.setBackground(Ui.round(Ui.avgColor(i + 1), 3));
            col.addView(bar, Ui.margins(Ui.lp(-1, Math.max(Ui.dp(2), Ui.dp(hDp) * n[i] / max)), 0, 3, 0, 3));
            TextView lb = Ui.line(p.ctx, "#" + (i + 1), 10.5f, Ui.TX3, true);
            lb.setGravity(Gravity.CENTER);
            col.addView(lb, Ui.lp(-1, -2));
            row.addView(col, Ui.margins(Ui.lpw(0, -2, 1), i == 0 ? 0 : 2, 0, i == 7 ? 0 : 2, 0));
        }
        return row;
    }

    /** 보드 → 특성 칩 줄 (조합 목록과 같은 칩: 「단계 숫자 이름」, 색 = 특성 단계 색). 활성 특성만 */
    View traitChips(JSONArray ts) {
        LinearLayout tr = Ui.row(p.ctx);
        List<JSONObject> l = new ArrayList<>();
        if (ts != null) for (int i = 0; i < ts.length(); i++) { JSONObject t = ts.optJSONObject(i); if (t != null && t.optInt("style") > 0) l.add(t); }
        Collections.sort(l, (a, b) -> a.optInt("style") != b.optInt("style") ? b.optInt("style") - a.optInt("style") : b.optInt("numUnits") - a.optInt("numUnits"));
        for (JSONObject t : l) {
            Data.Trait dt = p.data.traits.get(t.optString("key"));
            String name = dt == null ? t.optString("key") : dt.name;
            TextView tv = Ui.line(p.ctx, t.optInt("numUnits") + " " + name, 11, 0xFF15161A, true);
            tv.setPadding(Ui.dp(6), Ui.dp(3), Ui.dp(6), Ui.dp(3));
            tv.setBackground(Ui.round(Ui.traitColor(t.optInt("style")), 5));
            tr.addView(tv, Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
        }
        return p.hscroll(tr);
    }

    /** 보드 → 챔피언 초상화 줄 (별·아이템, 누르면 챔피언/아이템 화면) */
    Widgets.IconRow units(JSONObject board) {
        Widgets.IconRow ur = new Widgets.IconRow(p.ctx, 36, false);
        ur.oneLine = true;
        ur.smallNames = true;
        ur.tap = p.nav();
        JSONArray cs = board == null ? null : board.optJSONArray("champions");
        if (cs != null) for (int i = 0; i < cs.length(); i++) {
            JSONObject c = cs.optJSONObject(i);
            if (c == null) continue;
            Widgets.IconRow.E e = Widgets.unitEntry(p.data, c.optString("key"), null, null, null);
            e.stars = c.optInt("tier", 1);
            JSONArray its = c.optJSONArray("items");
            if (its != null && its.length() > 0) {
                String[] apis = new String[its.length()];
                android.graphics.Bitmap[] bs = new android.graphics.Bitmap[apis.length];
                for (int k = 0; k < apis.length; k++) { apis[k] = its.optString(k); bs[k] = Icons.get('i', apis[k]); }
                e.items = bs; e.itemApis = apis;
            }
            ur.es.add(e);
        }
        return ur;
    }

    /** 덱 통계 카드: 이름 + 특성 칩 / 오른쪽 평균 등수(큰 숫자)·게임 수·승률·순방률 / 초상화 줄 */
    private View deckCard(JSONObject d, float[] wc, float[] tc) {
        LinearLayout cardV = Ui.col(p.ctx);
        cardV.setBackground(Ui.round(Ui.CARD, 12));
        cardV.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(10), Ui.dp(8));
        LinearLayout top = Ui.row(p.ctx);
        LinearLayout nameCol = Ui.col(p.ctx);
        nameCol.setPadding(0, 0, Ui.dp(6), 0);
        String nm = d.optString("deckNameKo");
        if (nm.isEmpty()) nm = d.optString("deckNameEn", "덱");
        nameCol.addView(Ui.line(p.ctx, nm, 15, Ui.TX, true));
        JSONObject board = d.optJSONObject("board");
        nameCol.addView(traitChips(board == null ? null : board.optJSONArray("traits")), Ui.margins(Ui.lp(-1, -2), 0, 5, 0, 0));
        top.addView(nameCol, Ui.lpw(0, -2, 1));
        LinearLayout st = Ui.col(p.ctx);
        st.setGravity(Gravity.END);
        float avg = (float) d.optDouble("avgPlacement");
        TextView a = Ui.line(p.ctx, Ui.f2(avg), 18, Ui.avgColor(avg), true);
        a.setGravity(Gravity.END);
        st.addView(a);
        TextView s2 = Ui.text(p.ctx, statText(d, wc, tc), 11, Ui.TX2, false);
        shownDecks.add(d); shownStats.add(s2); // 「더 보기」 때 색만 고치려고 기억 (12-28 사용자)
        s2.setGravity(Gravity.END);
        s2.setPadding(0, Ui.dp(3), 0, 0);
        st.addView(s2);
        top.addView(st);
        cardV.addView(top);
        cardV.addView(units(board), Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
        return cardV;
    }

    /** 「1,234게임 / 승률 12.3% · 순방 56%」 (색 = 덱 전체 기준 1/3 구간) */
    private static CharSequence statText(JSONObject d, float[] wc, float[] tc) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        sb.append(String.format(Locale.ROOT, "%,d게임", d.optInt("plays"))).append("\n");
        part(sb, "승률 ", Ui.pct((float) d.optDouble("winRate")), Panel.cutColor(wc, (float) d.optDouble("winRate")));
        sb.append(" · ");
        part(sb, "순방 ", Ui.pct0((float) d.optDouble("topRate")), Panel.cutColor(tc, (float) d.optDouble("topRate")));
        return sb;
    }

    /** 최근 1위 카드: 「#1 · 레벨 9 · 3시간 전 · 에메랄드」 + 특성 칩 + 초상화 줄 */
    private View recentCard(JSONObject b) {
        LinearLayout cardV = Ui.col(p.ctx);
        cardV.setBackground(Ui.round(Ui.CARD, 12));
        cardV.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(10), Ui.dp(8));
        LinearLayout top = Ui.row(p.ctx);
        top.setGravity(Gravity.CENTER_VERTICAL);
        int pl = b.optInt("placement", 1);
        top.addView(Ui.line(p.ctx, "#" + pl, 15, Ui.avgColor(pl), true), Ui.margins(Ui.lp(-2, -2), 0, 0, 8, 0));
        List<String> info = new ArrayList<>();
        if (b.optInt("level") > 0) info.add("레벨 " + b.optInt("level"));
        if (b.optLong("timestamp") > 0) info.add(ago(b.optLong("timestamp")));
        JSONObject sm = b.optJSONObject("summoner");
        if (sm != null && !sm.optString("tier").isEmpty()) info.add(Data.tierName(sm.optString("tier")));
        top.addView(Ui.line(p.ctx, String.join(" · ", info), 12, Ui.TX2, false), Ui.lpw(0, -2, 1));
        cardV.addView(top);
        cardV.addView(traitChips(b.optJSONArray("traits")), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        cardV.addView(units(b), Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
        return cardV;
    }

    private static void part(android.text.SpannableStringBuilder sb, String label, String num, int color) {
        sb.append(label);
        int s = sb.length();
        sb.append(num);
        sb.setSpan(new android.text.style.ForegroundColorSpan(color), s, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), s, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
}
