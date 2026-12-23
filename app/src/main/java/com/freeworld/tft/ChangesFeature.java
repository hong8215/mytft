package com.freeworld.tft;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 「변화」 탭: 어제(직전 수집) 대비 평균 등수가 오른 것·떨어진 것 상위 5개씩 — 조합·챔피언·아이템·증강.
 * 자료는 수집기(tools/delta.mjs)가 data.json 의 delta 칸에 넣음.
 * + 「패치 변경」 칩: 이번 패치에서 바뀐 것 (패치 노트 줄 + 게임 자료 수치 비교). 수집기 tools/patchnotes.mjs 의 patchNotes 칸.
 *   그 아래 패치 칩 줄(최신이 왼쪽)로 이번 세트의 지난 패치도 봄: 이번 패치는 data.json 것, 지난 패치는 data 가지의
 *   patchnotes/<패치>.json 을 고를 때 받아 앱 폴더에 둠 (바뀌지 않는 파일이라 한 번만 받음). 받는 중·실패 모양은 순위표와 같음
 * delta·patchNotes 둘 다 없는 옛 데이터·첫날은 탭이 안 보임. 하나만 있으면 그 칩만.
 * 숫자는 수집 기준(기본 랭크·기본 기간) 그대로라 앱에서 고른 랭크·기간과 무관합니다.
 * 모양은 기존 것 재사용: 위 고르기 = chipRow, 묶음 = card(제목 막대), 평균 등수 색 = Ui.avgColor, 오름/내림 = Ui.GOOD/BAD.
 */
final class ChangesFeature {
    static final String ID = "changes";
    static final String LABEL = "변화";
    private static final int SHOW = 5;
    /** 고른 종류 (앱을 다시 켜면 처음 것) */
    private static String kind = "";

    private final Panel p;

    ChangesFeature(Panel p) { this.p = p; }

    /** 「패치 변경」 칩 */
    private static final String PATCH = "p";
    /** 고른 패치 (앱을 다시 켜면 이번 패치) */
    private static String patchPick = "";
    /** 받아 둔 지난 패치 · 받는 중 · 실패 문구 (패치 번호별) */
    private static final java.util.Map<String, Data.PatchNotes> LOADED = new java.util.HashMap<>();
    private static final java.util.Set<String> LOADING = new java.util.HashSet<>();
    private static final java.util.Map<String, String> ERRS = new java.util.HashMap<>();

    static boolean available(Data d) { return d != null && ((d.delta != null && !d.delta.rows.isEmpty()) || d.patchNotes != null); }

    private List<String[]> kinds(Data.Delta dl, Data.PatchNotes pn) {
        List<String[]> t = new ArrayList<>();
        if (pn != null) t.add(new String[]{PATCH, "패치노트"}); // 맨 왼쪽 (12-23 사용자)
        if (dl != null) for (String[] k : new String[][]{{"c", "조합"}, {"u", "챔피언"}, {"i", "아이템"}, {"a", "증강"}})
            if (dl.of(k[0]).length > 0) t.add(k);
        return t;
    }

