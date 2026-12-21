package com.freeworld.tft;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 상징 밸류업: 조합 하나에 고른 상징을 달았을 때, 특성 단계를 하나도 안 떨어뜨리고 약한 자리를 더 좋은 챔피언으로 바꾸는 제안.
 * 게임 지식 없이 자료만 씀:
 *  - 특성 수 = 조합 유닛 + 상징(그 특성 +1). K/DA 는 별 합 (조합 stars = 3성, 나머지 2성, 상징 +2 — 스미치 계산과 같음).
 *    단계 = BuilderFeature.level. 1명 단계(고유 특성·1 하트스틸 등)는 기존 특성 칩처럼 셈에서 뺌.
 *  - 캐리 = 조합 자료에서 가장 많이 쓴 아이템 묶음이 3개인 유닛(게임 3% 이상 — 조합 줄에 아이템 3개가 보이는 유닛). 절대 빼지 않음.
 *  - 계산한 단계가 조합 자료의 단계와 다른 특성(특수 조건 특성)을 가진 유닛도 빼지 않음.
 *  - 뺄 유닛 약함 = 코스트 낮음 + 이 조합에서의 평균 등수(unitStats) 나쁨.
 *  - 넣을 유닛 = 앱 유닛 목록(unitInfo)의 챔피언. 뺄 유닛보다 코스트가 낮아도 됨 (예: 펜타킬 5 → 7 로 4코 케일·1코 나르).
 *    코스트는 점수 가산으로만 반영 (같은 단계 이득이면 높은 코스트가 먼저).
 *    단 특성 단계가 하나도 안 오르는 바꿈(「특성 유지」)은 코스트·성적 점수가 실제로 나아질 때만.
 *    해금 유닛·7코스트가 뽑히면, 같은 자리에서 그 바꿈이 올리는 특성 단계를 똑같이 맞추는 바로 쓸 수 있는 유닛 중 가장 좋은 것을
 *    「먼저」 넣고 「해금되면 ○○」을 같이 보여 줌 (맞출 유닛이 없으면 해금 유닛 그대로).
 *    가산: 코스트, 평균 등수(이 조합 unitStats, 없으면 전체 unitInfo), 이 조합에서 쓰인 비율(= 캐리와 같이 쓰인 비율), 캐리와 특성 공유.
 *  - 상징 하나마다 한 자리. 「상징을 하나 더 살리거나(단계를 올리거나 단계를 지켜 줌) 상징 특성 단계를 올리는」 바꿈만 골라 차례로 적용.
 *  - 갈래: 상징 특성마다 「그 특성 다음 단계로」 한 자리 바꿈 + 「상징으로 단계 유지, 빈자리로 다른 특성 올리기」 한 자리 바꿈.
 *    상징 특성 갈래는 손해 없는 바꿈이 없으면 한 단계 손해까지 보여 줌(손해 표시).
 */
final class ValueUp {
    /** 갈래마다 보여 줄 바꿈 수 (넣을 챔피언이 서로 다른 것), 카드에 처음 보이는 줄 수 */
    static final int PER = 3, SHOW = 3;
    /** 바꿈 한 줄: 빼는 유닛들 → 넣는 유닛들, 오르는 특성(「4 안무가」), 손해(「안무가 3→2」) */
    static final class Line {
        String kind; // plan / 특성 api / other
        final List<String> outs = new ArrayList<>(), ins = new ArrayList<>(), ups = new ArrayList<>(), loss = new ArrayList<>();
        /** ins 와 같은 순서: 해금되면 바꿀 유닛 (없으면 null) */
        final List<String> later = new ArrayList<>();
    }
    static final class Res {
        Data.Comp c;
        int used, total;          // 살린 상징 수 / 고른 상징 수
        float gain;               // 올라간 단계 가치
        final Set<String> carries = new LinkedHashSet<>(), added = new HashSet<>();
        String[] board;           // 추천 안을 적용한 보드
        final List<int[]> traits = new ArrayList<>(); // {특성 번호, 수, 단계, 올랐으면 1}
        final List<String> embUps = new ArrayList<>(); // 바꾸지 않고 상징만 달아도 오르는 특성
        final List<Line> lines = new ArrayList<>();
    }

