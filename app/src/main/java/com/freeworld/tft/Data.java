package com.freeworld.tft;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** assets/data.json 을 한 번 읽어 가벼운 객체로 바꿔 둡니다. */
final class Data {
    static final class Unit { String api, name; int cost; String[] traits; }
    static final class Trait { String api, name; int[] bp, st; }
    static final class Item { String api, name; String[] cp; boolean emblem; }
    static final class Aug { String api, name, tier, rarity; }
    static final class Emb { String item, trait; float p, avg; int n; Stat[] holders; }
    static final class UnitInfo { float avg, pick; int n; String[] items; Build[] builds; }
    static final class ItemTier { String item, cat, tier; float avg, top4, win, f; int n; String[] units; }
    static final class AugTier { String aug, tier, rarity; String[] rounds, tags; }
    static final class CollabLv { int lv, n; float avg; String[] u; float[] f; }
    static final class Collab { String tier; String[] units; float avg, f; int n; int[] bpM; float[] bpAvg, bpF, bpTop4; Stat[] play; boolean[] playCollab; CollabLv[] lv; String name; }
    static final class Build { String[] items; float avg; int n; }
    static final class Early { String[] u; float avg, win; int n; }
    static final class Opt { String[] u; int[] t; String[] e = new String[0]; float avg; int n; }
    static final class ItemP { String item; float p, avg; }
    static final class Stat { String api; float p, avg; }
    static final class TraitStat { String trait; int[] lv, n; float[] avg; }
    static final class Pro { String title, by, notes; String[] tierLabel; String[][] tierAugs; }

    static final class Comp {
        String id, tier, name, lvl, diff, heroAug, code;
        String[] emblems, units, stars;
        String[] traitApi; int[] traitLv;
        boolean situ;
        float avg, pick, win, top4; int n, bn;
        float[] base;                                   // 기본 티어(플래티넘+) 통계: 평균, 선택률, 승률, 순방, 판수
        String baseTier;
        Map<String, float[]> rk = new HashMap<>();      // 다른 티어 통계
        Map<String, Build[]> builds = new LinkedHashMap<>();
        TreeMap<Integer, Early[]> early = new TreeMap<>();
        TreeMap<Integer, Opt[]> options = new TreeMap<>();
        int[] finalLv; float[] finalPct, finalAvg;
        int[] levelUpLv; String[] levelUpAt;
        TreeMap<Integer, Float> rerolls = new TreeMap<>();
        Map<String, int[]> pos = new HashMap<>();
        ItemP[] carousel, topItems;
        Stat[] unitStats;
        TraitStat[] traitStats;
        String[] counterId; float[] counterD;
        Pro[] pro;
        Stat[] alts; Emb[] embl;
        // 검색용
        Set<String> sUnits = new HashSet<>(), sTraits = new HashSet<>(), sItems = new HashSet<>();
        String sText = "";
    }

    String date = "", set = "", patch = "", rank = ""; int days; long games;
    LinkedHashMap<String, Long> ranks = new LinkedHashMap<>(); // 고를 수 있는 티어와 게임 수
    String appliedRank = "";
    // 이번 시즌 정보 (data.json 의 season): 세트 번호와 시즌 전용 기능 목록 (예: "collab")
    int seasonSet;
    final Set<String> seasonFeatures = new HashSet<>();
    boolean hasFeature(String f) { return seasonFeatures.contains(f); }

    /** 조합 통계를 고른 티어 것으로 바꿈 (없는 조합은 기본 통계) */
    void applyRank(String r) {
        if (r == null || r.isEmpty() || !ranks.containsKey(r)) r = rank;
        if (r.equals(appliedRank)) return;
        appliedRank = r;
        boolean isBase = r.equals(rank);
        for (Comp c : comps) {
            float[] x = isBase ? null : c.rk.get(r);
            if (x == null) x = c.base;
            c.avg = x[0]; c.pick = x[1]; c.win = x[2]; c.top4 = x[3]; c.n = (int) x[4];
            c.tier = isBase || !c.rk.containsKey(r) ? c.baseTier : tierOf(c.avg);
        }
    }

    static String tierOf(float avg) { return avg < 4.25f ? "S" : avg < 4.5f ? "A" : avg < 4.75f ? "B" : avg < 5f ? "C" : "D"; }

