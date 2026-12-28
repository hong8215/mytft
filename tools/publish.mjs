// 수집 결과를 배포용 폴더(out/)로 정리합니다.
// out/version.json : 앱이 하루 한 번 확인하는 작은 파일 (날짜, 패치, 필요한 아이콘 목록)
// out/data.json    : 앱 데이터 (전부 든 예전 모양 — 예전 판 앱은 이것만 받음)
// out/core.json · comps_detail.json : 같은 데이터를 나눈 것 (새 판 앱: 가벼운 본 파일 + 조합 상세, version.json 의 split)
// out/ranks.json   : 랭크별 통계 (앱이 고른 랭크끼리 더함, 없어도 앱은 동작)
// out/data-<N>d.json · ranks-<N>d.json : 기간별 통계 (1일·7일 등, 앱이 고른 기간만 받아 data.json 위에 덧씌움)
//                    data.json 과 같은 날짜·시각이고 둘 다 있을 때만 올리고, version.json 의 periods 에 적음
// out/patchnotes/<패치>.json : 이번 세트 패치별 변경 (앱이 지난 패치를 고를 때 받음)
// out/patch_snap.json : 패치별 게임 자료 수치 (다음 수집이 직전 패치와 비교하려고 받음, 앱은 안 받음)
// out/icons/...    : 이번 데이터에 쓰이는 아이콘만
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { merge, DETAIL_FILE } from "./split.mjs";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const ASSETS = path.join(ROOT, "app", "src", "main", "assets");
const OUT = path.join(ROOT, "out");
const data = JSON.parse(fs.readFileSync(path.join(ASSETS, "data.json"), "utf8"));
// 빈 자료 막기 (collect.mjs 가 먼저 막지만 한 번 더): 판 수 0 이거나 조합이 너무 적으면 out/ 을 만들지 않고 멈춤 → 지난 판 그대로
const MIN_COMPS = 10;
if (!data.meta?.games || (data.comps || []).length < MIN_COMPS) {
  console.error(`배포 중단: 자료가 비어 보임 (판 수 ${data.meta?.games || 0}, 조합 ${(data.comps || []).length}개 — 최소 ${MIN_COMPS}개 필요)`);
  process.exit(1);
}
if (data.meta.reused?.length) console.warn(`경고: 이번 판은 일부 칸을 직전 발행본에서 이어 씀 (${data.meta.reused.join(", ")})`);

fs.rmSync(OUT, { recursive: true, force: true });
fs.mkdirSync(OUT, { recursive: true });
// 수집기가 나눠 둔 모양(meta.split)이면: 나눈 두 파일을 그대로 올리고, 예전 앱용 data.json 은 둘을 합쳐 만듦
let isSplit = false;
if (data.meta?.split) {
  const detail = JSON.parse(fs.readFileSync(path.join(ASSETS, DETAIL_FILE), "utf8")); // 없거나 날짜가 다르면 멈춤 (예전 앱 data.json 을 못 만듦)
  fs.writeFileSync(path.join(OUT, "data.json"), JSON.stringify(merge(data, detail)));
  fs.copyFileSync(path.join(ASSETS, "data.json"), path.join(OUT, "core.json"));
  fs.copyFileSync(path.join(ASSETS, DETAIL_FILE), path.join(OUT, DETAIL_FILE));
  isSplit = true;
} else fs.copyFileSync(path.join(ASSETS, "data.json"), path.join(OUT, "data.json"));
// 랭크별 통계(있을 때만, 같은 날짜일 때만): 앱이 data.json 과 함께 받아 고른 랭크끼리 더함
const RANKS = path.join(ASSETS, "ranks.json");
let hasRanks = false;
if (fs.existsSync(RANKS)) {
  try { hasRanks = JSON.parse(fs.readFileSync(RANKS, "utf8")).date === data.meta.date; } catch (e) { console.warn("ranks.json 읽기 실패:", e.message); }
  if (hasRanks) fs.copyFileSync(RANKS, path.join(OUT, "ranks.json"));
}

