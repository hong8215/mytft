// 새 시즌 세트 알림 이슈 본문 만들기 — collect.mjs 가 남긴 tools/raw/new-season.json 을 마크다운으로 찍음
// 사용: node tools/season/issue.mjs > issue.md   (workflow 「새 시즌 세트 알림」 단계가 부름)
// 원본 사이트 주소는 쓰지 않음 (환경 변수 FW_SOURCE 값이 섞여 있으면 「원본 사이트」로 바꿈)
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..", "..");
const file = process.argv[2] || path.join(ROOT, "tools", "raw", "new-season.json");
const n = JSON.parse(fs.readFileSync(file, "utf8"));
const repo = process.env.GITHUB_REPOSITORY || "hong8215/mytft";
const readme = `https://github.com/${repo}/blob/main/tools/season/README.md`;

const L = [];
L.push(`라이브 통계(지금 패치 실제 판)가 **세트 ${n.set}**(으)로 바뀌었습니다${n.games ? ` (판 수 ${Number(n.games).toLocaleString("ko-KR")})` : ""}${n.patch ? ` · 패치 ${n.patch}` : ""}.`);
L.push(`수집기는 자동으로 세트 ${n.set} 데이터로 바꿨고, 세트 ${n.set} 파일(\`tools/season/set${n.set}.mjs\`)이 없어 ${n.from ? `세트 ${n.from} 파일의 시즌 기능을 검사해 통과한 것만 이어 씁니다` : "시즌 기능은 모두 숨겼습니다"}.`);
L.push("");
L.push(`손보는 순서: [tools/season/README.md](${readme})`);
L.push("");
L.push("## 시즌 전용 기능");
if (!n.kept.length && !n.hidden.length) L.push("- 이어 쓸 기능 없음");
for (const k of n.kept) L.push(`- [x] ${k.name} (\`${k.id}\`) — 이어 씀: ${k.why}`);
for (const h of n.hidden) L.push(`- [ ] ${h.name} (\`${h.id}\`) — 숨김: ${h.why}`);
L.push("");
L.push(`## 지난 세트${n.from ? ` ${n.from}` : ""} 게임 자료에 없던 것 (${n.systems.length}개)`);
if (!n.systems.length) L.push("- 찾은 것 없음 (또는 지난 세트 자료를 못 받음)");
for (const s of n.systems) L.push(`- [ ] ${s}`);
L.push("");
L.push("## 할 일");
L.push(`- [ ] \`node tools/season/new-set.mjs ${n.set}\` 로 세트 파일 뼈대 만들고 TODO 채우기`);
L.push("- [ ] 위 「새 것」 중 앱에 보일 것 정하기 (새 기능이면 `tools/season/features/` 에 파일 하나 + 세트 파일에 등록 한 줄)");
L.push("- [ ] 숨긴 기능은 자료가 나오면 세트 파일에서 다시 켜기");
L.push("- [ ] 수집 한 번 돌려 data 확인 후 이 이슈 닫기");

let body = L.join("\n");
const src = (process.env.FW_SOURCE || "").trim();
if (src) body = body.split(src).join("원본 사이트");
process.stdout.write(body + "\n");
