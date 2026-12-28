package com.freeworld.tft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 내 아이템으로 덱 추천: 가진 완성 아이템·재료로 조합(조합 탭의 추천 조합) 하나하나에 점수를 매김. 게임 지식 없이 자료만 씀.
 *  - 캐리 = ValueUp.carries (조합 자료에서 가장 많이 쓴 아이템 묶음이 3개인 유닛).
 *  - 핵심 아이템 = 캐리 챔피언별로 아이템 상세 「챔피언별 성적」(itemUnits) 자료에서 판정. 찬란한 아이템은 원래 아이템에 더해 셈.
 *      장착률 = 그 챔피언이 그 아이템을 든 판 ÷ 그 챔피언이 아이템을 하나 이상 든 판 (UnitInfo.niN 1~3개, 없으면 전체 판).
 *      핵심 = 장착률 60% 이상(거의 늘 담) 또는 장착률 30% 이상이면서 들었을 때 평균 등수가 0.5등 이상 좋음(delta ≤ -0.5).
 *      챔피언별 성적이 없는 옛 데이터: 이 조합의 그 챔피언 아이템 묶음(builds) 중 80% 이상에 들어간 아이템.
 *  - 가진 아이템(완성)이 핵심이면 크게 가산, 이 조합 유닛들이 쓰는 아이템(builds·그 캐리 장착률 25% 이상)이면 가산.
 *  - 재료: 없는 핵심 아이템을 먼저 만들고(재료 조합표 = Item.cp), 남는 재료로 이 조합이 쓰는 다른 아이템을 만듦.
 *  - 핵심 아이템을 가진 것·재료로도 못 만들면 감점 + 「○○ 없음 — 이 덱에 중요」.
 *    주 캐리(조합 이름에 이름이 들어간 캐리, 없으면 아이템 묶음 판 수가 가장 많은 캐리)의 핵심은 -4, 다른 캐리(탱커 등)는 -1.5.
 *  - 덱 자체 성적: 평균 등수 4.5 기준 0.1등당 0.3점 (±1.5) — 아이템이 맞아도 약한 덱이 맨 위로 오지 않게.
 *  - 가진 아이템인데 이 조합 최종 아이템에 드문 것 = 「초반용」 (빌드업 때 일단 만들어 쓰는 경우) — 감점하지 않음.
 *    (앱 자료에 초반 아이템 통계가 없어 최종 자료로만 판정)
 */
final class ItemFit {
    static final float CORE_F = 0.6f, CORE_F2 = 0.3f, CORE_D = -0.5f, FIT_F = 0.25f, BUILD_P = 0.8f;

    /** 캐리 한 명의 핵심 아이템 한 개 */
    static final class Core { String unit, item; float f, delta; boolean byDelta, main; }

    static final class Res {
        Data.Comp c;
        float score;
        final List<String> have = new ArrayList<>();       // 맞는 가진 완성 아이템
        final List<String> made = new ArrayList<>();       // 재료로 만들 수 있는 아이템 (이 덱에 맞는 것)
        final List<Core> missing = new ArrayList<>();      // 없는 핵심 (재료로도 못 만듦)
        final List<String> early = new ArrayList<>();      // 이 덱 최종 아이템엔 드문 가진 아이템 (초반용)
        final Set<String> coreHit = new HashSet<>();       // 가진·만든 것 중 핵심
        int matched() { return have.size() + made.size(); }
    }

    // ---- 자료 표 (데이터마다 한 번) ----
    private static Data forD;
    /** 챔피언 → (완성 아이템 → {장착 판 수, delta}) */
    private static final Map<String, Map<String, float[]>> per = new HashMap<>();
    private static final Map<String, List<Core>> coreCache = new HashMap<>();

    /** 찬란한 아이템 → 원래 아이템 (이름이 「찬란한 + 원래 이름」) */
    static Map<String, String> radiantBase(Data d) {
        Map<String, String> byName = new HashMap<>(), r = new HashMap<>();
        for (Data.Item it : d.items.values()) if (it.name != null) byName.put(it.name, it.api);
        for (Data.Item it : d.items.values()) {
            if (it.name == null || !it.name.startsWith("찬란한 ")) continue;
            String b = byName.get(it.name.substring(4));
            if (b != null) r.put(it.api, b);
        }
        return r;
    }

