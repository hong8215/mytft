// 수집 결과를 배포용 폴더(out/)로 정리합니다.
// out/version.json : 앱이 하루 한 번 확인하는 작은 파일 (날짜, 패치, 필요한 아이콘 목록)
// out/data.json    : 앱 데이터
// out/ranks.json   : 랭크별 통계 (앱이 고른 랭크끼리 더함, 없어도 앱은 동작)
// out/icons/...    : 이번 데이터에 쓰이는 아이콘만
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const ASSETS = path.join(ROOT, "app", "src", "main", "assets");
const OUT = path.join(ROOT, "out");
const data = JSON.parse(fs.readFileSync(path.join(ASSETS, "data.json"), "utf8"));

fs.rmSync(OUT, { recursive: true, force: true });
fs.mkdirSync(OUT, { recursive: true });
fs.copyFileSync(path.join(ASSETS, "data.json"), path.join(OUT, "data.json"));
// 랭크별 통계(있을 때만, 같은 날짜일 때만): 앱이 data.json 과 함께 받아 고른 랭크끼리 더함
const RANKS = path.join(ASSETS, "ranks.json");
let hasRanks = false;
if (fs.existsSync(RANKS)) {
  try { hasRanks = JSON.parse(fs.readFileSync(RANKS, "utf8")).date === data.meta.date; } catch (e) { console.warn("ranks.json 읽기 실패:", e.message); }
  if (hasRanks) fs.copyFileSync(RANKS, path.join(OUT, "ranks.json"));
}

const icons = [];
const add = (t, keys) => { for (const k of keys) icons.push(t + "/" + k.toLowerCase()); };
add("u", Object.keys(data.units)); add("i", Object.keys(data.items)); add("t", Object.keys(data.traits)); add("a", Object.keys(data.augs));
const kept = [];
for (const p of [...new Set(icons)]) {
  const src = path.join(ASSETS, "icons", p + ".webp");
  if (!fs.existsSync(src)) continue;
  const dst = path.join(OUT, "icons", p + ".webp");
  fs.mkdirSync(path.dirname(dst), { recursive: true });
  fs.copyFileSync(src, dst);
  kept.push(p);
}
const ver = { date: data.meta.date, time: data.meta.time || "", patch: data.meta.patch, games: data.meta.games, comps: data.comps.length, ranks: hasRanks, icons: kept };
// 새 버전 알림(app.json)과 공지(notice.json): 저장소에 파일이 있으면 앱이 받아서 보여줌
for (const [key, file] of [["app", "app.json"], ["notice", "notice.json"], ["creator", "creator.json"]]) {
  const p = path.join(ROOT, file);
  if (fs.existsSync(p)) { try { const v = JSON.parse(fs.readFileSync(p, "utf8")); if (v && Object.keys(v).length) ver[key] = v; } catch (e) { console.warn(file + " 읽기 실패:", e.message); } }
}
fs.writeFileSync(path.join(OUT, "version.json"), JSON.stringify(ver));
console.log(`배포 준비: ${ver.date} · ${ver.patch} 패치 · 조합 ${ver.comps}개 · 아이콘 ${kept.length}개${hasRanks ? " · 랭크별 통계 포함" : ""}`);
