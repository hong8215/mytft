// 이번 시즌(세트) 설정 — 세트 번호와 시즌 전용 기능 목록은 여기에만 둔다.
// 시즌이 바뀌면: tools/season/set<번호>.mjs 를 새로 만들고 아래 set·features 만 바꾼다.
//  - set: 라이엇 데이터 파일 이름(TFTSet<번호>_latest_ko_kr.json)과 시즌 파일(set<번호>.mjs)에 쓰임
//  - features: 이번 시즌 전용 기능. data.json 의 season.features 로 들어가고,
//    앱은 이 목록에 있는 기능만 탭을 보인다 (예: "collab" → 「콜라보」 탭, "rewards" → 「보상표」 탭)
export const SEASON = {
  set: 19,
  features: ["collab", "rewards"],
};

/** 이번 시즌 파일(set<번호>.mjs)을 불러옴 */
export function loadSeason() {
  return import(`./set${SEASON.set}.mjs`);
}
