package com.freeworld.tft;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 상징 밸류업: 조합 하나에 고른 상징을 달았을 때, 특성 단계를 떨어뜨리지 않고 약한 자리를 더 좋은 챔피언으로 바꾸는 제안.
 * 바꿈 한 줄은 점수 틀 하나(W 가중치 표 · score())로 평가함. 게임 상식은 규칙으로 흩지 않고 이 표의 항목으로 넣음.
 *
 * 밸류업의 뜻 (사용자 기준, 12/22)
 *  - 기본: 상징이 시너지 숫자를 대신 채워 주니, 시너지용으로만 있던 저코스트(역할 없음 · 1~2코)를 빼고 고코스트 강한 챔피언을 넣음.
 *  - 대표: 같은 특성을 가진 더 높은 코스트 유닛으로 바꿈 (가렌 4코 → 라칸 7코, 둘 다 안무가). 숫자는 그대로, 유닛만 강해짐.
 *  - 코스트가 내려가는 바꿈(5코 빼고 3코)은 시너지가 올라도 밸류업이 아님 → 「시너지 바꿈 · 코스트 ↓」로 뒤에 보여 주고 덱 점수는 W.DOWN 배만.
 *    판단: 한 줄의 넣는 유닛 코스트 합 < 빼는 유닛 코스트 합 (1명 빼고 2명 넣기 같은 바꿈도 같은 셈으로 다룰 수 있게 합으로 봄).
 *    예외: 조합의 핵심 특성이 「높은 단계」로 오르면 코스트가 내려가도 밸류업 (펜타킬 5→7 등). high() 참고.
 *
 * 자료에서 쓰는 것 (게임 지식 대신)
 *  - 특성 수 = 조합 유닛 + 상징(그 특성 +1). K/DA 는 별 합 (조합 stars = 3성, 나머지 2성, 상징 +2 — 스미치 계산과 같음).
 *    단계 = BuilderFeature.level. 고유 특성(bp 가 [1] 하나뿐 — 가렌 「신스웨이브」 같은 단독 특성)의 1명 단계는 셈에서 뺌(lv) →
 *    사라져도 손해·「특성 유지」 판단에 안 들어감 (점수 0). bp 가 1로 시작하고 위 단계도 있는 특성(R&B [1,2], 하트스틸 [1,3,5,7,7])은
 *    1명도 단계로 셈 → 잃으면 손해, 얻으면 가치 (12-24 사용자: R&B 는 1명만 있어도 쓸 만함).
 *  - 두 칸 유닛(TWO_SLOT, 내셔 남작): 조합 자료에 두 번 들어간 것은 하나로 줄이고, 레벨 = 칸 합(두 칸 유닛 2, 나머지 1).
 *    바꾸기는 칸 수가 같은 것끼리만(바론 ↔ 1칸 유닛 바꾸지 않음 — 칸이 남거나 모자람). 레벨업에서만 빈 칸 1개 + 1명 빼고 바론 넣기 허용.
 *  - 역할(role): 유닛 자료에 역할 칸이 없음(data.json units = 이름·코스트·특성뿐). 그래서 아이템으로 판정:
 *      아이템 분류 = 게임 자료 아이템 능력치 줄(Item.stat). 체력·방어력·마법 저항력·내구력이 공격력·주문력·공격 속도·치명타·피해 증폭·흡혈보다 많으면 탱커 아이템,
 *        반대면 딜 아이템, 같으면 모름 (상징·능력치 없는 아이템은 모름).
 *      이 조합에서 가장 많이 쓴 묶음(게임 3% 이상 — 조합 줄에 아이템이 보이는 기준):
 *        3개 묶음 = 예전 캐리 판정 그대로. 탱커 아이템이 더 많으면 「탱커(아이템 3개)」, 아니면 「캐리」.
 *        1~2개 묶음 = 탱커 아이템이 많으면 탱커, 딜 아이템이 많으면 서브캐리.
 *      조합 묶음이 없으면 전체 자료(unitInfo) 가장 많이 쓴 묶음이 탱커 아이템이면 탱커 (탱커는 어느 덱에서나 앞줄이라서).
 *        전체 자료가 딜 묶음이어도 이 조합에서 아이템을 안 들면 서브캐리로 보지 않음 (올라프처럼 다른 덱 캐리가 여기선 시너지용).
 *      그 밖은 모름 → 제약 없음. 넣는 유닛은 전체 자료로 탱커 / 딜러 / 모름.
 *  - 캐리·서브캐리는 빼지 않음. 탱커 자리는 W.TANK_* 로 뒤로, 딜러로 확인된 유닛으로 채우면 감점 (아이템 3개 탱커는 금지 — 아이템 옮길 곳이 없어짐).
 *  - 계산한 단계가 조합 자료의 단계와 다른 특성(특수 조건 특성)을 가진 유닛도 빼지 않음.
 *  - 핵심 특성(core) = 조합 자료 특성(traitApi·traitLv) 중 (가) 이름이 조합 이름에 들어간 것, (나) 조합 자료 단계의 색(st)이 가장 높은 것. 여러 명 특성만.
 *  - 넣을 유닛 = 앱 유닛 목록(unitInfo)의 챔피언. 해금 유닛·7코스트가 뽑히면, 같은 자리에서 그 바꿈이 올리는 특성 단계를 똑같이 맞추는
 *    바로 쓸 수 있는 유닛 중 가장 좋은 것을 「먼저」 넣고 「해금되면 ○○」을 같이 보여 줌 (맞출 유닛이 없으면 해금 유닛 그대로).
 *  - 상징 하나마다 한 자리. 「상징을 하나 더 살리거나(단계를 올리거나 단계를 지켜 줌) 상징 특성 단계를 올리는」 바꿈만 골라 차례로 적용(추천).
 *    추천 1단계는 밸류업만, 그래도 상징이 남으면 2단계에서 코스트 ↓ 바꿈까지 허용(「시너지 바꿈 · 코스트 ↓」 추천 줄, 보드엔 안 넣음).
 *  - 갈래: 같은 특성 · 코스트 ↑ / 상징 특성마다 「그 특성 다음 단계로」 / 「상징으로 단계 유지, 빈자리로 다른 특성 올리기」 한 자리 바꿈.
 *    상징 특성 갈래는 손해 없는 바꿈이 없으면 한 단계 손해까지 보여 줌(손해 표시).
 *  - 줄 순서: 추천(밸류업) → 밸류업 갈래(같은 특성 먼저, 갈래마다 1등부터 돌아가며) → 시너지 바꿈 추천 → 시너지 바꿈 갈래.
 */
final class ValueUp {
    /** 갈래마다 보여 줄 바꿈 수 (넣을 챔피언이 서로 다른 것), 카드에 처음 보이는 줄 수 */
    static final int PER = 3, SHOW = 3;

    // ================= 점수 틀: 가중치 표 (「이건 아니다」 싶으면 여기만 고침) =================
    static final class W {
        /** 살린 상징 1개 — 상징 칸의 목적. 다른 항목보다 크게 둬서 상징을 더 살리는 바꿈이 먼저 */
        static final float EMB = 10f;
        /** 넣는 코스트 합 − 빼는 코스트 합, 1코스트당 — 밸류업의 중심(시너지용 1코 → 5코면 +6). 단계 하나 가치(약 2~5)와 맞먹게 */
        static final float COST = 1.5f;
        /** 뺀 유닛이 시너지용 저코스트(이 조합에서 역할 모름 · SYN_BOT_COST 이하) — 상징이 그 숫자를 채우니 빼기 가장 좋은 자리 */
        static final float SYN_BOT = 2f;
        /** 시너지용 저코스트로 보는 코스트 상한 — 사용자 설명 「주로 1~2코」 */
        static final int SYN_BOT_COST = 2;
        /** 빼는 유닛과 같은 여러 명 특성을 가진 유닛을 넣고 그 단계 유지 + 코스트 오름 — 가렌(4)→라칸(7) 같은 대표 밸류업이라 가장 크게 */
        static final float SAME = 4f;
        /** 덱 이름에 든 유닛을 뺌 — 빼도 되지만(덱 이름이 이상할 때가 있음, 12-22 사용자) 덱의 중심일 때가 많아 조금 감점하고 근거에 「덱 이름 유닛」 */
        static final float NAMED = -2f;
        /** 탱커 자리를 빼는 것 자체 — 시너지 자리를 먼저 빼게 조금 감점 */
        static final float TANK_OUT = -1f;
        /** 탱커 자리를 딜러로 확인된 유닛으로 채움 — 앞줄이 빔 (아이템 3개 탱커는 아예 후보에서 뺌) */
        static final float TANK_TO_DEAL = -4f;
        /** 핵심 특성이 높은 단계(high)로 오름 — 덱이 노리는 큰 단계(펜타킬 5→7). 이때는 코스트가 내려가도 밸류업 */
        static final float TOP = 6f;
        /** 높은 단계 예외(코스트가 내려가도 밸류업)를 주는 코스트 차 상한 — 스미치(7)→직스(1)처럼 차이가 너무 크면 예외 없음(12-22 사용자). 7코는 늘 예외 없음 */
        static final int TOP_MAX_DROP = 4;
        /** 올라간 단계 가치(tv: 단계 + 색 0.5) 1당 — 중간 단계 상승(3→5 등)은 이 항목만 받음 (작은 +) */
        static final float TIER = 2f;
        /** 상징 특성 단계 손해 1당 (손해 갈래에서만 나옴) */
        static final float LOSS = -5f;
        /** 평균 등수 차 (넣는 − 빼는, 각각 4.5등 기준 ±1 로 자름) — 성적 */
        static final float PERF = 1f;
        /** 넣는 유닛이 이 조합 자료(unitStats)에 있음 — 실제 이 덱에서 쓰이는 유닛 */
        static final float USED = 1f;
        /** 그 쓰인 비율(0~1) 1당 */
        static final float USED_P = 2f;
        /** 넣는 유닛이 캐리와 특성을 공유 */
        static final float SHARE = 0.5f;
        /** 「시너지 바꿈 · 코스트 ↓」로 살린 상징·단계가 상징 덱 점수에 들어가는 비율 — 밸류업보다 덜 쳐 줌 */
        static final float DOWN = 0.5f;
    }

