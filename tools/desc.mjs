// MyTFT - 게임 자료의 설명 글(desc·statLine)을 앱에 보일 평문으로 바꿈
//  - <TFTCurveTable row="X" column="N" format="percent"/> → 곡선 값(curveValues, 없으면 curveTable)에서 N열(기본 1) 값
//    곡선은 [[열, 값], ...] 이고, 열 N 이하인 마지막 값을 씀 (없으면 첫 값)
//  - format: percent·p → ×100 + %, percentMinusOne → (값-1)×100 + %, invertedPercent → (1-값)×100 + %
//    바로 뒤 글자가 % 이면 % 를 붙이지 않음. 소수는 precision(기본 2)자리에서 반올림
//  - 값을 못 찾은 자리와 <TFTAttribute>(게임 중에 바뀌는 수, 예: 지금까지 받은 개수)는 「?」로 남김 (빼지 않음)
//  - <Rules> 등 글자 꾸밈 태그는 떼고 글만 남김, <img> 는 뺌, <br> 은 줄바꿈
//  - 옛 시즌의 @Var@ 자리표시자도 effects 에서 찾아 바꿈 (못 찾으면 「?」)

const lowerKey = (o, k) => {
  if (!o || !k) return undefined;
  if (o[k] !== undefined) return o[k];
  const f = Object.keys(o).find((x) => x.trim().toLowerCase() === String(k).trim().toLowerCase());
  return f === undefined ? undefined : o[f];
};

function curveAt(table, row, column) {
  const c = lowerKey(table, row);
  if (!Array.isArray(c) || !c.length) return null;
  const col = Number.isFinite(+column) && column !== "" && column != null ? +column : 1;
  let v = null;
  for (const p of c) if (Array.isArray(p) && p[0] <= col) v = p[1];
  if (v === null) v = Array.isArray(c[0]) ? c[0][1] : null;
  return typeof v === "number" ? v : null;
}

const round = (x, d) => { const m = Math.pow(10, d); return String(Math.round(x * m) / m); };

function fmt(v, format, precision) {
  const f = String(format || "").trim().toLowerCase();
  const d = precision != null && precision !== "" && Number.isFinite(+precision) ? +precision : 2;
  let x = v, pct = false;
  if (f === "percent" || f === "p") { x = v * 100; pct = true; }
  else if (f === "percentminusone") { x = (v - 1) * 100; pct = true; }
  else if (f === "invertedpercent") { x = (1 - v) * 100; pct = true; }
  return { text: round(x, d), pct };
}

const attrs = (tag) => { const o = {}; for (const m of tag.matchAll(/([\w-]+)\s*=\s*"([^"]*)"/g)) o[m[1].toLowerCase()] = m[2]; return o; };

/**
 * 설명 한 개를 평문으로. miss 배열을 주면 못 바꾼 자리를 이름과 함께 넣어 줌 (수집기 보고용)
 * @returns {string}
 */
export function descText(text, obj, miss) {
  if (typeof text !== "string" || !text) return "";
  const cv = obj?.curveValues, ct = obj?.curveTable;
  let out = "", last = 0;
  const re = /<\/>|<\/[^>]*>|<[^>]+>/g;
  let m;
  while ((m = re.exec(text)) !== null) {
    out += text.slice(last, m.index);
    last = m.index + m[0].length;
    const tag = m[0];
    if (tag.startsWith("</")) continue;
    const name = ((tag.match(/^<\s*([\w.:-]+)/) || [])[1] || "").toLowerCase();
    const a = attrs(tag);
    if (name === "tftcurvetable") {
      let v = curveAt(cv, a.row, a.column);
      if (v === null) v = curveAt(ct, a.row, a.column);
      if (v === null && a.fallbackrow) v = curveAt(cv, a.fallbackrow, a.column) ?? curveAt(ct, a.fallbackrow, a.column);
      if (v === null) { out += "?"; miss?.push(a.row); continue; }
      const f = fmt(v, a.format, a.precision);
      out += f.text + (f.pct && !/^\s*%/.test(text.slice(last)) ? "%" : "");
    } else if (name === "tftattribute") { out += "?"; miss?.push(a.attributeid || "TFTAttribute"); }
    else if (name === "br") out += "\n";
    // img·꾸밈 태그(Rules·Keyword·colorXxx 등)는 글만 남기고 태그는 뗌
  }
  out += text.slice(last);
  // 옛 시즌 형식 @Var@ / @Var*100@
  out = out.replace(/@([A-Za-z0-9_.]+)(\*100)?@/g, (_, k, x100) => {
    const v = lowerKey(obj?.effects, k);
    if (typeof v !== "number") { miss?.push(k); return "?"; }
    return round(x100 ? v * 100 : v, 2);
  });
  return out.replace(/\{[A-Za-z0-9_]+(?:\.[A-Za-z0-9_]+)+\}/g, "").replace(/\r\n|\r/g, "\n").replace(/[ \t]+\n/g, "\n").replace(/\n{3,}/g, "\n\n").trim();
}

// 능력치 줄(statLine)의 아이콘 → 한글 이름
const STAT_NAME = {
  health: "체력", ad: "공격력", ap: "주문력", as: "공격 속도", armor: "방어력", mr: "마법 저항력", mana: "마나",
  manaregen: "마나 회복", critchance: "치명타 확률", omnivamp: "모든 피해 흡혈", damageamp: "피해 증폭", dura: "내구력", coin: "골드",
};

/** 아이템 능력치 줄: "체력 +150 · 공격력 +15%" (아이콘 없는 값은 값만) */
export function statText(line, obj, miss) {
  if (typeof line !== "string" || !line) return "";
  const parts = [];
  for (const m of line.matchAll(/<TFTCurveTable\b[^>]*>/gi)) {
    const a = attrs(m[0]);
    let v = curveAt(obj?.curveValues, a.row, a.column);
    if (v === null) v = curveAt(obj?.curveTable, a.row, a.column);
    const ic = (a.icon || "").split(",")[0].trim().replace(/^icon\./i, "").toLowerCase();
    const nm = STAT_NAME[ic] || "";
    if (v === null) { miss?.push(a.row); parts.push((nm ? nm + " " : "") + "?"); continue; }
    const f = fmt(v, a.format, a.precision);
    parts.push((nm ? nm + " +" : "") + f.text + (f.pct ? "%" : ""));
  }
  return parts.join(" · ");
}
