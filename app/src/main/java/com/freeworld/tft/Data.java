package com.freeworld.tft;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** assets/data.json 을 한 번 읽어 가벼운 객체로 바꿔 둡니다. */
final class Data {
    /**
     * 재료 아이템(B.F. 대검·곡궁·뒤집개 등 조합 전 기본 재료)인지: 게임 자료 이름 DA_Component_* (수집기 itemCat 의 「component」와 같은 기준).
     * 조합·유닛 화면의 「아이템 한 벌」에서 재료가 섞인 벌은 빼는 데 씀 (12-22 「칼 하나 이런 건 굳이 표시해야 하나」). 아이템 탭 「재료」는 그대로
     */
    static boolean isComponent(String api) { return api != null && api.contains("_Component_"); }

    static boolean hasComponent(String[] items) { if (items != null) for (String i : items) if (isComponent(i)) return true; return false; }

    static final class Unit { String api, name; int cost; String[] traits; }
    static final class Trait { String api, name; int[] bp, st; }
    static final class Item { String api, name; String[] cp; boolean emblem; String desc = "", stat = ""; }  // desc·stat: 게임 자료의 설명·능력치 줄 (옛 데이터는 빈 값)
    static final class Aug { String api, name, tier, rarity, desc = ""; }
    /** 아이템 상세: 챔피언 하나가 이 아이템을 들었을 때의 성적. share = 이 아이템을 든 판 중 그 챔피언 비중, delta = 든 판 평균 - 안 든 판 평균 */
    static final class ItemUnit { String unit, tier; int n; float avg, top4, win, share, delta; }
    /** 증강 통계: picks = 첫·둘째·셋째 증강으로 골랐을 때 평균 등수 (표본이 적으면 0) */
    static final class AugStat { int n; float avg, top4, win, pick; float[] picks; }
    static final class Emb { String item, trait; float p, avg; int n; Stat[] holders; }
    /** niN·niAvg: 아이템 0·1·2·3개일 때 판 수·평균 등수 (기본 랭크·기간만 수집, 옛 데이터는 null) */
    static final class UnitInfo { float avg, pick; int n; String[] items; Build[] builds; float[] base; int[] niN; float[] niAvg; }
    /** 초반 조합 한 보드: 유닛·많이 쓴 별, 교전 수·교전 승률·평균 남은 체력·교전당 체력 차·최종 평균 등수·1등 비율 */
    static final class EarlyBoard { String[] u; int[] s; int n; float w, hp, d, avg, top1; }
    static final class EarlyStage { long g; float avg; EarlyBoard[] c; }
    static final class ItemTier { String item, cat, tier, baseTier; float avg, top4, win, f; int n; String[] units; float[] base; boolean hidden; }
    static final class AugTier { String aug, tier, rarity; String[] rounds, tags; }
    static final class CollabLv { int lv, n; float avg; String[] u; float[] f; }
    static final class Collab { String tier; String[] units; float avg, f; int n; int[] bpM; float[] bpAvg, bpF, bpTop4; Stat[] play; boolean[] playCollab; CollabLv[] lv; String name; Object base; }
    static final class Build { String[] items; float avg; int n; }
    static final class Early { String[] u; float avg, win; int n; }
    static final class Opt { String[] u; int[] t; String[] e = new String[0]; float avg; int n; }
    static final class ItemP { String item; float p, avg; }
    static final class Stat { String api; float p, avg; }
    static final class TraitStat { String trait; int[] lv, n; float[] avg; }
    static final class Pro { String title, by, notes; String[] tierLabel; String[][] tierAugs; }

    static final class Comp {
        String id, tier, name, lvl, diff, heroAug, code;
        String[] emblems, units, stars;
        String[] traitApi; int[] traitLv;
        boolean situ;
        float avg, pick, win, top4; int n, bn;
        float[] base;                                   // 기본 티어(플래티넘+) 통계: 평균, 선택률, 승률, 순방, 판수
        String baseTier;
        Map<String, float[]> rk = new HashMap<>();      // 다른 티어 통계
        Map<String, Build[]> builds = new LinkedHashMap<>();
        Map<String, String[]> iu;                       // 원본이 덱 줄에 보여 주는 유닛별 추천 아이템 (옛 자료엔 없음 → null, Widgets.compItems 가 근사)
        TreeMap<Integer, Early[]> early = new TreeMap<>();
        TreeMap<Integer, Opt[]> options = new TreeMap<>();
        int[] finalLv; float[] finalPct, finalAvg;
        int[] levelUpLv; String[] levelUpAt;
        TreeMap<Integer, Float> rerolls = new TreeMap<>();
        Map<String, int[]> pos = new HashMap<>();
        ItemP[] carousel, topItems;
        Stat[] unitStats;
        TraitStat[] traitStats;
        String[] counterId; float[] counterD;
        Pro[] pro;
        Stat[] alts; Emb[] embl;
        String[] recAug = new String[0], recAugTier = new String[0];  // 통계 사이트 추천 증강 (S·A)
        String[] trDay = new String[0]; int[] trN = new int[0]; float[] trAvg = new float[0], trPick = new float[0]; // 날짜별 추세
        String[] rsRank = new String[0]; int[] rsN = new int[0]; float[] rsAvg = new float[0], rsPick = new float[0]; // 랭크별 성적
        /** 상승세 정렬 값: (최근 2일 픽률 ÷ 그 앞 날들 픽률 - 1) + (그 앞 평균 등수 - 최근 2일 평균 등수) × 2 (추세가 모자라면 NaN) */
        float rise = Float.NaN;
        // 검색용
        Set<String> sUnits = new HashSet<>(), sTraits = new HashSet<>(), sItems = new HashSet<>();
        String sText = "";
    }

    String date = "", set = "", patch = "", rank = ""; int days; long games;
    /** 기본 파일(data.json)의 기간. days 와 다르면 기간별 파일을 덧씌운 것 */
    int baseDays;
    String time = "";
    /** 갱신일 + 시간: 2026-12-18 (00:00) */
    String dateTime() { return time == null || time.isEmpty() ? date : date + " (" + time + ")"; }
    LinkedHashMap<String, Long> ranks = new LinkedHashMap<>(); // 고를 수 있는 티어와 게임 수 (랭크별 통계가 없을 때)
    String appliedRank = "";

    // ---------- 랭크 여러 개 골라 합친 통계 (ranks.json) ----------
    /** 랭크 순서 (아이언 → 챌린저) */
    static final String[] TIERS = {"IRON", "BRONZE", "SILVER", "GOLD", "PLATINUM", "EMERALD", "DIAMOND", "MASTER", "GRANDMASTER", "CHALLENGER"};
    /** 처음 고른 랭크: 에메랄드 ~ 챌린저 (예전 기본 통계와 같음) */
    static final String[] DEFAULT_TIERS = {"EMERALD", "DIAMOND", "MASTER", "GRANDMASTER", "CHALLENGER"};
    /** 한 랭크의 통계: 1~8등 횟수 (더해서 평균 등수·순방·승률을 다시 계산) */
    static final class RankPart {
        long g, gi;                                       // 전체 판 수, 아이템 통계의 판 수
        final Map<String, int[]> comps = new HashMap<>(), items = new HashMap<>(), units = new HashMap<>();
        JSONObject feat;                                  // 시즌 기능별 원값 (기능 화면이 직접 더함)
    }
    /** 랭크별 통계. 파일이 없거나 날짜가 다르면 null → 예전처럼 티어 하나만 (applyRank) */
    LinkedHashMap<String, RankPart> rankParts;
    boolean multiRank() { return rankParts != null && !rankParts.isEmpty(); }
    /** 지금 적용된 랭크들 (TIERS 순서) */
    final List<String> selTiers = new ArrayList<>();
    long selGames;
    private String appliedSel = null;

    /** 고른 랭크만 남기고 순서를 맞춤. 고를 수 있는 게 없으면 기본(에메랄드~챌린저), 그것도 없으면 있는 것 전부 */
    List<String> validTiers(java.util.Collection<String> want) {
        List<String> r = new ArrayList<>();
        if (!multiRank()) return r;
        for (String t : TIERS) if (want != null && want.contains(t) && rankParts.containsKey(t)) r.add(t);
        if (r.isEmpty()) for (String t : DEFAULT_TIERS) if (rankParts.containsKey(t)) r.add(t);
        if (r.isEmpty()) r.addAll(rankParts.keySet());
        return r;
    }

    /** 랭크별 통계가 있으면 고른 랭크들을 합쳐 적용, 없으면 예전 방식(티어 하나) */
    void applySelection(java.util.Collection<String> tiers, String legacyRank) {
        if (multiRank()) applyRanks(tiers); else applyRank(legacyRank);
    }

