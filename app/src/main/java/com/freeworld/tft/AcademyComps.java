package com.freeworld.tft;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 조합 상세 배치판 「TFT Academy」 탭 자료 (12-30 사용자).
 * - 폰에서 직접 공개 티어리스트 JSON(/api/tierlist/comps?set=N)을 받아 메모리 + 앱 캐시 폴더(cacheDir)에만 둠.
 *   ★가이드 자료는 저장소·data.json 에 넣지 않음. 6시간 지나면 새로 받고, 못 받은 응답은 저장하지 않음.
 *   (영어 글의 한글 번역 표만 수집기가 하루 한 번 data.json 의 academyKo 칸에 넣음 → Panel.acadKo, 표에 없는 새 글은 영어 그대로)
 * - 받기는 탭을 처음 누를 때만 (백그라운드 스레드). 실패하면 1분 동안은 저절로 다시 받지 않음(눌러서 다시는 됨).
 * - finalComp 의 boardIndex(0~27) = 행*7+열, 0행이 맨 앞줄(상대 쪽)·0열이 왼쪽 → 배치판 표시 칸 번호와 같은 꼴이라
 *   Widgets.Board.cellOf(boardIndex) 로 데이터 칸(1~28)이 됨.
 *   (확인: 「Renegade Reroll」 키아나 0·그라가스 1 → 22·23 = 통계 배치 첫 선호 칸, 이블린 14 → 8, 그레이브즈 21 → 1, 오로라 22 → 2 도 통계 선호 칸 안)
 */
final class AcademyComps {
    static final String API = "https://tftacademy.com/api/tierlist/comps?set=";
    static final String PAGE = "https://tftacademy.com/tierlist/comps/";
    private static final long MAX_AGE = 6L * 60 * 60 * 1000;
    private static final long RETRY_MS = 60_000L;
    /** 우리 조합과 겹침(자카드)이 이만큼 안 되면 「비슷한 조합 없음」 */
    static final float MIN_SCORE = 0.6f;

    static final class Unit { String api; int cell; String[] items; int stars; }
    static final class Guide {
        String title, slug, tier;
        /** 스타일(예: 2-Cost Reroll)·난이도(EASY/MEDIUM/HARD) — 없으면 빈 글자 */
        String style = "", difficulty = "";
        final List<Unit> units = new ArrayList<>();
        // 아래는 가이드 화면용 (12-30 사용자) — 칸이 없으면 빈 목록·빈 글자
        /** 추천 증강 (disabled 뺌) · 증강 종류 순서(ITEMS/ECON/COMBAT/…) · 증강 팁(영어 원문 — 화면에서 Panel.acadKo 로 한글) */
        final List<String> augs = new ArrayList<>(), augTypes = new ArrayList<>();
        String augTip = "";
        /** 초반 유닛(Early Units) · 대체 빌드(Alt Builds) — cell 은 쓰지 않음 */
        final List<Unit> early = new ArrayList<>(), alts = new ArrayList<>();
        /** 아이템 우선순위(Item Priority) = 응답의 carousel 칸 (화면과 순서까지 같음 확인) */
        final List<String> itemPrio = new ArrayList<>();
        /** 유연 유닛(Flex Units) = 응답의 maxCap 칸 */
        final List<Flex> flex = new ArrayList<>();
        /** 공략 팁 {단계, 글} (영어 원문, 태그 뺌 — 화면에서 Panel.acadKo 로 한글) */
        final List<String[]> tips = new ArrayList<>();
    }
    /** 유연 유닛: preds = 이 유닛이 대신 들어가는 유닛 (비면 그냥 추가) */
    static final class Flex { String api; String[] items; String[] preds; }
    static final class Match { Guide g; float score; }

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static int loadedSet;
    private static long loadedAt;
    private static List<Guide> guides;
    private static int loadingSet;
    private static int failedSet;
    private static long failedAt;
    /** 받는 중에 또 부른 곳들의 done (목록에서 받기 시작한 뒤 상세를 열어도 끝나면 상세가 다시 그려지게) */
    private static final List<Runnable> waiters = new ArrayList<>();

    private AcademyComps() {}

    /** 6시간 안에 받아 둔 목록 (없으면 null) — 주 스레드에서만 */
    static List<Guide> cached(int set) {
        return guides != null && loadedSet == set && System.currentTimeMillis() - loadedAt < MAX_AGE ? guides : null;
    }

    static boolean loading(int set) { return loadingSet == set; }

    /** 방금(1분 안) 못 받았는지 */
    static boolean recentlyFailed(int set) { return failedSet == set && System.currentTimeMillis() - failedAt < RETRY_MS; }

