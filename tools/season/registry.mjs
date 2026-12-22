// 시즌(세트) 틀 — 수집기가 세트를 알아내고, 세트 파일을 고르고, 이어 쓰는 기능을 검사하고, 새 시스템을 찾는 곳
// 세트 번호나 세트에 묶인 이름은 여기에 두지 않음 (세트 파일 set<번호>.mjs 와 config.mjs 에만)
//
// 세트 파일(set<번호>.mjs)이 내보내는 것
//  - features: { <앱 탭 id>: 기능 } — 등록 순서가 data.json 의 season.features 순서
//      기능 = { id, name, fetch(ctx), build(raw, ctx), check(out, raw, ctx), rank? } (예: features/collab.mjs)
//      check 는 「세트 파일이 없는 새 세트에서도 이 기능을 그대로 쓸 수 있나」를 데이터로 확인 → { ok, why }
//  - koNames(선택): 라이엇 한국어 데이터에 영어로 남은 이름 → 한글
//  - notRecommended(선택): 추천 아이템에서 뺄 아이템 아이디
import fs from "node:fs";
import { fileURLToPath } from "node:url";
import path from "node:path";

const DIR = path.dirname(fileURLToPath(import.meta.url));

/** "TFTSet19" · "set19" · 19 → 19 (없으면 0) */
export const setNum = (s) => { const m = String(s ?? "").match(/(\d+)/); return m ? +m[1] : 0; };

/** 세트 파일이 있는 세트 번호들 (작은 것부터) */
export function seasonFiles() {
  return fs.readdirSync(DIR).map((f) => f.match(/^set(\d+)\.mjs$/)).filter(Boolean).map((m) => +m[1]).sort((a, b) => a - b);
}

/**
 * 세트 set 의 시즌 기능을 불러옴
 *  - set<번호>.mjs 가 있으면 그것 (carried=false, 검사 없이 등록된 기능 모두)
 *  - 없으면 그보다 앞 번호 중 가장 최근 세트 파일을 이어 씀 (carried=true, from=그 번호).
 *    이때 기능마다 check 로 이번 세트 데이터를 확인해 통과한 것만 씀 (check 가 없는 기능은 숨김)
 *  - 앞 세트 파일도 없으면 기능 없이
 * 돌려줌: { set, from, carried, mod, list: [쓸 후보 기능 id], skip: [{ id, why }] }
 */
export async function loadSeason(set) {
  const files = seasonFiles();
  if (files.includes(set)) {
    const mod = await import(new URL(`./set${set}.mjs`, import.meta.url));
    return { set, from: set, carried: false, mod, list: Object.keys(mod.features || {}), skip: [] };
  }
  const from = files.filter((n) => n < set).pop() || 0;
  if (!from) return { set, from: 0, carried: true, mod: { features: {} }, list: [], skip: [] };
  const mod = await import(new URL(`./set${from}.mjs`, import.meta.url));
  const all = Object.keys(mod.features || {});
  return {
    set, from, carried: true, mod,
    list: all.filter((f) => typeof mod.features[f].check === "function"),
    skip: all.filter((f) => typeof mod.features[f].check !== "function").map((id) => ({ id, why: "이어 쓰기 검사(check)가 없음" })),
  };
}

/**
 * 라이브 세트 알아내기 — 라이브 판으로 모은 통계만 봄 (게임 자료·예고(PBE) 파일은 보지 않음)
 *  compsStats: 조합 통계(patch=current, 지금 패치 실제 판)의 tft_set
 *  compsData : 조합 정의의 tft_set — 둘이 같고, 판 수가 있을 때만 그 세트로 인정
 * 돌려줌: { set, games, why } (인정 못 하면 set=0, why 에 까닭)
 */
export function liveSetFrom({ compsData, compsStats }) {
  const a = setNum(compsStats?.tft_set), b = setNum(compsData?.tft_set);
  const games = (compsStats?.results || []).find((r) => r?.cluster === "")?.places?.[0] || 0;
  if (!a) return { set: 0, games, why: "조합 통계 응답에 세트 표시가 없음" };
  if (a !== b) return { set: 0, games, why: `조합 통계는 세트 ${a}, 조합 정의는 세트 ${b || "?"}(으)로 서로 다름` };
  if (!games) return { set: 0, games, why: `세트 ${a} 라이브 판 수가 0` };
  return { set: a, games, why: "" };
}

/** 게임 아이디 모양 (예: DA_Annie19, TFT_Item_X) — 앞 1~5글자 대문자 + 「_」 */
const ID_RE = /^[A-Z][A-Za-z]{1,5}\d*_[A-Za-z0-9_]+$/;

