package com.freeworld.tft;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 증강 고르기 화면 한 장(ARGB 픽셀)에서 카드 3장의 증강 아이콘 자리를 찾아, 증강 아이콘들과 비교해 가장 비슷한 것을 고름.
 * 안드로이드 API 를 쓰지 않음 → PC 시험 도구(tools/augrecog)에서 같은 코드를 그대로 돌림.
 *
 * 방법 (라이브러리 없이):
 *  1. 화면을 세로 WORK_H 픽셀로 줄이고 밝기만 남겨 누적합(적분 영상)을 만듦
 *  2. 거칠게: 카드마다 「추정 자리」 둘레를 촘촘히 잘라 8×8 밝기로 줄여 모든 아이콘과 비교 → 좋은 자리 몇 곳 + 그 자리의 후보 증강 몇 개
 *  3. 다듬기: 그 자리 둘레를 16×16 으로 다시 비교해 가장 비슷한 증강
 *  비교 = 정규화 상관(NCC, -1~1). 밝기 모양만 보므로 등급 색(실버·골드·프리즘으로 칠한 색)이 달라도 비교됨.
 *  아이콘 파일은 투명이 없는 정사각형(검은 바탕)이라 전체 칸을 씀 (투명이 있는 아이콘이면 보이는 칸만)
 */
final class AugRecognizer {
    // ================= 카드 자리 추정 (실제 캡처를 받으면 맞출 비율 상수) =================
    // 모두 「화면 세로 H」에 대한 비율. 게임 화면은 세로에 맞춰 커지고 가로는 가운데 정렬이라고 가정 (20:9·16:9 모두 같은 식)
    /** 카드 가운데 사이 가로 간격 (가운데 카드 기준 왼쪽·오른쪽 카드가 ±CARD_DX·H) */
    static float CARD_DX = 0.42f;
    /** 아이콘 가운데의 세로 위치 */
    static float ICON_CY = 0.40f;
    /** 아이콘 한 변 길이 */
    static float ICON_SIZE = 0.12f;
    /** 추정 자리 둘레를 찾는 범위 (±, 가로·세로) */
    static float SEARCH_X = 0.08f, SEARCH_Y = 0.10f;
    /** 아이콘 크기 배율 후보 (ICON_SIZE 에 곱함) */
    static float[] SCALES = {0.7f, 0.8f, 0.9f, 1f, 1.12f, 1.25f, 1.4f};
    /** 이 점수 아래거나, 2등과의 차이가 LOW_MARGIN 보다 작으면 「?」(확실하지 않음) */
    static float LOW_SCORE = 0.60f, LOW_MARGIN = 0.03f;

    /** 비교 해상도: 거칠게 N1×N1, 다듬기 N×N */
    static final int N1 = 8, N = 16;
    /** 거친 단계에서 남길 자리 수 · 자리마다 남길 후보 증강 수 */
    static final int KEEP_SPOTS = 6, KEEP_TEMPL = 25;
    /** 계산용으로 줄일 화면 세로 픽셀 */
    static final int WORK_H = 540;

    /** 한 해상도의 모양 (쓰는 칸 번호 + 평균 0·제곱합 1 로 맞춘 값) */
    private static final class Vec { int[] idx; float[] w; }

    /** 증강 아이콘 하나 */
    static final class Template {
        final String api, rarity;
        Vec v1, v;       // 거친(N1) / 다듬기(N)
        Template(String api, String rarity) { this.api = api; this.rarity = rarity; }
    }

    /** 카드 하나의 결과 */
    static final class Hit {
        String api, rarity;     // 가장 비슷한 증강 (없으면 null)
        float score, second;    // 1등·2등 점수 (정규화 상관, -1~1)
        String secondApi;
        int x, y, size;         // 찾은 아이콘 자리 (원래 화면 좌표)
        boolean low;            // 확실하지 않음 → 화면에 「?」
        /** 증강은 못 정해도(아이콘이 같은 증강끼리 동점) 등급은 확실한지: 1등과 거의 같은 점수의 후보가 모두 같은 등급 */
        boolean rarityOk;
        /** 1등과 거의 같은 점수의 다른 후보들 (「또는」 안내용) */
        final List<String> ties = new ArrayList<>();
    }

    private final List<Template> ts = new ArrayList<>();

    int size() { return ts.size(); }

    /** 증강 아이콘 하나 넣기 (ARGB 픽셀) */
    void add(String api, String rarity, int[] argb, int w, int h) {
        if (argb == null || w <= 0 || h <= 0) return;
        Template t = new Template(api, rarity);
        t.v1 = vec(argb, w, h, N1);
        t.v = vec(argb, w, h, N);
        if (t.v1 == null || t.v == null) return; // 단색이라 비교할 모양이 없음
        ts.add(t);
    }