    /** 바꿈 한 줄: 빼는 유닛들 → 넣는 유닛들, 오르는 특성(「4 안무가」), 손해(「안무가 3→2」) */
    static final class Line {
        String kind; // plan / same / 특성 번호 / other
        final List<String> outs = new ArrayList<>(), ins = new ArrayList<>(), ups = new ArrayList<>(), loss = new ArrayList<>();
        /** ins 와 같은 순서: 해금되면 바꿀 유닛 (없으면 null) */
        final List<String> later = new ArrayList<>();
        /** 추천 근거 (바꿈마다 「1코→7코 · 안무가 유지」) */
        final List<String> why = new ArrayList<>();
        /** 시너지 바꿈 · 코스트 ↓ (밸류업 아님) */
        boolean down;
        /** 레벨업 줄(kind = "level"): 올린 레벨, 늘어난 칸에 넣는 유닛들, (8렙 넣기만일 때) 해금되면 바꿀 유닛 */
        int lvl;
        final List<String> adds = new ArrayList<>();
        String addLater;
    }
    static final class Res {
        Data.Comp c;
        int used, total;          // 살린 상징 수(밸류업까지) / 고른 상징 수
        float gain;               // 올라간 단계 가치(밸류업까지)
        int usedDown;             // 시너지 바꿈 · 코스트 ↓ 까지 하면 더 살릴 수 있는 상징 수
        float gainDown;           // 그때 더 오르는 단계 가치
        float score;              // 상징 덱 점수: W.EMB×살린 상징 + W.TIER×단계 가치 + W.DOWN×(코스트 ↓ 몫)
        final Set<String> carries = new LinkedHashSet<>(), subs = new LinkedHashSet<>(), added = new HashSet<>();
        String[] board;           // 추천 안(밸류업)을 적용한 보드
        final List<int[]> traits = new ArrayList<>(); // {특성 번호, 수, 단계, 올랐으면 1}
        final List<String> embUps = new ArrayList<>(); // 바꾸지 않고 상징만 달아도 오르는 특성
        final List<Line> lines = new ArrayList<>();
        /** 레벨업 줄: 조합 레벨(보드 칸 합, 바론 2칸)+1 · +2 에서 늘어난 칸에 넣기(+ 기존 한 자리 바꾸기). levelUps() */
        final List<Line> levelUp = new ArrayList<>();
    }

    // ================= 역할 =================
    static final int R_NONE = 0, R_CARRY = 1, R_SUB = 2, R_TANK = 3, R_DEAL = 4;
    static final String[] R_NAME = {"모름", "캐리", "서브캐리", "탱커", "딜러"};
    static final class Role { int r; boolean items3; String why = ""; }

    private static final String[] TANK_ST = {"체력", "방어력", "마법 저항력", "내구력"};
    private static final String[] DEAL_ST = {"공격력", "주문력", "공격 속도", "치명타", "피해 증폭", "흡혈"};
    /** 전체 자료 역할을 믿는 최소 판 수 */
    static final int GLOBAL_MIN = 100;

    /** 아이템 능력치 줄로 분류: 1 탱커 아이템, 2 딜 아이템, 0 모름 */
    static int itemClass(Data d, String api) {
        Data.Item it = d.items.get(api);
        if (it == null || it.emblem || it.stat == null || it.stat.isEmpty()) return 0;
        int t = 0, g = 0;
        for (String k : TANK_ST) if (it.stat.contains(k)) t++;
        for (String k : DEAL_ST) if (it.stat.contains(k)) g++;
        return t > g ? 1 : g > t ? 2 : 0;
    }

    /** 묶음 분류: 탱커 아이템이 딜 아이템보다 많으면 1, 반대면 2, 같으면 0 */
    static int buildClass(Data d, String[] items) {
        int t = 0, g = 0;
        for (String i : items) { int k = itemClass(d, i); if (k == 1) t++; else if (k == 2) g++; }
        return t > g ? 1 : g > t ? 2 : 0;
    }

    private static String itemNames(Data d, String[] items) {
        List<String> l = new ArrayList<>();
        for (String i : items) { Data.Item it = d.items.get(i); l.add(it == null || it.name == null ? i : it.name); }
        return String.join("+", l);
    }

    private static Data gFor;
    private static final Map<String, Role> gRole = new HashMap<>();

    /** 전체 자료(unitInfo)에서 가장 많이 쓴 묶음으로 본 역할: 탱커 / 딜러 / 모름 (넣는 유닛 판정용) */
    static Role globalRole(Data d, String u) {
        if (gFor != d) { gFor = d; gRole.clear(); }
        Role r = gRole.get(u);
        if (r != null) return r;
        r = new Role();
        Data.UnitInfo ui = d.unitInfo.get(u);
        Data.Build b = null;
        if (ui != null && ui.builds != null) for (Data.Build x : ui.builds) if (x.items != null && (b == null || x.n > b.n)) b = x;
        if (b == null || b.n < GLOBAL_MIN) r.why = "전체 자료 묶음 없음";
        else {
            int k = buildClass(d, b.items);
            r.r = k == 1 ? R_TANK : k == 2 ? R_DEAL : R_NONE;
            r.why = "전체 " + itemNames(d, b.items) + " " + b.n + "판";
        }
        gRole.put(u, r);
        return r;
    }

    /** 조합 안 역할 (머리 주석 「역할」) */
    static Role role(Data d, Data.Comp c, String u) {
        Role r = new Role();
        Data.Build[] bs = c.builds == null ? null : c.builds.get(u);
        if (bs != null && bs.length > 0 && bs[0].n >= c.bn * 0.03f) {
            int k = buildClass(d, bs[0].items);
            r.why = "조합 " + itemNames(d, bs[0].items) + " " + Math.round(100f * bs[0].n / Math.max(1, c.bn)) + "%";
            if (bs[0].items.length >= 3) { r.items3 = true; r.r = k == 1 ? R_TANK : R_CARRY; return r; }
            if (k == 1) { r.r = R_TANK; return r; }
            if (k == 2) { r.r = R_SUB; return r; }
        }
        Role g = globalRole(d, u);
        if (g.r == R_TANK) { r.r = R_TANK; r.why = g.why; }
        else r.why = (r.why.isEmpty() ? "이 조합 아이템 묶음 3% 미만" : r.why + " (분류 모름)") + " · " + g.why + (g.r == R_DEAL ? "(딜)" : "");
        return r;
    }

    // ---- 특성 표 (데이터마다 한 번) ----
    private static Data tFor;
    private static final Map<String, Integer> tIdx = new HashMap<>();
    private static String[] tName;
    private static int[][] tBp, tSt;
    private static boolean[] tKda;
    private static final Map<String, int[]> uT = new HashMap<>();

    private static void index(Data d) {
        if (tFor == d) return;
        tFor = d;
        tIdx.clear(); uT.clear();
        List<Data.Trait> ts = new ArrayList<>(d.traits.values());
        int n = ts.size();
        tName = new String[n]; tBp = new int[n][]; tSt = new int[n][]; tKda = new boolean[n];
        for (int i = 0; i < n; i++) {
            Data.Trait t = ts.get(i);
            tIdx.put(t.api.toLowerCase(Locale.ROOT), i);
            tName[i] = t.name; tBp[i] = t.bp == null ? new int[0] : t.bp; tSt[i] = t.st == null ? new int[0] : t.st;
            tKda[i] = t.api.contains("KDA");
        }
        for (Data.Unit u : d.units.values()) {
            List<Integer> l = new ArrayList<>();
            if (u.traits != null) for (String t : u.traits) { Integer k = idx(t); if (k != null) l.add(k); }
            int[] a = new int[l.size()];
            for (int i = 0; i < a.length; i++) a[i] = l.get(i);
            uT.put(u.api, a);
        }
    }

    private static Integer idx(String t) { return t == null ? null : tIdx.get(t.toLowerCase(Locale.ROOT)); }

