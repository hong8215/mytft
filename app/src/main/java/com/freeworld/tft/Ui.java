package com.freeworld.tft;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 화면 크기, 테마 색상, 작은 위젯 생성 도우미 */
final class Ui {
    static float density = 2f;
    /** 전체 크기 배율 (설정: 보통 0.88 / 크게 1.0 / 아주 크게 1.15) */
    static float scale = 0.88f;
    static boolean dark = true;
    static int BG, BG2, BG3, TX, TX2, TX3, LN, AC, AC_SOFT, ON_AC, GOOD, OKAY, MID, BAD, POP, STAR, CARD;

    static void init(Context c) { density = c.getResources().getDisplayMetrics().density; }

    static void setScale(int idx) { scale = idx == 1 ? 1.0f : idx == 2 ? 1.15f : 0.88f; }

    static int dp(float v) { return Math.round(v * density * scale); }

    /** 배율 없이 실제 dp (버블 등) */
    static int rawDp(float v) { return Math.round(v * density); }

    /** 테마 이름 (설정 화면 순서 = Prefs.theme 번호) */
    static final String[] THEMES = {"다크", "먹색", "진회색", "회색", "은회색", "연회색", "화이트"};

    /**
     * 테마 0~6: 0 다크 · 3 회색 · 6 화이트, 사이 단계는 양 끝 색을 섞음 (12-23 사용자 「다크·회색 사이 두 개, 회색·화이트 사이 두 개」).
     * 0~4 는 밝은 글자(dark=true, 4 은회색 = 회색을 한 단계 밝게), 5 연회색은 바탕을 회색 쪽으로 어둡게 한 화이트(어두운 글자)
     */
    static void setTheme(int t) {
        t = Math.max(0, Math.min(6, t));
        if (t == 0 || t == 3 || t == 6) { setTheme(t != 6, t == 3); return; }
        if (t < 3) {
            setTheme(true, false);
            int[] a = {BG, CARD, BG2, BG3, TX, TX2, TX3, LN, AC, AC_SOFT, POP, GOOD, OKAY, MID, BAD};
            setTheme(true, true);
            int[] b = {BG, CARD, BG2, BG3, TX, TX2, TX3, LN, AC, AC_SOFT, POP, GOOD, OKAY, MID, BAD};
            float f = t / 3f;
            int[] m = new int[a.length];
            for (int i = 0; i < a.length; i++) m[i] = mix(a[i], b[i], f);
            BG = m[0]; CARD = m[1]; BG2 = m[2]; BG3 = m[3]; TX = m[4]; TX2 = m[5]; TX3 = m[6]; LN = m[7]; AC = m[8]; AC_SOFT = m[9]; POP = m[10];
            GOOD = m[11]; OKAY = m[12]; MID = m[13]; BAD = m[14];
            ON_AC = t == 2 ? 0xFF0E1A2E : 0xFFFFFFFF; // 진회색은 강조색이 밝아 글자를 어둡게 (회색 테마와 같게)
            return;
        }
        int g = 0xFF8C929C;
        if (t == 4) {
            // 은회색: 회색 테마(밝은 글자)를 한 단계 밝게 — 회색과 차이가 너무 크지 않게 (12-23 사용자)
            setTheme(true, true);
            float f = 0.3f;
            BG = mix(BG, g, f); CARD = mix(CARD, g, f); BG2 = mix(BG2, g, f); BG3 = mix(BG3, g, f);
            LN = mix(LN, g, f); POP = mix(POP, g, f);
            TX2 = mix(TX2, TX, 0.25f); TX3 = mix(TX3, TX2, 0.35f);
            return;
        }
        // 연회색: 화이트(어두운 글자)를 회색 쪽으로 어둡게 — 흐린 글자·선은 바탕에 맞춰 진하게
        setTheme(false);
        float f = 0.6f;
        BG = mix(BG, g, f); CARD = mix(CARD, g, f * 0.75f); BG2 = mix(BG2, g, f * 1.05f); BG3 = mix(BG3, g, f * 1.1f);
        LN = mix(LN, g, f * 1.1f); POP = mix(POP, g, f * 0.75f);
        TX2 = mix(TX2, TX, 0.45f); TX3 = mix(TX3, TX2, 0.7f);
    }

