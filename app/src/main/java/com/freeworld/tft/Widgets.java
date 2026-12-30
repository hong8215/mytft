package com.freeworld.tft;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 직접 그리는 가벼운 뷰들: 아이콘 줄, 헥스 보드, 줄바꿈 배치 */
final class Widgets {

    static final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    static final TextPaint txt = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    static { stroke.setStyle(Paint.Style.STROKE); }

    /** 유닛/아이템 아이콘을 한 줄(넘치면 줄바꿈)로 그립니다. */
    static final class IconRow extends View {
        static final class E {
            Bitmap b; String label; int border; int stars; Bitmap[] items; boolean hl; int hlColor; String sub; int subColor; Bitmap badge;
            /** 해금 유닛: 왼쪽 위 자물쇠 */
            boolean lock;
            /** 누를 때 넘길 것: kind = 'u' 유닛 / 'i' 아이템 / 'a' 증강, api = 이름. itemApis = 아래 작은 아이템 아이콘들 (items 와 같은 순서) */
            char kind; String api; String[] itemApis;
            /** 그릴 때마다 줄이지 않게 「…」로 줄인 이름을 기억 (폭·글자 크기가 같으면 다시 씀) */
            CharSequence nameCut; float nameCutW = -1, nameCutTs = -1; String nameCutSrc;
            CharSequence cutName(float w, float ts) {
                if (nameCut == null || nameCutW != w || nameCutTs != ts || nameCutSrc != label) {
                    nameCut = TextUtils.ellipsize(label, txt, w, TextUtils.TruncateAt.END);
                    nameCutW = w; nameCutTs = ts; nameCutSrc = label;
                }
                return nameCut;
            }
        }
        /** 별 문자열 (★★, ★★★ …) — 그릴 때마다 만들지 않게 미리 */
        private static final String[] STARS = {"", "★", "★★", "★★★", "★★★★", "★★★★★"};
        private static String stars(int n) {
            if (n >= 0 && n < STARS.length) return STARS[n];
            StringBuilder s = new StringBuilder(); for (int k = 0; k < n; k++) s.append('★'); return s.toString();
        }
        /** 아이콘 하나를 눌렀을 때 (유닛 아래 작은 아이템을 누르면 그 아이템) */
        interface Tap { void on(char kind, String api); }
        /** null(기본)이면 누름을 받지 않음 → 줄 전체 누름 등 바깥 동작이 그대로 */
        Tap tap;
        private int downIdx = -1, downSub = -1;
        private float downX, downY;
        final List<E> es = new ArrayList<>();
        final float base; float size; final boolean labels; int gap;
        /** true면 줄을 바꾸지 않고, 넘칠 때 아이콘을 줄여 한 줄에 모두 넣음 (덱 9개 등) */
        boolean oneLine = false;
        /** true면 초상화(+아이템) 아래에 이름을 작게 한 줄로 (초상화 폭을 넘으면 …). labels 보다 작은 글씨·좁은 줄 */
        boolean smallNames = false;
        private int cols = 1;
        private final RectF r = new RectF();
        private final Rect src = new Rect();

        IconRow(Context c, float sizeDp, boolean labels) {
            super(c);
            this.base = this.size = Ui.dp(sizeDp); this.labels = labels; this.gap = Ui.dp(4);
        }

        /** true면 별이 없어도 별 자리(위 8dp)를 비워 둠 — 별 있는 칸·없는 칸이 섞인 줄에서 아이콘 높이를 맞출 때 (12-22) */
        boolean starRoom = false;
        private boolean anyStars() { if (starRoom) return true; for (E e : es) if (e.stars > 1) return true; return false; }
        private boolean anyItems() { for (E e : es) if (e.items != null && e.items.length > 0) return true; return false; }
        /** 아이템 아이콘: 칸 너비를 3등분해서 최대한 크게 */
        private float itemSize() { return (size - Ui.dp(2)) / 3f; }
        private boolean anySub() { for (E e : es) if (e.sub != null) return true; return false; }

        private float rowH() {
            float h = size;
            if (anyStars()) h += Ui.dp(8);
            if (anyItems()) h += itemSize() + Ui.dp(2);
            if (labels) h += Ui.dp(13);
            else if (smallNames) h += Ui.dp(11);
            if (anySub()) h += Ui.dp(13);
            return h + padT() * 2; // 줄 사이 여백 4dp 를 위·아래 2dp 씩 (예전엔 아래에만 4dp → 가운데 맞춤 줄 안에서 아이콘이 위로 붙어 보임, 12-22)
        }

        /** 각 줄 위쪽 여백 (아래쪽에도 같은 만큼) */
        private static int padT() { return Ui.dp(2); }