    void renderList(LinearLayout v) {
        Data.Delta dl = p.data.delta;
        Data.PatchNotes pn = p.data.patchNotes;
        List<String[]> ks = kinds(dl, pn);
        String cur = ks.get(0)[0];
        for (String[] k : ks) if (k[0].equals(kind)) cur = k[0];
        kind = cur; // 다 받은 뒤 다시 그릴지 볼 때 씀
        final String[][] opts = ks.toArray(new String[0][]);

        LinearLayout top = Ui.col(p.ctx);
        top.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(4));
        top.addView(p.hscroll(p.chipRow(opts, cur, i -> kind = opts[i][0])));
        boolean patch = PATCH.equals(cur);
        Data.PatchRef ref = patch ? pickedRef(pn) : null;
        if (patch && pn.hist.length > 1) {
            final String[][] po = new String[pn.hist.length][];
            for (int i = 0; i < pn.hist.length; i++) po[i] = new String[]{pn.hist[i].p, chipLabel(pn.hist[i])};
            top.addView(p.hscroll(p.chipRow(po, ref.p, i -> patchPick = po[i][0])), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        }
        TextView hint = Ui.line(p.ctx, patch ? patchBasis(pn, ref) : basis(dl), 11, Ui.TX3, false);
        hint.setPadding(Ui.dp(2), Ui.dp(6), 0, 0);
        top.addView(hint);
        v.addView(top);

        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = Ui.col(p.ctx);
        body.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        sv.addView(body);
        if (patch) {
            renderPatch(body, pn, ref);
            v.addView(sv, Ui.lpw(-1, 0, 1));
            p.setContent(v);
            return;
        }

        List<Data.DeltaRow> up = new ArrayList<>(), dn = new ArrayList<>();
        for (Data.DeltaRow r : dl.of(cur)) {
            if (!exists(cur, r.api)) continue; // 지금 데이터에 없는 것 (조합 목록이 바뀜 등)
            if (r.d > 0) up.add(r); else if (r.d < 0) dn.add(r);
        }
        up.sort((a, b) -> Float.compare(b.d, a.d));
        dn.sort((a, b) -> Float.compare(a.d, b.d));
        section(body, "오른 것", "평균 등수가 좋아진 순", cur, up);
        section(body, "떨어진 것", "평균 등수가 나빠진 순", cur, dn);
        body.addView(p.note("평균 등수 변화가 0.01 미만이거나 표본이 적은 것은 뺐습니다. 누르면 상세로 갑니다."));
        v.addView(sv, Ui.lpw(-1, 0, 1));
        p.setContent(v);
    }

    /** 비교 기준 안내: 어제(12-21 10:23) 대비 · 에메랄드+ 최근 3일 */
    private static String basis(Data.Delta dl) {
        String when = dl.baseDate.length() >= 10 ? dl.baseDate.substring(5) : dl.baseDate;
        if (!dl.baseTime.isEmpty()) when += " " + dl.baseTime;
        String head = dl.patchChanged ? "패치 전(" + dl.basePatch + " · " + when + ") 대비" : "어제(" + when + ") 대비";
        String r = dl.rank.isEmpty() ? "" : " · " + Data.rankName(dl.rank);
        return head + r + (dl.days > 0 ? " 최근 " + dl.days + "일" : "") + " · 고른 랭크·기간과 무관";
    }

    private boolean exists(String k, String api) {
        switch (k) {
            case "c": return p.data.byId.containsKey(api);
            case "u": return p.data.units.containsKey(api);
            case "i": return p.data.items.containsKey(api);
            case "a": return p.data.augs.containsKey(api);
            default: return false;
        }
    }

    private void section(LinearLayout body, String title, String hint, String k, List<Data.DeltaRow> rows) {
        LinearLayout c = p.card(body, title, hint);
        if (rows.isEmpty()) { c.addView(p.note("없음")); return; }
        for (int i = 0; i < rows.size() && i < SHOW; i++) {
            if (i > 0) c.addView(Ui.divider(p.ctx));
            c.addView(row(k, rows.get(i)));
        }
    }

    private View row(String k, Data.DeltaRow r) {
        LinearLayout row = Ui.row(p.ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(6), 0, Ui.dp(6));

        Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 30, false);
        String name;
        switch (k) {
            case "c": {
                Data.Comp cp = p.data.byId.get(r.api);
                name = cp.name == null ? "" : cp.name;
                String[] us = cp.stars != null && cp.stars.length > 0 ? cp.stars : cp.units;
                for (int j = 0; j < us.length && j < 2; j++) ic.es.add(Widgets.unitEntry(p.data, us[j], null, null, null));
                break;
            }
            case "u":
                name = p.unitName(r.api);
                ic.es.add(Widgets.unitEntry(p.data, r.api, null, null, null));
                break;
            case "i":
                name = p.itemName(r.api);
                ic.es.add(Widgets.itemEntry(p.data, r.api, null));
                break;
            default: {
                Data.Aug da = p.data.augs.get(r.api);
                name = da == null ? r.api : da.name;
                Widgets.IconRow.E e = new Widgets.IconRow.E();
                e.b = p.augIcon(r.api); e.label = name; e.border = Ui.LN; e.kind = 'a'; e.api = r.api;
                ic.es.add(e);
            }
        }
        row.addView(ic, Ui.margins(Ui.lp(-2, -2), 0, 0, 8, 0));