    /** 재료 두 개로 만드는 완성 아이템 (상징 제외) */
    static boolean crafted(Data d, String api) {
        Data.Item it = d.items.get(api);
        return it != null && !it.emblem && it.cp != null && it.cp.length == 2;
    }

    private static void index(Data d) {
        if (forD == d) return;
        forD = d;
        per.clear(); coreCache.clear();
        Map<String, String> rb = radiantBase(d);
        for (Map.Entry<String, Data.ItemUnit[]> e : d.itemUnits.entrySet()) {
            String it = e.getKey(), b = rb.containsKey(it) ? rb.get(it) : it;
            if (!crafted(d, b)) continue;
            for (Data.ItemUnit x : e.getValue()) {
                Map<String, float[]> m = per.get(x.unit);
                if (m == null) per.put(x.unit, m = new HashMap<>());
                float[] v = m.get(b);
                if (v == null) m.put(b, v = new float[]{0, Float.NaN});
                v[0] += x.n;
                if (b.equals(it)) v[1] = x.delta; // 등수 차이는 원래 아이템 것
            }
        }
    }

    /** 그 챔피언이 아이템을 하나 이상 든 판 수 */
    private static float holders(Data d, String u) {
        Data.UnitInfo ui = d.unitInfo.get(u);
        if (ui == null) return 0;
        if (ui.niN != null && ui.niN.length == 4) { float h = ui.niN[1] + ui.niN[2] + ui.niN[3]; if (h > 0) return h; }
        return ui.n;
    }

    /** 장착률 (0~1, 같은 아이템 두 개면 1을 넘을 수 있어 1로 자름). 자료 없으면 -1 */
    static float freq(Data d, String u, String item) {
        index(d);
        Map<String, float[]> m = per.get(u);
        float h = holders(d, u);
        if (m == null || h <= 0) return -1;
        float[] v = m.get(item);
        return v == null ? 0 : Math.min(1f, v[0] / h);
    }

    /** 캐리 u 의 핵심 아이템 (장착률 높은 순). c 는 챔피언별 성적이 없을 때 쓰는 조합 */
    static List<Core> cores(Data d, Data.Comp c, String u) {
        index(d);
        Map<String, float[]> m = per.get(u);
        float h = holders(d, u);
        if (m != null && h > 0) {
            List<Core> r = coreCache.get(u);
            if (r != null) return r;
            r = new ArrayList<>();
            for (Map.Entry<String, float[]> e : m.entrySet()) {
                float f = Math.min(1f, e.getValue()[0] / h), dl = e.getValue()[1];
                boolean byF = f >= CORE_F, byD = f >= CORE_F2 && !Float.isNaN(dl) && dl <= CORE_D;
                if (!byF && !byD) continue;
                Core k = new Core(); k.unit = u; k.item = e.getKey(); k.f = f; k.delta = dl; k.byDelta = !byF;
                r.add(k);
            }
            Collections.sort(r, (a, b) -> Float.compare(b.f, a.f));
            coreCache.put(u, r);
            return r;
        }
        // 옛 데이터: 이 조합의 그 유닛 아이템 묶음
        List<Core> r = new ArrayList<>();
        Data.Build[] bs = c.builds.get(u);
        if (bs == null || bs.length == 0) return r;
        float tot = 0;
        Map<String, Float> cnt = new LinkedHashMap<>();
        for (Data.Build b : bs) {
            tot += b.n;
            for (String it : new HashSet<>(java.util.Arrays.asList(b.items))) cnt.put(it, (cnt.containsKey(it) ? cnt.get(it) : 0) + b.n);
        }
        for (Map.Entry<String, Float> e : cnt.entrySet()) {
            float f = tot > 0 ? e.getValue() / tot : 0;
            if (f < BUILD_P || !crafted(d, e.getKey())) continue;
            Core k = new Core(); k.unit = u; k.item = e.getKey(); k.f = f; k.delta = Float.NaN;
            r.add(k);
        }
        Collections.sort(r, (a, b) -> Float.compare(b.f, a.f));
        return r;
    }

