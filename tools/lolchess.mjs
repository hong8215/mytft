// lolchess.gg (공개 공략 사이트) 에서 정적 자료를 받는 도구 — 정보 탭(상점 확률·골드·증강 등급)과 보상표에 씀
// - 하루 한 번 수집 때만 부르고, 요청 사이에 쉬어 감. 일반 브라우저 UA.
// - 페이지마다 season 값을 확인해 이번 세트(수집기가 라이브 통계로 정한 세트)가 아니면 쓰지 않음 (옛 시즌 숫자 방지)
export const LOLCHESS = "https://lolchess.gg";
export const DAKGG_API = "https://tft.dakgg.io/api/v1"; // lolchess 화면이 챔피언 정보(해금 조건)를 불러오는 자료 서버

const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/** 페이지 HTML 받기 (실패하면 예외). 매번 조금 쉬어 몰리지 않게 */
export async function lcPage(pathAndQuery) {
  await sleep(350);
  const r = await fetch(LOLCHESS + pathAndQuery, { headers: { "User-Agent": UA, "Accept-Language": "ko" }, signal: AbortSignal.timeout(30e3) });
  if (!r.ok) throw new Error(`lolchess ${pathAndQuery} -> HTTP ${r.status}`);
  return r.text();
}

/** 자료 서버 JSON 받기 */
export async function dakJson(pathAndQuery) {
  const r = await fetch(DAKGG_API + pathAndQuery, { headers: { "User-Agent": UA, Origin: LOLCHESS, Referer: LOLCHESS + "/", Accept: "application/json" }, signal: AbortSignal.timeout(30e3) });
  if (!r.ok) throw new Error(`dakgg ${pathAndQuery} -> HTTP ${r.status}`);
  return r.json();
}

/** 페이지 안의 시즌 값("season":"set19")이 이번 세트인지 */
export const isSeason = (html, set) => {
  const m = html.match(/"season":"set(\d+)"/);
  return !!m && +m[1] === +set;
};

