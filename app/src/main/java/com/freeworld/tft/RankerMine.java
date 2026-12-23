package com.freeworld.tft;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 순위 탭의 「내 아이디 · 즐겨찾기 · 새 판 알림 · 조합 성향」 (LeaderboardFeature 가 부름)
 *  - 저장: 작은 저장소 "leaderboard" 의 mine = [{r,n,t,al}] (최대 5, 예전 me 하나는 한 번 옮김), favs = [{r,n,t,al}], seen = {열쇠: 마지막으로 본 matchId}
 *  - 새 판 알림: 앱(오버레이)이 켜진 때부터 화면이 켜져 있는 동안 15분마다 (화면이 꺼져 있으면 건너뛰고, 켜질 때 15분 지났으면 한 번,
 *    연달아 실패하면 30·60분으로 늘림) + 패널을 열 때(2분에 한 번까지) 알림 켠 내 아이디와 알림 켠 즐겨찾기(5명까지)의
 *    GET /matches?page=1&size=1 (한 판만) → 처음 보는 판이면 토스트 한 줄 「방금 판 4등 · +23 LP」 + 순위 탭 이름 옆 점.
 *    LP 변화는 랭크 판일 때만 GET /league-logs?size=1 (최근 2개가 옴) 의 차이. 실패는 조용히 넘김. 처음 등록했을 때는 알리지 않고 기억만
 *  - 조합 성향: 랭크 판만 matches?size=20 을 쪽 넘겨 최근 20/50판을 모아, 판마다 내 유닛과 앱 조합(data comps)의 유닛을 견줘
 *    가장 많이 겹치는 조합(4개 이상 + 그 조합 유닛의 60% 이상)에 넣음 → 조합별 판 수·내 평균·메타 평균(comp.avg)·차이
 */
final class RankerMine {
    private static final Handler main = new Handler(Looper.getMainLooper());
    static final long CHECK_MS = 15 * 60_000L, OPEN_GAP_MS = 2 * 60_000L;
    static final int MAX_ALERT_FAVS = 5;
    /** LP 기록이 이 판 것인지 볼 때의 여유 (기록 시각 ≥ 게임 시작 - 10분) */
    static final long LP_SLACK_MS = 10 * 60_000L;

    /** 순위 탭 이름 옆 점 (새 판을 봤는데 아직 순위 탭을 안 열었음) */
    static volatile boolean badge;
    /** 가장 최근에 만든 순위 탭 (새 판을 찾으면 화면을 다시 그리게). 약한 참조: 버린 패널 화면을 붙잡지 않게 */
    private static java.lang.ref.WeakReference<LeaderboardFeature> live = new java.lang.ref.WeakReference<>(null);

    static void setLive(LeaderboardFeature f) { live = new java.lang.ref.WeakReference<>(f); }

    /** 패널 화면을 버릴 때 (OverlayService 가 데이터를 내릴 때) */
    static void clearLive() { live.clear(); }

    // ================= 저장 =================