    /** 셈에 넣는 단계. 고유 특성(bp [1] 하나뿐)의 1명 단계는 0 — 잃어도 손해 아님.
     *  bp 가 1로 시작하고 위 단계도 있는 특성(R&B [1,2], 하트스틸 [1,3,5,7,7])은 1명 단계도 셈 (잃으면 손해, 얻으면 가치) */
    private static int lv(int t, int n) {
        int l = BuilderFeature.level(tBp[t], n);
        return l > 0 && (tBp[t][l - 1] > 1 || multi(t)) ? l : 0;
    }

    /** 두 칸 차지하는 유닛 (보드 칸 2개). 지금은 내셔 남작 하나 — 스미치 계산(SmeechFeature.slotsOf)과 같은 유닛 */
    static final Set<String> TWO_SLOT = new HashSet<>(Collections.singletonList("DA_BaronNashor19"));
    /** 유닛 하나가 차지하는 보드 칸 수 */
    static int slots(String u) { return TWO_SLOT.contains(u) ? 2 : 1; }
    /** 보드 칸 합 = 레벨 */
    static int slots(List<String> b) { int s = 0; for (String u : b) s += slots(u); return s; }

    /** 여러 명 특성 (bp 최댓값 > 1) */
    private static boolean multi(int t) { return maxBp(t) > 1; }
    private static int maxBp(int t) { int m = 0; for (int b : tBp[t]) m = Math.max(m, b); return m; }

    /**
     * 높은 단계 (코스트 ↓ 예외에 쓰는 단계). 단계 경계(bp)·색(st) 자료로:
     *  - 3번째 단계 이상 (L ≥ 3) — 첫·둘째 단계(2→3, 3→5 같은 중간 상승)는 아님
     *  - 그리고 그 단계 수가 그 특성 bp 최댓값(최상위: 펜타킬 [3,5,7,7] 의 7, 하트스틸 7)이거나, 색 st ≥ 4(프리즘 — K/DA 15 등 최상위 바로 아래 큰 단계)
     *  - 5코스트를 빼는 바꿈은 bp 최댓값(최상위)일 때만 (사용자: 5코 빼고 얻는 3→5 는 밸류업 단정 못 함)
     */
    static boolean high(int t, int L, boolean out5) {
        if (L < 3 || L > tBp[t].length) return false;
        if (tBp[t][L - 1] == maxBp(t)) return true;
        return !out5 && st(t, L) >= 4;
    }

    /** 단계 가치: 단계 + 등급(색) 조금 */
    private static float tv(int t, int l) { return l <= 0 ? 0 : l + 0.5f * (l - 1 < tSt[t].length ? tSt[t][l - 1] : 1); }

    // ---- 조합 하나 계산 ----
    private static final class Ctx {
        Data d; Data.Comp c; Set<String> stars;
        int[] ce, emb, extra; // 조합 자체 상징 특성, 전체 상징 특성(조합 것 + 더한 것), 더한 상징 특성
        int[] base;           // 바꾸기 전, 조합 자체 상징만 단 단계
        Set<String> carries = new LinkedHashSet<>(), outs = new LinkedHashSet<>();
        Map<String, Role> roles = new HashMap<>();
        Map<String, Data.Stat> st = new HashMap<>();
        List<String> pool = new ArrayList<>();
        Set<Integer> carryTraits = new HashSet<>(), core = new LinkedHashSet<>();

        int w(String u, int t) { return tKda[t] ? (stars.contains(u) ? 3 : 2) : 1; }
        int[] count(List<String> b, int[] es) {
            int[] n = new int[tName.length];
            for (String u : b) { int[] ts = uT.get(u); if (ts != null) for (int t : ts) n[t] += w(u, t); }
            for (int t : es) n[t] += tKda[t] ? 2 : 1;
            return n;
        }
        int[] levels(int[] n) { int[] l = new int[n.length]; for (int t = 0; t < n.length; t++) l[t] = n[t] == 0 ? 0 : lv(t, n[t]); return l; }
        int drop(int[] L) { int x = 0; for (int t = 0; t < L.length; t++) if (base[t] > 0 && L[t] < base[t]) x += base[t] - L[t]; return x; }
        float gain(int[] L) { float g = 0; for (int t = 0; t < L.length; t++) if (L[t] > base[t]) g += tv(t, L[t]) - tv(t, base[t]); return g; }
        /** 살린 상징 수: 그 상징 하나를 빼면 그 특성 단계가 내려가거나, 원래 단계를 못 지키면 살린 것 */
        int useful(int[] n) {
            int[] L = levels(n);
            int k = 0;
            for (int e : extra) {
                int[] n2 = n.clone();
                n2[e] -= tKda[e] ? 2 : 1;
                int[] L2 = levels(n2);
                if (L2[e] < L[e] || drop(L2) > 0) k++;
            }
            return k;
        }
        float avg(String u) {
            Data.Stat s = st.get(u);
            if (s != null) return s.avg;
            Data.UnitInfo i = d.unitInfo.get(u);
            return i == null ? 4.5f : i.avg;
        }
        int cost(String u) { Data.Unit du = d.units.get(u); return du == null ? 1 : du.cost; }
        Role role(String u) { Role r = roles.get(u); return r == null ? new Role() : r; }
        static float clamp(float x) { return Math.max(-1, Math.min(1, x)); }
    }

    private static final class Cand {
        String u, v; List<String> nb; int[] n, L; int dr;
        final List<String> adds = new ArrayList<>(); // 레벨업: 늘어난 칸에 넣은 유닛들
        float val, sc;            // val = 점수 틀 중 바꿈 자체 몫 (상징·단계 가치·손해 빼고), sc = 줄 점수
        boolean down, top, ban, same;
        final List<String> why = new ArrayList<>();
    }

    private static Cand top(List<Cand> l) { Cand b = null; for (Cand c : l) if (b == null || c.sc > b.sc) b = c; return b; }

    /**
     * 점수 틀: 한 자리 바꿈 u → v (LB = 바꾸기 전 단계, c.L = 바꾼 뒤 단계)의 바꿈 자체 몫(val)과 분류(down·top·ban)·근거(why).
     * 상징 살림(W.EMB)·단계 가치(W.TIER)·손해(W.LOSS)는 줄 점수 sc 에서 더함 (추천은 누적, 갈래는 한 번).
     */
    private static void score(Ctx x, Cand c, int[] LB) {
        int cu = x.cost(c.u), cv = x.cost(c.v);
        Role ru = x.role(c.u);
        float s = W.COST * (cv - cu);
        c.why.add(cu + "코→" + cv + "코");
        if (ru.r == R_NONE && cu <= W.SYN_BOT_COST) s += W.SYN_BOT;
        Data.Unit du = x.d.units.get(c.u);
        if (du != null && du.name != null && !du.name.isEmpty() && x.c.name != null && x.c.name.contains(du.name)) { s += W.NAMED; c.why.add("덱 이름 유닛"); }
        int[] tu = uT.get(c.u), tw = uT.get(c.v);
        if (cv > cu && tu != null && tw != null)
            for (int t : tu) if (multi(t) && contains(tw, t) && c.L[t] >= LB[t] && c.L[t] > 0) { s += W.SAME; c.same = true; c.why.add(tName[t] + " 유지"); break; }
        if (ru.r == R_TANK) {
            s += W.TANK_OUT;
            Role rv = globalRole(x.d, c.v);
            if (rv.r == R_DEAL) { s += W.TANK_TO_DEAL; if (ru.items3) c.ban = true; c.why.add("탱커 자리에 딜러"); }
            else if (rv.r == R_TANK) c.why.add("탱커→탱커");
        }
        boolean topOk = cu < 7 && cu - cv <= W.TOP_MAX_DROP;
        for (int t : x.core)
            if (topOk && c.L[t] > LB[t] && high(t, c.L[t], cu >= 5)) { s += W.TOP; c.top = true; c.why.add(tName[t] + " " + tBp[t][c.L[t] - 1] + " 높은 단계"); break; }
        // 성적
        Data.Stat sv = x.st.get(c.v);
        s += W.PERF * (Ctx.clamp(4.5f - x.avg(c.v)) - Ctx.clamp(4.5f - x.avg(c.u)));
        if (sv != null) s += W.USED + W.USED_P * sv.p;
        if (tw != null) for (int t : tw) if (x.carryTraits.contains(t)) { s += W.SHARE; break; }
        c.val = s;
        // 코스트 ↓ = 넣는 합 < 빼는 합 (한 자리라 두 유닛 코스트), 핵심 특성 높은 단계는 예외
        c.down = cv < cu && !c.top;
    }