    /** 강조색 (눌린 탭·버튼·고른 칩 등 AC 를 쓰는 곳). 0 파랑은 테마 기본색 그대로 (12-23 사용자) */
    static final String[] ACCENTS = {"파랑", "보라", "초록", "주황", "분홍", "청록"};
    private static final int[][] ACCENT_C = { // {밝은 글자 테마용, 어두운 글자 테마용}
            null, {0xFFA58BFF, 0xFF6E4BD8}, {0xFF4FCB8B, 0xFF16935A}, {0xFFFF9A4D, 0xFFD06410}, {0xFFFF7AB0, 0xFFD13A7C}, {0xFF3FC6D3, 0xFF0E8A98}};

    /** 테마를 정한 뒤에 부름 */
    /** 강조색을 바꾸기 전 테마 기본 강조색 (빌더 판은 늘 이 색 — 12-23 사용자) */
    static int AC0 = 0xFF5B9BFF;

    static void setAccent(int a) {
        AC0 = AC;
        if (a <= 0 || a >= ACCENT_C.length) return;
        AC = ACCENT_C[a][dark ? 0 : 1];
        AC_SOFT = (AC & 0x00FFFFFF) | (dark ? 0x38000000 : 0x24000000);
        int r = (AC >> 16) & 0xFF, g = (AC >> 8) & 0xFF, b = AC & 0xFF;
        ON_AC = (0.299f * r + 0.587f * g + 0.114f * b) > 170 ? 0xFF14161B : 0xFFFFFFFF; // 밝은 강조색 위 글자는 어둡게
    }

    /** 두 색 섞기 (f=0 → a, 1 → b), 투명도 포함 */
    static int mix(int a, int b, float f) {
        int r = 0;
        for (int s = 0; s <= 24; s += 8) {
            int x = (a >>> s) & 0xFF, y = (b >>> s) & 0xFF;
            r |= (Math.round(x + (y - x) * f) & 0xFF) << s;
        }
        return r;
    }

    /** 테마: 다크 · 회색(중간, 밝은 글자) · 화이트. 회색도 글자가 밝아 dark=true 로 둠 */
    static void setTheme(boolean d, boolean gray) {
        setTheme(d);
        if (!d || !gray) return;
        BG = 0xFF363B44; CARD = 0xFF424852; BG2 = 0xFF4D545F; BG3 = 0xFF5A626E;
        TX = 0xFFF4F5F7; TX2 = 0xFFC8CDD5; TX3 = 0xFF9DA4AF;
        LN = 0xFF555C67; AC = 0xFF7DB2FF; AC_SOFT = 0x3D7DB2FF; ON_AC = 0xFF0E1A2E; POP = 0xFF3B4049;
        GOOD = 0xFF86E082; OKAY = 0xFFC6E07A; MID = 0xFFF3CF68; BAD = 0xFFFF8585; STAR = 0xFFF7C948;
    }

    static void setTheme(boolean d) {
        dark = d;
        if (d) {
            BG = 0xFF111318; CARD = 0xFF1A1D24; BG2 = 0xFF22262F; BG3 = 0xFF2D323D;
            TX = 0xFFF1F2F5; TX2 = 0xFFA4A9B4; TX3 = 0xFF6E7480;
            LN = 0xFF2A2E38; AC = 0xFF5B9BFF; AC_SOFT = 0x335B9BFF; ON_AC = 0xFFFFFFFF; POP = 0xFF1E2129;
            GOOD = 0xFF6FD66B; OKAY = 0xFFB9DB6E; MID = 0xFFF0C95A; BAD = 0xFFFF6E6E; STAR = 0xFFF7C948;
        } else {
            BG = 0xFFF4F5F8; CARD = 0xFFFFFFFF; BG2 = 0xFFEDEFF3; BG3 = 0xFFDFE2E8;
            TX = 0xFF181A1F; TX2 = 0xFF5D636E; TX3 = 0xFF9097A3;
            LN = 0xFFE2E5EA; AC = 0xFF1F6FE5; AC_SOFT = 0x221F6FE5; ON_AC = 0xFFFFFFFF; POP = 0xFFFFFFFF;
            GOOD = 0xFF23912F; OKAY = 0xFF6B9A10; MID = 0xFFB07F00; BAD = 0xFFD33838; STAR = 0xFFDDA200;
        }
    }

