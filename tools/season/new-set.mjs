// 새 세트 파일 뼈대 만들기: node tools/season/new-set.mjs <세트 번호>
// 직전 세트 파일(set<그 앞 번호>.mjs)을 바탕으로 set<번호>.mjs 를 만들고, 손볼 곳에 TODO 를 남김
// 이미 있으면 만들지 않음. 기능 파일(features/*.mjs)은 세트 번호를 ctx 로 받으므로 그대로 씀
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { seasonFiles } from "./registry.mjs";

const DIR = path.dirname(fileURLToPath(import.meta.url));
const set = +process.argv[2];
if (!(set > 0)) { console.error("사용: node tools/season/new-set.mjs <세트 번호>"); process.exit(1); }
const dst = path.join(DIR, `set${set}.mjs`);
if (fs.existsSync(dst)) { console.error(`set${set}.mjs 가 이미 있습니다`); process.exit(1); }
const from = seasonFiles().filter((n) => n < set).pop();
if (!from) { console.error(`세트 ${set} 보다 앞 세트 파일이 없습니다`); process.exit(1); }

let s = fs.readFileSync(path.join(DIR, `set${from}.mjs`), "utf8");
const todo = (msg) => `// TODO(세트 ${set}): ${msg}\n`;
const sub = (re, fn) => { const before = s; s = s.replace(re, fn); return before !== s; };

// 주석 속 세트 번호
s = s.replace(new RegExp(`세트 ${from}\\b`, "g"), `세트 ${set}`).replace(new RegExp(`set${from}-rewards\\.json`, "g"), `set${set}-rewards.json`);
// 영어로 남은 이름: 지난 세트 것은 비움
sub(/export const koNames = \{[\s\S]*?\};/, () => todo("라이엇 한국어 자료에 영어로 남은 특성·유닛 이름을 적음 (수집 로그·앱 화면에서 영어 이름 확인)") + "export const koNames = {};");
sub(/export const notRecommended =/, (m) => todo("추천 아이템에서 뺄 아이템이 이번 세트에도 맞는지 확인") + m);
sub(/export const features = \{/, (m) => todo("등록할 시즌 기능 확인 — 이번 세트에 없는 기능은 줄을 지우고, 새 기능은 features/<기능>.mjs 파일 하나 + 여기 한 줄") + m);
sub(/handSlug: \{[\s\S]*?\}/, () => `handSlug: {} /* TODO(세트 ${set}): set${set}-rewards.json(손 표)을 만들 때만 표 id → lolchess 페이지 이름 */`);
sub(/exceptions: \{[\s\S]*?\}/, () => `exceptions: {} /* TODO(세트 ${set}): 확률 합이 원래 100% 가 아닌 lolchess 페이지가 있으면 적음 */`);

s = `// ★ new-set.mjs 가 세트 ${from} 파일을 바탕으로 만든 뼈대 — 「TODO(세트 ${set})」 를 모두 확인한 뒤 이 줄을 지움\n` + s;
fs.writeFileSync(dst, s);
console.log(`set${set}.mjs 를 만들었습니다 (바탕: set${from}.mjs). TODO ${(s.match(/TODO\(세트/g) || []).length}곳`);
console.log("다음: tools/season/README.md 의 순서대로");
