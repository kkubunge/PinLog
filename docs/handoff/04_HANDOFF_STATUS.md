# 04. PinLog 작업 인계서 (기준일: 2026-12-21)

## 1. 완료된 기능 범위
- 17개 시·도 + 377개 시·군·섬·산 오프라인 벡터 지도(핀치 줌 0.85~6.5x, 팬, 더블탭 확대/리셋, 나침반).
- 시·군 통합 핀 집계 + 5종 커스텀 마커(물방울/산/야자수 섬/캠핑/골프) + 방문 횟수 1~5색 밴드 + `#캠핑`/`#골프` 음영 제외 및 세부 장소명 라벨.
- EXIF/ISO 6709 GPS·날짜 자동 추출 + Photo Picker GPS 손실 방어(내장 갤러리 + 4단계 원본 역추적).
- 5단계 오프라인 GPS 매칭 + Geocoder/Nominatim 하이브리드 역지오코딩, 여행 기간(`당일치기`/`N박 M일`) 자동 계산, 커스텀 지역 등록, 외부 `SEND`/`SEND_MULTIPLE` 공유 수신(최대 20개).
- 핀 상세 시트, 핀치줌 사진 뷰어 & `Media3 ExoPlayer` 동영상 재생기, 아카이브(지역별/타임라인/정복현황), 테마 3종, JSON 백업/복원, GitHub `latest` 인앱 업데이터.

## 2. 미완성 / 알려진 한계 / TODO
- 코드 내 명시적 `TODO`/`FIXME` 없음.
- 백업/복원이 JSON 텍스트 전용(`PinLog-backup.json`)으로 실제 사진/동영상 파일은 미포함.
- `MainActivity.handleShareIntent`에 `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY` 가드 및 `intent.action = null` 미적용.
- `PinLogRepository.saveDatabase` 메인 스레드 동기 쓰기 및 `LogEditorSheet` 취소 시 미참조 `media/` 고아 파일 잔존.
- `tags`는 프리셋 10종 칩 선택만 지원(커스텀 태그 입력 UI 없음).
- `KoreaMapCatalog` 주석의 "167개 시·군" 표기는 실제 `korea_regions.json` 377개와 차이.

## 3. 테스트 검증 방법
```powershell
cd d:\99_MyPJT\GoogleAI_PJT\PinLog
.\gradlew.bat testDebugUnitTest --stacktrace
# 또는 CI 동일 명령
gradle testDebugUnitTest assembleDebug --stacktrace --no-daemon
```
- **테스트 파일 3종 (총 9건 `@Test`)**:
  1. `AppUpdaterTest.kt` (1건): `versionCode`/`buildId` 업데이트 판정
  2. `KoreaMapCatalogTest.kt` (5건): 17시도/377지역 로드, 오프라인 GPS 매칭(제주 통합·군위 보정·해외 null), 섬·산 분리 매칭, 한국어 행정주소 정규화(동명 고성/광주 구분), 커스텀 지역 등록
  3. `MediaMetadataExtractorTest.kt` (3건): ISO 6709 파싱, EXIF·동영상 UTC→KST 날짜 변환, 당일치기/N박 M일 계산
- **기대 출력**: 9/9 PASS, `assembleDebug` 성공 및 `app/build/outputs/apk/debug/app-debug.apk` 생성.

## 4. 다음 개발 시작점 (Next Steps)
1. **통합 ZIP 백업/복원 도입** (`JangBiByeong` 패턴 이식): `pinlog_data.json` + `media/` 일괄 백업·복원.
2. **안정성 하드닝**: `MainActivity` 공유 인텐트 재진입 가드, `saveDatabase` 비동기 `Mutex + Dispatchers.IO` 전환, 미참조 미디어 고아 파일 청소기 추가.
3. **기능 확장**: 사용자 커스텀 태그 입력, 지도 상단 태그/카테고리 필터(`#캠핑`, `#골프`, 산/섬).