const ENT = { amp: "&", lt: "<", gt: ">", quot: '"', apos: "'", nbsp: " ", "#39": "'", "#x27": "'" };
export const decode = (s) => s.replace(/&(#?\w+);/g, (m, k) => ENT[k] ?? (k[0] === "#" ? String.fromCodePoint(k[1] === "x" ? parseInt(k.slice(2), 16) : +k.slice(1)) : m));
/** 스타일·스크립트·그림(svg) 제거 */
export const clean = (html) => html.replace(/<style[\s\S]*?<\/style>/g, "").replace(/<script[\s\S]*?<\/script>/g, "").replace(/<svg[\s\S]*?<\/svg>/g, "").replace(/<!-- -->/g, "");
/** 태그를 지운 글자 (블록 태그 사이는 띄어 씀) */
export const text = (html) => decode(html.replace(/<br\s*\/?>/g, " ").replace(/<[^>]+>/g, " ")).replace(/\s+/g, " ").trim();

/**
 * <table> 을 칸 배열로: { head: [글자...], rows: [[칸 html...]] }
 * rowspan·colspan 은 펼쳐서 빈 칸("")으로 채움 (나무 모양 표에서 위 칸과 겹치지 않게)
 * 머리줄: <thead> 의 줄, 없으면 첫 줄이 모두 <th> 일 때
 */
export function parseTable(tableHtml) {
  const trs = tableHtml.match(/<tr\b[\s\S]*?<\/tr>/g) || [];
  const grid = [], isHead = [], carry = []; // carry[col] = 남은 rowspan 줄 수
  for (const tr of trs) {
    const cells = [...tr.matchAll(/<(t[hd])\b([^>]*)>([\s\S]*?)<\/\1>/g)];
    const row = [];
    let col = 0;
    const fillCarry = () => { while (carry[col] > 0) { carry[col]--; row[col] = ""; col++; } };
    for (const c of cells) {
      fillCarry();
      const rs = +((c[2].match(/rowspan="(\d+)"/) || [])[1] || 1), cs = +((c[2].match(/colspan="(\d+)"/) || [])[1] || 1);
      row[col] = { tag: c[1], attrs: c[2], html: c[3] };
      if (rs > 1) carry[col] = rs - 1;
      for (let k = 1; k < cs; k++) { col++; row[col] = ""; if (rs > 1) carry[col] = rs - 1; }
      col++;
    }
    fillCarry();
    grid.push(row);
    isHead.push(/<thead/.test(tableHtml) ? tableHtml.indexOf(tr) < tableHtml.indexOf("</thead>") : cells.length > 0 && cells.every((c) => c[1] === "th"));
  }
  const head = [], rows = [];
  grid.forEach((r, i) => {
    if (isHead[i] && rows.length === 0) { if (!head.length) for (let k = 0; k < r.length; k++) head.push(r[k] ? cellLabel(r[k]) : ""); }
    else rows.push(r);
  });
  return { head, rows };
}

/**
 * 칸 글자: 「긴 이름 / 짧은 이름」 span 두 개가 나란히 있으면(화면 폭에 따라 하나만 보임) 첫 것,
 * 글자가 없으면 aria-label (그림만 있는 머리 칸, 예: 「1성」)
 */
export function cellLabel(c) {
  const two = c.html.match(/^\s*<span[^>]*>([^<]*)<\/span>\s*<span[^>]*>[^<]*<\/span>\s*$/);
  const t = two ? text(two[1]) : text(c.html);
  return t || decode((c.attrs.match(/aria-label="([^"]*)"/) || c.html.match(/aria-label="([^"]*)"/) || [])[1] || "");
}

/**
 * 보상 그림에서 읽는 것: img = 대표 그림 이름(ico-gold.png → "gold", 모를 때 쓰는 ico-unknown 은 뺌),
 * cost = 「N단계 챔피언」 그림(ico-5cost-unit.png)의 코스트, stars = 그림 위 별(ico-stars-cost-5 = 2성, ico-stars-3-cost-5 = 3성)
 */
function pictureOf(h) {
  const o = {};
  const img = (h.match(/\/(?:guide\/rewards|rewards\/icons)\/ico-([a-z0-9-]+)\.png/) || [])[1];
  if (img && img !== "unknown") o.img = img;
  const cost = (h.match(/ico-(\d)cost-unit\.png/) || [])[1];
  if (cost) o.cost = +cost;
  const st = h.match(/ico-stars-(3-)?cost-\d\.svg/);
  if (st) o.stars = st[1] ? 3 : 2;
  return o;
}

/** 보상 칸 html → 조각 배열: 보상은 { key, n, label, img?, cost?, stars? }, 그 사이 글자(「OR」 등)는 { s } */
export function rewardParts(cellHtml) {
  const parts = [];
  // 보상 칸 두 가지: data-reward-key 가 있는 것(아이템·챔피언·골드 등)과
  // 그림+이름만 있는 「PortraitReward」(예: 8비트 125,000 「5단계 챔피언」 「4단계 챔피언」 — 키 없이 하나씩 따로)
  const re = /<div[^>]*data-reward-key="([^"]*)"[^>]*>([\s\S]*?)<\/div><\/div>|<div[^>]*class="[^"]*\bPortraitReward\b[^"]*"[^>]*>[\s\S]*?<span[^>]*class="name"[^>]*>([^<]*)<\/span>\s*<\/div>/g;
  let last = 0, m;
  const pushText = (h) => { const t = text(h); if (t) parts.push({ s: t }); };
  while ((m = re.exec(cellHtml))) {
    pushText(cellHtml.slice(last, m.index));
    if (m[1] === undefined) { parts.push({ key: "", n: 1, label: text(m[3]), ...pictureOf(m[0]) }); last = re.lastIndex; continue; }
    const inner = m[2];
    const cnt = (inner.match(/<span[^>]*>\s*x(\d+)\s*<\/span>/) || [])[1];
    const label = text(inner.replace(/<span[^>]*>\s*x\d+\s*<\/span>/, ""));
    parts.push({ key: decode(m[1]), n: cnt ? +cnt : 1, label, ...pictureOf(inner) });
    last = re.lastIndex;
  }
  pushText(cellHtml.slice(last));
  return parts;
}