    /**
     * 이 조합이 쓰는 아이템과 무게 (0~1): 조합 유닛의 아이템 묶음(게임 3% 이상)에 들어간 비율(조합 판 수 기준),
     * 캐리는 그 캐리 장착률(25% 이상)도 같이 봄
     */
    static Map<String, Float> wanted(Data d, Data.Comp c, Set<String> carries) {
        Map<String, Float> w = new HashMap<>();
        for (String u : c.units) {
            Data.Build[] bs = c.builds.get(u);
            if (bs == null) continue;
            Map<String, Float> one = new HashMap<>();
            for (Data.Build b : bs) {
                if (b.n < c.bn * 0.03f) continue;
                for (String it : new HashSet<>(java.util.Arrays.asList(b.items))) {
                    if (!crafted(d, it)) continue;
                    one.put(it, (one.containsKey(it) ? one.get(it) : 0) + b.n / (float) c.bn);
                }
            }
            for (Map.Entry<String, Float> e : one.entrySet()) put(w, e.getKey(), Math.min(1f, e.getValue()));
        }
        index(d);
        for (String u : carries) {
            Map<String, float[]> m = per.get(u);
            if (m == null) continue;
            for (String it : m.keySet()) { float f = freq(d, u, it); if (f >= FIT_F) put(w, it, f); }
        }
        return w;
    }

    private static void put(Map<String, Float> w, String k, float v) { Float o = w.get(k); if (o == null || v > o) w.put(k, v); }

    /**
     * owned = 가진 완성 아이템, comps = 가진 재료 → 개수
     */
    static synchronized Res compute(Data d, Data.Comp c, List<String> owned, Map<String, Integer> comps) {
        Res r = new Res();
        r.c = c;
        Set<String> carries = ValueUp.carries(d, c);
        Set<String> mains = mains(d, c, carries);
        // 핵심: 캐리마다, 장착률 높은 순 (주 캐리 표시는 복사본에 — 같은 챔피언 핵심 목록은 조합끼리 같이 씀)
        List<Core> cores = new ArrayList<>();
        for (String u : carries) for (Core k0 : cores(d, c, u)) {
            Core k = new Core(); k.unit = k0.unit; k.item = k0.item; k.f = k0.f; k.delta = k0.delta; k.byDelta = k0.byDelta;
            k.main = mains.contains(u);
            cores.add(k);
        }
        Collections.sort(cores, (a, b) -> Float.compare(b.f, a.f));
        Map<String, Float> want = wanted(d, c, carries);
        List<String> left = new ArrayList<>(owned);
        Map<String, Integer> parts = new HashMap<>(comps);
        float s = 0;
        // 1) 가진 완성 아이템으로 핵심 채우기
        List<Core> unmet = new ArrayList<>();
        for (Core k : cores) {
            if (left.remove(k.item)) { r.have.add(k.item); r.coreHit.add(k.item); s += 3; }
            else unmet.add(k);
        }
        // 2) 재료로 핵심 만들기
        List<Core> miss = new ArrayList<>();
        for (Core k : unmet) {
            if (make(d, k.item, parts)) { r.made.add(k.item); r.coreHit.add(k.item); s += 2.5f; }
            else miss.add(k);
        }
        // 3) 남은 가진 아이템: 이 조합이 쓰면 맞음, 아니면 초반용
        for (String it : left) {
            Float w = want.get(it);
            if (w != null) { r.have.add(it); s += 1 + w; }
            else r.early.add(it);
        }
        // 4) 남은 재료로 이 조합이 쓰는 다른 아이템 (무게 큰 순)
        List<Map.Entry<String, Float>> ws = new ArrayList<>(want.entrySet());
        Collections.sort(ws, (a, b) -> { int x = Float.compare(b.getValue(), a.getValue()); return x != 0 ? x : a.getKey().compareTo(b.getKey()); });
        for (Map.Entry<String, Float> e : ws) {
            if (r.have.contains(e.getKey()) || r.made.contains(e.getKey())) continue;
            if (make(d, e.getKey(), parts)) { r.made.add(e.getKey()); s += 0.5f + 0.5f * e.getValue(); }
        }
        // 5) 없는 핵심: 크게 감점 (아이템을 하나라도 골랐을 때만 부름)
        for (Core k : miss) { r.missing.add(k); s -= k.main ? 4 : 1.5f; }
        Collections.sort(r.missing, (a, b) -> a.main != b.main ? (a.main ? -1 : 1) : Float.compare(b.f, a.f));
        s += Math.max(-1.5f, Math.min(1.5f, 3 * (4.5f - c.avg)));
        r.score = s;
        return r;
    }