    static String rankName(String r) {
        switch (r) {
            case "ALL": return "전체";
            case "PLATINUM+": return "플래티넘+";
            case "EMERALD+": return "에메랄드+";
            case "DIAMOND+": return "다이아+";
            case "MASTER+": return "마스터+";
            default: return r;
        }
    }
    final Map<String, Unit> units = new HashMap<>();
    final Map<String, Trait> traits = new HashMap<>();
    final Map<String, Item> items = new HashMap<>();
    final Map<String, Aug> augs = new HashMap<>();
    final List<Comp> comps = new ArrayList<>();
    final Map<String, Comp> byId = new HashMap<>();
    final List<Collab> collabs = new ArrayList<>();
    final List<ItemTier> itemTiers = new ArrayList<>();
    final List<AugTier> augTiers = new ArrayList<>();
    final Map<String, UnitInfo> unitInfo = new HashMap<>();

    private static Data instance;

    static synchronized Data get(Context c) {
        if (instance == null) {
            try { instance = load(c); } catch (Exception e) { instance = new Data(); }
        }
        return instance;
    }

    static boolean loaded() { return instance != null; }

    /** 새 데이터를 받은 뒤 다음에 패널을 열 때 다시 읽게 함 */
    static synchronized void reset() { instance = null; }

    private static String[] strs(JSONArray a) {
        if (a == null) return new String[0];
        String[] r = new String[a.length()];
        for (int i = 0; i < r.length; i++) r[i] = a.optString(i);
        return r;
    }

    private static int[] ints(JSONArray a) {
        if (a == null) return new int[0];
        int[] r = new int[a.length()];
        for (int i = 0; i < r.length; i++) r[i] = a.optInt(i);
        return r;
    }

    private static ItemP[] itemPs(JSONArray a) {
        if (a == null) return new ItemP[0];
        ItemP[] r = new ItemP[a.length()];
        for (int i = 0; i < r.length; i++) {
            JSONObject o = a.optJSONObject(i);
            ItemP p = new ItemP(); p.item = o.optString("i"); p.p = (float) o.optDouble("p", 0); p.avg = (float) o.optDouble("avg", 0);
            r[i] = p;
        }
        return r;
    }