    /** 투명 정보가 없는 아이콘(지금 아이콘 파일은 모두 검은 바탕 webp)이면 「거의 검은 픽셀 = 바탕」으로 보고 비교에서 뺌.
     *  게임 카드에서는 아이콘 뒤가 검은색이 아닐 수 있어서. false 면 바탕까지 전체 정사각형을 비교.
     *  가짜 화면 시험(12/21): 켜면 60장 중 4장, 끄면 43장 맞힘(무늬 카드 위 바탕 없는 아이콘에서도 43장) → 기본은 끔.
     *  실제 캡처에서 바탕 때문에 틀리면 다시 시험해 볼 것 */
    static boolean DARK_IS_BG = false;
    /** 바탕으로 볼 밝기 (0~255): BG_LO 이하 = 바탕, BG_HI 이상 = 아이콘, 사이는 비율 */
    static float BG_LO = 14f, BG_HI = 40f;

    private static Vec vec(int[] argb, int w, int h, int n) {
        boolean opaque = true;
        for (int c : argb) if ((c >>> 24) < 250) { opaque = false; break; }
        if (opaque && DARK_IS_BG) {
            int[] a2 = new int[argb.length];
            for (int i = 0; i < argb.length; i++) {
                float l = luma(argb[i]);
                int al = (int) Math.max(0, Math.min(255, (l - BG_LO) / (BG_HI - BG_LO) * 255));
                a2[i] = (al << 24) | (argb[i] & 0xFFFFFF);
            }
            argb = a2;
        }
        float[] lum = new float[n * n], al = new float[n * n];
        for (int cy = 0; cy < n; cy++) for (int cx = 0; cx < n; cx++) {
            int x0 = cx * w / n, x1 = Math.max(x0 + 1, (cx + 1) * w / n), y0 = cy * h / n, y1 = Math.max(y0 + 1, (cy + 1) * h / n);
            double sa = 0, sl = 0; int cnt = 0;
            for (int y = y0; y < y1 && y < h; y++) for (int x = x0; x < x1 && x < w; x++) {
                int c = argb[y * w + x];
                double a = (c >>> 24) / 255.0;
                sa += a; sl += a * luma(c); cnt++;
            }
            int k = cy * n + cx;
            al[k] = cnt == 0 ? 0 : (float) (sa / cnt);
            lum[k] = sa <= 1e-6 ? 0 : (float) (sl / sa);
        }
        int m = 0;
        for (float a : al) if (a > 0.6f) m++;
        boolean all = m >= n * n * 0.97f || m < n * n / 6; // 투명이 거의 없거나(보통) 거의 다 투명 → 전체 칸
        int mm = all ? n * n : m;
        Vec v = new Vec();
        v.idx = new int[mm]; v.w = new float[mm];
        int j = 0;
        double mean = 0;
        for (int k = 0; k < n * n; k++) if (all || al[k] > 0.6f) { v.idx[j] = k; v.w[j] = lum[k]; mean += lum[k]; j++; }
        mean /= mm;
        double ss = 0;
        for (int i = 0; i < mm; i++) { v.w[i] -= mean; ss += v.w[i] * v.w[i]; }
        if (ss < 1e-6) return null;
        float inv = (float) (1 / Math.sqrt(ss));
        for (int i = 0; i < mm; i++) v.w[i] *= inv;
        return v;
    }

    static float luma(int c) { return 0.299f * ((c >> 16) & 255) + 0.587f * ((c >> 8) & 255) + 0.114f * (c & 255); }

    /** 화면 한 장 → 카드 3장 (왼쪽부터). only: 이 등급만 비교 (null 이면 전부) */
    Hit[] find(int[] argb, int w, int h, Set<String> only) {
        float f = h > WORK_H ? (float) WORK_H / h : 1f;
        int sw = Math.max(1, Math.round(w * f)), sh = Math.max(1, Math.round(h * f));
        long[] integ = integral(argb, w, h, sw, sh);
        List<Template> use = new ArrayList<>();
        for (Template t : ts) if (only == null || only.contains(t.rarity)) use.add(t);
        Hit[] out = new Hit[3];
        for (int k = 0; k < 3; k++) out[k] = card(integ, sw, sh, f, k, use);
        // 세 장은 보통 같은 등급 → 확실한 카드 2장 이상이 같은 등급이면, 나머지 카드는 그 등급 안에서 다시 찾아
        // 더 낫거나 거의 같으면 바꿈 (아이콘이 같은 「OO / OO+」처럼 등급만 다른 증강을 가리는 데 도움)
        if (only == null) {
            Map<String, Integer> cnt = new HashMap<>();
            for (Hit o : out) if (o.rarityOk && o.rarity != null) cnt.merge(o.rarity, 1, Integer::sum);
            String R = null;
            for (Map.Entry<String, Integer> e : cnt.entrySet()) if (e.getValue() >= 2) R = e.getKey();
            if (R != null) {
                List<Template> ur = new ArrayList<>();
                for (Template t : use) if (R.equals(t.rarity)) ur.add(t);
                for (int k = 0; k < 3; k++) {
                    if (R.equals(out[k].rarity) && !out[k].low) continue;
                    Hit h2 = card(integ, sw, sh, f, k, ur);
                    if (h2.api != null && (out[k].api == null || h2.score >= out[k].score - 0.03f)) out[k] = h2;
                }
            }
        }
        return out;
    }