    /**
     * 이 조합으로 해금할 수 있나 (해금 유닛이 아니면 늘 true). 12-22 사용자: 「특정 덱일 때만 해금되는데, 비치 팝 그레이브즈 덱에 하이퍼팝 상징 하나로 티모를 넣는 건 불가능한 덱」.
     * 해금 조건 글에 나오는 특성(한글 이름, 또는 「Ionic Spark」처럼 영어로 적힌 것 = 아이디에서 DA_·숫자 뺀 것)이 있으면
     * 그중 하나가 조합 자체(상징 빼고, 조합 자료 traits 단계 1 이상)에서 켜져 있어야 함.
     * 조건 글에 나오는 다른 챔피언(「자야를 배치」, 「2성 애니」)이 있으면 그중 하나가 조합에 있어야 함.
     * 특성도 챔피언도 안 나오는 조건(라칸 「8레벨 이상 연승」, 세라핀 「새로고침」 등)은 어느 덱이든 됨.
     */
    static boolean unlockable(Data d, Data.Comp c, String u) {
        if (!d.locked.contains(u)) return true;
        String cond = d.unlockCond.get(u);
        if (cond == null || cond.isEmpty()) return true;
        String cn = cond.replace(" ", ""), ce = cn.toLowerCase(Locale.ROOT);
        Data.Unit me = d.units.get(u);
        // 특성
        boolean needT = false, hasT = false;
        Set<String> on = new HashSet<>();
        if (c.traitApi != null) for (int i = 0; i < c.traitApi.length; i++) if (c.traitLv != null && i < c.traitLv.length && c.traitLv[i] > 0) on.add(c.traitApi[i].toLowerCase(Locale.ROOT));
        for (Data.Trait t : d.traits.values()) {
            if (t.name == null || t.bp == null || t.bp.length == 0 || t.bp[0] <= 1) continue; // 고유(1명) 특성은 덱 조건이 아님
            String kn = t.name.replace(" ", "");
            String en = t.api.replaceFirst("^[A-Za-z]+_", "").replaceAll("\\d+$", "").toLowerCase(Locale.ROOT);
            if ((kn.length() >= 2 && cn.contains(kn)) || (en.length() >= 3 && ce.contains(en))) { needT = true; if (on.contains(t.api.toLowerCase(Locale.ROOT))) hasT = true; }
        }
        if (needT && !hasT) return false;
        // 다른 챔피언
        boolean needU = false, hasU = false;
        Set<String> inComp = new HashSet<>();
        if (c.units != null) for (String x : c.units) inComp.add(x);
        for (Data.Unit o : d.units.values()) {
            if (o.name == null || o.name.length() < 2 || o.api.equals(u) || (me != null && o.name.equals(me.name))) continue;
            if (cond.contains(o.name)) { needU = true; if (inComp.contains(o.api)) hasU = true; }
        }
        return !needU || hasU;
    }

    /** 해금 유닛·7코스트 */
    static boolean hard(Data d, String u) { Data.Unit du = d.units.get(u); return d.locked.contains(u) || (du != null && du.cost > 5); }

    /**
     * best 가 해금·7코스트면: 같은 자리(같은 뺄 유닛)에서, best 가 올리는 특성 단계를 모두 똑같이 맞추는 바로 쓸 수 있는 유닛 중 점수 가장 높은 것.
     * 없거나 best 가 바로 쓸 수 있으면 best. ok 는 같은 분류(밸류업 / 시너지 바꿈)끼리만 넘김
     */
    private static Cand easyFor(Ctx x, List<Cand> ok, Cand best, int[] ref) {
        if (!hard(x.d, best.v)) return best;
        Cand b = null;
        for (Cand c : ok) {
            if (!c.u.equals(best.u) || hard(x.d, c.v)) continue;
            boolean same = true;
            for (int t = 0; t < ref.length; t++) if (best.L[t] > ref[t] && c.L[t] < best.L[t]) same = false;
            if (same && (b == null || c.sc > b.sc)) b = c;
        }
        return b == null ? best : b;
    }

    /** 한 자리 바꿈 후보 (점수 틀 몫 val·분류까지). 단계가 하나도 안 오르면 바꿈 자체 몫(코스트·성적 등)이 나아질 때만.
     *  칸 수가 같은 바꿈만 (바론 ↔ 1칸 유닛 안 바꿈) */
    private static List<Cand> singles(Ctx x, List<String> B, Set<String> removed, int maxDrop) { return singles(x, B, removed, maxDrop, 0); }

    /** delta = 넣는 유닛 칸 − 빼는 유닛 칸 (레벨업에서 빈 칸 1개일 때 1 — 1칸 유닛 빼고 바론 넣기) */
    private static List<Cand> singles(Ctx x, List<String> B, Set<String> removed, int maxDrop, int delta) {
        List<Cand> r = new ArrayList<>();
        int[] n0 = x.count(B, x.emb);
        int[] L0 = x.levels(n0);
        for (String u : B) {
            if (!x.outs.contains(u)) continue;
            Role ruRole = x.role(u);
            boolean mainTank = ruRole.r == R_TANK && ruRole.items3;
            for (String v : x.pool) {
                if (B.contains(v) || removed.contains(v)) continue;
                if (slots(v) - slots(u) != delta) continue; // 두 칸 유닛: 칸 수 맞는 바꿈만
                // 3성은 코스트가 3 이상 높은 유닛(예 1코 3성 → 4코 2성)으로만 바꿈 — 3코 3성 > 4코 2성, 시너지가 올라도 밸류업 아님
                if (x.stars.contains(u) && x.cost(v) - x.cost(u) < 3) continue;
                // 메인 탱커(아이템 3개 단 탱커)는 더 비싼 탱커로만 바꿈 — 예 가렌(4코) → 라칸(7코)은 밸류업, 같은 값 탱커·딜러로는 안 바꿈
                if (mainTank && !(x.cost(v) > x.cost(u) && globalRole(x.d, v).r != R_DEAL)) continue;
                int[] n = n0.clone();
                int[] tu = uT.get(u), tw = uT.get(v);
                if (tu != null) for (int t : tu) n[t] -= x.w(u, t);
                if (tw != null) for (int t : tw) n[t] += x.w(v, t);
                int[] L = x.levels(n);
                int dr = x.drop(L);
                if (dr > maxDrop) continue;
                Cand c = new Cand();
                c.u = u; c.v = v; c.n = n; c.L = L; c.dr = dr;
                score(x, c, L0);
                if (c.ban) continue;
                boolean up = false;
                for (int t = 0; t < L.length; t++) if (L[t] > L0[t]) up = true;
                if (!up && c.val <= 0) continue; // 특성 유지뿐이면 실제로 나아질 때만
                List<String> nb = new ArrayList<>(B);
                nb.set(nb.indexOf(u), v);
                c.nb = nb;
                r.add(c);
            }
        }
        return r;
    }

    /** 캐리 = 조합 자료에서 가장 많이 쓴 아이템 묶음이 3개인 유닛 (게임 3% 이상 — 조합 줄에 아이템 3개가 보이는 유닛). 내 아이템 추천(ItemFit)도 씀 */
    static Set<String> carries(Data d, Data.Comp c) {
        Set<String> r = new LinkedHashSet<>();
        for (String u : c.units) {
            if (!d.units.containsKey(u)) continue;
            Data.Build[] bs = c.builds.get(u);
            if (bs != null && bs.length > 0 && bs[0].n >= c.bn * 0.03f && bs[0].items.length >= 3) r.add(u);
        }
        return r;
    }

    /** 한 줄 코스트 ↓: 넣는 유닛 코스트 합 < 빼는 유닛 코스트 합 */
    static boolean costDown(Data d, Line l) {
        int a = 0, b = 0;
        for (String u : l.ins) { Data.Unit du = d.units.get(u); a += du == null ? 1 : du.cost; }
        for (String u : l.outs) { Data.Unit du = d.units.get(u); b += du == null ? 1 : du.cost; }
        return a < b;
    }