/** 보상표 왼쪽 메뉴 → [{ side: "season"|"augment", group, items: [{ slug, name }] }] */
export function rewardMenu(html, set) {
  const out = [];
  const s = clean(html);
  for (const nav of s.matchAll(/<nav[^>]*aria-label="보상표 목록"[^>]*data-augment="(true|false)"[^>]*>([\s\S]*?)<\/nav>/g)) {
    const side = nav[1] === "true" ? "augment" : "season";
    const body = nav[2];
    const re = new RegExp(`<section[^>]*>\\s*<h3[^>]*>([\\s\\S]*?)<\\/h3>([\\s\\S]*?)<\\/section>|<a[^>]*href="/rewards/set${set}/([^"?]+)"[^>]*>([\\s\\S]*?)<\\/a>`, "g");
    for (const m of body.matchAll(re)) {
      if (m[1] !== undefined) {
        const items = [...m[2].matchAll(new RegExp(`href="/rewards/set${set}/([^"?]+)"[^>]*>([\\s\\S]*?)<\\/a>`, "g"))].map((a) => ({ slug: a[1], name: text(a[2]) }));
        out.push({ side, group: text(m[1]), items });
      } else {
        out.push({ side, group: text(m[4]), items: [{ slug: m[3], name: text(m[4]) }] }); // 묶음 밖에 따로 있는 항목 (예: 감사 임무)
      }
    }
  }
  return out;
}

/**
 * 보상표 한 페이지 → { title, updated, blocks }
 * blocks 는 본문 순서대로: { h: 2~5, t } 제목 / { p } 글 / { li, v, p } 목록 항목(이름·값·설명) / { tb: { head, rows } } 표 (칸은 html 그대로 — 보상 변환은 시즌 파일에서)
 */
