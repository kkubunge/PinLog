# 01. PinLog (대한민국 여행 발자국 지도) 시스템 아키텍처

## 1. 프로젝트 개요
- **목적**: 사진·동영상의 EXIF/ISO 6709 GPS와 촬영일을 자동 분석하여 외부 지도 SDK 없이 오프라인 대한민국 일러스트 벡터 지도(17개 시·도 + 377개 시·군·섬·산 + 사용자 커스텀 지역)에 여행 발자국 마커와 정복현황을 기록하는 Android 앱.
- **패키지 / Application ID**: `com.kkubunge.pinlog`
- **GitHub 저장소**: `https://github.com/kkubunge/PinLog.git` (기본 브랜치: `main`, 릴리스 APK: `PinLog-debug.apk`, 최신 빌드 기준: `v1.0.24 / #124`)

## 2. 실행 및 빌드 환경

| 항목 | 버전 / 구성 |
| :--- | :--- |
| Kotlin / Compose / Serialization | `2.0.21` |
| AGP / Gradle | `8.7.3` / `8.9` (`gradle/wrapper/gradle-wrapper.properties`, 로컬 `gradlew.bat` 미포함) |
| Java / JVM Target | `JDK 17` |
| Android SDK | `compileSdk = 35`, `targetSdk = 35`, `minSdk = 24` |
| Jetpack Compose BOM | `2024.12.01` (Material 3, `material-icons-extended`) |
| AndroidX 핵심 | `core-ktx:1.15.0`, `activity-compose:1.9.3`, `lifecycle-*:2.8.7`, `exifinterface:1.3.7`, `work-runtime-ktx:2.10.0` |
| 미디어 / 이미지 | `coil-compose:2.7.0`, `coil-video:2.7.0`, `media3-exoplayer:1.5.1`, `media3-ui:1.5.1` |
| 비동기 / 직렬화 / HTTP | `kotlinx-coroutines-android:1.9.0`, `kotlinx-serialization-json:1.7.3`, `okhttp3:4.12.0` |
| 테스트 | `junit:4.13.2`, `kotlinx-coroutines-test:1.9.0` |

### 빌드 · 테스트 · CI/CD
- **Gradle 실행 (Gradle 8.9 설치 환경 / CI)**: `gradle testDebugUnitTest assembleDebug --stacktrace --no-daemon`
- **CI/CD (`.github/workflows/android-build.yml`)**: `main`/`master` 푸시·PR·`workflow_dispatch` 시 `gradle/actions/setup-gradle@v4`로 Gradle 8.9 준비 + 고정 `app/debug.keystore` 서명 + `VERSION_CODE = 100 + GITHUB_RUN_NUMBER` + `VERSION_NAME = 1.0.${GITHUB_RUN_NUMBER}` + `BUILD_ID = short sha` 자동 주입 → `latest` 릴리스(`PinLog-debug.apk` + `version.json`) 배포. 실패 시 `ci-logs/last-build-errors.md` 자동 커밋(`[skip ci]`).