    /**
     * items = 고른 상징 아이템들
     */
    /** synchronized: 상징 덱이 뒤 스레드에서 부르고 조합 상세는 화면 스레드에서 부름 — 데이터별 특성 표(static) 공유 */
    static synchronized Res compute(Data d, Data.Comp c, List<String> items) {
        index(d);
        Ctx x = new Ctx();
        x.d = d; x.c = c;
        x.stars = new HashSet<>(c.stars == null ? Collections.emptyList() : Arrays.asList(c.stars));
        Res r = new Res();
        r.c = c;
        // 고른 상징 중 조합이 원래 쓰는 것은 살린 것으로 셈, 나머지는 더함
        List<String> own = new ArrayList<>(c.emblems == null ? Collections.emptyList() : Arrays.asList(c.emblems));
        List<Integer> ce = new ArrayList<>(), extra = new ArrayList<>();
        for (String o : own) { Integer t = idx(BuilderFeature.emblemTrait(d, o)); if (t != null) ce.add(t); }
        for (String it : items) {
            r.total++;
            if (own.remove(it)) { r.used++; continue; }
            Integer t = idx(BuilderFeature.emblemTrait(d, it));
            if (t != null) extra.add(t);
        }
        x.ce = toArr(ce); x.extra = toArr(extra);
        List<Integer> all = new ArrayList<>(ce); all.addAll(extra);
        x.emb = toArr(all);

        List<String> B0 = new ArrayList<>();
        // 두 칸 유닛(바론)이 조합 자료에 두 번 들어간 경우가 있음 → 하나로 (특성도 한 번만 셈). 레벨은 칸 합 slots(B0)
        for (String u : c.units) if (d.units.containsKey(u) && !(TWO_SLOT.contains(u) && B0.contains(u))) B0.add(u);
        int[] n0 = x.count(B0, x.ce);
        x.base = x.levels(n0);
        // 특수 조건 특성: 계산 단계 ≠ 조합 자료 단계. 핵심 특성: 이름이 조합 이름에 든 것 + 조합 자료 단계 색이 가장 높은 것
        Set<Integer> special = new HashSet<>();
        Map<Integer, Integer> dataLv = new HashMap<>();
        for (int i = 0; c.traitApi != null && i < c.traitApi.length; i++) {
            Integer t = idx(c.traitApi[i]);
            if (t != null && c.traitLv != null && i < c.traitLv.length) dataLv.put(t, c.traitLv[i]);
        }
        int topSt = 0;
        for (Map.Entry<Integer, Integer> e : dataLv.entrySet()) {
            int t = e.getKey();
            int raw = n0[t] == 0 ? 0 : BuilderFeature.level(tBp[t], n0[t]);
            if (e.getValue() > 0 && raw != e.getValue()) special.add(t);
            if (multi(t) && e.getValue() > 0) topSt = Math.max(topSt, st(t, e.getValue()));
        }
        for (Map.Entry<Integer, Integer> e : dataLv.entrySet()) {
            int t = e.getKey();
            if (!multi(t) || e.getValue() <= 0) continue;
            if ((c.name != null && tName[t] != null && c.name.contains(tName[t])) || st(t, e.getValue()) == topSt) x.core.add(t);
        }
        // 역할: 캐리·서브캐리는 빼지 않음, 탱커는 점수 틀에서
        for (String u : B0) x.roles.put(u, role(d, c, u));
        for (String u : B0) {
            Role ro = x.role(u);
            if (ro.r == R_CARRY) {
                x.carries.add(u);
                int[] ts = uT.get(u);
                if (ts != null) for (int t : ts) x.carryTraits.add(t);
            } else if (ro.r == R_SUB) r.subs.add(u);
        }
        r.carries.addAll(x.carries);
        for (String u : B0) {
            int ro = x.role(u).r;
            if (ro == R_CARRY || ro == R_SUB) continue;
            boolean sp = false;
            int[] ts = uT.get(u);
            if (ts != null) for (int t : ts) if (special.contains(t)) sp = true;
            if (!sp) x.outs.add(u);
        }
        if (c.unitStats != null) for (Data.Stat s : c.unitStats) x.st.put(s.api, s);
        for (String u : d.unitInfo.keySet()) {
            Data.Unit du = d.units.get(u);
            if (du == null || du.cost < 1) continue;
            if (!unlockable(d, c, u)) continue; // 이 덱으로는 해금할 수 없는 유닛 (예: 하이퍼팝 덱에서만 해금되는 티모)
            x.pool.add(u);
        }
        Collections.sort(x.pool); // 같은 점수면 늘 같은 결과

        // 바꾸지 않고 상징만 달아도 오르는 특성
        int[] nE = x.count(B0, x.emb);
        int[] LE = x.levels(nE);
        for (int t = 0; t < LE.length; t++) if (LE[t] > x.base[t]) r.embUps.add(nE[t] + " " + tName[t]);

        // 추천 안: 상징 하나마다 한 자리, 상징을 더 살리거나 상징 특성을 올리는 바꿈만.
        //  1단계 = 밸류업(코스트 ↓ 아닌 바꿈)만 → 보드·덱 점수 전부. 2단계 = 남은 상징으로 코스트 ↓ 바꿈까지 → 덱 점수 W.DOWN 배
        List<String> B = new ArrayList<>(B0);
        int[] nB = nE;
        int uf = x.useful(nB);
        float g = x.gain(LE), acc = 0;
        Set<String> removed = new HashSet<>();
        Line[] plans = new Line[2];
        int steps = 0;
        for (int phase = 0; phase < 2; phase++) {
            Line plan = new Line();
            plan.kind = "plan";
            int uf0 = uf; float g0 = g;
            for (; steps < x.extra.length; steps++) {
                int[] LB = x.levels(nB);
                List<Cand> ok = new ArrayList<>();
                for (Cand cd : singles(x, B, removed, 0)) {
                    if (phase == 0 && cd.down) continue;
                    int u2 = x.useful(cd.n);
                    float g2 = x.gain(cd.L);
                    boolean raises = false;
                    for (int e : x.extra) if (cd.L[e] > LB[e]) raises = true;
                    if (!(u2 > uf || (u2 == uf && raises && g2 > g))) continue;
                    cd.sc = W.EMB * u2 + W.TIER * g2 + acc + cd.val;
                    ok.add(cd);
                }
                Cand best = top(ok);
                if (best == null) break;
                Cand first = easyFor(x, ok, best, LB);
                B = first.nb; nB = first.n; uf = x.useful(first.n); g = x.gain(first.L); acc += first.val;
                removed.add(first.u);
                plan.outs.add(first.u); plan.ins.add(first.v); plan.later.add(first == best ? null : best.v);
                plan.why.add(String.join(" · ", first.why));
                if (first.down) plan.down = true;
            }
            if (phase == 0) {
                r.used += uf;
                r.gain = g;
                r.board = B.toArray(new String[0]);
                r.added.addAll(plan.ins);
                int[] LF = x.levels(nB);
                for (int t = 0; t < LF.length; t++) if (LF[t] > 0) r.traits.add(new int[]{t, nB[t], LF[t], LF[t] > x.base[t] ? 1 : 0});
                Collections.sort(r.traits, (a, b) -> {
                    int sa = st(a[0], a[2]), sb = st(b[0], b[2]);
                    return sa != sb ? sb - sa : tBp[b[0]][b[2] - 1] - tBp[a[0]][a[2] - 1];
                });
            } else {
                r.usedDown = uf - uf0;
                r.gainDown = g - g0;
            }
            if (!plan.outs.isEmpty()) { fill(plan, nB, x.levels(nB), x, n0); plans[phase] = plan; }
        }
        r.score = W.EMB * r.used + W.TIER * r.gain + W.DOWN * (W.EMB * r.usedDown + W.TIER * r.gainDown);
        if (plans[0] != null) r.lines.add(plans[0]);

        // 갈래: 같은 특성 · 코스트 ↑(-2) + 상징 특성마다 다음 단계 + 다른 특성(-1). 각 갈래를 밸류업 / 시너지 바꿈으로 나눔
        List<Integer> keys = new ArrayList<>();
        keys.add(-2);
        keys.addAll(new LinkedHashSet<>(extra));
        keys.add(-1);
        int uf0 = x.useful(nE);
        List<List<Line>> groups = new ArrayList<>(), downs = new ArrayList<>();
        List<Line> seen = new ArrayList<>(r.lines);
        if (plans[1] != null) seen.add(plans[1]);
        for (int key : keys) {
            List<Cand> okV = new ArrayList<>(), okD = new ArrayList<>();
            for (int maxDrop = 0; maxDrop <= (key >= 0 ? 1 : 0) && okV.isEmpty() && okD.isEmpty(); maxDrop++) {
                for (Cand cd : singles(x, B0, new HashSet<>(), maxDrop)) {
                    if (key >= 0) { if (cd.L[key] <= LE[key]) continue; }
                    else if (key == -2) { if (cd.down || cd.dr > 0 || !cd.same) continue; }
                    else {
                        if (x.useful(cd.n) <= uf0) continue;
                        boolean other = false;
                        for (int t = 0; t < cd.L.length; t++) if (cd.L[t] > x.base[t] && !contains(x.extra, t)) other = true;
                        if (!other) continue;
                    }
                    cd.sc = W.EMB * x.useful(cd.n) + W.TIER * x.gain(cd.L) + cd.val + W.LOSS * cd.dr;
                    (cd.down ? okD : okV).add(cd);
                }
            }
            String kind = key >= 0 ? String.valueOf(key) : key == -2 ? "same" : "other";
            groups.add(lines(x, okV, LE, kind, seen, n0));
            downs.add(lines(x, okD, LE, kind, seen, n0));
        }
        // 갈래마다 1등부터 돌아가며 (화면 기본 3줄에 여러 갈래가 먼저 보이게). 시너지 바꿈은 밸류업 뒤
        for (int i = 0; i < PER; i++) for (List<Line> gr : groups) if (i < gr.size()) r.lines.add(gr.get(i));
        if (plans[1] != null) r.lines.add(plans[1]);
        for (int i = 0; i < PER; i++) for (List<Line> gr : downs) if (i < gr.size()) r.lines.add(gr.get(i));
        levelUps(x, r, B0, nE, LE);
        return r;
    }

    // ================= 레벨업: 레벨 = 보드 칸 합(두 칸 유닛 2). 한두 칸 늘었을 때 넣기(+ 바꾸기) =================
    /** 다음 단계 넣기·바꾸기를 붙일 상위 후보 수 (넣기 후보 전부 × 풀 × 바꾸기는 너무 많아서) */
    static final int ADD_TOP = 6;
    /** 레벨을 몇 칸까지 올려 보나 (조합 레벨 +1 = 8렙, +2 = 9렙), 최대 레벨 */
    static final int LV_UP = 2, LV_MAX = 10;

    /** 넣는 유닛 자체 몫: 코스트·성적·이 덱에서 쓰임·캐리와 특성 공유 (score() 의 넣는 쪽 항목과 같은 가중치) */
    private static float addVal(Ctx x, String v) {
        float s = W.COST * x.cost(v) + W.PERF * Ctx.clamp(4.5f - x.avg(v));
        Data.Stat sv = x.st.get(v);
        if (sv != null) s += W.USED + W.USED_P * sv.p;
        int[] tw = uT.get(v);
        if (tw != null) for (int t : tw) if (x.carryTraits.contains(t)) { s += W.SHARE; break; }
        return s;
    }

