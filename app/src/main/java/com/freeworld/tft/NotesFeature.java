package com.freeworld.tft;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 설정 → 「업데이트 노트」(날짜별 바뀐 것) · 「주요 기능」(탭별 할 수 있는 것·숨은 사용법),
 * 그리고 새 판을 받은 뒤 처음 열 때 목록 위에 한 번 보이는 「이번 판에서 바뀐 것」 카드.
 * 자료는 앱에 들어 있는 assets/updates.json · assets/features.json (배포 때 맨 위에 항목 추가).
 *  - updates.json: {"updates":[{"date":"2026-12-22","from":판,"to":판,"items":["글" 또는 {"v":판,"text":"글"}]}]} 최신이 위
 *  - features.json: {"sections":[{"title":"탭 이름","items":["글"]}]}
 * 「바뀐 것」은 작은 저장소(Updater.sp)의 notesSeen(마지막으로 본 판 번호)보다 새 항목만. 새로 설치한 경우는 보이지 않음.
 * 모양은 기존 도우미만: 머리줄(header·circleBtn), card(제목 막대), Ui.tag, 설정 「·」 줄(bullets 와 같은 모양).
 */
final class NotesFeature {
    static final String NOTES = "notes";        // Prefs.screen 값
    static final String FEATURES = "features";  // Prefs.screen 값
    private static final String SEEN = "notesSeen";
    private static final int CARD_MAX = 6;      // 「바뀐 것」 카드에 보일 최대 줄 수

    private final Panel p;
    private static String backTo = "settings"; // 머리줄 ‹ 로 돌아갈 화면
    private static JSONObject updatesJson, featuresJson;

    NotesFeature(Panel p) { this.p = p; }

    static boolean isScreen(String s) { return NOTES.equals(s) || FEATURES.equals(s); }

    /** 화면 열기 (from = 머리줄 ‹ 로 돌아갈 화면: settings / list) */
    void open(String screen, String from) {
        backTo = from;
        Prefs.screen = screen;
        p.render();
    }

    void render() {
        if (FEATURES.equals(Prefs.screen)) renderFeatures(); else renderNotes();
    }

    // ---------------- 자료 ----------------

    private static JSONObject asset(Context c, String name) {
        try (InputStream in = c.getAssets().open(name)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new JSONObject(bo.toString("UTF-8"));
        } catch (Exception e) { return new JSONObject(); }
    }

    private JSONArray updates() {
        if (updatesJson == null) updatesJson = asset(p.ctx, "updates.json");
        JSONArray a = updatesJson.optJSONArray("updates");
        return a == null ? new JSONArray() : a;
    }

    private JSONArray sections() {
        if (featuresJson == null) featuresJson = asset(p.ctx, "features.json");
        JSONArray a = featuresJson.optJSONArray("sections");
        return a == null ? new JSONArray() : a;
    }

    private static String itemText(Object o) {
        if (o instanceof JSONObject) return ((JSONObject) o).optString("text");
        return o == null ? "" : String.valueOf(o);
    }

    /** 항목의 판 번호: {"v":판} 이 없으면 그 날 묶음의 첫 판(from) */
    private static long itemCode(Object o, long from) {
        long v = o instanceof JSONObject ? ((JSONObject) o).optLong("v", 0) : 0;
        return v != 0 ? v : from;
    }

    /** 지금 판이 들어 있는 묶음 = from 이 지금 판 이하인 것 중 가장 위 (판 번호가 to 보다 커도 최신 묶음이면 그것) */
    private int currentIndex(JSONArray ups, long my) {
        for (int i = 0; i < ups.length(); i++) {
            JSONObject u = ups.optJSONObject(i);
            if (u != null && u.optLong("from", 0) <= my) return i;
        }
        return -1;
    }

    private static String dateLabel(String d) {
        // "2026-12-22" → "12월 22일"
        try {
            String[] s = d.split("-");
            return Integer.parseInt(s[1]) + "월 " + Integer.parseInt(s[2]) + "일";
        } catch (Exception e) { return d; }
    }

