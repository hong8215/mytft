package com.freeworld.tft;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.Calendar;

/** 전적(사람 상세) 화면에서 쓰는 작은 그림 View: 티어 그래프, 특성 단계 육각 배지 */
final class ProfileViews {
    private ProfileViews() {}

    static final String[] TIERS = {"IRON", "BRONZE", "SILVER", "GOLD", "PLATINUM", "EMERALD", "DIAMOND"};
    /** 마스터 이상은 LP 만 이어서 셈 (다이아 I 100 LP = 마스터 0 LP) */
    static final int MASTER_BASE = TIERS.length * 400;

    /** 티어·단계·LP → 그래프 높이 값 (아이언 IV 0 LP = 0, 한 단계 = 100). 모르면 -1 */
    static int value(String tier, String rank, int lp) {
        if ("MASTER".equals(tier) || "GRANDMASTER".equals(tier) || "CHALLENGER".equals(tier)) return MASTER_BASE + Math.max(0, lp);
        for (int i = 0; i < TIERS.length; i++) {
            if (!TIERS[i].equals(tier)) continue;
            int r;
            switch (rank == null ? "" : rank) { case "I": r = 3; break; case "II": r = 2; break; case "III": r = 1; break; default: r = 0; }
            return i * 400 + r * 100 + Math.max(0, Math.min(99, lp));
        }
        return -1;
    }

    /** 격자선 이름: 「Silver 4」, 마스터 위는 「Master 200」 — 아래 눈금(LeaderboardFeature.tierName)과 같은 영어로 (12-28 사용자) */
    static String levelName(int v) {
        String m = LeaderboardFeature.tierName("MASTER");
        if (v >= MASTER_BASE) return v == MASTER_BASE ? m : m + " " + (v - MASTER_BASE);
        int i = Math.max(0, Math.min(TIERS.length - 1, v / 400));
        int r = (v % 400) / 100;
        return LeaderboardFeature.tierName(TIERS[i]) + " " + (4 - r);
    }

