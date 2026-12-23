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
 * + 「패치 변경」 칩: 이번 패치에서 바뀐 것 (공식 패치 노트 줄 + 게임 자료 수치 비교). 수집기 tools/patchnotes.mjs 의 patchNotes 칸.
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

    static boolean available(Data d) { return d != null && ((d.delta != null && !d.delta.rows.isEmpty()) || d.patchNotes != null); }

    private List<String[]> kinds(Data.Delta dl, Data.PatchNotes pn) {
        List<String[]> t = new ArrayList<>();
        if (dl != null) for (String[] k : new String[][]{{"c", "조합"}, {"u", "챔피언"}, {"i", "아이템"}, {"a", "증강"}})
            if (dl.of(k[0]).length > 0) t.add(k);
        if (pn != null) t.add(new String[]{PATCH, "패치 변경"});
        return t;
    }

    void renderList(LinearLayout v) {
        Data.Delta dl = p.data.delta;
        Data.PatchNotes pn = p.data.patchNotes;
        List<String[]> ks = kinds(dl, pn);
        String cur = ks.get(0)[0];
        for (String[] k : ks) if (k[0].equals(kind)) cur = k[0];
        final String[][] opts = ks.toArray(new String[0][]);

        LinearLayout top = Ui.col(p.ctx);
        top.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(4));
        top.addView(p.hscroll(p.chipRow(opts, cur, i -> kind = opts[i][0])));
        boolean patch = PATCH.equals(cur);
        TextView hint = Ui.line(p.ctx, patch ? patchBasis(pn) : basis(dl), 11, Ui.TX3, false);
        hint.setPadding(Ui.dp(2), Ui.dp(6), 0, 0);
        top.addView(hint);
        v.addView(top);

        ScrollView sv = new ScrollView(p.ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = Ui.col(p.ctx);
        body.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        sv.addView(body);
        if (patch) {
            renderPatch(body, pn);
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

    /** 안내: 19.2b 패치 · 공식 패치 노트(12-16 게시) */
    private static String patchBasis(Data.PatchNotes pn) {
        String s = pn.patch.isEmpty() ? "이번 패치" : pn.patch + " 패치";
        if (pn.secs.length > 0) s += " · 공식 패치 노트" + (pn.date.length() >= 10 ? "(" + pn.date.substring(5) + " 게시)" : "");
        if (pn.stat.length > 0) s += " · 수치 비교";
        return s;
    }

    private void renderPatch(LinearLayout body, Data.PatchNotes pn) {
        // 원문 링크 (공지 띠와 같은 모양의 한 줄 카드)
        if (!pn.url.isEmpty()) {
            LinearLayout c = p.card(body, null, null);
            LinearLayout r = Ui.row(p.ctx);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, Ui.dp(2), 0, Ui.dp(2));
            LinearLayout tc = Ui.col(p.ctx);
            tc.addView(Ui.line(p.ctx, "패치 노트 원문 열기", 13, Ui.AC, true));
            TextView st = Ui.line(p.ctx, pn.title.isEmpty() ? "공식 사이트" : pn.title, 11, Ui.TX3, false);
            st.setPadding(0, Ui.dp(2), 0, 0);
            tc.addView(st);
            r.addView(tc, Ui.lpw(0, -2, 1));
            r.addView(Ui.line(p.ctx, "›", 16, Ui.TX3, false));
            r.setOnClickListener(x -> p.openUrl(pn.url));
            c.addView(r);
        }
        for (Data.PatchSec sec : pn.secs)
            groupCard(body, sec.title, sec.en ? "한국어판에 아직 없어 영문을 기계 번역" : null, sec.groups);
        if (pn.stat.length > 0)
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

    private View groupView(Data.PatchGroup g) {
        LinearLayout box = Ui.col(p.ctx);
        box.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
        boolean k = known(g);
        if (!g.name.isEmpty()) {
            LinearLayout head = Ui.row(p.ctx);
            head.setGravity(Gravity.CENTER_VERTICAL);
            if (k) {
                Widgets.IconRow ic = new Widgets.IconRow(p.ctx, 24, false);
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
                head.addView(ic, Ui.margins(Ui.lp(-2, -2), 0, 0, 8, 0));
            }
            head.addView(Ui.line(p.ctx, g.name, 13, Ui.TX, true), Ui.lpw(0, -2, 1));
            box.addView(head, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 3));
        }
        for (Data.PatchLine l : g.lines) {
            LinearLayout r = Ui.row(p.ctx);
            r.setGravity(Gravity.TOP);
            r.setPadding(0, Ui.dp(2), 0, Ui.dp(2));
            int col = l.dir > 0 ? Ui.GOOD : l.dir < 0 ? Ui.BAD : Ui.TX3;
            TextView m = Ui.line(p.ctx, l.dir > 0 ? "▲" : l.dir < 0 ? "▼" : "·", 11, col, true);
            m.setGravity(Gravity.CENTER);
            r.addView(m, Ui.lp(Ui.dp(16), -2));
            TextView t = Ui.text(p.ctx, l.text, 12, Ui.TX2, false);
            t.setLineSpacing(0, 1.15f);
            r.addView(t, Ui.lpw(0, -2, 1));
            box.addView(r);
        }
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