    private static boolean hardAny(Data d, List<String> us) { for (String u : us) if (hard(d, u)) return true; return false; }
    private static boolean raised(int[] L, int[] ref) { for (int t = 0; t < L.length; t++) if (L[t] > ref[t]) return true; return false; }
    /** (살린 상징, 단계 가치) 가 a 쪽이 실제로 더 나음 */
    private static boolean better(Ctx x, int[] na, int[] La, int[] nb, int[] Lb) {
        int ua = x.useful(na), ub = x.useful(nb);
        return ua > ub || (ua == ub && x.gain(La) > x.gain(Lb) + 1e-3f);
    }

    /**
     * 조합 레벨(보드 칸 합 — 바론은 2칸) +1·+2 (최대 10) 에서 늘어난 칸 계산. 상징(x.emb) 단 상태(nE·LE)에서 시작.
     *  - 단계마다 넣기 = 출발 상태(처음 보드 + 앞 단계들 상위 ADD_TOP 개, 해금·7코스트 빼고) × 풀(보드에 없는 유닛) 중 칸이 그 레벨에 딱 맞는 것.
     *    그래서 바론(2칸)은 +2 에서 처음 보드에 넣기로만 (+1 에선 빈 칸 1개라 못 넣음). 특성 단계 떨어뜨리는 것 없음.
     *  - 「넣기만」: 특성 단계가 오르는 것 중 최선 (해금·7코스트면 같은 단계를 맞추는 바로 쓸 수 있는 넣기 먼저).
     *  - 「넣고 바꾸기」: 이 레벨에 꽉 찬 넣기 상위 ADD_TOP 개 위에 singles() 한 자리 바꿈(칸 수 같은 것끼리, 캐리·서브캐리·특수 특성 안 뺌, 3성 규칙,
     *    탱커 자리에 딜러 금지, 코스트 ↓ 빼고, 단계 손해 없음) + 빈 칸이 1개 남은 출발 상태에서 「1칸 유닛 빼고 바론 넣기」 —
     *    넣기만 최선보다 실제로 더 나을 때만 (살린 상징 또는 단계 가치가 더 큼). 바론을 빼고 1칸 유닛을 넣는 바꿈은 안 함(칸이 남음).
     *  - +1 은 넣기만 · 넣고 바꾸기 각 한 줄, +2 는 그중 나은 것 한 줄을 +1 최선보다 더 나을 때만.
     */
    private static void levelUps(Ctx x, Res r, List<String> B0, int[] nE, int[] LE) {
        int base = slots(B0);
        if (B0.isEmpty() || base >= LV_MAX) return;
        Cand s0 = new Cand();
        s0.nb = B0; s0.n = nE; s0.L = LE; s0.u = "";
        List<Cand> from = new ArrayList<>(); // 출발 상태: 처음 보드 + 앞 단계 상위 넣기들 (칸 합은 slots(nb))
        from.add(s0);
        Cand prevBest = s0; // 앞 레벨까지 보여 준 최선 (비교 기준)
        for (int k = 1; k <= LV_UP && base + k <= LV_MAX; k++) {
            int lvl = base + k;
            // 넣기: 출발 상태 × 풀, 넣은 뒤 칸 합이 lvl 에 딱 맞는 것
            List<Cand> adds = new ArrayList<>();
            Set<String> keys = new HashSet<>();
            for (Cand st : from) {
                int free = lvl - slots(st.nb);
                if (free <= 0) continue;
                for (String v : x.pool) {
                    if (slots(v) != free || st.nb.contains(v)) continue;
                    List<String> ad = new ArrayList<>(st.adds); ad.add(v);
                    List<String> key = new ArrayList<>(ad); Collections.sort(key);
                    if (!keys.add(String.join(",", key))) continue;
                    int[] n = st.n.clone();
                    int[] tw = uT.get(v);
                    if (tw != null) for (int t : tw) n[t] += x.w(v, t);
                    int[] L = x.levels(n);
                    if (x.drop(L) > 0) continue;
                    Cand c = new Cand();
                    c.u = ""; c.v = v; c.n = n; c.L = L; c.adds.addAll(ad);
                    c.val = st.val + addVal(x, v);
                    c.sc = W.EMB * x.useful(n) + W.TIER * x.gain(L) + c.val;
                    List<String> nb = new ArrayList<>(st.nb); nb.add(v); c.nb = nb;
                    adds.add(c);
                }
            }
            Collections.sort(adds, (p1, p2) -> Float.compare(p2.sc, p1.sc));
            // 다음 단계·바꾸기를 붙일 상위 후보 (바로 쓸 수 있는 유닛만)
            List<Cand> topA = new ArrayList<>();
            for (Cand c : adds) { if (topA.size() >= ADD_TOP) break; if (!hardAny(x.d, c.adds)) topA.add(c); }
            // 넣기만: 특성 단계가 오르는 것
            Cand bestAll = null;
            for (Cand c : adds) if (raised(c.L, LE)) { bestAll = c; break; }
            Cand bestA = bestAll;
            if (bestAll != null && hardAny(x.d, bestAll.adds)) {
                for (Cand c : adds) {
                    if (!raised(c.L, LE) || hardAny(x.d, c.adds)) continue;
                    boolean same = true;
                    for (int t = 0; t < LE.length; t++) if (bestAll.L[t] > LE[t] && c.L[t] < bestAll.L[t]) same = false;
                    if (same) { bestA = c; break; }
                }
            }
            // 넣고 바꾸기: 꽉 찬 넣기(빈 칸 0, 칸 수 같은 바꿈) + 빈 칸 1개 남은 출발 상태(1칸 빼고 바론 넣기)
            Cand ref = bestA != null && better(x, bestA.n, bestA.L, prevBest.n, prevBest.L) ? bestA : prevBest;
            List<Cand> swFrom = new ArrayList<>(topA);
            for (Cand st : from) if (lvl - slots(st.nb) == 1) swFrom.add(st);
            Cand bestS = null, bestSA = null;
            for (Cand a : swFrom) {
                int delta = lvl - slots(a.nb);
                for (Cand cd : singles(x, a.nb, Collections.<String>emptySet(), 0, delta)) {
                    if (cd.down || cd.dr > 0 || cd.why.contains("탱커 자리에 딜러")) continue;
                    if (!better(x, cd.n, cd.L, ref.n, ref.L)) continue;
                    cd.sc = W.EMB * x.useful(cd.n) + W.TIER * x.gain(cd.L) + a.val + cd.val;
                    if (bestS == null || cd.sc > bestS.sc) { bestS = cd; bestSA = a; }
                }
            }
            boolean aOk = bestA != null && better(x, bestA.n, bestA.L, prevBest.n, prevBest.L);
            if (k == 1) {
                if (aOk) r.levelUp.add(levelLine(x, lvl, bestA, bestA == bestAll ? null : bestAll, null));
                if (bestS != null) r.levelUp.add(levelLine(x, lvl, bestSA, null, bestS));
            } else {
                if (bestS != null) r.levelUp.add(levelLine(x, lvl, bestSA, null, bestS));
                else if (aOk) r.levelUp.add(levelLine(x, lvl, bestA, null, null));
            }
            if (bestS != null) prevBest = bestS;
            else if (aOk) prevBest = bestA;
            from.addAll(topA);
        }
    }

    private static Line levelLine(Ctx x, int lvl, Cand add, Cand later, Cand sw) {
        Line l = new Line();
        l.kind = "level"; l.lvl = lvl;
        l.adds.addAll(add.adds);
        if (later != null && later.adds.size() == 1) l.addLater = later.adds.get(0);
        Cand last = add;
        if (sw != null) {
            l.outs.add(sw.u); l.ins.add(sw.v); l.later.add(null);
            l.why.add(String.join(" · ", sw.why));
            last = sw;
        }
        fill(l, last.n, last.L, x, last.n);
        return l;
    }

    /** 점수 순으로 넣을 챔피언이 서로 다른 것 PER 개 (해금·7코스트는 바로 쓸 수 있는 유닛 먼저). seen = 이미 나온 줄 (겹침 빼기, 여기서 더함) */
    private static List<Line> lines(Ctx x, List<Cand> ok, int[] LE, String kind, List<Line> seen, int[] n0) {
        List<Cand> sorted = new ArrayList<>(ok);
        Collections.sort(sorted, (p1, p2) -> Float.compare(p2.sc, p1.sc));
        List<Line> gl = new ArrayList<>();
        Set<String> shown = new HashSet<>();
        for (Cand best : sorted) {
            if (gl.size() >= PER) break;
            if (shown.contains(best.v)) continue;
            Cand first = easyFor(x, ok, best, LE);
            if (shown.contains(first.v)) continue;
            boolean dup = false;
            for (Line l : seen) if (l.outs.size() == 1 && l.outs.get(0).equals(first.u) && l.ins.get(0).equals(first.v)) dup = true;
            if (dup) continue;
            shown.add(first.v); shown.add(best.v);
            Line l = new Line();
            l.kind = kind;
            l.outs.add(first.u); l.ins.add(first.v); l.later.add(first == best ? null : best.v);
            l.why.add(String.join(" · ", first.why));
            l.down = first.down;
            fill(l, first.n, first.L, x, n0);
            gl.add(l);
            seen.add(l);
        }
        return gl;
    }