    private static Data load(Context c) throws Exception {
        // 내려받은 최신 데이터가 있으면 그것을, 없으면 앱에 들어 있는 기본 데이터를 씀
        InputStream in = Updater.useDownloaded(c) ? new java.io.FileInputStream(Updater.dataFile(c)) : c.getAssets().open("data.json");
        ByteArrayOutputStream bo = new ByteArrayOutputStream(1 << 20);
        byte[] buf = new byte[1 << 16];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        JSONObject root = new JSONObject(new String(bo.toByteArray(), StandardCharsets.UTF_8));
        bo = null;
        Data d = new Data();

        JSONObject meta = root.getJSONObject("meta");
        d.date = meta.optString("date"); d.set = meta.optString("set"); d.patch = meta.optString("patch");
        d.rank = meta.optString("rank"); d.days = meta.optInt("days"); d.games = meta.optLong("games");
        d.appliedRank = d.rank;
        JSONObject rks = meta.optJSONObject("ranks");
        // 보기 좋은 순서: 전체 → 플래티넘+ → 다이아+ → 마스터+
        for (String r : new String[]{"PLATINUM+", "EMERALD+", "DIAMOND+", "MASTER+"}) // '전체'(모든 티어)는 쓰지 않음
            if (rks != null && rks.has(r)) d.ranks.put(r, rks.optLong(r));
        if (!d.ranks.containsKey(d.rank)) d.ranks.put(d.rank, d.games);
        JSONObject season = root.optJSONObject("season");
        if (season != null) {
            d.seasonSet = season.optInt("set");
            d.seasonFeatures.addAll(Arrays.asList(strs(season.optJSONArray("features"))));
        } else if (root.has("collab")) d.seasonFeatures.add("collab"); // 시즌 정보가 없던 옛 데이터: 콜라보 칸이 있으면 그대로 보임

        JSONObject u = root.getJSONObject("units");
        for (Iterator<String> it = u.keys(); it.hasNext(); ) {
            String k = it.next(); JSONObject o = u.getJSONObject(k);
            Unit x = new Unit(); x.api = k; x.name = o.optString("n"); x.cost = o.optInt("c"); x.traits = strs(o.optJSONArray("t"));
            d.units.put(k, x);
        }
        JSONObject t = root.getJSONObject("traits");
        for (Iterator<String> it = t.keys(); it.hasNext(); ) {
            String k = it.next(); JSONObject o = t.getJSONObject(k);
            Trait x = new Trait(); x.api = k; x.name = o.optString("n"); x.bp = ints(o.optJSONArray("bp")); x.st = ints(o.optJSONArray("st"));
            d.traits.put(k, x);
        }
        JSONObject im = root.getJSONObject("items");
        for (Iterator<String> it = im.keys(); it.hasNext(); ) {
            String k = it.next(); JSONObject o = im.getJSONObject(k);
            Item x = new Item(); x.api = k; x.name = o.optString("n"); x.cp = strs(o.optJSONArray("cp")); x.emblem = o.optInt("e") == 1;
            d.items.put(k, x);
        }
        JSONObject ag = root.getJSONObject("augs");
        for (Iterator<String> it = ag.keys(); it.hasNext(); ) {
            String k = it.next(); JSONObject o = ag.getJSONObject(k);
            Aug x = new Aug(); x.api = k; x.name = o.optString("n"); x.tier = o.optString("t"); x.rarity = o.optString("r");
            d.augs.put(k, x);
        }
        String[] uL = strs(root.optJSONArray("uL"));
        String[] tL = strs(root.optJSONArray("tL"));

        JSONArray cs = root.getJSONArray("comps");
        for (int i = 0; i < cs.length(); i++) {
            JSONObject o = cs.getJSONObject(i);
            Comp c2 = new Comp();
            c2.id = o.optString("id"); c2.tier = o.optString("tier"); c2.name = o.optString("name");
            c2.lvl = o.optString("lvl"); c2.diff = o.optString("diff"); c2.heroAug = o.isNull("heroAug") ? null : o.optString("heroAug");
            c2.code = o.optString("code"); c2.situ = o.optBoolean("situ");
            c2.avg = (float) o.optDouble("avg"); c2.pick = (float) o.optDouble("pick"); c2.win = (float) o.optDouble("win");
            c2.top4 = (float) o.optDouble("top4"); c2.n = o.optInt("n");
            c2.bn = Math.max(1, o.optInt("bn", c2.n)); // 빌드/아이템 통계의 기준 게임 수 (필터 없음)
            c2.emblems = strs(o.optJSONArray("emblems"));
            c2.units = strs(o.optJSONArray("units"));
            c2.stars = strs(o.optJSONArray("stars"));
            JSONArray tr = o.optJSONArray("traits");
            int tn = tr == null ? 0 : tr.length();
            c2.traitApi = new String[tn]; c2.traitLv = new int[tn];
            for (int j = 0; j < tn; j++) { JSONArray p = tr.getJSONArray(j); c2.traitApi[j] = p.optString(0); c2.traitLv[j] = p.optInt(1); }

            JSONObject b = o.optJSONObject("builds");
            if (b != null) for (Iterator<String> it = b.keys(); it.hasNext(); ) {
                String k = it.next(); JSONArray arr = b.getJSONArray(k);
                Build[] bs = new Build[arr.length()];
                for (int j = 0; j < bs.length; j++) {
                    JSONObject bo2 = arr.getJSONObject(j);
                    Build x = new Build(); x.items = strs(bo2.optJSONArray("i")); x.avg = (float) bo2.optDouble("avg"); x.n = bo2.optInt("n");
                    bs[j] = x;
                }
                c2.builds.put(k, bs);
            }
            JSONObject e = o.optJSONObject("early");
            if (e != null) for (Iterator<String> it = e.keys(); it.hasNext(); ) {
                String k = it.next(); JSONArray arr = e.getJSONArray(k);
                Early[] es = new Early[arr.length()];
                for (int j = 0; j < es.length; j++) {
                    JSONObject eo = arr.getJSONObject(j);
                    Early x = new Early(); x.u = strs(eo.optJSONArray("u")); x.avg = (float) eo.optDouble("avg"); x.win = (float) eo.optDouble("win"); x.n = eo.optInt("n");
                    es[j] = x;
                }
                c2.early.put(Integer.parseInt(k), es);
            }
            JSONObject op = o.optJSONObject("options");
            if (op != null) for (Iterator<String> it = op.keys(); it.hasNext(); ) {
                String k = it.next(); JSONArray arr = op.getJSONArray(k);
                Opt[] os = new Opt[arr.length()];
                for (int j = 0; j < os.length; j++) {
                    JSONObject oo = arr.getJSONObject(j);
                    Opt x = new Opt();
                    int[] ui = ints(oo.optJSONArray("u"));
                    x.u = new String[ui.length];
                    for (int q = 0; q < ui.length; q++) x.u[q] = ui[q] < uL.length ? uL[ui[q]] : "";
                    int[] ti = ints(oo.optJSONArray("t"));
                    x.t = ti; // (특성 번호*10 + 단계), tL 로 해석
                    int[] ei = ints(oo.optJSONArray("e"));
                    x.e = new String[ei.length];
                    for (int q = 0; q < ei.length; q++) x.e[q] = ei[q] < tL.length ? tL[ei[q]] : "";
                    x.avg = (float) oo.optDouble("avg"); x.n = oo.optInt("n");
                    os[j] = x;
                }
                c2.options.put(Integer.parseInt(k), os);
            }
            JSONArray fl = o.optJSONArray("finalLevels");
            int fn = fl == null ? 0 : fl.length();
            c2.finalLv = new int[fn]; c2.finalPct = new float[fn]; c2.finalAvg = new float[fn];
            for (int j = 0; j < fn; j++) { JSONObject f = fl.getJSONObject(j); c2.finalLv[j] = f.optInt("lv"); c2.finalPct[j] = (float) f.optDouble("pct"); c2.finalAvg[j] = (float) f.optDouble("avg"); }
            JSONArray lu = o.optJSONArray("levelUp");
            int ln = lu == null ? 0 : lu.length();
            c2.levelUpLv = new int[ln]; c2.levelUpAt = new String[ln];
            for (int j = 0; j < ln; j++) { JSONObject f = lu.getJSONObject(j); c2.levelUpLv[j] = f.optInt("lv"); c2.levelUpAt[j] = f.optString("at"); }
            JSONObject rr = o.optJSONObject("rerolls");
            if (rr != null) for (Iterator<String> it = rr.keys(); it.hasNext(); ) { String k = it.next(); c2.rerolls.put(Integer.parseInt(k), (float) rr.optDouble(k)); }
            JSONObject ps = o.optJSONObject("pos");
            if (ps != null) for (Iterator<String> it = ps.keys(); it.hasNext(); ) { String k = it.next(); c2.pos.put(k, ints(ps.getJSONArray(k))); }
            c2.carousel = itemPs(o.optJSONArray("carousel"));
            c2.topItems = itemPs(o.optJSONArray("topItems"));
            JSONArray us = o.optJSONArray("unitStats");
            c2.unitStats = new Stat[us == null ? 0 : us.length()];
            for (int j = 0; j < c2.unitStats.length; j++) { JSONObject f = us.getJSONObject(j); Stat s = new Stat(); s.api = f.optString("u"); s.p = (float) f.optDouble("p"); s.avg = (float) f.optDouble("avg"); c2.unitStats[j] = s; }
            JSONArray ts = o.optJSONArray("traitStats");
            c2.traitStats = new TraitStat[ts == null ? 0 : ts.length()];
            for (int j = 0; j < c2.traitStats.length; j++) {
                JSONObject f = ts.getJSONObject(j); TraitStat s = new TraitStat(); s.trait = f.optString("t");
                JSONArray lv = f.optJSONArray("lv"); int m = lv == null ? 0 : lv.length();
                s.lv = new int[m]; s.n = new int[m]; s.avg = new float[m];
                for (int q = 0; q < m; q++) { JSONObject l = lv.getJSONObject(q); s.lv[q] = l.optInt("l"); s.n[q] = l.optInt("n"); s.avg[q] = (float) l.optDouble("avg"); }
                c2.traitStats[j] = s;
            }
            JSONArray co = o.optJSONArray("counters");
            int cn = co == null ? 0 : co.length();
            c2.counterId = new String[cn]; c2.counterD = new float[cn];
            for (int j = 0; j < cn; j++) { JSONObject f = co.getJSONObject(j); c2.counterId[j] = f.optString("id"); c2.counterD[j] = (float) f.optDouble("d"); }
            JSONArray pr = o.optJSONArray("pro");
            c2.pro = new Pro[pr == null ? 0 : pr.length()];
            for (int j = 0; j < c2.pro.length; j++) {
                JSONObject f = pr.getJSONObject(j); Pro p = new Pro();
                p.title = f.optString("title"); p.by = f.optString("by"); p.notes = f.optString("notes");
                JSONArray tiers = f.optJSONArray("tiers");
                int tn2 = tiers == null ? 0 : tiers.length();
                p.tierLabel = new String[tn2]; p.tierAugs = new String[tn2][];
                for (int q = 0; q < tn2; q++) { JSONObject t2 = tiers.getJSONObject(q); p.tierLabel[q] = t2.optString("l"); p.tierAugs[q] = strs(t2.optJSONArray("a")); }
                c2.pro[j] = p;
            }
            c2.alts = stats(o.optJSONArray("alts"));
            JSONArray em = o.optJSONArray("embl");
            c2.embl = new Emb[em == null ? 0 : em.length()];
            for (int j = 0; j < c2.embl.length; j++) {
                JSONObject f = em.getJSONObject(j); Emb x = new Emb();
                x.item = f.optString("i"); x.trait = f.isNull("t") ? null : f.optString("t", null); x.p = (float) f.optDouble("p"); x.avg = (float) f.optDouble("avg"); x.n = f.optInt("n");
                x.holders = stats(f.optJSONArray("u"));
                c2.embl[j] = x;
            }
            d.index(c2, tL);
            c2.base = new float[]{c2.avg, c2.pick, c2.win, c2.top4, c2.n};
            c2.baseTier = c2.tier;
            JSONObject rk = o.optJSONObject("rk");
            if (rk != null) for (java.util.Iterator<String> it = rk.keys(); it.hasNext(); ) {
                String r = it.next(); JSONArray a = rk.optJSONArray(r);
                if (a != null && a.length() >= 5) c2.rk.put(r, new float[]{(float) a.optDouble(0), (float) a.optDouble(1), (float) a.optDouble(2), (float) a.optDouble(3), (float) a.optDouble(4)});
            }
            d.comps.add(c2);
            d.byId.put(c2.id, c2);
        }
        d.traitList = tL;
        JSONObject ui2 = root.optJSONObject("unitInfo");
        if (ui2 != null) for (Iterator<String> it = ui2.keys(); it.hasNext(); ) {
            String k = it.next(); JSONObject o = ui2.getJSONObject(k); UnitInfo x = new UnitInfo();
            x.avg = (float) o.optDouble("avg"); x.pick = (float) o.optDouble("pick"); x.n = o.optInt("n");
            x.items = strs(o.optJSONArray("items"));
            JSONArray bs = o.optJSONArray("builds"); int bn = bs == null ? 0 : bs.length();
            x.builds = new Build[bn];
            for (int j = 0; j < bn; j++) { JSONObject b = bs.getJSONObject(j); Build bd = new Build(); bd.items = strs(b.optJSONArray("i")); bd.avg = (float) b.optDouble("avg"); bd.n = b.optInt("n"); x.builds[j] = bd; }
            d.unitInfo.put(k, x);
        }
        JSONArray it2 = root.optJSONArray("itemTier");
        for (int i = 0; it2 != null && i < it2.length(); i++) {
            JSONObject o = it2.getJSONObject(i); ItemTier x = new ItemTier();
            x.item = o.optString("i"); x.cat = o.optString("c"); x.tier = o.optString("t");
            x.avg = (float) o.optDouble("avg"); x.top4 = (float) o.optDouble("top4"); x.win = (float) o.optDouble("win");
            x.f = (float) o.optDouble("f"); x.n = o.optInt("n"); x.units = strs(o.optJSONArray("u"));
            d.itemTiers.add(x);
        }
        JSONArray at2 = root.optJSONArray("augTier");
        for (int i = 0; at2 != null && i < at2.length(); i++) {
            JSONObject o = at2.getJSONObject(i); AugTier x = new AugTier();
            x.aug = o.optString("a"); x.tier = o.optString("t"); x.rarity = o.optString("r");
            x.rounds = strs(o.optJSONArray("rd")); x.tags = strs(o.optJSONArray("g"));
            d.augTiers.add(x);
        }
        JSONArray cl = root.optJSONArray("collab");
        for (int i = 0; cl != null && i < cl.length(); i++) {
            JSONObject o = cl.getJSONObject(i);
            Collab cb = new Collab();
            cb.tier = o.optString("tier"); cb.units = strs(o.optJSONArray("u"));
            cb.avg = (float) o.optDouble("avg"); cb.f = (float) o.optDouble("f"); cb.n = o.optInt("n");
            JSONArray bp = o.optJSONArray("bp"); int bn = bp == null ? 0 : bp.length();
            cb.bpM = new int[bn]; cb.bpAvg = new float[bn]; cb.bpF = new float[bn]; cb.bpTop4 = new float[bn];
            for (int j = 0; j < bn; j++) { JSONObject b = bp.getJSONObject(j); cb.bpM[j] = b.optInt("m"); cb.bpAvg[j] = (float) b.optDouble("avg"); cb.bpF[j] = (float) b.optDouble("f"); cb.bpTop4[j] = (float) b.optDouble("top4"); }
            JSONArray pl = o.optJSONArray("play"); int pn = pl == null ? 0 : pl.length();
            cb.play = new Stat[pn]; cb.playCollab = new boolean[pn];
            for (int j = 0; j < pn; j++) { JSONObject p = pl.getJSONObject(j); Stat s = new Stat(); s.api = p.optString("u"); s.p = (float) p.optDouble("f"); s.avg = (float) p.optDouble("avg"); cb.play[j] = s; cb.playCollab[j] = p.optInt("c") == 1; }
            JSONArray lv = o.optJSONArray("lv"); int ln2 = lv == null ? 0 : lv.length();
            cb.lv = new CollabLv[ln2];
            for (int j = 0; j < ln2; j++) {
                JSONObject l = lv.getJSONObject(j); CollabLv x = new CollabLv();
                x.lv = l.optInt("l"); x.n = l.optInt("n"); x.avg = (float) l.optDouble("avg");
                JSONArray b = l.optJSONArray("b"); int m = b == null ? 0 : b.length();
                x.u = new String[m]; x.f = new float[m];
                for (int q = 0; q < m; q++) { x.u[q] = b.getJSONObject(q).optString("u"); x.f[q] = (float) b.getJSONObject(q).optDouble("f"); }
                cb.lv[j] = x;
            }
            StringBuilder nm = new StringBuilder();
            for (String u2 : cb.units) { Unit un = d.units.get(u2); if (un != null) nm.append(nm.length() > 0 ? " · " : "").append(un.name); }
            cb.name = nm.toString();
            d.collabs.add(cb);
        }
        return d;
    }