    /** 고른 랭크들의 1~8등 횟수를 더해 조합·아이템·유닛·시즌 기능 통계를 다시 계산 (같은 선택이면 아무것도 안 함) */
    void applyRanks(java.util.Collection<String> want) {
        List<String> sel = validTiers(want);
        String key = String.join(",", sel);
        if (key.equals(appliedSel)) return;
        appliedSel = key;
        selTiers.clear(); selTiers.addAll(sel);
        List<RankPart> parts = new ArrayList<>();
        long g = 0, gi = 0;
        for (String t : sel) { RankPart p = rankParts.get(t); parts.add(p); g += p.g; gi += p.gi; }
        selGames = g;
        // 조합: 평균 등수·선택률(로비당 몇 명)·승률·순방. 고른 랭크에서 한 판도 없으면 기본 통계
        for (Comp c : comps) {
            int[] p = sum(parts, 0, c.id);
            long n = total(p);
            if (n == 0) { float[] x = c.base; c.avg = x[0]; c.pick = x[1]; c.win = x[2]; c.top4 = x[3]; c.n = 0; c.tier = c.baseTier; continue; }
            c.avg = avgOf(p, n); c.win = p[0] / (float) n; c.top4 = top4Of(p, n); c.n = (int) n;
            c.pick = g > 0 ? n * 8f / g : 0;
            c.tier = tierOf(c.avg);
        }
        // 아이템: 같은 계산 + 종류별 순위로 등급 (상위 15% S, 25% A, 30% B, 20% C, 나머지 D — 수집기와 같은 규칙)
        for (ItemTier it : itemTiers) {
            int[] p = sum(parts, 1, it.item);
            long n = total(p);
            it.n = (int) n;
            it.hidden = n < 100; // 수집기와 같은 기준: 100번 미만은 숨김
            if (n == 0) { it.avg = it.base[0]; it.top4 = it.base[1]; it.win = it.base[2]; it.f = 0; continue; }
            it.avg = avgOf(p, n); it.top4 = top4Of(p, n); it.win = p[0] / (float) n;
            it.f = gi > 0 ? n / (gi * 8f) : 0;
        }
        Collections.sort(itemTiers, (a, b) -> Float.compare(a.avg, b.avg));
        Map<String, List<ItemTier>> byCat = new HashMap<>();
        for (ItemTier it : itemTiers) if (!it.hidden) { List<ItemTier> l = byCat.get(it.cat); if (l == null) byCat.put(it.cat, l = new ArrayList<>()); l.add(it); }
        for (List<ItemTier> l : byCat.values())
            for (int i = 0; i < l.size(); i++) { float q = (i + 0.5f) / l.size(); l.get(i).tier = q < 0.15f ? "S" : q < 0.4f ? "A" : q < 0.7f ? "B" : q < 0.9f ? "C" : "D"; }
        // 유닛: 평균 등수 · 게임당 등장(전체 판 중 이 유닛이 있던 비율) · 판 수
        for (Map.Entry<String, UnitInfo> e : unitInfo.entrySet()) {
            UnitInfo u = e.getValue();
            int[] p = sum(parts, 2, e.getKey());
            long n = total(p);
            if (n == 0) { u.avg = u.base[0]; u.pick = u.base[1]; u.n = 0; continue; }
            u.avg = avgOf(p, n); u.pick = g > 0 ? n / (float) g : 0; u.n = (int) n;
        }
        // 시즌 기능
        CollabFeature.applyRanks(this, sel);
    }

    private static int[] sum(List<RankPart> parts, int kind, String id) {
        int[] r = new int[8];
        for (RankPart p : parts) {
            int[] x = (kind == 0 ? p.comps : kind == 1 ? p.items : p.units).get(id);
            if (x != null) for (int i = 0; i < 8 && i < x.length; i++) r[i] += x[i];
        }
        return r;
    }
    private static long total(int[] p) { long n = 0; for (int v : p) n += v; return n; }
    private static float avgOf(int[] p, long n) { double s = 0; for (int i = 0; i < 8; i++) s += (double) p[i] * (i + 1); return (float) (s / n); }
    private static float top4Of(int[] p, long n) { return (p[0] + p[1] + p[2] + p[3]) / (float) n; }

    /** 고른 랭크의 짧은 이름: 이어진 범위면 「에메랄드+」「아이언~골드」, 하나면 「다이아」, 띄엄띄엄이면 「랭크 3개」 */
    String selLabel() {
        if (!multiRank()) return rankName(appliedRank);
        List<String> s = selTiers;
        if (s.isEmpty()) return "-";
        if (s.size() == rankParts.size() && s.size() == TIERS.length) return "전체";
        int a = Arrays.asList(TIERS).indexOf(s.get(0)), b = Arrays.asList(TIERS).indexOf(s.get(s.size() - 1));
        if (b - a + 1 != s.size()) return "랭크 " + s.size() + "개";
        if (a == b) return tierName(s.get(0));
        if (b == TIERS.length - 1) return tierName(s.get(0)) + "+";
        return tierName(s.get(0)) + "~" + tierName(s.get(s.size() - 1));
    }
    /** 고른 통계의 판 수 */
    long selCount() { return multiRank() ? selGames : ranks.containsKey(appliedRank) ? ranks.get(appliedRank) : games; }

    static String tierName(String t) {
        switch (t) {
            case "IRON": return "아이언";
            case "BRONZE": return "브론즈";
            case "SILVER": return "실버";
            case "GOLD": return "골드";
            case "PLATINUM": return "플래티넘";
            case "EMERALD": return "에메랄드";
            case "DIAMOND": return "다이아";
            case "MASTER": return "마스터";
            case "GRANDMASTER": return "그랜드마스터";
            case "CHALLENGER": return "챌린저";
            default: return t;
        }
    }
    // 이번 시즌 정보 (data.json 의 season): 세트 번호와 시즌 전용 기능 목록 (예: "collab")
    int seasonSet;
    final Set<String> seasonFeatures = new HashSet<>();
    // 새 세트(수집기에 그 세트 파일이 없어 지난 세트 파일을 이어 씀)일 때만: 이어 쓴 세트 번호(아니면 -1), 숨긴 시즌 기능 이름, 지난 세트에 없던 것 개수
    int seasonFrom = -1;
    String[] seasonHidden = new String[0];
    int seasonSys;
    /** 해금해야 상점에 나오는 유닛 (보상표 「해금 조건」 자료) — 초상화 왼쪽 위 자물쇠 표시 */
    final Set<String> locked = new HashSet<>();
    /** 해금 유닛 → 해금 조건 글 (보상표 자료 unlock 의 d, 예: 「하이퍼팝 열광 900개 수집」) */
    final Map<String, String> unlockCond = new HashMap<>();
    /** TFT Academy 글 번역 {영어 원문(태그 뺀 글) 또는 증강 api 이름: 한글} (수집기 academyKo 칸). 옛 데이터는 빈 표 → 영어 그대로 */
    final Map<String, String> academyKo = new HashMap<>();
    boolean hasFeature(String f) { return seasonFeatures.contains(f); }

    /** 조합 통계를 고른 티어 것으로 바꿈 (없는 조합은 기본 통계) */
    void applyRank(String r) {
        if (r == null || r.isEmpty() || !ranks.containsKey(r)) r = rank;
        if (r.equals(appliedRank)) return;
        appliedRank = r;
        boolean isBase = r.equals(rank);
        for (Comp c : comps) {
            float[] x = isBase ? null : c.rk.get(r);
            if (x == null) x = c.base;
            c.avg = x[0]; c.pick = x[1]; c.win = x[2]; c.top4 = x[3]; c.n = (int) x[4];
            c.tier = isBase || !c.rk.containsKey(r) ? c.baseTier : tierOf(c.avg);
        }
    }

    static String tierOf(float avg) { return avg < 4.25f ? "S" : avg < 4.5f ? "A" : avg < 4.75f ? "B" : avg < 5f ? "C" : "D"; }

    static String rankName(String r) {
        switch (r) {
            case "ALL": return "전체";
            case "PLATINUM+": return "플래티넘+";
            case "EMERALD+": return "에메랄드+";
            case "DIAMOND+": return "다이아+";
            case "MASTER+": return "마스터+";
            default: return r;
        }
    }
    final Map<String, Unit> units = new HashMap<>();
    final Map<String, Trait> traits = new HashMap<>();
    final Map<String, Item> items = new HashMap<>();
    final Map<String, Aug> augs = new HashMap<>();
    final List<Comp> comps = new ArrayList<>();
    final Map<String, Comp> byId = new HashMap<>();
    final List<Collab> collabs = new ArrayList<>();
    final List<ItemTier> itemTiers = new ArrayList<>();
    final List<AugTier> augTiers = new ArrayList<>();
    final Map<String, UnitInfo> unitInfo = new HashMap<>();
    /** 아이템별 챔피언 성적 (기본 기간·기본 랭크만 수집됨, 옛 데이터는 비어 있음) */
    final Map<String, ItemUnit[]> itemUnits = new HashMap<>();
    String itemUnitsRank = ""; int itemUnitsDays;
    /** 증강 통계 (기본 기간·기본 랭크만. 원본 오류로 못 받으면 비어 있음) */
    final Map<String, AugStat> augStats = new HashMap<>();
    String augStatRank = ""; int augStatDays;
    /** 아이템 개수별 성적의 수집 기준 (UnitInfo.niN) */
    String unitDistRank = ""; int unitDistDays;
    /** 초반 조합 (단계 → 보드들). 옛 데이터·수집 실패면 비어 있음 */
    final TreeMap<Integer, EarlyStage> earlyStages = new TreeMap<>();
    String earlyAt = "";
    /** 시즌 기능 「보상표」 (특성·기물별 무작위 보상) – 화면에서 바로 읽도록 JSON 그대로 */
    JSONArray rewardTables;
    /** 보상표 (lolchess 형식): 메뉴 순서대로 페이지들. 없으면 null — 옛 데이터는 rewardTables 만 있음 */
    JSONArray rewardPages;
    /** 「정보」 탭 (상점 확률·경험치·골드·증강 등급 등) – 옛 데이터에는 없음(null) */
    JSONObject info;
    /** 어제 대비 변화 (수집 때 직전 배포본과 비교). 옛 데이터·첫날·비교 못 한 날은 null */
    Delta delta;