    /** 잘라 본 한 자리 (거친 단계) */
    private static final class Spot { float x0, y0, s, best; int[] cand; }

    /** 카드 k 하나 */
    private Hit card(long[] integ, int sw, int sh, float f, int k, List<Template> use) {
        Hit res = new Hit();
        int T = use.size();
        if (T == 0) return res;
        float cx = sw / 2f + (k - 1) * CARD_DX * sh, cy = ICON_CY * sh, s0 = ICON_SIZE * sh;
        float rx = SEARCH_X * sh, ry = SEARCH_Y * sh;
        // ---- 1) 거칠게: 촘촘한 자리 × 모든 아이콘 (8×8) ----
        List<Spot> spots = new ArrayList<>();
        List<float[]> scores = new ArrayList<>();
        float[] cell = new float[N1 * N1];
        for (float sc : SCALES) {
            float s = s0 * sc;
            if (s < N1 * 2) continue;
            float step = Math.max(1f, s / 10f);
            for (float dy = -ry; dy <= ry + 0.01f; dy += step) for (float dx = -rx; dx <= rx + 0.01f; dx += step) {
                float x0 = cx + dx - s / 2, y0 = cy + dy - s / 2;
                if (x0 < 0 || y0 < 0 || x0 + s > sw || y0 + s > sh) continue;
                sample(integ, sw, x0, y0, s, N1, cell);
                float[] sc1 = new float[T];
                for (int t = 0; t < T; t++) sc1[t] = ncc(cell, use.get(t).v1);
                Spot p = new Spot(); p.x0 = x0; p.y0 = y0; p.s = s;
                spots.add(p); scores.add(sc1);
            }
        }
        if (spots.isEmpty()) return res;
        // 아이콘마다 이 카드 둘레 평균 점수 → 빼서 비교 (모양이 단순해 아무 데나 맞는 아이콘이 이기지 않게)
        float[] base = new float[T];
        for (float[] sc1 : scores) for (int t = 0; t < T; t++) base[t] += sc1[t];
        for (int t = 0; t < T; t++) base[t] /= spots.size();
        for (int i = 0; i < spots.size(); i++) {
            float[] sc1 = scores.get(i);
            float b = -9;
            for (int t = 0; t < T; t++) b = Math.max(b, sc1[t] - base[t]);
            spots.get(i).best = b;
        }
        // 좋은 자리 KEEP_SPOTS 곳 (서로 너무 가까우면 하나만)
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < spots.size(); i++) order.add(i);
        order.sort((a, b) -> Float.compare(spots.get(b).best, spots.get(a).best));
        List<Spot> keep = new ArrayList<>();
        for (int i : order) {
            Spot p = spots.get(i);
            boolean near = false;
            for (Spot q : keep) if (Math.abs(p.x0 + p.s / 2 - q.x0 - q.s / 2) < q.s * 0.15f && Math.abs(p.y0 + p.s / 2 - q.y0 - q.s / 2) < q.s * 0.15f && Math.abs(p.s - q.s) < q.s * 0.15f) near = true;
            if (near) continue;
            // 이 자리의 후보 증강 KEEP_TEMPL 개
            float[] sc1 = scores.get(i);
            Integer[] ti = new Integer[T];
            for (int t = 0; t < T; t++) ti[t] = t;
            java.util.Arrays.sort(ti, (a, b) -> Float.compare(sc1[b] - base[b], sc1[a] - base[a]));
            p.cand = new int[Math.min(KEEP_TEMPL, T)];
            for (int j = 0; j < p.cand.length; j++) p.cand[j] = ti[j];
            keep.add(p);
            if (keep.size() >= KEEP_SPOTS) break;
        }
        // ---- 2) 다듬기: 자리마다 둘레 ±2칸 × 배율 3개, 후보 증강만 (16×16) ----
        float[] cell2 = new float[N * N];
        float bestScore = -9;
        Spot bestSpot = null; float bx = 0, by = 0, bs = 0;
        for (Spot p : keep) {
            float pcx = p.x0 + p.s / 2, pcy = p.y0 + p.s / 2;
            for (float sc : new float[]{0.94f, 1f, 1.06f}) {
                float s = p.s * sc, step = Math.max(1f, p.s / 20f);
                for (int iy = -2; iy <= 2; iy++) for (int ix = -2; ix <= 2; ix++) {
                    float x0 = pcx + ix * step - s / 2, y0 = pcy + iy * step - s / 2;
                    if (x0 < 0 || y0 < 0 || x0 + s > sw || y0 + s > sh) continue;
                    sample(integ, sw, x0, y0, s, N, cell2);
                    int t1 = -1, t2 = -1; float b1 = -2, b2 = -2;
                    for (int t : p.cand) {
                        float v = ncc(cell2, use.get(t).v);
                        if (v > b1) { b2 = b1; t2 = t1; b1 = v; t1 = t; } else if (v > b2) { b2 = v; t2 = t; }
                    }
                    if (t1 >= 0 && b1 > bestScore) {
                        bestScore = b1;
                        Template w = use.get(t1);
                        res.api = w.api; res.rarity = w.rarity; res.score = b1;
                        res.second = t2 < 0 ? -1 : b2; res.secondApi = t2 < 0 ? null : use.get(t2).api;
                        res.x = Math.round(x0); res.y = Math.round(y0); res.size = Math.round(s);
                        bestSpot = p; bx = x0; by = y0; bs = s;
                    }
                }
            }
        }
        // 1등과 거의 같은 점수의 후보들 → 등급이 모두 같으면 등급은 확실
        if (bestSpot != null) {
            sample(integ, sw, bx, by, bs, N, cell2);
            res.rarityOk = res.score >= LOW_SCORE;
            for (int t : bestSpot.cand) {
                Template w = use.get(t);
                if (w.api.equals(res.api) || ncc(cell2, w.v) < res.score - LOW_MARGIN) continue;
                res.ties.add(w.api);
                if (w.rarity == null || !w.rarity.equals(res.rarity)) res.rarityOk = false;
            }
        }
        // 원래 화면 좌표로
        res.x = Math.round(res.x / f); res.y = Math.round(res.y / f); res.size = Math.round(res.size / f);
        res.low = res.api == null || res.score < LOW_SCORE || res.score - res.second < LOW_MARGIN;
        return res;
    }

    /** 정규화 상관: 템플릿은 이미 평균 0·제곱합 1 → 자른 칸 쪽만 그 칸들 안에서 평균·분산을 맞춤 */
    private static float ncc(float[] c, Vec t) {
        double sc = 0, sc2 = 0, sct = 0;
        int[] idx = t.idx; float[] w = t.w;
        for (int i = 0; i < idx.length; i++) { float v = c[idx[i]]; sc += v; sc2 += v * v; sct += v * w[i]; }
        double var = sc2 - sc * sc / idx.length;
        if (var < 1e-3) return -1;
        return (float) (sct / Math.sqrt(var));
    }

    /** (sw×sh 로 줄인) 밝기의 누적합. (sw+1)×(sh+1) */
    private static long[] integral(int[] argb, int w, int h, int sw, int sh) {
        long[] I = new long[(sw + 1) * (sh + 1)];
        for (int y = 0; y < sh; y++) {
            int oy0 = y * h / sh, oy1 = Math.max(oy0 + 1, (y + 1) * h / sh);
            long row = 0;
            for (int x = 0; x < sw; x++) {
                int ox0 = x * w / sw, ox1 = Math.max(ox0 + 1, (x + 1) * w / sw);
                // 줄인 한 칸 = 원래 칸들의 평균 (가로·세로 최대 2칸씩만 봐서 빠르게)
                float s = 0; int n = 0;
                for (int oy = oy0; oy < oy1 && oy < h; oy += Math.max(1, (oy1 - oy0) / 2))
                    for (int ox = ox0; ox < ox1 && ox < w; ox += Math.max(1, (ox1 - ox0) / 2)) { s += luma(argb[oy * w + ox]); n++; }
                row += Math.round(n == 0 ? 0 : s / n);
                I[(y + 1) * (sw + 1) + x + 1] = I[y * (sw + 1) + x + 1] + row;
            }
        }
        return I;
    }

    /** 누적합에서 (x0,y0) 크기 s 정사각형을 n×n 칸 평균으로 */
    private static void sample(long[] I, int sw, float x0, float y0, float s, int n, float[] out) {
        int W = sw + 1;
        for (int cy = 0; cy < n; cy++) {
            int ya = Math.round(y0 + cy * s / n), yb = Math.max(ya + 1, Math.round(y0 + (cy + 1) * s / n));
            for (int cx = 0; cx < n; cx++) {
                int xa = Math.round(x0 + cx * s / n), xb = Math.max(xa + 1, Math.round(x0 + (cx + 1) * s / n));
                long sum = I[yb * W + xb] - I[ya * W + xb] - I[yb * W + xa] + I[ya * W + xa];
                out[cy * n + cx] = (float) sum / ((xb - xa) * (yb - ya));
            }
        }
    }
}
