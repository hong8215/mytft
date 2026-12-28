// MyTFT - 패치 변경 (data.json 의 patchNotes 칸)
//  ① 공식 패치 노트: 전략적 팀 전투 공식 사이트(teamfighttactics.leagueoflegends.com) 한국어 「게임 업데이트」 글
//     - 패치 번호 19.2b → 글 주소 .../ko-kr/news/game-updates/teamfight-tactics-patch-19-2/ (b 패치는 같은 글의 「추가 패치 노트」 구역)
//     - 글 안 __NEXT_DATA__ 의 blades(구역) → 체계·대규모·소규모·증강·아이템·유물·추가 패치 구역의 목록(<ul><li>)만 뽑음 (설명 문단·버그 수정·장식 요소는 뺌)
//     - 한국어판에 아직 없는 추가 패치(날짜)가 영문판에 있으면 그 줄만 기계 번역해 넣고 en 표시
//     - 「A → B」 숫자를 비교해 상향(1)·하향(-1)을 짐작 (마나·재사용 대기시간·비용처럼 낮을수록 좋은 것은 뒤집음). 못 정하면 0
//     - 패치 번호가 지난 판과 같고 지난 결과가 온전하면(영문 번역 없음, b 패치면 추가 패치 구역 있음) 받지 않고 이어 씀
//  ② 수치 비교: 게임 자료(lookup)의 유닛 능력치·스킬·아이템·특성·증강 수치를 패치마다 저장해 두고 직전 패치와 비교
//     - 저장 파일: tools/raw/patch_snap.json → publish.mjs 가 out/ 에 실어 data 가지에 올림 → 다음 실행이 받아 씀
//       { set, patch, s: 지금 수치, base: { patch, s: 직전 패치의 마지막 수치 } }
//     - 패치가 바뀐 첫 실행에서 base = 지난 파일의 s. 같은 패치면 base 를 이어 써서, 게임 자료가 패치보다 늦게 바뀌어도 잡힘
//  ③ lolchess.gg 패치노트(주 출처, 아래 「③」 설명): 이번 세트 패치마다(19.1·19.1b·19.1c·19.2·19.2b …) 한국어로 따로 정리돼 있어
//     이번 패치 변경은 여기서, 이전 패치 보기(hist)도 여기서. lolchess 에 이번 패치가 아직 없거나 실패하면 ①(공식 사이트)로
//  모의 실행: node tools/patchnotes.mjs [패치(예 19.2b)] [lookup.json]   (lolchess 목록·패치들을 받아 앞부분을 찍음)
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const SITE = "https://teamfighttactics.leagueoflegends.com";
const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";
const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
export const SNAP_FILE = path.join(ROOT, "tools", "raw", "patch_snap.json");

// 뽑을 구역 (fragmentId 기준, 영문 대문자) / 뺄 구역
const KEEP = /^(MID-PATCH|SYSTEM|LARGE|SMALL|AUGMENT|ITEM|ARTIFACT|RADIANT|EMBLEM|TRAIT|CHAMPION|UNIT|ENCOUNTER|PORTAL|CHARM)/i;
const DROP = /BUG|COSMETIC|HIGHLIGHT|KNOWN|DOUBLE UP/i;
// 추가 패치 안의 소제목·항목 중 뺄 것
const SKIP_HEAD = /버그|알려진|bug|known/i;

// ---------- HTML 글 → 목록 ----------
const ENT = { nbsp: " ", amp: "&", lt: "<", gt: ">", quot: '"', apos: "'", "#39": "'" };
const decode = (s) => s.replace(/&(#x[0-9a-f]+|#\d+|\w+);/gi, (m, k) => {
  if (k[0] === "#") return String.fromCodePoint(k[1] === "x" || k[1] === "X" ? parseInt(k.slice(2), 16) : +k.slice(1));
  return ENT[k.toLowerCase()] ?? m;
});
const clean = (s) => decode(s).replace(/\s*>>>\s*/g, " → ").replace(/\s*->\s*/g, " → ").replace(/\s+/g, " ").trim();

/** 본문 HTML 의 <ul>/<ol> 목록을 나무로: [{ text, kids }]. 버그·알려진 문제 소제목 아래 목록은 뺌 */
export function listTree(html) {
  const root = { text: "", kids: [] };
  const stack = []; // 열린 li 들 (가장 안쪽이 끝)
  let depth = 0, skip = false, head = null, inP = 0;
  const re = /<(\/?)([a-z0-9]+)\b[^>]*>|([^<]+)/gi;
  let m;
  while ((m = re.exec(html))) {
    if (m[3] !== undefined) {
      if (head !== null) { head += m[3]; continue; }
      if (stack.length) stack[stack.length - 1].raw += m[3];
      continue;
    }
    const close = !!m[1], tag = m[2].toLowerCase();
    if (/^h\d$/.test(tag)) {
      if (!close) head = "";
      else { skip = SKIP_HEAD.test(decode(head || "")); head = null; }
      continue;
    }
    if (tag === "ul" || tag === "ol") { depth += close ? -1 : 1; continue; }
    if (tag === "li") {
      if (!close) {
        const node = { raw: "", kids: [] };
        if (!skip) (stack.length ? stack[stack.length - 1].kids : root.kids).push(node);
        stack.push(node);
      } else stack.pop();
      continue;
    }
    if (tag === "p") inP += close ? -1 : 1;
    if (tag === "br" && stack.length) stack[stack.length - 1].raw += " ";
  }
  const fin = (n) => ({ text: clean(n.raw), kids: n.kids.map(fin).filter((k) => k.text || k.kids.length) });
  return root.kids.map(fin).filter((k) => k.text || k.kids.length);
}

