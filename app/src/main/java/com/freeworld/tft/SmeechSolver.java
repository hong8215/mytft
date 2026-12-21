package com.freeworld.tft;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 「스미치 해금」 계산 (안드로이드 없이 도는 순수 계산 — 화면은 SmeechFeature).
 * 규칙은 lolchess.gg 「스미치 해금」 화면(/set19/smeech-unlock)의 계산을 그대로 따름:
 *  - 목표: 9칸 안에서 고유 특성이 아닌 특성 9개 이상 활성화 (첫 단계 기준 수 이상이면 활성)
 *  - 고유 특성 = 단계가 하나뿐이고 그 기준이 1명인 특성 (예: 신스웨이브·마리아치) → 셈에서 뺌.
 *    하트스틸 1·R&B 1 처럼 여러 단계 중 첫 단계가 1명인 특성은 셈 (게임에서 활성 표시됨)
 *  - K/DA 는 챔피언 수가 아니라 별 레벨 합 (선택 안 하면 2성으로 봄)
 *  - 내셔 남작은 2칸, 아칼리(K/DA·트루 데미지)는 한 종류만
 *  - 상징: 그 특성이 없는 챔피언에게 달아 +1 (한 챔피언에 3개까지). 모자란 특성을 채울 수 있을 때만 씀
 *  - 콜라보 켬: 콜라보를 활성 특성 1개로 셈
 *  - 추천 순서: 상점에서 찾기 쉬운 챔피언(같은 코스트 수 ÷ 그 코스트 상점 확률)일수록 점수가 낮음 → 낮은 순,
 *    겹치는 챔피언이 많은 조합은 뒤로 미루고, 크기(추가 인원)가 다른 조합을 고루 섞어 12개
 */
final class SmeechSolver {
    static final int GOAL = 9, SLOTS = 9, PER_SIZE = 48, SHOW = 12;

    static final class Rule {
        String api; int min; boolean kda, collab;
        int gain() { return kda ? 2 : 1; } // 추가하는 챔피언 하나가 올리는 수 (K/DA 는 2성 기준)
    }

    static final class U {
        String api; int cost, slots = 1; boolean kda, akali; int[] rules = new int[0]; double weight;
    }

    /** 평가 결과: 특성별 수(상징 포함)·활성 여부·활성 수, 상징 단 자리 (특성 번호, 팀 안 챔피언 번호) */
    static final class Eval {
        int[] count; boolean[] active; int n;
        final List<int[]> placements = new ArrayList<>();
    }

    static final class Result {
        String[] add, team; int slots; double score; Eval ev;
    }

    final List<Rule> rules;
    final boolean collabOn;
    final int[] emblems; // 특성 번호 → 가진 상징 수
    long nodes, budget = 1_500_000; // 휴대폰에서 1~2초 안쪽
    boolean cut; // 탐색 한도에 걸림 (일부만 봄)

    SmeechSolver(List<Rule> rules, int[] emblems, boolean collabOn) {
        this.rules = rules; this.emblems = emblems; this.collabOn = collabOn;
    }

    static int slotsOf(List<U> us) { int s = 0; for (U u : us) s += u.slots; return s; }

    private static int star(U u, Map<String, Integer> stars) {
        if (!u.kda) return 1;
        Integer s = stars == null ? null : stars.get(u.api);
        return s == null ? 2 : s;
    }

    /** 팀(같은 챔피언 없음)의 특성 수 + 상징 배치 */
    Eval eval(List<U> team, Map<String, Integer> stars) {
        int R = rules.size();
        Eval e = new Eval();
        e.count = new int[R]; e.active = new boolean[R];
        for (U u : team) { int s = star(u, stars); for (int t : u.rules) e.count[t] += rules.get(t).kda ? s : 1; }
        for (int t = 0; t < R; t++) {
            Rule r = rules.get(t);
            if (r.collab && collabOn) { e.count[t] = Math.max(e.count[t], r.min); }
            e.active[t] = e.count[t] >= r.min;
        }
        boolean any = false;
        for (int t = 0; t < R; t++) if (emblems[t] > 0 && !e.active[t]) any = true;
        if (any && !team.isEmpty()) {
            // 모자란 수를 상징으로 다 채울 수 있는 특성부터, 모자란 수가 적은 것부터. 받을 챔피언은 그 특성이 없고 상징을 덜 단 챔피언
            int[] worn = new int[team.size()];
            List<int[]> todo = new ArrayList<>(); // {특성, 필요한 상징 수, 받을 수 있는 챔피언 수}
            for (int t = 0; t < R; t++) {
                if (emblems[t] <= 0 || e.active[t]) continue;
                Rule r = rules.get(t);
                int gap = (r.min - e.count[t] + r.gain() - 1) / r.gain();
                int elig = 0;
                for (U u : team) if (!has(u, t)) elig++;
                if (gap <= emblems[t] && gap <= elig) todo.add(new int[]{t, gap, elig});
            }
            Collections.sort(todo, (a, b) -> a[1] != b[1] ? a[1] - b[1] : a[2] - b[2]);
            for (int[] x : todo) {
                int t = x[0], need = x[1];
                List<int[]> pick = new ArrayList<>();
                Integer[] order = new Integer[team.size()];
                for (int k = 0; k < order.length; k++) order[k] = k;
                Arrays.sort(order, (a, b) -> worn[a] - worn[b]);
                for (int k : order) { if (pick.size() >= need) break; if (worn[k] < 3 && !has(team.get(k), t)) pick.add(new int[]{t, k}); }
                if (pick.size() < need) continue; // 자리가 모자라면 이 특성은 상징을 쓰지 않음
                for (int[] pk : pick) { worn[pk[1]]++; e.placements.add(pk); }
                e.count[t] += need * rules.get(t).gain();
                e.active[t] = true;
            }
        }
        for (boolean a : e.active) if (a) e.n++;
        return e;
    }