    // ---- 특성 표 (데이터마다 한 번) ----
    private static Data tFor;
    private static final Map<String, Integer> tIdx = new HashMap<>();
    private static String[] tName;
    private static int[][] tBp, tSt;
    private static boolean[] tKda;
    private static final Map<String, int[]> uT = new HashMap<>();

    private static void index(Data d) {
        if (tFor == d) return;
        tFor = d;
        tIdx.clear(); uT.clear();
        List<Data.Trait> ts = new ArrayList<>(d.traits.values());
        int n = ts.size();
        tName = new String[n]; tBp = new int[n][]; tSt = new int[n][]; tKda = new boolean[n];
        for (int i = 0; i < n; i++) {
            Data.Trait t = ts.get(i);
            tIdx.put(t.api.toLowerCase(Locale.ROOT), i);
            tName[i] = t.name; tBp[i] = t.bp == null ? new int[0] : t.bp; tSt[i] = t.st == null ? new int[0] : t.st;
            tKda[i] = t.api.contains("KDA");
        }
        for (Data.Unit u : d.units.values()) {
            List<Integer> l = new ArrayList<>();
            if (u.traits != null) for (String t : u.traits) { Integer k = idx(t); if (k != null) l.add(k); }
            int[] a = new int[l.size()];
            for (int i = 0; i < a.length; i++) a[i] = l.get(i);
            uT.put(u.api, a);
        }
    }

    private static Integer idx(String t) { return t == null ? null : tIdx.get(t.toLowerCase(Locale.ROOT)); }

    /** 셈에 넣는 단계 (1명 단계는 0) */
    private static int lv(int t, int n) {
        int l = BuilderFeature.level(tBp[t], n);
        return l > 0 && tBp[t][l - 1] > 1 ? l : 0;
    }

    /** 단계 가치: 단계 + 등급(색) 조금 */
    private static float tv(int t, int l) { return l <= 0 ? 0 : l + 0.5f * (l - 1 < tSt[t].length ? tSt[t][l - 1] : 1); }

    // ---- 조합 하나 계산 ----
    private static final class Ctx {
        Data d; Data.Comp c; Set<String> stars;
        int[] ce, emb, extra; // 조합 자체 상징 특성, 전체 상징 특성(조합 것 + 더한 것), 더한 상징 특성
        int[] base;           // 바꾸기 전, 조합 자체 상징만 단 단계
        Set<String> carries = new LinkedHashSet<>(), outs = new LinkedHashSet<>();
        Map<String, Data.Stat> st = new HashMap<>();
        List<String> pool = new ArrayList<>();
        Set<Integer> carryTraits = new HashSet<>();

        int w(String u, int t) { return tKda[t] ? (stars.contains(u) ? 3 : 2) : 1; }
        int[] count(List<String> b, int[] es) {
            int[] n = new int[tName.length];
            for (String u : b) { int[] ts = uT.get(u); if (ts != null) for (int t : ts) n[t] += w(u, t); }
            for (int t : es) n[t] += tKda[t] ? 2 : 1;
            return n;
        }
        int[] levels(int[] n) { int[] l = new int[n.length]; for (int t = 0; t < n.length; t++) l[t] = n[t] == 0 ? 0 : lv(t, n[t]); return l; }
        int drop(int[] L) { int x = 0; for (int t = 0; t < L.length; t++) if (base[t] > 0 && L[t] < base[t]) x += base[t] - L[t]; return x; }
        float gain(int[] L) { float g = 0; for (int t = 0; t < L.length; t++) if (L[t] > base[t]) g += tv(t, L[t]) - tv(t, base[t]); return g; }
        /** 살린 상징 수: 그 상징 하나를 빼면 그 특성 단계가 내려가거나, 원래 단계를 못 지키면 살린 것 */
        int useful(int[] n) {
            int[] L = levels(n);
            int k = 0;
            for (int e : extra) {
                int[] n2 = n.clone();
                n2[e] -= tKda[e] ? 2 : 1;
                int[] L2 = levels(n2);
                if (L2[e] < L[e] || drop(L2) > 0) k++;
            }
            return k;
        }
        float avg(String u) {
            Data.Stat s = st.get(u);
            if (s != null) return s.avg;
            Data.UnitInfo i = d.unitInfo.get(u);
            return i == null ? 4.5f : i.avg;
        }
        static float clamp(float x) { return Math.max(-1, Math.min(1, x)); }
        float sv(String v) {
            Data.Unit du = d.units.get(v);
            Data.Stat s = st.get(v);
            boolean share = false;
            int[] ts = uT.get(v);
            if (ts != null) for (int t : ts) if (carryTraits.contains(t)) share = true;
            return 0.5f * du.cost + clamp(4.5f - avg(v)) + (s != null ? 1 + 2 * s.p : 0) + (share ? 0.5f : 0);
        }
        float su(String u) { Data.Unit du = d.units.get(u); return 0.5f * (du == null ? 1 : du.cost) + clamp(4.5f - avg(u)); }
    }