export function rewardPage(html) {
  let s = clean(html);
  const nav = s.indexOf('aria-label="보상표 목록"');
  const a = s.indexOf("</aside>", nav);
  if (nav < 0 || a < 0) throw new Error("본문을 못 찾음");
  s = s.slice(a);
  const end = s.indexOf("</main>");
  if (end > 0) s = s.slice(0, end);
  // 단계 그림 칸(예: 고풍 「10 → 11레벨」 앞 「11」 레벨 그림 숫자)은 글이 아님 → 빼서 본문 글에 숫자가 섞이지 않게
  s = s.replace(/<div[^>]*class="step-visual"[^>]*>[\s\S]*?<\/div>/g, "");
  // 「굵은 제목 + 글」 상자(예: 고풍 「11레벨 달성」·「플레이어 전투 2연패」) → 「제목: 글」 한 줄 (제목이 빠지던 것)
  s = s.replace(/<div[^>]*class="(?:finale|failure)"[^>]*>\s*<strong[^>]*>([\s\S]*?)<\/strong>\s*<p\b[^>]*>([\s\S]*?)<\/p>\s*<\/div>/g, (m, t, x) => `<p>${text(t)}: ${text(x)}</p>`);
  const updated = (s.match(/<time dateTime="([^"]+)"/) || [])[1] || "";
  let title = "";
  const blocks = [];
  // 표 밖의 「확률 span (+ 이름 span) → 보상 div 들」 줄 (예: PvE 보상 목록은 div 격자) 은 「확률 | 보상」 표 하나로 모음
  let divTable = null;
  const re = /<(h[2-5])\b[^>]*>([\s\S]*?)<\/\1>|<table\b[\s\S]*?<\/table>|<li\b[^>]*>([\s\S]*?)<\/li>|<p\b[^>]*>([\s\S]*?)<\/p>|<span\b[^>]*>\s*(\d[\d.]*\s*%)\s*<\/span>(?:\s*<span\b[^>]*>([^<]*)<\/span>)?|<div[^>]*data-reward-key="[^"]*"[^>]*>[\s\S]*?<\/div><\/div>/g;
  const keys = (h) => (h.match(/data-reward-key=/g) || []).length;
  const total = keys(s); // 원본에 있는 보상 칸 수 — 읽어 낸 수와 다르면 convertRewards 가 그 페이지를 뺌
  let got = 0;
  for (const m of s.matchAll(re)) {
    if (m[5]) {
      if (!divTable) { divTable = { head: ["확률", "보상"], rows: [] }; blocks.push({ tb: divTable }); }
      divTable.rows.push([{ html: m[5] + (m[6] && m[6].trim() ? ` (${m[6].trim()})` : "") }, { html: "" }]);
      continue;
    }
    if (m[0].startsWith("<div")) { // 보상 칸: 확률 줄 바로 뒤에 있을 때만 그 줄의 보상으로 (아니면 못 읽은 것으로 셈)
      if (divTable && divTable.rows.length) { divTable.rows[divTable.rows.length - 1][1].html += m[0]; got += keys(m[0]); }
      continue;
    }
    divTable = null;
    if (m[1]) {
      const t = text(m[2]);
      if (!t) continue;
      if (t === "보상표 목록") continue; // 화면에 안 보이는 메뉴 제목
      if (!title && m[1] === "h2") { title = t; continue; }
      blocks.push({ h: +m[1][1], t });
    } else if (m[3] !== undefined) {
      const li = m[3];
      const hm = li.match(/<(h[2-5])\b[^>]*>([\s\S]*?)<\/\1>/);
      if (keys(li)) { blocks.push({ rw: li }); got += keys(li); } // 보상 아이콘이 든 목록 항목 → 보상 줄
      else if (hm) { // 제목이 든 목록 항목: 제목 + 나머지 글 (단계 설명은 「조건: 글」 처럼 항목마다 한 줄)
        blocks.push({ h: +hm[1][1], t: text(hm[2]) });
        const body = li.replace(hm[0], " ");
        const lines = [];
        let label = null;
        for (const x of body.matchAll(/<span[^>]*class="step-label"[^>]*>([\s\S]*?)<\/span>|<p\b[^>]*>([\s\S]*?)<\/p>/g)) {
          if (x[1] !== undefined) { if (label) lines.push(label); label = text(x[1]); continue; }
          const t = text(x[2]);
          if (t) { lines.push(label ? `${label}: ${t}` : t); label = null; }
        }
        if (label) lines.push(label);
        if (lines.length) for (const t of lines) blocks.push({ p: t });
        else { const rest = text(body); if (rest) blocks.push({ p: rest }); }
      } else {
        const name = text((li.match(/<strong[^>]*>([\s\S]*?)<\/strong>/) || [])[1] || "");
        const v = text((li.match(/<span[^>]*>([\s\S]*?)<\/span>/) || [])[1] || "");
        const p = text((li.match(/<p\b[^>]*>([\s\S]*?)<\/p>/) || [])[1] || "");
        if (name && (v || p) && text(li) === [v, name, p].filter(Boolean).join(" ")) blocks.push({ li: name, v, p }); // 「값 · 이름 · 설명」 으로 정확히 나뉠 때만
        else { const t = text(li); if (t) blocks.push({ p: t }); }
      }
    } else if (m[4] !== undefined) {
      if (keys(m[4])) { blocks.push({ rw: m[4] }); got += keys(m[4]); }
      else { const t = text(m[4]); if (t) blocks.push({ p: t }); }
    } else { blocks.push({ tb: parseTable(m[0]) }); got += keys(m[0]); }
  }
  // 화면이 자료를 불러오는 동안 띄우는 글(재결합 공연 「특성과 챔피언을 불러오는 중입니다.」)은 본문이 아님 → 뺌 (앱 RewardsFeature.loadingText 와 같은 기준) (12-28 사용자)
  return { title, updated, blocks: blocks.filter((b) => !(b.p !== undefined && b.li === undefined && isLoadingText(b.p))), missed: total - got };
}