    private static String rangeLabel(JSONObject u) {
        long f = u.optLong("from", 0), t = u.optLong("to", 0);
        if (f == 0) return t == 0 ? "" : String.valueOf(t);
        return t == 0 || t == f ? String.valueOf(f) : f + "~" + t;
    }

    private SharedPreferences sp() { return Updater.sp(p.ctx); }

    private void markSeen() { sp().edit().putLong(SEEN, Updater.myVersionCode(p.ctx)).apply(); }

    // ---------------- 「이번 판에서 바뀐 것」 (목록 위, 업데이트 직후 1회) ----------------

    /** 보일 것이 없으면 null. 닫거나 업데이트 노트를 열면 다시 안 보임 */
    View whatsNewCard() {
        long my = Updater.myVersionCode(p.ctx);
        if (my <= 0) return null;
        long seen = sp().getLong(SEEN, 0);
        if (seen >= my) return null;
        JSONArray ups = updates();
        int cur = currentIndex(ups, my);
        if (seen == 0) {
            // 이 기능이 처음 들어간 판: 새로 설치했으면 보이지 않고 기억만, 업데이트였으면 지금 판 묶음을 보여 줌
            boolean updated = false;
            try {
                android.content.pm.PackageInfo pi = p.ctx.getPackageManager().getPackageInfo(p.ctx.getPackageName(), 0);
                updated = pi.lastUpdateTime > pi.firstInstallTime + 1000;
            } catch (Exception ignored) {}
            if (!updated || cur < 0) { markSeen(); return null; }
            seen = ups.optJSONObject(cur).optLong("from", 1) - 1;
        }
        List<String> lines = new ArrayList<>();
        for (int i = Math.max(cur, 0); i < ups.length(); i++) {
            JSONObject u = ups.optJSONObject(i);
            if (u == null || u.optLong("from", 0) > my) continue;
            if (i != cur && u.optLong("to", 0) <= seen) break; // 이미 본 날
            JSONArray its = u.optJSONArray("items");
            if (its == null) continue;
            for (int k = 0; k < its.length(); k++) {
                Object o = its.opt(k);
                long v = itemCode(o, u.optLong("from", 0));
                if (v <= seen || v > my) continue;
                String t = itemText(o);
                if (!t.isEmpty()) lines.add(t);
            }
        }
        if (lines.isEmpty()) { markSeen(); return null; }

        LinearLayout c = Ui.card(p.ctx);
        c.addView(Ui.title(p.ctx, "이번 판에서 바뀐 것", "판 " + my));
        LinearLayout bl = bullets(lines.subList(0, Math.min(CARD_MAX, lines.size())));
        c.addView(bl, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        if (lines.size() > CARD_MAX) {
            TextView more = Ui.line(p.ctx, "외 " + (lines.size() - CARD_MAX) + "개 · 「업데이트 노트」에서 전체", 11.5f, Ui.TX3, false);
            more.setPadding(Ui.dp(14), Ui.dp(2), 0, 0);
            c.addView(more);
        }
        LinearLayout br = Ui.row(p.ctx);
        br.setGravity(Gravity.END);
        TextView all = Ui.button(p.ctx, "업데이트 노트");
        all.setOnClickListener(x -> { markSeen(); open(NOTES, "list"); });
        br.addView(all, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
        TextView close = Ui.primary(p.ctx, "닫기");
        close.setOnClickListener(x -> { markSeen(); p.render(); });
        br.addView(close);
        c.addView(br, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
        return c;
    }

    // ---------------- 화면 ----------------

    private LinearLayout screen(String title) {
        LinearLayout v = Ui.col(p.ctx);
        LinearLayout h = p.header();
        h.addView(p.circleBtn("‹", x -> { Prefs.screen = backTo; p.render(); }), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        h.addView(Ui.line(p.ctx, title, 16, Ui.TX, true), Ui.lpw(0, -2, 1));
        h.addView(p.circleBtn("✕", x -> p.svc.closePanel()));
        v.addView(h);
        return v;
    }

    private void finish(LinearLayout v, LinearLayout body) {
        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(body);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
    }

    private void renderNotes() {
        markSeen(); // 노트를 열었으면 「바뀐 것」 카드는 다시 안 띄움
        long my = Updater.myVersionCode(p.ctx);
        LinearLayout v = screen("업데이트 노트");
        LinearLayout b = p.bodyCol();
        JSONArray ups = updates();
        int cur = currentIndex(ups, my);
        TextView top = Ui.line(p.ctx, "지금 쓰는 판 " + my + " · 최신이 위", 11.5f, Ui.TX3, false);
        top.setPadding(Ui.dp(4), 0, 0, Ui.dp(8));
        b.addView(top);
        if (ups.length() == 0) b.addView(p.note("업데이트 기록이 없습니다."));
        for (int i = 0; i < ups.length(); i++) {
            JSONObject u = ups.optJSONObject(i);
            if (u == null) continue;
            String range = rangeLabel(u);
            LinearLayout c = p.card(b, null, null);
            LinearLayout t = Ui.title(p.ctx, dateLabel(u.optString("date")), range.isEmpty() ? null : range);
            t.setGravity(Gravity.CENTER_VERTICAL);
            if (i == cur) {
                View spacer = new View(p.ctx);
                t.addView(spacer, Ui.lpw(0, 1, 1));
                t.addView(Ui.tag(p.ctx, "지금 쓰는 판", Ui.AC));
            }
            c.addView(t);
            List<String> lines = new ArrayList<>();
            JSONArray its = u.optJSONArray("items");
            if (its != null) for (int k = 0; k < its.length(); k++) { String s = itemText(its.opt(k)); if (!s.isEmpty()) lines.add(s); }
            c.addView(bullets(lines), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        }
        TextView feat = Ui.button(p.ctx, "주요 기능 보기");
        feat.setOnClickListener(x -> open(FEATURES, backTo));
        b.addView(feat, Ui.margins(Ui.lp(-2, -2), 0, 2, 0, 12));
        finish(v, b);
    }

    private void renderFeatures() {
        LinearLayout v = screen("주요 기능");
        LinearLayout b = p.bodyCol();
        JSONArray ss = sections();
        if (ss.length() == 0) b.addView(p.note("기능 설명이 없습니다."));
        for (int i = 0; i < ss.length(); i++) {
            JSONObject s = ss.optJSONObject(i);
            if (s == null) continue;
            LinearLayout c = p.card(b, s.optString("title"), null);
            List<String> lines = new ArrayList<>();
            JSONArray its = s.optJSONArray("items");
            if (its != null) for (int k = 0; k < its.length(); k++) { String t = itemText(its.opt(k)); if (!t.isEmpty()) lines.add(t); }
            c.addView(bullets(lines), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        }
        TextView notes = Ui.button(p.ctx, "업데이트 노트 보기");
        notes.setOnClickListener(x -> open(NOTES, backTo));
        b.addView(notes, Ui.margins(Ui.lp(-2, -2), 0, 2, 0, 12));
        finish(v, b);
    }

    /** 「·」 한 줄씩 (설정 화면 안내 줄과 같은 모양) */
    private LinearLayout bullets(List<String> lines) {
        LinearLayout c = Ui.col(p.ctx);
        for (String l : lines) {
            LinearLayout r = Ui.row(p.ctx);
            r.setPadding(0, Ui.dp(2), 0, Ui.dp(2));
            r.addView(Ui.line(p.ctx, "·", 13, Ui.TX3, true), Ui.lp(Ui.dp(14), -2));
            TextView t = Ui.text(p.ctx, l, 13, Ui.TX2, false);
            t.setLineSpacing(0, 1.25f);
            r.addView(t, Ui.lpw(0, -2, 1));
            c.addView(r);
        }
        return c;
    }
}
