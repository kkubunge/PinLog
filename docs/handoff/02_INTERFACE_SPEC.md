# 02. PinLog 인터페이스 및 프로토콜 명세

## 1. 데이터 모델 · Assets · 저장소 스키마
- **저장 파일**: `appContext.filesDir/pinlog_data.json` (`Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }`) — 외부 유료 API 키 없음(무키 구조). 쓰기는 `pinlog_data.json.tmp` 작성 후 `renameTo`(실패 시 복사) 원자 교체이며, `Dispatchers.IO` 전용 스코프에서 `Mutex` 직렬화 + 마지막 스냅샷만 기록(쓰기 병합). 디스크 일관성이 필요한 호출자는 `awaitPendingWrites()`로 대기.
- **통합 백업 ZIP 포맷 (`BackupArchive`)**: 엔트리 `pinlog_data.json`(루트 또는 하위 폴더 허용) + `media/<localFileName>`(참조 중인 파일만, 중복 제거, `Deflater.BEST_SPEED`). 복원 시 `media/` 하위 파일명만 추출(`^[A-Za-z0-9._-]{1,120}$`, `..` 세그먼트·디렉터리·그 외 경로 거부), 임시 폴더 `cacheDir/import_tmp_<epoch>/`에 푼 뒤 JSON 파싱 성공 → 복원 기록이 참조하는 파일만 `filesDir/media/`로 이동 → `importBackupJson`과 동일한 `id` 병합. ZIP/JSON 판별은 선두 4바이트 `50 4B 03 04`.
- **루트 `PinLogDatabase`**: `version: Int = 1`, `logs: List<TravelLog>`, `customRegions: List<CustomRegion>`, `settings: PinLogSettings`
- **`TravelLog`**:
  - `id`, `regionId`(`"11000"`, `"39000"`, `"IS_GULEOP"`, `"MT_BUKHANSAN"`, `"CUSTOM_<uuid8>"`)
  - `provinceName`, `cityName`, `placeTitle`, `visitDate`(`YYYY-MM-DD`, 시작일), `endDate`(`YYYY-MM-DD`, 종료일 — 비어있으면 미디어 촬영일 범위에서 자동 도출)
  - `note`, `rating`(1~5), `tags`(프리셋 10종: `캠핑`, `골프`, `바다`, `산`, `맛집`, `카페`, `가족여행`, `혼여행`, `야경`, `드라이브` + 사용자 커스텀 태그 자유 문자열 — `TagUtils.normalizeTag`: 선행 `#` 제거·공백 축약·최대 20자, `#` 없이 저장)
  - `latitude?`, `longitude?`, `mediaItems: List<MediaItem>` (기록당 최대 `MAX_MEDIA_ITEMS = 20`), `createdAtMillis`, `updatedAtMillis`
- **`MediaItem`**: `id`, `localFileName`(`pin_<epochMs>_<uuid8>.<ext>`), `mediaType`(`IMAGE`/`VIDEO`), `latitude?`, `longitude?`, `takenAtMillis?`, `durationMs?`, `sourceMediaKey?`(`"IMG:<id>"` / `"VID:<id>"` 자동 스캔 중복 방지 키)
- **`CustomRegion`**:
  - `id`(`CUSTOM_<uuid8>`), `category`(`SI_GUN`/`ISLAND`/`MOUNTAIN`), `provinceCode`, `name`, `latitude`, `longitude`, `radiusKm=2.0`
  - **중복 방지**: 동일 `provinceCode + category + cityName`(대소문자 무시) 존재 시 신규 생성 없이 기존 `KoreaRegion` 반환.
  - **카테고리 자동 추론 (`LogEditorSheet`)**: 이름 끝이 `산/봉/오름/령/재` → `MOUNTAIN`, `도/섬` → `ISLAND`.
