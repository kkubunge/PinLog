# PinLog 에이전트 개발 규칙

## 1. 작업 전 필수 선독
코드 수정·기능 추가 전에 반드시 아래 인수인계 문서 4종을 먼저 읽고 설계 의도와 제약을 확인하세요.
- `docs/handoff/01_ARCHITECTURE.md` — 오프라인 벡터 지도 구조, assets 메타, 파일 매핑
- `docs/handoff/02_INTERFACE_SPEC.md` — JSON/GeoJSON 스키마, Nominatim/AppUpdater 규격
- `docs/handoff/03_DECISIONS_AND_GOTCHAS.md` — ADR 및 **Do Not Touch** 제약
- `docs/handoff/04_HANDOFF_STATUS.md` — 완료 기능, 알려진 제약, 테스트 및 다음 작업

## 2. 핵심 Do Not Touch 제약
- **지도 라벨과 핀 레이어 분리 유지**: `KoreaIllustratedMap.kt`에서 모든 라벨을 먼저 그리고 모든 핀 헤드를 별도 루프 상단에 그릴 것.
- **`#캠핑`/`#골프` 특수 분기 유지**: 해당 태그 기록만 시·군 음영 제외 및 세부 장소명 라벨 표시.
- **오프라인 GPS 5단계 매칭 순서 유지**: `개별 섬 반경 → 명산 반경 → 시·군/대형섬 폴리곤 → 꼭짓점 25km → 중심점 35km`.
- **GeoJSON `[lng, lat]` 스왑**, **군위군/제주 통합 마이그레이션**, **`TripDurationUtils`의 `java.time` 금지(`minSdk 24`)**, **`app/debug.keystore` 교체 금지**.

## 3. 작업 후 문서 현행화 및 Git 규칙
- 기능 변경·버그 수정 완료 후 `docs/handoff/` 문서도 함께 업데이트할 것.
- 문서 전용 커밋에는 반드시 `[skip ci]`를 포함할 것.

## 4. 시크릿 보안 규칙
- 외부 API 키 없이 동작하는 앱이며, `app/debug.keystore`는 절대 교체하지 말고 `..\token.txt` 등 시크릿을 문서·커밋에 포함하지 말 것.

## 5. 엔지니어링 분석·다안 검토 및 검증 규칙 (Project Engineering & Verification Rules)
- **성급한 실행 금지 (Think & Verify First)**: 코드 수정 전 `docs/handoff/` 4종, 실제 소스코드, 설정 파일, 로그, Git 커밋 이력을 직접 확인해 팩트(Fact) 기반으로만 진행할 것(추측·가정 금지).
- **다각도 개발 방향 검토 (Multi-Option Analysis)**: 기능 구현·버그 수정 시 최소 2~3가지 접근 방식(아키텍처·알고리즘·구현 패턴)을 도출해 ① 장점·기대 효과, ② 단점·잠재 리스크(사이드 이펙트·성능·유지보수), ③ 예외 상황(Edge Case)·장애 대응력을 비교한 뒤, 가장 확실하고 안전한 최적안을 스스로 확정·구현하고 선택 근거를 명시할 것.
- **꼼꼼한 검증 및 자기 비판 (Self-Critique & Regression)**: 비판적 시각(Devil's Advocate)으로 경계값, 비정상 입력, 통신 지연/타임아웃, 메모리 누수, 동시성(Race Condition), 기존 모듈 회귀(Regression) 및 본 파일의 Do Not Touch 위반 여부를 반드시 점검할 것.
- **작업 완료 후 최종 체크리스트 보고**: 모든 개발·수정 작업 보고 마지막에 아래 체크리스트 검증 결과를 요약할 것:
  - [ ] 기존 로직과의 충돌 및 사이드 이펙트 여부 확인 완료
  - [ ] 주요 예외 상황(Edge Case)에 대한 방어 코드/처리 반영 완료
  - [ ] 대안 비교를 통한 최적의 구조 선택 근거 명시 완료
