// 세트 19 전용 기능 — collect.mjs 가 config.mjs 의 features 에 적힌 것만 불러 씀
// 기능마다:
//  - fetch(ctx): 원본 통계 받기 (실패하면 null)
//  - build(raw, ctx): data.json 에 넣을 모양으로 정리 (raw 가 null 이어도 빈 값을 돌려줌)
// ctx: { getJson, STAT, statQuery, unitBy, U, usedTraits, r2, r3 }

const tierOf = (avg) => (avg < 4.25 ? "S" : avg < 4.5 ? "A" : avg < 4.75 ? "B" : avg < 5 ? "C" : "D");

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
  },
};