// 기간별 통계: collect.mjs 가 tools/raw/periods 에 만든 것 중 data.json 과 짝(같은 날짜·시각)인 것만
const PERIOD_DIR = path.join(ROOT, "tools", "raw", "periods");
const periods = [data.meta.days || 3], periodData = [];
for (const d of [1, 3, 7, 14]) {
  if (d === periods[0]) continue;
  const df = path.join(PERIOD_DIR, `data-${d}d.json`), rf = path.join(PERIOD_DIR, `ranks-${d}d.json`);
  if (!fs.existsSync(df)) continue;
  try {
    const pd = JSON.parse(fs.readFileSync(df, "utf8"));
    if (pd.meta?.date !== data.meta.date || (pd.meta?.time || "") !== (data.meta.time || "")) { console.warn(`기간 ${d}일: 날짜·시각이 data.json 과 달라 뺌`); continue; }
    // 기본에 랭크별 통계가 있으면 기간 파일도 랭크별 통계가 있어야 함 (앱은 랭크별 통계로 숫자를 다시 계산함)
    let rk = false;
    if (fs.existsSync(rf)) { const pr = JSON.parse(fs.readFileSync(rf, "utf8")); rk = pr.date === pd.meta.date && (pr.time || "") === (pd.meta.time || ""); }
    if (hasRanks && !rk) { console.warn(`기간 ${d}일: 랭크별 통계가 없어 뺌`); continue; }
    fs.copyFileSync(df, path.join(OUT, `data-${d}d.json`));
    if (rk) fs.copyFileSync(rf, path.join(OUT, `ranks-${d}d.json`));
    periods.push(d); periodData.push(pd);
  } catch (e) { console.warn(`기간 ${d}일 읽기 실패:`, e.message); }
}
periods.sort((a, b) => a - b);

// 패치 수치 저장 파일 (tools/patchnotes.mjs): data 가지에 올려 두면 다음 수집이 받아 직전 패치와 비교함. 앱은 받지 않음
const SNAP = path.join(ROOT, "tools", "raw", "patch_snap.json");
if (fs.existsSync(SNAP)) fs.copyFileSync(SNAP, path.join(OUT, "patch_snap.json"));
// 이번 세트 패치별 변경 (tools/patchnotes.mjs, lolchess): 앱이 「패치 변경」에서 지난 패치를 고를 때 받음. 다음 수집도 여기서 이어 씀
const HIST = path.join(ROOT, "tools", "raw", "patchnotes");
if (fs.existsSync(HIST)) fs.cpSync(HIST, path.join(OUT, "patchnotes"), { recursive: true });

const icons = [];
const add = (t, keys) => { for (const k of keys) icons.push(t + "/" + k.toLowerCase()); };
for (const d of [data, ...periodData]) { add("u", Object.keys(d.units)); add("i", Object.keys(d.items)); add("t", Object.keys(d.traits)); add("a", Object.keys(d.augs)); }
const kept = [];
for (const p of [...new Set(icons)]) {
  const src = path.join(ASSETS, "icons", p + ".webp");
  if (!fs.existsSync(src)) continue;
  const dst = path.join(OUT, "icons", p + ".webp");
  fs.mkdirSync(path.dirname(dst), { recursive: true });
  fs.copyFileSync(src, dst);
  kept.push(p);
}
const ver = { date: data.meta.date, time: data.meta.time || "", patch: data.meta.patch, games: data.meta.games, comps: data.comps.length, ranks: hasRanks, periods, ...(isSplit ? { split: true } : {}), icons: kept };
// 새 세트(세트 파일 없이 이어 쓰는 중, data.season.from 있음)일 때만 세트 번호를 실음 → workflow 가 「새 시즌 세트 N 감지」 이슈를 엶
if (data.season && "from" in data.season) ver.set = data.season.set;
// 새 버전 알림(app.json)과 공지(notice.json): 저장소에 파일이 있으면 앱이 받아서 보여줌
for (const [key, file] of [["app", "app.json"], ["notice", "notice.json"], ["creator", "creator.json"]]) {
  const p = path.join(ROOT, file);
  if (fs.existsSync(p)) { try { const v = JSON.parse(fs.readFileSync(p, "utf8")); if (v && Object.keys(v).length) ver[key] = v; } catch (e) { console.warn(file + " 읽기 실패:", e.message); } }
}
fs.writeFileSync(path.join(OUT, "version.json"), JSON.stringify(ver));
console.log(`배포 준비: ${ver.date} · ${ver.patch} 패치 · 조합 ${ver.comps}개 · 아이콘 ${kept.length}개${hasRanks ? " · 랭크별 통계 포함" : ""}${isSplit ? " · 본 파일·조합 상세 나눔" : ""} · 기간 ${periods.join("·")}일`);