/** 불러오는 중 안내 글: 짧은 한 줄이 「…불러오는 중입니다.」 / 「로딩 중…」 으로 끝남 (12-28 사용자) */
export const LOADING_RE = /^.{0,30}(불러오는|읽어 ?오는|로딩)\s*중(입니다)?\s*[.…]*$/;
export function isLoadingText(s) { return typeof s === "string" && s.trim().length <= 40 && LOADING_RE.test(s.trim()); }

// ================= 보상표 전체 받기 · 앱 모양으로 바꾸기 =================

/**
 * 보상표 메뉴와 모든 페이지를 받음 (실패한 페이지는 { err } 로 남기고 계속)
 * 돌려줌: { menu: [{ side, group, items: [{ slug, name }] }], pages: { slug: { title, updated, blocks } | { err } }, unlock: [...] | { err } }
 */
export async function fetchRewards(set, log = console.log) {
  const home = await lcPage(`/rewards/set${set}?hl=ko`);
  if (!isSeason(home, set)) throw new Error("보상표 첫 페이지의 시즌이 set" + set + " 이 아님");
  const menu = rewardMenu(home, set).filter((g) => g.side === "season");
  // 증강 보상표 메뉴는 증강 쪽 페이지에만 들어 있음
  try {
    const ah = await lcPage(`/rewards/set${set}/augment-chance?hl=ko`);
    if (isSeason(ah, set)) menu.push(...rewardMenu(ah, set).filter((g) => g.side === "augment"));
  } catch (e) { log("  보상표: 증강 보상표 메뉴 실패 – " + e.message); }
  if (!menu.length) throw new Error("보상표 메뉴를 못 읽음");
  const pages = {};
  let unlock = null;
  // 원본 표에 챔피언이 영어 키(예: 「TwistedFate 5장」「BaronNashor」)로 적힌 곳이 있어 한글 이름으로 바꾸는 데 씀
  let names = {};
  try {
    const j = await dakJson(`/data/champions?hl=ko&season=set${set}`);
    if (j.season === `set${set}`) {
      const cs = (j.champions || []).filter((c) => c.key && c.name);
      const dup = {}; for (const c of cs) dup[c.name] = (dup[c.name] || 0) + 1;
      const tag = { KDA: "K/DA", TrueDamage: "True Damage" }; // 같은 이름 챔피언 구분 (예: K/DA 아칼리 · True Damage 아칼리)
      for (const c of cs) {
        // 원본 표는 자료 서버 키(KaiSa) 또는 게임 이름(DA_Kaisa19 → Kaisa, DA_AkaliKDA19 → AkaliKDA) 어느 쪽으로든 적혀 있음
        const game = String(c.ingameKey || "").replace(/^DA_(\d+_)?/, "").replace(new RegExp(`_?${set}$`), "");
        let nm = c.name;
        if (dup[c.name] > 1) { const suf = game.replace(/^[A-Za-z]+?(?=(KDA|_?TrueDamage)$)/, "").replace(/^_/, ""); if (tag[suf]) nm = `${c.name}(${tag[suf]})`; }
        names[c.key] = nm;
        if (game && !names[game]) names[game] = nm;
      }
    }
  } catch (e) { log("  보상표: 챔피언 이름 사전 실패 – " + e.message); }
  for (const g of menu) for (const it of g.items) {
    if (pages[it.slug]) continue;
    try {
      if (it.slug === "unlock-conditions") { // 화면이 자료 서버에서 불러오는 표
        const j = await dakJson(`/data/champions?hl=ko&season=set${set}`);
        if (j.season !== `set${set}`) throw new Error("시즌 다름 " + j.season);
        unlock = (j.champions || []).filter((c) => c.unlock && c.unlock.desc).map((c) => ({
          key: c.ingameKey, name: c.name, cost: Array.isArray(c.cost) ? c.cost[0] : c.cost, desc: c.unlock.desc,
        }));
        pages[it.slug] = { title: it.name, updated: "", blocks: [] };
        continue;
      }
      if (it.slug === "augment-chance") { pages[it.slug] = { title: it.name, updated: "", blocks: [] }; continue; } // 정보 탭 자료로 보여 줌
      const html = await lcPage(`/rewards/set${set}/${it.slug}?hl=ko`);
      if (!isSeason(html, set)) throw new Error("시즌 다름");
      pages[it.slug] = rewardPage(html);
    } catch (e) { pages[it.slug] = { err: e.message }; }
  }
  return { menu, pages, unlock, names };
}

