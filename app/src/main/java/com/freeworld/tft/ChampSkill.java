package com.freeworld.tft;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 챔피언 상세 맨 위 「스킬」 카드: 스킬 아이콘·이름·마나(시작/최대)·설명(별 1/2/3 수치 색 강조)·변수 표·해금 조건.
 * 자료 = lolchess 챔피언 화면이 부르는 tft.dakgg.io /data/champions (hl=ko). 앱 저장소에 시즌별로 두고 하루 지나면 새로 받음.
 * 못 받으면 카드를 그리지 않음 (화면은 그대로).
 */
final class ChampSkill {
    static final String API = "https://tft.dakgg.io/api/v1/data/champions?hl=ko&season=";
    private static final long MAX_AGE = 24L * 60 * 60 * 1000;

    static final class Skill {
        String name, icon, desc, unlock;
        int start, max;
        String[][] stats = new String[0][]; // {이름, 값, scale 종류}
    }

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static String loadedSeason;
    private static Map<String, Skill> byKey = new HashMap<>();
    private static Map<String, Skill> byName = new HashMap<>();
    private static final Set<String> loading = new HashSet<>();
    private static final Map<String, Long> failed = new HashMap<>(); // 못 받은 시즌 → 실패 시각 (5분 동안 다시 안 두드림)
    private static final long RETRY_MS = 5 * 60_000L;

    private static boolean recentlyFailed(String season) {
        Long t = failed.get(season);
        if (t == null) return false;
        if (System.currentTimeMillis() - t < RETRY_MS) return true;
        failed.remove(season);
        return false;
    }

    private ChampSkill() {}

    /** 유닛 화면 body 맨 위에 자리를 만들고, 자료가 있으면 바로·없으면 받은 뒤 채움 */
    static void attach(Panel p, LinearLayout body, String api, String name) {
        String season = DeckFinderFeature.season(p.data);
        if (season == null) return;
        LinearLayout holder = Ui.col(p.ctx);
        body.addView(holder, Ui.lp(-1, -2));
        Skill s = find(season, api, name);
        if (s != null) { draw(p, holder, s); return; }
        if (recentlyFailed(season)) return;
        Context app = p.ctx.getApplicationContext();
        load(app, season, () -> {
            if (holder.getParent() == null || !api.equals(Prefs.unitPick)) return; // 그새 다른 화면
            Skill got = find(season, api, name);
            if (got != null) draw(p, holder, got);
        });
    }

    private static Skill find(String season, String api, String name) {
        if (!season.equals(loadedSeason)) return null;
        Skill s = byKey.get(api);
        return s != null ? s : name == null ? null : byName.get(name); // 세라핀처럼 키가 다른 변형은 이름으로
    }

    // ================= 자료 =================

    private static File file(Context c, String season) { return new File(c.getFilesDir(), "skills-" + season + ".json"); }