        @Override protected void onMeasure(int ws, int hs) {
            // 아이템을 함께 그리면 유닛 사이를 더 띄워 묶음이 구분되게 함
            gap = anyItems() ? Ui.dp(8) : Ui.dp(4);
            size = base;
            int n = Math.max(1, es.size());
            if (oneLine && MeasureSpec.getMode(ws) != MeasureSpec.UNSPECIFIED) {
                int avail = MeasureSpec.getSize(ws);
                if (n * (size + gap) - gap > avail) {
                    gap = anyItems() ? Ui.dp(5) : Ui.dp(3);
                    size = Math.min(base, (avail - gap * (n - 1f)) / n);
                }
            }
            float cell = size + gap;
            int want = (int) (n * cell - gap);
            int w = MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED ? want : Math.min(want, MeasureSpec.getSize(ws));
            if (MeasureSpec.getMode(ws) == MeasureSpec.EXACTLY) w = MeasureSpec.getSize(ws);
            cols = Math.max(1, (int) ((w + gap) / cell));
            int rows = (es.size() + cols - 1) / cols;
            setMeasuredDimension(Math.max(w, 1), (int) (Math.max(1, rows) * rowH()));
        }

        /** (x, y) 에 있는 아이콘: {번호, 작은 아이템 번호(없으면 -1)}. 빈 곳이면 null */
        private int[] hit(float px, float py) {
            float cell = size + gap, rh = rowH(), top0 = (anyStars() ? Ui.dp(8) : 0) + padT();
            int col = (int) (px / cell), row = (int) (py / rh);
            if (px < 0 || py < 0 || col >= cols || px - col * cell > size + gap / 2f) return null;
            int i = row * cols + col;
            if (i >= es.size()) return null;
            E e = es.get(i);
            float ly = py - row * rh - top0, x = col * cell;
            if (e.items != null && e.itemApis != null && ly > size) {
                float is = itemSize(), ig = Ui.dp(1), tw = is * e.items.length + ig * (e.items.length - 1);
                if (ly <= size + Ui.dp(2) + is + Ui.dp(2)) {
                    int k = (int) ((px - (x + (size - tw) / 2)) / (is + ig));
                    if (k >= 0 && k < e.items.length && k < e.itemApis.length) return new int[]{i, k};
                }
            }
            return new int[]{i, -1};
        }

        @Override public boolean onTouchEvent(android.view.MotionEvent ev) {
            if (tap == null) return super.onTouchEvent(ev);
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN: {
                    int[] h = hit(ev.getX(), ev.getY());
                    if (h == null) return false; // 빈 곳: 바깥(줄)이 받게
                    E e = es.get(h[0]);
                    if (h[1] < 0 && e.api == null) return false;
                    downIdx = h[0]; downSub = h[1]; downX = ev.getX(); downY = ev.getY();
                    return true;
                }
                case android.view.MotionEvent.ACTION_UP: {
                    int i = downIdx, k = downSub;
                    downIdx = -1;
                    float slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
                    if (i < 0 || i >= es.size() || Math.abs(ev.getX() - downX) > slop || Math.abs(ev.getY() - downY) > slop) return true;
                    E e = es.get(i);
                    if (k >= 0) tap.on('i', e.itemApis[k]);
                    else tap.on(e.kind, e.api);
                    return true;
                }
                case android.view.MotionEvent.ACTION_CANCEL: downIdx = -1; return true;
                default: return downIdx >= 0;
            }
        }

