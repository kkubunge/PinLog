# 01. PinLog (대한민국 여행 발자국 지도) 시스템 아키텍처

## 1. 프로젝트 개요
- **목적**: 사진·동영상의 EXIF/ISO 6709 GPS와 촬영일을 자동 분석하여 외부 지도 SDK 없이 오프라인 대한민국 일러스트 벡터 지도(17개 시·도 + 377개 시·군·섬·산)에 여행 발자국 핀과 정복현황을 기록하는 Android 앱.
- **패키지 / Application ID**: `com.kkubunge.pinlog`
- **GitHub 저장소**: `https://github.com/kkubunge/PinLog.git` (기본 브랜치: `main`, 릴리스 APK: `PinLog-debug.apk`)

## 2. 실행 및 빌드 환경

| 항목 | 버전 / 구성 |
| :--- | :--- |
| Kotlin / Compose / Serialization | `2.0.21` |
| AGP / Gradle Wrapper | `8.7.3` / `8.9` |
| Java / JVM Target | `JDK 17` |
| Android SDK | `compileSdk = 35`, `targetSdk = 35`, `minSdk = 24` |
| Jetpack Compose BOM | `2024.12.01` (Material 3, `material-icons-extended`) |
| AndroidX 핵심 | `core-ktx:1.15.0`, `activity-compose:1.9.3`, `lifecycle-*:2.8.7`, `exifinterface:1.3.7` |
| 미디어 / 이미지 | `coil-compose:2.7.0`, `coil-video:2.7.0`, `media3-exoplayer:1.5.1`, `media3-ui:1.5.1` |
| 비동기 / 직렬화 / HTTP | `kotlinx-coroutines-android:1.9.0`, `kotlinx-serialization-json:1.7.3`, `okhttp3:4.12.0` |
| 테스트 | `junit:4.13.2`, `kotlinx-coroutines-test:1.9.0` |

### 빌드 · 테스트 · CI/CD
- **로컬 실행**: `.\gradlew.bat testDebugUnitTest --stacktrace` (또는 `gradle testDebugUnitTest assembleDebug --stacktrace --no-daemon`)
- **CI/CD (`.github/workflows/android-build.yml`)**: `main`/`master` 푸시·PR 시 고정 `app/debug.keystore` 서명 + `VERSION_CODE = 100 + GITHUB_RUN_NUMBER` + `BUILD_ID = short sha` 자동 주입 → `latest` 릴리스(`PinLog-debug.apk` + `version.json`) 배포. 실패 시 `ci-logs/last-build-errors.md` 자동 커밋(`[skip ci]`).

## 3. 디렉터리 트리 및 Assets 메타
```text
PinLog/
├── .github/workflows/android-build.yml
├── build.gradle.kts / settings.gradle.kts / gradle.properties
├── release/PinLog-debug.apk
└── app/
    ├── build.gradle.kts / debug.keystore / proguard-rules.pro
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml       # ACCESS_MEDIA_LOCATION, READ_MEDIA_*, SEND/SEND_MULTIPLE, FileProvider
        │   ├── assets/
        │   │   ├── korea_map_provinces.json  # 80,757B · 17개 시·도 벡터 폴리곤
        │   │   └── korea_regions.json        # 243,225B · 총 377개 지역 (시군 159 / 대형섬 7 / 개별섬 96 / 명산 115)
        │   ├── res/xml/file_paths.xml    # updates/, exports/, media/
        │   └── java/com/kkubunge/pinlog/
        │       ├── App.kt
        │       ├── model/PinLogModels.kt
        │       ├── data/{KoreaMapCatalog,PinLogRepository}.kt
        │       ├── location/{MediaMetadataExtractor,KoreaRegionResolver}.kt
        │       ├── update/AppUpdater.kt
        │       ├── util/TripDurationUtils.kt
        │       └── ui/
        │           ├── {MainActivity,PinLogApp}.kt
        │           ├── components/{KoreaIllustratedMap,MediaViewerDialog,UpdateComponents}.kt
        │           ├── detail/RegionDetailSheet.kt
        │           ├── editor/{LogEditorSheet,MediaGalleryPickerDialog}.kt
        │           ├── archive/ArchiveScreen.kt
        │           ├── settings/SettingsScreen.kt
        │           └── theme/Theme.kt
        └── test/java/com/kkubunge/pinlog/
            ├── AppUpdaterTest.kt
            ├── KoreaMapCatalogTest.kt
            └── MediaMetadataExtractorTest.kt
```