    String[] traitList = new String[0];

    private static Stat[] stats(JSONArray a) {
        Stat[] r = new Stat[a == null ? 0 : a.length()];
        for (int j = 0; j < r.length; j++) { JSONObject f = a.optJSONObject(j); Stat s = new Stat(); s.api = f.optString("u"); s.p = (float) f.optDouble("p"); s.avg = (float) f.optDouble("avg"); r[j] = s; }
        return r;
    }

    /** 옵션의 특성 번호를 (특성, 단계)로 풀어 "5 비치 팝, 4 전쟁기계" 형태로 만듭니다. */
    String optTraits(Opt o) {
        List<int[]> lst = new ArrayList<>();
        for (int v : o.t) {
            int ti = v / 10, lv = v % 10;
            if (ti >= traitList.length) continue;
            Trait t = traits.get(traitList[ti]);
            if (t == null || lv < 1 || lv > t.bp.length) continue;
            if (t.bp[lv - 1] <= 1) continue; // 고유 특성(1명) 제외
            lst.add(new int[]{ti, lv, t.st[lv - 1], t.bp[lv - 1]});
        }
        Collections.sort(lst, (a, b) -> b[2] != a[2] ? b[2] - a[2] : b[3] - a[3]);
        StringBuilder sb = new StringBuilder();
        for (int[] x : lst) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(x[3]).append(' ').append(traits.get(traitList[x[0]]).name);
        }
        return sb.toString();
    }

    private void index(Comp c, String[] tL) {
        StringBuilder sb = new StringBuilder(c.name);
        for (String u : c.units) { c.sUnits.add(u); Unit x = units.get(u); if (x != null) sb.append(' ').append(x.name); }
        for (String u : c.builds.keySet()) c.sUnits.add(u);
        for (Build[] bs : c.builds.values()) for (Build b : bs) c.sItems.addAll(Arrays.asList(b.items));
        for (ItemP p : c.topItems) c.sItems.add(p.item);
        c.sItems.addAll(Arrays.asList(c.emblems));
        for (String t : c.traitApi) { c.sTraits.add(t); Trait x = traits.get(t); if (x != null) sb.append(' ').append(x.name); }
        c.sText = sb.toString();
    }
}