    private static final class Cand { String u, v; List<String> nb; int[] n, L; int dr; float str, sc; }

    private static Cand top(List<Cand> l) { Cand b = null; for (Cand c : l) if (b == null || c.sc > b.sc) b = c; return b; }

    /** 해금 유닛·7코스트 */
    static boolean hard(Data d, String u) { Data.Unit du = d.units.get(u); return d.locked.contains(u) || (du != null && du.cost > 5); }

    /**
     * best 가 해금·7코스트면: 같은 자리(같은 뺄 유닛)에서, best 가 올리는 특성 단계를 모두 똑같이 맞추는 바로 쓸 수 있는 유닛 중 점수 가장 높은 것.
     * 없거나 best 가 바로 쓸 수 있으면 best
     */
    private static Cand easyFor(Ctx x, List<Cand> ok, Cand best, int[] ref) {
        if (!hard(x.d, best.v)) return best;
        Cand b = null;
        for (Cand c : ok) {
            if (!c.u.equals(best.u) || hard(x.d, c.v)) continue;
            boolean same = true;
            for (int t = 0; t < ref.length; t++) if (best.L[t] > ref[t] && c.L[t] < best.L[t]) same = false;
            if (same && (b == null || c.sc > b.sc)) b = c;
        }
        return b == null ? best : b;
    }

    /** 한 자리 바꿈 후보. 코스트 제한 없음, 단계가 하나도 안 오르면 코스트·성적 점수(str)가 나아질 때만 */
    private static List<Cand> singles(Ctx x, List<String> B, Set<String> removed, int maxDrop) {
        List<Cand> r = new ArrayList<>();
        int[] n0 = x.count(B, x.emb);
        int[] L0 = x.levels(n0);
        for (String u : B) {
            if (!x.outs.contains(u)) continue;
            for (String v : x.pool) {
                if (B.contains(v) || removed.contains(v)) continue;
                int[] n = n0.clone();
                int[] tu = uT.get(u), tw = uT.get(v);
                if (tu != null) for (int t : tu) n[t] -= x.w(u, t);
                if (tw != null) for (int t : tw) n[t] += x.w(v, t);
                int[] L = x.levels(n);
                int dr = x.drop(L);
                if (dr > maxDrop) continue;
                Cand c = new Cand();
                c.u = u; c.v = v; c.n = n; c.L = L; c.dr = dr; c.str = x.sv(v) - x.su(u);
                boolean up = false;
                for (int t = 0; t < L.length; t++) if (L[t] > L0[t]) up = true;
                if (!up && c.str <= 0) continue; // 특성 유지뿐이면 실제로 나아질 때만
                List<String> nb = new ArrayList<>(B);
                nb.set(nb.indexOf(u), v);
                c.nb = nb;
                r.add(c);
            }
        }
        return r;
    }

    /** 캐리 = 조합 자료에서 가장 많이 쓴 아이템 묶음이 3개인 유닛 (게임 3% 이상 — 조합 줄에 아이템 3개가 보이는 유닛). 내 아이템 추천(ItemFit)도 씀 */
    static Set<String> carries(Data d, Data.Comp c) {
        Set<String> r = new LinkedHashSet<>();
        for (String u : c.units) {
            if (!d.units.containsKey(u)) continue;
            Data.Build[] bs = c.builds.get(u);
            if (bs != null && bs.length > 0 && bs[0].n >= c.bn * 0.03f && bs[0].items.length >= 3) r.add(u);
        }
        return r;
    }