- **`PinLogSettings`**: `autoCheckUpdateOnLaunch=true`, `skippedUpdateVersionCode=0`, `mapColorVisitedRegions=true`, `showPinLabels=true`, `themeMode=AppThemeMode.SYSTEM` (`SYSTEM` / `LIGHT` / `DARK`), `autoScan=AutoScanSettings()`.
- **`AutoScanSettings` & 자동 스캔 상태 파일**:
  - `enabled=false`, `frequency`(`DAILY`/`WEEKLY`), `dayOfWeek`(1=일~7=토), `hourOfDay=21`, `minute=0`, `lookback`(`DAYS_7`/`DAYS_30`/`DAYS_90`/`DAYS_365`/`ALL`), `maxMediaPerLog=10`(5/10/20, 절대 상한 20), `includeVideos=false`(켜면 50MB 이하 제한), `excludeScreenshots=true`, `excludedRegionIds`, `notifyOnAutoImport=true`.
  - 별도 저장 파일: `appContext.filesDir/auto_scan_state.json` (`processedMediaKeys` 최근 30,000건 상한 + `lastRun: AutoScanRunSummary?` + `manualCursorEndDate: String`). 백업 JSON 비대화 방지 목적.
  - **수동 스캔 날짜 구간 (`ManualScanWindowPlanner`)**: `lookback.days`가 N이면 `[cursor-(N-1), cursor]`(KST `yyyy-MM-dd`, 커서 빈 값/미래/형식 오류 → 오늘)를 스캔. 정상 완료 시 커서 = 구간 시작 - 1일, 후보 1,500건 초과(`truncated`)·오류 시 커서 유지, 갤러리의 가장 오래된 미디어 도달 시 커서 `""`(오늘부터 재시작). `ALL`은 구간 없이 미처리 전체. 예약 자동 스캔(`isManual=false`)은 커서 미사용(지금부터 최근 N일).
  - `AutoScanRunSummary` 추가 필드(기본값으로 레거시 호환): `scanRangeLabel: String?`, `truncated: Boolean`, `reachedOldest: Boolean`.
- **여행 기록 합치기 (`TravelLogMerger` / `PinLogRepository.mergeLogs(primaryLogId, otherLogIds)`)**:
  - 묶음 조건: 같은 `regionId` + `resolveLogDateRange` 기간이 겹치거나 1일 이내 인접(`AutoGalleryClusterer.areDateRangesOverlapOrAdjacent`, 연쇄 포함).
  - 합친 결과: 대표 기록의 `id`·`placeTitle`·좌표 유지, 기간 = 전체 최소~최대(`endDate` 명시), 미디어 = 대표 + 나머지(촬영 시각순) 중복 제거(`id`/`localFileName`/`sourceMediaKey`), 태그 합집합, 메모 중복 제거 후 줄바꿈 결합(다른 메모가 있으면 `"갤러리 자동 스캔으로 등록됨"` 생략), 별점 최고값, `createdAtMillis` 최솟값.
  - 거부(`MergeResult.Rejected`): 합친 미디어 20개 초과, 다른 지역, 합칠 대상 없음. 중복 제거로 빠진 파일은 다른 기록이 참조하지 않을 때만 `media/`에서 삭제.
- **여행 기간 계산 규격 (`TripDurationUtils`)**:
  - `calculateDays(startDate, endDate)`: `Asia/Seoul` 기준 일수 차이 `+ 1` (최소 1일, 1일=`"당일치기"`, N일=`"(N-1)박 N일"`).
  - `resolveLogDateRange(log)`: `endDate` 미지정 기존 기록도 `mediaItems.takenAtMillis` 최소~최대 날짜가 `visitDate`와 30일 이내면 자동 기간으로 반영.
- **Assets 지리 데이터**:
  - `korea_map_provinces.json`: 17개 시·도 `{ code, name, shortName, centerLat, centerLng, polygons: [[[lng, lat], ...]] }` (경북 `37`에 독도 미니 폴리곤 포함)
  - `korea_regions.json`: 377개 지역 (`SI_GUN` 159 / 대형 `ISLAND` 7 / 반경 `ISLAND` 96 / `MOUNTAIN` 115) — **좌표 순서는 GeoJSON `[longitude, latitude]`!**
- **미디어 저장 및 내장 갤러리 쿼리**:
  - 저장 경로: `filesDir/media/pin_<epochMs>_<uuid8>.<ext>` (리사이징 없이 32KB 버퍼 원본 복사).
  - 내장 갤러리(`MediaGalleryPickerDialog.queryDeviceGallery`): `MediaStore.Images` + `MediaStore.Video` 전체 무제한 조회, `DATE_TAKEN`(ms→s) 우선 / `DATE_ADDED` 폴백 내림차순 정렬.

## 2. 외부 API 호출 규격