## 4. 핵심 데이터 흐름

```mermaid
flowchart TD
  SRC["내장 갤러리 / Photo Picker / 외부 공유 (SEND/SEND_MULTIPLE)"] --> COPY["PinLogRepository.copyMediaToInternal()"]
  COPY --> META["MediaMetadataExtractor (EXIF / ISO6709 GPS + 4단계 원본 역추적)"]
  META --> DUR["TripDurationUtils (당일치기 / N박 M일)"]
  META --> RES["KoreaRegionResolver"]
  RES --> OFF["1) KoreaMapCatalog.findByPointOffline (5단계 우선 매칭)"]
  OFF --> ONL["2) Android Geocoder (3s) -> 3) OSM Nominatim (3s) 장소명 보강"]
  ONL --> SAVE["filesDir/pinlog_data.json (레거시 제주 통합 마이그레이션)"]
  SAVE --> SUM["buildSummaries() (regionId 단위 핀 집계)"]
  SUM --> MAP["KoreaIllustratedMap (시도 면 -> 음영 -> 라벨 레이어 -> 5종 마커 레이어)"]
```

## 5. 핵심 파일 · 클래스 · 함수 1줄 매핑표

| 파일 | 핵심 심볼 | 1줄 역할 |
| :--- | :--- | :--- |
| `App.kt` | `App` | `PinLogRepository`, `AppUpdater` 싱글턴 및 시작 시 자동 업데이트 확인 |
| `PinLogModels.kt` | `PinLogDatabase`, `TravelLog`, `MediaItem`, `CustomRegion`, `RegionSummary` | 여행 기록·미디어·커스텀 지역·설정·지도 집계 모델 |
| `KoreaMapCatalog.kt` | `fromStreams`, `findByPointOffline`, `resolveFromAddressStrings`, `isPointInPolygon` | 17시도/377지역 관리, 5단계 오프라인 GPS 매칭, 행정구역 정규화 |
| `PinLogRepository.kt` | `migrateLegacyRegionIds`, `buildSummaries`, `copyMediaToInternal`, `exportBackupJson`, `importBackupJson` | JSON DB, 레거시 제주 통합, 원본 미디어 복사, JSON 백업 병합 |
| `MediaMetadataExtractor.kt` | `extract`, `extractMediaStoreId`, `lookupOriginalByNameAndSize`, `parseIso6709Location` | EXIF/ISO6709 GPS·날짜 추출 및 Photo Picker GPS 스트립 역추적 |
| `KoreaRegionResolver.kt` | `resolve`, `fetchGeocoderAddress`, `fetchNominatim` | 오프라인 우선 + Geocoder/Nominatim 하이브리드 역지오코딩 |
| `TripDurationUtils.kt` | `extractDateRangeFromMedia`, `formatDurationLabel`, `resolveLogDateRange` | `minSdk 24` 호환(`SimpleDateFormat` KST) 여행 기간 계산 |
| `KoreaIllustratedMap.kt` | `KoreaIllustratedMap`, `resolveMarkerShape`, `RegionPinLabel`, `RegionPinHead` | 벡터 지도 캔버스, `#캠핑`/`#골프` 분기, 5종 마커, 레이어 분리 |
| `LogEditorSheet.kt` | `LogEditorSheet`, `RegionPickerDialog`, `AddCustomRegionDialog` | 닫힘 방지 전체화면 에디터, 지역 검색·커스텀 지역 추가 |
| `MediaGalleryPickerDialog.kt` | `MediaGalleryPickerDialog`, `queryDeviceGallery` | 원본 GPS 보존 `MediaStore` 직접 조회 내장 3열 갤러리 |
| `MediaViewerDialog.kt` | `MediaViewerDialog`, `ZoomablePhotoContent`, `VideoPlayerContent` | 핀치줌(1~4.5x) 사진 뷰어 + `Media3 ExoPlayer` 동영상 재생기 |
| `ArchiveScreen.kt` | `ArchiveScreen`, `ConquestStatusList` | 지역별/타임라인/17개 광역자치단체 정복현황 |
| `AppUpdater.kt` | `checkForUpdate`, `startDownloadAndInstall`, `resumePendingInstallIfPermitted` | GitHub `latest` 릴리스 원터치 인앱 업데이터 |
