// 어제 대비 메타 변화 (data.json 의 delta · deltaBase 칸)
//  - 비교 기준(deltaBase): 직전 날짜의 data.json 요약 (조합·챔피언·아이템·증강별 [평균 등수, 픽률, 판 수])
//    · 배포된 data.json(data 가지)이 오늘 날짜보다 앞이면 → 그 파일을 요약해 기준으로 삼음
//    · 오늘 이미 한 번 돌아 같은 날짜면 → 그 파일에 적어 둔 deltaBase 를 그대로 이어 씀 (하루 여러 번 돌아도 기준은 「전날 마지막」)
//    · 같은 날짜인데 deltaBase 가 없으면(그 판에서 기준을 못 만든 경우) → data 가지의 앞 판(= 전날 마지막 판)을 받아 기준으로 씀
//      (collect.yml 이 data 가지를 「오늘 최신 판 + 전날 마지막 판」 두 판으로 유지함)
//  - delta: 기준과 지금을 비교해 좋아진 것·나빠진 것 상위 몇 개씩 (표본 적은 것은 뺌)
//  - 시즌·기간·기준 랭크가 다르면 비교하지 않음. 패치가 바뀌었으면 patchChanged 로 표시 (앱이 「패치 전 대비」로 보여 줌)
// 모의 실행: node tools/delta.mjs <지금 data.json> <직전 data.json> [<그 앞 data.json> ...]   (결과 요약만 찍고 파일은 안 바꿈)
import fs from "node:fs";
import { fileURLToPath } from "node:url";

// 표본 기준: 지금·기준 둘 다 이만큼 넘어야 비교 (판 수 / 쓰인 횟수)
const MIN_N = { c: 1000, u: 5000, i: 1000, a: 1000 };
const TOP = 8;            // 방향마다 남길 개수 (앱은 5개 보여 줌)
const MIN_D = 0.01;       // 평균 등수 변화가 이보다 작으면 뺌

const r2 = (x) => Math.round(x * 100) / 100;
const r4 = (x) => Math.round(x * 1e4) / 1e4;

/** data.json 하나를 비교용 요약으로: { date, time, patch, set, days, rank, c|u|i|a: { id: [avg, pick, n] } } */
export function summarize(d) {
  const m = d.meta || {};
  const s = { date: m.date || "", time: m.time || "", patch: m.patch || "", set: m.set || "", days: m.days || 0, rank: m.rank || "", c: {}, u: {}, i: {}, a: {} };
  for (const c of d.comps || []) if (c?.id && c.n >= MIN_N.c) s.c[c.id] = [c.avg, c.pick, c.n];
  for (const [k, v] of Object.entries(d.unitInfo || {})) if (v && v.n >= MIN_N.u) s.u[k] = [v.avg, v.pick, v.n];
  for (const x of d.itemTier || []) if (x?.i && x.n >= MIN_N.i) s.i[x.i] = [x.avg, x.f, x.n];
  // augStat.a[api] = [판 수, 평균 등수, 순방, 승률, 픽률, ...]
  // 이어 쓴 증강 통계(from 있음)는 새 숫자가 아니라 비교에서 뺌
  if (!d.augStat?.from) for (const [k, v] of Object.entries(d.augStat?.a || {})) if (Array.isArray(v) && v[0] >= MIN_N.a) s.a[k] = [v[1], v[4], v[0]];
  return s;
}

/** 지금 요약과 기준 요약을 비교 → delta (비교 못 하면 null) */
export function compare(now, base) {
  if (!base || base.set !== now.set || base.days !== now.days || base.rank !== now.rank) return null;
  const out = { base: { date: base.date, time: base.time, patch: base.patch }, patchChanged: !!(base.patch && now.patch && base.patch !== now.patch), days: now.days, rank: now.rank };
  let any = false;
  for (const k of ["c", "u", "i", "a"]) {
    const rows = [];
    for (const [id, cur] of Object.entries(now[k])) {
      const old = base[k][id]; if (!old) continue;
      const d = r2(old[0] - cur[0]); // + = 평균 등수가 낮아짐(좋아짐)
      if (Math.abs(d) < MIN_D) continue;
      // [id, 지금 평균, 변화(+좋아짐), 지금 픽률, 픽률 변화, 지금 판 수]
      rows.push([id, cur[0], d, cur[1], r4((cur[1] || 0) - (old[1] || 0)), cur[2]]);
    }
    const up = rows.filter((r) => r[2] > 0).sort((a, b) => b[2] - a[2]).slice(0, TOP);
    const dn = rows.filter((r) => r[2] < 0).sort((a, b) => a[2] - b[2]).slice(0, TOP);
    out[k] = [...up, ...dn];
    if (out[k].length) any = true;
  }
  return any ? out : null;
}

/** 직전 배포본(data 가지의 data.json)을 받음. 환경 변수 DELTA_PREV 가 있으면 그 파일을 읽음 (모의 실행용) */
export async function loadPrev() {
  return (await loadPrevs(1))[0];
}