    private static void load(Context app, String season, Runnable done) {
        synchronized (loading) { if (!loading.add(season)) return; }
        new Thread(() -> {
            boolean ok = false;
            try {
                File f = file(app, season);
                String txt = null;
                if (f.exists() && System.currentTimeMillis() - f.lastModified() < MAX_AGE) txt = readFile(f);
                if (txt == null) {
                    try {
                        txt = get(API + season);
                        parse(txt, season); // 읽을 수 있을 때만 저장
                        File tmp = new File(app.getFilesDir(), "skills.tmp");
                        try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(txt.getBytes(StandardCharsets.UTF_8)); }
                        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
                    } catch (Exception e) {
                        txt = f.exists() ? readFile(f) : null; // 새로 못 받으면 예전 것이라도
                    }
                }
                if (txt != null) {
                    Object[] r = parse(txt, season);
                    @SuppressWarnings("unchecked") Map<String, Skill> k = (Map<String, Skill>) r[0];
                    @SuppressWarnings("unchecked") Map<String, Skill> n = (Map<String, Skill>) r[1];
                    main.post(() -> { byKey = k; byName = n; loadedSeason = season; });
                    ok = !k.isEmpty();
                }
            } catch (Throwable ignored) {}
            final boolean fok = ok;
            main.post(() -> {
                synchronized (loading) { loading.remove(season); }
                if (!fok) failed.put(season, System.currentTimeMillis());
                else done.run();
            });
        }, "fw-skill").start();
    }

    private static Object[] parse(String txt, String season) throws Exception {
        JSONObject j = new JSONObject(txt);
        String se = j.optString("season", season);
        if (!season.equals(se)) throw new Exception("season");
        JSONArray cs = j.getJSONArray("champions");
        Map<String, Skill> k = new HashMap<>(), n = new HashMap<>();
        Map<String, Integer> nameCount = new HashMap<>();
        for (int i = 0; i < cs.length(); i++) {
            JSONObject c = cs.optJSONObject(i);
            if (c == null) continue;
            JSONObject sk = c.optJSONObject("skill");
            if (sk == null) continue;
            Skill s = new Skill();
            s.name = sk.optString("name", "");
            s.icon = sk.optString("imageUrl", "");
            s.desc = sk.optString("desc", "");
            s.start = sk.optInt("startingMana", 0);
            s.max = sk.optInt("skillMana", 0);
            JSONArray st = sk.optJSONArray("stats");
            if (st != null) {
                s.stats = new String[st.length()][];
                for (int a = 0; a < st.length(); a++) s.stats[a] = statRow(st.optString(a, ""));
            }
            JSONObject ul = c.optJSONObject("unlock");
            if (ul != null) s.unlock = plain(ul.optString("desc", ""));
            if (s.name.isEmpty() && s.desc.isEmpty()) continue;
            String key = c.optString("ingameKey", "");
            if (!key.isEmpty()) k.put(key, s);
            String nm = c.optString("name", "");
            if (!nm.isEmpty()) { n.put(nm, s); nameCount.merge(nm, 1, Integer::sum); }
        }
        for (Map.Entry<String, Integer> e : nameCount.entrySet()) if (e.getValue() > 1) n.remove(e.getKey()); // 이름이 겹치면 이름으로 짝 짓지 않음
        return new Object[]{k, n};
    }

    private static String readFile(File f) {
        try (InputStream in = new java.io.FileInputStream(f)) { return new String(readAll(in), StandardCharsets.UTF_8); }
        catch (Exception e) { return null; }
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int r; (r = in.read(buf)) > 0; ) bo.write(buf, 0, r);
        return bo.toByteArray();
    }

    private static byte[] getBytes(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setConnectTimeout(10000);
            h.setReadTimeout(20000);
            h.setRequestProperty("Accept", "application/json, image/*");
            h.setRequestProperty("Origin", "https://lolchess.gg");
            h.setRequestProperty("Referer", "https://lolchess.gg/");
            int code = h.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            try (InputStream in = h.getInputStream()) { return readAll(in); }
        } finally { h.disconnect(); }
    }

    private static String get(String url) throws Exception { return new String(getBytes(url), StandardCharsets.UTF_8); }

    // ================= 글자 다듬기 =================

    /** 수치 묶음(「125/210/2400」, 뒤에 「(%i:scaleAP%)」 붙을 수 있음) 또는 남은 아이콘 표시(%i:xxx%) */
    private static final Pattern TOK = Pattern.compile(
            "(\\d+(?:\\.\\d+)?%?(?:\\s*/\\s*\\d+(?:\\.\\d+)?%?)*)(\\s*\\((?:%i|NaN):(\\w+)%(?:(?:%i|NaN):\\w+%)*\\))?|\\((?:(?:%i|NaN):\\w+%)+\\)|(?:%i|NaN):\\w+%");

    /** 태그·아이콘 표시 없는 글자 (해금 조건 등) */
    static String plain(String s) {
        String t = untag(s).replaceAll("\\((?:(?:%i|NaN):\\w+%)+\\)", "").replaceAll("(?:%i|NaN):\\w+%", "");
        return t.replaceAll("[ \\t]+", " ").trim();
    }

    private static String untag(String s) {
        String t = s.replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("<[^>]+>", "");
        return t.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
    }

    /** 피해·계수 종류 색 (주문력=보라, 공격력=주황, 체력=초록 …) */
    static int scaleColor(String scale) {
        if (scale == null) return Ui.AC;
        switch (scale) {
            case "scaleAP": return Ui.dark ? 0xFFC08BFF : 0xFF8A3FD6;
            case "scaleAD": return Ui.dark ? 0xFFFFA654 : 0xFFD06A00;
            case "scaleHealth": return Ui.GOOD;
            case "scaleArmor": return Ui.dark ? 0xFFE8C35A : 0xFFA67C00;
            case "scaleMR": return Ui.dark ? 0xFF6FC7E8 : 0xFF1E88B0;
            case "scaleAS": return Ui.dark ? 0xFFF5D45A : 0xFFB08A00;
            default: return Ui.AC;
        }
    }

    /** 설명: 수치 묶음은 색·굵게, 아이콘 표시는 지움 */
    static CharSequence rich(String raw) {
        String t = untag(raw).replaceAll("[ \\t]+", " ").replaceAll("\\n{3,}", "\n\n").trim();
        SpannableStringBuilder sb = new SpannableStringBuilder();
        Matcher m = TOK.matcher(t);
        int last = 0;
        while (m.find()) {
            sb.append(t, last, m.start());
            last = m.end();
            String num = m.group(1);
            if (num == null) continue; // 남은 아이콘 표시: 지움
            String scale = m.group(3);
            boolean multi = num.indexOf('/') >= 0;
            String shown = num.replaceAll("\\s*/\\s*", "/");
            int st = sb.length();
            sb.append(shown);
            if (multi || scale != null) {
                sb.setSpan(new ForegroundColorSpan(scaleColor(scale)), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new StyleSpan(Typeface.BOLD), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        sb.append(t, last, t.length());
        return sb;
    }

    /** 「피해량: 230(%i:scaleAP%) [230 / 345 / 675]」 → {피해량, 230/345/675, scaleAP} */
    static String[] statRow(String raw) {
        String t = untag(raw);
        Matcher sm = Pattern.compile("(?:%i|NaN):(scale\\w+)%").matcher(t);
        String scale = sm.find() ? sm.group(1) : null;
        int c = t.indexOf(':');
        int mk = t.indexOf('%');
        boolean colon = c > 0 && (mk < 0 || c < mk); // 첫 「:」가 아이콘 표시(%i:…%) 안이면 이름 구분자가 아님
        Matcher b = Pattern.compile("\\[([^\\]]+)\\]").matcher(t);
        boolean br = b.find();
        String name = colon ? t.substring(0, c) : br ? t.substring(0, b.start()) : "";
        String val = br ? b.group(1).replaceAll("\\s*/\\s*", "/").trim() : plain(colon ? t.substring(c + 1) : t);
        return new String[]{plain(name), val, scale};
    }

    // ================= 화면 =================

    private static void draw(Panel p, LinearLayout holder, Skill s) {
        holder.removeAllViews();
        Context ctx = p.ctx;
        LinearLayout c = p.card(holder, null, null);

        // 머리줄: [아이콘] 스킬 이름 … 💧 시작/최대
        LinearLayout h = Ui.row(ctx);
        h.setGravity(Gravity.CENTER_VERTICAL);
        if (s.icon != null && s.icon.startsWith("https://")) {
            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.round(Ui.BG2, 6));
            iv.setClipToOutline(true);
            h.addView(iv, Ui.margins(Ui.lp(Ui.dp(32), Ui.dp(32)), 0, 0, 8, 0));
            loadIcon(ctx.getApplicationContext(), s.icon, iv);
        }
        LinearLayout nc = Ui.col(ctx);
        nc.addView(Ui.line(ctx, "스킬", 10.5f, Ui.TX3, false));
        TextView nm = Ui.line(ctx, s.name, 14, Ui.TX, true);
        nm.setPadding(0, Ui.dp(2), 0, 0);
        nc.addView(nm);
        h.addView(nc, Ui.lpw(0, -2, 1));
        if (s.max > 0) {
            TextView mn = Ui.line(ctx, "💧 " + s.start + "/" + s.max, 13, Ui.dark ? 0xFF6FB8FF : 0xFF1F7FD8, true);
            mn.setPadding(Ui.dp(8), 0, 0, 0);
            h.addView(mn);
        }
        c.addView(h, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));

        // 설명: 3줄 넘으면 「더 보기」
        if (!s.desc.isEmpty()) {
            TextView d = Ui.text(ctx, rich(s.desc), 12.5f, Ui.TX, false);
            d.setLineSpacing(0, 1.25f);
            d.setMaxLines(3);
            d.setEllipsize(TextUtils.TruncateAt.END);
            c.addView(d, Ui.lp(-1, -2));
            TextView more = Ui.line(ctx, "더 보기", 11.5f, Ui.AC, true);
            more.setPadding(0, Ui.dp(5), Ui.dp(12), Ui.dp(2));
            more.setVisibility(View.GONE);
            boolean[] open = {false};
            more.setOnClickListener(x -> {
                open[0] = !open[0];
                d.setMaxLines(open[0] ? Integer.MAX_VALUE : 3);
                d.setEllipsize(open[0] ? null : TextUtils.TruncateAt.END);
                more.setText(open[0] ? "접기" : "더 보기");
            });
            c.addView(more, Ui.lp(-2, -2));
            d.post(() -> {
                android.text.Layout l = d.getLayout();
                if (l != null && l.getLineCount() > 0 && l.getEllipsisCount(l.getLineCount() - 1) > 0) more.setVisibility(View.VISIBLE);
            });
        }

        // 구분선 + 변수 표
        boolean any = false;
        for (String[] r : s.stats) if (r != null && !r[1].isEmpty()) { any = true; break; }
        if (any) {
            View ln = new View(ctx);
            ln.setBackgroundColor(Ui.LN);
            c.addView(ln, Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(1))), 0, 8, 0, 6));
            for (String[] r : s.stats) {
                if (r == null || r[1].isEmpty()) continue;
                LinearLayout row = Ui.row(ctx);
                row.setGravity(Gravity.CENTER_VERTICAL);
                TextView k = Ui.text(ctx, r[0].isEmpty() ? "수치" : r[0], 12, Ui.TX2, false);
                row.addView(k, Ui.lpw(0, -2, 1));
                TextView v = Ui.line(ctx, r[1], 12.5f, scaleColor(r[2]), true);
                v.setGravity(Gravity.END);
                v.setPadding(Ui.dp(8), 0, 0, 0);
                row.addView(v);
                c.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 2));
            }
        }

        // 해금 조건
        if (s.unlock != null && !s.unlock.isEmpty()) {
            View ln = new View(ctx);
            ln.setBackgroundColor(Ui.LN);
            c.addView(ln, Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(1))), 0, 8, 0, 6));
            SpannableStringBuilder sb = new SpannableStringBuilder("해금 조건: ");
            sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(s.unlock);
            TextView u = p.note("");
            u.setText(sb);
            c.addView(u, Ui.lp(-1, -2));
        }
    }

    // ================= 스킬 아이콘 (앱 저장소에 한 번 받아 둠) =================

    private static final android.util.LruCache<String, Bitmap> icons = new android.util.LruCache<>(48);

    private static void loadIcon(Context app, String url, ImageView iv) {
        Bitmap b = icons.get(url);
        if (b != null) { iv.setImageBitmap(b); return; }
        iv.setTag(url);
        new Thread(() -> {
            Bitmap got = null;
            try {
                File dir = new File(app.getFilesDir(), "skillicons");
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, Integer.toHexString(url.hashCode()) + ".img");
                byte[] bytes;
                if (f.exists() && f.length() > 0) {
                    try (InputStream in = new java.io.FileInputStream(f)) { bytes = readAll(in); }
                } else {
                    bytes = getBytes(url);
                    try (FileOutputStream o = new FileOutputStream(f)) { o.write(bytes); }
                }
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = 1;
                BitmapFactory.Options probe = new BitmapFactory.Options();
                probe.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(bytes, 0, bytes.length, probe);
                while (probe.outWidth / (o.inSampleSize * 2) >= 96) o.inSampleSize *= 2;
                got = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
            } catch (Throwable ignored) {}
            final Bitmap fb = got;
            if (fb == null) return;
            main.post(() -> {
                icons.put(url, fb);
                if (url.equals(iv.getTag())) iv.setImageBitmap(fb);
            });
        }, "fw-skillicon").start();
    }
}
