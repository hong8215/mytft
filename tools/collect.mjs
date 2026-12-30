// MyTFT - 통계 데이터 수집기 (원본: FreeWorld TFT)
// 사용법: node tools/collect.mjs [--periods 3,1,7 | --days 3] [--rank EMERALD+] [--skip-icons] [--no-rank-split]
//        node tools/collect.mjs --academy-ko  → TFT Academy 글 번역만 (통계 출처에 요청 없음, 앱 assets data.json 의 academyKo 칸만 바꿈)
// 결과: app/src/main/assets/data.json(가벼운 본 파일) · comps_detail.json(조합 상세), app/src/main/assets/ranks.json(랭크별 통계), app/src/main/assets/icons/*, app/data.properties
//  + 기간별 통계: tools/raw/periods/data-<N>d.json · ranks-<N>d.json (첫 기간 말고 나머지. 앱에 넣지 않고 publish.mjs 가 올림)
//  - 기본은 3일(data.json·ranks.json, 예전 앱과 같은 모양) → 1일 → 7일 순서로 차례로 받음 (요청이 몰리지 않게)
//  - --days N 을 주면 그 기간 하나만 받아 data.json 에 씀 (예전 방식)
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { SEASON } from "./season/config.mjs";
import { loadSeason, liveSetFrom, setNum, newSystems } from "./season/registry.mjs";
import { collectInfo } from "./info.mjs";
import { descText, statText } from "./desc.mjs";
import * as delta from "./delta.mjs";
import { split as splitData, DETAIL_FILE } from "./split.mjs";
import { buildPatchNotes } from "./patchnotes.mjs";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const ASSETS = path.join(ROOT, "app", "src", "main", "assets");
const ICONS = path.join(ASSETS, "icons");
const RAW = path.join(ROOT, "tools", "raw");

const args = process.argv.slice(2);
const arg = (k, d) => { const i = args.indexOf(k); return i >= 0 ? args[i + 1] : d; };
// 받을 기간들: 첫 번째가 기본(data.json·ranks.json), 나머지는 기간별 파일
const PERIODS = (args.includes("--days") ? arg("--days", "3") : arg("--periods", "3,1,7")).split(",").map((x) => +x).filter((x) => x > 0);
const PERIOD_DIR = path.join(ROOT, "tools", "raw", "periods");
// 같은 실행에서 만든 파일은 날짜·시각을 똑같이 적음 (앱이 기간 파일이 기본 파일과 짝인지 날짜+시각으로 확인)
const RUN_NOW = new Date();
const RUN_DATE = `${RUN_NOW.getFullYear()}-${String(RUN_NOW.getMonth() + 1).padStart(2, "0")}-${String(RUN_NOW.getDate()).padStart(2, "0")}`;
const RUN_TIME = new Date(RUN_NOW.getTime() + 9 * 3600e3).toISOString().slice(11, 16);
// 기간과 상관없는 자료는 한 번만 받아 다음 기간에 다시 씀 (조합 상세는 원본이 기간 인자를 받지 않음)
const ONCE = {};
const once = (k, fn) => (ONCE[k] ||= fn());
// data 가지의 직전 판들 [최신 판, 그 앞 판(전날 마지막)] — 어제 대비 변화와 증강 통계 이어 쓰기에 씀. 한 번만 받음, 못 받으면 빈 목록
const prevData = () => once("prevData", () => delta.loadPrevs().catch((e) => (console.warn("  직전 데이터 받기 실패:", hide(e.message)), [])));
const RANKS = {
  "ALL": "IRON,BRONZE,SILVER,GOLD,PLATINUM,EMERALD,DIAMOND,MASTER,GRANDMASTER,CHALLENGER",
  "PLATINUM+": "PLATINUM,EMERALD,DIAMOND,MASTER,GRANDMASTER,CHALLENGER",
  "EMERALD+": "EMERALD,DIAMOND,MASTER,GRANDMASTER,CHALLENGER",
  "DIAMOND+": "DIAMOND,MASTER,GRANDMASTER,CHALLENGER",
  "MASTER+": "MASTER,GRANDMASTER,CHALLENGER",
};
const RANK_LABEL = arg("--rank", "EMERALD+"); // 시즌 기능·아이템·조합 기본 통계의 기준 티어
const RANK = RANKS[RANK_LABEL] || RANK_LABEL;
// 예전 앱이 고르던 다른 티어 (조합 통계만, data.json 의 rk). 랭크별 통계를 더해서 만들고, 모자라면 따로 받음
const EXTRA_RANKS = ["PLATINUM+", "DIAMOND+", "MASTER+"].filter((r) => r !== RANK_LABEL);
// 랭크별 통계 (ranks.json): 한 랭크씩 차례로 받아 앱에서 고른 랭크끼리 더함
const TIERS = RANKS.ALL.split(",");
const RANK_SPLIT = !args.includes("--no-rank-split");
const SKIP_ICONS = args.includes("--skip-icons");
const QUEUE = "1100";

// 통계 데이터를 받는 곳(도메인)은 코드에 적지 않고 환경 변수 FW_SOURCE로 받음
//  - GitHub Actions: 저장소 Secrets의 FW_SOURCE
//  - 내 PC: tools/source.local (git에 올리지 않음) 한 줄에 도메인만 적어 둠
const SRC = (process.env.FW_SOURCE || (fs.existsSync(new URL("./source.local", import.meta.url)) ? fs.readFileSync(new URL("./source.local", import.meta.url), "utf8") : "")).trim();
const ACAD_ONLY = args.includes("--academy-ko");
if (!SRC && !ACAD_ONLY) { console.error("FW_SOURCE(데이터 도메인)가 없습니다. 환경 변수나 tools/source.local에 적어 주세요."); process.exit(1); }
const SRC_NAME = SRC.split(".")[0];
// 출력에 출처 주소가 찍히지 않게 가림
const hide = (m) => (SRC ? String(m).split(SRC).join("(출처)") : String(m));

const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";
const HEAD = { "User-Agent": UA, Origin: `https://www.${SRC}`, Referer: `https://www.${SRC}/`, Accept: "application/json" };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
// 요청마다 제한 시간 (원본 사이트가 응답 없이 붙잡고 있어도 다시 시도로 넘어가게)
const TIMEOUT_MS = 60e3;
// 빈 자료 막기: 조합이 이보다 적거나 판 수가 0이면 저장·발행하지 않고 멈춤 (지난 판을 그대로 둠)
const MIN_COMPS = 10;
// GitHub Actions 화면에 경고·오류로 따로 보이게 (내 PC에서는 그냥 글자)
const GHA = !!process.env.GITHUB_ACTIONS;
const warnBox = (m) => console.warn((GHA ? "::warning::" : "경고: ") + hide(m));
const API = `https://api-hc.${SRC}/tft-comps-api`;
const STAT = `https://api-hc.${SRC}/tft-stat-api`;
const compsStatsUrl = (days) => `${API}/comps_stats?queue=${QUEUE}&patch=current&days=${days}&rank=${RANK}&permit_filter_adjustment=true`;
// 라이브 세트 (수집 처음에 detectLive 가 정함): { set, games, why, fallback }
let LIVE = null;
// 새 세트(세트 파일 없음)일 때 사람이 볼 알림 자료 — workflow 가 이슈 본문으로 씀 (tools/season/issue.mjs)
const NEW_SEASON_FILE = path.join(RAW, "new-season.json");