        LinearLayout nc = Ui.col(p.ctx);
        nc.addView(Ui.line(p.ctx, name, 13, Ui.TX, true));
        String pk = "픽률 " + Ui.pct(r.pick);
        if (Math.abs(r.dPick) >= 0.0005f) pk += String.format(Locale.ROOT, " (%s%.1f%%p)", r.dPick > 0 ? "+" : "−", Math.abs(r.dPick) * 100);
        TextView sub = Ui.line(p.ctx, pk + (r.n > 0 ? String.format(Locale.ROOT, " · %,d회", r.n) : ""), 11, Ui.TX2, false);
        sub.setPadding(0, Ui.dp(2), 0, 0);
        nc.addView(sub);
        row.addView(nc, Ui.lpw(0, -2, 1));

        LinearLayout rc = Ui.col(p.ctx);
        rc.setGravity(Gravity.END);
        TextView a = Ui.line(p.ctx, Ui.f2(r.avg), 14, Ui.avgColor(r.avg), true);
        a.setGravity(Gravity.END);
        rc.addView(a);
        boolean good = r.d > 0;
        TextView d = Ui.line(p.ctx, (good ? "▲" : "▼") + Ui.f2(Math.abs(r.d)), 11.5f, good ? Ui.GOOD : Ui.BAD, true);
        d.setGravity(Gravity.END);
        d.setPadding(0, Ui.dp(2), 0, 0);
        rc.addView(d);
        row.addView(rc, Ui.margins(Ui.lp(-2, -2), 8, 0, 2, 0));

