package com.freeworld.tft;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 저장되는 설정 + 패널을 닫았다 열어도 유지되는 화면 상태 */
final class Prefs {
    private static SharedPreferences sp;

    // 설정
    static boolean dark = true;
    static boolean gray = false;
    static int accent = 0;                // 강조색 0 파랑(기본) ~ (Ui.ACCENTS) — 12-23
    static int theme = 0;                 // 테마 0 다크 ~ 3 회색 ~ 6 화이트 (Ui.THEMES). dark·gray 는 이 값에서 정함 (12-23)
    static boolean saver = false;         // 절전 모드: 새 판 확인은 패널 열 때만, 자동 설치는 충전 중에만 (12-22)          // 회색(중간) 테마: dark 가 true 일 때만 의미 (밝은 글자 + 회색 바탕) — 12-22
    static int opacity = 100;    // 패널 불투명도 %
    static boolean keepOpen = false; // 게임(패널 바깥)을 눌러도 패널을 닫지 않음 (폴더블 등 넓은 화면용)
    static int panelSize = 1;    // 0 소, 1 중, 2 대
    static int bubbleSize = 2;   // 0 아주 작게, 1 소, 2 중, 3 대
    static boolean situ = true;  // 상황별 조합 표시
    static int uiScale = 0;      // 0 보통, 1 크게, 2 아주 크게
    static int bubbleX = -1, bubbleY = -1;
    static final LinkedHashSet<String> pins = new LinkedHashSet<>();
    static final List<String> recent = new ArrayList<>(); // "k|api" 형식

    // 화면 상태 (메모리에만)
    static final class Chip {
        final String kind, api, label; // kind: 유닛/특성/아이템/사용자 지정
        Chip(String k, String a, String l) { kind = k; api = a; label = l; }
        String key() { return kind + "|" + api; }
        @Override public boolean equals(Object o) { return o instanceof Chip && ((Chip) o).key().equals(key()); }
        @Override public int hashCode() { return key().hashCode(); }
    }
    static String screen = "list";        // list / detail / settings
    static String compId = null;
    static String tab = "options";        // options / items / traits / pro / counters
    static String embPick = null;         // 사용자 지정: 고른 +1 특성
    static String mode = "meta";          // meta / units / items / augs / 시즌 기능(collab, rewards)
    static String itemCat = "all";        // 아이템 티어: 종류
    static String augRarity = "all", augRound = "all", augTag = "all";
    static String tierQuery = "";
    static final Set<String> collabPick = new LinkedHashSet<>(); // 콜라보: 고른 챔피언
    static String unitPick = null;        // 유닛 상세
    static String rewardTab = "";         // 보상표: 고른 표 id (빈 값 = 첫 표)
    static String rewardSide = "season";  // 보상표: 시즌 보상표 / 증강 보상표 (augment)
    static int rewardCost = 0;            // 보상표 「해금 조건」: 고른 코스트 (0 = 처음 코스트)
    static String infoTab = "";           // 정보 탭: 고른 묶음 (빈 값 = 첫 묶음)
    static int unitCost = 0;              // 유닛 목록 가격 필터 (0 = 전체)
    static String banner = null;          // 방금 새 데이터를 받았을 때 목록 위에 한 번 보여줄 문구         // 아이템/증강 이름 검색
    static int collabIdx = -1;            // 콜라보 상세
    static int collabLv = -1;
    static String level = "early";        // early / 7 / 8 / 9 / 10 / custom
    static int customLv = 8;
    static final Set<String> customPick = new LinkedHashSet<>();
    static int boardPick = -1;            // 선택한 줄 (보드 표시용)
    static final List<Chip> chips = new ArrayList<>();
    static String filter = "all";         // all / reroll / fast / pinned
    static String sort = "avg";           // avg / top4 / win / pick
    static String rank = "";              // 통계 티어 ("" = 기본) — 랭크별 통계가 없는 데이터일 때
    static final LinkedHashSet<String> rankSel = new LinkedHashSet<>(); // 고른 랭크들 (비면 기본: 에메랄드~챌린저)
    static int period = 3;                // 통계 기간(일): 3 = 기본(data.json), 1·7 = 기간별 파일을 받아 덧씌움
    static int listPos = 0, listTop = 0;