const pctOf = (s) => { const m = String(s).match(/^\s*(\d+(?:\.\d+)?)\s*%/); return m ? +m[1] / 100 : null; };

/**
 * 받은 보상표를 앱 모양으로 + 자동 점검
 * ctx: { unitBy, itemBy, augBy, traitBy, U, I, A, usedTraits, canonT, exceptions: { slug: 이유 } }
 * - 보상 아이디가 우리 게임 데이터에 정확히 있을 때만 아이콘(u/i), 글자는 원본 그대로(t)
 * - 「확률」 칸이 있는 표: 모든 줄이 「숫자%」 이고 합이 100% (±0.5%) 여야 함 (이름 칸이 있으면 이름별로 따로)
 * - 빈 칸(합친 칸이 아닌데 글자·보상이 없음)이 있으면 안 됨
 * 점검에 걸린 페이지는 통째로 빼고 problems 에 적음 (exceptions 에 있는 페이지는 확률 합 점검만 건너뜀)
 */
export function convertRewards(raw, ctx) {
  const { unitBy, itemBy, augBy, traitBy, U, I, A, usedTraits, canonT } = ctx;
  const exceptions = ctx.exceptions || {};
  const problems = [], pagesOut = [], stats = [];
  const reward = (r) => {
    const o = {};
    if (r.n > 1) o.n = r.n;
    const label = r.label && !/^DA_/.test(r.label) ? r.label : "";
    if (r.key === "Gold") { const m = label.match(/^(\d+)\s*골드$/); if (m) o.g = +m[1]; }
    else if (unitBy[r.key] && unitBy[r.key].cost > 0) { U(r.key); o.u = r.key; } // 상점 챔피언만 (알·더미 같은 특수 유닛은 글자로)
    else if (itemBy[r.key]) { I(r.key); o.i = r.key; }
    if (label) o.t = label;
    else if (!o.u && !o.i) o.t = r.label || r.key; // 우리 사전에 없는 아이디: 원본 글자 그대로
    // 앱 보상표 아이콘: r = 대표 그림 이름(앱 assets/icons/r, 골드·모루·복제기·「N단계 챔피언」 등), c = 코스트, st = 별(2·3성)
    if (r.img && !o.u && !o.i) o.r = r.img.replace(/-/g, "_");
    if (r.cost) o.c = r.cost;
    if (r.stars) o.st = r.stars;
    return o;
  };
  const cellOut = (c) => {
    if (!c) return null;
    // 「이름 <span class="note">조건</span>」 칸 (예: 트위스티드 페이트 특수 패): 이름과 조건을 나눠 둠 → 앱이 원래 보상표처럼 단계 카드로 그림
    const nm = c.html.match(/^([\s\S]*?)<span[^>]*class="note"[^>]*>([\s\S]*?)<\/span>\s*$/);
    if (nm && !/data-reward-key=/.test(c.html)) { const t = text(nm[1]), d = text(nm[2]); if (t && d) return [{ s: t, d }]; }
    // 「(2)」 + 능력치 그림 칸 (예: 고풍 레벨 표 줄 이름) → 그림 설명(aria-label)을 붙여 「(2) 공격력, 주문력 각각」 (「(2)」만 보여 무슨 줄인지 몰랐던 것)
    const tierM = c.html.match(/class="stat-tiers"[^>]*>([^<]*)<\/span>[\s\S]*?aria-label="([^"]*)"/);
    if (tierM && !/data-reward-key=/.test(c.html)) return [{ s: `${text(tierM[1])} ${decode(tierM[2])}`.trim() }];
    return rewardParts(c.html).map((x) => (x.s !== undefined ? { s: x.s } : reward(x)));
  };
  // 페이지 아이콘: 이름이 특성·챔피언·증강 이름과 정확히 같을 때만 (애매하면 아이콘 없음)
  const iconOf = (name) => {
    const t = Object.values(traitBy).filter((x) => x.name === name);
    if (t.length === 1) { usedTraits.add(canonT(t[0].apiName)); return { t: canonT(t[0].apiName) }; }
    const u = [...new Set(Object.values(unitBy).filter((x) => x.name === name && x.cost > 0))];
    if (u.length === 1) { U(u[0].apiName); return { u: u[0].apiName }; }
    const a = Object.values(augBy).filter((x) => x.name === name);
    if (a.length === 1) { A(a[0].apiName); return { a: a[0].apiName }; }
    return null;
  };
  for (const g of raw.menu) for (const it of g.items) {
    const pg = raw.pages[it.slug];
    const base = { id: it.slug, name: it.name, side: g.side, grp: g.group };
    const ic = iconOf(it.name);
    if (ic) base.icon = ic;
    if (!pg || pg.err) { problems.push(`${it.name}: 받기 실패 (${pg?.err || "없음"})`); continue; }
    if (it.slug === "augment-chance") { pagesOut.push({ ...base, info: "aug" }); stats.push({ name: it.name, kind: "정보 탭 증강 등급" }); continue; }
    if (it.slug === "unlock-conditions") {
      if (!Array.isArray(raw.unlock) || !raw.unlock.length) { problems.push(`${it.name}: 해금 조건 자료 없음`); continue; }
      const list = raw.unlock.map((c) => {
        const o = { n: c.name, c: c.cost, d: c.desc.replace(/%i:[^%]*%/g, "").replace(/\s+/g, " ").trim() };
        if (unitBy[c.key]) { U(c.key); o.u = c.key; }
        return o;
      }).sort((a, b) => a.c - b.c || a.n.localeCompare(b.n, "ko"));
      if (list.some((x) => !x.d || !x.c)) { problems.push(`${it.name}: 빈 해금 조건`); continue; }
      pagesOut.push({ ...base, unlock: list });
      stats.push({ name: it.name, kind: "해금", rows: list.length });
      continue;
    }
    // 예전에 받아 둔 원본(raw)에 남은 불러오는 중 안내 글도 뺌 (rewardPage 와 같은 기준) (12-28 사용자)
    if (pg.blocks) pg.blocks = pg.blocks.filter((b) => !(b.p !== undefined && b.li === undefined && isLoadingText(b.p)));
    const bad = [];
    if (pg.missed) bad.push(`보상 칸 ${pg.missed}개를 못 읽음`);
    // 내용 없는 제목: 바로 다음이 같은 급 이상 제목이거나 끝
    pg.blocks.forEach((b, i) => {
      if (!b.h) return;
      const nx = pg.blocks[i + 1];
      if (!nx || (nx.h && nx.h <= b.h)) bad.push(`「${b.t}」 아래 내용 없음`);
    });
    let tables = 0, rows = 0, heads = 0, lastHead = "";
    const blocks = pg.blocks.map((b) => {
      if (b.rw) return { rw: cellOut({ html: b.rw }) };
      if (!b.tb) { if (b.h) { heads++; lastHead = b.t; } return b; }
      tables++;
      const head = b.tb.head;
      const rws = b.tb.rows.map((r) => r.map(cellOut));
      rows += rws.length;
      // 빈 칸
      rws.forEach((r, ri) => r.forEach((c, ci) => { if (c && c.length === 0) bad.push(`표${tables} ${ri + 1}줄 ${ci + 1}칸 빈 칸`); }));
      if (head.some((h, i) => !h && i > 0)) bad.push(`표${tables} 머리 칸 비어 있음`); // 맨 왼쪽 모서리 칸은 비어도 됨
      if (!rws.length) bad.push(`표${tables} 줄 없음`);
      // 확률 합
      const pc = head.indexOf("확률");
      if (pc >= 0 && !exceptions[it.slug]) {
        const sums = {};
        rws.forEach((r, ri) => {
          const c = r[pc];
          if (c === null) return; // 위 칸과 합친 칸
          const t = c.map((x) => x.s ?? x.t ?? "").join(" ");
          const v = pctOf(t);
          if (v == null) { bad.push(`표${tables} ${ri + 1}줄 확률 「${t}」`); return; }
          const k = (t.match(/\(([^)]*)\)\s*$/) || [])[1] || ""; // 「31.6% (Base)」 → 이름별로 따로 합
          sums[k] = (sums[k] || 0) + v;
        });
        // 합이 맞아야 하는 값: 바로 위 제목에 「(82%)」 처럼 몫이 적혀 있으면 그 몫, 아니면 100%
        const want = pctOf((lastHead.match(/\((\d+(?:\.\d+)?\s*%)\)\s*$/) || [])[1] || "") ?? 1;
        const all = Object.values(sums).reduce((a, v) => a + v, 0);
        const each = Object.entries(sums).every(([, v]) => Math.abs(v - want) <= 0.005);
        if (!each && !(Object.keys(sums).length > 1 && Math.abs(all - want) <= 0.005)) // 이름별(예: Base·High Roll)로 나뉜 표는 전체 합으로
          bad.push(`표${tables} 확률 합 ${(all * 100).toFixed(2)}% (기대 ${Math.round(want * 1000) / 10}%)`);
      }
      return { tb: { head, rows: rws } };
    });
    if (bad.length) { problems.push(`${it.name}: ${bad.slice(0, 4).join(", ")}${bad.length > 4 ? ` 외 ${bad.length - 4}건` : ""} → 뺌`); continue; }
    if (!blocks.length) { problems.push(`${it.name}: 내용 없음 → 뺌`); continue; }
    pagesOut.push({ ...base, up: pg.updated, b: blocks });
    stats.push({ name: it.name, tables, rows, heads });
  }
  const names = raw.names || {};
  const keys = Object.keys(names).sort((a, b) => b.length - a.length);
  if (keys.length) {
    // 이름에 ( + . 같은 정규식 특수문자가 섞이면 회차 전체가 실패했음: 글자 그대로 찾게 처리 (12-28 사용자)
    const esc = (k) => k.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    const re = new RegExp(`(?<![A-Za-z])(${keys.map(esc).join("|")})(?![A-Za-z])`, "g");
    const fix = (v) => v.replace(re, (k) => names[k]);
    const walk = (o) => {
      if (Array.isArray(o)) return o.forEach(walk);
      if (o && typeof o === "object") for (const k of Object.keys(o)) {
        if (typeof o[k] === "string" && (k === "s" || k === "t" || k === "p" || k === "d" || k === "v")) o[k] = fix(o[k]);
        else walk(o[k]);
      }
    };
    walk(pagesOut);
  }
  return { pages: pagesOut, problems, stats };
}
