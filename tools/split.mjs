// data.json 을 「가벼운 본 파일」과 「조합 상세 파일」로 나누고, 다시 합칩니다.
//  - 본 파일(앱 assets/data.json · data 가지 core.json): 조합 목록·빌더·증강 비교 등 모든 화면이 쓰는 것. meta.split = 1
//  - 조합 상세(assets/comps_detail.json · data 가지 comps_detail.json): 조합 상세 화면의 탭에서만 쓰는 큰 칸.
//    앱은 조합 상세를 처음 열 때만 읽음 (본 파일을 읽을 때 만드는 JSON 트리가 절반 가까이 줄어듦)
//  - data 가지의 data.json 은 예전 앱을 위해 지금처럼 전부 합친 모양으로 둠 (publish.mjs 가 merge 로 다시 만듦)
// 상세로 옮기는 칸은 앱 코드에서 조합 상세 화면(Panel.renderDetail 아래 탭)만 쓰는 것으로 확인한 것만:
//  options·early(선택지 탭) · traitStats·finalLevels·rs(특성 & 통계 탭) · levelUp·rerolls·carousel(선택지·아이템 탭) · alts(아이템 탭) · counters(카운터 탭)
//  embl·pos(빌더), builds·unitStats(아이템 추천), pro·ra(증강 비교), tr(상승세 정렬) 등은 다른 화면도 써서 본 파일에 둠
// 실행: node tools/split.mjs --assets  → 앱 assets 를 나눈 모양으로 (build.ps1 이 빌드 전에 부름)
// 모의 실행: node tools/split.mjs <data.json> <내보낼 폴더>   → core.json · comps_detail.json · merged.json(다시 합친 것) + 크기
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

export const DETAIL_KEYS = ["options", "early", "traitStats", "finalLevels", "levelUp", "rerolls", "carousel", "alts", "counters", "rs"];
export const DETAIL_FILE = "comps_detail.json";

/** 전부 든 data(객체) → { core, detail }. 원본은 바꾸지 않음. 이미 나눈 것(meta.split)이면 null */
export function split(full) {
  if (full?.meta?.split) return null;
  const m = full.meta || {};
  // meta 앞쪽에 date·time·split: 앱이 파일 앞 몇백 바이트만 읽어 날짜·나눔 여부를 봄
  const meta = { date: m.date, time: m.time, split: 1, ...m };
  const comps = [], dc = {};
  for (const c of full.comps || []) {
    const core = {}, det = {};
    for (const [k, v] of Object.entries(c)) (DETAIL_KEYS.includes(k) ? det : core)[k] = v;
    comps.push(core);
    if (Object.keys(det).length) dc[c.id] = det;
  }
  const core = {};
  for (const [k, v] of Object.entries(full)) core[k] = k === "meta" ? meta : k === "comps" ? comps : v;
  const detail = { meta: { date: m.date || "", time: m.time || "", set: m.set || "" }, comps: dc };
  return { core, detail };
}

/** 본 파일 + 조합 상세 → 예전 모양의 data.json (날짜·시각이 다르면 오류) */
export function merge(core, detail) {
  const m = core.meta || {};
  if ((detail?.meta?.date || "") !== (m.date || "") || (detail?.meta?.time || "") !== (m.time || "")) throw new Error("조합 상세의 날짜·시각이 본 파일과 다름");
  const { split: _s, ...meta } = m;
  const dc = detail.comps || {};
  const out = {};
  for (const [k, v] of Object.entries(core)) out[k] = k === "meta" ? meta : k === "comps" ? v.map((c) => ({ ...c, ...(dc[c.id] || {}) })) : v;
  return out;
}

/**
 * 앱 assets 를 나눈 모양으로 맞춤 (build.ps1 이 부름). data.json 이 전부 든 모양(data 가지에서 받은 것 등)이면 그 자리에서 나누고,
 * 이미 나눈 모양이면 comps_detail.json 이 짝(같은 날짜·시각)인지만 봄. 돌려주는 값은 로그 한 줄
 */
export function fixAssets(assets) {
  const df = path.join(assets, "data.json"), cf = path.join(assets, DETAIL_FILE);
  const d = JSON.parse(fs.readFileSync(df, "utf8"));
  if (d.meta?.split) {
    const c = fs.existsSync(cf) ? JSON.parse(fs.readFileSync(cf, "utf8")) : null;
    if (!c || c.meta?.date !== d.meta.date || (c.meta?.time || "") !== (d.meta.time || "")) throw new Error(`${DETAIL_FILE} 가 없거나 data.json 과 날짜·시각이 다름 — 수집(collect.mjs)을 다시 하거나 data 가지의 data.json 을 받아 넣으세요`);
    return `assets 이미 나눔 (${d.meta.date} ${d.meta.time || ""})`;
  }
  const r = split(d);
  fs.writeFileSync(df, JSON.stringify(r.core));
  fs.writeFileSync(cf, JSON.stringify(r.detail));
  return `assets 나눔: data.json ${(fs.statSync(df).size / 1024).toFixed(0)} KB + ${DETAIL_FILE} ${(fs.statSync(cf).size / 1024).toFixed(0)} KB`;
}

// 실행: node tools/split.mjs --assets   (앱 assets 를 나눈 모양으로)
//       node tools/split.mjs <data.json> <내보낼 폴더>   (모의 실행)
if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  if (process.argv[2] === "--assets") {
    try { console.log(fixAssets(path.join(path.dirname(fileURLToPath(import.meta.url)), "..", "app", "src", "main", "assets"))); }
    catch (e) { console.error("assets 나누기 실패: " + e.message); process.exit(1); }
    process.exit(0);
  }
  const [src, dir] = process.argv.slice(2);
  if (!src || !dir) { console.log("사용법: node tools/split.mjs <data.json> <내보낼 폴더>"); process.exit(1); }
  const text = fs.readFileSync(src, "utf8");
  const full = JSON.parse(text);
  const r = split(full);
  if (!r) { console.log("이미 나눈 파일입니다 (meta.split)"); process.exit(1); }
  fs.mkdirSync(dir, { recursive: true });
  const cj = JSON.stringify(r.core), dj = JSON.stringify(r.detail), mj = JSON.stringify(merge(r.core, r.detail));
  fs.writeFileSync(path.join(dir, "core.json"), cj);
  fs.writeFileSync(path.join(dir, DETAIL_FILE), dj);
  fs.writeFileSync(path.join(dir, "merged.json"), mj);
  const kb = (s) => (Buffer.byteLength(s) / 1024).toFixed(0) + " KB";
  // 합친 것이 원본과 같은지 (칸 순서는 다를 수 있어 조합마다 칸별로 비교)
  const back = JSON.parse(mj);
  let same = JSON.stringify({ ...back, comps: 0 }) === JSON.stringify({ ...full, comps: 0 }) && back.comps.length === full.comps.length;
  for (let i = 0; same && i < full.comps.length; i++) {
    const a = full.comps[i], b = back.comps[i];
    same = Object.keys(a).length === Object.keys(b).length && Object.keys(a).every((k) => JSON.stringify(a[k]) === JSON.stringify(b[k]));
  }
  console.log(`원본 ${kb(text)} → 본 파일 ${kb(cj)} + 조합 상세 ${kb(dj)} · 다시 합친 것 ${kb(mj)} · 원본과 같음: ${same}`);
  console.log(`본 파일 앞부분: ${cj.slice(0, 80)}`);
  console.log(`상세 앞부분: ${dj.slice(0, 80)}`);
}
