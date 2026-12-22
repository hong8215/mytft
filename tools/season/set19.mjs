// 세트 19 파일 — 이번 세트에 쓰는 시즌 기능을 등록하고, 세트에 묶인 이름을 둠 (틀은 registry.mjs)
// 기능 하나 = features/<기능>.mjs 파일 하나 + 아래 features 에 등록 한 줄. 키가 앱 탭 id (data.json 의 season.features)
// 세트 파일이 없는 다음 세트에서는 이 파일을 이어 쓰고, 기능마다 check 를 통과한 것만 보임 (README.md 참고)
// 기능이 받는 ctx — fetch: { getJson, STAT, statQuery, setNo } · build/check: { set, setNo, unitBy, itemBy, traitBy, augBy, canonT, U, I, A, usedTraits, r2, r3 }
import collab from "./features/collab.mjs";
import rewards from "./features/rewards.mjs";

// 라이엇 한국어 데이터에 영어로 남은 이번 시즌 특성 이름
export const koNames = { "HEARTSTEEL": "하트스틸", "True Damage": "트루 데미지", "Ionic Spark": "이온 스파크" };

// 추천 아이템에서 뺄 것: 도적의 장갑은 아이템 없는 유닛에게 주는 아이템이라 추천으로 보이면 헷갈림
export const notRecommended = ["DA_ThiefsGloves", "DA_ThiefsGlovesRadiant"];

export const features = {
  collab,
  rewards: rewards({
    // 손 json(set19-rewards.json) 표 id → lolchess 페이지 이름 (lolchess 쪽이 빠졌을 때 대신 쓰는 짝)
    handSlug: { truedamage: "true-damage", hyperpop: "hyperpop", missfortune: "8-bit", twistedfate: "twisted-fate" },
    // 「확률」 칸 합이 원래 100% 가 아닌 표가 있는 페이지 (독립 확률 등) — 확률 합 점검만 건너뜀. 확인한 것만 적음
    exceptions: {},
  }),
};
