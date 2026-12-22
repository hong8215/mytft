// 시즌(세트) 기본값 — 세트는 매 수집 때 라이브 통계로 알아냄 (registry.mjs 의 liveSetFrom)
//  - set: 라이브 세트를 알아내지 못했고 직전 배포본에도 세트가 없을 때 쓰는 세트 번호
//  - 세트별 시즌 기능은 set<번호>.mjs 의 features 에 등록 (없는 세트는 직전 세트 파일을 검사해 이어 씀)
//  새 세트 손보는 순서: tools/season/README.md
export const SEASON = {
  set: 19,
};