    private static boolean has(U u, int t) { for (int x : u.rules) if (x == t) return true; return false; }

    // ---------------- 탐색 ----------------

    private U[] cand;
    private int[][] sup;      // sup[i][t] = i번째 후보부터 끝까지 특성 t 를 올릴 수 있는 합
    private int[][] topUse;   // topUse[i][k] = i번째부터 후보 k명이 올릴 수 있는 쓸모 있는 특성 수 합의 최댓값
    private double[][] minW;  // minW[i][p] = i번째부터 p명을 고를 때 가장 작은 점수 합
    private int E;
    private final List<U> chosen = new ArrayList<>();
    private List<U> sel;
    private Map<String, Integer> stars;
    private int[] base;       // 고른 챔피언만의 특성 수 (상징 빼고)
    private int[] cur;
    private List<List<Result>> buckets;
    private double[] Y;
    private int target;      // 이번에 채울 칸 수
    private long passEnd;    // 이번 칸 수 탐색의 노드 한도

    /**
     * 고른 챔피언(sel)에 더할 조합들. pool = 더할 수 있는 챔피언 (코스트·해금 필터, 스미치·10레벨 해금·고른 챔피언은 이미 뺀 것).
     * 이미 9개 이상이면 빈 목록.
     */
    List<Result> solve(List<U> sel, Map<String, Integer> stars, List<U> pool) {
        this.sel = sel; this.stars = stars;
        cut = false; nodes = 0;
        E = SLOTS - slotsOf(sel);
        Eval e0 = eval(sel, stars);
        if (e0.n >= GOAL || E <= 0) return new ArrayList<>();
        int R = rules.size();
        base = new int[R];
        for (U u : sel) { int s = star(u, stars); for (int t : u.rules) base[t] += rules.get(t).kda ? s : 1; }
        boolean akaliSel = false;
        for (U u : sel) if (u.akali) akaliSel = true;
        boolean anyEmb = false;
        for (int x : emblems) if (x > 0) anyEmb = true;
        // 아직 안 켜진 특성 중 E 칸 안에 켤 수 있는 것에 기여하는 후보만 (상징이 있으면 상징 받을 챔피언으로도 쓰일 수 있어 모두)
        int[] useful = new int[R];
        for (int t = 0; t < R; t++) {
            Rule r = rules.get(t);
            if (r.collab && collabOn) continue;
            int rem = r.min - base[t] - emblems[t] * r.gain();
            if (base[t] < r.min && rem > 0 && (rem + r.gain() - 1) / r.gain() <= E) useful[t] = 1;
        }
        List<U> cs = new ArrayList<>();
        Map<U, Integer> uc = new HashMap<>();
        for (U u : pool) {
            if (u.slots > E || (u.akali && akaliSel)) continue;
            int n = 0;
            for (int t : u.rules) if (useful[t] == 1 || (base[t] < rules.get(t).min && emblems[t] > 0)) n++;
            if (n == 0 && !anyEmb) continue;
            cs.add(u); uc.put(u, n);
        }
        Collections.sort(cs, (a, b) -> uc.get(b) != uc.get(a).intValue() ? uc.get(b) - uc.get(a) : Double.compare(a.weight, b.weight));
        cand = cs.toArray(new U[0]);
        int n = cand.length;
        sup = new int[n + 1][R];
        topUse = new int[n + 1][E + 1];
        List<Integer> suf = new ArrayList<>();
        for (int i = n - 1; i >= 0; i--) {
            System.arraycopy(sup[i + 1], 0, sup[i], 0, R);
            int g = 0;
            for (int t : cand[i].rules) { sup[i][t] += rules.get(t).gain(); g += rules.get(t).gain(); }
            suf.add(Math.max(1, g));
            Collections.sort(suf, Collections.reverseOrder());
            for (int k = 1; k <= E; k++) topUse[i][k] = topUse[i][k - 1] + (k - 1 < suf.size() ? suf.get(k - 1) : 0);
        }
        minW = new double[n + 1][E + 1];
        for (double[] row : minW) Arrays.fill(row, Double.POSITIVE_INFINITY);
        minW[n][0] = 0;
        for (int i = n - 1; i >= 0; i--) {
            minW[i][0] = 0;
            for (int p = 1; p <= E; p++) minW[i][p] = Math.min(minW[i + 1][p], cand[i].weight + minW[i + 1][p - 1]);
        }
        buckets = new ArrayList<>();
        for (int s = 0; s <= E; s++) buckets.add(new ArrayList<>());
        Y = new double[E + 1];
        Arrays.fill(Y, Double.POSITIVE_INFINITY);
        // lolchess 처럼 더할 칸 수(1~E)마다 따로 찾음 — 칸 수마다 점수 한도를 따로 두어야 가지치기가 잘 됨
        for (target = 1; target <= E; target++) {
            cur = base.clone();
            chosen.clear();
            passEnd = nodes + (budget - nodes) / (E - target + 1);
            dfs(0, 0, 0, akaliSel);
        }
        List<Result> all = new ArrayList<>();
        for (List<Result> b : buckets) all.addAll(b);
        // 다른 결과를 통째로 품은 결과(쓸데없이 한 명 더 넣은 것)는 뺌
        List<Set<String>> sets = new ArrayList<>();
        for (Result r : all) sets.add(new HashSet<>(Arrays.asList(r.add)));
        List<Result> keep = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            boolean sup2 = false;
            for (int j = 0; j < all.size() && !sup2; j++) if (i != j && sets.get(j).size() < sets.get(i).size() && sets.get(i).containsAll(sets.get(j))) sup2 = true;
            if (!sup2) keep.add(all.get(i));
        }
        return diverse(keep, SHOW);
    }

    private void dfs(int i, int used, double score, boolean akali) {
        if (nodes > passEnd) return;
        if (++nodes > passEnd) { cut = true; return; }
        int R = rules.size();
        int left = target - used;
        // 낙관적 활성 수 (상징을 모두 쓸 수 있다고 봄)
        int opt = 0;
        int[] needU = new int[R], needR = new int[R];
        int nf = 0;
        for (int t = 0; t < R; t++) {
            Rule r = rules.get(t);
            if ((r.collab && collabOn) || cur[t] >= r.min) { opt++; continue; }
            int rem = r.min - cur[t] - emblems[t] * r.gain();
            if (rem <= 0) { opt++; continue; }
            int u = (rem + r.gain() - 1) / r.gain();
            if (u <= left && sup[i][t] >= rem) { needU[nf] = u; needR[nf++] = rem; }
        }
        if (!chosen.isEmpty() && opt >= GOAL) {
            List<U> team = new ArrayList<>(sel); team.addAll(chosen);
            Eval ev = eval(team, stars);
            if (ev.n >= GOAL) { if (used == target) record(used, score, team, ev); return; } // 더 적은 칸으로 된 조합은 그 칸 수 차례에 이미 나옴
        }
        if (left <= 0) return;
        int need = Math.max(1, GOAL - opt);
        if (nf < need) return;
        Arrays.sort(needU, 0, nf);
        Arrays.sort(needR, 0, nf);
        int sum = 0;
        for (int k = 0; k < need; k++) sum += needR[k];
        if (sum > topUse[i][left]) return;
        int pmin = needU[need - 1];
        if (score + minW[i][Math.min(pmin, E)] >= Y[target]) return;
        for (int j = i; j < cand.length; j++) {
            U c = cand[j];
            if (c.slots > left || (c.akali && akali)) continue;
            double rest = pmin > 1 ? minW[j + 1][Math.min(pmin - 1, E)] : 0;
            if (score + c.weight + rest >= Y[target]) continue;
            int s = star(c, stars);
            for (int t : c.rules) cur[t] += rules.get(t).kda ? s : 1;
            chosen.add(c);
            dfs(j + 1, used + c.slots, score + c.weight, akali || c.akali);
            chosen.remove(chosen.size() - 1);
            for (int t : c.rules) cur[t] -= rules.get(t).kda ? s : 1;
            if (nodes > passEnd) return;
        }
    }

    private void record(int used, double score, List<U> team, Eval ev) {
        List<Result> b = buckets.get(used);
        if (b.size() >= PER_SIZE && score >= Y[used]) return;
        Result r = new Result();
        List<U> add = new ArrayList<>(chosen);
        Collections.sort(add, (a, c) -> a.cost - c.cost);
        r.add = new String[add.size()];
        for (int k = 0; k < add.size(); k++) r.add[k] = add.get(k).api;
        r.team = new String[team.size()];
        List<U> tm = new ArrayList<>(sel); tm.addAll(add);
        for (int k = 0; k < tm.size(); k++) r.team[k] = tm.get(k).api;
        r.slots = used; r.score = score;
        r.ev = eval(tm, stars); // 순서를 화면 순서(고른 것 → 추가 코스트 순)로 다시 평가 (상징 자리 번호가 team 순서를 따름)
        int at = b.size();
        while (at > 0 && b.get(at - 1).score > score) at--;
        b.add(at, r);
        if (b.size() > PER_SIZE) b.remove(b.size() - 1);
        if (b.size() >= PER_SIZE) Y[used] = b.get(b.size() - 1).score;
    }

    /** lolchess 와 같은 고르기: 1) 점수 가장 낮은 것 2) 가장 적은 인원 3) 나머지는 점수 × (1 + 0.15 × 이미 나온 챔피언 겹침 / 인원), 크기가 아직 안 나온 것 우선 */
    static List<Result> diverse(List<Result> in, int max) {
        List<Result> out = new ArrayList<>();
        if (in.isEmpty()) return out;
        List<Result> n = new ArrayList<>(in);
        Collections.sort(n, (a, b) -> Double.compare(a.score, b.score));
        Result smallest = n.get(0);
        for (Result r : n) if (r.slots < smallest.slots) smallest = r;
        Set<Integer> sizes = new HashSet<>();
        for (Result r : n) sizes.add(r.slots);
        Map<String, Integer> seen = new HashMap<>();
        while (!n.isEmpty() && out.size() < max) {
            int l = 0;
            if (out.size() == 1 && out.get(0) != smallest) l = n.indexOf(smallest);
            else if (!out.isEmpty()) {
                boolean only = !sizes.isEmpty() && sizes.size() >= SHOW - out.size();
                double best = Double.POSITIVE_INFINITY;
                for (int s = 0; s < n.size(); s++) {
                    Result p = n.get(s);
                    if (only && !sizes.contains(p.slots)) continue;
                    int g = 0;
                    for (String a : p.add) { Integer v = seen.get(a); g += v == null ? 0 : v; }
                    double v = p.score * (1 + 0.15 * g / Math.max(1, p.add.length));
                    if (v < best) { best = v; l = s; }
                }
            }
            if (l < 0) l = 0;
            Result y = n.remove(l);
            out.add(y);
            sizes.remove(y.slots);
            for (String a : y.add) { Integer v = seen.get(a); seen.put(a, v == null ? 1 : v + 1); }
        }
        return out;
    }

    /**
     * 챔피언 점수 (작을수록 상점에서 찾기 쉬움): 같은 코스트 챔피언 수 ÷ 그 코스트 상점 확률(%).
     * 확률이 0 인 코스트(7코스트 등)는 아주 큰 점수. 레벨은 lolchess 처럼 고른 챔피언에 5코스트가 있으면 8, 4코스트면 7, 아니면 6
     * (고른 챔피언 칸 수가 더 크면 그 수), 아무도 안 골랐으면 6~9레벨 확률의 평균.
     * odds[레벨] = 코스트 1~5 확률(0~100)
     */
    static double[] weights(int[] costs, boolean[] countable, double[] levelOdds) {
        int n = costs.length;
        Map<Integer, Integer> a = new HashMap<>();
        for (int i = 0; i < n; i++) if (countable[i]) { Integer v = a.get(costs[i]); a.put(costs[i], v == null ? 1 : v + 1); }
        double h = 9.0 * n + 1;
        double[] w = new double[n];
        for (int i = 0; i < n; i++) {
            int c = costs[i];
            double odds = c >= 1 && c <= 5 && levelOdds != null && c - 1 < levelOdds.length ? levelOdds[c - 1] : 0;
            Integer v = a.get(c);
            double r = (v == null ? 0 : v) + (countable[i] ? 0 : 1);
            double l = odds > 0 ? r / odds : h;
            w[i] = 100.0 * Math.round(1e6 * l) + c;
        }
        return w;
    }
}