    /** 백그라운드에서 받기 (캐시 파일이 6시간 안이면 그것을 읽음). 끝나면 주 스레드에서 done (성공·실패 모두) */
    static void load(Context app, int set, Runnable done) {
        if (set <= 0) return;
        if (loadingSet == set) { if (done != null && !waiters.contains(done)) waiters.add(done); return; }
        loadingSet = set;
        waiters.clear();
        if (done != null) waiters.add(done);
        new Thread(() -> {
            List<Guide> got = null;
            long at = System.currentTimeMillis();
            File f = new File(app.getCacheDir(), "academy-comps-" + set + ".json");
            try {
                if (f.exists() && at - f.lastModified() < MAX_AGE) {
                    try { got = parse(readFile(f)); at = f.lastModified(); } catch (Exception e) { got = null; }
                    if (got != null && got.isEmpty()) got = null;
                }
                if (got == null) {
                    String txt = get(API + set);
                    List<Guide> p = parse(txt);
                    if (!p.isEmpty()) { // 읽을 수 있는 응답만 캐시에 둠
                        got = p;
                        at = System.currentTimeMillis();
                        File tmp = new File(app.getCacheDir(), "academy-comps.tmp");
                        try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(txt.getBytes(StandardCharsets.UTF_8)); }
                        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
                    }
                }
            } catch (Throwable ignored) { got = null; }
            final List<Guide> fg = got;
            final long fat = at;
            main.post(() -> {
                loadingSet = 0;
                if (fg != null) { guides = Collections.unmodifiableList(fg); loadedSet = set; loadedAt = fat; failedSet = 0; }
                else { failedSet = set; failedAt = System.currentTimeMillis(); }
                List<Runnable> ws = new ArrayList<>(waiters);
                waiters.clear();
                for (Runnable r : ws) r.run();
            });
        }, "fw-academy").start();
    }

    /** 받아 둔 목록에서 주소 끝부분(slug)으로 가이드 찾기 (없으면 null) */
    static Guide bySlug(int set, String slug) {
        List<Guide> gs = cached(set);
        if (gs == null || slug == null) return null;
        for (Guide g : gs) if (slug.equals(g.slug)) return g;
        return null;
    }

    /** 우리 조합 유닛과 가장 많이 겹치는 가이드 (앱 자료에 있는 챔피언만 셈). MIN_SCORE 미만이면 null */
    static Match match(Data d, Data.Comp c, List<Guide> gs) {
        if (gs == null || c == null || c.units == null) return null;
        Set<String> mine = new HashSet<>();
        for (String u : c.units) if (u != null) mine.add(u);
        if (mine.isEmpty()) return null;
        Match best = null;
        for (Guide g : gs) {
            Set<String> theirs = new HashSet<>();
            for (Unit u : g.units) if (d.units.containsKey(u.api)) theirs.add(u.api);
            if (theirs.isEmpty()) continue;
            int both = 0;
            for (String u : theirs) if (mine.contains(u)) both++;
            float s = both / (float) (mine.size() + theirs.size() - both);
            if (best == null || s > best.score) { best = new Match(); best.g = g; best.score = s; }
        }
        return best != null && best.score >= MIN_SCORE ? best : null;
    }

    private static List<Guide> parse(String txt) throws Exception {
        JSONArray gs = new JSONObject(txt).getJSONArray("guides");
        List<Guide> out = new ArrayList<>();
        for (int i = 0; i < gs.length(); i++) {
            JSONObject o = gs.optJSONObject(i);
            if (o == null || !o.optBoolean("isPublic", true)) continue; // 공개 안 된 가이드는 페이지가 안 열림
            String slug = o.optString("compSlug", "");
            if (slug.isEmpty()) continue;
            Object fc = o.opt("finalComp"); // 배열 또는 JSON 문자열
            JSONArray a = fc instanceof JSONArray ? (JSONArray) fc : fc instanceof String ? new JSONArray((String) fc) : null;
            if (a == null) continue;
            Guide g = new Guide();
            g.title = o.optString("title", slug).trim();
            g.slug = slug;
            g.tier = o.optString("tier", "");
            Set<Integer> used = new HashSet<>();
            for (int k = 0; k < a.length(); k++) {
                JSONObject u = a.optJSONObject(k);
                if (u == null) continue;
                int bi = u.optInt("boardIndex", -1);
                String api = u.optString("apiName", "");
                if (bi < 0 || bi > 27 || api.isEmpty() || !used.add(bi)) continue;
                Unit x = new Unit();
                x.api = api;
                x.cell = Widgets.Board.cellOf(bi); // boardIndex = 표시 칸 번호 (0행 맨 앞줄, 0열 왼쪽)
                JSONArray it = u.optJSONArray("items");
                List<String> items = new ArrayList<>();
                if (it != null) for (int j = 0; j < it.length() && items.size() < 3; j++) { String s = it.optString(j, ""); if (!s.isEmpty()) items.add(s); }
                x.items = items.toArray(new String[0]);
                x.stars = u.optInt("stars", 1);
                g.units.add(x);
            }
            if (g.units.isEmpty()) continue;
            readExtra(o, g);
            out.add(g);
        }
        return out;
    }

    /** 배열 또는 JSON 문자열로 온 칸을 배열로 (없거나 못 읽으면 null) */
    private static JSONArray arr(JSONObject o, String k) {
        Object v = o.opt(k);
        if (v instanceof JSONArray) return (JSONArray) v;
        if (v instanceof String) { String s = ((String) v).trim(); if (s.startsWith("[")) try { return new JSONArray(s); } catch (Exception ignored) {} }
        return null;
    }

    /** HTML 태그·엔티티를 뺀 글 */
    static String plain(String s) {
        if (s == null) return "";
        s = s.replaceAll("(?i)<br\\s*/?>|</p>|</li>", "\n").replaceAll("<[^>]+>", "")
                .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'");
        return s.replaceAll("[ \t]+", " ").replaceAll("\\s*\n\\s*", "\n").trim();
    }

    private static String[] strs(JSONArray a, int max) {
        List<String> l = new ArrayList<>();
        if (a != null) for (int j = 0; j < a.length() && l.size() < max; j++) { String s = a.optString(j, ""); if (!s.isEmpty()) l.add(s); }
        return l.toArray(new String[0]);
    }

    private static void units(JSONArray a, List<Unit> out) {
        if (a == null) return;
        for (int k = 0; k < a.length(); k++) {
            JSONObject u = a.optJSONObject(k);
            if (u == null || u.optString("apiName", "").isEmpty()) continue;
            Unit x = new Unit();
            x.api = u.optString("apiName", "");
            x.items = strs(u.optJSONArray("items"), 3);
            x.stars = u.optInt("stars", 1);
            out.add(x);
        }
    }

    /** 가이드 화면용 칸들 (12-30 사용자). 칸마다 따로 읽어 하나가 이상해도 나머지는 보임 */
    private static void readExtra(JSONObject o, Guide g) {
        try {
            JSONArray a = arr(o, "augments");
            if (a != null) for (int k = 0; k < a.length(); k++) {
                JSONObject x = a.optJSONObject(k);
                String api = x != null ? x.optString("apiName", "") : a.optString(k, "");
                if (api.isEmpty() || (x != null && x.optBoolean("disabled", false)) || g.augs.contains(api)) continue;
                g.augs.add(api);
            }
        } catch (Exception ignored) {}
        try { for (String t : strs(arr(o, "augmentTypes"), 8)) g.augTypes.add(t); } catch (Exception ignored) {}
        g.augTip = plain(o.optString("augmentsTip", ""));
        g.style = plain(o.optString("style", ""));
        g.difficulty = o.optString("difficulty", "").trim();
        try { units(arr(o, "earlyComp"), g.early); } catch (Exception ignored) {}
        try { units(arr(o, "altBuilds"), g.alts); } catch (Exception ignored) {}
        try {
            JSONArray a = arr(o, "carousel");
            if (a != null) for (int k = 0; k < a.length(); k++) {
                JSONObject x = a.optJSONObject(k);
                String api = x != null ? x.optString("apiName", "") : a.optString(k, "");
                if (!api.isEmpty()) g.itemPrio.add(api);
            }
        } catch (Exception ignored) {}
        try {
            JSONArray a = arr(o, "maxCap");
            if (a != null) for (int k = 0; k < a.length(); k++) {
                JSONObject x = a.optJSONObject(k);
                if (x == null || x.optString("apiName", "").isEmpty()) continue;
                Flex f = new Flex();
                f.api = x.optString("apiName", "");
                f.items = strs(x.optJSONArray("items"), 3);
                f.preds = strs(x.optJSONArray("predecessors"), 4);
                g.flex.add(f);
            }
        } catch (Exception ignored) {}
        try {
            JSONArray a = arr(o, "tips");
            if (a != null) for (int k = 0; k < a.length(); k++) {
                JSONObject x = a.optJSONObject(k);
                String stage = x != null ? plain(x.optString("stage", "")) : "";
                String tip = plain(x != null ? x.optString("tip", "") : a.optString(k, ""));
                if (!tip.isEmpty()) g.tips.add(new String[]{stage, tip});
            }
            else { String t = plain(o.optString("tips", "")); if (!t.isEmpty()) g.tips.add(new String[]{"", t}); } // 글 하나로 온 경우
        } catch (Exception ignored) {}
    }

    private static String readFile(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) { return new String(readAll(in), StandardCharsets.UTF_8); }
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int r; (r = in.read(buf)) > 0; ) bo.write(buf, 0, r);
        return bo.toByteArray();
    }

    private static String get(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setConnectTimeout(10000);
            h.setReadTimeout(20000);
            h.setRequestProperty("Accept", "application/json");
            h.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36");
            int code = h.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            try (InputStream in = h.getInputStream()) { return new String(readAll(in), StandardCharsets.UTF_8); }
        } finally { h.disconnect(); }
    }
}