/**
 * 기능 결과(또는 원본)에 든 게임 아이디가 이번 세트 사전에 있는지 — 세트 이름에 기대지 않는 공통 검사
 * 아이디 모양 문자열 중 이번 세트 유닛·아이템·특성·증강 사전에 있는 비율이 90% 이상이어야 통과
 */
export function idCheck(value, { unitBy, itemBy, traitBy, augBy }) {
  let known = 0, unknown = 0;
  const miss = new Set();
  const walk = (v) => {
    if (typeof v === "string") {
      if (!ID_RE.test(v)) return;
      if (unitBy?.[v] || itemBy?.[v] || traitBy?.[v] || augBy?.[v]) known++; else { unknown++; if (miss.size < 5) miss.add(v); }
    } else if (Array.isArray(v)) v.forEach(walk);
    else if (v && typeof v === "object") Object.values(v).forEach(walk);
  };
  walk(value);
  if (!known) return { ok: false, why: "이번 세트 사전과 맞는 아이디가 하나도 없음" };
  const r = known / (known + unknown);
  return r >= 0.9 ? { ok: true, why: `아이디 ${known}/${known + unknown} 맞음` }
    : { ok: false, why: `아이디 ${known}/${known + unknown} 만 맞음 (예: ${[...miss].join(", ")})` };
}

/**
 * 지난 세트 게임 자료(lookup)에 없던 것 찾기 → 사람이 손볼 「새 시스템」 후보 목록 (문자열 배열)
 * 세트 번호가 든 이름은 숫자를 「#」로 바꿔 비교 (예: Set19 · Set20 은 같은 것으로 봄)
 */
export function newSystems(prev, cur) {
  const out = [];
  if (!prev || !cur || typeof prev !== "object" || typeof cur !== "object") return out;
  const norm = (s) => String(s).replace(/\d+/g, "#");
  const MAX = 12;
  const list = (title, arr) => { if (arr.length) out.push(`${title}: ${arr.slice(0, MAX).map((x) => "`" + x + "`").join(", ")}${arr.length > MAX ? ` 외 ${arr.length - MAX}개` : ""}`); };
  const isArr = (k) => Array.isArray(cur[k]);
  // 1) 새 최상위 칸
  for (const k of Object.keys(cur)) if (!(k in prev) && !k.startsWith("_")) out.push(`새 최상위 칸 \`${k}\`${isArr(k) ? ` (${cur[k].length}개)` : ""}`);
  for (const k of Object.keys(cur)) {
    if (!(k in prev) || k.startsWith("_")) continue;
    const c = cur[k], p = prev[k];
    if (Array.isArray(c) && Array.isArray(p)) {
      const objs = (a) => a.filter((x) => x && typeof x === "object");
      // 2) 목록 칸의 새 속성
      const pk = new Set(objs(p).flatMap(Object.keys));
      list(`\`${k}\` 의 새 속성`, [...new Set(objs(c).flatMap(Object.keys))].filter((x) => !pk.has(x)));
      // 3) 분류 값(type·tags·rarity·category)의 새 값
      for (const prop of ["type", "tags", "rarity", "category"]) {
        const vals = (a) => objs(a).flatMap((x) => (Array.isArray(x[prop]) ? x[prop] : x[prop] != null ? [x[prop]] : [])).filter((v) => typeof v === "string" && v);
        const pv = new Set(vals(p).map(norm));
        list(`\`${k}\` 의 새 ${prop}`, [...new Set(vals(c))].filter((v) => !pv.has(norm(v))));
      }
      // 4) 아이디 접두어 (첫 「_」 앞, 숫자는 #) — 예: 새 접두어로 시작하는 아이템 묶음
      const pre = (a) => objs(a).map((x) => x.apiName).filter((x) => typeof x === "string" && x.includes("_")).map((x) => norm(x.split("_")[0]) + "_");
      const pp = new Set(pre(p));
      const cnt = {}; for (const x of pre(c)) if (!pp.has(x)) cnt[x] = (cnt[x] || 0) + 1;
      list(`\`${k}\` 의 새 아이디 접두어`, Object.entries(cnt).map(([x, n]) => `${x}(${n}개)`));
    } else if (c && typeof c === "object" && !Array.isArray(c) && p && typeof p === "object") {
      // 5) 작은 묶음 칸(하위 칸 30개 이하)의 새 하위 칸 — 아이디 사전처럼 큰 칸은 뺌
      const ck = Object.keys(c);
      if (ck.length > 30) continue;
      const pk = new Set(Object.keys(p).map(norm));
      list(`\`${k}\` 의 새 하위 칸`, ck.filter((x) => !pk.has(norm(x))));
    }
  }
  return out;
}