## 3. 디렉터리 트리 및 Assets 메타
```text
PinLog/
├── .github/workflows/android-build.yml
├── AGENTS.md / README.md
├── docs/handoff/{01_ARCHITECTURE,02_INTERFACE_SPEC,03_DECISIONS_AND_GOTCHAS,04_HANDOFF_STATUS}.md
├── build.gradle.kts / settings.gradle.kts / gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
├── release/PinLog-debug.apk               # 로컬 동기화본 (.gitignore 제외)
└── app/
    ├── build.gradle.kts / debug.keystore / proguard-rules.pro
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml        # ACCESS_MEDIA_LOCATION, READ_MEDIA_*, SEND/SEND_MULTIPLE, FileProvider
        │   ├── assets/
        │   │   ├── korea_map_provinces.json  # 80,757B · 17개 시·도 벡터 폴리곤 (독도 포함)
        │   │   └── korea_regions.json        # 243,225B · 총 377개 지역 (시군 159 / 대형섬 7 / 개별섬 96 / 명산 115)
        │   ├── res/drawable/ic_stat_pinlog.xml    # 자동 스캔 완료 알림용 단색 핀 아이콘
        │   ├── res/xml/file_paths.xml     # updates/, exports/, media/
        │   └── java/com/kkubunge/pinlog/
        │       ├── App.kt
        │       ├── model/PinLogModels.kt
        │       ├── data/{KoreaMapCatalog,PinLogRepository}.kt
        │       ├── location/{MediaMetadataExtractor,KoreaRegionResolver}.kt
        │       ├── autoscan/{AutoScanScheduleCalculator,AutoGalleryClusterer,AutoScanStateStore,AutoScanNotifier,GalleryAutoScanEngine,AutoScanScheduler,AutoGalleryScanWorker}.kt
        │       ├── update/AppUpdater.kt
        │       ├── util/{TripDurationUtils,TravelLogMerger,BackupArchive,MapMarkerKind,TagUtils}.kt
        │       └── ui/
        │           ├── {MainActivity,PinLogApp}.kt
        │           ├── components/{KoreaIllustratedMap,MediaViewerDialog,UpdateComponents}.kt
        │           ├── detail/RegionDetailSheet.kt
        │           ├── editor/{LogEditorSheet,MediaGalleryPickerDialog}.kt
        │           ├── archive/ArchiveScreen.kt
        │           ├── settings/{SettingsScreen,AutoScanSettingsSection}.kt
        │           └── theme/Theme.kt
        └── test/java/com/kkubunge/pinlog/
            ├── AppUpdaterTest.kt / AutoScanTest.kt / KoreaMapCatalogTest.kt / MediaMetadataExtractorTest.kt
            ├── ManualScanWindowPlannerTest.kt / TravelLogMergerTest.kt
            └── BackupArchiveTest.kt / MapMarkerKindTest.kt
```

## 4. 화면 구성 및 핵심 데이터 흐름

### 4.1 하단 탭 및 화면 구조 (`PinLogApp.kt`)
- **지도 (`PinLogTab.MAP`)**: 메인 대한민국 일러스트 지도 + 5종 마커(1~5색) + 상단 **마커 종류 필터 칩 바**(`MapMarkerFilterBar`, `resolveMarkerKind` 기준 다중 선택 → `filteredSummaries`만 지도에 전달) + **`+ 여행 기록` FAB(지도 탭 전용)**.
- **아카이브 (`PinLogTab.ARCHIVE`)**: 검색창 + `지역별` / `타임라인` / `정복현황`(17개 광역자치단체별 시·군·섬·산 통합 방문 횟수 및 방문 지역 칩) 3종 모드.
- **설정 (`PinLogTab.SETTINGS`)**: 화면 배경 테마(`폰 설정`/`화이트`/`다크`)·지도 표시 옵션, **통합 백업 저장(ZIP, SAF `CreateDocument`) / 백업 가져오기(ZIP·JSON 자동 판별) / 기록만 공유(JSON)**, 별도 **`갤러리 자동 스캔` 서브 화면**(`showAutoScanCategory`), 별도 **`업데이트` 서브 화면**(`showUpdateCategory`)으로 분리된 인앱 업데이터.

### 4.2 미디어 인입 → GPS·기간 분석 → 지도 렌더링 흐름
```mermaid
flowchart TD
  SRC["내장 갤러리 / Photo Picker / 원본 파일 / 외부 공유 (SEND/SEND_MULTIPLE)"] --> COPY["PinLogRepository.copyMediaToInternal()"]
  COPY --> META["MediaMetadataExtractor (EXIF / ISO6709 GPS + 4단계 원본 역추적)"]
  META --> DUR["TripDurationUtils (당일치기 / N박 M일)"]
  META --> RES["KoreaRegionResolver"]
  RES --> OFF["1) KoreaMapCatalog.findByPointOffline (5단계 우선 매칭)"]
  OFF --> ONL["2) Android Geocoder (3s) -> 3) OSM Nominatim (3s) 장소명 보강"]
  ONL --> SAVE["PinLogRepository.saveDatabase() : 메모리 StateFlow 즉시 갱신 -> IO 스코프 쓰기 병합 -> filesDir/pinlog_data.json"]
  SAVE --> SUM["buildSummaries() (regionId 단위 핀 집계)"]
  SUM --> FILTER["PinLogApp 마커 종류 필터 (resolveMarkerKind)"]
  FILTER --> MAP["KoreaIllustratedMap (시도 면 -> 일반 시군 음영 -> 라벨 레이어 -> 5종 마커 레이어)"]
```