    /** 주 캐리: 조합 이름에 이름이 들어간 캐리. 없으면 가장 많이 쓴 아이템 묶음 판 수가 가장 큰 캐리 */
    static Set<String> mains(Data d, Data.Comp c, Set<String> carries) {
        Set<String> r = new HashSet<>();
        String nm = c.name == null ? "" : c.name;
        for (String u : carries) { Data.Unit du = d.units.get(u); if (du != null && du.name != null && !du.name.isEmpty() && nm.contains(du.name)) r.add(u); }
        if (r.isEmpty()) {
            String best = null; int bn = -1;
            for (String u : carries) { Data.Build[] bs = c.builds.get(u); int n = bs == null || bs.length == 0 ? 0 : bs[0].n; if (n > bn) { bn = n; best = u; } }
            if (best != null) r.add(best);
        }
        return r;
    }

    /** 재료 두 개가 있으면 쓰고 true */
    private static boolean make(Data d, String item, Map<String, Integer> parts) {
        Data.Item it = d.items.get(item);
        if (it == null || it.cp == null || it.cp.length != 2) return false;
        String a = it.cp[0], b = it.cp[1];
        int na = parts.containsKey(a) ? parts.get(a) : 0, nb = parts.containsKey(b) ? parts.get(b) : 0;
        if (a.equals(b) ? na < 2 : (na < 1 || nb < 1)) return false;
        parts.put(a, na - 1);
        parts.put(b, (parts.get(b)) - 1);
        return true;
    }

    /** 「베인 79% 장착」 / 「카이사 42% 장착 · 들면 0.68등 좋음」 */
    static String reason(Panel p, Core k) {
        String s = p.unitName(k.unit) + " " + Math.round(k.f * 100) + "% 장착";
        if (k.byDelta) s += " · 들면 " + String.format(Locale.ROOT, "%.2f", -k.delta) + "등 좋음";
        return s;
    }

    /** 추천 조합 한 개: 상징 밸류업(상징을 골랐을 때) + 아이템 점수(아이템을 골랐을 때) */
    static final class Fit {
        Data.Comp c;
        ValueUp.Res v;   // 상징 없으면 null
        ItemFit.Res it;  // 아이템 없으면 null
        float total;
    }

    /** 추천에서 뺄 적은 표본: 조합 판 수 가운데값에 대한 비율 */
    static final float MIN_N_FRAC = 0.25f;

    /** 상징 덱 순위에서: 고른 상징의 특성이 이 덱 자체(상징 빼고)에서 이미 켜져 있으면 1개당 — 그 특성 덱을 「아예 하는」 쪽이 자연스러움(12-22 사용자: 하이퍼팝·신속타격대 상징이면 하이퍼팝 덱) */
    static final float NATURAL = 8f;
    /** 덱 티어 가산 S·A·B·C (D 는 추천에서 뺌) — 억지로 상징을 다 쓰는 약한 덱보다 좋은 덱이 먼저 */
    static final float[] TIER_BONUS = {6f, 4f, 2f, 0f};