    static final class Id {
        String r, n, t; boolean al;
        String key() { return LeaderboardFeature.Who.key(r, n, t); }
        String show() { return n + "#" + t; }
    }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("leaderboard", Context.MODE_PRIVATE); }

    private static Id idOf(JSONObject o) {
        if (o == null || o.optString("n").isEmpty()) return null;
        Id i = new Id(); i.r = o.optString("r", "kr"); i.n = o.optString("n"); i.t = o.optString("t"); i.al = o.optBoolean("al");
        return i;
    }

    private static JSONObject json(Id i) {
        JSONObject o = new JSONObject();
        try { o.put("r", i.r); o.put("n", i.n); o.put("t", i.t); if (i.al) o.put("al", true); } catch (Exception ignore) {}
        return o;
    }

    static final int MAX_MINE = 5;

    /** 내 아이디 목록 (최대 5, 앞이 첫 번째). al = 그 아이디 새 판 알림. 예전 저장 me 하나가 있으면 한 번 목록으로 옮김 */
    static List<Id> mines(Context c) {
        SharedPreferences s = sp(c);
        if (!s.contains("mine") && s.contains("me")) {
            List<Id> l = new ArrayList<>();
            try { Id o = idOf(new JSONObject(s.getString("me", "{}"))); if (o != null) { o.al = s.getBoolean("notifyMe", true); l.add(o); } } catch (Exception ignore) {}
            saveMines(c, l);
            s.edit().remove("me").remove("notifyMe").apply();
            return l;
        }
        List<Id> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(s.getString("mine", "[]"));
            for (int i = 0; i < a.length() && out.size() < MAX_MINE; i++) { Id x = idOf(a.optJSONObject(i)); if (x != null) out.add(x); }
        } catch (Exception ignore) {}
        return out;
    }

    private static void saveMines(Context c, List<Id> l) {
        JSONArray a = new JSONArray();
        for (Id i : l) { JSONObject o = json(i); try { o.put("al", i.al); } catch (Exception ignore) {} a.put(o); }
        sp(c).edit().putString("mine", a.toString()).apply();
    }

    /** 첫 번째 내 아이디 (없으면 null) */
    static Id me(Context c) { List<Id> l = mines(c); return l.isEmpty() ? null : l.get(0); }

    static List<Id> favs(Context c) {
        List<Id> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp(c).getString("favs", "[]"));
            for (int i = 0; i < a.length(); i++) { Id x = idOf(a.optJSONObject(i)); if (x != null) out.add(x); }
        } catch (Exception ignore) {}
        return out;
    }

    private static void saveFavs(Context c, List<Id> l) {
        JSONArray a = new JSONArray();
        for (Id i : l) a.put(json(i));
        sp(c).edit().putString("favs", a.toString()).apply();
    }

    static Id idOf(LeaderboardFeature.Who w) {
        Id i = new Id(); i.r = w.region;
        i.n = w.showName != null && !w.showName.isEmpty() ? w.showName : w.name;
        i.t = w.showTag != null && !w.showTag.isEmpty() ? w.showTag : w.tag;
        return i;
    }

    static boolean isMe(Context c, LeaderboardFeature.Who w) { return mineOf(c, idOf(w).key()) != null; }

    static Id mineOf(Context c, String key) {
        for (Id i : mines(c)) if (i.key().equals(key)) return i;
        return null;
    }

    static Id fav(Context c, LeaderboardFeature.Who w) {
        String k = idOf(w).key();
        for (Id i : favs(c)) if (i.key().equals(k)) return i;
        return null;
    }

    /** 내 아이디에 더함 (새 판 알림 켬). 이미 있으면 그대로 true, 5개 꽉 찼으면 false */
    static boolean addMine(Context c, LeaderboardFeature.Who w) {
        List<Id> l = mines(c);
        Id n = idOf(w);
        for (Id i : l) if (i.key().equals(n.key())) return true;
        if (l.size() >= MAX_MINE) return false;
        n.al = true; l.add(n);
        saveMines(c, l);
        return true;
    }

    static void removeMine(Context c, String key) {
        List<Id> l = mines(c);
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).key().equals(key)) l.remove(i);
        saveMines(c, l);
    }

    static void setMineAlert(Context c, String key, boolean on) {
        List<Id> l = mines(c);
        for (Id i : l) if (i.key().equals(key)) i.al = on;
        saveMines(c, l);
    }

    static void toggleFav(Context c, LeaderboardFeature.Who w) {
        List<Id> l = favs(c);
        String k = idOf(w).key();
        boolean had = false;
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).key().equals(k)) { l.remove(i); had = true; }
        if (!had) l.add(idOf(w));
        saveFavs(c, l);
    }

    static void toggleAlert(Context c, LeaderboardFeature.Who w) {
        List<Id> l = favs(c);
        String k = idOf(w).key();
        for (Id i : l) if (i.key().equals(k)) i.al = !i.al;
        saveFavs(c, l);
    }

    // ================= 새 판 알림 =================

    private static boolean loopOn, checking;
    private static long lastCheck;
    private static int fails; // 연달아 실패한 횟수 (한 명도 못 받은 확인) → 간격 15·30·60분
    private static Context app;
    static final long MAX_CHECK_MS = 60 * 60_000L;

    /** 지금 간격: 15분, 연달아 실패하면 두 배씩 (최대 60분) */
    private static long interval() { return Math.min(MAX_CHECK_MS, CHECK_MS << Math.min(fails, 2)); }

    private static boolean screenOn(Context c) {
        try { return ((android.os.PowerManager) c.getSystemService(Context.POWER_SERVICE)).isInteractive(); } catch (Exception e) { return true; }
    }

    private static final Runnable tick = new Runnable() {
        @Override public void run() {
            if (OverlayService.running == null || app == null) { loopOn = false; return; }
            // 화면이 꺼져 있으면 건너뜀 (켜질 때 onScreenOn 이 확인). 1분 여유: 15분 타이머가 살짝 일찍 와도 건너뛰지 않게
            if (!Prefs.saver && screenOn(app) && System.currentTimeMillis() - lastCheck >= interval() - 60_000L) check(app); // 절전 모드면 반복 확인 안 함 (패널 열 때만)
            main.postDelayed(this, CHECK_MS);
        }
    };

    /** 앱(오버레이 서비스)이 켜질 때: 15분 반복을 바로 켬 (패널을 안 열어도 새 판 알림) */
    static void start(Context c) {
        app = c.getApplicationContext();
        if (!loopOn) { loopOn = true; main.removeCallbacks(tick); main.postDelayed(tick, CHECK_MS); }
    }

    /** 앱을 끌 때 */
    static void stop() { loopOn = false; main.removeCallbacks(tick); }

    /** 화면이 켜질 때: 마지막 확인에서 지금 간격(15분~)이 지났으면 한 번 확인 */
    static void onScreenOn(Context c) {
        start(c);
        if (!Prefs.saver && System.currentTimeMillis() - lastCheck >= interval()) check(app);
    }

    /** 패널을 열 때 (Panel.open/show): 15분 반복을 켜고, 2분 넘었으면 지금 한 번 확인 */
    static void onPanelOpen(Context c) {
        start(c);
        if (System.currentTimeMillis() - lastCheck >= OPEN_GAP_MS) check(app);
    }

    private static void check(Context c) {
        if (checking) return;
        List<Id> who = new ArrayList<>();
        List<Id> ms0 = mines(c);
        Set<String> mk = new HashSet<>();
        for (Id m : ms0) { mk.add(m.key()); if (m.al) who.add(m); }
        int n = 0;
        for (Id f : favs(c)) if (f.al && n < MAX_ALERT_FAVS && !mk.contains(f.key())) { who.add(f); n++; }
        if (who.isEmpty()) return;
        checking = true; lastCheck = System.currentTimeMillis();
        final boolean oneMine = ms0.size() == 1; final Set<String> fmk = mk;
        new Thread(() -> {
            List<String> msgs = new ArrayList<>(); List<String> fresh = new ArrayList<>();
            int okN = 0; // 응답을 받은 사람 수 (0 이면 이번 확인은 실패로 셈)
            JSONObject seen;
            try { seen = new JSONObject(sp(c).getString("seen", "{}")); } catch (Exception e) { seen = new JSONObject(); }
            for (Id i : who) {
                try {
                    String path = LeaderboardFeature.SUM + i.r + "/" + LeaderboardFeature.enc(i.n + "-" + i.t);
                    JSONObject g = LeaderboardFeature.get(path + "/matches?hl=ko&page=1&size=1");
                    okN++;
                    JSONObject mine = null; JSONObject mt = null;
                    JSONArray ms = g.optJSONArray("matches");
                    String pu = puuidOf(g, i.n, i.t);
                    if (ms != null && ms.length() > 0 && pu != null) {
                        mt = ms.optJSONObject(0);
                        JSONArray ps = mt == null ? null : mt.optJSONArray("participants");
                        if (ps != null) for (int k = 0; k < ps.length(); k++) { JSONObject x = ps.optJSONObject(k); if (x != null && pu.equals(x.optString("puuid"))) { mine = x; break; } }
                    }
                    if (mine == null) continue;
                    long id = mt.optLong("matchId");
                    long old = seen.optLong(i.key(), 0);
                    seen.put(i.key(), id);
                    if (old == 0 || old == id) continue; // 처음 등록이면 기억만
                    String lp = "";
                    if (mt.optInt("queueId") == 1100) {
                        try {
                            JSONArray ls = LeaderboardFeature.get(path + "/league-logs?queueId=1100&page=1&size=1&sort=desc").optJSONArray("summonerLeagueLogs");
                            JSONArray a = ls == null ? null : ls.optJSONArray(0), b = ls == null ? null : ls.optJSONArray(1);
                            // LP 기록 시각이 게임 시작보다 앞설 때가 있음 (실측 최대 107초): 10분 여유를 둠
                            if (a != null && b != null && a.optLong(0) >= mt.optLong("gameCreatedAt") - LP_SLACK_MS) {
                                int va = ProfileViews.value(a.optString(1), a.optString(2), a.optInt(3)), vb = ProfileViews.value(b.optString(1), b.optString(2), b.optInt(3));
                                if (va >= 0 && vb >= 0) lp = " · " + (va - vb > 0 ? "+" : "") + (va - vb) + " LP";
                            }
                        } catch (Exception ignore) {}
                    }
                    boolean self = oneMine && fmk.contains(i.key()); // 내 아이디가 하나뿐이면 이름 생략
                    msgs.add((self ? "" : i.n + " ") + "방금 판 " + mine.optInt("placement") + "등" + lp);
                    fresh.add(i.key());
                } catch (Exception ignore) { /* 실패는 조용히 */ }
            }
            final JSONObject fs = seen; final boolean failed = okN == 0;
            main.post(() -> {
                checking = false;
                fails = failed ? Math.min(fails + 1, 3) : 0;
                sp(c).edit().putString("seen", fs.toString()).apply();
                if (msgs.isEmpty()) return;
                badge = true;
                android.widget.Toast.makeText(c, "MyTFT: " + String.join(" / ", msgs), android.widget.Toast.LENGTH_LONG).show();
                LeaderboardFeature lf = live.get();
                if (lf != null) lf.onNewGames(fresh);
            });
        }, "fw-mine-check").start();
    }

    /** matches 응답의 참가자 이름 목록에서 이 사람의 puuid */
    static String puuidOf(JSONObject g, String n, String t) {
        JSONArray ss = g.optJSONArray("summoners");
        if (ss != null) for (int i = 0; i < ss.length(); i++) {
            JSONObject s = ss.optJSONObject(i);
            if (s != null && nm(s.optString("gameName")).equals(nm(n)) && nm(s.optString("tagLine")).equals(nm(t))) return s.optString("puuid");
        }
        return null;
    }

    private static String nm(String s) { return s == null ? "" : s.replace(" ", "").toLowerCase(Locale.ROOT); }

    /** 순위 탭 이름 (새 판이 있으면 점) */
    static String tabLabel() { return badge && !LeaderboardFeature.ID.equals(Prefs.mode) ? LeaderboardFeature.LABEL + " ●" : LeaderboardFeature.LABEL; }

    // ================= 조합 성향 =================

    static final class Tend {
        final List<JSONObject> games = new ArrayList<>(); // 랭크 판의 내 참가 정보 (최근 것부터)
        int page; boolean end, loading; String err; long at;
    }
    private static final Map<String, Tend> tends = new HashMap<>();
    static int tendN = 20;
    static boolean tendAll;

    static Tend tend(LeaderboardFeature.Who w) {
        String k = idOf(w).key();
        Tend t = tends.get(k);
        if (t == null) { if (tends.size() > 20) tends.clear(); t = new Tend(); tends.put(k, t); }
        return t;
    }

    static void dropTend(String key) { tends.remove(key); }

    /** 랭크 판이 n 판 모일 때까지 size=20 쪽을 넘겨 받음 (많아야 n/20+2 쪽) */
    static void loadTend(LeaderboardFeature.Who w, int n, Runnable done) {
        Tend t = tend(w);
        if (t.loading || t.err != null) return;
        if (t.at > 0 && System.currentTimeMillis() - t.at > LeaderboardFeature.CACHE_MS) { t.games.clear(); t.page = 0; t.end = false; t.at = 0; }
        int maxPage = n / 20 + 2;
        // 쪽 한도(maxPage)에 닿은 것은 「끝」이 아님: 20판 → 50판으로 바꾸면 한도가 늘어 더 받음 (예전엔 20판 한도에서 끝으로 표시돼 50판을 눌러도 안 받음)
        if (t.end || t.games.size() >= n || t.page >= maxPage) return;
        t.loading = true;
        String path = LeaderboardFeature.SUM + w.region + "/" + LeaderboardFeature.enc(w.name + "-" + w.tag);
        String known = w.puuid;
        new Thread(() -> {
            List<JSONObject> got = new ArrayList<>(); String err = null; int page = t.page; boolean end = false; String pu = known;
            int have = t.games.size();
            try {
                while (have + got.size() < n && page < maxPage) {
                    page++;
                    JSONObject g = LeaderboardFeature.get(path + "/matches?hl=ko&page=" + page + "&size=20");
                    if (pu == null) pu = puuidOf(g, w.name, w.tag);
                    JSONArray ms = g.optJSONArray("matches");
                    if (ms == null) throw new org.json.JSONException("matches");
                    for (int i = 0; i < ms.length(); i++) {
                        JSONObject m = ms.optJSONObject(i);
                        if (m == null || m.optInt("queueId") != 1100) continue;
                        JSONArray ps = m.optJSONArray("participants");
                        if (ps != null && pu != null) for (int k = 0; k < ps.length(); k++) {
                            JSONObject x = ps.optJSONObject(k);
                            if (x != null && pu.equals(x.optString("puuid"))) { x.put("matchId", m.optLong("matchId")); got.add(x); break; }
                        }
                    }
                    if (ms.length() < 20) { end = true; break; }
                }
            } catch (Exception e) { err = e instanceof java.net.UnknownHostException ? "인터넷에 연결되어 있지 않습니다." : "최근 판을 받지 못했습니다."; }
            final String fe = err; final int fp = err != null ? page - 1 : page; final boolean fend = end; // 실패한 쪽은 받은 것으로 치지 않음 (다음에 그 쪽부터)
            main.post(() -> {
                t.loading = false;
                if (fe != null && got.isEmpty()) t.err = fe;
                else {
                    Set<Long> ids = new HashSet<>();
                    for (JSONObject x : t.games) ids.add(x.optLong("matchId"));
                    for (JSONObject x : got) if (ids.add(x.optLong("matchId"))) t.games.add(x);
                    t.page = fp; t.end = fend; if (t.at == 0) t.at = System.currentTimeMillis();
                }
                done.run();
            });
        }, "fw-mine-tend").start();
    }

    private static final Pattern BASE = Pattern.compile("^([A-Za-z]+_[A-Za-z]+\\d*)");

    /** 유닛 키의 뒤 꾸밈 떼기: DA_Seraphine19_Indie → DA_Seraphine19 */
    static String base(String k) { Matcher m = BASE.matcher(k == null ? "" : k); return m.find() ? m.group(1) : k; }

    /** 한 판의 덱 → 가장 많이 겹치는 앱 조합 (4개 이상 + 그 조합 유닛의 60% 이상), 없으면 null */
    static Data.Comp matchComp(Data d, JSONObject g) {
        Set<String> us = new HashSet<>();
        JSONArray a = g.optJSONArray("units");
        if (a != null) for (int i = 0; i < a.length(); i++) { JSONObject u = a.optJSONObject(i); if (u != null) us.add(base(u.optString("character_id"))); }
        Data.Comp best = null; int bo = 0; float br = 0;
        for (Data.Comp c : d.comps) {
            if (c.units == null || c.units.length == 0) continue;
            int o = 0;
            for (String u : c.units) if (us.contains(base(u))) o++;
            float r = o / (float) c.units.length;
            if (o > bo || (o == bo && r > br)) { best = c; bo = o; br = r; }
        }
        return best != null && bo >= 4 && br >= 0.6f ? best : null;
    }

    /** 조합별 묶음: [이름, 판 수, 등수 합, 메타 평균(없으면 -1)] — 판 수 많은 순, 「기타」 맨 끝 */
    static final class Row { String name; int n, sum; float meta = -1; float avg() { return sum / (float) n; } float diff() { return avg() - meta; } }

    static List<Row> tally(Data d, List<JSONObject> games) {
        Map<String, Row> m = new LinkedHashMap<>();
        Row other = null;
        for (JSONObject g : games) {
            Data.Comp c = matchComp(d, g);
            Row r;
            if (c == null) { if (other == null) { other = new Row(); other.name = "기타"; } r = other; }
            else { r = m.get(c.id); if (r == null) { r = new Row(); r.name = c.name; r.meta = c.avg; m.put(c.id, r); } }
            r.n++; r.sum += g.optInt("placement");
        }
        List<Row> l = new ArrayList<>(m.values());
        java.util.Collections.sort(l, (x, y) -> x.n != y.n ? y.n - x.n : Float.compare(x.diff(), y.diff()));
        if (other != null) l.add(other);
        return l;
    }

    /** 차이 → 판정: 메타보다 0.5 이상 좋으면 잘 맞음, 0.5 이상 나쁘면 피하기. 1판뿐이면 판정 안 함 */
    static String verdict(Row r) {
        if (r.meta < 0 || r.n < 2) return "";
        float d = r.diff();
        return d <= -0.5f ? "잘 맞음" : d >= 0.5f ? "피하기" : "보통";
    }

    static int verdictColor(String v) {
        switch (v) { case "잘 맞음": return Ui.GOOD; case "피하기": return Ui.BAD; case "보통": return Ui.AC; default: return Ui.TX3; }
    }
}