### 4.3 마커 시각 규칙 (`KoreaIllustratedMap.kt`)
- **5종 마커 모양**: `#골프` 태그(그린+깃발) > `#캠핑` 태그(A-프레임 텐트) > `ISLAND`(야자수+파도 섬) > `MOUNTAIN`(쌍봉우리 설산) > `SI_GUN`(슬림 물방울 핀포인트).
- **방문 횟수별 1~5색 팔레트 (`visitPinPalette`)**: 1회 `#E64833`(빨강) → 2회 `+#F59E0B`(주황) → 3회 `+#10B981`(민트) → 4회 `+#3B82F6`(블루) → 5회+ `+#8B5CF6`(퍼플).

## 5. 핵심 파일 · 클래스 · 함수 1줄 매핑표

| 파일 | 핵심 심볼 | 1줄 역할 |
| :--- | :--- | :--- |
| `App.kt` | `App` | `PinLogRepository`, `AppUpdater`, `GalleryAutoScanEngine` 싱글턴, 시작 시 고아 미디어 청소(`cleanupOrphanMediaAsync`)·자동 스캔 예약 유지·자동 업데이트 확인 |
| `MainActivity.kt` | `MainActivity`, `SharedMediaPayload`, `handleShareIntent`, `clearShareIntent` | `singleTask` 진입, 외부 `SEND`/`SEND_MULTIPLE` 공유 수신(최대 20개, 최근 앱 복귀·재생성 재진입 가드, 처리 후 인텐트 비움), 설치 권한 복귀 재개 |
| `PinLogApp.kt` | `PinLogApp`, `MapMarkerFilterBar` | 3탭 스캐폴드(지도 탭 전용 FAB), 지도 상단 마커 종류 필터, 시스템/화이트/다크 테마 및 상태바 아이콘 제어, 공유 페이로드 연결 |
| `PinLogModels.kt` | `PinLogDatabase`, `TravelLog`, `MediaItem`, `CustomRegion`, `RegionCategory`, `AppThemeMode`, `RegionSummary` | 여행 기록·미디어·커스텀 지역·설정·지도 집계 모델 |
| `KoreaMapCatalog.kt` | `fromStreams`, `setCustomRegions`, `findByPointOffline`, `resolveFromAddressStrings`, `isPointInPolygon` | 17시도/377지역+커스텀 지역 관리, 5단계 오프라인 GPS 매칭, 행정구역 정규화 |
| `PinLogRepository.kt` | `saveDatabase`/`flushPendingSnapshot`/`awaitPendingWrites`, `migrateLegacyRegionIds`, `addCustomRegion`, `buildSummaries`, `copyMediaToInternal`, `upsertLogsBatch`, `mergeLogs`, `deleteUnreferencedMediaFiles`, `cleanupOrphanMediaAsync`, `exportBackupJson`/`importBackupJson`, `exportBackupZip`/`importBackupZip` | JSON DB(IO 비동기 쓰기 병합), 레거시 제주 통합, 커스텀 지역 저장, 원본 미디어 복사, 고아 미디어 정리, JSON/ZIP 백업 병합 복원 |
| `BackupArchive.kt` (`util`) | `BackupArchive.write/read/isZipHeader/safeMediaFileName` | `pinlog_data.json` + `media/*` ZIP 스트리밍 쓰기·읽기(Zip Slip 방지, 누락 파일 집계) — Android 무의존 |
| `MapMarkerKind.kt` (`util`) | `MapMarkerKind`, `resolveMarkerKind` | 5종 마커 종류 판정 규칙(지도 렌더링·상단 필터 공유, `KoreaIllustratedMap`은 `private typealias MapMarkerShape` 로 참조) |
| `TagUtils.kt` (`util`) | `TagUtils.normalizeTag/parseTags` | 커스텀 태그 정규화(선행 `#`·공백 정리, 20자 제한, 쉼표/`#` 다중 파싱) |
| `MediaMetadataExtractor.kt` | `extract`, `extractMediaStoreId`, `lookupOriginalByNameAndSize`, `parseIso6709Location` | EXIF/ISO6709 GPS·날짜 추출 및 Photo Picker GPS 스트립 역추적 |
| `KoreaRegionResolver.kt` | `resolve`, `fetchGeocoderAddress`, `fetchNominatim` | 오프라인 우선 + Geocoder/Nominatim 하이브리드 역지오코딩 |
| `TripDurationUtils.kt` | `extractDateRangeFromMedia`, `formatDurationLabel`, `resolveLogDateRange` | `minSdk 24` 호환(`SimpleDateFormat` KST) 여행 기간 계산 |
| `KoreaIllustratedMap.kt` | `KoreaIllustratedMap`, `resolveMarkerShape`, `RegionPinLabel`, `RegionPinHead` | 라이트/다크 벡터 지도 캔버스, `#캠핑`/`#골프` 분기, 5종 마커(1~5색), 라벨/마커 레이어 분리 |
| `LogEditorSheet.kt` | `LogEditorSheet`, `RegionPickerDialog`, `AddCustomRegionDialog` | 닫힘 방지 전체화면 다이얼로그 에디터, 최대 20개 미디어, 프리셋+커스텀 태그 입력, 시·군·섬·산 검색 및 커스텀 지역 추가, 취소/제거 시 세션 복사 파일 정리(`onDiscardMedia`) |
| `MediaGalleryPickerDialog.kt` | `MediaGalleryPickerDialog`, `queryDeviceGallery` | 원본 GPS 보존 `MediaStore` 전체 조회(무제한) 내장 3열 갤러리 피커 |
| `MediaViewerDialog.kt` | `MediaViewerDialog`, `ZoomablePhotoContent`, `VideoPlayerContent` | 핀치줌(1~4.5x) 사진 뷰어 + `Media3 ExoPlayer` 동영상 재생기 |
| `RegionDetailSheet.kt` | `RegionDetailSheet`, `TravelLogDetailCard` | 마커 터치 시 열리는 지역별 상세 기록 시트(기간 배지·미디어 썸네일·수정/삭제) |
| `ArchiveScreen.kt` | `ArchiveScreen`, `ConquestStatusList` | 지역별/타임라인/17개 광역자치단체 정복현황(횟수 + 클릭 가능한 방문 지역 칩) |
| `SettingsScreen.kt` | `SettingsScreen` | 테마 3종·지도 표시 설정, 통합 ZIP 백업 저장(`CreateDocument`)·ZIP/JSON 자동 판별 가져오기·JSON 공유, 별도 `갤러리 자동 스캔`·`업데이트` 서브 화면 진입 |
| `AutoScanSettingsSection.kt` | `AutoScanSettingsScreen`, `ExcludedRegionPickerDialog` | 매일/매주 실행 시각·기간·첨부 제한·동영상/스크린샷/알림·제외 지역·수동 실행 및 이력 초기화 UI |
| `GalleryAutoScanEngine.kt` | `GalleryAutoScanEngine`, `AutoScanUiState` | `Mutex` 직렬화 기반 갤러리 스캔, 오프라인 GPS 5단계 매칭, 클러스터 생성/병합 및 배치 저장 |
| `AutoGalleryClusterer.kt` | `AutoGalleryClusterer`, `ClusterMergeAction` | 동일 지역+연속일(인접 1일 이내) 클러스터링, 균등 샘플링, 기존 로그 병합 계획 |
| `AutoScanScheduleCalculator.kt` | `AutoScanScheduleCalculator` | `java.util.Calendar` 기반 매일/매주 다음 실행 시각 계산 및 포맷터 |
| `TravelLogMerger.kt` (`util`) | `TravelLogMerger` | 같은 지역 + 겹치거나 1일 이내로 이어지는 기간의 기록 묶음 탐지 및 대표 기록 기준 합치기(미디어 중복 제거·20개 상한) — `RegionDetailSheet` 합치기 배너/다이얼로그, `PinLogRepository.mergeLogs` |
| `ManualScanWindowPlanner.kt` | `ManualScanWindowPlanner` | 수동 "지금 바로 스캔"의 N일 날짜 구간·다음 커서(이전 N일) 계산 (Daylog `ScheduledScanPlanner` 커서 방식 이식) |
| `AutoScanScheduler.kt` / `AutoGalleryScanWorker.kt` | `AutoScanScheduler`, `AutoGalleryScanWorker` | `WorkManager` 체이닝 `OneTimeWorkRequest` 예약/재예약 및 백그라운드 실행 워커 |
| `AutoScanStateStore.kt` / `AutoScanNotifier.kt` | `AutoScanStateStore`, `AutoScanNotifier` | 경량 `auto_scan_state.json` 영속 상태 관리(상한 30,000건) 및 Android 13+ 권한 체크 알림 |
| `AppUpdater.kt` | `checkForUpdate`, `startDownloadAndInstall`, `resumePendingInstallIfPermitted` | GitHub `latest` 릴리스 원터치 인앱 업데이터 |
