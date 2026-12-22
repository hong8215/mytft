// 시즌 기능: 보상표 (특성·챔피언·조우자·증강별 무작위 보상, 앱 탭 id "rewards")
// lolchess.gg 보상표(/rewards/set<번호> 메뉴의 모든 페이지)를 우선 받고, 받기·점검에 실패한 페이지는
// 손으로 관리하는 tools/season/set<번호>-rewards.json 의 같은 표로 대신 (그 파일이 있을 때만)
// 세트 파일에서 rewards({ handSlug, exceptions }) 로 등록 — 세트 번호는 ctx.setNo 로 받음
import fs from "node:fs";
import { fetchRewards, convertRewards } from "../../lolchess.mjs";
import { idCheck } from "../registry.mjs";

/**
 * opt.handSlug: 손 json 표 id → lolchess 페이지 이름 (lolchess 쪽이 빠졌을 때 대신 쓰는 짝)
 * opt.exceptions: 「확률」 칸 합이 원래 100% 가 아닌 표가 있는 페이지 (확률 합 점검만 건너뜀)
 */
export default function rewards(opt = {}) {
  const HAND_SLUG = opt.handSlug || {};
  const REWARD_EXCEPTIONS = opt.exceptions || {};
  return {
    id: "rewards",
    name: "보상표",
    fetch: async ({ setNo }) => {
      const f = new URL(`../set${setNo}-rewards.json`, import.meta.url);
      const hand = fs.existsSync(f) ? JSON.parse(fs.readFileSync(f, "utf8")) : null;
      let lc = null;
      try { lc = await fetchRewards(setNo); } catch (e) { console.log(`  ⚠ 보상표: lolchess 받기 실패${hand ? " – 손 json 으로 대신" : ""}:`, e.message); }
      return { hand, lc };
    },
    build(raw, ctx) {
      const { set, itemBy, unitBy, traitBy, canonT, I, U, usedTraits } = ctx;
      const rw = raw?.hand;
      // 손 json 표: 아이디를 게임 데이터와 맞춰 보고, 쓰인 아이콘을 받게 표시
      let handTables = null;
      if (rw?.tables) {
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
        if (miss.size) console.log("  ⚠ 보상표(손 json)에서 게임 데이터에 없는 아이디: " + [...miss].join(", "));
        if (rw.set && rw.set !== set) console.log(`  ⚠ 손 json 보상표는 ${rw.set} 기준인데 지금 시즌은 ${set} – 대신 쓰지 않음`);
        else handTables = rw.tables;
      }
      if (!raw?.lc) return handTables ? { updated: rw.updated, tables: handTables } : null;
      const conv = convertRewards(raw.lc, { ...ctx, exceptions: REWARD_EXCEPTIONS });
      // 빠진 페이지 중 손 json 에 같은 표가 있으면 그것으로 대신 (메뉴 자리 그대로)
      const have = new Set(conv.pages.map((p) => p.id));
      const pages = [];
      for (const g of raw.lc.menu) for (const it of g.items) {
        const p = conv.pages.find((x) => x.id === it.slug);
        if (p) { if (!pages.includes(p)) pages.push(p); continue; }
        const ht = (handTables || []).find((t) => HAND_SLUG[t.id] === it.slug);
        if (ht && !have.has(it.slug)) { pages.push({ id: it.slug, name: it.name, side: g.side, grp: g.group, hand: ht }); have.add(it.slug); conv.problems.push(`${it.name}: 손 json 표로 대신`); }
      }
      console.log(`  보상표: lolchess ${conv.pages.length}개 페이지${conv.problems.length ? " · 문제 " + conv.problems.length + "건" : ""}`);
      for (const p of conv.problems) console.log("    - " + p);
      return { updated: rw?.updated || "", src: "lolchess", pages, check: conv.stats };
    },
    /**
     * 이 세트에서도 쓸 수 있나 (세트 파일 없이 이어 쓸 때만 부름): lolchess 가 이번 세트 보상표를 내놓았고(페이지마다 시즌 확인은 받을 때 함)
     * 점검을 통과한 페이지가 메뉴의 절반 이상, 보상 칸의 챔피언·아이템 아이디가 대부분 이번 세트 사전에 있음
     */
    check(out, raw, ctx) {
      if (!out?.pages?.length) return { ok: false, why: "이번 세트 보상표 페이지가 없음" };
      const menuN = (raw?.lc?.menu || []).reduce((a, g) => a + g.items.length, 0);
      if (menuN && out.pages.length < menuN / 2) return { ok: false, why: `점검을 통과한 페이지가 ${out.pages.length}/${menuN} 뿐` };
      return idCheck(out.pages, ctx);
    },
  };
}