async function getJson(url, tries = 3) {
  for (let t = 1; t <= tries; t++) {
    try {
      const r = await fetch(url, { headers: HEAD, signal: AbortSignal.timeout(TIMEOUT_MS) });
      if (!r.ok) throw new Error("HTTP " + r.status);
      return await r.json();
    } catch (e) {
      if (t === tries) throw new Error(url + " -> " + e.message);
      await sleep(1500 * t);
    }
  }
}
function saveRaw(name, obj) {
  fs.mkdirSync(RAW, { recursive: true });
  fs.writeFileSync(path.join(RAW, name), JSON.stringify(obj));
}
// ---------- 한글화 ----------
// 라이엇 한국어 데이터에 영어로 남은 특성 이름 (이번 시즌 것은 시즌 파일의 koNames 에서 채움)
let KO_NAMES = {};
const koName = (n) => { let r = n || ""; for (const [e, k] of Object.entries(KO_NAMES)) r = r.split(e).join(k); return r; };
// 프로 팁 등 영어 문장 번역 (결과는 tools/translations.json 에 저장해 다음부터 재사용)
const TR_FILE = path.join(ROOT, "tools", "translations.json");
const trCache = fs.existsSync(TR_FILE) ? JSON.parse(fs.readFileSync(TR_FILE, "utf8")) : {};
// 영어 게임 용어 → 공식 한글 이름 (번역 전에 바꿔서 챔피언/특성 이름이 정확히 나오게)
let GAME_TERMS = [], SHORT_TERMS = [];
function setGameTerms(lookup) {
  const m = new Map(), sh = new Map();
  for (const arr of [lookup.units, lookup.traits, lookup.items, lookup.augments])
    // 한국 클라에서도 영어로 나오는 이름(True Damage 등)은 koName 으로 한글 표기가 된 것만 씀
    //  같은 영어 이름이면 앞의 것(유닛 > 특성 > 아이템 > 증강)을 씀 — 예: Ionic Spark 는 특성 「이온 스파크」(아이템 「이온 충격기」 아님)
    for (const x of arr || []) {
      if (!x.en_name || !x.name || !/[가-힣]/.test(koName(x.name))) continue;
      if (x.en_name.length >= 3) { if (!m.has(x.en_name.toLowerCase())) m.set(x.en_name.toLowerCase(), koName(x.name)); }
      else if (arr === lookup.units && /^[A-Z][a-z]$/.test(x.en_name)) sh.set(x.en_name, koName(x.name)); // 두 글자 유닛(Vi 등)은 대소문자까지 같을 때만
    }
  GAME_TERMS = [...m.entries()].sort((a, b) => b[0].length - a[0].length);
  SHORT_TERMS = [...sh.entries()];
}
// 번역 전에 영어 그대로 고쳐 쓰는 말 (번역기가 문장 짜임을 맞추도록 자리표시 대신 쉬운 영어로)
const PRE_EN = [
  [/\bslamm(?:ed|ing)\b/gi, "built"], [/\bslams?\b/gi, "build"], [/\bitemiz(?:e|ing)\b/gi, "give items to"], [/\bitemized\b/gi, "given items"],
  [/\becon(?:omy)? up\b/gi, "save gold"], [/\bhigh[- ]cap\b/gi, "high ceiling"], [/(?<!max[- ]?)\bcaps\b/gi, "completes"], [/(?<!max[- ]?)\bcapped\b/gi, "completed"], [/(?<![Mm]ax[- ]?)\bCap\b(?! [A-Z])/g, "Complete"], [/(?<!max[- ]?)\bcap\b/gi, "complete"],
  [/\bpush(?:ing)? (?:your )?levels?\b/gi, "level up"], [/\bpush (?:to )?(\d)\b/gi, "level up to $1"], [/\bLevel to (\d)\b/gi, "Reach level $1"],
  [/\bthe lobby spikes\b/gi, "the lobby gets stronger"],
  // flex: 「유연」으로 옮기면 어색해서(12-30 사용자) 뜻대로 풀어 씀 — 바꿔 넣기·자유 자리
  [/\b(is|are) (?:very )?flexible\b/gi, "$1 interchangeable"], [/\bflexibly\b/gi, "freely"], [/\bflex(?:ible)? (spots?|slots?)\b/gi, "free $1"],
  [/\bflex(?:ing)? in\b/gi, "add in"], [/\bflex unit\b/gi, "swap unit"], [/\bflex\b/gi, "swap in"],
];
// 줄임말·다른 표기 → 게임 자료의 영어 이름 (뒤에서 공식 한글로 바뀜)
const ALIAS = [
  [/\bJuggs?\b/g, "Juggernaut"], [/\bVlad(?:dies)?\b/g, "Vladimir"], [/(?<!Dr\. )\bMundo\b/g, "Dr. Mundo"], [/\bRenata\b(?! Glasc)/g, "Renata Glasc"],
  [/\bGuinsoo(?:'s)?\b(?! ?'?s? Rageblade)/gi, "Guinsoo's Rageblade"], [/(?<!Guinsoo's )\bRageblade\b/gi, "Guinsoo's Rageblade"], [/\bRed-Buff\b/gi, "Red Buff"], [/\bTF\b/g, "Twisted Fate"],
];
const esc = (x) => x.replace(/[.*+?^${}()|[\]\\]/g, (c) => "\\" + c);
// 번역 전에 게임 용어를 자리표시(ZQ0QZ)로 바꿔 번역기가 건드리지 못하게 하고, 끝나면 한글 이름으로 되돌림
const RULES = [
  [/\bLvl\.?\s*(\d+)\s*re-?roll(ing)?\b/gi, "$1레벨 리롤"], [/\bLvl\.?\s*(\d+)\s*(push|fast)\b/gi, "빠른 $1레벨"],
  [/\bLvl\.?\s*(\d+)/gi, "레벨 $1"], [/\bre-?roll(ing|s)?\b/gi, "리롤"], [/\bunlocks?\b(?=\s*:)/gi, "해금"],
  [/\bitems?\b/gi, "아이템"], [/\bemblems?\b/gi, "상징"], [/\bw\/\s*/gi, "+ "],
  // TFT Academy 글에 자주 나오는 말 (한국 커뮤니티 표현). 번역 캐시에 있는 옛 문장은 그대로라 다른 번역은 안 바뀜
  [/\bTRUE\s*DMG\b/gi, "트루 데미지"], [/\bHearsteel\b/gi, "하트스틸"],
  [/\blose[- ]?streak(?:s|ing)?\b/gi, "연패"], [/\bwin[- ]?streak(?:s|ing)?\b/gi, "연승"],
  [/\bmax[- ]?cap\b/gi, "최종 완성"], [/\bRE\/ROLL\b/g, "리롤"],
  [/\b([AB])-side\b/g, "$1안"], [/\b(\d)[- ]?Costs?\b/gi, "$1코스트"], [/\bFast\s*(\d)\b/gi, "빠른 $1레벨"], [/\b(\d)\s*-?star\b/gi, "$1성"],
  [/\bslow[- ]?roll(?:s|ing|ed)?\b/gi, "천천히 리롤"], [/\broll[- ]?downs?\b/gi, "리롤"], [/\bstats?\b/gi, "스탯"], [/\bBIS\b/g, "최적템"],
  [/\banti-?heal\b/gi, "치유 감소"], [/\bgold\b/gi, "골드"], [/\baugments?\b/gi, "증강"], [/\bcarousel\b/gi, "공동 선택"],
  [/\bStage\s*(\d)\b/gi, "스테이지 $1"], [/\b(\d)\*/g, "$1성"], [/\becon\b/gi, "경제"], [/\bHP\b/g, "체력"],
  [/\broll(?:s|ing|ed)?\b/gi, "리롤"], [/\bfront-?line(?:rs?|s)?\b/gi, "앞라인"], [/\bback-?line(?:rs?|s)?\b/gi, "뒷라인"],
  [/\bcarr(?:y|ies)\b/gi, "캐리"], [/\btanks?\b/gi, "탱커"], [/\bsac(?:rifice)?(?:s|d|ed|ing)?\b/gi, "체력 내주기"],
];
function protect(text) {
  const keep = [];
  let t = text;
  for (const [re, to] of PRE_EN) t = t.replace(re, to);
  for (const [re, to] of ALIAS) t = t.replace(re, to);
  for (const [re, to] of RULES) t = t.replace(re, (...m) => { const v = to.replace(/\$(\d)/g, (_, i) => m[+i] || ""); keep.push(v); return "ZQ" + (keep.length - 1) + "QZ"; });
  for (const [en, k] of GAME_TERMS)
    t = t.replace(new RegExp("(?<![A-Za-z])" + esc(en) + "s?(?![A-Za-z])", "gi"), () => { keep.push(k); return "ZQ" + (keep.length - 1) + "QZ"; }); // 복수형(Arcanists 등)도
  for (const [en, k] of SHORT_TERMS)
    t = t.replace(new RegExp("(?<![A-Za-z])" + esc(en) + "(?![A-Za-z])", "g"), () => { keep.push(k); return "ZQ" + (keep.length - 1) + "QZ"; });
  return { t, keep };
}
// 되돌린 이름 바로 뒤 조사를 받침에 맞게 (번역기는 자리표시 뒤 조사를 짐작으로 붙임: 이블린를 → 이블린을)
const JOSA = [["을", "를"], ["이", "가"], ["은", "는"], ["과", "와"], ["으로", "로"]];
function josa(word, j) {
  const c = word.charCodeAt(word.length - 1);
  if (!j || c < 0xac00 || c > 0xd7a3) return j || "";
  const jong = (c - 0xac00) % 28, p = JOSA.find((x) => x.includes(j));
  if (!p) return j;
  if (p[0] === "으로") return jong === 0 || jong === 8 ? "로" : "으로";
  return jong ? p[0] : p[1];
}
const restore = (t, keep) => t.replace(/ZQ\s*(\d+)\s*QZ(?:(으로|을|를|이|가|은|는|과|와|로)(?![가-힣]))?/gi, (_, i, j) => { const w = keep[+i] ?? ""; return w + josa(w, j); });
const POST = [["스왑 유닛", "교체 유닛"], ["상호 교환 가능합니다", "바꿔 넣어도 됩니다"], ["상호 교환이 가능하므로", "바꿔 넣어도 되므로"], ["상호 교환이 가능합니다", "바꿔 넣어도 됩니다"], ["재굴림", "리롤"], ["잠금 해제", "해금"], ["롤다운", "리롤"]];
async function ko(text) {
  if (!text || !/[A-Za-z]{3,}/.test(text)) return text;
  if (trCache[text]) return trCache[text];
  const { t: pre, keep } = protect(text);
  if (!/[A-Za-z]{3,}/.test(pre.replace(/ZQ\d+QZ/g, ""))) { const r = restore(pre, keep); trCache[text] = r; return r; }
  try {
    const r = await fetch("https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=ko&dt=t&q=" + encodeURIComponent(pre), { headers: { "User-Agent": UA }, signal: AbortSignal.timeout(15e3) });
    if (!r.ok) throw new Error(r.status);
    const j = await r.json();
    let out = restore((j[0] || []).map((x) => x[0]).join(""), keep);
    for (const [a, b] of POST) out = out.split(a).join(b);
    if (out) { trCache[text] = out; return out; }
  } catch (e) { console.warn("  번역 실패:", e.message); }
  return restore(pre, keep);
}
// ---------- TFT Academy 글 번역 (앱의 TFT Academy 화면용) ----------
// 앱은 가이드를 폰에서 직접 받고(AcademyComps.java), 영어 글은 이 표 academyKo {영어 원문: 한글} 로 바꿔 보여 줌 (표에 없는 새 글은 영어 그대로)
//  - 글은 앱과 똑같이 태그를 뺀 모양(AcademyComps.plain)을 열쇠로 씀
//  - 번역은 ko() 와 같은 캐시(translations.json)를 써서 새로 생긴 글만 실제로 번역함
//  - 증강 이름: 우리 자료(augs)에 없는 추천 증강은 게임 자료에서 한글 이름을 찾아 {api 이름: 한글} 로 같이 넣음
const ACAD_API = "https://tftacademy.com/api/tierlist/comps?set=";
const acadPlain = (s) => String(s || "").replace(/<br\s*\/?>|<\/p>|<\/li>/gi, "\n").replace(/<[^>]+>/g, "")
  .split("&nbsp;").join(" ").split("&amp;").join("&").split("&lt;").join("<").split("&gt;").join(">").split("&quot;").join("\"").split("&#39;").join("'")
  .replace(/[ \t]+/g, " ").replace(/\s*\n\s*/g, "\n").trim();
const acadArr = (v) => { if (Array.isArray(v)) return v; if (typeof v === "string" && v.trim().startsWith("[")) try { return JSON.parse(v); } catch { } return []; };
/** set: 세트 번호, augName(api): 우리 자료에 없는 증강의 한글 이름(없으면 ""), known(api): 우리 자료에 있는 증강인지 */
async function buildAcademyKo(set, { augName = () => "", known = () => true, log = console.log } = {}) {
  const r = await fetch(ACAD_API + set, { headers: { "User-Agent": UA, Accept: "application/json" }, signal: AbortSignal.timeout(30e3) });
  if (!r.ok) throw new Error("HTTP " + r.status);
  const guides = ((await r.json()).guides || []).filter((g) => g && g.isPublic !== false && g.compSlug);
  const texts = new Set(), augs = new Set();
  for (const g of guides) {
    // 제목은 영어 그대로 보여 줌(12-30 사용자) — 번역은 팁·스타일만
    for (const t of [g.augmentsTip, g.style]) { const p = acadPlain(t); if (p) texts.add(p); }
    const tips = acadArr(g.tips);
    if (tips.length) for (const t of tips) { const p = acadPlain(typeof t === "string" ? t : t?.tip); if (p) texts.add(p); }
    else if (typeof g.tips === "string") { const p = acadPlain(g.tips); if (p) texts.add(p); }
    for (const a of acadArr(g.augments)) { const api = typeof a === "string" ? a : a?.apiName; if (api && !a?.disabled && !known(api)) augs.add(api); }
  }
  const out = {};
  let fresh = 0, fail = 0;
  for (const t of texts) {
    const isNew = !trCache[t];
    await ko(t);
    // 번역에 성공해 캐시에 든 것만 (실패해 반쯤 영어인 글은 넣지 않고 다음 수집 때 다시)
    if (trCache[t] && trCache[t] !== t) out[t] = trCache[t]; else if (/[A-Za-z]{3,}/.test(t)) fail++;
    if (isNew && trCache[t]) { fresh++; await sleep(400); } // 실제로 번역한 것만 간격을 둠
  }
  for (const a of augs) { const n = augName(a); if (n && /[가-힣]/.test(n)) out[a] = n; }
  log(`  TFT Academy 번역: 가이드 ${guides.length}개 · 글 ${texts.size}개 (새로 번역 ${fresh}개, 못 한 것 ${fail}개) · 우리 자료에 없는 증강 ${augs.size}개 중 이름 찾음 ${Object.keys(out).filter((x) => augs.has(x)).length}개`);
  return out;
}
const r2 = (x) => Math.round(x * 100) / 100;
const r3 = (x) => Math.round(x * 1000) / 1000;
const splitList = (s, sep) => (s ? s.split(sep).map((x) => x.trim()).filter(Boolean) : []);

/**
 * 한 기간을 수집. overlay=false: data.json·ranks.json(앱에 들어가는 기본, 예전 모양 그대로)
 * overlay=true: 기간에 따라 바뀌는 통계만 담은 data-<N>d.json(앱이 기본 data.json 위에 덧씌움) + ranks-<N>d.json
 */
async function main(DAYS, overlay = false) {
  console.log(`\n===== 지난 ${DAYS}일 ${overlay ? "(기간별 파일)" : "(기본)"} =====`);
  console.log(`[1/5] 기본 데이터 받는 중 (랭크 ${RANK_LABEL}, 지난 ${DAYS}일)`);
  // 이번 세트 = 라이브 통계의 세트 (detectLive). 세트 파일(tools/season/set<번호>.mjs)이 없으면 직전 세트 파일을 이어 쓰고 기능마다 검사
  const SET = LIVE.set;
  const S = await once("season", () => loadSeason(SET));
  const season = S.mod;
  const carry = (ONCE.carry ||= { kept: [], hidden: S.skip.map((x) => ({ ...x, name: S.mod.features?.[x.id]?.name || x.id })) });
  let seasonFeats = S.list.filter((f) => !carry.hidden.some((h) => h.id === f))
    // 기간별 파일에는 랭크별 통계가 있는 기능(= 기간에 따라 숫자가 바뀌는 것, 예: 콜라보)만. 보상표 같은 고정 자료는 기본 파일에만
    .filter((f) => !overlay || season.features[f].rank);
  KO_NAMES = season.koNames || {};
  // 추천 아이템에서 뺄 것 (시즌 파일의 notRecommended)
  const NOT_RECOMMENDED = new Set(season.notRecommended || []);
  const statQuery = `queue=${QUEUE}&patch=current&days=${DAYS}&rank=${RANK}&permit_filter_adjustment=true`;
  let [lookup, compsData, compsStats, patch, seasonRaw, augTiers, itemStats, unitItems, compAugTiers, unitDist, earlyRaw] = await Promise.all([
    once("lookup", () => getJson(`https://data.${SRC}/lookups/TFTSet${SET}_latest_ko_kr.json`).catch(async () => {
      // 세트가 바뀌면 latest 파일 이름이 바뀌므로 comps_data의 세트명을 보고 다시 시도
      const cd = await getJson(`${API}/comps_data?queue=${QUEUE}`);
      return getJson(`https://data.${SRC}/lookups/${cd.tft_set}_latest_ko_kr.json`);
    })),
    once("compsData", () => getJson(`${API}/comps_data?queue=${QUEUE}`)),
    once(`compsStats${DAYS}`, () => getJson(compsStatsUrl(DAYS))),
    once("patch", () => getJson(`${STAT}/patch`).catch(() => null)),
    Promise.all(seasonFeats.map((f) => season.features[f].fetch({ getJson, STAT, statQuery, setNo: SET }))),
    once("augTiers", () => getJson(`${STAT}/augments_tiers`).catch(() => null)),
    getJson(`${STAT}/items_matches?queue=${QUEUE}&patch=current&days=${DAYS}&rank=${RANK}&permit_filter_adjustment=true`).catch(() => null),
    once("unitItems", () => getJson(`${API}/unit_items_processed`).catch(() => null)),
    // 조합별 추천 증강 (하루 1번이면 충분, 기간 인자 없음). 실패하면 그 칸만 빠짐
    once("compAugTiers", () => getJson(`${API}/comp_augment_tiers`).catch((e) => (console.warn("  조합별 추천 증강 실패 – 빼고 계속:", hide(e.message)), null))),
    // 유닛 아이템 개수별 성적 (기본 기간·기본 랭크만)
    overlay ? null : getJson(`${STAT}/units_distribution?${statQuery}`).catch((e) => (console.warn("  아이템 개수별 성적 실패 – 빼고 계속:", hide(e.message)), null)),
    // 초반 조합 (2·3단계 보드, 기간 인자 없음 → 기본 파일만). 다른 주소(api.)에 있음
    overlay ? null : once("early", () => getJson(`https://api.${SRC}/tft-early-comps/comps_overview`).catch((e) => (console.warn("  초반 조합 실패 – 빼고 계속:", hide(e.message)), null))),
  ]);
  // ---------- 필수 칸 확인 (패치 번호·증강 티어·유닛 아이템·아이템 통계) ----------
  //  세 번 다 실패해 비었으면 직전 발행본(data 가지 data.json, 같은 세트)의 그 칸을 이어 쓰고 경고를 남김. 이어 쓸 것도 없으면 멈춤(exit 1, 지난 판 그대로)
  //  패치·증강 티어·유닛 아이템은 기간 인자가 없어 기본 기간에서 한 번 정한 것을 기간별 파일도 같이 씀 (once)
  const reused = new Set(); // 이번 파일에서 이어 쓴 칸 (meta.reused 로 남김)
  // 직전 발행본 [최신 판, 그 앞 판] 중 같은 세트(sameDays 면 같은 기간·랭크까지)인 것들
  const prevSame = async (sameDays) => (await prevData()).filter((p) => p?.meta && String(p.meta.set) === String(compsData.tft_set)
    && (!sameDays || (+p.meta.days === +DAYS && p.meta.rank === RANK_LABEL)));
  const reuse = (key, label, pick) => (reused.add(key), once("reuse:" + key, async () => {
    let p = null, v = null;
    for (const x of await prevSame(false)) if ((v = pick(x))) { p = x; break; }
    if (!v) throw new Error(`${label}을(를) 세 번 다 못 받았고 이어 쓸 직전 발행본도 없음 – 저장하지 않고 멈춤`);
    warnBox(`${label}을(를) 못 받아 직전 발행본(${p.meta.date} ${p.meta.time || ""})의 것을 이어 씀`);
    return v;
  }));
  // 이어 쓴 값은 원본 응답과 같은 모양으로 만들어 아래 계산을 그대로 탐
  if (!patch) patch = await reuse("patch", "패치 번호", (p) => p.meta.patch && { patch: String(p.meta.patch) });
  if (!augTiers?.content?.content?.tierList?.length) augTiers = await reuse("augTier", "증강 티어", (p) => {
    const by = {};
    for (const x of p.augTier || []) if (x?.a && x.t) (by[x.t] ||= []).push({ id: x.a });
    return Object.keys(by).length && { content: { content: { tierList: Object.entries(by).map(([label, content]) => ({ label, content })) } } };
  });
  if (!unitItems?.units || !Object.keys(unitItems.units).length) unitItems = await reuse("unitItems", "유닛 아이템", (p) => {
    const units = {};
    for (const [u, v] of Object.entries(p.unitInfo || {})) units[u] = { avg: v.avg, pick: v.pick, count: v.n, items: (v.items || []).map((itemName) => ({ itemName })) };
    const itemNames = {};
    for (const x of p.itemTier || []) itemNames[x.i] = { units: (x.u || []).map((unit) => ({ unit })) };
    return Object.keys(units).length && { units, itemNames };
  });
  // 아이템 통계는 기간마다 다름 → 기본 기간만 직전 발행본(같은 기간·랭크)의 itemTier 를 이어 씀. 기간별 파일은 이 기간만 빼고 계속
  let itemTierReuse = null;
  if (!itemStats?.results?.length) {
    if (overlay) throw new Error("아이템 통계를 세 번 다 못 받음 – 이 기간 파일은 만들지 않음");
    const p = (await prevSame(true)).find((x) => x.itemTier?.length);
    if (!p) throw new Error("아이템 통계를 세 번 다 못 받았고 이어 쓸 직전 발행본(같은 세트·기간·랭크)도 없음 – 저장하지 않고 멈춤");
    warnBox(`아이템 통계를 못 받아 직전 발행본(${p.meta.date} ${p.meta.time || ""})의 아이템 티어를 이어 씀`);
    itemTierReuse = p.itemTier; reused.add("itemTier");
  }

  // ---------- 랭크별 통계: 한 랭크씩 차례로 (몰리지 않게 쉬어 가며). 실패한 랭크는 빼고 계속 ----------
  const perRank = {};
  if (RANK_SPLIT) {
    console.log(`  랭크별 통계 받는 중 (${TIERS.length}개 랭크, 랭크마다 ${3 + seasonFeats.filter((f) => season.features[f].rank).length}번 요청)`);
    for (const t of TIERS) {
      const q = `queue=${QUEUE}&patch=current&days=${DAYS}&rank=${t}&permit_filter_adjustment=true`;
      try {
        const cs = await getJson(`${API}/comps_stats?${q}`); await sleep(300);
        const im = await getJson(`${STAT}/items_matches?${q}`); await sleep(300);
        const um = await getJson(`${STAT}/units_matches?${q}`); await sleep(300);
        const fx = {};
        for (const f of seasonFeats) {
          const rk = season.features[f].rank;
          if (!rk) continue;
          fx[f] = await rk.fetch({ getJson, STAT, statQuery: q }); await sleep(300);
        }
        perRank[t] = { cs, im, um, fx };
        process.stdout.write(`  ${t} 받음\r`);
      } catch (e) { console.warn(`  랭크 ${t} 실패 – 이 랭크만 빼고 계속:`, hide(e.message)); }
    }
    console.log(`  랭크별 통계 ${Object.keys(perRank).length}/${TIERS.length}개 랭크 받음        `);
    if (Object.keys(perRank).length && Object.keys(perRank).length < TIERS.length)
      warnBox(`랭크별 통계가 일부 랭크만 받아짐 (빠진 랭크: ${TIERS.filter((t) => !perRank[t]).join(", ")}) – 이번엔 ranks 파일을 쓰지 않음 (앱은 랭크 하나 방식으로 동작)`);
  }
  // 랭크별 조합 통계를 더한 places (판 수 9칸째 포함) — 예전 티어 묶음(rk)과 검산에 씀
  const sumComps = (tiers) => {
    if (!tiers.every((t) => perRank[t])) return null;
    const out = { "": [0] };
    for (const t of tiers) for (const s of perRank[t].cs.results || []) {
      if (s.cluster === "") { out[""][0] += s.places[0]; continue; }
      const a = (out[s.cluster] ||= Array(9).fill(0));
      s.places.slice(0, 9).forEach((v, i) => (a[i] += v));
    }
    return { results: Object.entries(out).map(([cluster, places]) => ({ cluster, places })) };
  };
  const extraStats = {};
  for (const r of EXTRA_RANKS) {
    extraStats[r] = sumComps(RANKS[r].split(","))
      || await getJson(`${API}/comps_stats?queue=${QUEUE}&patch=current&days=${DAYS}&rank=${RANKS[r]}&permit_filter_adjustment=true`).catch(() => null);
  }
  if (!overlay) { // 원본 보관은 기본 기간만
    saveRaw("items.json", itemStats); saveRaw("unit_items.json", unitItems);
    seasonFeats.forEach((f, i) => saveRaw(`${f}.json`, seasonRaw[i])); saveRaw("augtiers.json", augTiers);
    saveRaw("comp_aug_tiers.json", compAugTiers); saveRaw("units_distribution.json", unitDist); saveRaw("early_comps.json", earlyRaw);
    saveRaw("lookup.json", lookup); saveRaw("comps_data.json", compsData); saveRaw("comps_stats.json", compsStats); saveRaw("patch.json", patch);
  }

  setGameTerms(lookup);
  const set = compsData.tft_set;
  const clusterId = compsData.cluster_id;
  const details = compsData.results.data.cluster_details;

  // ---------- 사전 (유닛 / 특성 / 아이템 / 증강) ----------
  const unitBy = {}; for (const u of lookup.units) { unitBy[u.apiName] = u; for (const a of u.assetNames || []) unitBy[a] = unitBy[a] || u; }
  // 원본 데이터는 같은 특성을 대소문자만 다르게 쓰기도 함 (예: DA_OceanSong / DA_Oceansong) → 대소문자 무시
  const traitRaw = {}, traitLow = {};
  for (const t of lookup.traits) { traitRaw[t.apiName] = t; traitLow[t.apiName.toLowerCase()] = t; }
  const traitBy = new Proxy(traitRaw, { get: (o, k) => (typeof k === "string" ? o[k] ?? traitLow[k.toLowerCase()] : o[k]) });
  const canonT = (k) => traitBy[k]?.apiName || k;
  const itemBy = {}; for (const i of [...lookup.items, ...(lookup.armory_items || [])]) itemBy[i.apiName] = i;
  const augBy = {}; for (const a of lookup.augments) augBy[a.apiName] = a;
  const isEmblem = (it) => !!it && ((it.tags || []).includes("Emblem") || (it.apiName || "").includes("Emblem"));

  // 전체 증강 티어 (전문가 선정)
  const augTier = {};
  for (const t of augTiers?.content?.content?.tierList || []) for (const x of t.content || []) if (x?.id && !(x.id in augTier)) augTier[x.id] = t.label;
  const tierRank = (l) => ({ S: 0, A: 1, B: 2, C: 3, D: 4 }[l] ?? 9);
  const usedUnits = new Set(), usedTraits = new Set(), usedItems = new Set(), usedAugs = new Set();
  const U = (a) => { if (unitBy[a]) usedUnits.add(a); return a; };
  const uL = [], tL = [], uMap = {}, tMap = {};
  const uIdx = (a) => (a in uMap ? uMap[a] : (uL.push(a), (uMap[a] = uL.length - 1)));
  const tIdx = (a) => (a in tMap ? tMap[a] : (tL.push(a), (tMap[a] = tL.length - 1)));
  const I = (a) => { if (itemBy[a]) usedItems.add(a); return a; };

  // ---------- 통계 (필터 적용) ----------
  const stats = {}; let totalGames = 0;
  for (const s of compsStats.results) {
    if (s.cluster === "") { totalGames = s.places[0]; continue; }
    const p = s.places, n = p[8];
    if (!n) continue;
    stats[s.cluster] = {
      count: n,
      avg: p.slice(0, 8).reduce((a, v, i) => a + v * (i + 1), 0) / n,
      win: p[0] / n,
      top4: (p[0] + p[1] + p[2] + p[3]) / n,
      places: p.slice(0, 8),
    };
  }

  // 티어별 조합 통계: { 티어: { 게임 수, 조합별 [평균, 선택률, 승률, 순방, 판수] } }
  const rankStats = {};
  for (const [r, cs] of Object.entries(extraStats)) {
    if (!cs?.results) continue;
    let tg = 0; const m = {};
    for (const s of cs.results) {
      if (s.cluster === "") { tg = s.places[0]; continue; }
      const p = s.places, n = p[8];
      if (!n) continue;
      m[s.cluster] = [p.slice(0, 8).reduce((a, v, i) => a + v * (i + 1), 0) / n, n, p[0] / n, (p[0] + p[1] + p[2] + p[3]) / n];
    }
    if (tg) rankStats[r] = { tg, m };
  }

  // ---------- 조합 상세 ----------
  const ids = Object.keys(details);
  const comps = [];
  // 조합 상세는 원본이 기간 인자를 받지 않아(1·3·7일 모두 같은 값) 처음 한 번만 받고 다음 기간에 다시 씀
  const dets = (ONCE.dets ||= {});
  console.log(`[2/5] 조합 상세 ${ids.filter((id) => !dets[id]).length}개 받는 중${overlay ? " (나머지는 앞 기간에서 받은 것)" : ""}`);
  let k = 0;
  for (const id of ids) {
    k++;
    if (dets[id]) continue;
    try {
      dets[id] = (await getJson(`${API}/comp_details?comp=${id}&cluster_id=${clusterId}`)).results;
      saveRaw(`detail_${id}.json`, dets[id]);
    } catch (e) { console.warn("  상세 실패:", id, hide(e.message)); dets[id] = {}; }
    process.stdout.write(`  ${k}/${ids.length}\r`);
    await sleep(250);
  }
  // 특성 단계별 필요 인원. 라이엇 데이터에 기준이 없는 특성(예: 비치 팝)은
  // 모든 조합의 선택지에서 그 단계일 때 가장 흔한 유닛 수로 추정
  const unitCount = (o) => {
    const cnt = {};
    for (const u of splitList(o.units_list, "&")) for (const t of unitBy[u]?.traitApiNames || []) cnt[t.toLowerCase()] = (cnt[t.toLowerCase()] || 0) + 1;
    return cnt;
  };
  const seen = {};
  for (const id of ids) for (const lv in dets[id].options || {}) for (const o of dets[id].options[lv] || []) {
    const cnt = unitCount(o);
    for (const x of splitList(o.traits_list, "&")) {
      const m = x.match(/^(.*)_(\d+)$/); if (!m) continue;
      const key = m[1].toLowerCase() + "_" + m[2], c = cnt[m[1].toLowerCase()] || 0;
      ((seen[key] ||= {})[c] = (seen[key][c] || 0) + o.count);
    }
  }
  const needUnits = (trait, lv) => {
    const known = (traitBy[trait]?.effects || [])[lv - 1]?.minUnits || 0;
    if (known > 0) return known;
    const h = seen[trait.toLowerCase() + "_" + lv];
    if (!h) return 0;
    return +Object.entries(h).sort((a, b) => b[1] - a[1])[0][0];
  };
  k = 0;
  for (const id of ids) {
    k++;
    const cd = details[id];
    const det = dets[id];

    const st = stats[id];
    const ov = det.overall || cd.overall || {};
    const avg = st ? st.avg : ov.avg;
    const tier = avg < 4.25 ? "S" : avg < 4.5 ? "A" : avg < 4.75 ? "B" : avg < 5 ? "C" : "D";
    const levelling = cd.levelling || "";
    let diff = "Medium";
    if (cd.difficulty < -0.05) diff = "Easy"; else if (cd.difficulty > 0.07 || levelling === "Fast 9") diff = "Hard";

    // 이름: 특성/유닛/영웅증강 이름을 이어 붙임
    const nameParts = []; let heroAug = null;
    for (const nm of cd.name || []) {
      if (nm.type === "trait" && traitBy[nm.name]) { nameParts.push(koName(traitBy[nm.name].name)); usedTraits.add(nm.name); }
      else if (nm.type === "unit" && unitBy[nm.name]) nameParts.push(unitBy[nm.name].name);
      else if (augBy[nm.name]) { heroAug = nm.name; usedAugs.add(nm.name); nameParts.push(augBy[nm.name].name); }
    }
    if (!nameParts.length) {
      for (const n of splitList(cd.name_string, ",")) {
        if (traitBy[n]) nameParts.push(koName(traitBy[n].name));
        else if (unitBy[n]) nameParts.push(unitBy[n].name);
        else if (augBy[n]) { heroAug = n; usedAugs.add(n); nameParts.push(augBy[n].name); }
      }
    }
    if (!heroAug) for (const n of splitList(cd.name_string, ",")) if (n.includes("HeroAugment") && augBy[n]) { heroAug = n; usedAugs.add(n); }

    // 빌드(유닛별 아이템) – 유닛당 상위 3개
    const builds = {};
    for (const b of det.builds || cd.builds || []) {
      if (!b.buildName || b.buildName.length === 0 || b.buildName.some((x) => NOT_RECOMMENDED.has(x))) continue;
      (builds[b.unit] ||= []).push(b);
    }
    const buildOut = {};
    for (const u in builds) {
      buildOut[U(u)] = builds[u].sort((a, b) => b.count - a.count).slice(0, 3)
        .map((b) => ({ i: b.buildName.map(I), avg: r2(b.avg), n: b.count }));
    }
    // 원본이 덱 줄에 아이템을 보여 주는 유닛과 그 아이템 = 조합 정의(cd.builds)의 추천 목록 (유닛당 첫 항목, 보통 4명)
    // det.builds 는 전체 통계라 위 buildOut 에 쓰고, 화면 표시는 이 목록을 따름 → 앱이 comp.iu 를 우선 씀
    const itemUnits = {};
    for (const b of cd.builds || []) {
      if (!b.unit || b.unit in itemUnits) continue;
      const it = (b.buildName || []).filter((x) => !NOT_RECOMMENDED.has(x));
      if (it.length) itemUnits[U(b.unit)] = it.map(I);
    }
    // 캐리 순서 (빌드 등장 순)
    const carryOrder = [...new Set((cd.builds || []).map((b) => b.unit))];

    // 대표 유닛
    let units = splitList(cd.units_string, ",");
    const unitCost = (u) => (unitBy[u] ? unitBy[u].cost : 0);
    units.sort((a, b) => unitCost(b) - unitCost(a));
    units.sort((a, b) => { const ia = carryOrder.indexOf(a), ib = carryOrder.indexOf(b); return (ia < 0 ? 99 : ia) - (ib < 0 ? 99 : ib); });
    units.forEach(U);
    const stars = (cd.stars || []).filter((s) => units.includes(s));

    const traits = splitList(cd.traits_string, ",").map((t) => { const m = t.match(/^(.*)_(\d+)$/); if (m && traitBy[m[1]]) usedTraits.add(canonT(m[1])); return m ? [canonT(m[1]), +m[2]] : [t, 1]; });

    // 상황별 여부: 영웅 증강 또는 상징이 필요한 조합
    const emblems = (cd.top_itemNames || []).filter((x) => x.pcnt >= 0.5 && isEmblem(itemBy[x.itemNames])).map((x) => I(x.itemNames));
    const centroidMax = Math.max(0, ...(cd.centroid || [0]));
    const situational = (cd.name_string || "").includes("Augment") || emblems.length > 0 || centroidMax < 1;

    // 초반 (레벨 4~7) – 라운드 승률 포함
    const early = {};
    for (const lv in det.early_options || {}) {
      early[lv] = det.early_options[lv].slice(0, 6).map((o) => ({ u: splitList(o.unit_list, "&").map(U), avg: r2(o.avg), win: r3(o.win), n: o.count }));
    }
    // 레벨별 선택지 (7~10) – 사용자 지정용 변형 전부
    const options = {};
    // 상징(+1 특성) 판별: 유닛들이 주는 특성 수보다 높은 단계가 활성화돼 있으면 그 특성 상징을 낀 것
    const embTraitsOf = (o) => {
      const cnt = {};
      for (const u of splitList(o.units_list, "&")) for (const t of unitBy[u]?.traitApiNames || []) cnt[t.toLowerCase()] = (cnt[t.toLowerCase()] || 0) + 1;
      const out = [];
      for (const x of splitList(o.traits_list, "&")) {
        const m = x.match(/^(.*)_(\d+)$/); if (!m || !traitBy[m[1]]) continue;
        const need = needUnits(m[1], +m[2]);
        if (need > (cnt[m[1].toLowerCase()] || 0) && need > 1) out.push(canonT(m[1]));
      }
      return out;
    };
    for (const lv in det.options || {}) {
      const arr = det.options[lv];
      if (!arr || !arr.length) continue;
      // 많이 쓰인 순 50개 + 상징 특성마다 8개. 유닛/특성은 전역 번호(uL/tL)로 저장해 용량을 줄임
      const sorted = [...arr].sort((a, b) => b.count - a.count);
      const pick = new Set(sorted.slice(0, 50));
      const perEmb = {};
      for (const o of sorted) for (const t of embTraitsOf(o)) { perEmb[t] = (perEmb[t] || 0) + 1; if (perEmb[t] <= 8 && o.count >= 10) pick.add(o); }
      options[lv] = sorted.filter((o) => pick.has(o)).map((o) => {
        const e = embTraitsOf(o).map((t) => (usedTraits.add(t), tIdx(t)));
        const r = {
          u: splitList(o.units_list, "&").map((x) => uIdx(U(x))),
          t: splitList(o.traits_list, "&").map((x) => { const m = x.match(/^(.*)_(\d+)$/); if (!m || !traitBy[m[1]]) return -1; usedTraits.add(canonT(m[1])); return tIdx(canonT(m[1])) * 10 + +m[2]; }).filter((x) => x >= 0),
          avg: r2(o.avg), n: o.count,
        };
        if (e.length) r.e = e;
        return r;
      });
    }
    // 최종 레벨 분포
    const flTotal = (det.final_levels || []).reduce((a, f) => a + f.count, 0) || 1;
    const finalLevels = (det.final_levels || []).map((f) => ({ lv: +f.level, pct: r3(f.count / flTotal), avg: r2(f.avg) })).sort((a, b) => a.lv - b.lv);
    // 레벨업 타이밍
    const levelUp = (det.levels || []).map((l) => ({ lv: l.level, at: l.stage ? `${l.stage}-${l.round}` : "-" })).sort((a, b) => a.lv - b.lv);
    // 리롤 횟수 (레벨별 평균)
    const rerolls = {};
    for (const lv in det.rerolls || {}) { const r = det.rerolls[lv]; if (+lv >= 4 && r.matches > 0) rerolls[lv] = Math.round((r.rerolls / r.matches) * 10) / 10; }
    // 배치: 유닛별 선호 칸 (상위 4개)
    const pos = {};
    for (const u in det.positioning?.units || {}) {
      pos[u] = det.positioning.units[u].positions.slice(0, 4).map((p) => +p.cell.split("_")[1]);
    }
    // 초밥집 우선순위: 아이템 사용량을 재료 아이템 단위로 합산
    const comp = {}; let base = 0;
    for (const it of det.itemNames || []) {
      const d = itemBy[it.itemNames];
      if (!base && it.pcnt) base = Math.floor(it.count / it.pcnt);
      if (!d || !d.composition) continue;
      const seen = {};
      for (const c of d.composition) {
        comp[c] ||= { count: 0, ps: 0 };
        if (!seen[c]) { comp[c].count += it.count; comp[c].ps += it.avg * it.count; seen[c] = 1; }
      }
    }
    const carousel = Object.entries(comp).filter(([c]) => itemBy[c])
      .map(([c, v]) => ({ i: I(c), p: r2(base ? v.count / base : 0) }))
      .sort((a, b) => b.p - a.p).slice(0, 10);
    // 핵심 아이템
    const topItems = (cd.top_itemNames || []).filter((x) => !NOT_RECOMMENDED.has(x.itemNames)).slice(0, 10).map((x) => ({ i: I(x.itemNames), p: r2(x.pcnt), avg: r2(x.avg) }));
    // 유닛 통계 (등장률/평균)
    const unitStats = (det.unit_stats || []).filter((u) => u.pcnt >= 0.05 && unitBy[u.unit]).slice(0, 20)
      .map((u) => ({ u: U(u.unit), p: r2(u.pcnt), avg: r2(u.avg) }));
    // 특성 통계
    const traitStats = (det.traits || []).filter((t) => traitBy[t.trait]).slice(0, 15).map((t) => {
      usedTraits.add(canonT(t.trait));
      return { t: canonT(t.trait), lv: (t.levels || []).map((l) => ({ l: l.level, n: l.count, avg: r2(l.avg) })) };
    });
    // 카운터 (상위 5개, 이 조합을 상대로 평균 등수 변화)
    const counters = (det.counters || []).filter((c) => String(c.against) !== String(id)).slice(0, 6).map((c) => ({ id: String(c.against), d: r2(c.place_change) }));
    // 프로 팁 & 증강
    const pro = [];
    for (const pc of (det.proComps || []).slice(0, 2)) {
      const c = pc?.content?.content; if (!c) continue;
      // 프로 증강 등급표: variations 중 type=tierlist 이고 제목에 augment 가 들어간 것
      const tiers = [];
      const tl = (c.variations || []).find((v) => v?.type === "tierlist" && /augment/i.test(v.title || ""));
      for (const t of tl?.tiers || []) {
        const list = (t.content || []).map((x) => x?.apiName).filter((an) => an && augBy[an]);
        list.forEach((an) => usedAugs.add(an));
        if (list.length) tiers.push({ l: t.label, a: list });
      }
      pro.push({ title: await ko(pc.content.metadata?.title || ""), by: (pc.content.author?.riotid || "").split("#")[0], notes: await ko((c.notes || "").slice(0, 1500)), tiers });
    }
    // 대체 기물: 대표 유닛이 아닌데 자주 쓰이는 유닛
    const alts = (det.unit_stats || []).filter((u) => unitBy[u.unit] && !units.includes(u.unit) && u.pcnt >= 0.08)
      .sort((a, b) => b.pcnt - a.pcnt).slice(0, 10).map((u) => ({ u: U(u.unit), p: r2(u.pcnt), avg: r2(u.avg) }));
    // 상징 활용: 이 조합에서 쓰인 상징과 주로 든 유닛
    const embTrait = (api) => { const t = api.replace(/_Emblem$/, ""); return traitBy[t] ? t : (itemBy[api]?.associatedTraits || [])[0] || null; };
    const embl = (det.itemNames || []).filter((x) => isEmblem(itemBy[x.itemNames]) && x.count >= 30)
      .sort((a, b) => b.count - a.count).slice(0, 14).map((x) => ({
        i: I(x.itemNames), t: (() => { const t = embTrait(x.itemNames); if (t) usedTraits.add(t); return t; })(), p: r3(x.pcnt), avg: r2(x.avg), n: x.count,
        u: (x.units || []).filter((y) => unitBy[y.units] && y.count >= 20).slice(0, 3).map((y) => ({ u: U(y.units), avg: r2(y.avg), p: r2(y.item_pick) })),
      }));
    // 추천 증강 (통계 사이트가 조합마다 고른 S·A 등급, 최대 6개): [[증강, 등급]]
    const recAugs = (compAugTiers?.results?.[id]?.augments || []).filter((x) => augBy[x.id] && (x.tier === "S" || x.tier === "A"))
      .slice(0, 6).map((x) => { usedAugs.add(x.id); return [x.id, x.tier]; });
    // 최근 추세: 날짜별 [월-일, 판 수, 평균 등수, 픽률(로비당)]. 오늘처럼 아직 판이 덜 쌓인 날(가장 많은 날의 30% 미만)은 뺌, 최근 7일만
    const trRaw = [...(det.trends || [])].filter((x) => x?.day && x.count > 0).sort((a, b) => (a.day < b.day ? -1 : 1));
    const trMax = Math.max(0, ...trRaw.map((x) => x.count));
    const trends = trRaw.filter((x) => x.count >= trMax * 0.3).slice(-7).map((x) => [x.day.slice(5, 10), x.count, r2(x.avg), r2(x.pick * 8)]);
    // 랭크별 성적: [랭크, 판 수, 평균 등수, 픽률(로비당)] (아이언 → 챌린저, 50판 미만은 뺌)
    const rankRows = TIERS.map((t) => (det.ranks || []).find((x) => x.rank === t)).filter((x) => x && x.count >= 50).map((x) => [x.rank, x.count, r2(x.avg), r2(x.pick * 8)]);

    // 팀 코드
    const code = (() => {
      const list = units.filter((u) => unitBy[u]?.code);
      let s = "02";
      for (let i = 0; i < 10; i++) s += list[i] ? unitBy[list[i]].code : "000";
      return s + set;
    })();

    comps.push({
      id, tier, name: nameParts.join(" ") || id, lvl: levelling, diff, heroAug, emblems,
      situ: situational,
      avg: r2(avg), pick: r2(st ? (st.count / totalGames) * 8 : 0), win: r3(st ? st.win : 0), top4: r3(st ? st.top4 : 0), n: st ? st.count : ov.count || 0, bn: ov.count || 0,
      rk: Object.fromEntries(Object.entries(rankStats).filter(([, v]) => v.m[id]).map(([r, v]) => { const x = v.m[id]; return [r, [r2(x[0]), r2((x[1] / v.tg) * 8), r3(x[2]), r3(x[3]), x[1]]]; })),
      units, stars, traits, alts, embl, builds: buildOut, iu: itemUnits, early, options, finalLevels, levelUp, rerolls, pos, carousel, topItems, unitStats, traitStats, counters, pro, code,
      ...(recAugs.length ? { ra: recAugs } : {}), ...(trends.length >= 2 ? { tr: trends } : {}), ...(rankRows.length ? { rs: rankRows } : {}),
    });
  }
  comps.sort((a, b) => a.avg - b.avg);

  // 전체 증강 티어 (S, A 일부)

  // ---------- 시즌 전용 기능 (tools/season/set<번호>.mjs) ----------
  const seasonOut = {};
  const featCtx = { set, setNo: SET, unitBy, itemBy, traitBy, augBy, canonT, U, I, A: (x) => { usedAugs.add(x); return x; }, usedTraits, r2, r3 };
  seasonFeats.forEach((f, i) => { seasonOut[f] = season.features[f].build(seasonRaw[i], featCtx); });
  // 세트 파일 없이 이어 쓰는 중이면: 기능마다 이번 세트 데이터로 쓸 수 있는지 검사해 통과한 것만 (기본 기간에서 정하고 기간별 파일도 따름)
  if (S.carried && !overlay) {
    const res = seasonFeats.map((f, i) => {
      try { return season.features[f].check(seasonOut[f], seasonRaw[i], featCtx) || { ok: false, why: "검사 결과 없음" }; }
      catch (e) { return { ok: false, why: "검사 오류 " + e.message }; }
    });
    seasonFeats.forEach((f, i) => {
      const name = season.features[f].name || f, why = String(res[i].why || "");
      if (res[i].ok) carry.kept.push({ id: f, name, why }); else { carry.hidden.push({ id: f, name, why }); delete seasonOut[f]; }
      console.log(`  시즌 기능 ${name}(${f}): 세트 ${S.from} 파일 이어 쓰기 ${res[i].ok ? "통과" : "숨김"} – ${why}`);
    });
    seasonFeats = seasonFeats.filter((f) => res[seasonFeats.indexOf(f)].ok);
  }

  // ---------- 아이템 티어 ----------
  const itemCat = (it) => {
    const t = it?.tags || [];
    // 뒤집개·프라이팬·전략가 시리즈는 상징/레벨을 주는 특수 아이템이라 성적 비교가 어려워 기타로
    if (/Spatula|FryingPan|Tacticians/.test(it?.apiName || "")) return "etc";
    if (t.includes("Radiant") || t.includes("Item.Equippable.Item.Radiant")) return "radiant";
    if (t.includes("Artifact") || t.includes("Item.Equippable.Item.Artifact")) return "artifact";
    if (t.includes("Emblem") || (it?.apiName || "").includes("Emblem")) return "emblem";
    if (t.includes("Component")) return "component";
    if (t.includes("Item.Equippable.Item.Support")) return "support";
    // 재료 2개로 만드는 아이템만 '완성', 특성 보상처럼 만들 수 없는 것은 '기타'
    if (t.includes("Item.Equippable.Item.Craftable") || (it?.composition || []).length === 2) return "craft";
    return "etc";
  };
  const itemTierOut = [];
  const totalPlayers = ((itemStats?.games || [])[0]?.count || 0) * 8;
  // 이어 쓰는 경우: 직전 발행본의 티어·숫자를 그대로 (지금 게임 자료에 있는 아이템·유닛만)
  if (itemTierReuse) for (const x of itemTierReuse) if (x?.i && itemBy[x.i]) itemTierOut.push({ ...x, i: I(x.i), u: (x.u || []).filter((u) => unitBy[u]).map(U) });
  for (const r of itemStats?.results || []) {
    const it = itemBy[r.itemName]; if (!it) continue;
    const p = r.places || [], n = p.reduce((a, v) => a + v, 0);
    if (n < 100) continue;
    const avg = p.reduce((a, v, i) => a + v * (i + 1), 0) / n;
    const tier = "B";
    const pop = (unitItems?.itemNames?.[r.itemName]?.units || []).map((x) => x.unit).filter((u) => unitBy[u]).slice(0, 5).map(U);
    itemTierOut.push({ i: I(r.itemName), c: itemCat(it), t: tier, avg: r2(avg), top4: r3((p[0] + p[1] + p[2] + p[3]) / n), win: r3(p[0] / n), n, f: totalPlayers ? r3(n / totalPlayers) : 0, u: pop });
  }
  itemTierOut.sort((a, b) => a.avg - b.avg);
  // 종류(완성/찬란/유물/상징…)별로 평균 등수 순위를 매겨 상위 15% S, 25% A, 30% B, 20% C, 나머지 D
  const byCat = {};
  for (const x of itemTierOut) (byCat[x.c] ||= []).push(x);
  if (!itemTierReuse) for (const arr of Object.values(byCat)) arr.forEach((x, i) => { const q = (i + 0.5) / arr.length; x.t = q < 0.15 ? "S" : q < 0.4 ? "A" : q < 0.7 ? "B" : q < 0.9 ? "C" : "D"; });

  // ---------- 아이템 상세: 챔피언별로 이 아이템을 들었을 때의 성적 (기본 기간·기본 랭크만) ----------
  // 원본이 아이템 하나에 요청 하나라 기간·랭크마다 받으면 요청이 너무 많음 → 기본 파일(data.json)에만 넣음
  // 한 줄: [유닛, 판 수, 평균 등수, 순방률, 승률, 이 아이템을 든 판 중 그 유닛 비중, 등수 변화(든 판 - 안 든 판), 등급]
  let itemDetailOut = null;
  if (!overlay && itemTierOut.length) {
    console.log(`  아이템 상세 ${itemTierOut.length}개 받는 중 (아이템마다 1번 요청, 3개씩 차례로)`);
    const out = {}, q = itemTierOut.map((x) => x.i);
    let fail = 0, got = 0;
    const one = async (api) => {
      const j = await getJson(`${STAT}/item_detail?${statQuery}&itemName=${encodeURIComponent(api)}`, 2);
      const all = {};
      for (const u of j.units_overall || []) {
        const n = (u.places || []).reduce((a, v) => a + v, 0);
        if (n) all[u.unit] = { n, avg: u.places.reduce((a, v, i) => a + v * (i + 1), 0) / n };
      }
      const rows = (j.units || []).filter((u) => all[u.unit] && unitBy[u.unit]);
      const cnt = (u) => u.places.reduce((a, v) => a + v, 0);
      const h = rows.reduce((a, u) => a + cnt(u), 0);
      if (!h) return [];
      const p = Math.max(...rows.map((u) => cnt(u) / all[u.unit].n));
      const res = [];
      for (const u of rows) {
        const x = cnt(u); if (!x) continue;
        const pl = u.places, S = pl.reduce((a, v, i) => a + v * (i + 1), 0) / x, f = all[u.unit].n, T = all[u.unit].avg;
        // 등급·등수 변화: 원본 화면과 같은 계산 (거의 늘 드는 유닛은 안 든 판이 적어 보정)
        let y = x; if (x / f > 0.85) y = f * (0.85 + 0.1 * x / (3 * h));
        const F = (T * f - S * y) / (f - y), k = S - F, L = x / h;
        const w = L < 0.08 ? Math.pow(L / 0.08, 0.5) : 1;
        const d = -(k - 0.5) * 0.7 * w * Math.pow(p, 0.1);
        const t = d > 0.4 ? "S" : d > 0.3 ? "A" : d > 0.2 ? "B" : d > 0.1 ? "C" : "D";
        // 판 수가 적은 유닛은 숫자가 크게 흔들려 뺌 (20판 미만, 또는 든 판의 0.3% 미만)
        if (x < 20 || x < h * 0.003) continue;
        res.push([U(u.unit), x, r2(S), r3((pl[0] + pl[1] + pl[2] + pl[3]) / x), r3(pl[0] / x), r3(L), Number.isFinite(k) ? r2(k) : 0, t]);
      }
      return res.sort((a, b) => a[2] - b[2]);
    };
    const worker = async () => {
      while (q.length) {
        const api = q.shift();
        try { out[api] = await one(api); got++; } catch (e) { fail++; if (fail <= 3) console.warn("  아이템 상세 실패:", api, hide(e.message)); }
        process.stdout.write(`  ${got + fail}/${itemTierOut.length}\r`);
        await sleep(200);
      }
    };
    await Promise.all(Array.from({ length: 3 }, worker));
    console.log(`  아이템 상세 ${got}개 받음${fail ? `, ${fail}개 실패(그 아이템만 상세 없이)` : ""}        `);
    if (got) itemDetailOut = { rank: RANK_LABEL, days: +DAYS, items: out };
  }

  // ---------- 증강 통계 (기본 기간·기본 랭크만) ----------
  // 증강마다 [판 수, 평균 등수, 순방률, 승률, 선택률(판당), [첫·둘째·셋째 증강으로 골랐을 때 평균 등수]]
  // 원본이 오류(500)를 자주 냄 → ① 같은 요청을 쉬어 가며 다시 ② 인자를 줄여서 ③ 랭크를 하나씩 받아 더해서 ④ 예전 이름의 경로
  //  다 안 되면 data 가지의 직전 판(같은 랭크·기간·시즌, 7일 이내)의 augStat 을 그대로 이어 씀 (from = 원래 받은 날짜). 그것도 없으면 칸을 뺌 (앱은 설명만)
  let augStatOut = null;
  if (!overlay) {
    const toAug = (j) => {
      const games = (j.games || [])[0]?.count || 0, a = {};
      for (const [api, r] of Object.entries(j.results || {})) {
        if (!augBy[api]) continue;
        const sum = Array(8).fill(0), picks = [];
        for (const k of ["first_pick", "second_pick", "third_pick"]) {
          const pl = r[k]; const n = Array.isArray(pl) ? pl.reduce((s, v) => s + v, 0) : 0;
          picks.push(n > 10 ? r2(pl.reduce((s, v, i) => s + v * (i + 1), 0) / n) : 0);
          if (n) pl.slice(0, 8).forEach((v, i) => (sum[i] += v));
        }
        const n = sum.reduce((s, v) => s + v, 0);
        if (n <= 10) continue;
        a[api] = [n, r2(sum.reduce((s, v, i) => s + v * (i + 1), 0) / n), r3((sum[0] + sum[1] + sum[2] + sum[3]) / n), r3(sum[0] / n), games ? r3(n / games) : 0, picks];
      }
      return a;
    };
    // 실패하면 상태 코드와 응답 앞부분을 남겨 원인을 볼 수 있게 함 (출처 주소는 가림)
    const augGet = async (url, tries) => {
      let last = "";
      for (let t = 1; t <= tries; t++) {
        try {
          const r = await fetch(url, { headers: HEAD, signal: AbortSignal.timeout(TIMEOUT_MS) });
          if (r.ok) {
            const j = await r.json();
            if (!j || typeof j.results !== "object" || !Object.keys(j.results || {}).length) throw new Error("결과가 비어 있음");
            return j;
          }
          last = `HTTP ${r.status} ${(await r.text().catch(() => "")).replace(/\s+/g, " ").slice(0, 160)}`;
          if (r.status < 500 && r.status !== 429) break; // 4xx(429 빼고)는 다시 해도 같음
        } catch (e) { last = e.message; }
        if (t < tries) await sleep(3000 * t);
      }
      throw new Error(last || "실패");
    };
    // 랭크를 하나씩 받아 더함 (한 번에 여러 랭크를 묶어 계산하다 원본이 오류를 낼 때를 대비)
    const augByTier = async (q) => {
      const sum = { games: [{ count: 0 }], results: {} };
      for (const t of RANK.split(",")) {
        const j = await augGet(`${STAT}/augments_full2?${q.replace(/rank=[^&]*/, "rank=" + t)}`, 2);
        sum.games[0].count += (j.games || [])[0]?.count || 0;
        for (const [api, r] of Object.entries(j.results)) {
          const o = (sum.results[api] ||= {});
          for (const k of ["first_pick", "second_pick", "third_pick"]) {
            if (!Array.isArray(r[k])) continue;
            const x = (o[k] ||= Array(r[k].length).fill(0));
            r[k].forEach((v, i) => (x[i] = (x[i] || 0) + v));
          }
        }
        await sleep(500);
      }
      return sum;
    };
    const noAdj = statQuery.replace("&permit_filter_adjustment=true", "");
    const tries = [
      ["기본", () => augGet(`${STAT}/augments_full2?${statQuery}`, 3)],
      ["보정 인자 뺌", () => augGet(`${STAT}/augments_full2?${noAdj}`, 2)],
      ["랭크 하나씩", () => augByTier(statQuery)],
      ["예전 경로", () => augGet(`${STAT}/augments_full?${statQuery}`, 2)],
    ];
    for (const [how, fn] of tries) {
      try {
        const a = toAug(await fn());
        if (Object.keys(a).length) { augStatOut = { rank: RANK_LABEL, days: +DAYS, a }; console.log(`  증강 통계 ${Object.keys(a).length}개 (${how})`); break; }
        console.warn(`  증강 통계(${how}): 받았지만 이번 세트 증강과 맞는 것이 없음`);
      } catch (e) { console.warn(`  증강 통계(${how}) 실패:`, hide(e.message)); }
    }
    if (!augStatOut) {
      // 직전 판 이어 쓰기 (data 가지 최신 판 → 그 앞 판 순서)
      const limit = new Date(new Date(RUN_DATE).getTime() - 7 * 86400e3).toISOString().slice(0, 10);
      for (const p of await prevData()) {
        const s = p?.augStat, from = s?.from || p?.meta?.date || "";
        if (!s?.a || !Object.keys(s.a).length || s.rank !== RANK_LABEL || +s.days !== +DAYS || String(p.meta?.set) !== String(compsData.tft_set) || from < limit) continue;
        augStatOut = { ...s, from };
        console.log(`  증강 통계: 이번에 못 받아 ${from} 에 받은 것을 이어 씀 (${Object.keys(s.a).length}개)`);
        break;
      }
      if (!augStatOut) console.warn("  증강 통계: 못 받았고 이어 쓸 직전 판도 없음 – 빼고 계속 (앱은 설명만)");
    }
  }

  // ---------- 유닛별 정보: 전체 성적, 많이 드는 아이템, 3아이템 조합(삼신기) ----------
  // 삼신기는 모든 조합의 빌드 통계를 합쳐 계산 (같은 아이템 3개 묶음끼리 판수·평균 등수 합산)
  const agg = {};
  for (const id of ids) for (const b of dets[id].builds || []) {
    if (!unitBy[b.unit] || !b.buildName || b.buildName.length !== 3 || b.buildName.some((x) => NOT_RECOMMENDED.has(x))) continue;
    const key = [...b.buildName].sort().join("|");
    const u = (agg[b.unit] ||= {});
    const x = (u[key] ||= { i: [...b.buildName].sort(), n: 0, ps: 0 });
    x.n += b.count; x.ps += b.avg * b.count;
  }
  const unitInfo = {};
  for (const [u, info] of Object.entries(unitItems?.units || {})) {
    if (!unitBy[u]) continue;
    const builds = Object.values(agg[u] || {}).filter((x) => x.n >= 10)
      .sort((a, b) => b.n - a.n).slice(0, 40) // 앱에서 「전체 보기」·아이템 하나 고르면 같이 든 두 개 비교 (12-30 사용자: 6개·30판 → 40개·10판)
      .map((x) => ({ i: x.i.map(I), avg: r2(x.ps / x.n), n: x.n }));
    unitInfo[U(u)] = {
      avg: r2(info.avg), pick: r3(info.pick), n: info.count,
      items: (info.items || []).map((x) => x.itemName).filter((x) => itemBy[x] && !NOT_RECOMMENDED.has(x)).slice(0, 8).map(I),
      builds,
    };
  }

  // ---------- 아이템 개수별 성적: 유닛마다 아이템 0·1·2·3개일 때 [판 수, 평균 등수] (기본 기간·기본 랭크만) ----------
  let unitDistOut = 0;
  for (const r of unitDist?.results || []) {
    const ui = unitInfo[r.unit], k = +r.numItems;
    if (!ui || !(k >= 0 && k <= 3)) continue;
    const pl = r.places || [], n = pl.reduce((a, v) => a + v, 0);
    if (!n) continue;
    (ui.ni ||= [[0, 0], [0, 0], [0, 0], [0, 0]])[k] = [n, r2(pl.reduce((a, v, i) => a + v * (i + 1), 0) / n)];
    unitDistOut++;
  }
  if (unitDist) console.log(`  아이템 개수별 성적: 유닛 ${Object.values(unitInfo).filter((u) => u.ni).length}개`);

  // ---------- 초반 조합: 2·3단계에 많이 쓰는 보드 (판 수 많은 순 최대 25개, 500번 미만 교전은 뺌) ----------
  // 단계마다 { g: 전체 교전 수, avg: 전체 최종 평균 등수, c: [{ u: 유닛, s: 많이 쓴 별, n: 교전 수, w: 교전 승률, hp: 평균 남은 체력, d: 교전당 체력 차, avg: 최종 평균 등수, top1: 1등 비율 }] }
  let earlyOut = null;
  if (earlyRaw?.comps_overview) {
    const st = {};
    for (const stg of ["2", "3"]) {
      const s = earlyRaw.comps_overview["stage-" + stg];
      if (!s?.comps) continue;
      const rows = s.comps.filter((c) => c.stats?.matchup_count >= 500).sort((a, b) => b.stats.matchup_count - a.stats.matchup_count).slice(0, 25).map((c) => {
        const us = splitList(c.name, ",").filter((u) => unitBy[u]).sort((a, b) => (unitBy[b].cost - unitBy[a].cost) || a.localeCompare(b));
        const star = (u) => { const m = c.units?.[u] || {}; let best = 1, bn = -1; for (const k of ["1", "2", "3"]) { const v = m[k + "-star"]?.matchup_count || 0; if (v > bn) { bn = v; best = +k; } } return best; };
        const x = c.stats;
        return { u: us.map(U), s: us.map(star), n: x.matchup_count, w: r3(x.matchup_winrate), hp: Math.round(x.avg_hp * 10) / 10, d: Math.round(x.matchup_avg_hp_delta * 10) / 10, avg: r2(x.final_place_avg), top1: r3(x.final_place_winrate) };
      }).filter((c) => c.u.length);
      if (rows.length) st[stg] = { g: s.stats?.matchup_count || 0, avg: r2(s.stats?.final_place_avg || 0), c: rows };
    }
    if (Object.keys(st).length) {
      earlyOut = { at: String(earlyRaw.clustering_created_at || "").slice(0, 10), st };
      console.log(`  초반 조합: ${Object.entries(st).map(([k, v]) => k + "단계 " + v.c.length + "개").join(", ")}`);
    }
  }

  // ---------- 증강 티어 (전문가 티어 + 등급/라운드/유형) ----------
  const augTierOut = [];
  for (const a of lookup.augments) {
    const t = augTier[a.apiName]; if (!t) continue;
    usedAugs.add(a.apiName);
    // 같은 증강이 라운드별로 여러 번 들어 있으면 하나로 합침
    const prev = augTierOut.find((x) => x.a === a.apiName);
    if (prev) { for (const r of a.rounds || []) if (!prev.rd.includes(r)) prev.rd.push(r); continue; }
    augTierOut.push({ a: a.apiName, t, r: (a.rarity || "").toLowerCase(), rd: [...(a.rounds || [])], g: a.manual_tags || [] });
  }
  augTierOut.sort((x, y) => tierRank(x.t) - tierRank(y.t));

  // ---------- 정보 탭 (상점 확률·경험치·골드·증강 등급 등). 실패한 항목만 빠지고, 다 실패하면 info 칸 없이 계속 ----------
  if (!overlay) console.log("  정보 탭 자료 받는 중");
  const infoOut = overlay ? null : await collectInfo({ getJson, SRC, set: SET, days: DAYS, augBy, usedAugs, log: (m) => console.log(hide(m)) })
    .catch((e) => { console.warn("  정보 탭 실패 – 빼고 계속:", hide(e.message)); return null; });
  if (infoOut) console.log("  정보 탭: " + Object.entries(infoOut.src).map(([k, v]) => k + "(" + v + ")").join(", "));

  const patchName = (() => {
    if (!patch) return "";
    const p = Array.isArray(patch) ? patch[0] : patch;
    if (p?.patch) return p.patch + (p.b_patch_version || "");
    return p?.name || p?.current || (typeof p === "string" ? p : "");
  })();
  // ---------- 패치 변경 (tools/patchnotes.mjs): 공식 패치 노트 + 게임 자료 수치 비교. 기본 기간만, 실패하면 칸 없이 계속 ----------
  let patchNotesOut = null;
  if (!overlay) {
    const prevPN = (await prevData())[0]?.patchNotes;
    const mark = (k, a) => { if (k === "u") U(a); else if (k === "i") I(a); else if (k === "t") { if (traitBy[a]) usedTraits.add(canonT(a)); } else if (k === "a" && augBy[a]) usedAugs.add(a); };
    patchNotesOut = await buildPatchNotes({ patch: String(patchName || ""), set, lookup, prev: prevPN, ko, koName, log: (m) => console.log(hide(m)), mark })
      .catch((e) => { console.warn("  패치 변경 실패 – 빼고 계속:", hide(e.message)); return null; });
  }

  // ---------- 사전 출력 ----------
  console.log("\n[3/5] 사전 정리 중");
  const unitsOut = {};
  for (const a of usedUnits) {
    const u = unitBy[a];
    for (const t of u.traitApiNames || []) if (traitBy[t]) usedTraits.add(t);
    unitsOut[a] = { n: u.name, c: u.cost, t: (u.traitApiNames || []).filter((t) => traitBy[t]) };
  }
  const traitsOut = {};
  for (const a of usedTraits) {
    const t = traitBy[a]; if (!t) continue;
    let bp = (t.effects || []).map((e) => e.minUnits), stl = (t.effects || []).map((e) => e.style);
    if (!bp.some((x) => x > 0)) { bp = []; stl = []; for (let L = 1; L <= 6 && needUnits(a, L); L++) { bp.push(needUnits(a, L)); stl.push(Math.min(L, 3)); } }
    traitsOut[a] = { n: koName(t.name), bp, st: stl, ic: (t.icon || "").toLowerCase() };
  }
  const itemsOut = {};
  for (const a of usedItems) { const i = itemBy[a]; itemsOut[a] = { n: koName(i.name), cp: (i.composition || []).filter((c) => itemBy[c]), e: isEmblem(i) ? 1 : 0 }; for (const c of itemsOut[a].cp) usedItems.add(c); }
  for (const a of usedItems) if (!itemsOut[a]) { const i = itemBy[a]; itemsOut[a] = { n: koName(i.name), cp: [], e: isEmblem(i) ? 1 : 0 }; }
  // 설명(d)·능력치 줄(s): 게임 자료 원문에서 수치 자리표시자를 실제 값으로 바꾼 평문. 못 바꾼 자리는 「?」
  //  기간별 파일에는 넣지 않음 (기본 data.json 의 사전을 그대로 씀)
  const descMiss = [];
  if (!overlay) for (const a of Object.keys(itemsOut)) {
    const i = itemBy[a], m = [];
    const d = descText(i.desc, i, m), s = statText(i.statLine, i, m);
    if (d) itemsOut[a].d = d;
    if (s) itemsOut[a].s = s;
    if (m.length) descMiss.push(a + "(" + m.join(",") + ")");
  }
  const augsOut = {};
  for (const a of usedAugs) if (augBy[a]) augsOut[a] = { n: (() => { let n = koName(augBy[a].name); const m = a.match(/(Plus)+$/i); if (m && !n.endsWith("+")) n += "+".repeat(m[0].length / 4); return n; })(), ic: (augBy[a].icon || "").toLowerCase(), t: augTier[a] || "", r: (augBy[a].rarity || "").toLowerCase() };
  if (!overlay) for (const a of Object.keys(augsOut)) {
    const m = [], d = descText(augBy[a].desc, augBy[a], m);
    if (d) augsOut[a].d = d;
    if (m.length) descMiss.push(a + "(" + m.join(",") + ")");
  }
  if (descMiss.length) console.log(`  설명에서 값을 못 찾아 「?」로 남긴 자리 ${descMiss.length}곳: ${descMiss.slice(0, 6).join(", ")}${descMiss.length > 6 ? " …" : ""}`);

  // ---------- 새 세트(세트 파일 없음): 지난 세트 게임 자료에 없던 것 찾기 → 사람이 손볼 목록 (기본 기간만) ----------
  if (!overlay && S.carried) {
    const prevSet = S.from || setNum((await prevData())[0]?.meta?.set) || 0;
    let systems = [];
    if (prevSet && prevSet !== SET) {
      try { systems = newSystems(await getJson(`https://data.${SRC}/lookups/TFTSet${prevSet}_latest_ko_kr.json`), lookup); }
      catch (e) { console.warn(`  새 시스템 찾기: 세트 ${prevSet} 게임 자료 받기 실패 – 빼고 계속:`, hide(e.message)); }
    }
    ONCE.newSeason = { set: SET, from: prevSet, games: LIVE.games, patch: "", systems, kept: carry.kept, hidden: carry.hidden };
    console.log(`  새 세트 ${SET}: 세트 파일 없음 · 지난 세트(${prevSet || "없음"})에 없던 것 ${systems.length}개 · 시즌 기능 이어 씀 ${carry.kept.length}개, 숨김 ${carry.hidden.length}개`);
    for (const x of systems) console.log("    - " + hide(x));
  }

  // ---------- 빈 자료 막기: 판 수 0 또는 조합이 너무 적으면 저장하지 않고 멈춤 (기본 기간이면 exit 1 → 지난 판 그대로, 기간별이면 그 기간만 빠짐) ----------
  //  조합은 통계가 없어도 상세의 옛 숫자로 목록에 들어가므로, 이번 통계가 실제로 있는 조합 수도 따로 셈
  const liveComps = comps.filter((c) => stats[c.id]).length;
  if (!totalGames || comps.length < MIN_COMPS || liveComps < MIN_COMPS)
    throw new Error(`자료가 비어 보임 (판 수 ${totalGames}, 조합 ${comps.length}개 중 이번 통계 있는 것 ${liveComps}개 — 최소 ${MIN_COMPS}개 필요) – 저장하지 않고 멈춤`);

  // TFT Academy 글 번역 (기본 기간만). 실패해도 칸 없이 계속
  let academyKoOut = null;
  if (!overlay) academyKoOut = await buildAcademyKo(SET, {
    known: (a) => !!augsOut[a], augName: (a) => (augBy[a] ? koName(augBy[a].name) : ""), log: (m) => console.log(hide(m)),
  }).catch((e) => { console.warn("  TFT Academy 번역 실패 – 빼고 계속:", hide(e.message)); return null; });

  const date = RUN_DATE;
  const out = {
    // reused: 이번에 못 받아 직전 발행본에서 이어 쓴 칸 (없으면 칸 없음)
    meta: { date, time: RUN_TIME, set, patch: String(patchName || ""), games: totalGames, days: +DAYS, rank: RANK_LABEL, ranks: Object.fromEntries([[RANK_LABEL, totalGames], ...Object.entries(rankStats).map(([r, v]) => [r, v.tg])]), updated: compsData.updated, ...(reused.size ? { reused: [...reused] } : {}) },
    // 새 세트(세트 파일 없이 이어 씀)일 때만: from = 이어 쓴 세트 파일 번호, hidden = 숨긴 기능 이름, sys = 지난 세트에 없던 것 개수
    season: { set: SET, features: seasonFeats, ...(S.carried ? { from: S.from, hidden: carry.hidden.map((h) => h.name), sys: (ONCE.newSeason?.systems || []).length } : {}) },
    units: unitsOut, traits: traitsOut, items: itemsOut, augs: augsOut, uL, tL, comps, ...seasonOut, itemTier: itemTierOut, augTier: augTierOut, unitInfo,
    ...(infoOut ? { info: infoOut } : {}),
    ...(itemDetailOut ? { itemDetail: itemDetailOut } : {}),
    ...(augStatOut ? { augStat: augStatOut } : {}),
    ...(unitDistOut ? { unitDist: { rank: RANK_LABEL, days: +DAYS } } : {}),
    ...(earlyOut ? { earlyComps: earlyOut } : {}),
    ...(patchNotesOut ? { patchNotes: patchNotesOut } : {}),
    ...(academyKoOut && Object.keys(academyKoOut).length ? { academyKo: academyKoOut } : {}),
  };
  fs.writeFileSync(TR_FILE, JSON.stringify(trCache, null, 1));
  const DATA_FILE = overlay ? path.join(PERIOD_DIR, `data-${DAYS}d.json`) : path.join(ASSETS, "data.json");
  fs.mkdirSync(path.dirname(DATA_FILE), { recursive: true });
  if (overlay) {
    // 기간별 파일: 기간에 따라 바뀌는 것만 (조합 요약 숫자·아이템 티어·콜라보, 사전은 새로 나온 이름이 있을 수 있어 같이).
    // 조합 상세·유닛 정보·증강 티어·보상표·정보 탭은 기간과 무관하거나 기간 인자를 받지 않아 기본 data.json 것을 씀
    const slim = {
      meta: out.meta, units: unitsOut, traits: traitsOut, items: itemsOut, augs: augsOut,
      comps: comps.map((c) => ({ id: c.id, tier: c.tier, avg: c.avg, pick: c.pick, win: c.win, top4: c.top4, n: c.n, rk: c.rk })),
      itemTier: itemTierOut, ...seasonOut,
    };
    fs.writeFileSync(DATA_FILE, JSON.stringify(slim));
  } else {
    // 어제 대비 변화: 직전 배포본(data 가지 최신 판, 필요하면 그 앞 판)과 비교해 delta·deltaBase 칸을 붙임. 못 받으면 빼고 계속
    try { console.log(delta.describe(delta.attach(out, await prevData()))); }
    catch (e) { console.warn("  어제 대비 변화 실패 – 빼고 계속:", hide(e.message)); }
    // 앱에 넣는 것은 나눈 모양: data.json(가벼운 본 파일) + comps_detail.json(조합 상세 화면만 쓰는 칸, 앱이 상세를 열 때 읽음)
    //  data 가지의 전부 든 data.json(예전 앱용)은 publish.mjs 가 둘을 합쳐 만듦 (tools/split.mjs)
    const parts = splitData(out);
    fs.writeFileSync(DATA_FILE, JSON.stringify(parts.core));
    fs.writeFileSync(path.join(ASSETS, DETAIL_FILE), JSON.stringify(parts.detail));
    console.log(`  ${DETAIL_FILE} ${(fs.statSync(path.join(ASSETS, DETAIL_FILE)).size / 1024).toFixed(0)} KB (조합 상세)`);
    fs.writeFileSync(path.join(ROOT, "app", "data.properties"), `dataDate=${date}\n`);
    // 새 세트 알림 자료: 새 세트일 때만 남기고, 아니면 지움 (workflow 가 있으면 이슈를 엶)
    if (ONCE.newSeason) { ONCE.newSeason.patch = String(patchName || ""); saveRaw(path.basename(NEW_SEASON_FILE), ONCE.newSeason); }
    else fs.rmSync(NEW_SEASON_FILE, { force: true });
  }
  console.log(`  조합 ${comps.length}개 (상황별 ${comps.filter((c) => c.situ).length}개), 유닛 ${usedUnits.size}, 특성 ${usedTraits.size}, 아이템 ${usedItems.size}, 증강 ${usedAugs.size}, 판 수 ${totalGames.toLocaleString()}`);
  console.log(`  ${path.basename(DATA_FILE)} ${(fs.statSync(DATA_FILE).size / 1024).toFixed(0)} KB`);

  // ---------- 랭크별 통계 (ranks.json): 앱이 고른 랭크끼리 더해 평균 등수·순방·승률·선택률을 다시 계산 ----------
  // 랭크마다 { g: 전체 판 수, gi: 아이템 통계의 판 수, c: 조합별 1~8등 횟수, i: 아이템별, u: 유닛별, f: 시즌 기능별 }
  const RANKS_FILE = overlay ? path.join(PERIOD_DIR, `ranks-${DAYS}d.json`) : path.join(ASSETS, "ranks.json");
  // 열 개 랭크가 다 있을 때만 씀. 일부만 있으면 앱이 빠진 랭크를 0판으로 더해 숫자가 틀어짐 → 아예 안 씀
  //  (지난 판 ranks 파일은 날짜가 달라 앱이 어차피 안 쓰므로 남기지 않음. publish 는 ranks:false 로 올리고, 앱은 랭크 하나 방식으로 동작)
  if (TIERS.every((t) => perRank[t])) {
    const compIds = new Set(comps.map((c) => c.id)), itemIds = new Set(itemTierOut.map((x) => x.i)), unitIds = new Set(Object.keys(unitInfo));
    // 기간별 파일에는 시각도 적음 (기본 ranks.json 은 예전 모양 그대로)
    const ranksOut = overlay ? { date, time: RUN_TIME, set, days: +DAYS, ranks: {} } : { date, set, days: +DAYS, ranks: {} };
    for (const t of TIERS) {
      const r = perRank[t]; if (!r) continue;
      const o = { g: 0, gi: (r.im?.games || [])[0]?.count || 0, c: {}, i: {}, u: {}, f: {} };
      for (const s of r.cs.results || []) {
        if (s.cluster === "") { o.g = s.places[0]; continue; }
        if (compIds.has(s.cluster) && s.places[8]) o.c[s.cluster] = s.places.slice(0, 8);
      }
      for (const x of r.im?.results || []) if (itemIds.has(x.itemName)) o.i[x.itemName] = (x.places || []).slice(0, 8);
      for (const x of r.um?.results || []) if (unitIds.has(x.unit)) o.u[x.unit] = (x.places || []).slice(0, 8);
      for (const f of seasonFeats) if (r.fx[f] != null) o.f[f] = season.features[f].rank.pack(r.fx[f], { unitBy });
      ranksOut.ranks[t] = o;
    }
    fs.writeFileSync(RANKS_FILE, JSON.stringify(ranksOut));
    console.log(`  ${path.basename(RANKS_FILE)} ${(fs.statSync(RANKS_FILE).size / 1024).toFixed(0)} KB (${Object.keys(ranksOut.ranks).length}개 랭크)`);
    // 검산: 기준 티어를 이루는 랭크들을 더한 값이 한 번에 받은 기준 통계와 같은지
    const base = RANK.split(","), sum = sumComps(base);
    if (sum) {
      const m = {}; let tg = 0;
      for (const s of sum.results) { if (s.cluster === "") tg = s.places[0]; else m[s.cluster] = s.places; }
      let maxAvg = 0, maxT4 = 0, worst = "";
      for (const c of comps) {
        const p = m[c.id], st = stats[c.id]; if (!p || !st) continue;
        const n = p[8], avg = p.slice(0, 8).reduce((a, v, i) => a + v * (i + 1), 0) / n, t4 = (p[0] + p[1] + p[2] + p[3]) / n;
        if (Math.abs(avg - st.avg) > maxAvg) { maxAvg = Math.abs(avg - st.avg); worst = c.id; }
        maxT4 = Math.max(maxT4, Math.abs(t4 - st.top4));
      }
      console.log(`  검산 (${base.length}개 랭크 합 vs ${RANK_LABEL} 한 번에): 판 수 ${tg} vs ${totalGames} (차이 ${tg - totalGames}), 조합 평균 등수 최대 차이 ${maxAvg.toFixed(4)} (조합 ${worst}), 순방 최대 차이 ${(maxT4 * 100).toFixed(3)}%p`);
    }
  } else if (fs.existsSync(RANKS_FILE)) fs.rmSync(RANKS_FILE); // 이번에 다 못 받았으면 예전 날짜 파일을 남기지 않음 (앱은 랭크 하나 방식으로 동작)

  // ---------- 아이콘 ----------
  if (SKIP_ICONS) { console.log("[4/5] 아이콘 건너뜀"); }
  else {
    console.log("[4/5] 아이콘 받는 중");
    const jobs = [];
    const CDN = `https://cdn.${SRC}/cdn-cgi/image/width=72,height=72,format=webp/https://cdn.${SRC}/file/${SRC_NAME}/`;
    for (const a of usedUnits) jobs.push(["u", a.toLowerCase(), CDN + "champions/" + a.toLowerCase() + ".png"]);
    for (const a of usedItems) jobs.push(["i", a.toLowerCase(), CDN + "items/" + a.toLowerCase() + ".png"]);
    for (const a of usedTraits) jobs.push(["t", a.toLowerCase(), CDN + "traits/" + a.toLowerCase() + ".png"]);
    for (const a of usedAugs) jobs.push(["a", a.toLowerCase(), CDN + "augments/" + augsOut[a].ic + ".png"]);
    let ok = 0, skip = 0, fail = [];
    const queue = [...jobs];
    async function worker() {
      while (queue.length) {
        const [dir, name, url] = queue.shift();
        const f = path.join(ICONS, dir, name + ".webp");
        if (fs.existsSync(f) && fs.statSync(f).size > 0) { skip++; continue; }
        try {
          const r = await fetch(url, { headers: { "User-Agent": UA, Accept: "image/webp,image/*" }, signal: AbortSignal.timeout(20e3) });
          if (!r.ok) throw new Error(r.status);
          fs.mkdirSync(path.dirname(f), { recursive: true });
          fs.writeFileSync(f, Buffer.from(await r.arrayBuffer()));
          ok++;
        } catch (e) { fail.push(dir + "/" + name); }
      }
    }
    await Promise.all(Array.from({ length: 6 }, worker));
    console.log(`  새로 받음 ${ok}, 기존 ${skip}, 실패 ${fail.length}${fail.length ? " (" + fail.slice(0, 8).join(", ") + ")" : ""}`);
  }
  console.log(`[5/5] 완료: 데이터 날짜 ${date} ${RUN_TIME} · 지난 ${DAYS}일`);
}

/**
 * 라이브 세트 알아내기: 조합 통계(지금 패치 실제 판)와 조합 정의의 세트 표시가 같고 판 수가 있을 때만 그 세트 (registry.mjs 의 liveSetFrom)
 * 게임 자료·예고(PBE) 파일은 보지 않음. 정하지 못하면 멈춤(exit 1) — 직전 세트로 이어 받으면 빈 자료가 올라갈 수 있어 지난 판을 그대로 둠
 * 받은 응답은 main 이 그대로 다시 씀 (요청이 늘지 않음)
 */
async function detectLive(days) {
  const [compsData, compsStats] = await Promise.all([
    once("compsData", () => getJson(`${API}/comps_data?queue=${QUEUE}`)),
    once(`compsStats${days}`, () => getJson(compsStatsUrl(days))),
  ]);
  const r = liveSetFrom({ compsData, compsStats });
  if (r.set) { console.log(`라이브 세트 ${r.set} (조합 통계·조합 정의 세트 표시 일치, 판 수 ${r.games.toLocaleString()})`); return r; }
  const prev = setNum((await prevData())[0]?.meta?.set) || SEASON.set;
  throw new Error(`라이브 세트를 정하지 못함 (${r.why}, 직전 세트 ${prev}) – 저장·발행하지 않고 멈춤 (지난 판 그대로)`);
}

/**
 * --academy-ko: TFT Academy 글 번역만 (통계 출처에는 요청하지 않음). 게임 용어는 지난 수집의 tools/raw/lookup.json,
 * 세트는 앱 assets data.json 의 meta.set 을 씀. translations.json 을 갱신하고 assets data.json 에 academyKo 칸만 넣음 (나머지 칸·모양 그대로)
 */
async function academyOnly() {
  const DATA_FILE = path.join(ASSETS, "data.json");
  const raw = fs.readFileSync(DATA_FILE, "utf8");
  const data = JSON.parse(raw);
  if (JSON.stringify(data) !== raw.replace(/\r?\n$/, "")) throw new Error("data.json 이 한 줄 모양이 아님 – 모양이 바뀔 수 있어 멈춤");
  const set = setNum(data.meta?.set);
  if (!set) throw new Error("data.json 에서 세트를 찾지 못함");
  KO_NAMES = (await loadSeason(set)).mod.koNames || {};
  const lookup = JSON.parse(fs.readFileSync(path.join(RAW, "lookup.json"), "utf8"));
  setGameTerms(lookup);
  const augBy = Object.fromEntries((lookup.augments || []).map((a) => [a.apiName, a]));
  const ak = await buildAcademyKo(set, { known: (a) => !!data.augs?.[a], augName: (a) => (augBy[a] ? koName(augBy[a].name) : "") });
  const crlf = fs.existsSync(TR_FILE) && fs.readFileSync(TR_FILE, "utf8").includes("\r\n"); // 내 PC 파일의 줄 끝 그대로
  const tr = JSON.stringify(trCache, null, 1);
  fs.writeFileSync(TR_FILE, crlf ? tr.replace(/\n/g, "\r\n") : tr);
  delete data.academyKo;
  if (Object.keys(ak).length) data.academyKo = ak;
  fs.writeFileSync(DATA_FILE, JSON.stringify(data) + (raw.endsWith("\n") ? "\n" : ""));
  console.log(`  assets data.json 에 academyKo ${Object.keys(ak).length}개 넣음`);
}

(async () => {
  if (ACAD_ONLY) { try { await academyOnly(); } catch (e) { console.error("TFT Academy 번역 실패:", hide(e.message)); process.exit(1); } return; }
  const t0 = Date.now();
  const [base, ...rest] = PERIODS;
  // 지난번 기간별 파일은 먼저 지움 (이번에 못 받은 기간이 옛 날짜로 올라가지 않게)
  fs.rmSync(PERIOD_DIR, { recursive: true, force: true });
  try { LIVE = await detectLive(base); await main(base, false); } catch (e) { console.error("수집 실패:", hide(e.message)); process.exit(1); }
  console.log(`  (지난 ${base}일: ${((Date.now() - t0) / 1000).toFixed(0)}초)`);
  // 나머지 기간: 하나씩 차례로. 실패한 기간만 빼고 계속 (기본 파일은 이미 저장됨)
  const done = [base];
  for (const d of rest) {
    const t1 = Date.now();
    try { await main(d, true); done.push(d); }
    catch (e) {
      console.warn(`  지난 ${d}일 실패 – 이 기간만 빼고 계속:`, hide(e.message));
      for (const f of [`data-${d}d.json`, `ranks-${d}d.json`]) fs.rmSync(path.join(PERIOD_DIR, f), { force: true });
    }
    console.log(`  (지난 ${d}일: ${((Date.now() - t1) / 1000).toFixed(0)}초)`);
  }
  console.log(`\n수집 끝: 기간 ${done.join("·")}일 · 전체 ${((Date.now() - t0) / 1000).toFixed(0)}초`);
})();
