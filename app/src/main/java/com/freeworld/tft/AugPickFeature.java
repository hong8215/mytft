package com.freeworld.tft;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 증강 탭 → 「3개 비교」: 게임에서 증강 3개 중 하나를 고를 때, 세 증강의 성적을 나란히 보고 가장 좋은 것에 「추천」.
 *  - 아래 격자에서 누르면 위 비교 칸 3자리에 차례로 담김 (담긴 것을 또 누르면 빠짐, 칸의 ✕ 로도 뺌)
 *  - 칸을 누르면 증강 설명 (openAug)
 *  - 「화면에서 인식」(시험 기능): 화면을 한 장 찍어 카드 3장의 아이콘을 찾아 칸을 채움. 확실하지 않으면 「?」
 * 모양은 증강 탭·조합 목록과 같은 도우미·색만 씀
 */
final class AugPickFeature {
    static final String ID = "augpick";          // Prefs.screen 값

    /** 고정 조합 추천에 들어 있으면 평균 등수에서 이만큼 빼서 「추천」을 고름 [결정 필요: 0.1 이 적당한지] */
    static final float PIN_BONUS = 0.10f;

    private final Panel p;
    /** 비교 칸 (메모리에만, 패널을 닫았다 열어도 유지) */
    static final String[] slots = new String[3];
    /** 인식했지만 확실하지 않은 칸 → 「?」 */
    static final boolean[] unsure = new boolean[3];
    static final float[] score = {Float.NaN, Float.NaN, Float.NaN};
    /** 고른 등급 (silver/gold/prismatic), 몇 번째 증강 (0·1·2) — 직전 값을 기억 */
    static String rarity;
    static int order = -1;
    /** 칸 아래 한 줄 안내 (인식 진행·결과) */
    static String status;
    static boolean statusBad;

    private LinearLayout slotBox, rarBox;
    private TextView statusLine;
    private static final Handler main = new Handler(Looper.getMainLooper());

