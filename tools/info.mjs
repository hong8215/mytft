// 「정보」 탭 자료 수집: 상점 확률·기물 개수·경험치·골드·증강 등급 분포·증강별 라운드 성적
// 결과는 data.json 의 info 칸. 항목마다 따로 받아, 실패하거나 이번 시즌 것이 아니면 그 항목만 빠짐
//  - 통계 사이트의 세트별 표 파일(lookups/latest_TFTSet<번호>_tables.json): 상점 확률·경험치·기물 개수 (게임 파일에서 뽑은 값)
//  - lolchess.gg 안내 페이지: 상점 확률·경험치(대조·대신), 라운드 골드·이자·연승/연패 골드, 증강 등급 확률(라운드별 갈래)
//  - 통계 사이트 탐색기의 증강 라운드별 통계: 증강 이름이 들어 있을 때만 (세트 19 경기 자료에는 증강이 비어 있어 지금은 빠짐)
import { lcPage, isSeason, parseTable, text } from "./lolchess.mjs";

const COSTS = ["One", "Two", "Three", "Four", "Five"];
const r3 = (x) => Math.round(x * 1000) / 1000;
/** 게임 곡선(계단식): 키 이하 중 가장 큰 키의 값 */
const step = (pts, x) => { let v = 0; for (const [k, y] of pts) if (k <= x) v = y; return v; };
const pct = (s) => { const m = String(s).match(/([\d.]+)\s*%/); return m ? +m[1] / 100 : null; };
const num = (s) => { const m = String(s).match(/[+-]?\d+/); return m ? +m[0] : 0; };

/** lolchess 상점 확률 표 → [[레벨, 1~5코스트 확률]...] */
function lcShop(html) {
  const tb = parseTable((html.match(/<table\b[\s\S]*?<\/table>/) || [""])[0]);
  const out = [];
  for (const r of tb.rows) {
    const lv = num(text(r[0]?.html || ""));
    const odds = r.slice(1, 6).map((c) => pct(text(c?.html || "")));
    if (lv && odds.length === 5 && odds.every((x) => x != null)) out.push([lv, odds]);
  }
  const copies = tb.head.slice(1, 6).map((h) => +(h.match(/최대\s*(\d+)/) || [])[1] || 0);
  return { odds: out, copies };
}

/** lolchess 경험치·골드 페이지 → { xp: [[목표 레벨, 경험치]...], round, interest, streak } */
function lcExp(html) {
  const out = { xp: [], round: [], interest: [], streak: [] };
  for (const t of html.match(/<table\b[\s\S]*?<\/table>/g) || []) {
    const tb = parseTable(t);
    const head = tb.head.join("|");
    const rows = tb.rows.map((r) => r.map((c) => (c ? text(c.html) : "")));
    if (/Lv\.\d/.test(head) || rows.some((r) => /^→\s*Lv\./.test(r[0]))) {
      for (const r of rows) { const m = r[0].match(/^→\s*Lv\.(\d+)/); if (m && /\d/.test(r[1] || "")) out.xp.push([+m[1], num(r[1])]); }
    } else if (/라운드/.test(head) && /골드/.test(head)) out.round = rows.filter((r) => r[0]).map((r) => [r[0], /\d/.test(r[1]) ? num(r[1]) : 0]);
    else if (/이자/.test(head)) out.interest = rows.filter((r) => r[0]).map((r) => [r[0], /\d/.test(r[1]) ? num(r[1]) : 0]);
    else if (/연승|연패/.test(head)) out.streak = rows.filter((r) => r[0]).map((r) => [r[0].replace(/\s*연승\/연패\+?|\s*승\/패/g, (x) => (x.includes("+") ? "+" : "")).trim(), /\d/.test(r[1]) ? num(r[1]) : 0]);
  }
  return out;
}