// ---------- 상향·하향 짐작 ----------
// 마나는 「시작 마나·마나 회복·획득」 말고는 낮을수록 좋음 (예: 기본 마나 30/70 → 30/65 = 상향)
const MORE_MANA = /(시작 마나|마나 (재생|회복|획득)|마나를 (얻|회복))/;
const LOWER_BETTER = /(마나|재사용 대기|대기 ?시간|쿨타임|비용|요구|필요한|페널티|패널티|불이익|소요 시간)/;
const nums = (s) => (s.replace(/(\d),(\d{3})/g, "$1$2").match(/-?\d+(?:\.\d+)?/g) || []).map(Number);
const mean = (a) => a.reduce((x, y) => x + y, 0) / a.length;
/**
 * 「라벨: 옛 값 → 새 값」 한 줄의 방향: 1 상향, -1 하향, 2 조정 (오른 값·내린 값이 섞임, 또는 숫자 없이 바뀜 — 12-23 사용자), 0 모름
 */
export function direction(line) {
  const parts = line.split("→");
  if (parts.length !== 2) return 0;
  const left = parts[0], ci = left.lastIndexOf(":");
  const label = ci >= 0 ? left.slice(0, ci) : "", oldPart = ci >= 0 ? left.slice(ci + 1) : left;
  const a = nums(oldPart), b = nums(parts[1]);
  if (!a.length || !b.length) return parts[0].trim() && parts[1].trim() ? 2 : 0;
  const lb = label || left;
  const flip = LOWER_BETTER.test(lb) && !MORE_MANA.test(lb) ? -1 : 1;
  // 별 단계별 값처럼 개수가 같으면 하나씩 비교: 오른 것과 내린 것이 섞이면 조정
  if (a.length === b.length && a.length > 1) {
    let up = 0, dn = 0;
    for (let i = 0; i < a.length; i++) { if (b[i] > a[i] + 1e-9) up++; else if (b[i] < a[i] - 1e-9) dn++; }
    if (up && dn) return 2;
  }
  const d = mean(b) - mean(a);
  if (Math.abs(d) < 1e-9) return a.length === b.length ? 0 : 2;
  return (d > 0 ? 1 : -1) * flip;
}

/** 지난 패치 파일도 지금 규칙으로 방향을 다시 매김 (파일에 [줄, 방향] 짝이 있음) */
function redirect(o) {
  if (Array.isArray(o)) {
    if (o.length === 2 && typeof o[0] === "string" && typeof o[1] === "number") { o[1] = direction(o[0]); return; }
    for (const x of o) redirect(x);
  } else if (o && typeof o === "object") for (const k in o) redirect(o[k]);
}

// ---------- 이름 → 게임 자료 (아이콘·상세로 가기) ----------
const norm = (s) => String(s || "").replace(/\s+/g, "").toLowerCase();
function nameIndex(lookup, koName = (x) => x) {
  const exact = new Map(), list = [];
  const add = (k, a, n) => {
    if (!n || !a) return;
    const key = norm(n);
    if (key.length < 2 || exact.has(key)) return; // 먼저 넣은 것(유닛 > 특성 > 아이템 > 증강)이 이김
    exact.set(key, { k, a, n });
    list.push({ k, a, n });
  };
  for (const u of lookup.units || []) if (u.cost > 0 && u.cost <= 7) add("u", u.apiName, u.name);
  for (const t of lookup.traits || []) add("t", t.apiName, koName(t.name));
  for (const i of lookup.items || []) add("i", i.apiName, koName(i.name));
  for (const a of lookup.augments || []) add("a", a.apiName, koName(a.name));
  list.sort((x, y) => y.n.length - x.n.length);
  return {
    get: (n) => exact.get(norm(n)) || null,
    /** 줄 앞머리가 이름이면 { hit, rest } (이름 뒤가 띄어쓰기·「:」일 때만) */
    lead(line) {
      for (const x of list) {
        if (!line.startsWith(x.n)) continue;
        const after = line.slice(x.n.length);
        if (/^\s*:/.test(after) || /^\s/.test(after)) return { hit: x, rest: after.replace(/^\s*:?\s*/, "") };
      }
      return null;
    },
  };
}

/**
 * 한 구역(변경 묶음 여럿)의 목록 → 묶음 [{ n, k, a, l: [[줄, 방향]] }]
 * 공식 글은 목록 중첩이 어긋난 곳이 있음 (예: 「적응형 투구」 아래에 「용의 발톱」 「내셔의 이빨」이 들어감)
 *  → 하위 항목이 챔피언·아이템 등 이름이고 그 아래 줄이 있으면 따로 묶음으로 뗌.
 *    「A → B」 줄 아래 하위 줄(예: 찬란한 아이템 수치)은 앞에 붙이지 않고 따로 한 줄
 */