    AugPickFeature(Panel p) { this.p = p; }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("augpick", Context.MODE_PRIVATE); }

    private void loadPrefs() {
        if (rarity != null && order >= 0) return;
        SharedPreferences s = sp(p.ctx);
        rarity = s.getString("rarity", "gold");
        order = Math.max(0, Math.min(2, s.getInt("order", 0)));
    }

    private void savePrefs() { sp(p.ctx).edit().putString("rarity", rarity).putInt("order", order).apply(); }

    // ================= 자료 =================

    /** 증강 → 전문가 티어 (티어표 → 없으면 증강 자료의 티어) */
    private String tierOf(String api) {
        for (Data.AugTier t : p.data.augTiers) if (t.aug.equals(api)) return t.tier;
        Data.Aug a = p.data.augs.get(api);
        return a == null || a.tier == null ? "" : a.tier;
    }

    private static int tierRank(String t) { int i = "SABCD".indexOf(t == null || t.isEmpty() ? "?" : t.substring(0, 1)); return i < 0 ? 9 : i; }

    /** 몇 번째로 고를 때의 평균 등수 (자료에 있으면), 없으면 전체 평균. 통계가 없으면 NaN */
    private float effAvg(String api) {
        Data.AugStat s = p.data.augStats.get(api);
        if (s == null) return Float.NaN;
        if (s.picks != null && order < s.picks.length && s.picks[order] > 0) return s.picks[order];
        return s.avg;
    }

    private boolean hasOrderStat(Data.AugStat s) { return s != null && s.picks != null && order < s.picks.length && s.picks[order] > 0; }

    /**
     * 고정한 조합(Prefs.pins)의 추천 증강 → 증강 api → 조합 이름들.
     * 조합별 추천 증강 자료(Data.Comp 의 recAug 등, 다른 작업이 만드는 중)는 있으면 읽고, 없으면 프로 추천 증강(맨 위 등급)만 씀.
     * 자료 칸 이름이 바뀌어도 빌드가 깨지지 않게 리플렉션으로 읽음
     */
    private Map<String, List<String>> pinRecs() {
        Map<String, List<String>> out = new HashMap<>();
        for (String id : Prefs.pins) {
            Data.Comp c = p.data.byId.get(id);
            if (c == null) continue;
            List<String> as = new ArrayList<>();
            for (String fn : new String[]{"recAug", "recAugs", "ra"}) {
                try {
                    java.lang.reflect.Field f = Data.Comp.class.getDeclaredField(fn);
                    f.setAccessible(true);
                    collect(f.get(c), as);
                } catch (Exception ignored) {}
            }
            if (c.pro != null) for (Data.Pro pr : c.pro) if (pr.tierAugs != null && pr.tierAugs.length > 0) collect(pr.tierAugs[0], as);
            for (String a : as) {
                if (!p.data.augs.containsKey(a)) continue;
                List<String> l = out.get(a);
                if (l == null) out.put(a, l = new ArrayList<>());
                if (!l.contains(c.name)) l.add(c.name);
            }
        }
        return out;
    }

    private static void collect(Object o, List<String> out) {
        if (o == null) return;
        if (o instanceof String) out.add((String) o);
        else if (o instanceof Object[]) for (Object x : (Object[]) o) collect(x, out);
        else if (o instanceof Iterable) for (Object x : (Iterable<?>) o) collect(x, out);
        else if (o instanceof Map) for (Object x : ((Map<?, ?>) o).keySet()) collect(x, out);
    }

    /** 담긴 칸 중 「추천」 칸 (2개 이상 담겼을 때만, 없으면 -1) */
    private int bestSlot(Map<String, List<String>> pr) {
        int filled = 0, best = -1;
        float bv = Float.MAX_VALUE;
        boolean anyStat = false;
        for (String a : slots) if (a != null && !Float.isNaN(effAvg(a))) anyStat = true;
        for (int i = 0; i < 3; i++) {
            String a = slots[i];
            if (a == null) continue;
            filled++;
            float v;
            if (anyStat) {
                v = effAvg(a);
                if (Float.isNaN(v)) continue; // 통계가 있는 것끼리만 비교
                if (pr.containsKey(a)) v -= PIN_BONUS;
            } else v = tierRank(tierOf(a)) - (pr.containsKey(a) ? 0.5f : 0f); // 셋 다 통계 없음 → 티어로
            if (v < bv - 1e-4f) { bv = v; best = i; }
            else if (Math.abs(v - bv) <= 1e-4f) best = -2; // 같으면 못 정함
        }
        return filled >= 2 && best >= 0 ? best : -1;
    }

    // ================= 화면 =================

    void render() {
        loadPrefs();
        Data d = p.data;
        LinearLayout v = Ui.col(p.ctx);

        // 머리줄: ‹ 증강 3개 비교 / 설명 … [화면에서 인식] ✕
        LinearLayout h = p.header();
        h.addView(p.circleBtn("‹", x -> p.goBack()), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        LinearLayout nc = Ui.col(p.ctx);
        nc.addView(Ui.line(p.ctx, "증강 3개 비교", 16, Ui.TX, true));
        TextView sub = Ui.line(p.ctx, "아래에서 눌러 담기 · 칸을 누르면 설명", 11, Ui.TX2, false);
        sub.setPadding(0, Ui.dp(3), 0, 0);
        nc.addView(sub);
        h.addView(nc, Ui.lpw(0, -2, 1));
        TextView rec = Ui.button(p.ctx, "화면에서 인식");
        rec.setOnClickListener(x -> recognize());
        h.addView(rec, Ui.margins(Ui.lp(-2, -2), 6, 0, 8, 0));
        h.addView(p.circleBtn("✕", x -> p.svc.closePanel()));
        v.addView(h);

        // 고정 영역: 몇 번째 증강 + 비우기 / 비교 칸 3개 / 안내 한 줄
        LinearLayout top = Ui.col(p.ctx);
        top.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(4));
        LinearLayout or = Ui.row(p.ctx);
        or.addView(Ui.line(p.ctx, "몇 번째 증강", 12, Ui.TX2, true), Ui.margins(Ui.lp(-2, -2), 2, 0, 8, 0));
        String[] on = {"1번째", "2번째", "3번째"};
        for (int i = 0; i < 3; i++) {
            final int k = i;
            TextView c = Ui.chip(p.ctx, on[i], i == order);
            c.setOnClickListener(x -> { order = k; savePrefs(); p.render(); });
            or.addView(c, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        or.addView(new View(p.ctx), Ui.lpw(0, 1, 1));
        TextView clr = Ui.line(p.ctx, "비우기", 12, Ui.TX2, false);
        clr.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(4), Ui.dp(6));
        clr.setOnClickListener(x -> { for (int i = 0; i < 3; i++) { slots[i] = null; unsure[i] = false; score[i] = Float.NaN; } status = null; refreshSlots(); if (p.tierRefresh != null) p.tierRefresh.run(); });
        or.addView(clr);
        top.addView(p.hscroll(or));
        slotBox = Ui.row(p.ctx);
        slotBox.setGravity(Gravity.TOP);
        top.addView(slotBox, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        statusLine = Ui.text(p.ctx, "", 11, Ui.TX3, false);
        statusLine.setPadding(Ui.dp(2), Ui.dp(5), 0, 0);
        statusLine.setOnClickListener(x -> statusClicked());
        top.addView(statusLine);
        v.addView(top);

        // 스크롤 영역: 등급 칩 / 검색칸 / 증강 격자
        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = Ui.col(p.ctx);
        body.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        sv.addView(body);
        LinearLayout ctl = Ui.col(p.ctx);
        ctl.setPadding(Ui.dp(2), 0, Ui.dp(2), 0);
        rarBox = Ui.row(p.ctx);
        ctl.addView(rarBox);
        ctl.addView(p.nameFilter("증강 이름 검색 (초성 가능)"), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        body.addView(ctl, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        Widgets.Flow grid = new Widgets.Flow(p.ctx, 5, 5);
        body.addView(grid);
        TextView empty = p.note("조건에 맞는 증강이 없습니다.");
        body.addView(empty);
        p.tierRefresh = () -> { drawRarity(); drawGrid(grid, empty); };
        p.tierRefresh.run();
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
        refreshSlots();
        if (d.augs.isEmpty()) statusLine.setText("이 데이터에는 증강이 없습니다.");
    }

    private void drawRarity() {
        rarBox.removeAllViews();
        String[][] rar = {{"silver", "실버"}, {"gold", "골드"}, {"prismatic", "프리즘"}};
        for (String[] r : rar) {
            TextView c = Ui.chip(p.ctx, r[1], r[0].equals(rarity));
            c.setOnClickListener(x -> { rarity = r[0]; savePrefs(); if (p.tierRefresh != null) p.tierRefresh.run(); });
            rarBox.addView(c, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
    }

    private int slotOf(String api) { for (int i = 0; i < 3; i++) if (api.equals(slots[i])) return i; return -1; }

    /** 격자: 고른 등급 + 검색어, 티어 순 → 평균 등수 순. 담긴 것은 파란 테두리 */
    private void drawGrid(Widgets.Flow grid, TextView empty) {
        grid.removeAllViews();
        Data d = p.data;
        List<String> rows = new ArrayList<>();
        Map<String, String> tiers = new HashMap<>();
        for (Data.Aug a : d.augs.values()) {
            if (!rarity.equals(a.rarity) || a.api.contains("HeroAugment")) continue;
            if (!p.nameMatch(a.name)) continue;
            rows.add(a.api);
            tiers.put(a.api, tierOf(a.api));
        }
        rows.sort((x, y) -> {
            int t = tierRank(tiers.get(x)) - tierRank(tiers.get(y));
            if (t != 0) return t;
            float ax = effAvg(x), ay = effAvg(y);
            if (!Float.isNaN(ax) || !Float.isNaN(ay)) return Float.compare(Float.isNaN(ax) ? 9 : ax, Float.isNaN(ay) ? 9 : ay);
            return d.augs.get(x).name.compareTo(d.augs.get(y).name);
        });
        for (String api : rows) {
            Data.Aug da = d.augs.get(api);
            boolean in = slotOf(api) >= 0;
            LinearLayout chip = Ui.row(p.ctx);
            int rc = Panel.rarityColor(da.rarity);
            chip.setBackground(in ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 7) : Ui.roundStroke((rc & 0x00FFFFFF) | 0x22000000, (rc & 0x00FFFFFF) | 0x99000000, 7));
            chip.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(8), Ui.dp(3));
            Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 26, false);
            Widgets.IconRow.E en = new Widgets.IconRow.E();
            en.b = p.augIcon(api); en.label = da.name; en.border = rc;
            ic.es.add(en);
            chip.addView(ic);
            chip.addView(Ui.line(p.ctx, " " + da.name, 12.5f, in ? Ui.AC : Ui.TX, in));
            String t = tiers.get(api);
            if (t != null && !t.isEmpty()) chip.addView(Ui.line(p.ctx, "  " + t, 11, Ui.tierColor(t), true));
            chip.setOnClickListener(x -> toggle(api));
            grid.addView(chip);
        }
        empty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
    }

    /** 격자에서 누름: 담겨 있으면 빼고, 아니면 빈 칸(없으면 「?」 칸)에 담음 */
    private void toggle(String api) {
        int at = slotOf(api);
        if (at >= 0) { clearSlot(at); return; }
        int k = -1;
        for (int i = 0; i < 3 && k < 0; i++) if (slots[i] == null) k = i;
        for (int i = 0; i < 3 && k < 0; i++) if (unsure[i]) k = i; // 인식이 확실하지 않은 칸을 고쳐 넣음
        if (k < 0) { setStatus("3칸이 다 찼습니다. 칸의 ✕ 나 아래 담긴 증강을 눌러 빼 주세요.", true); return; }
        slots[k] = api; unsure[k] = false; score[k] = Float.NaN;
        status = null;
        refreshSlots();
        if (p.tierRefresh != null) p.tierRefresh.run();
    }

    private void clearSlot(int i) {
        slots[i] = null; unsure[i] = false; score[i] = Float.NaN;
        refreshSlots();
        if (p.tierRefresh != null) p.tierRefresh.run();
    }

    private void setStatus(String s, boolean bad) { status = s; statusBad = bad; if (statusLine != null) showStatus(); }

    private void showStatus() {
        statusLine.setText(status == null ? "" : status);
        statusLine.setTextColor(statusBad ? Ui.BAD : Ui.TX3);
        statusLine.setVisibility(status == null ? View.GONE : View.VISIBLE);
    }

    /** 비교 칸 3개를 다시 그림 (화면 전체를 다시 그리지 않아 검색칸·스크롤이 그대로) */
    private void refreshSlots() {
        if (slotBox == null) return;
        slotBox.removeAllViews();
        Map<String, List<String>> pr = pinRecs();
        int best = bestSlot(pr);
        for (int i = 0; i < 3; i++) slotBox.addView(slotView(i, i == best, pr), Ui.margins(Ui.lpw(0, -2, 1), 0, 0, i < 2 ? 6 : 0, 0));
        // 안내: 인식 결과·진행이 없으면 자료 기준
        if (status == null) {
            Data d = p.data;
            boolean anyOrder = false;
            for (String a : slots) if (a != null && hasOrderStat(d.augStats.get(a))) anyOrder = true;
            String basis = d.augStats.isEmpty() ? "증강 통계가 이 데이터에 없어 티어만 비교합니다."
                    : Data.rankName(d.augStatRank) + " 최근 " + d.augStatDays + "일" + (anyOrder ? " · 큰 숫자는 " + (order + 1) + "번째로 골랐을 때 평균 등수" : " · 큰 숫자는 평균 등수");
            statusLine.setText(basis + (pr.isEmpty() ? "" : " · 📌 = 고정한 조합의 추천 증강"));
            statusLine.setTextColor(Ui.TX3);
            statusLine.setVisibility(View.VISIBLE);
        } else showStatus();
    }

    private View slotView(int i, boolean best, Map<String, List<String>> pr) {
        Data d = p.data;
        String api = slots[i];
        LinearLayout c = Ui.col(p.ctx);
        c.setPadding(Ui.dp(7), Ui.dp(6), Ui.dp(5), Ui.dp(7));
        c.setBackground(best ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 10) : Ui.round(Ui.BG2, 10));
        c.setMinimumHeight(Ui.dp(92));
        if (api == null || !d.augs.containsKey(api)) {
            c.setGravity(Gravity.CENTER);
            TextView e = Ui.line(p.ctx, (i + 1) + "번 칸", 12, Ui.TX3, true);
            e.setGravity(Gravity.CENTER);
            c.addView(e);
            TextView e2 = Ui.text(p.ctx, "아래에서 눌러 담기", 10.5f, Ui.TX3, false);
            e2.setGravity(Gravity.CENTER);
            e2.setPadding(0, Ui.dp(3), 0, 0);
            c.addView(e2);
            return c;
        }
        Data.Aug da = d.augs.get(api);
        // 1줄: 아이콘 + 이름(두 줄까지) + ✕
        LinearLayout r1 = Ui.row(p.ctx);
        r1.setGravity(Gravity.TOP);
        Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 28, false);
        Widgets.IconRow.E en = new Widgets.IconRow.E();
        en.b = p.augIcon(api); en.label = da.name; en.border = Panel.rarityColor(da.rarity);
        ic.es.add(en);
        r1.addView(ic);
        TextView nm = Ui.text(p.ctx, da.name, 12, Ui.TX, true);
        nm.setMaxLines(2);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nm.setPadding(Ui.dp(5), Ui.dp(1), Ui.dp(2), 0);
        r1.addView(nm, Ui.lpw(0, -2, 1));
        TextView x = Ui.line(p.ctx, "✕", 12, Ui.TX3, false);
        x.setPadding(Ui.dp(5), 0, Ui.dp(3), Ui.dp(4));
        x.setOnClickListener(v -> clearSlot(i));
        r1.addView(x);
        c.addView(r1);

        // 숫자: 평균 등수 (몇 번째 자료가 있으면 그 숫자) / 승률·순방률. 통계가 없으면 티어 + 「통계 없음」
        Data.AugStat s = d.augStats.get(api);
        String tier = tierOf(api);
        LinearLayout r2 = Ui.row(p.ctx);
        r2.setGravity(Gravity.BOTTOM);
        if (s != null) {
            float a = effAvg(api);
            r2.addView(Ui.line(p.ctx, Ui.f2(a), 16, Ui.avgColor(a), true));
            TextView al = Ui.line(p.ctx, hasOrderStat(s) ? " " + (order + 1) + "번째" : " 평균", 10, Ui.TX3, false);
            al.setPadding(0, 0, 0, Ui.dp(1));
            r2.addView(al, Ui.lpw(0, -2, 1));
        } else {
            r2.addView(Ui.line(p.ctx, "통계 없음", 12, Ui.TX3, true), Ui.lpw(0, -2, 1));
        }
        if (!tier.isEmpty()) r2.addView(Ui.tag(p.ctx, tier, Ui.tierColor(tier)));
        c.addView(r2, Ui.margins(Ui.lp(-1, -2), 0, 5, 0, 0));
        if (s != null) {
            TextView st = Ui.line(p.ctx, "승률 " + Ui.pct0(s.win) + " · 순방 " + Ui.pct0(s.top4), 10.5f, Ui.TX2, false);
            st.setPadding(0, Ui.dp(2), 0, 0);
            c.addView(st);
            if (hasOrderStat(s)) {
                TextView all = Ui.line(p.ctx, "전체 평균 " + Ui.f2(s.avg), 10, Ui.TX3, false);
                all.setPadding(0, Ui.dp(2), 0, 0);
                c.addView(all);
            }
        }
        // 표시: 추천 / 고정 조합 추천 / 인식 「?」
        LinearLayout tags = Ui.row(p.ctx);
        if (best) tags.addView(Ui.tag(p.ctx, "추천", Ui.GOOD), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
        List<String> pc = pr.get(api);
        if (pc != null) tags.addView(Ui.tag(p.ctx, "📌 " + pc.get(0) + (pc.size() > 1 ? " 외 " + (pc.size() - 1) : ""), Ui.AC), Ui.lpw(0, -2, 1));
        if (unsure[i]) tags.addView(Ui.tag(p.ctx, "? 확인", Ui.MID), Ui.margins(Ui.lp(-2, -2), 4, 0, 0, 0));
        if (tags.getChildCount() > 0) c.addView(tags, Ui.margins(Ui.lp(-1, -2), 0, 5, 0, 0));
        c.setOnClickListener(v -> p.openAug(api));
        return c;
    }

    // ================= 화면에서 인식 (시험 기능) =================

    /** 아이콘 비교용 (데이터가 바뀌면 다시 만듦) */
    private static AugRecognizer rec;
    private static String recFor;

    private static final String MSG_A11Y_OFF = "설정 → 접근성에서 MyTFT를 켜 주세요 (여기를 누르면 열립니다)";
    private static final String MSG_OLD_ANDROID = "안드로이드 11 이상에서만 됩니다";

    /** 안내 줄을 눌렀을 때: 접근성 꺼짐 안내면 접근성 설정을 엶 (오버레이에서 여니 새 작업으로) */
    private void statusClicked() {
        if (!MSG_A11Y_OFF.equals(status)) return;
        try {
            p.svc.startActivity(new android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            setStatus("접근성 설정을 열지 못했습니다. 설정 → 접근성에서 직접 켜 주세요", true);
        }
    }

    private void recognize() {
        OverlayService svc = p.svc;
        Context app = svc.getApplicationContext();
        // 접근성 서비스로 찍음 (안드로이드 11+). 꺼져 있으면 안내만 — 안내 줄을 누르면 접근성 설정이 열림
        if (!CaptureA11yService.supported()) { setStatus(MSG_OLD_ANDROID, true); return; }
        if (!CaptureA11yService.on()) { setStatus(MSG_A11Y_OFF, true); return; }
        setStatus("화면을 찍는 중…", false);
        CaptureA11yService.capture(svc, (px, w, h, err) -> {
            // 성공은 백그라운드 스레드(fw-capture)에서 불림 → 인식·aug_capture.png 저장 모두 메인 스레드 밖. 실패는 메인일 수도 있어 done() 이 main 으로 넘김
            if (err != null) { done(err, true); return; }
            main.post(() -> { status = "인식하는 중…"; statusBad = false; reshow(); });
            try {
                Data d = Data.get(app);
                AugRecognizer r = recognizer(d);
                saveDebug(app, px, w, h);
                AugRecognizer.Hit[] hs = r.find(px, w, h, null);
                main.post(() -> apply(d, hs));
            } catch (Throwable e) {
                done("인식하지 못했습니다 (" + e.getClass().getSimpleName() + ")", true);
            }
        });
    }

    private static synchronized AugRecognizer recognizer(Data d) {
        // 데이터를 메모리에서 내렸다가 다시 읽어도(같은 날짜·시각·증강 수) 아이콘 361개를 다시 읽지 않게 객체가 아니라 내용으로 비교
        String key = d.date + "|" + d.time + "|" + d.augs.size();
        if (rec != null && key.equals(recFor)) return rec;
        AugRecognizer r = new AugRecognizer();
        for (Data.Aug a : d.augs.values()) {
            if (a.api.contains("HeroAugment")) continue;
            // 원본(다시 칠하지 않은) 아이콘: 밝기 모양만 비교하므로 등급 색과 상관없음.
            // 캐시에 넣지 않음(peek): 넣으면 목록의 유닛·아이템 아이콘이 밀려남. 비교용 작은 값만 남기고 그림은 버림
            Bitmap b = Icons.peek('a', a.api);
            if (b == null) continue;
            int w = b.getWidth(), h = b.getHeight();
            int[] px = new int[w * h];
            b.getPixels(px, 0, w, 0, 0, w, h);
            r.add(a.api, a.rarity, px, w, h);
        }
        rec = r; recFor = key;
        return r;
    }

    /** 맞추기용: 마지막으로 찍은 화면을 앱 폴더(Android/data/…/files/aug_capture.png)에 남김 → PC 시험 도구로 확인 */
    private static void saveDebug(Context c, int[] px, int w, int h) {
        try {
            java.io.File dir = c.getExternalFilesDir(null);
            if (dir == null) return;
            Bitmap bm = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
            try (java.io.FileOutputStream fo = new java.io.FileOutputStream(new java.io.File(dir, "aug_capture.png"))) { bm.compress(Bitmap.CompressFormat.PNG, 100, fo); }
            bm.recycle();
        } catch (Exception ignored) {}
    }

    private static void done(String msg, boolean bad) {
        main.post(() -> {
            status = msg; statusBad = bad;
            reshow();
        });
    }

    /** 인식 결과를 칸에 채움. 등급은 가장 많이 나온 등급으로 */
    private static void apply(Data d, AugRecognizer.Hit[] hs) {
        Map<String, Integer> rc = new LinkedHashMap<>();
        StringBuilder sb = new StringBuilder("인식 (시험) · 비슷함 ");
        int low = 0;
        for (int i = 0; i < 3; i++) {
            AugRecognizer.Hit h = hs[i];
            slots[i] = h.api != null && d.augs.containsKey(h.api) ? h.api : null;
            unsure[i] = slots[i] == null || h.low;
            score[i] = h.score;
            if (unsure[i]) low++;
            if (h.rarity != null) rc.merge(h.rarity, 1, Integer::sum);
            sb.append(i == 0 ? "" : " · ").append(slots[i] == null ? "-" : String.format(Locale.ROOT, "%.2f", h.score)).append(unsure[i] ? "?" : "");
        }
        // 같은 칸에 같은 증강이 두 번 → 점수 낮은 쪽을 「?」로
        for (int i = 0; i < 3; i++) for (int j = i + 1; j < 3; j++)
            if (slots[i] != null && slots[i].equals(slots[j])) { int k = score[i] < score[j] ? i : j; unsure[k] = true; }
        String top = null; int tn = 0;
        for (Map.Entry<String, Integer> e : rc.entrySet()) if (e.getValue() > tn) { tn = e.getValue(); top = e.getKey(); }
        if (top != null) rarity = top;
        // 아이콘이 똑같은 증강(예: 「OO」와 「OO+」)은 아이콘만으로 못 가림 → 「또는」으로 알려 줌
        for (int i = 0; i < 3; i++) {
            if (!unsure[i] || slots[i] == null || hs[i].ties.isEmpty()) continue;
            StringBuilder alt = new StringBuilder();
            for (String t : hs[i].ties) { Data.Aug a = d.augs.get(t); if (a != null && alt.length() < 40) alt.append(alt.length() > 0 ? ", " : "").append(a.name); }
            if (alt.length() > 0) sb.append("\n").append(i + 1).append("번 칸: ").append(d.augs.get(slots[i]).name).append(" 또는 ").append(alt);
        }
        if (low > 0) sb.append("\n「?」 칸은 아래에서 맞는 증강을 눌러 고쳐 주세요");
        status = sb.toString(); statusBad = false;
        reshow();
    }

    /** 결과를 보여 줌: 패널이 닫혔으면(허락 창을 누르며 닫힌 경우 등) 이 화면으로 다시 엶 */
    private static void reshow() {
        OverlayService svc = OverlayService.running;
        if (svc == null) return;
        if (!ID.equals(Prefs.screen)) Prefs.screen = ID;
        if (svc.panel == null) svc.openPanel();
        else svc.panel.render();
    }
}