    /** 변화 한 줄: 지금 평균 등수, 변화(+ = 좋아짐, 평균 등수가 내려감), 지금 픽률, 픽률 변화, 판 수 */
    static final class DeltaRow { String api; float avg, d, pick, dPick; int n; }
    static final class Delta {
        String baseDate = "", baseTime = "", basePatch = "", rank = ""; int days; boolean patchChanged;
        /** 종류(c 조합 · u 챔피언 · i 아이템 · a 증강) → 좋아진 것·나빠진 것이 섞인 목록 */
        final Map<String, DeltaRow[]> rows = new HashMap<>();
        DeltaRow[] of(String k) { DeltaRow[] r = rows.get(k); return r == null ? new DeltaRow[0] : r; }
    }

    private static Delta readDelta(JSONObject o) {
        if (o == null) return null;
        Delta x = new Delta();
        JSONObject b = o.optJSONObject("base");
        if (b != null) { x.baseDate = b.optString("date"); x.baseTime = b.optString("time"); x.basePatch = b.optString("patch"); }
        x.patchChanged = o.optBoolean("patchChanged"); x.days = o.optInt("days"); x.rank = o.optString("rank");
        boolean any = false;
        for (String k : new String[]{"c", "u", "i", "a"}) {
            JSONArray arr = o.optJSONArray(k); if (arr == null) continue;
            List<DeltaRow> l = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONArray r = arr.optJSONArray(i); if (r == null || r.length() < 3) continue;
                DeltaRow d = new DeltaRow();
                d.api = r.optString(0); d.avg = (float) r.optDouble(1, 0); d.d = (float) r.optDouble(2, 0);
                d.pick = (float) r.optDouble(3, 0); d.dPick = (float) r.optDouble(4, 0); d.n = r.optInt(5);
                l.add(d);
            }
            if (!l.isEmpty()) { x.rows.put(k, l.toArray(new DeltaRow[0])); any = true; }
        }
        return any ? x : null;
    }

    /** 패치 변경 (수집기 tools/patchnotes.mjs 의 patchNotes 칸). 옛 데이터·못 받은 날은 null */
    PatchNotes patchNotes;

    /** 패치 변경 한 줄: 글, 방향(1 상향 · -1 하향 · 0 모름 — 숫자로 짐작) */
    static final class PatchLine { String text = ""; int dir; }
    /** 묶음: 이름(챔피언·특성·아이템·증강 등, 없으면 ""), 종류(u·t·i·a, 모르면 ""), 자료 이름(api), 줄들 */
    static final class PatchGroup { String name = "", kind = "", api = ""; PatchLine[] lines; }
    /** 구역: 제목(예 「대규모 변경 사항 · 특성」), 영문을 번역한 구역인지 */
    static final class PatchSec { String title = ""; boolean en; PatchGroup[] groups; }
    /** 이번 세트 패치 목록 한 칸: 패치 번호, 날짜(yyyy-MM-dd), 줄 수, data 가지 파일 이름(이번 패치는 없을 수 있음 — data.json 의 secs 를 씀) */
    static final class PatchRef { String p = "", d = "", f = ""; int n; }
    static final class PatchNotes {
        String patch = "", url = "", title = "", date = "", statFrom = "";
        /** 출처: lolchess · official (옛 데이터는 "") */
        String src = "";
        /** 이번 세트 패치들 (최신이 앞). 옛 데이터는 빈 배열 */
        PatchRef[] hist = new PatchRef[0];
        /** 공식 패치 노트 구역들 (없으면 빈 배열) */
        PatchSec[] secs = new PatchSec[0];
        /** 게임 자료 수치 비교 (직전 패치 대비, 없으면 빈 배열) */
        PatchGroup[] stat = new PatchGroup[0];
        boolean empty() { return secs.length == 0 && stat.length == 0 && hist.length == 0; }
    }

    private static PatchGroup[] readPatchGroups(JSONArray arr) {
        List<PatchGroup> gl = new ArrayList<>();
        for (int i = 0; arr != null && i < arr.length(); i++) {
            JSONObject g = arr.optJSONObject(i); if (g == null) continue;
            JSONArray ls = g.optJSONArray("l"); if (ls == null || ls.length() == 0) continue;
            PatchGroup pg = new PatchGroup();
            pg.name = g.optString("n"); pg.kind = g.optString("k"); pg.api = g.optString("a");
            List<PatchLine> ll = new ArrayList<>();
            for (int j = 0; j < ls.length(); j++) {
                JSONArray l = ls.optJSONArray(j); if (l == null || l.length() == 0) continue;
                PatchLine pl = new PatchLine(); pl.text = l.optString(0); pl.dir = l.optInt(1);
                if (!pl.text.isEmpty()) ll.add(pl);
            }
            if (ll.isEmpty()) continue;
            pg.lines = ll.toArray(new PatchLine[0]);
            gl.add(pg);
        }
        return gl.toArray(new PatchGroup[0]);
    }

    private static PatchNotes readPatchNotes(JSONObject o) {
        if (o == null) return null;
        PatchNotes x = new PatchNotes();
        x.patch = o.optString("patch"); x.url = o.optString("url"); x.title = o.optString("title"); x.date = o.optString("date"); x.src = o.optString("src");
        JSONArray ss = o.optJSONArray("secs");
        List<PatchSec> sl = new ArrayList<>();
        for (int i = 0; ss != null && i < ss.length(); i++) {
            JSONObject s = ss.optJSONObject(i); if (s == null) continue;
            PatchSec ps = new PatchSec(); ps.title = s.optString("t"); ps.en = s.optInt("en") == 1;
            ps.groups = readPatchGroups(s.optJSONArray("g"));
            if (ps.groups.length > 0) sl.add(ps);
        }
        x.secs = sl.toArray(new PatchSec[0]);
        JSONObject st = o.optJSONObject("stat");
        if (st != null) { x.statFrom = st.optString("from"); x.stat = readPatchGroups(st.optJSONArray("g")); }
        JSONArray hs = o.optJSONArray("hist");
        List<PatchRef> hl = new ArrayList<>();
        for (int i = 0; hs != null && i < hs.length(); i++) {
            JSONObject h = hs.optJSONObject(i); if (h == null || h.optString("p").isEmpty()) continue;
            PatchRef r = new PatchRef(); r.p = h.optString("p"); r.d = h.optString("d"); r.f = h.optString("f"); r.n = h.optInt("n");
            hl.add(r);
        }
        x.hist = hl.toArray(new PatchRef[0]);
        return x.empty() ? null : x;
    }

    /** data 가지의 지난 패치 파일(patchnotes/<패치>.json: { p, d, url, secs }) → PatchNotes (구역만). 못 읽으면 null */
    static PatchNotes readPatchFile(String json) {
        try {
            JSONObject o = new JSONObject(json);
            JSONObject w = new JSONObject();
            w.put("patch", o.optString("p")); w.put("date", o.optString("d")); w.put("url", o.optString("url"));
            w.put("secs", o.optJSONArray("secs")); w.put("src", "lolchess");
            PatchNotes x = readPatchNotes(w);
            return x != null && x.secs.length > 0 ? x : null;
        } catch (Exception e) { return null; }
    }

    // volatile: peek·loaded 는 잠그지 않고 읽음. get 이 큰 파일을 읽는 동안(수 초) 같은 잠금을 기다리면 패널(메인 스레드)이 멈췄음
    private static volatile Data instance;

    /** 데이터를 못 읽었을 때 화면에 보일 안내 (정상이면 null). 이 값이 있는 Data 는 빈 데이터 */
    String loadError;

    // ---------- 조합 상세 (나눈 데이터) ----------
    // 본 파일(meta.split = 1)에는 조합 상세 화면만 쓰는 큰 칸(선택지·초반·특성 통계 등, tools/split.mjs)이 없고
    // comps_detail.json 에 따로 있음 → 조합 상세를 처음 열 때 loadDetail 로 채움. 전부 든 예전 모양 파일이면 처음부터 채워져 있음
    /** 본 파일이 나눈 모양인지 */
    boolean split;
    /** 본 파일을 내려받은 것에서 읽었는지 (조합 상세도 같은 곳에서 읽음) */
    private boolean fromDownloaded;
    private volatile boolean detailDone;
    private final Object detailLock = new Object();
    /** 조합 상세를 못 읽었을 때 안내 (상세 칸은 빈 채) */
    volatile String detailError;
    /** 조합 상세 칸이 다 있는지 */
    boolean detailReady() { return !split || detailDone; }

    static Data get(Context c) {
        Data d = instance;
        if (d != null) return d;
        synchronized (Data.class) {
            if (instance == null) { instance = loadSafe(c); prevDetail = null; } // 넘겨받기는 한 번만 (못 썼어도 옛 데이터를 붙잡지 않게) (12-28 사용자)
            return instance;
        }
    }

    /**
     * 내려받은 데이터 → 실패하면 앱에 든 기본 data.json → 그것도 실패하면 빈 데이터 + 안내 문구.
     * 메모리 부족(OutOfMemoryError)도 잡음 (게임이 메모리를 많이 쓰는 중이면 2.5MB 파일을 글자로 바꾸다 모자랄 수 있음)
     */
    private static Data loadSafe(Context c) {
        boolean dl = false;
        try { dl = Updater.useDownloaded(c); } catch (Throwable ignored) {}
        Throwable first = null;
        try { return load(c, false); } catch (Throwable e) { first = e; android.util.Log.w("FWData", "load fail " + e); }
        if (dl && !(first instanceof OutOfMemoryError)) {
            // 내려받은 파일이 깨졌음: 날짜를 지워 다음 확인 때 다시 받게 하고, 이번엔 앱에 든 데이터로
            try { Updater.sp(c).edit().putString("fileDate", "").putString("fileTime", "").apply(); } catch (Throwable ignored) {}
        }
        if (dl || first instanceof OutOfMemoryError) {
            try { return load(c, true); } catch (Throwable e) { first = e; android.util.Log.w("FWData", "asset load fail " + e); }
        }
        Data d = new Data();
        d.loadError = first instanceof OutOfMemoryError
                ? "메모리가 모자라 데이터를 읽지 못했습니다. 눌러서 다시 읽기"
                : "데이터를 읽지 못했습니다. 눌러서 다시 읽기";
        return d;
    }

    static boolean loaded() { return instance != null; }

    /** 읽어 둔 데이터 (없으면 null, 새로 읽지 않음) — 닫아 둔 패널을 다시 열 때 데이터가 바뀌었는지 볼 때 씀 */
    static Data peek() { return instance; }

    /** 새 데이터를 받은 뒤 다음에 패널을 열 때 다시 읽게 함 */
    static void reset() { instance = null; prevDetail = null; }

    /**
     * 기간만 바꿀 때: 다시 읽되 이미 읽어 둔 조합 상세(comps_detail.json)는 새 데이터가 넘겨받음 (takeDetail).
     * 기간 파일은 조합 요약 숫자·아이템 티어·콜라보만 덧씌우고 조합 상세는 기본 것을 그대로 씀(overlayPeriod) → 같은 파일·같은 날짜+시각이면 내용이 같음.
     * 예전엔 기간을 바꾸면 조합 상세를 처음 열 때 큰 파일을 또 읽었음 (12-28 사용자)
     */
    static void resetKeepDetail() {
        Data d = instance;
        prevDetail = d != null && d.split && d.detailDone && d.detailError == null ? d : null;
        instance = null;
    }

    /** 기간을 바꾸기 전 데이터 (조합 상세를 넘겨줄 것). 넘겨받거나 못 쓰면 바로 비움 (12-28 사용자) */
    private static volatile Data prevDetail;

    /** 앞 데이터의 조합 상세 칸을 그대로 가져옴: 같은 곳(내려받은 것/앱에 든 것)·같은 날짜+시각·조합 id 가 모두 짝이 맞을 때만, 하나라도 다르면 예전처럼 나중에 읽음 (12-28 사용자) */
    private void takeDetail() {
        Data o = prevDetail;
        prevDetail = null;
        if (o == null || o == this || !split || !o.split || o.fromDownloaded != fromDownloaded || !o.detailDone || o.detailError != null) return;
        if (date == null || time == null || !date.equals(o.date) || !time.equals(o.time) || comps.size() != o.comps.size()) return;
        for (Comp x : comps) if (!o.byId.containsKey(x.id)) return;
        for (Comp x : comps) {
            Comp y = o.byId.get(x.id);
            // 조합 상세 칸 (readDetail 이 채우는 것 전부). 읽기만 하는 값이라 앞 데이터와 나눠 써도 됨
            x.early.clear(); x.early.putAll(y.early);
            x.options.clear(); x.options.putAll(y.options);
            x.rerolls.clear(); x.rerolls.putAll(y.rerolls);
            x.finalLv = y.finalLv; x.finalPct = y.finalPct; x.finalAvg = y.finalAvg;
            x.levelUpLv = y.levelUpLv; x.levelUpAt = y.levelUpAt;
            x.carousel = y.carousel; x.traitStats = y.traitStats;
            x.counterId = y.counterId; x.counterD = y.counterD; x.alts = y.alts;
            x.rsRank = y.rsRank; x.rsN = y.rsN; x.rsAvg = y.rsAvg; x.rsPick = y.rsPick;
        }
        synchronized (detailLock) { detailError = null; detailDone = true; }
    }

    private static String[] strs(JSONArray a) {
        if (a == null) return new String[0];
        String[] r = new String[a.length()];
        for (int i = 0; i < r.length; i++) r[i] = a.optString(i);
        return r;
    }
    /** 게임에서 영어로 쓰는 특성 이름 — 자료는 한글로 옮겨 와서 게임과 다름 (상징 아이템 이름에도 들어감, 12-29 사용자) */
    static final String[][] GAME_NAMES = {{"하트스틸", "HEARTSTEEL"}, {"트루 데미지", "TRUE DAMAGE"}};

    static String gameName(String n) {
        if (n == null) return null;
        for (String[] g : GAME_NAMES) if (n.contains(g[0])) n = n.replace(g[0], g[1]);
        return n;
    }


    private static int[] ints(JSONArray a) {
        if (a == null) return new int[0];
        int[] r = new int[a.length()];
        for (int i = 0; i < r.length; i++) r[i] = a.optInt(i);
        return r;
    }

    private static ItemP[] itemPs(JSONArray a) {
        if (a == null) return new ItemP[0];
        ItemP[] r = new ItemP[a.length()];
        for (int i = 0; i < r.length; i++) {
            JSONObject o = a.optJSONObject(i);
            ItemP p = new ItemP(); p.item = o.optString("i"); p.p = (float) o.optDouble("p", 0); p.avg = (float) o.optDouble("avg", 0);
            r[i] = p;
        }
        return r;
    }

    /** assetsOnly: 내려받은 파일을 못 읽었을 때 앱에 들어 있는 기본 데이터로만 읽음 (기간 파일도 덧씌우지 않음) */
    private static Data load(Context c, boolean assetsOnly) throws Exception {
        // 내려받은 최신 데이터가 있으면 그것을, 없으면 앱에 들어 있는 기본 데이터를 씀
        boolean dl = !assetsOnly && Updater.useDownloaded(c);
        InputStream in = dl ? new java.io.FileInputStream(Updater.dataFile(c)) : c.getAssets().open("data.json");
        // 나눈 본 파일이면 약 1.3MB (전부 든 예전 모양은 약 2.5MB)
        JSONObject root = new JSONObject(readText(in, 1 << 20));
        Data d = new Data();
        d.fromDownloaded = dl;

        // 고른 기간(1·7일 등)이 기본과 다르면 그 기간 파일을 덧씌움. 없거나 날짜+시각이 안 맞으면 기본 기간으로 되돌림
        JSONObject meta0 = root.getJSONObject("meta");
        d.baseDays = meta0.optInt("days", 3);
        d.split = meta0.optInt("split") == 1; // 기간 파일을 덧씌우면 meta 가 바뀌므로 먼저 읽어 둠
        int want = Updater.sp(c).getInt("period", 3);
        if (!assetsOnly && want != d.baseDays && !overlayPeriod(c, root, want)) {
            Updater.sp(c).edit().putInt("period", d.baseDays).apply();
            Prefs.period = d.baseDays;
        }

        JSONObject meta = root.getJSONObject("meta");
        d.date = meta.optString("date"); d.time = meta.optString("time"); d.set = meta.optString("set"); d.patch = meta.optString("patch");
        d.rank = meta.optString("rank"); d.days = meta.optInt("days"); d.games = meta.optLong("games");
        d.appliedRank = d.rank;
        JSONObject rks = meta.optJSONObject("ranks");
        // 보기 좋은 순서: 전체 → 플래티넘+ → 다이아+ → 마스터+
        for (String r : new String[]{"PLATINUM+", "EMERALD+", "DIAMOND+", "MASTER+"}) // '전체'(모든 티어)는 쓰지 않음
            if (rks != null && rks.has(r)) d.ranks.put(r, rks.optLong(r));
        if (!d.ranks.containsKey(d.rank)) d.ranks.put(d.rank, d.games);
        JSONObject season = root.optJSONObject("season");
        if (season != null) {
            d.seasonSet = season.optInt("set");
            d.seasonFeatures.addAll(Arrays.asList(strs(season.optJSONArray("features"))));
            if (season.has("from")) d.seasonFrom = season.optInt("from");
            d.seasonHidden = strs(season.optJSONArray("hidden"));
            d.seasonSys = season.optInt("sys");
        } else if (root.has("collab")) d.seasonFeatures.add("collab"); // 시즌 정보가 없던 옛 데이터: 콜라보 칸이 있으면 그대로 보임

        JSONObject u = root.getJSONObject("units");
        for (Iterator<String> it = u.keys(); it.hasNext(); ) {
            String k = it.next(); JSONObject o = u.getJSONObject(k);
            Unit x = new Unit(); x.api = k; x.name = o.optString("n"); x.cost = o.optInt("c"); x.traits = strs(o.optJSONArray("t"));
            d.units.put(k, x);
        }
        JSONObject t = root.getJSONObject("traits");
        for (Iterator<String> it = t.keys(); it.hasNext(); ) {
            String k = it.next(); JSONObject o = t.getJSONObject(k);
            Trait x = new Trait(); x.api = k; x.name = gameName(o.optString("n")); x.bp = ints(o.optJSONArray("bp")); x.st = ints(o.optJSONArray("st"));
            d.traits.put(k, x);
        }
        JSONObject im = root.getJSONObject("items");
        for (Iterator<String> it = im.keys(); it.hasNext(); ) {
            String k = it.next(); JSONObject o = im.getJSONObject(k);
            Item x = new Item(); x.api = k; x.name = gameName(o.optString("n")); x.cp = strs(o.optJSONArray("cp")); x.emblem = o.optInt("e") == 1;
            x.desc = o.optString("d"); x.stat = o.optString("s");
            d.items.put(k, x);
        }
        JSONObject ag = root.getJSONObject("augs");
        for (Iterator<String> it = ag.keys(); it.hasNext(); ) {
            String k = it.next(); JSONObject o = ag.getJSONObject(k);
            Aug x = new Aug(); x.api = k; x.name = o.optString("n"); x.tier = o.optString("t"); x.rarity = o.optString("r"); x.desc = o.optString("d");
            d.augs.put(k, x);
        }
        String[] uL = strs(root.optJSONArray("uL"));
        String[] tL = strs(root.optJSONArray("tL"));
        d.unitList = uL; d.traitList = tL;

        JSONArray cs = root.getJSONArray("comps");
        for (int i = 0; i < cs.length(); i++) {
            JSONObject o = cs.getJSONObject(i);
            Comp c2 = new Comp();
            c2.id = o.optString("id"); c2.tier = o.optString("tier"); c2.name = o.optString("name");
            c2.lvl = o.optString("lvl"); c2.diff = o.optString("diff"); c2.heroAug = o.isNull("heroAug") ? null : o.optString("heroAug");
            c2.code = o.optString("code"); c2.situ = o.optBoolean("situ");
            c2.avg = (float) o.optDouble("avg"); c2.pick = (float) o.optDouble("pick"); c2.win = (float) o.optDouble("win");
            c2.top4 = (float) o.optDouble("top4"); c2.n = o.optInt("n");
            c2.bn = Math.max(1, o.optInt("bn", c2.n)); // 빌드/아이템 통계의 기준 게임 수 (필터 없음)
            c2.emblems = strs(o.optJSONArray("emblems"));
            c2.units = strs(o.optJSONArray("units"));
            c2.stars = strs(o.optJSONArray("stars"));
            JSONArray tr = o.optJSONArray("traits");
            int tn = tr == null ? 0 : tr.length();
            c2.traitApi = new String[tn]; c2.traitLv = new int[tn];
            for (int j = 0; j < tn; j++) { JSONArray p = tr.getJSONArray(j); c2.traitApi[j] = p.optString(0); c2.traitLv[j] = p.optInt(1); }

            JSONObject b = o.optJSONObject("builds");
            if (b != null) for (Iterator<String> it = b.keys(); it.hasNext(); ) {
                String k = it.next(); JSONArray arr = b.getJSONArray(k);
                Build[] bs = new Build[arr.length()];
                for (int j = 0; j < bs.length; j++) {
                    JSONObject bo2 = arr.getJSONObject(j);
                    Build x = new Build(); x.items = strs(bo2.optJSONArray("i")); x.avg = (float) bo2.optDouble("avg"); x.n = bo2.optInt("n");
                    bs[j] = x;
                }
                c2.builds.put(k, bs);
            }
            JSONObject iu = o.optJSONObject("iu");
            if (iu != null) {
                c2.iu = new HashMap<>();
                for (Iterator<String> it = iu.keys(); it.hasNext(); ) { String k = it.next(); String[] xs = strs(iu.optJSONArray(k)); if (xs.length > 0) c2.iu.put(k, xs); }
            }
            d.readDetail(c2, o); // 조합 상세 칸 (나눈 본 파일이면 없어서 빈 값 → loadDetail 이 채움)
            JSONObject ps = o.optJSONObject("pos");
            if (ps != null) for (Iterator<String> it = ps.keys(); it.hasNext(); ) { String k = it.next(); c2.pos.put(k, ints(ps.getJSONArray(k))); }
            c2.topItems = itemPs(o.optJSONArray("topItems"));
            JSONArray us = o.optJSONArray("unitStats");
            c2.unitStats = new Stat[us == null ? 0 : us.length()];
            for (int j = 0; j < c2.unitStats.length; j++) { JSONObject f = us.getJSONObject(j); Stat s = new Stat(); s.api = f.optString("u"); s.p = (float) f.optDouble("p"); s.avg = (float) f.optDouble("avg"); c2.unitStats[j] = s; }
            JSONArray pr = o.optJSONArray("pro");
            c2.pro = new Pro[pr == null ? 0 : pr.length()];
            for (int j = 0; j < c2.pro.length; j++) {
                JSONObject f = pr.getJSONObject(j); Pro p = new Pro();
                p.title = f.optString("title"); p.by = f.optString("by"); p.notes = f.optString("notes");
                JSONArray tiers = f.optJSONArray("tiers");
                int tn2 = tiers == null ? 0 : tiers.length();
                p.tierLabel = new String[tn2]; p.tierAugs = new String[tn2][];
                for (int q = 0; q < tn2; q++) { JSONObject t2 = tiers.getJSONObject(q); p.tierLabel[q] = t2.optString("l"); p.tierAugs[q] = strs(t2.optJSONArray("a")); }
                c2.pro[j] = p;
            }
            JSONArray em = o.optJSONArray("embl");
            c2.embl = new Emb[em == null ? 0 : em.length()];
            for (int j = 0; j < c2.embl.length; j++) {
                JSONObject f = em.getJSONObject(j); Emb x = new Emb();
                x.item = f.optString("i"); x.trait = f.isNull("t") ? null : f.optString("t", null); x.p = (float) f.optDouble("p"); x.avg = (float) f.optDouble("avg"); x.n = f.optInt("n");
                x.holders = stats(f.optJSONArray("u"));
                c2.embl[j] = x;
            }
            d.index(c2, tL);
            c2.base = new float[]{c2.avg, c2.pick, c2.win, c2.top4, c2.n};
            c2.baseTier = c2.tier;
            JSONObject rk = o.optJSONObject("rk");
            if (rk != null) for (java.util.Iterator<String> it = rk.keys(); it.hasNext(); ) {
                String r = it.next(); JSONArray a = rk.optJSONArray(r);
                if (a != null && a.length() >= 5) c2.rk.put(r, new float[]{(float) a.optDouble(0), (float) a.optDouble(1), (float) a.optDouble(2), (float) a.optDouble(3), (float) a.optDouble(4)});
            }
            JSONArray ra = o.optJSONArray("ra");
            int rn = ra == null ? 0 : ra.length();
            c2.recAug = new String[rn]; c2.recAugTier = new String[rn];
            for (int j = 0; j < rn; j++) { JSONArray x = ra.getJSONArray(j); c2.recAug[j] = x.optString(0); c2.recAugTier[j] = x.optString(1); }
            JSONArray trd = o.optJSONArray("tr");
            int trn = trd == null ? 0 : trd.length();
            c2.trDay = new String[trn]; c2.trN = new int[trn]; c2.trAvg = new float[trn]; c2.trPick = new float[trn];
            for (int j = 0; j < trn; j++) { JSONArray x = trd.getJSONArray(j); c2.trDay[j] = x.optString(0); c2.trN[j] = x.optInt(1); c2.trAvg[j] = (float) x.optDouble(2); c2.trPick[j] = (float) x.optDouble(3); }
            if (trn >= 4) {
                // 픽률이 오른 정도 + 평균 등수가 좋아진 정도를 함께 봄 (평균 등수 0.1 좋아짐 ≈ 픽률 20% 오름으로 같은 무게)
                float rec = (c2.trPick[trn - 1] + c2.trPick[trn - 2]) / 2f, prev = 0;
                float recA = (c2.trAvg[trn - 1] + c2.trAvg[trn - 2]) / 2f, prevA = 0;
                for (int j = 0; j < trn - 2; j++) { prev += c2.trPick[j]; prevA += c2.trAvg[j]; }
                prev /= trn - 2; prevA /= trn - 2;
                if (prev > 0) c2.rise = (rec / prev - 1f) + (prevA - recA) * 2f;
            }
            d.comps.add(c2);
            d.byId.put(c2.id, c2);
            // 다 옮긴 조합의 JSON 은 바로 놓아 줌: comps 가 JSON 트리(약 23MB)의 약 18MB 라, 읽는 동안 메모리 최고치가 그만큼 낮아짐
            cs.put(i, JSONObject.NULL);
        }
        root.remove("comps");
        JSONObject ui2 = root.optJSONObject("unitInfo");
        if (ui2 != null) for (Iterator<String> it = ui2.keys(); it.hasNext(); ) {
            String k = it.next(); JSONObject o = ui2.getJSONObject(k); UnitInfo x = new UnitInfo();
            x.avg = (float) o.optDouble("avg"); x.pick = (float) o.optDouble("pick"); x.n = o.optInt("n");
            x.items = strs(o.optJSONArray("items"));
            JSONArray bs = o.optJSONArray("builds"); int bn = bs == null ? 0 : bs.length();
            x.builds = new Build[bn];
            for (int j = 0; j < bn; j++) { JSONObject b = bs.getJSONObject(j); Build bd = new Build(); bd.items = strs(b.optJSONArray("i")); bd.avg = (float) b.optDouble("avg"); bd.n = b.optInt("n"); x.builds[j] = bd; }
            x.base = new float[]{x.avg, x.pick, x.n};
            JSONArray ni = o.optJSONArray("ni");
            if (ni != null && ni.length() == 4) {
                x.niN = new int[4]; x.niAvg = new float[4];
                for (int j = 0; j < 4; j++) { JSONArray q = ni.optJSONArray(j); if (q == null) continue; x.niN[j] = q.optInt(0); x.niAvg[j] = (float) q.optDouble(1); }
            }
            d.unitInfo.put(k, x);
        }
        JSONArray it2 = root.optJSONArray("itemTier");
        for (int i = 0; it2 != null && i < it2.length(); i++) {
            JSONObject o = it2.getJSONObject(i); ItemTier x = new ItemTier();
            x.item = o.optString("i"); x.cat = o.optString("c"); x.tier = o.optString("t");
            x.avg = (float) o.optDouble("avg"); x.top4 = (float) o.optDouble("top4"); x.win = (float) o.optDouble("win");
            x.f = (float) o.optDouble("f"); x.n = o.optInt("n"); x.units = strs(o.optJSONArray("u"));
            x.base = new float[]{x.avg, x.top4, x.win, x.f, x.n}; x.baseTier = x.tier;
            d.itemTiers.add(x);
        }
        JSONArray at2 = root.optJSONArray("augTier");
        for (int i = 0; at2 != null && i < at2.length(); i++) {
            JSONObject o = at2.getJSONObject(i); AugTier x = new AugTier();
            x.aug = o.optString("a"); x.tier = o.optString("t"); x.rarity = o.optString("r");
            x.rounds = strs(o.optJSONArray("rd")); x.tags = strs(o.optJSONArray("g"));
            d.augTiers.add(x);
        }
        JSONArray cl = root.optJSONArray("collab");
        for (int i = 0; cl != null && i < cl.length(); i++) {
            JSONObject o = cl.getJSONObject(i);
            Collab cb = new Collab();
            cb.tier = o.optString("tier"); cb.units = strs(o.optJSONArray("u"));
            cb.avg = (float) o.optDouble("avg"); cb.f = (float) o.optDouble("f"); cb.n = o.optInt("n");
            JSONArray bp = o.optJSONArray("bp"); int bn = bp == null ? 0 : bp.length();
            cb.bpM = new int[bn]; cb.bpAvg = new float[bn]; cb.bpF = new float[bn]; cb.bpTop4 = new float[bn];
            for (int j = 0; j < bn; j++) { JSONObject b = bp.getJSONObject(j); cb.bpM[j] = b.optInt("m"); cb.bpAvg[j] = (float) b.optDouble("avg"); cb.bpF[j] = (float) b.optDouble("f"); cb.bpTop4[j] = (float) b.optDouble("top4"); }
            JSONArray pl = o.optJSONArray("play"); int pn = pl == null ? 0 : pl.length();
            cb.play = new Stat[pn]; cb.playCollab = new boolean[pn];
            for (int j = 0; j < pn; j++) { JSONObject p = pl.getJSONObject(j); Stat s = new Stat(); s.api = p.optString("u"); s.p = (float) p.optDouble("f"); s.avg = (float) p.optDouble("avg"); cb.play[j] = s; cb.playCollab[j] = p.optInt("c") == 1; }
            JSONArray lv = o.optJSONArray("lv"); int ln2 = lv == null ? 0 : lv.length();
            cb.lv = new CollabLv[ln2];
            for (int j = 0; j < ln2; j++) {
                JSONObject l = lv.getJSONObject(j); CollabLv x = new CollabLv();
                x.lv = l.optInt("l"); x.n = l.optInt("n"); x.avg = (float) l.optDouble("avg");
                JSONArray b = l.optJSONArray("b"); int m = b == null ? 0 : b.length();
                x.u = new String[m]; x.f = new float[m];
                for (int q = 0; q < m; q++) { x.u[q] = b.getJSONObject(q).optString("u"); x.f[q] = (float) b.getJSONObject(q).optDouble("f"); }
                cb.lv[j] = x;
            }
            StringBuilder nm = new StringBuilder();
            for (String u2 : cb.units) { Unit un = d.units.get(u2); if (un != null) nm.append(nm.length() > 0 ? " · " : "").append(un.name); }
            cb.name = nm.toString();
            d.collabs.add(cb);
        }
        JSONObject rw = root.optJSONObject("rewards");
        d.rewardTables = rw == null ? null : rw.optJSONArray("tables");
        d.rewardPages = rw == null ? null : rw.optJSONArray("pages");
        for (int i = 0; d.rewardPages != null && i < d.rewardPages.length(); i++) {
            JSONArray ul = d.rewardPages.optJSONObject(i).optJSONArray("unlock");
            for (int j = 0; ul != null && j < ul.length(); j++) { String lu = ul.optJSONObject(j).optString("u"); if (!lu.isEmpty()) { d.locked.add(lu); d.unlockCond.put(lu, ul.optJSONObject(j).optString("d")); } }
        }
        d.info = root.optJSONObject("info");
        JSONObject idt = root.optJSONObject("itemDetail");
        JSONObject idi = idt == null ? null : idt.optJSONObject("items");
        if (idi != null) {
            d.itemUnitsRank = idt.optString("rank"); d.itemUnitsDays = idt.optInt("days");
            for (Iterator<String> it = idi.keys(); it.hasNext(); ) {
                String k = it.next(); JSONArray arr = idi.optJSONArray(k); int m = arr == null ? 0 : arr.length();
                ItemUnit[] us = new ItemUnit[m];
                for (int j = 0; j < m; j++) {
                    JSONArray r = arr.getJSONArray(j); ItemUnit x = new ItemUnit();
                    x.unit = r.optString(0); x.n = r.optInt(1); x.avg = (float) r.optDouble(2); x.top4 = (float) r.optDouble(3); x.win = (float) r.optDouble(4);
                    x.share = (float) r.optDouble(5); x.delta = (float) r.optDouble(6); x.tier = r.optString(7);
                    us[j] = x;
                }
                d.itemUnits.put(k, us);
            }
        }
        JSONObject ast = root.optJSONObject("augStat");
        JSONObject asa = ast == null ? null : ast.optJSONObject("a");
        if (asa != null) {
            d.augStatRank = ast.optString("rank"); d.augStatDays = ast.optInt("days");
            for (Iterator<String> it = asa.keys(); it.hasNext(); ) {
                String k = it.next(); JSONArray r = asa.optJSONArray(k); if (r == null) continue;
                AugStat x = new AugStat();
                x.n = r.optInt(0); x.avg = (float) r.optDouble(1); x.top4 = (float) r.optDouble(2); x.win = (float) r.optDouble(3); x.pick = (float) r.optDouble(4);
                JSONArray pk = r.optJSONArray(5); int m = pk == null ? 0 : pk.length();
                x.picks = new float[m];
                for (int j = 0; j < m; j++) x.picks[j] = (float) pk.optDouble(j);
                d.augStats.put(k, x);
            }
        }
        JSONObject udm = root.optJSONObject("unitDist");
        if (udm != null) { d.unitDistRank = udm.optString("rank"); d.unitDistDays = udm.optInt("days"); }
        JSONObject ec = root.optJSONObject("earlyComps");
        JSONObject ecs = ec == null ? null : ec.optJSONObject("st");
        if (ecs != null) {
            d.earlyAt = ec.optString("at");
            for (Iterator<String> it = ecs.keys(); it.hasNext(); ) {
                String k = it.next(); JSONObject so = ecs.optJSONObject(k); JSONArray arr = so == null ? null : so.optJSONArray("c");
                if (arr == null || arr.length() == 0) continue;
                EarlyStage es = new EarlyStage();
                es.g = so.optLong("g"); es.avg = (float) so.optDouble("avg");
                es.c = new EarlyBoard[arr.length()];
                for (int j = 0; j < es.c.length; j++) {
                    JSONObject bo2 = arr.getJSONObject(j); EarlyBoard x = new EarlyBoard();
                    x.u = strs(bo2.optJSONArray("u")); x.s = ints(bo2.optJSONArray("s")); x.n = bo2.optInt("n");
                    x.w = (float) bo2.optDouble("w"); x.hp = (float) bo2.optDouble("hp"); x.d = (float) bo2.optDouble("d");
                    x.avg = (float) bo2.optDouble("avg"); x.top1 = (float) bo2.optDouble("top1");
                    es.c[j] = x;
                }
                try { d.earlyStages.put(Integer.parseInt(k), es); } catch (NumberFormatException ignored) {}
            }
        }
        try { d.delta = readDelta(root.optJSONObject("delta")); } catch (Exception e) { d.delta = null; } // 옛 데이터는 칸 없음
        try { d.patchNotes = readPatchNotes(root.optJSONObject("patchNotes")); } catch (Exception e) { d.patchNotes = null; } // 옛 데이터는 칸 없음
        JSONObject ako = root.optJSONObject("academyKo"); // 옛 데이터는 칸 없음
        if (ako != null) for (java.util.Iterator<String> it = ako.keys(); it.hasNext(); ) { String k = it.next(); String v = ako.optString(k, ""); if (!v.isEmpty()) d.academyKo.put(k, v); }
        root = null;
        d.loadRanks(c);
        d.takeDetail(); // 기간만 바꿨으면 조합 상세는 앞 데이터에서 (12-28 사용자)
        return d;
    }

    /** 조합 상세 화면만 쓰는 칸 (tools/split.mjs 의 DETAIL_KEYS). 칸이 없으면 빈 값 */
    private void readDetail(Comp c2, JSONObject o) throws Exception {
        String[] uL = unitList, tL = traitList;
        c2.early.clear(); c2.options.clear(); c2.rerolls.clear();
        JSONObject e = o.optJSONObject("early");
        if (e != null) for (Iterator<String> it = e.keys(); it.hasNext(); ) {
            String k = it.next(); JSONArray arr = e.getJSONArray(k);
            Early[] es = new Early[arr.length()];
            for (int j = 0; j < es.length; j++) {
                JSONObject eo = arr.getJSONObject(j);
                Early x = new Early(); x.u = strs(eo.optJSONArray("u")); x.avg = (float) eo.optDouble("avg"); x.win = (float) eo.optDouble("win"); x.n = eo.optInt("n");
                es[j] = x;
            }
            c2.early.put(Integer.parseInt(k), es);
        }
        JSONObject op = o.optJSONObject("options");
        if (op != null) for (Iterator<String> it = op.keys(); it.hasNext(); ) {
            String k = it.next(); JSONArray arr = op.getJSONArray(k);
            Opt[] os = new Opt[arr.length()];
            for (int j = 0; j < os.length; j++) {
                JSONObject oo = arr.getJSONObject(j);
                Opt x = new Opt();
                int[] ui = ints(oo.optJSONArray("u"));
                x.u = new String[ui.length];
                for (int q = 0; q < ui.length; q++) x.u[q] = ui[q] < uL.length ? uL[ui[q]] : "";
                int[] ti = ints(oo.optJSONArray("t"));
                x.t = ti; // (특성 번호*10 + 단계), tL 로 해석
                int[] ei = ints(oo.optJSONArray("e"));
                x.e = new String[ei.length];
                for (int q = 0; q < ei.length; q++) x.e[q] = ei[q] < tL.length ? tL[ei[q]] : "";
                x.avg = (float) oo.optDouble("avg"); x.n = oo.optInt("n");
                os[j] = x;
            }
            c2.options.put(Integer.parseInt(k), os);
        }
        JSONArray fl = o.optJSONArray("finalLevels");
        int fn = fl == null ? 0 : fl.length();
        c2.finalLv = new int[fn]; c2.finalPct = new float[fn]; c2.finalAvg = new float[fn];
        for (int j = 0; j < fn; j++) { JSONObject f = fl.getJSONObject(j); c2.finalLv[j] = f.optInt("lv"); c2.finalPct[j] = (float) f.optDouble("pct"); c2.finalAvg[j] = (float) f.optDouble("avg"); }
        JSONArray lu = o.optJSONArray("levelUp");
        int ln = lu == null ? 0 : lu.length();
        c2.levelUpLv = new int[ln]; c2.levelUpAt = new String[ln];
        for (int j = 0; j < ln; j++) { JSONObject f = lu.getJSONObject(j); c2.levelUpLv[j] = f.optInt("lv"); c2.levelUpAt[j] = f.optString("at"); }
        JSONObject rr = o.optJSONObject("rerolls");
        if (rr != null) for (Iterator<String> it = rr.keys(); it.hasNext(); ) { String k = it.next(); c2.rerolls.put(Integer.parseInt(k), (float) rr.optDouble(k)); }
        c2.carousel = itemPs(o.optJSONArray("carousel"));
        JSONArray ts = o.optJSONArray("traitStats");
        c2.traitStats = new TraitStat[ts == null ? 0 : ts.length()];
        for (int j = 0; j < c2.traitStats.length; j++) {
            JSONObject f = ts.getJSONObject(j); TraitStat s = new TraitStat(); s.trait = f.optString("t");
            JSONArray lv = f.optJSONArray("lv"); int m = lv == null ? 0 : lv.length();
            s.lv = new int[m]; s.n = new int[m]; s.avg = new float[m];
            for (int q = 0; q < m; q++) { JSONObject l = lv.getJSONObject(q); s.lv[q] = l.optInt("l"); s.n[q] = l.optInt("n"); s.avg[q] = (float) l.optDouble("avg"); }
            c2.traitStats[j] = s;
        }
        JSONArray co = o.optJSONArray("counters");
        int cn = co == null ? 0 : co.length();
        c2.counterId = new String[cn]; c2.counterD = new float[cn];
        for (int j = 0; j < cn; j++) { JSONObject f = co.getJSONObject(j); c2.counterId[j] = f.optString("id"); c2.counterD[j] = (float) f.optDouble("d"); }
        c2.alts = stats(o.optJSONArray("alts"));
        JSONArray rsd = o.optJSONArray("rs");
        int rsn = rsd == null ? 0 : rsd.length();
        c2.rsRank = new String[rsn]; c2.rsN = new int[rsn]; c2.rsAvg = new float[rsn]; c2.rsPick = new float[rsn];
        for (int j = 0; j < rsn; j++) { JSONArray x = rsd.getJSONArray(j); c2.rsRank[j] = x.optString(0); c2.rsN[j] = x.optInt(1); c2.rsAvg[j] = (float) x.optDouble(2); c2.rsPick[j] = (float) x.optDouble(3); }
    }

    /**
     * 나눈 본 파일이면 조합 상세(comps_detail.json)를 읽어 조합마다 채움 — 조합 상세를 처음 열 때 한 번, 백그라운드 스레드에서 부름.
     * 본 파일과 날짜+시각이 다르거나 못 읽으면 상세 칸은 빈 채로 두고 detailError 에 안내 (다음에 데이터를 다시 읽을 때 또 해 봄)
     */
    void loadDetail(Context c) {
        synchronized (detailLock) {
            if (detailReady()) return;
            try {
                InputStream in = fromDownloaded ? new java.io.FileInputStream(Updater.detailFile(c)) : c.getAssets().open(Updater.DETAIL);
                JSONObject root = new JSONObject(readText(in, 1 << 20));
                JSONObject m = root.getJSONObject("meta");
                // date·time 은 기간 파일을 덧씌웠어도 기본 파일과 같음 (overlayPeriod 가 같을 때만 덧씌움)
                if (!date.equals(m.optString("date")) || !time.equals(m.optString("time"))) throw new Exception("조합 상세 날짜 불일치");
                JSONObject dc = root.getJSONObject("comps");
                for (Comp x : comps) {
                    JSONObject o = dc.optJSONObject(x.id);
                    if (o == null) continue;
                    readDetail(x, o);
                    dc.remove(x.id); // 다 옮긴 것은 바로 놓아 줌
                }
                detailError = null;
            } catch (Throwable e) {
                android.util.Log.w("FWData", "detail fail " + e);
                detailError = e instanceof OutOfMemoryError ? "메모리가 모자라 조합 상세를 읽지 못했습니다" : "조합 상세 자료를 읽지 못했습니다";
            }
            detailDone = true;
        }
    }

    /** 스트림을 끝까지 읽어 글자로 (닫음). bo.toString: 바이트를 한 번 더 복사(toByteArray)하지 않고 바로 글자로 바꿈 */
    private static String readText(InputStream in, int size) throws java.io.IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(size);
        byte[] buf = new byte[1 << 16];
        int n;
        try { while ((n = in.read(buf)) > 0) bo.write(buf, 0, n); } finally { in.close(); }
        return bo.toString("UTF-8");
    }

    /**
     * 기간별 파일(data-<N>d.json)을 기본 data.json(root) 위에 덧씌움: meta(판 수·기간)·사전에 없는 이름·조합 요약 숫자·아이템 티어·콜라보.
     * 조합 상세·유닛 정보·증강 티어·보상표·정보 탭은 기본 것을 그대로 씀. 날짜+시각이 기본과 같을 때만, 성공하면 true
     */
    private static boolean overlayPeriod(Context c, JSONObject root, int days) {
        java.io.File f = Updater.periodDataFile(c, days);
        if (!f.exists()) return false;
        try (InputStream in = new java.io.FileInputStream(f)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream(1 << 18);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            JSONObject ov = new JSONObject(bo.toString("UTF-8"));
            JSONObject bm = root.getJSONObject("meta"), om = ov.getJSONObject("meta");
            if (!bm.optString("date").equals(om.optString("date")) || !bm.optString("time").equals(om.optString("time"))) return false;
            root.put("meta", om);
            for (String k : new String[]{"units", "traits", "items", "augs"}) {
                JSONObject b = root.optJSONObject(k), o = ov.optJSONObject(k);
                if (b == null || o == null) continue;
                for (Iterator<String> it = o.keys(); it.hasNext(); ) { String key = it.next(); if (!b.has(key)) b.put(key, o.get(key)); }
            }
            Map<String, JSONObject> oc = new HashMap<>();
            JSONArray ocs = ov.optJSONArray("comps");
            for (int i = 0; ocs != null && i < ocs.length(); i++) { JSONObject x = ocs.getJSONObject(i); oc.put(x.optString("id"), x); }
            JSONArray cs = root.getJSONArray("comps");
            for (int i = 0; i < cs.length(); i++) {
                JSONObject b = cs.getJSONObject(i), x = oc.get(b.optString("id"));
                if (x == null) continue;
                for (String k : new String[]{"tier", "avg", "pick", "win", "top4", "n", "rk"}) if (x.has(k)) b.put(k, x.get(k));
            }
            if (ov.has("itemTier")) root.put("itemTier", ov.get("itemTier"));
            if (ov.has("collab")) root.put("collab", ov.get("collab"));
            return true;
        } catch (Exception e) { return false; }
    }

    /** 랭크별 통계 파일(ranks.json)을 읽음. 내려받은 데이터를 쓰면 내려받은 것, 아니면 앱에 든 것. 날짜가 다르면 쓰지 않음 */
    private void loadRanks(Context c) {
        try {
            InputStream in;
            if (days != baseDays) {
                // 기간별 파일을 덧씌운 경우: 그 기간의 랭크별 통계 (날짜+시각이 같을 때만, 아래에서 확인)
                java.io.File f = Updater.periodRanksFile(c, days);
                if (!f.exists()) return;
                in = new java.io.FileInputStream(f);
            } else if (Updater.useDownloaded(c)) {
                java.io.File f = Updater.ranksFile(c);
                if (!f.exists()) return;
                in = new java.io.FileInputStream(f);
            } else {
                try { in = c.getAssets().open("ranks.json"); } catch (java.io.IOException e) { return; }
            }
            ByteArrayOutputStream bo = new ByteArrayOutputStream(1 << 18);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            JSONObject root = new JSONObject(bo.toString("UTF-8"));
            if (!date.equals(root.optString("date"))) return;
            if (root.has("time") && !time.equals(root.optString("time"))) return;
            JSONObject rs = root.optJSONObject("ranks");
            if (rs == null) return;
            LinkedHashMap<String, RankPart> out = new LinkedHashMap<>();
            for (String t : TIERS) {
                JSONObject o = rs.optJSONObject(t);
                if (o == null) continue;
                RankPart p = new RankPart();
                p.g = o.optLong("g"); p.gi = o.optLong("gi");
                readCounts(o.optJSONObject("c"), p.comps);
                readCounts(o.optJSONObject("i"), p.items);
                readCounts(o.optJSONObject("u"), p.units);
                p.feat = o.optJSONObject("f");
                if (p.g > 0) out.put(t, p);
            }
            if (!out.isEmpty()) rankParts = out;
        } catch (Exception e) { rankParts = null; } // 읽지 못하면 예전 방식(티어 하나)으로
    }

    private static void readCounts(JSONObject o, Map<String, int[]> to) {
        if (o == null) return;
        for (Iterator<String> it = o.keys(); it.hasNext(); ) { String k = it.next(); to.put(k, ints(o.optJSONArray(k))); }
    }

    String[] traitList = new String[0];
    /** 조합 선택지(options)의 유닛 번호 → 이름표 (uL) */
    String[] unitList = new String[0];

    private static Stat[] stats(JSONArray a) {
        Stat[] r = new Stat[a == null ? 0 : a.length()];
        for (int j = 0; j < r.length; j++) { JSONObject f = a.optJSONObject(j); Stat s = new Stat(); s.api = f.optString("u"); s.p = (float) f.optDouble("p"); s.avg = (float) f.optDouble("avg"); r[j] = s; }
        return r;
    }

    /** 옵션의 특성 번호를 (특성, 단계)로 풀어 "5 비치 팝, 4 전쟁기계" 형태로 만듭니다. */
    String optTraits(Opt o) {
        List<int[]> lst = new ArrayList<>();
        for (int v : o.t) {
            int ti = v / 10, lv = v % 10;
            if (ti >= traitList.length) continue;
            Trait t = traits.get(traitList[ti]);
            if (t == null || lv < 1 || lv > t.bp.length) continue;
            if (t.bp[lv - 1] <= 1) continue; // 고유 특성(1명) 제외
            lst.add(new int[]{ti, lv, t.st[lv - 1], t.bp[lv - 1]});
        }
        Collections.sort(lst, (a, b) -> b[2] != a[2] ? b[2] - a[2] : b[3] - a[3]);
        StringBuilder sb = new StringBuilder();
        for (int[] x : lst) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(x[3]).append(' ').append(traits.get(traitList[x[0]]).name);
        }
        return sb.toString();
    }

    // ---- 유물·찬란한 아이템 구분 (12-30 사용자) ----
    // 아이템 티어 자료의 종류(c: artifact·radiant)를 먼저 보고, 티어에 없는 아이템은 자료 이름으로:
    // 유물 = 이름에 「Artifact」(DA_Artifact_* · DA_Item_Artifact_*), 찬란 = 「Radiant」(Widgets.isRadiant 와 같은 기준)
    private Map<String, String> catByItem;

    /** "artifact" · "radiant" · 그 밖은 null */
    String specialKind(String api) {
        if (api == null) return null;
        if (catByItem == null) {
            Map<String, String> m = new HashMap<>();
            for (ItemTier t : itemTiers) if (t.item != null && t.cat != null) m.put(t.item, t.cat);
            catByItem = m;
        }
        String c = catByItem.get(api);
        if ("artifact".equals(c) || "radiant".equals(c)) return c;
        if (api.contains("Artifact")) return "artifact";
        if (api.toLowerCase(java.util.Locale.ROOT).contains("radiant")) return "radiant";
        return null;
    }

    boolean hasSpecial(String[] items) { if (items != null) for (String i : items) if (specialKind(i) != null) return true; return false; }

    // ---- 「신규」 조합 (12-30 사용자) ----
    // 판단 기준: 날짜별 추세(trDay, 출처 집계 · 최근 약 7일)에서
    //  ① 추세 창이 이번 패치 시작일보다 앞에서 시작하고 (= 패치 전 날짜가 창 안에 있어 「전에는 없었다」를 알 수 있음)
    //  ② 이 조합의 첫 날짜가 창의 첫 날보다 늦고 ③ 그 첫 날짜가 이번 패치 시작일 이후면 「신규」.
    // 이번 패치 시작일 = 패치 노트 목록(hist)에서 지금 패치와 같은 큰 번호(예 19.2b → 19.2)인 것 중 가장 이른 날짜.
    // 창이 패치 시작일을 넘어가면(패치 후 약 일주일) 배지는 저절로 사라짐. 판이 덜 쌓여 앞 날짜가 빠진 작은 조합이 섞일 수 있음.
    private Boolean newReady; private String trFirst, patchStartMd;

    boolean isNewComp(Comp c) {
        if (newReady == null) {
            String first = null;
            for (Comp x : comps) if (x.trDay.length > 0 && (first == null || mdCmp(x.trDay[0], first) < 0)) first = x.trDay[0];
            String ps = null;
            if (patchNotes != null && !patchNotes.patch.isEmpty()) {
                String base = patchNotes.patch.replaceAll("[a-zA-Z]+$", "");
                for (PatchRef r : patchNotes.hist)
                    if (r.d.length() >= 10 && r.p.replaceAll("[a-zA-Z]+$", "").equals(base) && (ps == null || r.d.compareTo(ps) < 0)) ps = r.d;
            }
            trFirst = first; patchStartMd = ps == null ? null : ps.substring(5);
            newReady = Boolean.TRUE;
        }
        if (trFirst == null || patchStartMd == null || c.trDay.length == 0) return false;
        if (mdCmp(trFirst, patchStartMd) >= 0) return false;
        String f = c.trDay[0];
        return mdCmp(f, trFirst) > 0 && mdCmp(f, patchStartMd) >= 0;
    }

    /** "MM-dd" 끼리 비교 (12월 → 1월 넘어가는 것은 반년 넘게 차이 나면 해를 넘긴 것으로 봄) */
    private static int mdCmp(String a, String b) {
        int x = md(a), y = md(b);
        if (x < 0 || y < 0) return 0;
        int d = x - y;
        if (d > 6 * 32) d -= 12 * 32; else if (d < -6 * 32) d += 12 * 32;
        return d;
    }

    private static int md(String s) {
        try { return Integer.parseInt(s.substring(0, 2)) * 32 + Integer.parseInt(s.substring(3, 5)); } catch (Exception e) { return -1; }
    }

    private void index(Comp c, String[] tL) {
        StringBuilder sb = new StringBuilder(c.name);
        for (String u : c.units) { c.sUnits.add(u); Unit x = units.get(u); if (x != null) sb.append(' ').append(x.name); }
        // 아이템 기록(builds)에는 그 조합에서 가끔 쓰인 유닛까지 있어 검색에 넣지 않음 (아리 검색에 아리 없는 조합이 걸리던 문제)
        for (Map.Entry<String, Build[]> e : c.builds.entrySet()) if (c.sUnits.contains(e.getKey())) for (Build b : e.getValue()) c.sItems.addAll(Arrays.asList(b.items)); // 아이템도 핵심 유닛 것만
        for (ItemP p : c.topItems) c.sItems.add(p.item);
        c.sItems.addAll(Arrays.asList(c.emblems));
        for (String t : c.traitApi) { c.sTraits.add(t); Trait x = traits.get(t); if (x != null) sb.append(' ').append(x.name); }
        c.sText = sb.toString();
    }
}
