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