    /** 상징만 골랐을 때 순위 점수 (상징을 모두 쓰지 않아도 됨 — 12-22 사용자: 「스타 제조기 하나는 버려도 된다」) */
    static float embRank(Data d, Fit f, List<String> es) {
        float s = f.v == null ? 0 : f.v.score;
        Data.Comp c = f.c;
        java.util.Set<String> on = new java.util.HashSet<>();
        if (c.traitApi != null && c.traitLv != null) for (int i = 0; i < c.traitApi.length && i < c.traitLv.length; i++) if (c.traitLv[i] > 0) on.add(c.traitApi[i]);
        // 같은 상징 2개여도 한 번만 (12-28 사용자: ×2 로 고르면 두 번 더해져 순서가 틀어졌음)
        for (String e : new java.util.LinkedHashSet<>(es)) { String t = BuilderFeature.emblemTrait(d, e); if (t != null && on.contains(t)) s += NATURAL; }
        int ti = c.tier == null ? -1 : "SABC".indexOf(c.tier);
        if (ti >= 0) s += TIER_BONUS[ti];
        return s;
    }

    /** 고른 상징·아이템에 맞는 조합 (자료가 바뀌거나 고른 것이 바뀌면 다시 계산) */
    static List<Fit> fits(Data d, List<String> es, List<String> owned, Map<String, Integer> parts) { return fits(d, es, owned, parts, null); }

    /**
     * stop: 계산 도중 그만둘지 (상징 덱에서 상징을 연달아 누르면 앞 계산은 조합 하나 끝날 때마다 물어보고 그만둠 → null).
     * 예전엔 앞 계산이 끝까지 돌아 ValueUp.compute·compute(둘 다 synchronized)에 줄을 세움 (12-28 사용자)
     */
    static List<Fit> fits(Data d, List<String> es, List<String> owned, Map<String, Integer> parts, java.util.function.BooleanSupplier stop) {
        List<Fit> rs = new ArrayList<>();
        boolean hasItems = !owned.isEmpty() || !parts.isEmpty();
        // 추천할 만한 덱만 (12-22 사용자: 판이 너무 적거나 D 티어인 덱을 소개하는 건 이상함)
        //  - D 티어 뺌 · 판 수가 조합 판 수 가운데값의 MIN_N_FRAC 보다 적으면 뺌 (랭크를 바꿔도 같은 기준이 되게 비율로)
        List<Integer> ns = new ArrayList<>();
        for (Data.Comp c : d.comps) ns.add(c.n);
        Collections.sort(ns);
        int minN = ns.isEmpty() ? 0 : Math.round(ns.get(ns.size() / 2) * MIN_N_FRAC);
        for (Data.Comp c : d.comps) {
            if (stop != null && stop.getAsBoolean()) return null; // 그새 또 고름 (12-28 사용자)
            if ("D".equals(c.tier) || c.n < minN) continue;
            Fit f = new Fit();
            f.c = c;
            if (!es.isEmpty()) f.v = ValueUp.compute(d, c, es);
            if (hasItems) f.it = ItemFit.compute(d, c, owned, parts);
            boolean ok = (f.v != null && (f.v.used > 0 || f.v.usedDown > 0)) || (f.it != null && f.it.matched() > 0);
            if (!ok) continue;
            // 상징 몫 = ValueUp 점수 (살린 상징 ×10 + 단계 가치 ×2, 「시너지 바꿈 · 코스트 ↓」로만 얻는 몫은 ValueUp.W.DOWN 배)
            f.total = (f.v == null ? 0 : f.v.score) + (f.it == null ? 0 : f.it.score);
            rs.add(f);
        }
        String tiers = "SABCD";
        Collections.sort(rs, (a, b) -> {
            if (!hasItems) { // 상징만: 상징 점수 + 그 상징 특성을 원래 쓰는 덱 + 덱 티어 (상징을 다 쓰는 덱이 늘 먼저는 아님)
                float sa = embRank(d, a, es), sb = embRank(d, b, es);
                if (Math.abs(sa - sb) > 1e-4f) return Float.compare(sb, sa);
            } else if (Math.abs(a.total - b.total) > 1e-4f) return Float.compare(b.total, a.total);
            int ta = a.c.tier == null ? 9 : tiers.indexOf(a.c.tier), tb = b.c.tier == null ? 9 : tiers.indexOf(b.c.tier);
            if (ta < 0) ta = 9; if (tb < 0) tb = 9;
            if (ta != tb) return ta - tb;
            return Float.compare(a.c.avg, b.c.avg);
        });
        return rs;
    }
}