/** lolchess 증강 등급 확률 표 (나무 모양, 칸의 class 로 등급) → [{ t: "SGP", p, c: [갈래 확률 3개] }] */
function lcAug(html) {
  const tb = parseTable((html.match(/<table\b[\s\S]*?<\/table>/) || [""])[0]);
  const L = { silver: "S", gold: "G", prismatic: "P" };
  const path = [null, null, null], out = [];
  for (const r of tb.rows) {
    for (let i = 0; i < 3; i++) {
      const c = r[i];
      if (!c) continue; // 위 칸에 합쳐진 칸 → 앞 갈래 그대로
      const k = (c.attrs.match(/class="(silver|gold|prismatic)\b/) || [])[1];
      if (!k) return null; // 등급을 못 읽으면 이 표는 쓰지 않음
      path[i] = { t: L[k], c: pct(text(c.html)) };
    }
    const p = pct(text(r[3]?.html || ""));
    if (path.some((x) => !x) || p == null) return null;
    out.push({ t: path.map((x) => x.t).join(""), p: r3(p), c: path.map((x) => x.c) });
  }
  // 자동 점검: 확률 합 100% (±0.5%) 가 아니면 쓰지 않음
  const sum = out.reduce((a, r) => a + r.p, 0);
  return out.length && Math.abs(sum - 1) <= 0.005 ? out : null;
}

export async function collectInfo({ getJson, SRC, set, days, augBy, usedAugs, log }) {
  const info = { set };
  const src = {}; // 항목별 출처 이름 (앱 화면 아래 작게)
  // ---------- 1) 세트별 표 파일 ----------
  let tb = null;
  try {
    tb = await getJson(`https://data.${SRC}/lookups/latest_TFTSet${set}_tables.json`)
      .catch(() => getJson(`https://data.${SRC}/lookups/pbe_TFTSet${set}_tables.json`));
    if (tb?._metadata?.set !== `TFTSet${set}`) { log(`  정보: 표 파일 세트가 ${tb?._metadata?.set} 라 쓰지 않음`); tb = null; }
  } catch (e) { log("  정보: 표 파일 실패 – " + e.message); }
  if (tb?.shopOdds && COSTS.every((c) => tb.shopOdds[c + "CostOdds"])) {
    const odds = [];
    for (let lv = 1; lv <= 10; lv++) odds.push([lv, COSTS.map((c) => r3(step(tb.shopOdds[c + "CostOdds"], lv)))]);
    if (odds.every(([, o]) => Math.abs(o.reduce((a, v) => a + v, 0) - 1) < 0.011)) { info.shop = odds; src.shop = "게임 파일"; }
  }
  if (tb?.expPerLevel?.ExpBreakpoints) {
    // 키 = 지금 레벨, 값 = 다음 레벨까지 경험치. 1→2 레벨은 라운드 진행으로 오르므로 3레벨부터
    const xp = [];
    for (let lv = 2; lv <= 9; lv++) xp.push([lv + 1, step(tb.expPerLevel.ExpBreakpoints, lv)]);
    if (xp.every(([, x]) => x > 0)) { info.xp = xp; src.xp = "게임 파일"; }
  }
  if (tb?.shopPool?.copiesByCost) {
    info.pool = [1, 2, 3, 4, 5].map((c) => [c, tb.shopPool.copiesByCost[c] || 0, tb.shopPool.unitsByCost?.[c] || 0]);
    src.pool = "게임 파일";
  }
  // ---------- 2) lolchess 안내 페이지 ----------
  try {
    const html = await lcPage("/guide/reroll?hl=ko");
    if (!isSeason(html, set)) throw new Error("시즌 다름");
    const lc = lcShop(html);
    if (lc.odds.length >= 10) {
      if (!info.shop) { info.shop = lc.odds; src.shop = "lolchess"; }
      else { // 대조: 다르면 알리기만 (게임 파일 값을 씀)
        const diff = lc.odds.filter(([lv, o]) => { const m = info.shop.find((x) => x[0] === lv); return !m || o.some((v, i) => Math.abs(v - m[1][i]) > 0.006); });
        log(diff.length ? `  ⚠ 정보: 상점 확률이 lolchess 와 ${diff.length}개 레벨 다름 (레벨 ${diff.map((d) => d[0]).join(",")})` : "  정보: 상점 확률 lolchess 와 같음");
      }
    }
    if (!info.pool && lc.copies.every((x) => x > 0)) { info.pool = lc.copies.map((n, i) => [i + 1, n, 0]); src.pool = "lolchess"; }
  } catch (e) { log("  정보: lolchess 상점 확률 실패 – " + e.message); }
  try {
    const html = await lcPage("/guide/exp?hl=ko");
    if (!isSeason(html, set)) throw new Error("시즌 다름");
    const lc = lcExp(html);
    const lx = lc.xp.filter(([to]) => to >= 3);
    if (!info.xp && lx.length >= 8) { info.xp = lx; src.xp = "lolchess"; }
    else if (info.xp && lx.length) {
      const diff = lx.filter(([to, x]) => (info.xp.find((y) => y[0] === to) || [])[1] !== x);
      log(diff.length ? `  ⚠ 정보: 경험치가 lolchess 와 다름 (→Lv.${diff.map((d) => d[0]).join(",")})` : "  정보: 경험치 lolchess 와 같음");
    }
    if (lc.round.length || lc.interest.length || lc.streak.length) { info.gold = { round: lc.round, interest: lc.interest, streak: lc.streak }; src.gold = "lolchess"; }
  } catch (e) { log("  정보: lolchess 경험치·골드 실패 – " + e.message); }
  // 증강 등급 확률: lolchess 우선, 안 되면 표 파일의 등급 조합 가중치
  try {
    const html = await lcPage(`/rewards/set${set}/augment-chance?hl=ko`);
    if (!isSeason(html, set)) throw new Error("시즌 다름");
    const rows = lcAug(html);
    if (rows) { info.aug = rows; src.aug = "lolchess"; }
  } catch (e) { log("  정보: lolchess 증강 등급 실패 – " + e.message); }
  if (!info.aug && tb?.augmentTierDistribution?.rows) {
    const L = { Silver: "S", Gold: "G", Prismatic: "P" };
    const rows = tb.augmentTierDistribution.rows.filter((r) => r.weight > 0).map((r) => ({ t: r.tiers.map((x) => L[x] || "?").join(""), p: r3(r.chance) }));
    if (rows.length && rows.every((r) => !r.t.includes("?"))) { info.aug = rows; src.aug = "게임 파일"; }
  }
  if (info.aug) info.aug.sort((a, b) => b.p - a.p);
  // ---------- 3) 증강별 라운드 성적 (증강 이름이 들어 있을 때만) ----------
  try {
    const rows = await getJson(`https://api-hc.${SRC}/tft-explorer-api/augments_by_stage?queue=1100&patch=current&days=${days}&permit_filter_adjustment=true`);
    const by = {};
    for (const r of Array.isArray(rows) ? rows : rows?.data || []) {
      const [stage, a] = r.augment || [];
      if (!a || !augBy[a] || !(stage >= 1 && stage <= 3) || !r.total_games) continue;
      (by[a] ||= [null, null, null])[stage - 1] = [r.total_games, Math.round(r.avg_placement * 100) / 100];
    }
    const list = Object.entries(by).filter(([, s]) => s.reduce((t, x) => t + (x ? x[0] : 0), 0) >= 300)
      .map(([a, s]) => { usedAugs.add(a); return { a, s }; });
    if (list.length) { info.augRound = list; src.augRound = "통계(전체 랭크)"; }
    else log("  정보: 증강 라운드별 통계에 증강 이름이 없어 뺌 (이번 세트 경기 자료에 증강이 비어 있음)");
  } catch (e) { log("  정보: 증강 라운드별 통계 실패 – " + e.message); }
  info.src = src;
  return ["shop", "xp", "pool", "gold", "aug", "augRound"].some((k) => info[k]) ? info : null;
}