    /**
     * items = 고른 상징 아이템들
     */
    static Res compute(Data d, Data.Comp c, List<String> items) {
        index(d);
        Ctx x = new Ctx();
        x.d = d; x.c = c;
        x.stars = new HashSet<>(c.stars == null ? Collections.emptyList() : Arrays.asList(c.stars));
        Res r = new Res();
        r.c = c;
        // 고른 상징 중 조합이 원래 쓰는 것은 살린 것으로 셈, 나머지는 더함
        List<String> own = new ArrayList<>(c.emblems == null ? Collections.emptyList() : Arrays.asList(c.emblems));
        List<Integer> ce = new ArrayList<>(), extra = new ArrayList<>();
        for (String o : own) { Integer t = idx(BuilderFeature.emblemTrait(d, o)); if (t != null) ce.add(t); }
        for (String it : items) {
            r.total++;
            if (own.remove(it)) { r.used++; continue; }
            Integer t = idx(BuilderFeature.emblemTrait(d, it));
            if (t != null) extra.add(t);
        }
        x.ce = toArr(ce); x.extra = toArr(extra);
        List<Integer> all = new ArrayList<>(ce); all.addAll(extra);
        x.emb = toArr(all);

        List<String> B0 = new ArrayList<>();
        for (String u : c.units) if (d.units.containsKey(u)) B0.add(u);
        int[] n0 = x.count(B0, x.ce);
        x.base = x.levels(n0);
        // 특수 조건 특성: 계산 단계 ≠ 조합 자료 단계
        Set<Integer> special = new HashSet<>();
        Map<Integer, Integer> dataLv = new HashMap<>();
        for (int i = 0; c.traitApi != null && i < c.traitApi.length; i++) {
            Integer t = idx(c.traitApi[i]);
            if (t != null && c.traitLv != null && i < c.traitLv.length) dataLv.put(t, c.traitLv[i]);
        }
        for (Map.Entry<Integer, Integer> e : dataLv.entrySet()) {
            int t = e.getKey();
            int raw = n0[t] == 0 ? 0 : BuilderFeature.level(tBp[t], n0[t]);
            if (e.getValue() > 0 && raw != e.getValue()) special.add(t);
        }
        // 캐리 = 아이템 3개 (조합 줄에 아이템이 보이는 기준과 같음: 가장 많이 쓴 묶음, 게임 3% 이상)
        for (String u : carries(d, c)) {
            x.carries.add(u);
            int[] ts = uT.get(u);
            if (ts != null) for (int t : ts) x.carryTraits.add(t);
        }
        r.carries.addAll(x.carries);
        for (String u : B0) {
            if (x.carries.contains(u)) continue;
            boolean sp = false;
            int[] ts = uT.get(u);
            if (ts != null) for (int t : ts) if (special.contains(t)) sp = true;
            if (!sp) x.outs.add(u);
        }
        if (c.unitStats != null) for (Data.Stat s : c.unitStats) x.st.put(s.api, s);
        for (String u : d.unitInfo.keySet()) {
            Data.Unit du = d.units.get(u);
            if (du == null || du.cost < 1) continue;
            x.pool.add(u);
        }
        Collections.sort(x.pool); // 같은 점수면 늘 같은 결과

        // 바꾸지 않고 상징만 달아도 오르는 특성
        int[] nE = x.count(B0, x.emb);
        int[] LE = x.levels(nE);
        for (int t = 0; t < LE.length; t++) if (LE[t] > x.base[t]) r.embUps.add(nE[t] + " " + tName[t]);

        // 추천 안: 상징 하나마다 한 자리, 상징을 더 살리거나 상징 특성을 올리는 바꿈만
        List<String> B = new ArrayList<>(B0);
        int[] nB = nE;
        int uf = x.useful(nB);
        float g = x.gain(LE), str = 0;
        Set<String> removed = new HashSet<>();
        Line plan = new Line();
        plan.kind = "plan";
        for (int k = 0; k < x.extra.length; k++) {
            int[] LB = x.levels(nB);
            List<Cand> ok = new ArrayList<>();
            for (Cand cd : singles(x, B, removed, 0)) {
                int u2 = x.useful(cd.n);
                float g2 = x.gain(cd.L);
                boolean raises = false;
                for (int e : x.extra) if (cd.L[e] > LB[e]) raises = true;
                if (!(u2 > uf || (u2 == uf && raises && g2 > g))) continue;
                cd.sc = 10 * u2 + 2 * g2 + str + cd.str;
                ok.add(cd);
            }
            Cand best = top(ok);
            if (best == null) break;
            Cand first = easyFor(x, ok, best, LB);
            B = first.nb; nB = first.n; uf = x.useful(first.n); g = x.gain(first.L); str += first.str;
            removed.add(first.u);
            plan.outs.add(first.u); plan.ins.add(first.v); plan.later.add(first == best ? null : best.v);
        }
        r.used += uf;
        r.gain = g;
        r.board = B.toArray(new String[0]);
        r.added.addAll(plan.ins);
        int[] LF = x.levels(nB);
        for (int t = 0; t < LF.length; t++) if (LF[t] > 0) r.traits.add(new int[]{t, nB[t], LF[t], LF[t] > x.base[t] ? 1 : 0});
        Collections.sort(r.traits, (a, b) -> {
            int sa = st(a[0], a[2]), sb = st(b[0], b[2]);
            return sa != sb ? sb - sa : tBp[b[0]][b[2] - 1] - tBp[a[0]][a[2] - 1];
        });
        if (!plan.outs.isEmpty()) { fill(plan, nB, LF, x, n0); r.lines.add(plan); }

        // 갈래: 상징 특성마다 다음 단계 + 다른 특성
        List<Integer> keys = new ArrayList<>(new LinkedHashSet<>(extra));
        keys.add(-1);
        int uf0 = x.useful(nE);
        List<List<Line>> groups = new ArrayList<>();
        for (int key : keys) {
            List<Cand> ok = new ArrayList<>();
            for (int maxDrop = 0; maxDrop <= (key >= 0 ? 1 : 0) && ok.isEmpty(); maxDrop++) {
                for (Cand cd : singles(x, B0, new HashSet<>(), maxDrop)) {
                    if (key >= 0) { if (cd.L[key] <= LE[key]) continue; }
                    else {
                        if (x.useful(cd.n) <= uf0) continue;
                        boolean other = false;
                        for (int t = 0; t < cd.L.length; t++) if (cd.L[t] > x.base[t] && !contains(x.extra, t)) other = true;
                        if (!other) continue;
                    }
                    cd.sc = 10 * x.useful(cd.n) + 2 * x.gain(cd.L) + cd.str - 5 * cd.dr;
                    ok.add(cd);
                }
            }
            // 점수 순으로 넣을 챔피언이 서로 다른 것 PER 개 (해금·7코스트는 바로 쓸 수 있는 유닛 먼저)
            List<Cand> sorted = new ArrayList<>(ok);
            Collections.sort(sorted, (p1, p2) -> Float.compare(p2.sc, p1.sc));
            List<Line> gl = new ArrayList<>();
            Set<String> shown = new HashSet<>();
            for (Cand best : sorted) {
                if (gl.size() >= PER) break;
                if (shown.contains(best.v)) continue;
                Cand first = easyFor(x, ok, best, LE);
                if (shown.contains(first.v)) continue;
                boolean dup = false;
                for (Line l : r.lines) if (l.outs.size() == 1 && l.outs.get(0).equals(first.u) && l.ins.get(0).equals(first.v)) dup = true;
                for (List<Line> og : groups) for (Line l : og) if (l.outs.get(0).equals(first.u) && l.ins.get(0).equals(first.v)) dup = true;
                if (dup) continue;
                shown.add(first.v); shown.add(best.v);
                Line l = new Line();
                l.kind = key >= 0 ? String.valueOf(key) : "other";
                l.outs.add(first.u); l.ins.add(first.v); l.later.add(first == best ? null : best.v);
                fill(l, first.n, first.L, x, n0);
                gl.add(l);
            }
            groups.add(gl);
        }
        // 갈래마다 1등부터 돌아가며 (화면 기본 3줄에 여러 갈래가 먼저 보이게)
        for (int i = 0; i < PER; i++) for (List<Line> gr : groups) if (i < gr.size()) r.lines.add(gr.get(i));
        return r;
    }