const REPO = () => process.env.GITHUB_REPOSITORY || "hong8215/mytft";
const ghHead = () => ({ Accept: "application/vnd.github+json", "User-Agent": "mytft-collect", ...(process.env.GH_TOKEN ? { Authorization: "Bearer " + process.env.GH_TOKEN } : {}) });
async function rawJson(ref) {
  const r = await fetch(`https://raw.githubusercontent.com/${REPO()}/${ref}/data.json?t=${Date.now()}`, { headers: { "Cache-Control": "no-cache" }, signal: AbortSignal.timeout(30e3) });
  if (!r.ok) throw new Error("직전 데이터(" + ref.slice(0, 7) + ") HTTP " + r.status);
  return await r.json();
}

/**
 * data 가지의 판들을 최신부터: [최신 판 data.json, 그 앞 판, ...] (최대 max 개, 앞 판은 없거나 못 받으면 거기서 멈춤)
 * 모의 실행: DELTA_PREV="최신.json,앞판.json" (쉼표로 여러 개)
 */
export async function loadPrevs(max = 2) {
  if (process.env.DELTA_PREV) return process.env.DELTA_PREV.split(",").filter(Boolean).slice(0, max).map((p) => JSON.parse(fs.readFileSync(p.trim(), "utf8")));
  // 가지 끝 커밋과 그 부모들 (raw 주소의 가지 이름은 캐시가 남을 수 있어 커밋 번호로 받음)
  const list = [];
  let sha = "data";
  for (let i = 0; i < max && sha; i++) {
    let next = "";
    try {
      const r = await fetch(`https://api.github.com/repos/${REPO()}/commits/${sha}`, { headers: ghHead(), signal: AbortSignal.timeout(30e3) });
      if (!r.ok) throw new Error("커밋 조회 HTTP " + r.status);
      const c = await r.json();
      list.push(await rawJson(c.sha));
      next = c.parents?.[0]?.sha || "";
    } catch (e) {
      if (i === 0) list.push(await rawJson("data")); // 커밋 조회가 안 되면 최신 판만 가지 이름으로
      else console.warn("  data 가지 앞 판 받기 실패 – 최신 판만 씀:", e.message);
      break;
    }
    sha = next;
  }
  return list;
}

/** 판 하나에서 기준 찾기: 오늘보다 앞 날짜면 그 판 요약, 같은 날이면 적어 둔 deltaBase (없으면 null) */
function baseFrom(p, today) {
  if (!p?.meta?.date) return null;
  if (p.meta.date < today) return summarize(p);                               // 전날(또는 그 전) 배포본
  if (p.deltaBase?.date && p.deltaBase.date < today) return p.deltaBase;      // 오늘 이미 돌았음 → 그때 기준을 이어 씀
  return null;
}

/** 수집 결과(out)에 deltaBase·delta 를 붙임. prevs = 직전 배포본 data.json 하나 또는 [최신 판, 앞 판, ...] (없으면 null) */
export function attach(out, prevs) {
  const list = (Array.isArray(prevs) ? prevs : [prevs]).filter(Boolean);
  const now = summarize(out);
  let base = null, from = -1;
  for (let i = 0; i < list.length && !base; i++) if ((base = baseFrom(list[i], now.date))) from = i;
  if (!base) return { ok: false, why: list.length ? `같은 날짜의 기준이 없음 (직전 판 ${list.length}개 모두 오늘 것이고 deltaBase 없음)` : "직전 데이터 없음" };
  const delta = compare(now, base);
  out.deltaBase = base;
  if (delta) out.delta = delta;
  return { ok: !!delta, why: delta ? "" : "시즌·기간·랭크가 달라 비교 안 함 또는 변화 없음", base, delta, from };
}

/** 로그용 한 줄 */
export function describe(res) {
  if (!res.ok) return `  어제 대비 변화: 없음 (${res.why})${res.base ? ` · 기준 ${res.base.date} ${res.base.time} 은 적어 둠` : ""}`;
  const d = res.delta, n = (k) => (d[k] || []).length;
  return `  어제 대비 변화: 기준 ${d.base.date} ${d.base.time}${res.from > 0 ? " (data 가지 앞 판에서)" : ""}${d.patchChanged ? ` (패치 ${d.base.patch} → 바뀜)` : ""} · 조합 ${n("c")} · 챔피언 ${n("u")} · 아이템 ${n("i")} · 증강 ${n("a")}`;
}

// 모의 실행
if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  const [cur, ...prevs] = process.argv.slice(2);
  if (!cur || !prevs.length) { console.log("사용법: node tools/delta.mjs <지금 data.json> <직전 data.json> [<그 앞 data.json> ...]"); process.exit(1); }
  const out = JSON.parse(fs.readFileSync(cur, "utf8"));
  const res = attach(out, prevs.map((p) => JSON.parse(fs.readFileSync(p, "utf8"))));
  console.log(describe(res));
  if (res.ok) for (const k of ["c", "u", "i", "a"]) for (const r of (res.delta[k] || []).slice(0, 3)) console.log(`   ${k} ${r[0]} 평균 ${r[1]} 변화 ${r[2] > 0 ? "▲" : "▼"}${Math.abs(r[2])} 픽 ${r[4] >= 0 ? "+" : ""}${(r[4] * 100).toFixed(2)}%p`);
  console.log(`  deltaBase ${(JSON.stringify(res.base || {}).length / 1024).toFixed(1)} KB · delta ${(JSON.stringify(res.delta || {}).length / 1024).toFixed(1)} KB`);
}