function groupsOf(trees, idx) {
  const out = [];
  const strip = (t) => t.replace(/\s*:\s*$/, "");
  const add = (g, line) => g.l.push([line, direction(line)]);
  const push = (name, hit, line) => {
    const last = out[out.length - 1];
    const g = last && last.n === name && !last.kids ? last : (out.push({ n: name, ...(hit ? { k: hit.k, a: hit.a } : {}), l: [] }), out[out.length - 1]);
    add(g, line);
  };
  const walk = (n, prefix, g) => {
    for (const k of n.kids) {
      if (k.kids.length && idx.get(strip(k.text))) { emit(k); continue; }
      if (!k.kids.length) { if (k.text) add(g, prefix + k.text); continue; }
      if (k.text.includes("→")) { add(g, prefix + k.text); walk(k, prefix, g); }
      else walk(k, k.text ? prefix + strip(k.text) + " · " : prefix, g);
    }
  };
  const emit = (t) => {
    const name = strip(t.text), hit = idx.get(name);
    const g = { n: name, ...(hit ? { k: hit.k, a: hit.a } : {}), l: [], kids: true };
    out.push(g);
    walk(t, "", g);
  };
  for (const t of trees) {
    if (t.kids.length) { emit(t); continue; }
    const ld = idx.lead(t.text);
    if (ld && ld.rest) push(ld.hit.n, ld.hit, ld.rest);
    else push("", null, t.text);
  }
  for (const g of out) delete g.kids;
  return out.filter((g) => g.l.length);
}

// ---------- 공식 글 받기 ----------
async function getText(url) {
  const r = await fetch(url, { headers: { "User-Agent": UA, "Accept-Language": "ko-KR,ko;q=0.9" }, signal: AbortSignal.timeout(30e3) });
  if (!r.ok) throw new Error("HTTP " + r.status);
  return r.text();
}
function nextData(html) {
  const m = html.match(/<script id="__NEXT_DATA__"[^>]*>([\s\S]*?)<\/script>/);
  if (!m) throw new Error("글 자료(__NEXT_DATA__)가 없음");
  return JSON.parse(m[1]).props?.pageProps?.page;
}
const slugOf = (patch) => { const m = String(patch).match(/^(\d+)\.(\d+)/); return m ? `teamfight-tactics-patch-${m[1]}-${m[2]}` : ""; };
const kstDate = (iso) => { const t = Date.parse(iso); return Number.isFinite(t) ? new Date(t + 9 * 3600e3).toISOString().slice(0, 10) : ""; };

/** 글 하나 → { title, date, blades: [{ id, title, changes: [{ title, body }] }] } */
async function loadArticle(locale, slug) {
  const url = `${SITE}/${locale}/news/game-updates/${slug}/`;
  const page = nextData(await getText(url));
  const blades = [];
  let title = "", date = "";
  for (const b of page?.blades || []) {
    if (b.type === "articleMasthead") { title = b.title || ""; date = kstDate(b.publishDate); }
    if (b.type !== "characterChanges") continue;
    const changes = [];
    for (const c of b.characters || []) for (const ch of c.changes || []) changes.push({ title: clean(ch.title || ""), body: ch.description?.body || "" });
    blades.push({ id: String(b.fragmentId || "").trim(), title: clean(b.title || ""), changes });
  }
  return { url, title, date, blades };
}

const MONTHS = ["JANUARY", "FEBRUARY", "MARCH", "APRIL", "MAY", "JUNE", "JULY", "AUGUST", "SEPTEMBER", "OCTOBER", "NOVEMBER", "DECEMBER"];
/** 추가 패치 날짜 제목 → 「12월 18일」 (못 읽으면 null). 한국어 「12월 4일」, 영문 「DECEMBER 18TH」 */
function midDate(t) {
  let m = t.match(/(\d{1,2})\s*월\s*(\d{1,2})\s*일/);
  if (m) return `${+m[1]}월 ${+m[2]}일`;
  m = t.toUpperCase().match(/([A-Z]+)\s+(\d{1,2})(ST|ND|RD|TH)?\b/);
  if (m && MONTHS.includes(m[1])) return `${MONTHS.indexOf(m[1]) + 1}월 ${+m[2]}일`;
  return null;
}
/** 추가 패치 구역 → 날짜별 [{ date, changes }] (날짜 제목 다음의 소제목 묶음은 그 날짜에 붙임) */
function midGroups(blade) {
  const out = [];
  for (const ch of blade?.changes || []) {
    const d = midDate(ch.title);
    if (d) { out.push({ date: d, changes: [ch] }); continue; }
    if (SKIP_HEAD.test(ch.title)) continue;
    if (out.length) out[out.length - 1].changes.push(ch);
  }
  return out;
}

/**
 * 공식 패치 노트 → { url, title, date, secs: [{ t, g, en? }] }
 * ko = 영문 → 한국어 번역 함수 (collect.mjs 의 ko, 게임 용어 보호), 없으면 영문 그대로
 */