    private static int st(int t, int l) { return l - 1 < tSt[t].length ? tSt[t][l - 1] : 1; }

    private static void fill(Line l, int[] n, int[] L, Ctx x, int[] n0) {
        for (int t = 0; t < L.length; t++) {
            if (L[t] > x.base[t]) l.ups.add(n[t] + " " + tName[t]);
            else if (x.base[t] > 0 && L[t] < x.base[t]) l.loss.add(tName[t] + " " + n0[t] + "→" + n[t]);
        }
    }

    private static boolean contains(int[] a, int v) { for (int x : a) if (x == v) return true; return false; }
    private static int[] toArr(List<Integer> l) { int[] a = new int[l.size()]; for (int i = 0; i < a.length; i++) a[i] = l.get(i); return a; }

    // ================= 화면 =================

    /** 바꿈 한 줄 글: 「올라프 → 아리 · 4 안무가」 (+ 손해는 빨간 글씨) */
    static CharSequence lineText(Panel p, Line l) {
        SpannableStringBuilder s = new SpannableStringBuilder();
        List<String> on = new ArrayList<>(), nn = new ArrayList<>();
        for (String u : l.outs) on.add(p.unitName(u));
        for (String u : l.ins) nn.add(p.unitName(u));
        int a = s.length();
        s.append(String.join("·", on)).append(" → ").append(String.join("·", nn));
        s.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), a, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!l.ups.isEmpty()) {
            s.append(" · ");
            int b = s.length();
            s.append(String.join("·", l.ups));
            s.setSpan(new ForegroundColorSpan(Ui.AC), b, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), b, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } else s.append(" · 특성 유지");
        for (int i = 0; i < l.ins.size(); i++) {
            String lt = i < l.later.size() ? l.later.get(i) : null;
            if (lt != null) s.append(" · ").append(p.unitName(l.ins.get(i))).append(" 먼저 → 해금되면 ").append(p.unitName(lt));
            else if (hard(p.data, l.ins.get(i))) s.append(" · ").append(p.unitName(l.ins.get(i))).append(" 해금 필요");
        }
        if (!l.loss.isEmpty()) {
            s.append("  ");
            int b = s.length();
            s.append("대신 ").append(String.join("·", l.loss));
            s.setSpan(new ForegroundColorSpan(Ui.BAD), b, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return s;
    }

    /** 갈래 이름표 */
    static String kindLabel(Line l) {
        if ("plan".equals(l.kind)) return "추천";
        if ("other".equals(l.kind)) return "다른 특성";
        try { return tName[Integer.parseInt(l.kind)] + " 올림"; } catch (RuntimeException e) { return ""; }
    }

    /** 특성 칩 (조합 상세의 특성 칩과 같은 모양, 글은 「수 이름」, 오른 것은 ▲) */
    static View traitRow(Panel p, Res r) {
        LinearLayout tr = Ui.row(p.ctx);
        for (int[] x : r.traits) {
            TextView tv = Ui.line(p.ctx, x[1] + " " + tName[x[0]] + (x[3] == 1 ? " ▲" : ""), 12, 0xFF15161A, true);
            tv.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), Ui.dp(4));
            tv.setBackground(Ui.round(Ui.traitColor(st(x[0], x[2])), 6));
            tr.addView(tv, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        return p.hscroll(tr);
    }

    /** 조합 카드 아래 밸류업 칸: 캐리 표시 · 바꾼 보드(파란 테두리 = 새로 넣음) · 바꿈 줄 · 바뀐 뒤 특성 */
    static View box(Panel p, Res r) {
        Context ctx = p.ctx;
        LinearLayout box = Ui.col(ctx);
        box.setBackground(Ui.round(Ui.BG2, 10));
        box.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(8));
        LinearLayout hd = Ui.row(ctx);
        hd.setGravity(Gravity.CENTER_VERTICAL);
        hd.addView(Ui.line(ctx, "상징 밸류업", 12, Ui.TX, true));
        List<String> cn = new ArrayList<>();
        for (String u : r.carries) cn.add(p.unitName(u));
        String hint = (cn.isEmpty() ? "" : "  캐리 " + String.join("·", cn) + " 그대로") + (r.lines.isEmpty() ? "" : " · 파란 테두리 = 새로 넣음");
        TextView h = Ui.line(ctx, hint, 10.5f, Ui.TX3, false);
        hd.addView(h, Ui.lpw(0, -2, 1));
        box.addView(hd);
        Set<String> stars = new HashSet<>(r.c.stars == null ? Collections.emptyList() : Arrays.asList(r.c.stars));
        Widgets.IconRow ur = new Widgets.IconRow(ctx, 28, false);
        ur.oneLine = true;
        ur.smallNames = true;
        for (String u : r.board) ur.es.add(Widgets.unitEntry(p.data, u, stars, r.c, r.added));
        box.addView(ur, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 2));
        if (r.lines.isEmpty()) {
            String s = "그대로 쓰면 됨" + (r.embUps.isEmpty() ? "" : " · 상징으로 " + String.join("·", r.embUps));
            box.addView(Ui.text(ctx, s, 12, Ui.TX2, false), Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
        }
        List<View> extra = new ArrayList<>();
        for (Line l : r.lines) {
            LinearLayout row = Ui.row(ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(Ui.tag(ctx, kindLabel(l), "plan".equals(l.kind) ? Ui.AC : Ui.TX2), Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
            row.addView(Ui.text(ctx, lineText(p, l), 12, Ui.TX, false), Ui.lpw(0, -2, 1));
            box.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 5, 0, 0));
            if (box.getChildCount() > 2 + SHOW) { row.setVisibility(View.GONE); extra.add(row); }
        }
        if (!extra.isEmpty()) {
            // 기본 SHOW 줄, 나머지는 「더 보기」
            TextView more = Ui.line(ctx, "바꿈 " + extra.size() + "개 더 보기 ▾", 11.5f, Ui.AC, true);
            more.setPadding(0, Ui.dp(6), Ui.dp(8), Ui.dp(2));
            more.setOnClickListener(v -> {
                boolean open = extra.get(0).getVisibility() != View.VISIBLE;
                for (View e : extra) e.setVisibility(open ? View.VISIBLE : View.GONE);
                more.setText(open ? "접기 ▴" : "바꿈 " + extra.size() + "개 더 보기 ▾");
            });
            box.addView(more);
        }
        if (!r.traits.isEmpty()) box.addView(traitRow(p, r), Ui.margins(Ui.lp(-1, -2), 0, 7, 0, 0));
        return box;
    }

    /**
     * 조합 상세 「상징 있을 때 밸류업」: 추천 상징(추천 상징 칸과 같은 기준, 최대 4개) 하나씩 달았을 때 첫 바꿈.
     * 바꿀 게 없는 상징만 있으면 null
     */
    static View detailCard(Panel p, Data.Comp c) {
        if (c.embl == null || c.embl.length == 0) return null;
        List<Data.Emb> list = new ArrayList<>();
        for (Data.Emb e : c.embl) if (e.trait != null && e.p >= 0.03f && e.n >= 100) list.add(e);
        Collections.sort(list, (a, b) -> Float.compare(a.avg, b.avg));
        Context ctx = p.ctx;
        LinearLayout box = Ui.col(ctx);
        box.setPadding(Ui.dp(4), Ui.dp(2), Ui.dp(4), Ui.dp(8));
        LinearLayout hd = Ui.row(ctx);
        hd.setGravity(Gravity.CENTER_VERTICAL);
        hd.addView(Ui.line(ctx, "상징 있을 때 밸류업", 12, Ui.TX, true));
        hd.addView(Ui.line(ctx, "  캐리(아이템 3개)는 그대로 · 특성 단계 유지", 10.5f, Ui.TX3, false));
        box.addView(hd);
        int shown = 0;
        for (int i = 0; i < list.size() && i < 4; i++) {
            Data.Emb e = list.get(i);
            if (c.emblems != null && Arrays.asList(c.emblems).contains(e.item)) continue; // 조합이 원래 단 상징
            Res r = compute(p.data, c, Collections.singletonList(e.item));
            if (r.lines.isEmpty()) continue;
            Line l = r.lines.get(0);
            LinearLayout row = Ui.row(ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(10), Ui.dp(5));
            row.setBackground(Ui.round(Ui.BG2, 8));
            Widgets.IconRow ic = new Widgets.IconRow(ctx, 22, false);
            ic.es.add(Widgets.itemEntry(p.data, e.item, null));
            row.addView(ic);
            row.addView(Ui.text(ctx, lineText(p, l), 12, Ui.TX, false), Ui.margins(Ui.lpw(0, -2, 1), 6, 0, 0, 0));
            box.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
            shown++;
        }
        return shown == 0 ? null : box;
    }
}