    static int tierColor(String t) {
        switch (t) {
            case "S": return 0xFFFF5F5F;
            case "A": return 0xFFFF9E45;
            case "B": return 0xFFF5CE45;
            case "C": return 0xFFC9D86B;
            default: return 0xFF9AA0A6;
        }
    }

    static int costColor(int c) {
        switch (c) {
            case 1: return 0xFF8A8F98;
            case 2: return 0xFF16A87E;
            case 3: return 0xFF2F7FD0;
            case 4: return 0xFFB43FD0;
            case 5: return 0xFFF0A92E;
            default: return 0xFF6B707A;
        }
    }

    static int avgColor(float a) {
        if (a < 4.25f) return GOOD;
        if (a < 4.5f) return OKAY;
        if (a < 4.75f) return MID;
        return BAD;
    }

    /** 특성 단계 색 (1 브론즈, 2 실버, 3 골드, 4 프리즘, 5/6 고유) */
    static int traitColor(int style) {
        switch (style) {
            case 1: return 0xFFB0806A;
            case 2: return 0xFF9DB1BB;
            case 3: return 0xFFE0BC55;
            case 4: return 0xFFA6E8F0;
            case 5: case 6: return 0xFFFF9E45;
            default: return 0xFF5A5E66;
        }
    }

    static GradientDrawable round(int fill, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    static GradientDrawable roundStroke(int fill, int stroke, float radiusDp) {
        GradientDrawable g = round(fill, radiusDp);
        g.setStroke(Math.max(1, dp(1f)), stroke);
        return g;
    }

    /** 아래쪽에만 굵은 선 (선택된 탭) */
    static LayerDrawable underline(int color) {
        GradientDrawable line = new GradientDrawable();
        line.setColor(color);
        line.setCornerRadius(dp(2));
        LayerDrawable ld = new LayerDrawable(new GradientDrawable[]{line});
        ld.setLayerGravity(0, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
        ld.setLayerHeight(0, dp(3));
        ld.setLayerInset(0, dp(8), 0, dp(8), 0);
        return ld;
    }

    static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * scale);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine(false);
        return t;
    }