export async function officialNotes(patch, lookup, { ko = async (x) => x, koName, log = console.log } = {}) {
  const slug = slugOf(patch);
  if (!slug) throw new Error("패치 번호를 못 읽음: " + patch);
  const idx = nameIndex(lookup, koName);
  const kr = await loadArticle("ko-kr", slug);
  const secs = [];
  const fromChanges = (changes) => groupsOf(changes.flatMap((ch) => listTree(ch.body)), idx);
  // 추가 패치 (b·c 패치): 최신 날짜가 위
  const krMid = midGroups(kr.blades.find((b) => /^MID-PATCH/i.test(b.id)));
  for (const g of krMid) { const gs = fromChanges(g.changes); if (gs.length) secs.push({ t: "추가 패치 · " + g.date, g: gs }); }
  // 영문판에만 있는 추가 패치 날짜: b 패치인데 한국어판에 아직 없을 때만 영문판을 받음 (요청 1번)
  let en = 0;
  if (/[a-z]$/i.test(patch)) {
    try {
      const eg = midGroups((await loadArticle("en-us", slug)).blades.find((b) => /^MID-PATCH/i.test(b.id)));
      const have = new Set(krMid.map((g) => g.date));
      for (const g of eg.filter((x) => !have.has(x.date))) {
        // 번역: 줄마다 (게임 용어는 한글 이름으로 바뀜). 묶음 제목(챔피언 이름 등)도
        const trees = g.changes.flatMap((ch) => listTree(ch.body));
        const tr = async (n) => ({ text: n.text ? await ko(n.text) : "", kids: await Promise.all(n.kids.map(tr)) });
        const gs = groupsOf(await Promise.all(trees.map(tr)), idx);
        if (gs.length) { secs.push({ t: "추가 패치 · " + g.date, en: 1, g: gs }); en++; }
      }
    } catch (e) { log("  패치 노트: 영문판 추가 패치 받기 실패 – 빼고 계속: " + e.message); }
  }
  // 본 패치 구역들
  for (const b of kr.blades) {
    if (/^MID-PATCH/i.test(b.id) || !KEEP.test(b.id) || DROP.test(b.id)) continue;
    // 대규모 변경처럼 소제목(특성·챔피언: 1단계 …)이 있으면 소제목마다 한 구역
    const titled = b.changes.filter((c) => c.title);
    if (titled.length > 1) {
      for (const ch of b.changes) { const gs = fromChanges([ch]); if (gs.length) secs.push({ t: b.title + (ch.title ? " · " + ch.title : ""), g: gs }); }
    } else { const gs = fromChanges(b.changes); if (gs.length) secs.push({ t: b.title, g: gs }); }
  }
  if (!secs.length) throw new Error("글에서 변경 목록을 찾지 못함");
  return { url: kr.url, title: kr.title, date: kr.date, secs, en, mid: krMid.length + en };
}