    static void load(Context c) {
        sp = c.getSharedPreferences("fw", Context.MODE_PRIVATE);
        dark = sp.getBoolean("dark", true);
        gray = sp.getBoolean("gray", false);
        theme = sp.getInt("theme", !dark ? 6 : gray ? 3 : 0); // 옛 설정(dark·gray)에서 이어받음
        dark = theme <= 4; gray = theme == 3;
        accent = sp.getInt("accent", 0);
        saver = sp.getBoolean("saver", false);
        opacity = sp.getInt("opacity", 100);
        keepOpen = sp.getBoolean("keepOpen", false);
        panelSize = sp.getInt("panelSize", 1);
        bubbleSize = sp.contains("bubbleSize2") ? sp.getInt("bubbleSize2", 2) : sp.getInt("bubbleSize", 1) + 1; // 예전 3칸 값은 한 칸 밀어 읽음
        situ = sp.getBoolean("situ", true);
        uiScale = sp.getInt("uiScale2", 0);
        rank = sp.getString("rank", "");
        rankSel.clear();
        String rs = sp.getString("rankSel", "");
        if (!rs.isEmpty()) rankSel.addAll(Arrays.asList(rs.split(",")));
        period = sp.getInt("period", 3);
        bubbleX = sp.getInt("bfx", -1);   // 화면 비율 ×10000
        bubbleY = sp.getInt("bfy", -1);
        pins.clear();
        String p = sp.getString("pins", "");
        if (!p.isEmpty()) pins.addAll(Arrays.asList(p.split(",")));
        recent.clear();
        String r = sp.getString("recent", "");
        if (!r.isEmpty()) recent.addAll(Arrays.asList(r.split("\n")));
        String last = sp.getString("lastComp", null);
        if (last != null && pins.contains(last)) { screen = "detail"; compId = last; }
    }

    static void save() {
        if (sp == null) return;
        sp.edit()
                .putBoolean("dark", dark).putBoolean("gray", gray).putInt("theme", theme).putInt("accent", accent).putBoolean("saver", saver).putInt("opacity", opacity).putBoolean("keepOpen", keepOpen).putInt("panelSize", panelSize)
                .putInt("bubbleSize2", bubbleSize).putBoolean("situ", situ).putInt("uiScale2", uiScale).putString("rank", rank)
                .putString("rankSel", String.join(",", rankSel)).putInt("period", period)
                .putInt("bfx", bubbleX).putInt("bfy", bubbleY)
                .putString("pins", String.join(",", pins))
                .putString("recent", String.join("\n", recent))
                .putString("lastComp", "detail".equals(screen) ? compId : null)
                .apply();
    }

    /**
     * 데이터의 세트가 지난번에 본 세트와 다르면: 지난 세트의 고정 조합·최근 검색은 세트 번호를 붙여 보관(pins_s19 등)하고
     * 새 세트는 빈 채로 시작 (그 세트 보관본이 있으면 되살림). 검색 칩도 비움. 「세트 N 시작」 띠를 한 번 보이게 표시.
     * 처음 보는 데이터(본 세트 기록 없음)면 기록만 함. 바뀌었으면 true
     */
    static boolean seasonCheck(int set) {
        if (sp == null || set <= 0) return false;
        int seen = sp.getInt("seasonSeen", 0);
        if (seen == set) return false;
        SharedPreferences.Editor e = sp.edit().putInt("seasonSeen", set);
        if (seen <= 0) { e.apply(); return false; }
        e.putString("pins_s" + seen, String.join(",", pins)).putString("recent_s" + seen, String.join("\n", recent));
        pins.clear(); recent.clear(); chips.clear();
        String p = sp.getString("pins_s" + set, ""), r = sp.getString("recent_s" + set, "");
        if (!p.isEmpty()) pins.addAll(Arrays.asList(p.split(",")));
        if (!r.isEmpty()) recent.addAll(Arrays.asList(r.split("\n")));
        e.remove("pins_s" + set).remove("recent_s" + set).putInt("seasonNote", set).apply();
        if ("detail".equals(screen)) screen = "list";
        compId = null;
        save();
        return true;
    }

    /** 「세트 N 시작」 띠를 보일 세트 (0 = 없음) */
    static int seasonNote() { return sp == null ? 0 : sp.getInt("seasonNote", 0); }

    static void clearSeasonNote() { if (sp != null) sp.edit().remove("seasonNote").apply(); }

    static void addRecent(Chip c) {
        String k = c.kind + "|" + c.api + "|" + c.label;
        recent.remove(k);
        recent.add(0, k);
        while (recent.size() > 8) recent.remove(recent.size() - 1);
        save();
    }

    static boolean togglePin(String id) {
        boolean on;
        if (pins.contains(id)) { pins.remove(id); on = false; } else { pins.add(id); on = true; }
        save();
        return on;
    }
}
