// 시즌 기능: 콜라보 바리에이션 (앱 탭 id "collab")
// 원본 사이트 통계의 collab 묶음을 정리. 세트 번호는 ctx.setNo 로 받아 씀 (세트에 묶인 이름을 코드에 박지 않음)
import { idCheck } from "../registry.mjs";

const tierOf = (avg) => (avg < 4.25 ? "S" : avg < 4.5 ? "A" : avg < 4.75 ? "B" : avg < 5 ? "C" : "D");

/** 콜라보 묶음을 가리키는 키 (유닛 이름을 정렬해 이음) — 앱도 같은 방법으로 찾음 */
const collabKey = (units) => [...units].sort().join("|");

export default {
  id: "collab",
  name: "콜라보",
  fetch: ({ getJson, STAT, statQuery }) => getJson(`${STAT}/collab?${statQuery}`).catch(() => null),
  build(collab, { unitBy, U, usedTraits, r2, r3, setNo }) {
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
    if (collab) usedTraits.add(`DA_Collab${setNo}`); // 콜라보 특성 아이콘을 받게 함
    return out;
  },
  /**
   * 이 세트에서도 쓸 수 있나 (세트 파일 없이 이어 쓸 때만 부름): 묶음이 있고, 묶음마다 이번 세트 유닛이 2명 이상,
   * 원본 묶음의 유닛 아이디가 대부분(90%) 이번 세트 사전에 있음
   */
  check(out, raw, ctx) {
    if (!Array.isArray(out) || !out.length) return { ok: false, why: "묶음이 없음" };
    if (out.some((g) => g.u.length < 2)) return { ok: false, why: "유닛이 2명 미만인 묶음이 있음 (지난 세트 유닛)" };
    return idCheck((raw?.groups || []).flatMap((g) => g.units || []), ctx);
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
};