// ---------- ② 게임 자료 수치 비교 ----------
const r2s = (x) => String(Math.round(x * 100) / 100);
const attrs = (tag) => { const o = {}; for (const m of tag.matchAll(/([\w-]+)\s*=\s*"([^"]*)"/g)) o[m[1].toLowerCase()] = m[2]; return o; };
const lowerKey = (o, k) => { if (!o || !k) return undefined; if (o[k] !== undefined) return o[k]; const f = Object.keys(o).find((x) => x.toLowerCase() === String(k).toLowerCase()); return f === undefined ? undefined : o[f]; };
const plain = (s) => decode(String(s || "").replace(/<[^>]+>/g, "")).replace(/\s+/g, " ");
/** 곡선 값 [[열, 값]] → 「a/b/c」 (열이 여럿이면 1~maxCol 열, 모두 같으면 하나) */
function curveStr(c, format, maxCol = 9) {
  if (!Array.isArray(c) || !c.length) return null;
  const f = String(format || "").toLowerCase();
  const tf = (v) => (f === "percent" || f === "p" ? r2s(v * 100) + "%" : f === "percentminusone" ? r2s((v - 1) * 100) + "%" : f === "invertedpercent" ? r2s((1 - v) * 100) + "%" : r2s(v));
  const cols = [...new Set(c.filter((p) => Array.isArray(p) && p[0] <= maxCol).map((p) => p[0]))].sort((a, b) => a - b);
  if (!cols.length) return null;
  const at = (col) => { let v = null; for (const p of c) if (p[0] <= col) v = p[1]; return v ?? c[0][1]; };
  const lo = cols[0], hi = cols[cols.length - 1];
  const vs = [];
  for (let k = lo; k <= hi && vs.length < 6; k++) vs.push(at(k));
  if (vs.some((v) => typeof v !== "number")) return null;
  return new Set(vs).size === 1 ? tf(vs[0]) : vs.map(tf).join("/");
}
/** 설명 글의 자리표시자마다 { 라벨: 값 } — 라벨은 자리표시자 앞 글(같은 마디, 끝 네 낱말), 없으면 뒤 글 */
function descVals(desc, obj, maxCol, skipRows = new Set(), noAfter = false) {
  const out = {};
  if (typeof desc !== "string") return out;
  const re = /<TFTCurveTable\b[^>]*>/gi;
  let m;
  while ((m = re.exec(desc))) {
    const a = attrs(m[0]);
    if (!a.row || skipRows.has(a.row.toLowerCase())) continue;
    const c = lowerKey(obj?.curveValues, a.row) ?? lowerKey(obj?.curveTable, a.row);
    const v = curveStr(c, a.format, maxCol);
    if (v === null) continue;
    const PH = /<TFTCurveTable\b[^>]*>/gi; // 따로 둠: 같은 정규식으로 replace 하면 lastIndex 가 0 으로 돌아가 끝없이 돎
    const before = plain(desc.slice(0, m.index).replace(PH, "□")).split(/[.!?\n:]|다\s/).pop().replace(/[+□()\-–—]/g, " ").trim();
    let label = before.split(" ").filter(Boolean).slice(-4).join(" ");
    // 앞 글이 없으면 뒤 글 (예: 「□골드를 얻습니다」 → 골드를 얻습니다). 유닛은 스킬 표(footer)가 있어 뒤 글 라벨은 헷갈려 뺌
    if (!label && noAfter) continue;
    if (!label) label = plain(desc.slice(m.index + m[0].length).replace(PH, "□")).replace(/^[%초개칸\s]+/, "").split(/[.!?\n:]/)[0].replace(/[+□()]/g, " ").replace(/^\s*(의|을|를|이|가|에|로|으로)\s/, "").trim().split(" ").filter(Boolean).slice(0, 3).join(" ");
    if (!label) label = a.row;
    let key = label, n = 2;
    while (key in out) key = `${label} (${n++})`;
    out[key] = v;
  }
  return out;
}
const STAT_KO = [["hp", "체력"], ["damage", "공격력"], ["attackSpeed", "공격 속도"], ["armor", "방어력"], ["magicResist", "마법 저항력"], ["mana", "최대 마나"], ["initialMana", "시작 마나"], ["range", "사거리"]];

/** 게임 자료 → 비교용 수치 { u|i|t|a: { api: { n, v: { 라벨: 값 } } } } */
export function snapshot(lookup, koName = (x) => x) {
  const s = { u: {}, i: {}, t: {}, a: {} };
  for (const u of lookup.units || []) {
    if (!(u.cost > 0 && u.cost <= 7) || !u.ability) continue;
    const v = {};
    for (const [k, ko] of STAT_KO) if (typeof u.stats?.[k] === "number") v[ko] = r2s(u.stats[k]);
    const rows = new Set();
    for (const f of u.ability.footer || []) {
      const lb = plain(f.desc).split(":")[0].trim();
      const c = Array.isArray(f.values) ? f.values : null;
      const val = curveStr(c, "", 3);
      if (!lb || val === null) continue;
      v["스킬 " + lb] = val;
      if (f.row) rows.add(String(f.row).toLowerCase());
    }
    for (const [k, val] of Object.entries(descVals(u.ability.desc, u, 3, rows, true))) v["스킬 " + k] = val;
    s.u[u.apiName] = { n: u.name, v };
  }
  const put = (k, arr) => { for (const x of arr || []) { const v = descVals(x.desc, x, 9); if (Object.keys(v).length) s[k][x.apiName] = { n: koName(x.name), v }; } };
  put("i", lookup.items); put("t", lookup.traits); put("a", lookup.augments);
  return s;
}

/** 두 수치 비교 → 묶음 [{ n, k, a, l: [[줄, 방향]] }] (유닛 → 특성 → 아이템 → 증강) */
export function compareSnap(base, now, lookup) {
  const cost = {}; for (const u of lookup?.units || []) cost[u.apiName] = u.cost;
  const out = [];
  for (const k of ["u", "t", "i", "a"]) {
    const ids = Object.keys(now[k] || {}).filter((id) => base[k]?.[id]);
    if (k === "u") ids.sort((a, b) => (cost[a] || 0) - (cost[b] || 0) || now.u[a].n.localeCompare(now.u[b].n));
    for (const id of ids) {
      const o = base[k][id].v, c = now[k][id].v, l = [];
      for (const [lb, val] of Object.entries(c)) if (lb in o && o[lb] !== val) { const line = `${lb}: ${o[lb]} → ${val}`; l.push([line, direction(line)]); }
      if (l.length) out.push({ n: now[k][id].n, k, a: id, l });
    }
  }
  return out;
}

// ---------- ③ lolchess.gg 패치노트 (주 출처) ----------
//  목록 페이지 /guide/patch-notes 의 __NEXT_DATA__ (dehydratedState.queries)
//   - ["patchNoteListRefs","ko"] → patchNotes: [{ id, patchVersion: "19.2b", registeredAt(ms), season: "set19" }] (최신이 앞, 지난 시즌까지)
//   - ["patchNoteDataRefs", id] → patchNote.content: { "대규모 변경 사항 - 챔피언: 1단계": { descs: ["릴리아", "- 체력 회복량: … → …", …] } }
//     목록 페이지에는 최신 패치 본문이 같이 들어 있음 → 최신 패치는 요청 1번(목록)으로 끝
//   - 다른 패치 본문은 /guide/patch-notes/<id> (같은 모양). 패치마다 b·c 추가 패치가 따로 있고 모두 한국어
//  지난 패치는 바뀌지 않으므로 한 번 받은 것을 data 가지의 patchnotes/<패치>.json 에 두고 다음부터 거기서 받음 (lolchess 에 다시 요청 안 함)
const LC = "https://lolchess.gg";
// 뺄 구역 (설명·버그 수정·장식 요소·더블 업·공지성 구역)
const LC_DROP = /버그|장식|더블 업|알려진|KNOWN|감사 임무|모바일|개발 인사이드|신호|투어 컬렉션|성능 개선|훈련 봇|하이라이트/i;
export const HIST_DIR = path.join(ROOT, "tools", "raw", "patchnotes");
const histName = (p) => `patchnotes/${p}.json`;

async function lcNext(pth) {
  const r = await fetch(LC + pth, { headers: { "User-Agent": UA, "Accept-Language": "ko" }, signal: AbortSignal.timeout(30e3) });
  if (!r.ok) throw new Error(`lolchess ${pth} HTTP ${r.status}`);
  const html = await r.text();
  const m = html.match(/<script id="__NEXT_DATA__"[^>]*>([\s\S]*?)<\/script>/);
  if (!m) throw new Error(`lolchess ${pth}: 페이지 자료 없음`);
  const qs = JSON.parse(m[1]).props?.pageProps?.dehydratedState?.queries || [];
  const q = (k) => qs.find((x) => Array.isArray(x.queryKey) && x.queryKey[0] === k)?.state?.data;
  return { list: q("patchNoteListRefs")?.patchNotes || [], note: q("patchNoteDataRefs")?.patchNote || null };
}

/** lolchess 본문(content) → 구역 [{ t, g }] */
export function lcSecs(content, idx) {
  const secs = [];
  for (const [key, v] of Object.entries(content || {})) {
    const t = clean(key).replace(/\s+-\s+/g, " · ");
    if (LC_DROP.test(t) || /추가 패치 노트$/.test(t)) continue; // 「12월 19일 추가 패치 노트」 = 머리말 글뿐
    const lines = (v?.descs || []).map((x) => clean(String(x))).filter(Boolean);
    // 「제목 줄」 + 「- 줄」 → listTree 와 같은 나무 모양으로 바꿔 groupsOf 를 그대로 씀
    const trees = [];
    let cur = null;
    for (let i = 0; i < lines.length; i++) {
      const L = lines[i], m = L.match(/^-+\s*(.*)$/);
      if (m) { const n = { text: m[1], kids: [] }; if (m[1]) (cur ? cur.kids : trees).push(n); continue; }
      const next = lines[i + 1] || "";
      if (/^-/.test(next)) { cur = { text: L, kids: [] }; trees.push(cur); continue; }
      cur = null;
      // 분류 제목(예 「신규 증강」 다음 줄이 증강 이름, 그 다음이 「- 줄」)은 뺌. 긴 글(버그 설명 같은 문장)은 한 줄로
      if (L.length <= 20 && !/다\.?$/.test(L) && /^-/.test(lines[i + 2] || "")) continue;
      trees.push({ text: L, kids: [] });
    }
    const g = groupsOf(trees, idx);
    if (g.length) secs.push({ t, g });
  }
  return secs;
}

const lineCount = (secs) => (secs || []).reduce((a, s) => a + s.g.reduce((b, g) => b + g.l.length, 0), 0);
const officialUrl = (p) => { const s = slugOf(p); return s ? `${SITE}/ko-kr/news/game-updates/${s}/` : ""; };

/** data 가지의 지난 패치 파일 받기 (모의 실행: PATCH_HIST_DIR 폴더에서 읽음). 없으면 null */
async function loadHistFile(p) {
  if (process.env.PATCH_HIST_DIR) { try { return JSON.parse(fs.readFileSync(path.join(process.env.PATCH_HIST_DIR, p + ".json"), "utf8")); } catch { return null; } }
  const repo = process.env.GITHUB_REPOSITORY || "hong8215/mytft";
  try {
    const r = await fetch(`https://raw.githubusercontent.com/${repo}/data/${histName(p)}?t=${Date.now()}`, { headers: { "Cache-Control": "no-cache" }, signal: AbortSignal.timeout(30e3) });
    return r.ok ? await r.json() : null;
  } catch { return null; }
}

/**
 * 이번 세트 패치 목록과 패치별 변경 (lolchess) → { list: [{ p, d, n, f }], byP: { 패치: { p, d, url, secs } } }
 * prevHist = 지난 판 patchNotes.hist (거기 있던 패치는 data 가지 파일에서 받음). 파일은 HIST_DIR 에 씀 (publish.mjs 가 out/patchnotes/ 로)
 */
export async function lolchessHistory({ setNo, idx, prevHist = [], log = console.log }) {
  const first = await lcNext("/guide/patch-notes");
  const season = "set" + setNo;
  const rows = first.list.filter((x) => x.season === season && x.patchVersion && x.id).sort((a, b) => b.registeredAt - a.registeredAt);
  if (!rows.length) throw new Error(`lolchess 목록에 세트 ${setNo} 패치가 없음`);
  const had = new Set((prevHist || []).map((h) => h.p));
  fs.rmSync(HIST_DIR, { recursive: true, force: true });
  fs.mkdirSync(HIST_DIR, { recursive: true });
  const list = [], byP = {};
  let fetched = 0, reused = 0;
  for (const [i, x] of rows.entries()) {
    const p = x.patchVersion, d = kstDate(new Date(x.registeredAt).toISOString());
    let one = null;
    // 최신 패치(목록 1번)는 목록 페이지에 같이 온 본문을 늘 새로 씀 (패치 중 고쳐질 수 있음). 지난 패치는 data 가지 파일 먼저
    if (i > 0 && had.has(p)) { one = await loadHistFile(p); if (one?.secs) { redirect(one.secs); reused++; } else one = null; }
    if (!one) {
      let note = first.note?.id === x.id ? first.note : null;
      if (!note) { await new Promise((r) => setTimeout(r, 400)); note = (await lcNext(`/guide/patch-notes/${x.id}`).catch((e) => (log("  패치 기록: " + p + " 받기 실패 – " + e.message), null)))?.note; fetched++; }
      if (!note?.content) continue;
      one = { p, d, url: officialUrl(p), secs: lcSecs(note.content, idx) };
    }
    if (!one.secs.length) continue;
    fs.writeFileSync(path.join(HIST_DIR, p + ".json"), JSON.stringify(one));
    byP[p] = one;
    list.push({ p, d, n: lineCount(one.secs), f: histName(p) + "?d=2" }); // ?d=2: 방향 규칙(조정) 바뀜 → 폰에 받아 둔 옛 파일 대신 새로 받게 (12-23)
  }
  log(`  패치 기록(lolchess): 세트 ${setNo} 패치 ${list.length}개 (${list.map((h) => h.p).join("·")}) · 새로 받음 ${fetched + 1}번(목록 포함) · data 가지에서 이어 씀 ${reused}개`);
  return { list, byP };
}

/** 지난 수치 파일: PATCH_SNAP_PREV(파일 경로, 모의 실행) → 없으면 data 가지의 patch_snap.json. 못 받으면 null */
async function loadPrevSnap(log) {
  if (process.env.PATCH_SNAP_PREV) { try { return JSON.parse(fs.readFileSync(process.env.PATCH_SNAP_PREV, "utf8")); } catch { return null; } }
  const repo = process.env.GITHUB_REPOSITORY || "hong8215/mytft";
  try {
    const r = await fetch(`https://raw.githubusercontent.com/${repo}/data/patch_snap.json?t=${Date.now()}`, { headers: { "Cache-Control": "no-cache" }, signal: AbortSignal.timeout(30e3) });
    if (r.status === 404) return null;
    if (!r.ok) throw new Error("HTTP " + r.status);
    return await r.json();
  } catch (e) { log("  패치 수치: 지난 수치 파일 받기 실패 – 이번엔 비교 없이 저장만: " + e.message); return null; }
}

/**
 * collect.mjs 가 부름 → data.json 의 patchNotes 칸 (못 만들면 null). 수치 파일(SNAP_FILE)·지난 패치 파일(HIST_DIR)도 씀
 *  { patch, url, title, date, secs: 이번 패치 변경, stat?: 수치 비교, hist?: [{ p, d, n, f }] (이번 세트 패치들, 최신이 앞), src: "lolchess"|"official" }
 *  - 이번 패치(secs): lolchess 에 이번 패치 번호가 있으면 그것 (b 패치면 b 변경만). 없으면 공식 사이트 글 (예전 방식)
 *  - 앱은 hist 에서 패치를 고르고, 이번 패치가 아니면 data 가지의 f 파일을 받아 보여 줌
 * prev = 지난 판 data.json 의 patchNotes
 * mark(k, api) = 이 칸에 쓰는 유닛·아이템·특성·증강을 사전·아이콘에 넣게 알림
 */
export async function buildPatchNotes({ patch, set, lookup, prev, ko, koName, log = console.log, mark = () => {} }) {
  if (!patch) { log("  패치 변경: 패치 번호가 없어 뺌"); return null; }
  const idx = nameIndex(lookup, koName);
  const setNo = +(String(set).match(/\d+/) || [])[0] || +(String(patch).match(/^\d+/) || [])[0];
  let notes = null, hist = null;
  try { hist = await lolchessHistory({ setNo, idx, prevHist: prev?.hist, log }); }
  catch (e) {
    log("  패치 기록(lolchess) 실패 – 이번 패치는 공식 사이트로: " + e.message);
    // 지난 패치 목록은 data 가지에 있던 파일을 그대로 이어 실음 (안 그러면 이번 판에서 빠져 다음에 다시 받아야 함)
    if (prev?.hist?.length) {
      fs.rmSync(HIST_DIR, { recursive: true, force: true });
      fs.mkdirSync(HIST_DIR, { recursive: true });
      const list = [], byP = {};
      for (const h of prev.hist) {
        if (!h.f) continue;
        const one = await loadHistFile(h.p);
        if (!one?.secs?.length) continue;
        fs.writeFileSync(path.join(HIST_DIR, h.p + ".json"), JSON.stringify(one));
        list.push(h); byP[h.p] = one;
      }
      if (list.length) { hist = { list, byP }; log(`  패치 기록: data 가지의 지난 파일 ${list.length}개 이어 씀`); }
    }
  }
  const lc = hist?.byP[patch];
  if (lc) notes = { url: lc.url, title: `전략적 팀 전투 ${patch} 패치`, date: lc.date || lc.d, secs: lc.secs, src: "lolchess" };
  else {
    // 예전 방식: 공식 사이트 글 (패치 번호가 같고 지난 결과가 온전하면 이어 씀)
    const complete = (p) => p && p.patch === patch && p.src !== "lolchess" && p.secs?.length && !p.en && (!/[a-z]$/i.test(patch) || p.mid > 0);
    if (complete(prev)) { notes = { url: prev.url, title: prev.title, date: prev.date, secs: prev.secs, en: 0, mid: prev.mid, at: prev.at, src: "official" }; log(`  패치 변경: ${patch} 공식 노트는 지난 판(${prev.at || "?"})에서 이어 씀`); }
    else {
      try { notes = { ...(await officialNotes(patch, lookup, { ko, koName, log })), at: new Date(Date.now() + 9 * 3600e3).toISOString().slice(0, 10), src: "official" }; }
      catch (e) {
        log("  패치 변경: 공식 패치 노트 받기 실패 – " + e.message);
        if (prev?.patch === patch && prev.secs?.length) notes = { url: prev.url, title: prev.title, date: prev.date, secs: prev.secs, en: prev.en || 0, mid: prev.mid || 0, at: prev.at, src: prev.src || "official" };
      }
    }
  }
  // ② 수치 비교
  let stat = null;
  try {
    const now = snapshot(lookup, koName);
    const old = await loadPrevSnap(log);
    let base = null;
    if (old && String(old.set) === String(set)) base = old.patch === patch ? old.base || null : { patch: old.patch, s: old.s };
    fs.mkdirSync(path.dirname(SNAP_FILE), { recursive: true });
    fs.writeFileSync(SNAP_FILE, JSON.stringify({ set, patch, s: now, ...(base ? { base } : {}) }));
    if (base?.s) {
      const g = compareSnap(base.s, now, lookup);
      if (g.length) stat = { from: base.patch, g };
    }
    log(`  패치 수치: ${base ? `${base.patch} → ${patch} 비교 ${stat ? stat.g.length + "개 바뀜" : "바뀐 것 없음"}` : "비교할 지난 패치 수치 없음 (이번 것을 저장, 다음 패치부터 비교)"}`);
  } catch (e) { log("  패치 수치 실패 – 빼고 계속: " + e.message); }

  const histList = hist?.list?.length ? hist.list : null;
  if (!notes && !stat && !histList) return null;
  for (const one of [notes, ...Object.values(hist?.byP || {})]) for (const sec of one?.secs || []) for (const g of sec.g) if (g.a) mark(g.k, g.a);
  for (const g of stat?.g || []) mark(g.k, g.a);
  // 이번 패치가 목록에 없으면(lolchess 가 늦음) 앞에 끼워 앱이 고를 수 있게 (내용은 data.json 의 secs)
  if (histList && notes && !histList.some((h) => h.p === patch)) histList.unshift({ p: patch, d: notes.date || "", n: lineCount(notes.secs) });
  const out = { patch, ...(notes ? notes : { secs: [] }), ...(stat ? { stat } : {}), ...(histList ? { hist: histList } : {}) };
  if (!out.en) delete out.en;
  log(`  패치 변경: ${patch} · ${notes ? `${notes.src === "lolchess" ? "lolchess" : "공식 노트"} ${notes.secs.length}구역 ${lineCount(notes.secs)}줄${notes.en ? ` (영문 번역 ${notes.en}구역)` : ""}` : "이번 패치 노트 없음"} · 수치 비교 ${stat ? stat.g.length + "개" : "없음"} · 지난 패치 ${histList ? histList.length : 0}개`);
  return out;
}

// 모의 실행: node tools/patchnotes.mjs [패치] [lookup.json]   — lolchess 목록·지난 패치를 받아 앞부분을 찍음 (tools/raw/patchnotes 에 씀)
if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  const [patch = "19.2b", lk = path.join(ROOT, "tools", "raw", "lookup.json")] = process.argv.slice(2);
  const lookup = JSON.parse(fs.readFileSync(lk, "utf8"));
  const h = await lolchessHistory({ setNo: +patch.split(".")[0], idx: nameIndex(lookup) });
  for (const x of h.list) console.log(`${x.p} · ${x.d} · ${x.n}줄 · ${h.byP[x.p].secs.length}구역`);
  for (const p of h.list.slice(0, 4).map((x) => x.p)) {
    console.log(`\n== ${p}`);
    for (const s of h.byP[p].secs.slice(0, 3)) for (const g of s.g.slice(0, 2)) for (const [line, d] of g.l.slice(0, 2)) console.log(`  [${s.t}] ${d > 0 ? "▲" : d < 0 ? "▼" : "·"} ${g.n ? g.n + (g.k ? `(${g.k})` : "") + " | " : ""}${line}`);
  }
}