        @Override protected void onDraw(Canvas c) {
            float cell = size + gap, rh = rowH();
            float top0 = (anyStars() ? Ui.dp(8) : 0) + padT();
            for (int i = 0; i < es.size(); i++) {
                E e = es.get(i);
                float x = (i % cols) * cell, y = (i / cols) * rh + top0;
                r.set(x, y, x + size, y + size);
                float rad = Ui.dp(6);
                fill.setColor(e.border != 0 ? e.border : Ui.BG3);
                c.drawRoundRect(r, rad, rad, fill);
                float in = Ui.dp(1.8f);
                r.inset(in, in);
                if (e.b != null) {
                    src.set(0, 0, e.b.getWidth(), e.b.getHeight());
                    c.drawBitmap(e.b, src, r, bmp);
                } else if (e.label != null) {
                    txt.setColor(0xFFFFFFFF); txt.setTextSize(Ui.dp(11)); txt.setTextAlign(Paint.Align.CENTER);
                    c.drawText(e.label.length() > 2 ? e.label.substring(0, 2) : e.label, r.centerX(), r.centerY() + Ui.dp(3.5f), txt);
                }
                if (e.hl) {
                    float sw = Ui.dp(e.hlColor != 0 ? 2.6f : 2);
                    stroke.setColor(e.hlColor != 0 ? e.hlColor : Ui.AC); stroke.setStrokeWidth(sw);
                    // 테두리는 아이콘 칸 안쪽에 그림 (바깥으로 나가면 줄 맨 왼쪽 아이콘의 테두리가 잘림)
                    r.set(x + sw / 2, y + sw / 2, x + size - sw / 2, y + size - sw / 2);
                    c.drawRoundRect(r, rad, rad, stroke);
                }
                if (e.lock) drawLock(c, x + size * 0.2f, y + size * 0.2f, size * 0.36f);
                if (e.badge != null) {
                    // 상징 표시: 오른쪽 위 작은 원
                    float bs = size * 0.42f, bx = x + size - bs * 0.8f, by0 = y - bs * 0.2f;
                    fill.setColor(0xFF1B1D22);
                    c.drawCircle(bx + bs / 2, by0 + bs / 2, bs / 2 + Ui.dp(1), fill);
                    r.set(bx, by0, bx + bs, by0 + bs);
                    src.set(0, 0, e.badge.getWidth(), e.badge.getHeight());
                    c.drawBitmap(e.badge, src, r, bmp);
                }
                if (e.stars > 1) {
                    txt.setColor(e.border != 0 && e.border != Ui.LN ? e.border : Ui.STAR); /* 별 = 테두리(코스트) 색 */ txt.setTextSize(Ui.dp(10)); txt.setTextAlign(Paint.Align.CENTER);
                    c.drawText(stars(e.stars), x + size / 2, y - Ui.dp(0.5f), txt);
                }
                float by = y + size;
                if (e.items != null && e.items.length > 0) {
                    float is = itemSize(), ig = Ui.dp(1);
                    float tw = is * e.items.length + ig * (e.items.length - 1);
                    float ix = x + (size - tw) / 2;
                    for (Bitmap ib : e.items) {
                        if (ib != null) {
                            r.set(ix, by + Ui.dp(2), ix + is, by + Ui.dp(2) + is);
                            src.set(0, 0, ib.getWidth(), ib.getHeight());
                            c.drawBitmap(ib, src, r, bmp);
                        }
                        ix += is + ig;
                    }
                }
                if (anyItems()) by += itemSize() + Ui.dp(2);
                if (labels && e.label != null) {
                    txt.setColor(Ui.TX2); txt.setTextSize(Ui.dp(10.5f)); txt.setTextAlign(Paint.Align.CENTER);
                    CharSequence s = e.cutName(size + gap, txt.getTextSize());
                    by += Ui.dp(12);
                    c.drawText(s, 0, s.length(), x + size / 2, by, txt);
                } else if (smallNames && e.label != null) {
                    txt.setColor(Ui.TX2); txt.setTextSize(Math.min(Ui.dp(9), size * 0.3f)); txt.setTextAlign(Paint.Align.CENTER);
                    CharSequence s = e.cutName(size, txt.getTextSize());
                    by += Ui.dp(10);
                    c.drawText(s, 0, s.length(), x + size / 2, by, txt);
                }
                if (e.sub != null) {
                    txt.setColor(e.subColor != 0 ? e.subColor : Ui.TX); txt.setTextSize(Ui.dp(10.5f)); txt.setTextAlign(Paint.Align.CENTER);
                    txt.setFakeBoldText(true);
                    by += Ui.dp(13);
                    c.drawText(e.sub, x + size / 2, by, txt);
                    txt.setFakeBoldText(false);
                }
            }
        }
    }

    /** 4x7 헥스 배치 보드 (칸 번호: 1~7 맨 뒷줄, 22~28 맨 앞줄) */
    static final class Board extends View {
        String[] units = new String[0];
        Map<String, int[]> pos = new HashMap<>();
        Set<String> stars;
        Data data;
        private final Path[] hex = new Path[28];
        private final RectF[] box = new RectF[28];
        private final Rect src = new Rect();
        private final RectF r = new RectF();

        /** 챔피언을 누르면 부를 것 (null 이면 누르기 없음) — 조합 상세 배치판에서 챔피언 정보로 (12-29 사용자) */
        java.util.function.Consumer<String> onUnit;
        /** 마지막으로 그린 칸(표시 칸 0~27) → 유닛 */
        private final Map<Integer, String> shownAt = new HashMap<>();

        Board(Context c) { super(c); }

        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            if (onUnit == null) return super.onTouchEvent(e);
            int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) return unitAt(e.getX(), e.getY()) != null;
            if (a == android.view.MotionEvent.ACTION_UP) {
                String u = unitAt(e.getX(), e.getY());
                if (u != null) { playSoundEffect(android.view.SoundEffectConstants.CLICK); onUnit.accept(u); }
                return true;
            }
            return true;
        }

        private String unitAt(float x, float y) {
            for (int i = 0; i < 28; i++) if (box[i] != null && box[i].contains(x, y) && shownAt.containsKey(i)) return shownAt.get(i);
            return null;
        }

        /** 유닛 → 아이템(최대 3개) — 육각형 아래쪽에 작은 아이콘으로 (12-30 사용자, 출처별 탭) */
        Map<String, String[]> items;
        /** 정해진 자리(데이터 칸 1~28 → 유닛). 있으면 선호 칸(pos) 대신 이 자리에 그대로 놓음 (TFT Academy 배치) */
        Map<Integer, String> fixed;

        void set(Data d, String[] u, Map<String, int[]> p, Set<String> s) {
            data = d; units = u == null ? new String[0] : u; pos = p; stars = s; fixed = null;
            invalidate();
        }

        /** 정해진 자리 그대로 놓기 (cells: 데이터 칸 → 유닛) */
        void setFixed(Data d, Map<Integer, String> cells, Set<String> s) {
            data = d; units = new String[0]; pos = null; stars = s; fixed = cells;
            invalidate();
        }

        /** 표시 칸(0~27, 위쪽 줄부터) → 데이터 칸 번호 */
        static int cellOf(int y) { int b = y / 7; return 28 - (b * 7 + 6 - y % 7); }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            if (MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED) w = Ui.dp(260);
            w = Math.min(w, Ui.dp(250)); // 넓은 패널에서도 보드가 화면을 다 차지하지 않게
            // 높이가 정해져 있으면 (낮은 가로 화면) 그 높이에 들어가게 폭을 줄임
            int hm = MeasureSpec.getMode(hs), hsz = MeasureSpec.getSize(hs);
            if (hm != MeasureSpec.UNSPECIFIED && hsz > Ui.dp(40)) w = Math.min(w, (int) ((hsz - Ui.dp(8)) / (1.1547f / 7.5f * 3.25f)));
            float hw = w / 7.5f, hh = hw * 1.1547f;
            setMeasuredDimension(w, (int) (hh + 3 * hh * 0.75f + Ui.dp(8)));
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            float hw = w / 7.5f, hh = hw * 1.1547f, gap = Ui.dp(1.2f);
            for (int y = 0; y < 28; y++) {
                int b = y / 7, col = y % 7;
                float cx = hw / 2 + col * hw + (b % 2) * hw / 2;
                float cy = Ui.dp(7) + hh / 2 + b * hh * 0.75f;
                float rw = hw / 2 - gap, rh = hh / 2 - gap;
                Path p = new Path();
                p.moveTo(cx, cy - rh);
                p.lineTo(cx + rw, cy - rh / 2);
                p.lineTo(cx + rw, cy + rh / 2);
                p.lineTo(cx, cy + rh);
                p.lineTo(cx - rw, cy + rh / 2);
                p.lineTo(cx - rw, cy - rh / 2);
                p.close();
                hex[y] = p;
                box[y] = new RectF(cx - rw, cy - rh, cx + rw, cy + rh);
            }
        }

        @Override protected void onDraw(Canvas c) {
            if (hex[0] == null) return;
            // 유닛마다 선호 칸 중 비어 있는 첫 칸에 배치
            Map<Integer, String> at = fixed != null ? fixed : new HashMap<>();
            if (fixed == null) for (String u : units) {
                int[] cells = pos == null ? null : pos.get(u);
                if (cells == null) continue;
                for (int cl : cells) if (!at.containsKey(cl)) { at.put(cl, u); break; }
            }
            shownAt.clear();
            for (int y = 0; y < 28; y++) {
                String u = at.get(cellOf(y));
                fill.setColor(Ui.BG3);
                c.drawPath(hex[y], fill);
                if (u == null) continue;
                shownAt.put(y, u);
                Data.Unit du = data == null ? null : data.units.get(u);
                Bitmap b = Icons.get('u', u);
                c.save();
                c.clipPath(hex[y]);
                if (b != null) {
                    src.set(0, 0, b.getWidth(), b.getHeight());
                    r.set(box[y]);
                    float d = (r.height() - r.width()) / 2;
                    r.inset(-d, 0);
                    c.drawBitmap(b, src, r, bmp);
                }
                // 이름: 육각형 아래쪽 안에 어두운 띠를 깔고 작게 (육각형 줄이 겹쳐 바깥 아래에는 자리가 없음)
                // 아이템 아이콘이 있으면 띠를 아이콘 위로 올림
                if (du != null && du.name != null) {
                    float nh = Math.min(Ui.dp(10), box[y].height() * 0.28f);
                    float lift = hasItems(u) ? itemSize(y) * 0.6f : 0;
                    float bot = box[y].bottom - lift;
                    fill.setColor(0xB0101114);
                    c.drawRect(box[y].left, bot - nh * 1.55f, box[y].right, bot, fill);
                    txt.setColor(0xFFFFFFFF); txt.setTextSize(nh); txt.setTextAlign(Paint.Align.CENTER);
                    CharSequence s = TextUtils.ellipsize(du.name, txt, box[y].width() - Ui.dp(2), TextUtils.TruncateAt.END);
                    c.drawText(s, 0, s.length(), box[y].centerX(), bot - nh * 0.55f, txt);
                }
                c.restore();
                stroke.setColor(du == null ? Ui.LN : Ui.costColor(du.cost));
                stroke.setStrokeWidth(Ui.dp(1.6f));
                c.drawPath(hex[y], stroke);
                if (stars != null && stars.contains(u)) {
                    txt.setColor(du == null ? Ui.STAR : Ui.costColor(du.cost)); /* 별 = 테두리(코스트) 색 */ txt.setTextSize(Ui.dp(9)); txt.setTextAlign(Paint.Align.CENTER);
                    c.drawText("★★★", box[y].centerX(), box[y].top + Ui.dp(1), txt);
                }
            }
            // 아이템 아이콘: 육각형 아래 끝에 걸쳐 작게 3개 (아랫줄 육각형에 가리지 않게 모든 칸을 그린 뒤 한 번 더)
            if (items != null) for (Map.Entry<Integer, String> e : shownAt.entrySet()) {
                String[] its = items.get(e.getValue());
                if (its == null || its.length == 0) continue;
                int y = e.getKey();
                float s = itemSize(y), g = Ui.dp(1);
                int n = Math.min(3, its.length);
                float x0 = box[y].centerX() - (n * s + (n - 1) * g) / 2, top = box[y].bottom - s * 0.7f;
                for (int i = 0; i < n; i++) {
                    r.set(x0 + i * (s + g), top, x0 + i * (s + g) + s, top + s);
                    fill.setColor(0xFF101114);
                    c.drawRect(r.left - g * 0.6f, r.top - g * 0.6f, r.right + g * 0.6f, r.bottom + g * 0.6f, fill); // 얇은 어두운 테두리
                    Bitmap ib = Icons.get('i', its[i]);
                    if (ib != null) { src.set(0, 0, ib.getWidth(), ib.getHeight()); c.drawBitmap(ib, src, r, bmp); }
                    else { fill.setColor(Ui.BG3); c.drawRect(r, fill); }
                }
            }
        }

        private boolean hasItems(String u) { String[] its = items == null ? null : items.get(u); return its != null && its.length > 0; }

        /** 아이템 아이콘 한 변: 육각형 폭의 30% (3개가 한 칸 폭에 들어감), 최대 11dp */
        private float itemSize(int y) { return Math.min(box[y].width() * 0.3f, Ui.dp(11)); }
    }

    /** 자식 뷰를 가로로 놓고 넘치면 줄을 바꿉니다 (칩 묶음용). */
    static final class Flow extends ViewGroup {
        final int hg, vg;

        Flow(Context c, int hgapDp, int vgapDp) { super(c); hg = Ui.dp(hgapDp); vg = Ui.dp(vgapDp); }

        @Override protected void onMeasure(int ws, int hs) {
            int max = MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : MeasureSpec.getSize(ws);
            int x = 0, y = 0, lineH = 0, usedW = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                LayoutParams lp = v.getLayoutParams();
                int cw;
                if (lp != null && lp.width == LayoutParams.MATCH_PARENT) {
                    // 남은 너비를 모두 채움. 너무 좁으면 다음 줄 전체를 씀
                    int rem = max - x;
                    if (x > 0 && rem < Math.max(v.getMinimumWidth(), Ui.dp(100))) rem = max;
                    cw = MeasureSpec.makeMeasureSpec(Math.max(0, rem), MeasureSpec.EXACTLY);
                } else cw = MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST);
                v.measure(cw, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
                if (x > 0 && x + w > max) { x = 0; y += lineH + vg; lineH = 0; }
                x += w + hg; usedW = Math.max(usedW, x - hg); lineH = Math.max(lineH, h);
            }
            int w = MeasureSpec.getMode(ws) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(ws) : Math.min(usedW, max);
            setMeasuredDimension(w, y + lineH);
        }

        @Override protected void onLayout(boolean ch, int l, int t, int r, int b) {
            int max = r - l, x = 0, y = 0, lineH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
                if (x > 0 && x + w > max) { x = 0; y += lineH + vg; lineH = 0; }
                lineH = Math.max(lineH, h);
                v.layout(x, y, x + w, y + h);
                x += w + hg;
            }
            // 세로 가운데 정렬은 하지 않음 (칩 높이가 같음)
        }
    }

    /**
     * 같은 폭 칸 격자: 칸 폭 = (폭 - 간격) / 열 수, 열 수 = minCell 이 들어가는 만큼 (1 ~ maxCols).
     * 한 줄의 칸은 그 줄에서 가장 높은 칸 높이로 맞춰서(배경 칸 아래끝이 같게) 위에서부터 놓음.
     * Flow(칸 폭이 글자 길이에 따라 다름)는 줄마다 칸 위치가 달라 세로줄이 안 맞아서 (12-22 랭크별 성적·특성 단계·유닛별 아이템·보상표)
     */
    static final class Grid extends ViewGroup {
        final int minCell, maxCols, hg, vg;
        private int cols = 1, cellW = 0;
        private final List<Integer> rowH = new ArrayList<>();

        Grid(Context c, int minCellDp, int maxCols, int hgapDp, int vgapDp) {
            super(c); minCell = Ui.dp(minCellDp); this.maxCols = Math.max(1, maxCols); hg = Ui.dp(hgapDp); vg = Ui.dp(vgapDp);
        }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED ? maxCols * (minCell + hg) - hg : MeasureSpec.getSize(ws);
            w -= getPaddingLeft() + getPaddingRight();
            cols = Math.max(1, Math.min(maxCols, (w + hg) / Math.max(1, minCell + hg)));
            cellW = Math.max(0, (w - hg * (cols - 1)) / cols);
            rowH.clear();
            int k = 0, h = 0, total = 0;
            List<View> row = new ArrayList<>();
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                v.measure(MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                h = Math.max(h, v.getMeasuredHeight());
                row.add(v);
                if (++k == cols) { total += finishRow(row, h); k = 0; h = 0; }
            }
            if (!row.isEmpty()) total += finishRow(row, h);
            if (!rowH.isEmpty()) total += vg * (rowH.size() - 1);
            int mw = MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED ? w + getPaddingLeft() + getPaddingRight() : MeasureSpec.getSize(ws);
            setMeasuredDimension(mw, total + getPaddingTop() + getPaddingBottom());
        }

        private int finishRow(List<View> row, int h) {
            for (View v : row) if (v.getMeasuredHeight() != h)
                v.measure(MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            row.clear();
            rowH.add(h);
            return h;
        }

        @Override protected void onLayout(boolean ch, int l, int t, int r, int b) {
            int k = 0, ri = 0, x = getPaddingLeft(), y = getPaddingTop();
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                v.layout(x, y, x + cellW, y + v.getMeasuredHeight());
                x += cellW + hg;
                if (++k == cols) { k = 0; x = getPaddingLeft(); y += (ri < rowH.size() ? rowH.get(ri) : 0) + vg; ri++; }
            }
        }
    }

    /** 동그란 버튼 안에 그리는 단순한 선 아이콘 (설정 톱니, 닫기, 뒤로) */
    /**
     * 가로 줄 (Ui.row 와 같음: 세로 가운데). 자식이 다 들어가면 보통 가로 줄과 똑같이 놓고,
     * 넘칠 때만 (글자 「크게」·「아주 크게」의 좁은 패널) 뒤쪽 칸이 폭 0 으로 눌려 배경만 남는 대신
     * dropOverflow=false 면 다음 줄로 넘기고, true 면 (한 줄만 쓰는 특성 칩 등) 다 안 들어가는 칸부터 그리지 않음.
     * 즉 글자 있는 배경 칸이 자기 글자 폭보다 작아지지 않음
     */
    static final class WrapRow extends android.widget.LinearLayout {
        final boolean dropOverflow; final int vg;
        private boolean flow;
        private final List<int[]> lines = new ArrayList<>(); // {첫 칸, 끝 칸(포함 안 함), 줄 높이}

        WrapRow(Context c, boolean dropOverflow) {
            super(c);
            this.dropOverflow = dropOverflow; vg = Ui.dp(4);
            setOrientation(HORIZONTAL);
            setGravity(android.view.Gravity.CENTER_VERTICAL);
        }

        private static int hm(View v) {
            ViewGroup.LayoutParams p = v.getLayoutParams();
            return p instanceof MarginLayoutParams ? ((MarginLayoutParams) p).leftMargin + ((MarginLayoutParams) p).rightMargin : 0;
        }

        private static int vm(View v) {
            ViewGroup.LayoutParams p = v.getLayoutParams();
            return p instanceof MarginLayoutParams ? ((MarginLayoutParams) p).topMargin + ((MarginLayoutParams) p).bottomMargin : 0;
        }

        private static boolean spacer(View v) {
            return v.getClass() == View.class && v.getLayoutParams() instanceof LayoutParams && ((LayoutParams) v.getLayoutParams()).weight > 0;
        }

        @Override protected void onMeasure(int ws, int hs) {
            flow = false;
            int max = MeasureSpec.getSize(ws) - getPaddingLeft() - getPaddingRight();
            int u = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            if (MeasureSpec.getMode(ws) != MeasureSpec.UNSPECIFIED) {
                int sum = 0;
                for (int i = 0; i < getChildCount(); i++) {
                    View c = getChildAt(i);
                    if (c.getVisibility() == GONE) continue;
                    c.measure(u, u);
                    sum += c.getMeasuredWidth() + hm(c);
                }
                flow = sum > max;
            }
            if (!flow) { super.onMeasure(ws, hs); return; }
            lines.clear();
            int x = 0, y = 0, lineH = 0, start = 0, usedW = 0;
            boolean full = false;
            for (int i = 0; i < getChildCount(); i++) {
                View c = getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                if (spacer(c)) { c.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY)); continue; } // 단추를 오른쪽으로 미는 빈 칸: 줄바꿈 때는 없앰
                c.measure(MeasureSpec.makeMeasureSpec(Math.max(0, max - hm(c)), MeasureSpec.AT_MOST), u);
                int w = c.getMeasuredWidth() + hm(c), h = c.getMeasuredHeight() + vm(c);
                if (x > 0 && x + w > max) {
                    if (dropOverflow) { full = true; }
                    if (!full) { lines.add(new int[]{start, i, lineH}); start = i; y += lineH + vg; x = 0; lineH = 0; }
                }
                if (full) { c.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY)); continue; }
                x += w; usedW = Math.max(usedW, x); lineH = Math.max(lineH, h);
            }
            lines.add(new int[]{start, getChildCount(), lineH});
            int w = MeasureSpec.getMode(ws) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(ws) : usedW + getPaddingLeft() + getPaddingRight();
            setMeasuredDimension(w, y + lineH + getPaddingTop() + getPaddingBottom());
        }

        @Override protected void onLayout(boolean ch, int l, int t, int r, int b) {
            if (!flow) { super.onLayout(ch, l, t, r, b); return; }
            int y = getPaddingTop();
            for (int[] ln : lines) {
                int x = getPaddingLeft();
                for (int i = ln[0]; i < ln[1]; i++) {
                    View c = getChildAt(i);
                    if (c.getVisibility() == GONE) continue;
                    if (c.getMeasuredWidth() == 0 && c.getMeasuredHeight() == 0) { c.layout(0, 0, 0, 0); continue; } // 한 줄 모드에서 뺀 칸
                    MarginLayoutParams p = (MarginLayoutParams) c.getLayoutParams();
                    int cx = x + p.leftMargin, cy = y + (ln[2] - c.getMeasuredHeight() - p.topMargin - p.bottomMargin) / 2 + p.topMargin; // 줄 안 세로 가운데
                    c.layout(cx, cy, cx + c.getMeasuredWidth(), cy + c.getMeasuredHeight());
                    x = cx + c.getMeasuredWidth() + p.rightMargin;
                }
                y += ln[2] + vg;
            }
        }
    }

    static final class Glyph extends View {
        final char kind; // 'g' 설정, 'x' 닫기, '<' 뒤로
        private final Path p = new Path();
        Glyph(Context c, char kind) { super(c); this.kind = kind; }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2, r = Math.min(w, h) / 2;
            fill.setColor(Ui.BG2);
            c.drawCircle(cx, cy, r, fill);
            stroke.setColor(Ui.TX); stroke.setStrokeWidth(r * 0.11f); stroke.setStrokeCap(Paint.Cap.ROUND); stroke.setStrokeJoin(Paint.Join.ROUND);
            float s = r * 0.42f;
            if (kind == 'x') {
                c.drawLine(cx - s * 0.8f, cy - s * 0.8f, cx + s * 0.8f, cy + s * 0.8f, stroke);
                c.drawLine(cx + s * 0.8f, cy - s * 0.8f, cx - s * 0.8f, cy + s * 0.8f, stroke);
            } else if (kind == '<') {
                p.reset(); p.moveTo(cx + s * 0.35f, cy - s * 0.85f); p.lineTo(cx - s * 0.45f, cy); p.lineTo(cx + s * 0.35f, cy + s * 0.85f);
                c.drawPath(p, stroke);
            } else {
                // 톱니바퀴: 톱니 8개 + 가운데 구멍
                fill.setColor(Ui.TX);
                float ro = s * 1.05f, ri = s * 0.78f, tw = 0.22f;
                p.reset();
                for (int i = 0; i < 8; i++) {
                    double a0 = Math.PI * 2 * i / 8 - tw, a1 = Math.PI * 2 * i / 8 + tw;
                    double b0 = Math.PI * 2 * (i + 0.5) / 8 - tw, b1 = Math.PI * 2 * (i + 0.5) / 8 + tw;
                    float[][] pts = {{(float) Math.cos(a0) * ro, (float) Math.sin(a0) * ro}, {(float) Math.cos(a1) * ro, (float) Math.sin(a1) * ro},
                            {(float) Math.cos(b0) * ri, (float) Math.sin(b0) * ri}, {(float) Math.cos(b1) * ri, (float) Math.sin(b1) * ri}};
                    if (i == 0) p.moveTo(cx + pts[0][0], cy + pts[0][1]); else p.lineTo(cx + pts[0][0], cy + pts[0][1]);
                    p.lineTo(cx + pts[1][0], cy + pts[1][1]); p.lineTo(cx + pts[2][0], cy + pts[2][1]); p.lineTo(cx + pts[3][0], cy + pts[3][1]);
                }
                p.close();
                p.addCircle(cx, cy, s * 0.36f, Path.Direction.CCW);
                p.setFillType(Path.FillType.EVEN_ODD);
                c.drawPath(p, fill);
            }
        }
    }

    /** 작은 꺾은선 (날짜별 추세). invert = 값이 작을수록 위 (평균 등수). 선은 강조색, 마지막 점은 color */
    static final class Spark extends View {
        float[] v = new float[0]; boolean invert; int color = Ui.AC;
        private final Path p = new Path();
        Spark(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            if (v.length < 2) return;
            float w = getWidth(), h = getHeight(), pad = Ui.dp(3);
            float mn = Float.MAX_VALUE, mx = -Float.MAX_VALUE;
            for (float x : v) { mn = Math.min(mn, x); mx = Math.max(mx, x); }
            float span = Math.max(mx - mn, Math.abs(mx) * 0.02f + 1e-4f); // 거의 같은 값이면 납작하게
            stroke.setColor(Ui.LN); stroke.setStrokeWidth(Math.max(1, Ui.dp(1)));
            c.drawLine(pad, h - pad, w - pad, h - pad, stroke);
            p.reset();
            float lx = 0, ly = 0;
            for (int i = 0; i < v.length; i++) {
                float t = (v[i] - (mn + mx) / 2f) / span; // -0.5 ~ 0.5
                if (invert) t = -t;
                lx = pad + (w - pad * 2) * i / (v.length - 1);
                ly = h / 2f - t * (h - pad * 3);
                if (i == 0) p.moveTo(lx, ly); else p.lineTo(lx, ly);
            }
            stroke.setColor(Ui.AC); stroke.setStrokeWidth(Ui.dp(1.6f)); stroke.setStrokeCap(Paint.Cap.ROUND); stroke.setStrokeJoin(Paint.Join.ROUND);
            c.drawPath(p, stroke);
            fill.setColor(color);
            c.drawCircle(lx, ly, Ui.dp(2.6f), fill);
        }
    }

    /** 유닛 목록 → 아이콘 줄 항목 */
    static IconRow units(Context c, Data d, String[] us, float sizeDp, boolean labels, Set<String> stars, Data.Comp itemsFrom, Set<String> highlight) {
        IconRow row = new IconRow(c, sizeDp, labels);
        row.oneLine = true;
        for (String u : us) row.es.add(unitEntry(d, u, stars, itemsFrom, highlight));
        return row;
    }

    private static final Paint lockFill = new Paint(Paint.ANTI_ALIAS_FLAG), lockLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF lockR = new RectF();
    /** 해금 유닛 표시: 어두운 원 안에 금색 자물쇠 (cx, cy 가운데, d 지름). 빌더 판 등 다른 그림에서도 씀 */
    static void drawLock(Canvas c, float cx, float cy, float d) {
        float r = d / 2;
        lockFill.setStyle(Paint.Style.FILL);
        lockFill.setColor(0xE6101216);
        c.drawCircle(cx, cy, r, lockFill);
        int gold = 0xFFF5C451;
        // 고리
        lockLine.setStyle(Paint.Style.STROKE); lockLine.setColor(gold); lockLine.setStrokeWidth(Math.max(1f, d * 0.09f));
        float sw = r * 0.42f;
        lockR.set(cx - sw, cy - r * 0.62f, cx + sw, cy + r * 0.2f);
        c.drawArc(lockR, 180, 180, false, lockLine);
        c.drawLine(cx - sw, cy - r * 0.21f, cx - sw, cy, lockLine);
        c.drawLine(cx + sw, cy - r * 0.21f, cx + sw, cy, lockLine);
        // 몸통
        lockFill.setColor(gold);
        float bw = r * 0.62f;
        lockR.set(cx - bw, cy - r * 0.08f, cx + bw, cy + r * 0.6f);
        c.drawRoundRect(lockR, d * 0.06f, d * 0.06f, lockFill);
    }

    static IconRow.E unitEntry(Data d, String u, Set<String> stars, Data.Comp itemsFrom, Set<String> highlight) {
        IconRow.E e = new IconRow.E();
        Data.Unit du = d.units.get(u);
        e.b = Icons.get('u', u);
        e.label = du == null ? u : du.name;
        e.border = du == null ? Ui.LN : Ui.costColor(du.cost);
        e.stars = stars != null && stars.contains(u) ? 3 : 0;
        e.hl = highlight != null && highlight.contains(u);
        e.kind = 'u'; e.api = u;
        e.lock = d.locked.contains(u);
        if (itemsFrom != null) {
            String[] it = compItems(itemsFrom, u);
            if (it != null) {
                e.items = new Bitmap[it.length];
                for (int k = 0; k < e.items.length; k++) e.items[k] = Icons.get('i', it[k]);
                e.itemApis = it;
            }
        }
        return e;
    }

    /** 조합 덱 줄에서 유닛 아래에 보일 아이템 (없으면 null).
     *  원본처럼 조합마다 정해진 유닛(보통 4명)에게만 추천 3아이템 — 수집 자료의 comp.iu.
     *  옛 자료(iu 없음)면 근사: 덱 유닛 중 그 조합 게임 0.5% 이상에서 쓴 3아이템 묶음이 있는 유닛을
     *  별 표시 유닛 먼저, 그다음 그 묶음 비율 높은 순으로 4명까지 (12-22: 템 안 보이는 챔피언이 많다) */
    static String[] compItems(Data.Comp c, String u) {
        if (c == null) return null;
        if (c.iu == null) {
            Map<String, String[]> m = new HashMap<>();
            Set<String> st = new HashSet<>(Arrays.asList(c.stars == null ? new String[0] : c.stars));
            List<Object[]> cand = new ArrayList<>(); // {유닛, 아이템, 비율, 별}
            for (String x : c.units) {
                Data.Build[] bs = c.builds.get(x);
                Data.Build best = null;
                if (bs != null) for (Data.Build b : bs) if (b.items.length >= 3 && !Data.hasComponent(b.items) && b.n >= c.bn * 0.005f && (best == null || b.n > best.n)) best = b;
                if (best != null) cand.add(new Object[]{x, best.items, c.bn > 0 ? (float) best.n / c.bn : 0f, st.contains(x)});
            }
            Collections.sort(cand, (a, b) -> (Boolean) a[3] != (Boolean) b[3] ? ((Boolean) a[3] ? -1 : 1) : Float.compare((Float) b[2], (Float) a[2]));
            for (int i = 0; i < cand.size() && i < 4; i++) m.put((String) cand.get(i)[0], (String[]) cand.get(i)[1]);
            c.iu = m; // 한 번만 계산
        }
        String[] it = c.iu.get(u);
        return Data.hasComponent(it) ? null : it; // 재료가 섞인 벌은 덱 줄·빌더에 안 보임
    }

    /** 찬란한 아이템 테두리 색 (원본 사이트처럼 금빛) */
    static final int RADIANT = 0xFFF2C14E;

    /** 찬란한 아이템인지: 자료 이름(api)에 Radiant 가 있거나 한국어 이름이 「찬란한」으로 시작 */
    static boolean isRadiant(String api, String name) {
        return (api != null && api.toLowerCase(java.util.Locale.ROOT).contains("radiant")) || (name != null && name.startsWith("찬란한"));
    }

    static IconRow.E itemEntry(Data d, String i, String sub) {
        IconRow.E e = new IconRow.E();
        Data.Item di = d.items.get(i);
        e.b = Icons.get('i', i);
        e.label = di == null ? i : di.name;
        e.border = isRadiant(i, e.label) ? RADIANT : Ui.LN; // 찬란한 아이템은 금빛 테두리
        e.sub = sub;
        e.kind = 'i'; e.api = i;
        return e;
    }
}
