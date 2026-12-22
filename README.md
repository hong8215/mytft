# MyTFT

롤토체스(TFT) 모바일 **오버레이 앱**의 개인용 판입니다. 원본 [FreeWorld TFT](https://github.com/freeworldtft/freeworld-tft) 소스를 고쳐 만든 비영리 개인 판입니다. 원본 제작자가 원하면 내립니다.

**📥 설치: [MyTFT.apk 받기](https://github.com/hong8215/mytft/releases/latest/download/MyTFT.apk)** (휴대폰에서 누르면 바로 받아집니다)

- 안드로이드 전용 (다른 앱 위에 표시 권한 사용)
- 통계: 이 저장소의 자동 실행이 매일 자정(한국 시간) MetaTFT 통계를 모아 `data` 가지에 덮어씀. 앱은 켤 때 받아 감
- 데이터 출처 도메인은 저장소 비밀값 `FW_SOURCE` 에만 있음

## 앱 만들기

1. `tools\mytft.keystore` · `tools\keystore.local` 에 서명 키·비밀번호가 있어야 함 (git 에 안 올림)
2. `app/src/main/assets/data.json` · `app/data.properties` 는 `data` 가지에서 받거나 `node tools/collect.mjs` 로 만듦
   - 앱에는 나눈 모양으로 들어감: `data.json`(가벼운 본 파일) + `comps_detail.json`(조합 상세 화면만 쓰는 칸, 상세를 처음 열 때 읽음). `data` 가지의 전부 든 `data.json` 을 넣어도 `build.ps1` 이 `tools/split.mjs --assets` 로 나눔
3. `powershell -File tools/build.ps1` → `MyTFT-날짜.apk`
4. 배포: Releases 에 `MyTFT.apk` 이름으로 올리고 `app.json` 의 `code` 를 그 판 번호로 바꾸면 앱에 「새 버전」 띠가 뜸

## 원본 새 기능 가져오기

`git fetch upstream` 뒤 `upstream/main` 을 합침.
