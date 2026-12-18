// 세트 19 전용 기능·이름 — collect.mjs 가 config.mjs 의 features 에 적힌 것만 불러 씀
// 기능마다:
//  - fetch(ctx): 원본 통계 받기 (실패하면 null)
//  - build(raw, ctx): data.json 에 넣을 모양으로 정리 (raw 가 null 이어도 빈 값을 돌려줌)
//  - rank(선택): 랭크별 통계(ranks.json)에 넣을 것. { fetch(ctx), pack(raw, ctx) } — 앱이 고른 랭크끼리 더해 씀
// ctx: { getJson, STAT, statQuery, set, unitBy, itemBy, traitBy, canonT, U, I, usedTraits, r2, r3 }
import fs from "node:fs";

const tierOf = (avg) => (avg < 4.25 ? "S" : avg < 4.5 ? "A" : avg < 4.75 ? "B" : avg < 5 ? "C" : "D");

// 라이엇 한국어 데이터에 영어로 남은 이번 시즌 특성 이름
export const koNames = { "HEARTSTEEL": "하트스틸", "True Damage": "트루 데미지", "Ionic Spark": "이온 스파크" };

// 추천 아이템에서 뺄 것: 도적의 장갑은 아이템 없는 유닛에게 주는 아이템이라 추천으로 보이면 헷갈림
export const notRecommended = ["DA_ThiefsGloves", "DA_ThiefsGlovesRadiant"];

/** 콜라보 묶음을 가리키는 키 (유닛 이름을 정렬해 이음) — 앱도 같은 방법으로 찾음 */
const collabKey = (units) => [...units].sort().join("|");

export const features = {
  // ---------- 콜라보 바리에이션 ----------
  collab: {
    fetch: ({ getJson, STAT, statQuery }) => getJson(`${STAT}/collab?${statQuery}`).catch(() => null),
    build(collab, { unitBy, U, usedTraits, r2, r3 }) {
      const out = [];
      for (const g of collab?.groups || []) {
        if (!g.active || !g.active.count) continue;
        const avg = g.active.avg;
        out.push({
          u: (g.units || []).filter((u) => unitBy[u]).map(U),
          tier: tierOf(avg),
          avg: r2(avg), f: r3(g.active.frequency), n: g.active.count,
          bp: (g.breakpoints || []).map((b) => ({ m: b.min_units, avg: r2(b.avg), f: r3(b.frequency), top4: r3(b.count ? b.top_4s / b.count : 0), win: r3(b.count ? b.wins / b.count : 0) })),
          play: (g.units_played || []).filter((u) => unitBy[u.unit]).slice(0, 12).map((u) => ({ u: U(u.unit), c: u.collab ? 1 : 0, f: r2(u.frequency), avg: r2(u.avg) })),
          lv: (g.levels || []).filter((l) => l.level >= 5 && l.count >= 30).map((l) => ({
            l: l.level, n: l.count, avg: r2(l.avg),
            b: (l.typical_board || []).filter((x) => unitBy[x.unit]).map((x) => ({ u: U(x.unit), f: r2(x.frequency) })),
          })),
        });
      }
      out.sort((a, b) => a.avg - b.avg);
      if (collab) usedTraits.add("DA_Collab19"); // 콜라보 특성 아이콘을 받게 함
      return out;
    },
    // 랭크별: 묶음마다 [묶음이 있던 판, 활성 판, 활성 등수 합, [단계별 [판, 등수 합, 1등, 순방]...]] — 앱이 더해서 평균을 냄
    rank: {
      fetch: ({ getJson, STAT, statQuery }) => getJson(`${STAT}/collab?${statQuery}`),
      pack(collab, { unitBy }) {
        const out = {};
        for (const g of collab?.groups || []) {
          if (!g.active) continue;
          const u = (g.units || []).filter((x) => unitBy[x]);
          out[collabKey(u)] = [g.count || 0, g.active.count || 0, Math.round((g.active.avg || 0) * (g.active.count || 0)),
            (g.breakpoints || []).map((b) => [b.count || 0, Math.round((b.avg || 0) * (b.count || 0)), b.wins || 0, b.top_4s || 0])];
        }
        return out;
      },
    },
  },

  // ---------- 보상표 (특성·기물별 무작위 보상) ----------
  // 원본 통계가 아니라 손으로 관리하는 표: tools/season/set19-rewards.json
  rewards: {
    fetch: async () => JSON.parse(fs.readFileSync(new URL("./set19-rewards.json", import.meta.url), "utf8")),
    build(rw, { set, itemBy, unitBy, traitBy, canonT, I, U, usedTraits }) {
      if (!rw?.tables) return null;
      // 아이디를 게임 데이터와 맞춰 보고, 쓰인 아이콘을 받게 표시
      const miss = new Set();
      const ref = (o) => {
        if (o.i) { if (itemBy[o.i]) I(o.i); else miss.add("아이템 " + o.i); }
        if (o.u) { if (unitBy[o.u]) U(o.u); else miss.add("유닛 " + o.u); }
        for (const u of o.of || []) { if (unitBy[u]) U(u); else miss.add("유닛 " + u); }
      };
      for (const t of rw.tables) {
        if (t.icon?.t) { if (traitBy[t.icon.t]) usedTraits.add(canonT(t.icon.t)); else miss.add("특성 " + t.icon.t); }
        if (t.icon?.u) ref({ u: t.icon.u });
        for (const g of t.groups) for (const tier of g.tiers) {
          for (const u of tier.cu || []) ref({ u });
          for (const row of tier.rows) for (const o of row.r) ref(o);
        }
      }
      if (miss.size) console.log("  ⚠ 보상표에서 게임 데이터에 없는 아이디: " + [...miss].join(", "));
      if (rw.set && rw.set !== set) { console.log(`  ⚠ 보상표는 ${rw.set} 기준인데 지금 시즌은 ${set} – 보상표를 새로 고쳐야 합니다 (앱에는 넣지 않음)`); return null; }
      return { updated: rw.updated, tables: rw.tables };
    },
  },
};