    static TextView line(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = text(c, s, sp, color, bold);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** 필터/선택 칩: 알약 모양. 선택되면 파란 배경 + 파란 글씨 */
    static TextView chip(Context c, CharSequence s, boolean on) {
        TextView t = line(c, s, 12.5f, on ? AC : TX2, on);
        t.setPadding(dp(11), dp(5), dp(11), dp(5));
        t.setBackground(on ? roundStroke(AC_SOFT, AC, 16) : roundStroke(BG2, BG2, 16));
        t.setGravity(Gravity.CENTER);
        return t;
    }

    /** 만들어 둔 칩의 켜짐·꺼짐만 바꿈 (chip 과 같은 글자색·굵기·배경 — 화면을 다시 안 만들고 칩만 고칠 때) */
    static void chipStyle(TextView t, CharSequence s, boolean on) {
        if (!TextUtils.equals(t.getText(), s)) t.setText(s);
        t.setTextColor(on ? AC : TX2);
        t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.setBackground(on ? roundStroke(AC_SOFT, AC, 16) : roundStroke(BG2, BG2, 16));
    }

    /** 주요 동작 버튼 (꽉 찬 파란색) */
    static TextView primary(Context c, CharSequence s) {
        TextView t = line(c, s, 12.5f, ON_AC, true);
        t.setPadding(dp(11), dp(7), dp(11), dp(7));
        t.setBackground(round(AC, 8));
        t.setGravity(Gravity.CENTER);
        return t;
    }

    /** 보조 동작 버튼 (테두리) */
    static TextView button(Context c, CharSequence s) {
        TextView t = line(c, s, 12.5f, TX, true);
        t.setPadding(dp(11), dp(5), dp(11), dp(5));
        t.setBackground(roundStroke(0x00000000, BG3, 8));
        t.setGravity(Gravity.CENTER);
        return t;
    }

    /** 동그란 아이콘 버튼 (뒤로, 설정, 닫기) */
    static View circle(Context c, String glyph) {
        char k = "⚙".equals(glyph) ? 'g' : "✕".equals(glyph) ? 'x' : '<';
        View t = new Widgets.Glyph(c, k);
        t.setContentDescription("⚙".equals(glyph) ? "설정" : "✕".equals(glyph) ? "닫기" : "뒤로");
        int s = dp(34);
        t.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        return t;
    }

    static TextView badge(Context c, String tier) {
        TextView t = line(c, tier, 14, 0xFF15161A, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(tierColor(tier), 7));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
        return t;
    }

    /** 작은 태그 (리롤, 난이도 등) */
    static TextView tag(Context c, CharSequence s, int color) {
        TextView t = line(c, s, 10.5f, color, true);
        t.setPadding(dp(6), dp(2), dp(6), dp(2));
        t.setBackground(round((color & 0x00FFFFFF) | 0x22000000, 5));
        return t;
    }

    /** 카드 (둥근 배경 상자) */
    static LinearLayout card(Context c) {
        LinearLayout l = col(c);
        l.setBackground(round(CARD, 12));
        l.setPadding(dp(12), dp(10), dp(12), dp(12));
        return l;
    }

    /** 카드 제목: 왼쪽 파란 막대 + 굵은 글씨 + 보조 설명 */
    static LinearLayout title(Context c, String s, String hint) {
        LinearLayout r = row(c);
        View bar = new View(c);
        bar.setBackground(round(AC, 2));
        r.addView(bar, new LinearLayout.LayoutParams(dp(3), dp(14)));
        TextView t = line(c, s, 13.5f, TX, true);
        t.setPadding(dp(7), 0, dp(6), 0);
        r.addView(t);
        if (hint != null) {
            TextView h = line(c, hint, 11, TX3, false);
            r.addView(h, lpw(0, -2, 1));
        }
        r.setPadding(0, 0, 0, dp(8));
        return r;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LN);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1f))));
        return v;
    }

    static View space(Context c, int wDp, int hDp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(wDp), dp(hDp)));
        return v;
    }

    /** 감쌀 때 폭 + 좌우 여백 (px): 가로 줄에 다 들어가는지 붙이기 전에 셀 때 */
    static int wrapW(View v) {
        int u = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        v.measure(u, u);
        int w = v.getMeasuredWidth();
        ViewGroup.LayoutParams p = v.getLayoutParams();
        if (p instanceof ViewGroup.MarginLayoutParams) w += ((ViewGroup.MarginLayoutParams) p).leftMargin + ((ViewGroup.MarginLayoutParams) p).rightMargin;
        return w;
    }

    static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    static LinearLayout.LayoutParams lpw(int w, int h, float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.weight = weight;
        return p;
    }

    static LinearLayout.LayoutParams margins(LinearLayout.LayoutParams p, int l, int t, int r, int b) {
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    static String pct(float f) { return String.format(java.util.Locale.ROOT, "%.1f%%", f * 100); }

    static String pct0(float f) { return Math.round(f * 100) + "%"; }

    static String f2(float f) { return String.format(java.util.Locale.ROOT, "%.2f", f); }

    static String levelling(String l) {
        if (l == null) return "";
        if (l.startsWith("lvl ")) return l.substring(4) + "레벨 리롤";
        if (l.equals("Fast 8")) return "빠른 8레벨";
        if (l.equals("Fast 9")) return "빠른 9레벨";
        return l;
    }

    static String diff(String d) {
        if ("Easy".equals(d)) return "쉬움";
        if ("Hard".equals(d)) return "어려움";
        return "보통";
    }

    static int diffColor(String d) {
        if ("Easy".equals(d)) return GOOD;
        if ("Hard".equals(d)) return BAD;
        return MID;
    }
}