    private static float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v * Ui.scale, android.content.res.Resources.getSystem().getDisplayMetrics());
    }

    /** 티어·LP 꺾은선 (오래된 것 → 최근). 점을 누르거나 옆으로 끌면 그 시점 티어·LP·시각 */
    static final class TierGraph extends View {
        interface OnPick { void on(int i); }
        private final long[] t; private final int[] v; private final String[] lab;
        private int sel; private final OnPick cb;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
                grid = new Paint(), text = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG),
                tipBg = new Paint(Paint.ANTI_ALIAS_FLAG), tipTx = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path(), area = new Path();
        private float left, right, top, bottom, downX, downY; private boolean dragging;
        private int lo, hi;
        private final int slop;

        TierGraph(Context c, long[] t, int[] v, String[] lab, int sel, OnPick cb) {
            super(c);
            this.t = t; this.v = v; this.lab = lab; this.sel = sel; this.cb = cb;
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
            line.setStyle(Paint.Style.STROKE); line.setStrokeWidth(Ui.dp(2)); line.setColor(Ui.AC);
            line.setStrokeJoin(Paint.Join.ROUND); line.setStrokeCap(Paint.Cap.ROUND);
            fill.setStyle(Paint.Style.FILL); fill.setColor((Ui.AC & 0x00FFFFFF) | 0x22000000);
            grid.setColor(Ui.LN); grid.setStrokeWidth(Math.max(1, Ui.dp(0.7f)));
            text.setColor(Ui.TX3); text.setTextSize(sp(10));
            dot.setColor(Ui.AC);
            tipBg.setColor(Ui.BG3);
            tipTx.setColor(Ui.TX); tipTx.setTextSize(sp(10.5f)); tipTx.setFakeBoldText(true);
            int mn = Integer.MAX_VALUE, mx = Integer.MIN_VALUE;
            for (int x : v) { mn = Math.min(mn, x); mx = Math.max(mx, x); }
            lo = (int) Math.floor((mn - 25) / 100.0) * 100; hi = (int) Math.ceil((mx + 25) / 100.0) * 100;
            if (lo < 0) lo = 0;
            if (hi - lo < 200) hi = lo + 200;
        }

        private float x(int i) { return v.length < 2 ? left : left + (getWidth() - left - right) * i / (float) (v.length - 1); }
        private float y(int val) { return top + (getHeight() - top - bottom) * (hi - val) / (float) (hi - lo); }

        private static String date(long ms, boolean time) {
            Calendar c = Calendar.getInstance(); c.setTimeInMillis(ms);
            String d = (c.get(Calendar.MONTH) + 1) + "월 " + c.get(Calendar.DAY_OF_MONTH) + "일";
            return time ? d + String.format(java.util.Locale.ROOT, " %02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)) : d;
        }

        @Override protected void onDraw(Canvas cv) {
            if (v.length == 0) return;
            int step = 100;
            while ((hi - lo) / step > 5) step *= 2;
            int g0 = (int) Math.ceil(lo / (double) step) * step;
            float lw = 0;
            for (int g = g0; g <= hi; g += step) lw = Math.max(lw, text.measureText(levelName(g)));
            left = lw + Ui.dp(6); right = Ui.dp(6); top = Ui.dp(24); bottom = Ui.dp(18);
            Paint.FontMetrics fm = text.getFontMetrics();
            float th = -fm.ascent;
            // 격자 + 왼쪽 티어 이름
            text.setTextAlign(Paint.Align.RIGHT);
            for (int g = g0; g <= hi; g += step) {
                float yy = y(g);
                cv.drawLine(left, yy, getWidth() - right, yy, grid);
                cv.drawText(levelName(g), left - Ui.dp(5), yy + th / 2 - Ui.dp(1), text);
            }
            // 선 + 아래 옅은 칠
            path.reset(); area.reset();
            for (int i = 0; i < v.length; i++) {
                float xx = x(i), yy = y(v[i]);
                if (i == 0) { path.moveTo(xx, yy); area.moveTo(xx, getHeight() - bottom); area.lineTo(xx, yy); }
                else { path.lineTo(xx, yy); area.lineTo(xx, yy); }
            }
            area.lineTo(x(v.length - 1), getHeight() - bottom); area.close();
            cv.drawPath(area, fill);
            cv.drawPath(path, line);
            if (v.length <= 60) for (int i = 0; i < v.length; i++) cv.drawCircle(x(i), y(v[i]), Ui.dp(2), dot);
            cv.drawCircle(x(v.length - 1), y(v[v.length - 1]), Ui.dp(3.5f), dot);
            // 아래 날짜 (겹치지 않게 최대 4개)
            float lastEnd = -1e9f; String lastTxt = null;
            int[] idx = {0, (v.length - 1) / 3, (v.length - 1) * 2 / 3, v.length - 1};
            text.setTextAlign(Paint.Align.LEFT);
            for (int i : idx) {
                String s = date(t[i], false);
                if (s.equals(lastTxt)) continue;
                float w = text.measureText(s);
                float sx = Math.max(left, Math.min(getWidth() - right - w, x(i) - w / 2));
                if (sx < lastEnd + Ui.dp(6)) continue;
                cv.drawText(s, sx, getHeight() - Ui.dp(4), text);
                lastEnd = sx + w; lastTxt = s;
            }
            // 고른 점
            if (sel >= 0 && sel < v.length) {
                float xx = x(sel), yy = y(v[sel]);
                cv.drawLine(xx, top - Ui.dp(4), xx, getHeight() - bottom, grid);
                cv.drawCircle(xx, yy, Ui.dp(4.5f), dot);
                String s = lab[sel] + " · " + date(t[sel], true);
                float w = tipTx.measureText(s), pad = Ui.dp(6);
                float bx = Math.max(0, Math.min(getWidth() - w - pad * 2, xx - w / 2 - pad));
                cv.drawRoundRect(new RectF(bx, 0, bx + w + pad * 2, Ui.dp(19)), Ui.dp(5), Ui.dp(5), tipBg);
                Paint.FontMetrics f2 = tipTx.getFontMetrics();
                cv.drawText(s, bx + pad, Ui.dp(19) / 2f - (f2.ascent + f2.descent) / 2, tipTx);
            }
        }

        private void pick(float px) {
            if (v.length == 0) return;
            float w = getWidth() - left - right;
            int i = v.length < 2 ? 0 : Math.round((px - left) / w * (v.length - 1));
            i = Math.max(0, Math.min(v.length - 1, i));
            if (i != sel) { sel = i; if (cb != null) cb.on(i); invalidate(); }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX(); downY = e.getY(); dragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging && Math.abs(e.getX() - downX) > slop && Math.abs(e.getX() - downX) > Math.abs(e.getY() - downY)) {
                        dragging = true;
                        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    if (dragging) pick(e.getX());
                    return true;
                case MotionEvent.ACTION_UP:
                    if (dragging || Math.abs(e.getY() - downY) < slop) { pick(e.getX()); performClick(); }
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    return true;
            }
            return super.onTouchEvent(e);
        }

        @Override public boolean performClick() { return super.performClick(); }
    }

    /** 특성 단계 육각 배지 (뾰족한 쪽이 위) — 색 = Ui.traitColor */
    static final class Hex extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        Hex(Context c, int color) { super(c); p.setColor(color); }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2, r = Math.min(w, h) / 2f;
            path.reset();
            for (int k = 0; k < 6; k++) {
                double a = Math.toRadians(60 * k - 90);
                float px = cx + (float) (r * Math.cos(a)), py = cy + (float) (r * Math.sin(a));
                if (k == 0) path.moveTo(px, py); else path.lineTo(px, py);
            }
            path.close();
            cv.drawPath(path, p);
        }
    }
}