        row.setOnClickListener(x -> {
            switch (k) {
                case "c": p.openComp(r.api); break;
                case "u": p.openUnit(r.api); break;
                case "i": p.openItem(r.api); break;
                default: p.openAug(r.api);
            }
        });
        return row;
    }

    // ---------- 패치 변경 ----------

    /** 고른 패치: 고른 것이 목록에 없으면 이번 패치(없으면 맨 앞). 목록이 없는 옛 데이터면 null (이번 패치만) */
    private static Data.PatchRef pickedRef(Data.PatchNotes pn) {
        if (pn.hist.length == 0) return null;
        Data.PatchRef now = null;
        for (Data.PatchRef r : pn.hist) { if (r.p.equals(patchPick)) return r; if (r.p.equals(pn.patch) && now == null) now = r; }
        return now != null ? now : pn.hist[0];
    }

    private static boolean isCurrent(Data.PatchNotes pn, Data.PatchRef r) { return r == null || r.p.equals(pn.patch) || r.f.isEmpty(); }

    /** 패치 칩 글자: 「19.2b · 12/19」 */
    private static String chipLabel(Data.PatchRef r) {
        return r.d.length() >= 10 ? r.p + " · " + Integer.parseInt(r.d.substring(5, 7)) + "/" + r.d.substring(8, 10) : r.p;
    }

    /** 안내: 19.2b 패치(12-19) · lolchess.gg 정리 · 수치 비교 */
    private static String patchBasis(Data.PatchNotes pn, Data.PatchRef r) {
        boolean now = isCurrent(pn, r);
        String p0 = now ? pn.patch : r.p, d = now ? pn.date : r.d;
        String s = (p0.isEmpty() ? "이번 패치" : p0 + " 패치") + (d.length() >= 10 ? "(" + d.substring(5) + ")" : "");
        if (now) {
            if (pn.secs.length > 0) s += "lolchess".equals(pn.src) ? " · lolchess.gg 정리" : " · 공식 패치 노트";
            if (pn.stat.length > 0) s += " · 수치 비교";
        } else s += " · lolchess.gg 정리 · " + r.n + "줄";
        return s;
    }

    /** 고른 패치 보여 주기: 이번 패치는 바로, 지난 패치는 받아 둔 것 / 받는 중 / 실패 상자 */
    private void renderPatch(LinearLayout body, Data.PatchNotes pn, Data.PatchRef ref) {
        if (isCurrent(pn, ref)) { showPatch(body, pn, true); return; }
        final String key = ref.p;
        Data.PatchNotes got = LOADED.get(key);
        if (got != null) { showPatch(body, got, false); return; }
        String err = ERRS.get(key);
        if (err != null) { errorBox(body, err, () -> { ERRS.remove(key); p.render(); }); return; }
        loadingBox(body, "불러오는 중…");
        if (!LOADING.add(key)) return;
        Updater.fetchKept(p.ctx, ref.f, (b, e) -> {
            LOADING.remove(key);
            Data.PatchNotes x = b == null ? null : Data.readPatchFile(b);
            if (x != null) LOADED.put(key, x); else ERRS.put(key, e != null ? e : "패치 변경을 읽지 못했습니다.");
            // 아직 이 화면(변화 › 패치 변경 › 그 패치)을 보고 있을 때만 다시 그림
            Data.PatchRef now = p.data == null || p.data.patchNotes == null ? null : pickedRef(p.data.patchNotes);
            if (ID.equals(Prefs.mode) && PATCH.equals(kind) && now != null && key.equals(now.p)) p.render();
        });
    }

    /** 받는 중 (순위표 LeaderboardFeature.loadingBox 와 같은 모양) */
    private void loadingBox(LinearLayout parent, String s) {
        LinearLayout row = Ui.row(p.ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(4), Ui.dp(10), Ui.dp(4), Ui.dp(10));
        android.widget.ProgressBar pb = new android.widget.ProgressBar(p.ctx);
        pb.setIndeterminate(true);
        row.addView(pb, Ui.margins(Ui.lp(Ui.dp(20), Ui.dp(20)), 0, 0, 8, 0));
        row.addView(Ui.line(p.ctx, s, 12.5f, Ui.TX2, false));
        parent.addView(row);
    }

    /** 실패 상자 (순위표 LeaderboardFeature.errorBox 와 같은 모양) */
    private void errorBox(LinearLayout parent, String msg, Runnable retry) {
        LinearLayout c = Ui.col(p.ctx);
        c.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(12), Ui.dp(10));
        c.setBackground(Ui.round((Ui.BAD & 0x00FFFFFF) | 0x1C000000, 8));
        c.addView(Ui.text(p.ctx, msg == null ? "불러오지 못했습니다." : msg, 12.5f, Ui.TX, false));
        TextView again = Ui.primary(p.ctx, "다시 시도");
        again.setOnClickListener(x -> retry.run());
        c.addView(again, Ui.margins(Ui.lp(-2, -2), 0, 8, 0, 0));
        parent.addView(c, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 4));
    }

    /** 패치 하나 그리기. current = 이번 패치 (수치 비교 카드는 이번 패치에만) */
    private void showPatch(LinearLayout body, Data.PatchNotes pn, boolean current) {
        // 원문 링크 (공지 띠와 같은 모양의 한 줄 카드)
        if (!pn.url.isEmpty()) {
            LinearLayout c = p.card(body, null, null);
            LinearLayout r = Ui.row(p.ctx);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, Ui.dp(2), 0, Ui.dp(2));
            LinearLayout tc = Ui.col(p.ctx);
            tc.addView(Ui.line(p.ctx, "패치 노트 원문 열기", 13, Ui.AC, true));
            TextView st = Ui.line(p.ctx, pn.title.isEmpty() ? "공식 사이트 · " + pn.patch + " 패치" : pn.title, 11, Ui.TX3, false);
            st.setPadding(0, Ui.dp(2), 0, 0);
            tc.addView(st);
            r.addView(tc, Ui.lpw(0, -2, 1));
            r.addView(Ui.line(p.ctx, "›", 16, Ui.TX3, false));
            r.setOnClickListener(x -> p.openUrl(pn.url));
            c.addView(r);
        }
        for (Data.PatchSec sec : pn.secs)
            groupCard(body, sec.title, sec.en ? "한국어판에 아직 없어 영문을 기계 번역" : null, sec.groups);
        if (current && pn.stat.length > 0)
            groupCard(body, "수치로 본 변경" + (pn.statFrom.isEmpty() ? "" : " (" + pn.statFrom + " → " + pn.patch + ")"), "게임 자료 비교 · 이름은 설명 글에서 따옴", pn.stat);
        body.addView(p.note("▲ 상향 · ▼ 하향은 숫자로 짐작한 표시라 틀릴 수 있습니다. 챔피언·아이템·증강을 누르면 상세로 갑니다."));
    }

    private void groupCard(LinearLayout body, String title, String hint, Data.PatchGroup[] gs) {
        LinearLayout c = p.card(body, title, hint);
        for (int i = 0; i < gs.length; i++) {
            if (i > 0) c.addView(Ui.divider(p.ctx));
            c.addView(groupView(gs[i]));
        }
    }

    /** 지금 데이터에 아이콘·상세가 있는 종류인지 */
    private boolean known(Data.PatchGroup g) {
        if (g.api.isEmpty()) return false;
        switch (g.kind) {
            case "u": return p.data.units.containsKey(g.api);
            case "i": return p.data.items.containsKey(g.api);
            case "a": return p.data.augs.containsKey(g.api);
            case "t": return p.data.traits.containsKey(g.api);
            default: return false;
        }
    }

    /** 한 묶음 = 한 줄: 왼쪽 [아이콘 이름], 오른쪽 바뀐 내용 (여러 줄이면 오른쪽에 쌓임) — 12-23 사용자 「캐릭터 이름 패치 내용 한 줄로」 */
    private View groupView(Data.PatchGroup g) {
        boolean wide = p.roomy(); // 넓은 패널(가로)만 한 줄, 좁으면 이름 밑에 내용 (줄바꿈이 너무 많아지지 않게)
        LinearLayout box = wide ? Ui.row(p.ctx) : Ui.col(p.ctx);
        if (wide) box.setGravity(Gravity.TOP);
        box.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
        boolean k = known(g);
        if (!g.name.isEmpty()) {
            LinearLayout head = Ui.row(p.ctx);
            head.setGravity(Gravity.CENTER_VERTICAL);
            if (k && !"a".equals(g.kind)) { // 증강은 아이콘 없이 이름만 (12-23 사용자)
                Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 20, false);
                switch (g.kind) {
                    case "u": ic.es.add(Widgets.unitEntry(p.data, g.api, null, null, null)); break;
                    case "i": ic.es.add(Widgets.itemEntry(p.data, g.api, null)); break;
                    case "a": {
                        Widgets.IconRow.E e = new Widgets.IconRow.E();
                        e.b = p.augIcon(g.api); e.label = g.name; e.border = Ui.LN; e.kind = 'a'; e.api = g.api;
                        ic.es.add(e);
                        break;
                    }
                    default: {
                        Widgets.IconRow.E e = new Widgets.IconRow.E();
                        e.b = Icons.get('t', g.api); e.label = g.name; e.border = Ui.BG3;
                        ic.es.add(e);
                    }
                }
                head.addView(ic, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
            }
            TextView nm = Ui.text(p.ctx, g.name, 12.5f, Ui.TX, true);
            nm.setMaxLines(2);
            head.addView(nm, Ui.lpw(0, -2, 1));
            box.addView(head, wide ? Ui.margins(Ui.lp(Ui.dp(120), -2), 0, 0, 8, 0) : Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 3));
        }
        LinearLayout ls = Ui.col(p.ctx);
        for (Data.PatchLine l : g.lines) {
            LinearLayout r = Ui.row(p.ctx);
            r.setGravity(Gravity.TOP);
            r.setPadding(0, Ui.dp(1), 0, Ui.dp(1));
            int col = l.dir > 0 ? Ui.GOOD : l.dir < 0 ? Ui.BAD : Ui.TX3;
            TextView m = Ui.line(p.ctx, l.dir > 0 ? "▲" : l.dir < 0 ? "▼" : "·", 11, col, true);
            m.setGravity(Gravity.CENTER);
            r.addView(m, Ui.lp(Ui.dp(14), -2));
            TextView t = Ui.text(p.ctx, l.text, 12, Ui.TX2, false);
            t.setLineSpacing(0, 1.15f);
            r.addView(t, Ui.lpw(0, -2, 1));
            ls.addView(r);
        }
        box.addView(ls, wide ? Ui.lpw(0, -2, 1) : Ui.lp(-1, -2));
        if (k && !"t".equals(g.kind)) box.setOnClickListener(x -> {
            switch (g.kind) {
                case "u": p.openUnit(g.api); break;
                case "i": p.openItem(g.api); break;
                default: p.openAug(g.api);
            }
        });
        return box;
    }
}