### 2.1 OpenStreetMap Nominatim 역지오코딩 (`KoreaRegionResolver`)
- **호출 조건**: `Geocoder.isPresent()`가 false이거나 `Android Geocoder`가 3초 내 응답 실패할 때만 보조 폴백.
- **요청**: `GET https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat={lat:.6f}&lon={lng:.6f}&zoom=16&addressdetails=1&accept-language=ko`
- **필수 헤더**: `User-Agent: PinLogAndroid/1.0 (https://github.com/kkubunge/PinLog)`
- **타임아웃**: OkHttp `connect 4s / read 4s` + 코루틴 `withTimeoutOrNull(3000L)` (Android Geocoder도 3초 제한).

### 2.2 GitHub Releases 인앱 업데이터 (`AppUpdater`)
- `GITHUB_REPO = "kkubunge/PinLog"`, `APK_ASSET_NAME = "PinLog-debug.apk"`.
- 1차 `releases/download/latest/version.json?t={epochMs}` (`connect 15s / read 60s`) → 2차 `api.github.com/repos/kkubunge/PinLog/releases/tags/latest` 폴백.
- 캐시: `cacheDir/updates/PinLog-update.apk(.part)` (`>= 100KB` 검증 후 `FileProvider` `ACTION_VIEW`).
- UI 진입점: 메인 상단 `UpdateBannerCard` 및 설정 화면 내 별도 `업데이트` 서브 카테고리(`showUpdateCategory` → `UpdateCenterCard`).

## 3. Android Intent · 권한 · FileProvider
- **권한**: `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_MEDIA_LOCATION`, `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_EXTERNAL_STORAGE`(`maxSdkVersion="32"`), `REQUEST_INSTALL_PACKAGES`, `POST_NOTIFICATIONS`.
- **수신 Intent (`MainActivity`, `singleTask`)**: `ACTION_SEND`(`image/*`, `video/*`), `ACTION_SEND_MULTIPLE`(`image/*`, `video/*`, `*/*`), `EXTRA_STREAM` + `clipData` 합산 최대 20개. `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY` 포함 시 무시, `onCreate(savedInstanceState != null)` 시 스킵, 처리 후 `action=null`·`EXTRA_STREAM` 제거·`clipData=null`.
- **발신 Intent / SAF**:
  - 통합 백업 저장: `ActivityResultContracts.CreateDocument("application/zip")` 제안 파일명 `PinLog-backup-yyyyMMdd-HHmm.zip` → `openOutputStream(uri, "w")`에 `exportBackupZip` 스트리밍(실패 시 `DocumentsContract.deleteDocument`).
  - 백업 가져오기: `OpenDocument(["application/zip", "application/json", "*/*"])` → `PK` 헤더면 `importBackupZip`, 아니면 `importBackupJson`.
  - 기록만 공유: `cacheDir/exports/PinLog-backup.json` → `FileProvider` `ACTION_SEND`(`application/json`, `logs` + `customRegions` + `settings` 포함, **미디어 바이너리 미포함**). 복원 시 `migrateLegacyRegionIds()` + `customRegions` ID 병합 수행.
- **FileProvider (`${applicationId}.fileprovider`)**: `cache-path`(`updates/`, `exports/`), `files-path`(`media/`).

## 4. 필요 API 키 · 토큰 · 시크릿 참조표 (평문 금지)

| 항목 | 용도 | 저장 위치 | 비고 |
| :--- | :--- | :--- | :--- |
| 외부 API 키 | 불필요 | 없음 | 오프라인 벡터 지도 + 무료 Geocoder/Nominatim |
| `app/debug.keystore` | GitHub Actions 고정 디버그 서명 키 | 저장소 커밋 (`!debug.keystore`) | 교체 금지 |

## 5. 타 프로젝트 이식 및 재사용 가이드
1. **`KoreaMapCatalog` + `KoreaRegionResolver` + `assets/korea_*.json` (~324KB)**: 네트워크 없이 대한민국 377개 시·군·섬·산 GPS 매칭 및 주소 정규화 즉시 이식 가능.
2. **`MediaMetadataExtractor` + `MediaGalleryPickerDialog`**: Android 10~15 Photo Picker EXIF GPS 유실 방어 모듈.
3. **`KoreaIllustratedMap`**: 지도 SDK 무의존 경량 일러스트 벡터 지도 Compose 컴포넌트(라이트/다크 + 5종 마커).
4. **`AppUpdater` + `UpdateComponents` + CI**: `GITHUB_REPO`, `APK_ASSET_NAME`만 교체해 이식.