    private static int st(int t, int l) { return l - 1 < tSt[t].length ? tSt[t][l - 1] : 1; }

    private static void fill(Line l, int[] n, int[] L, Ctx x, int[] n0) {
        for (int t = 0; t < L.length; t++) {
            if (L[t] > x.base[t]) l.ups.add(n[t] + " " + tName[t]);
            else if (x.base[t] > 0 && L[t] < x.base[t]) l.loss.add(tName[t] + " " + n0[t] + "→" + n[t]);
        }
    }

    private static boolean contains(int[] a, int v) { for (int x : a) if (x == v) return true; return false; }
    private static int[] toArr(List<Integer> l) { int[] a = new int[l.size()]; for (int i = 0; i < a.length; i++) a[i] = l.get(i); return a; }

    // ================= 화면 =================

    /** 바꿈 한 줄 글: 「올라프 → 아리 · 1코→4코 · 4 안무가」 (+ 손해는 빨간 글씨). downMark = 앞에 「시너지 바꿈 · 코스트 ↓」·「8렙 가면」 (이름표 칩이 없는 곳).
     *  레벨업 줄: 「+ 요릭 → 3 학살자」, 「+ 요릭, 아무무 · 바이 → 갈리오 · 2코→4코 · 5 ○○」 */
    static CharSequence lineText(Panel p, Line l, boolean downMark) {
        SpannableStringBuilder s = new SpannableStringBuilder();
        List<String> on = new ArrayList<>(), nn = new ArrayList<>();
        for (String u : l.outs) on.add(p.unitName(u));
        for (String u : l.ins) nn.add(p.unitName(u));
        if (l.down && downMark) {
            int b = s.length();
            s.append(DOWN_LABEL).append(" · ");
            s.setSpan(new ForegroundColorSpan(Ui.TX3), b, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        boolean lvUp = "level".equals(l.kind);
        if (lvUp && downMark) {
            int b = s.length();
            s.append(kindLabel(l)).append(" ");
            s.setSpan(new ForegroundColorSpan(Ui.TX3), b, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        int a = s.length();
        if (lvUp) {
            // 레벨업 줄: 「+ 요릭, 아무무」(늘어난 칸에 넣기) + 「 · 바이 → 갈리오」(바꾸기)
            List<String> an = new ArrayList<>();
            for (String u : l.adds) an.add(p.unitName(u));
            // 넣기 없이 바꾸기만(빈 칸 1개에 1칸 유닛 빼고 바론 넣기)이면 「+ 」 없이
            if (!an.isEmpty()) { s.append("+ ").append(String.join(", ", an)); if (!l.outs.isEmpty()) s.append(" · "); }
        }
        if (!lvUp || !l.outs.isEmpty()) s.append(String.join("·", on)).append(" → ").append(String.join("·", nn));
        s.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), a, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        // 추천 근거 (점수 틀 항목): 「1코→7코 · 안무가 유지」
        boolean keep = false;
        if (!l.why.isEmpty()) {
            s.append(" · ");
            int b = s.length();
            String w = String.join(", ", l.why);
            keep = w.contains(" 유지");
            s.append(w);
            s.setSpan(new ForegroundColorSpan(Ui.TX2), b, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (!l.ups.isEmpty()) {
            s.append(lvUp && l.outs.isEmpty() ? " → " : " · ");
            int b = s.length();
            s.append(String.join("·", l.ups));
            s.setSpan(new ForegroundColorSpan(Ui.AC), b, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), b, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } else if (!keep) s.append(" · 특성 유지");
        for (int i = 0; i < l.ins.size(); i++) {
            String lt = i < l.later.size() ? l.later.get(i) : null;
            if (lt != null) s.append(" · ").append(p.unitName(l.ins.get(i))).append(" 먼저 → 해금되면 ").append(p.unitName(lt));
            else if (hard(p.data, l.ins.get(i))) s.append(" · ").append(p.unitName(l.ins.get(i))).append(" 해금 필요");
        }
        if (lvUp) for (String u : l.adds) {
            if (l.addLater != null) s.append(" · ").append(p.unitName(u)).append(" 먼저 → 해금되면 ").append(p.unitName(l.addLater));
            else if (hard(p.data, u)) s.append(" · ").append(p.unitName(u)).append(" 해금 필요");
        }
        if (!l.loss.isEmpty()) {
            s.append("  ");
            int b = s.length();
            s.append("대신 ").append(String.join("·", l.loss));
            s.setSpan(new ForegroundColorSpan(Ui.BAD), b, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return s;
    }

    static final String DOWN_LABEL = "시너지 바꿈 · 코스트 ↓";

    /** 갈래 이름표 (코스트 ↓ 바꿈은 갈래 대신 「시너지 바꿈 · 코스트 ↓」) */
    static String kindLabel(Line l) {
        if (l.down) return DOWN_LABEL;
        if ("level".equals(l.kind)) return l.lvl + "렙 가면";
        if ("plan".equals(l.kind)) return "추천";
        if ("same".equals(l.kind)) return "같은 특성";
        if ("other".equals(l.kind)) return "다른 특성";
        try { return tName[Integer.parseInt(l.kind)] + " 올림"; } catch (RuntimeException e) { return ""; }
    }

    /** 특성 칩 (조합 상세의 특성 칩과 같은 모양, 글은 「수 이름」, 오른 것은 ▲) */
    static View traitRow(Panel p, Res r) {
        LinearLayout tr = Ui.row(p.ctx);
        for (int[] x : r.traits) {
            TextView tv = Ui.line(p.ctx, x[1] + " " + tName[x[0]] + (x[3] == 1 ? " ▲" : ""), 12, 0xFF15161A, true);
            tv.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), Ui.dp(4));
            tv.setBackground(Ui.round(Ui.traitColor(st(x[0], x[2])), 6));
            tr.addView(tv, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        return p.hscroll(tr);
    }

    /** 조합 카드 아래 밸류업 칸: 캐리 표시 · 바꾼 보드(파란 테두리 = 새로 넣음) · 바꿈 줄 · 바뀐 뒤 특성 */
    static View box(Panel p, Res r) {
        Context ctx = p.ctx;
        LinearLayout box = Ui.col(ctx);
        box.setBackground(Ui.round(Ui.BG2, 10));
        box.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(8));
        LinearLayout hd = Ui.row(ctx);
        hd.setGravity(Gravity.CENTER_VERTICAL);
        hd.addView(Ui.line(ctx, "상징 밸류업", 12, Ui.TX, true));
        List<String> cn = new ArrayList<>();
        for (String u : r.carries) cn.add(p.unitName(u));
        List<String> sn = new ArrayList<>();
        for (String u : r.subs) sn.add(p.unitName(u));
        String hint = (cn.isEmpty() ? "" : "  캐리 " + String.join("·", cn) + " 그대로") + (sn.isEmpty() ? "" : (cn.isEmpty() ? "  " : " · ") + "서브캐리 " + String.join("·", sn) + " 그대로") + (r.lines.isEmpty() ? "" : " · 파란 테두리 = 새로 넣음");
        TextView h = Ui.line(ctx, hint, 10.5f, Ui.TX3, false);
        hd.addView(h, Ui.lpw(0, -2, 1));
        box.addView(hd);
        Set<String> stars = new HashSet<>(r.c.stars == null ? Collections.emptyList() : Arrays.asList(r.c.stars));
        Widgets.IconRow ur = new Widgets.IconRow(ctx, 28, false);
        ur.oneLine = true;
        ur.smallNames = true;
        for (String u : r.board) ur.es.add(Widgets.unitEntry(p.data, u, stars, r.c, r.added));
        box.addView(ur, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 2));
        if (r.lines.isEmpty()) {
            String s = "그대로 쓰면 됨" + (r.embUps.isEmpty() ? "" : " · 상징으로 " + String.join("·", r.embUps));
            box.addView(Ui.text(ctx, s, 12, Ui.TX2, false), Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
        }
        List<View> extra = new ArrayList<>();
        for (Line l : r.lines) {
            LinearLayout row = Ui.row(ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(Ui.tag(ctx, kindLabel(l), l.down ? Ui.TX3 : "plan".equals(l.kind) ? Ui.AC : Ui.TX2), Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
            row.addView(Ui.text(ctx, lineText(p, l, false), 12, Ui.TX, false), Ui.lpw(0, -2, 1));
            box.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 5, 0, 0));
            if (box.getChildCount() > 2 + SHOW) { row.setVisibility(View.GONE); extra.add(row); }
        }
        // 레벨업 줄 (늘 보임): 바꿈 줄과 같은 모양, 이름표 「8렙 가면」
        for (Line l : r.levelUp) {
            LinearLayout row = Ui.row(ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(Ui.tag(ctx, kindLabel(l), Ui.TX2), Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
            row.addView(Ui.text(ctx, lineText(p, l, false), 12, Ui.TX, false), Ui.lpw(0, -2, 1));
            box.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 5, 0, 0));
        }
        if (!extra.isEmpty()) {
            // 기본 SHOW 줄, 나머지는 「더 보기」
            TextView more = Ui.line(ctx, "바꿈 " + extra.size() + "개 더 보기 ▾", 11.5f, Ui.AC, true);
            more.setPadding(0, Ui.dp(6), Ui.dp(8), Ui.dp(2));
            more.setOnClickListener(v -> {
                boolean open = extra.get(0).getVisibility() != View.VISIBLE;
                for (View e : extra) e.setVisibility(open ? View.VISIBLE : View.GONE);
                more.setText(open ? "접기 ▴" : "바꿈 " + extra.size() + "개 더 보기 ▾");
            });
            box.addView(more);
        }
        if (!r.traits.isEmpty()) box.addView(traitRow(p, r), Ui.margins(Ui.lp(-1, -2), 0, 7, 0, 0));
        return box;
    }

    /**
     * 조합 상세 「밸류업」(상징 없이): compute 를 상징 0개로 부른 결과 = 「같은 특성」 갈래만 남음
     * (같은 여러 명 특성 유지 + 코스트 ↑ + 특성 단계 손해 없음, 캐리·서브캐리 그대로, 해금 조건 맞는 유닛만 — 점수 틀 W 그대로).
     * 상징이 없으니 「다른 특성」 갈래(상징을 살려야 함)·추천 안·코스트 ↓ 바꿈은 나오지 않음. 바꿈이 없으면 null
     */
    /**
     * 조합 상세 카드용 계산 결과 기억: 조합 상세에서 레벨 탭·보드 줄·고정을 누를 때마다 화면을 다시 그리며 compute 를 최대 5번(상징 없이 1 + 추천 상징 4) 다시 돌렸음.
     * 계산은 데이터·조합·고른 상징·랭크 선택(유닛 평균 등수가 바뀜)에만 달려 있고 레벨·보드와는 무관 → 그 기준으로 결과(Res)만 기억 (카드 View 는 매번 새로 만듦).
     * 데이터가 바뀌면 비움. 상징 덱(뒤 스레드)은 그대로 compute 를 부름 (12-28 사용자)
     */
    private static Data cardFor;
    private static final Map<String, Res> cardRes = new java.util.LinkedHashMap<String, Res>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Res> e) { return size() > 40; }
    };

    private static Res cardCompute(Data d, Data.Comp c, List<String> items) {
        String k = c.id + "|" + items + "|" + d.appliedRank + "|" + d.selTiers;
        synchronized (cardRes) {
            if (cardFor != d) { cardFor = d; cardRes.clear(); }
            Res got = cardRes.get(k);
            if (got != null && got.c == c) return got;
        }
        Res r = compute(d, c, items);
        synchronized (cardRes) { if (cardFor == d) cardRes.put(k, r); }
        return r;
    }

    static View plainCard(Panel p, Data.Comp c) {
        Res r = cardCompute(p.data, c, Collections.emptyList());
        if (r.lines.isEmpty() && r.levelUp.isEmpty()) return null;
        Context ctx = p.ctx;
        LinearLayout box = Ui.col(ctx);
        box.setPadding(Ui.dp(4), Ui.dp(2), Ui.dp(4), Ui.dp(8));
        LinearLayout hd = Ui.row(ctx);
        hd.setGravity(Gravity.CENTER_VERTICAL);
        hd.addView(Ui.line(ctx, "밸류업", 12, Ui.TX, true));
        hd.addView(Ui.line(ctx, "  같은 특성 더 비싼 유닛으로 · 캐리·서브캐리 그대로 · 특성 단계 유지", 10.5f, Ui.TX3, false));
        box.addView(hd);
        Set<String> stars = new HashSet<>(c.stars == null ? Collections.emptyList() : Arrays.asList(c.stars));
        int shown = 0;
        for (Line l : r.lines) {
            if (shown >= PER || l.down || l.outs.isEmpty() || l.why.contains("탱커 자리에 딜러")) continue; // 상징 없는 밸류업은 역할을 지키는 바꿈만
            LinearLayout row = Ui.row(ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(10), Ui.dp(5));
            row.setBackground(Ui.round(Ui.BG2, 8));
            // 빼는 유닛 · 넣는 유닛(파란 테두리) 아이콘
            Widgets.IconRow ic = new Widgets.IconRow(ctx, 22, false);
            ic.es.add(Widgets.unitEntry(p.data, l.outs.get(0), stars, null, null));
            ic.es.add(Widgets.unitEntry(p.data, l.ins.get(0), null, null, new HashSet<>(l.ins)));
            row.addView(ic);
            row.addView(Ui.text(ctx, lineText(p, l, false), 12, Ui.TX, false), Ui.margins(Ui.lpw(0, -2, 1), 6, 0, 0, 0));
            box.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
            shown++;
        }
        for (Line l : r.levelUp) { box.addView(levelRow(p, l, stars, null), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0)); shown++; }
        return shown == 0 ? null : box;
    }

    /** 조합 상세 카드의 레벨업 줄: 바꿈 줄과 같은 모양 — (상징) · 넣는 유닛(파란 테두리) · 빼는 유닛 · 넣는 유닛 아이콘 + 「8렙 가면 + …」 글 */
    private static View levelRow(Panel p, Line l, Set<String> stars, String emblem) {
        Context ctx = p.ctx;
        LinearLayout row = Ui.row(ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(10), Ui.dp(5));
        row.setBackground(Ui.round(Ui.BG2, 8));
        Widgets.IconRow ic = new Widgets.IconRow(ctx, 22, false);
        Set<String> hl = new HashSet<>(l.adds); hl.addAll(l.ins);
        if (emblem != null) ic.es.add(Widgets.itemEntry(p.data, emblem, null));
        for (String u : l.adds) ic.es.add(Widgets.unitEntry(p.data, u, null, null, hl));
        for (String u : l.outs) ic.es.add(Widgets.unitEntry(p.data, u, stars, null, null));
        for (String u : l.ins) ic.es.add(Widgets.unitEntry(p.data, u, null, null, hl));
        row.addView(ic);
        row.addView(Ui.text(ctx, lineText(p, l, true), 12, Ui.TX, false), Ui.margins(Ui.lpw(0, -2, 1), 6, 0, 0, 0));
        return row;
    }

    /**
     * 조합 상세 「상징 있을 때 밸류업」: 추천 상징(추천 상징 칸과 같은 기준, 최대 4개) 하나씩 달았을 때 첫 바꿈.
     * 바꿀 게 없는 상징만 있으면 null
     */
    static View detailCard(Panel p, Data.Comp c) {
        if (c.embl == null || c.embl.length == 0) return null;
        List<Data.Emb> list = new ArrayList<>();
        for (Data.Emb e : c.embl) if (e.trait != null && e.p >= 0.03f && e.n >= 100) list.add(e);
        Collections.sort(list, (a, b) -> Float.compare(a.avg, b.avg));
        Context ctx = p.ctx;
        LinearLayout box = Ui.col(ctx);
        box.setPadding(Ui.dp(4), Ui.dp(2), Ui.dp(4), Ui.dp(8));
        LinearLayout hd = Ui.row(ctx);
        hd.setGravity(Gravity.CENTER_VERTICAL);
        hd.addView(Ui.line(ctx, "상징 있을 때 밸류업", 12, Ui.TX, true));
        hd.addView(Ui.line(ctx, "  캐리·서브캐리 그대로 · 탱커는 탱커로 · 특성 단계 유지", 10.5f, Ui.TX3, false));
        box.addView(hd);
        int shown = 0;
        for (int i = 0; i < list.size() && i < 4; i++) {
            Data.Emb e = list.get(i);
            if (c.emblems != null && Arrays.asList(c.emblems).contains(e.item)) continue; // 조합이 원래 단 상징
            Res r = cardCompute(p.data, c, Collections.singletonList(e.item));
            if (r.lines.isEmpty()) {
                // 바꿈은 없어도 레벨업(늘어난 칸)으로 밸류업이 되면 그 줄 (가장 높은 레벨 것)
                if (!r.levelUp.isEmpty()) { box.addView(levelRow(p, r.levelUp.get(r.levelUp.size() - 1), stars(c), e.item), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0)); shown++; }
                continue;
            }
            Line l = r.lines.get(0);
            LinearLayout row = Ui.row(ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(10), Ui.dp(5));
            row.setBackground(Ui.round(Ui.BG2, 8));
            Widgets.IconRow ic = new Widgets.IconRow(ctx, 22, false);
            ic.es.add(Widgets.itemEntry(p.data, e.item, null));
            row.addView(ic);
            row.addView(Ui.text(ctx, lineText(p, l, true), 12, Ui.TX, false), Ui.margins(Ui.lpw(0, -2, 1), 6, 0, 0, 0));
            box.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
            shown++;
            if (!r.levelUp.isEmpty()) { box.addView(levelRow(p, r.levelUp.get(r.levelUp.size() - 1), stars(c), e.item), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0)); shown++; }
        }
        return shown == 0 ? null : box;
    }

    private static Set<String> stars(Data.Comp c) { return new HashSet<>(c.stars == null ? Collections.emptyList() : Arrays.asList(c.stars)); }
}
