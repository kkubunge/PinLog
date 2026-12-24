# 03. PinLog 의사결정 기록(ADR) 및 함정/제약 (Do Not Touch)

## 1. 기술적 의사결정 (ADR)

### ADR-1. 외부 지도 SDK 대신 자체 벡터 폴리곤 + Compose `Canvas` 채택
- API 키·쿼터·네트워크 의존성 제로화, 오프라인 동작 보장, 시·군 채색 및 5종 일러스트 마커 자유도 극대화.

### ADR-2. 시·군 통합 핀 집계 + 섬/산 별도 마스터 분리 + 커스텀 지역 직접 추가
- 동일 시·군 내 핀 겹침 방지를 위해 `regionId` 단위로 합산하되, 개별 섬(96개+대형섬 7개, 굴업도·무의도 등)과 명산(115개, 설악산·선자령 등)은 별도 카테고리로 정밀 매칭.
- 마스터에 없는 소규모 산·섬(예: 원적산)을 위해 `CustomRegion`(반경 2km, 사진 GPS 자동 좌표) 직접 추가 기능 도입(`3a48581`).

### ADR-3. 오프라인 GPS 매칭을 온라인 역지오코딩보다 최우선
- `offlineRegion ?: geocoderRegion ?: nominatim?.region`. 무의도·굴업도·설악산 등이 행정주소(인천 중구/옹진/인제 등)에 흡수되어 섬·산 정체성을 잃지 않도록 보장.

### ADR-4. Android 10~15 Photo Picker GPS 손실 방어 및 내장 갤러리 무제한 스크롤
- Android 13+ 기본 Photo Picker가 EXIF GPS를 삭제하는 문제를 해결하기 위해, 권한 허용 시 `MediaStore` 직접 쿼리 내장 갤러리(`MediaGalleryPickerDialog`)를 기본 사용(`d296c39`).
- 초기 600개 로드 제한으로 과거 여행 사진까지 스크롤되지 않던 문제를 해결해 전체 무제한 조회로 전환하고, `추가 (N)` 버튼은 필터 칩(`전체`/`사진`/`동영상`) 라인 맨 우측으로 고정 배치(`b270d69`).
- 권한 거부·외부 공유 시에도 `setRequireOriginal` + ID 추출 + 파일명/크기 역조회 4단계로 GPS 복원.

### ADR-5. `LogEditorSheet`를 닫힘 방지 전체화면 `Dialog`로 구현
- 사진 최대 20장 선택·메모 작성 중 `ModalBottomSheet` 아래 스와이프로 실수 닫힘·내용 유실되던 문제를 원천 차단(`d6e9943`: `dismissOnBackPress=false`, `dismissOnClickOutside=false`, `BackHandler` + `hasUnsavedChanges` 확인 팝업).

### ADR-6. 방문 횟수별 1~5색 멀티컬러 + 5종 카테고리/테마 마커 디자인
- 초기 `30dp` 원형 마커가 지도를 가려 `19×25dp` 슬림 물방울 핀으로 축소(`0657ebd`)한 뒤, 방문 횟수 1~5회(5회+ 동일) 5색 분할 채색(`f6c7378`)과 시·군(물방울)/산(쌍봉우리 설산)/섬(야자수+파도)/`#캠핑`(A-프레임 텐트)/`#골프`(그린+깃발) 5종 모양으로 분화(`2bf35c7`, `f82ba02`, `73ab4ad`).

### ADR-7. 정복현황의 아카이브 탭 이관 및 분수·막대그래프 제거
- 사용자 요청(`b8cfe5f`)으로 설정 화면의 `0/N` 막대그래프 정복현황을 제거하고, **아카이브 탭의 `정복현황` 버튼**으로 이관.
- 17개 광역자치단체별로 시·군·섬·산을 모두 합산한 **방문 횟수(`N회`)**와 클릭 시 상세 시트가 열리는 **방문 지역 칩(`FlowRow`)**으로 표시(임의로 `0/N` 분수나 막대그래프로 되돌리지 말 것).

### ADR-8. `+ 여행 기록` FAB 지도 탭 전용 & 설정 내 `업데이트` 카테고리 분리
- `+ 여행 기록` 플로팅 버튼은 메인 지도 탭(`PinLogTab.MAP`)에서만 표시(`a33a1e0`).
- 인앱 업데이터 UI는 설정 메인 목록을 복잡하게 만들지 않도록 별도 **`업데이트` 서브 화면**(`showUpdateCategory`)으로 분리(`9059733`).

### ADR-9. 갤러리 자동 스캔 — WorkManager 체이닝 + 연속일 클러스터링 + 별도 상태 파일
- **스케줄링**: `AlarmManager`의 `SCHEDULE_EXACT_ALARM` 특수 권한·재부팅 복구 부담과 `PeriodicWorkRequest`의 주간 특정 요일/시각 미지원을 피하기 위해 `WorkManager`의 `OneTimeWorkRequest` 체이닝(`ExistingWorkPolicy.REPLACE` / 앱 시작 시 `KEEP`) 채택.
- **그룹화·중복 방지**: 동일 지역(`regionId`) + 인접 1일 이내 연속 날짜 클러스터링 + 균등 샘플링(`sampleEvenly`)으로 여행 기간(`1박 2일` 등) 보존 및 방문 횟수 폭증 차단. 처리 완료 키(`IMG:<id>`/`VID:<id>`)는 백업 JSON 비대화 방지를 위해 `filesDir/auto_scan_state.json`에 분리 저장.
- **수동 스캔 날짜 커서 (v1.0.22)**: 기존에는 "지금 바로 스캔"을 다시 누르면 매번 오늘 기준 최근 N일을 재조회해 같은 날짜(오늘)가 반복 스캔됨. Daylog `ScheduledScanPlanner`의 step-back 커서 방식을 이식해 누를 때마다 이전 N일로 이어서 스캔하도록 변경. 대안(① 날짜별 스캔 완료 Set 저장 → 상태 비대화·오늘 진행 중 사진 판정 모호, ② 자동 스캔까지 커서 적용 → 새 사진 반영 누락)보다 단순·예측 가능해 채택. 예약 자동 스캔은 새 사진 반영 목적이므로 커서를 쓰지 않음. 처리 완료 키 중복 방지는 그대로 유지.
- **백그라운드 안전장치**: Nominatim 미호출(`Geocoder`만 2.5초 타임아웃 보강), 동영상 기본 OFF(활성화 시 50MB 이하), 스크린샷 폴더 기본 제외, `Mutex` + `upsertLogsBatch` `@Synchronized`로 동시성 보호.

### ADR-10. 같은 여행 기록 수동 합치기 (v1.0.23)
- 같은 시·군에 같은 기간 기록이 나뉘어(예: 직접 등록한 `생거진천자연휴양림 #캠핑` + 별도 `진천읍`) 방문 횟수가 부풀려지는 문제를 해결하기 위해, 지역 상세 시트에 `합치기` 배너 + 대표 기록 선택 다이얼로그를 추가.
- 대안 비교: ① 자동 병합 → 사용자가 일부러 나눈 기록(같은 날 다른 장소)까지 합쳐질 위험, ② 수정 화면에서 다른 기록 가져오기 → 진입 경로가 복잡. **탐지는 자동, 실행은 사용자 확인**인 방식을 채택.
- 사진 유실 방지를 위해 합친 미디어가 20개(편집기 `MAX_MEDIA_ITEMS`)를 넘으면 잘라내지 않고 거부한다. 기본 대표는 태그가 있는 기록 → 사진이 많은 기록 순(마커가 `#캠핑`/`#골프` 아이콘을 유지하도록).

### ADR-11. 통합 ZIP 백업을 SAF `CreateDocument` 스트리밍으로 구현 (v1.0.24)
- 대안 비교: ① 기존 JSON처럼 `cacheDir/exports/`에 ZIP을 만든 뒤 `ACTION_SEND` 공유 → 미디어가 수 GB면 캐시에 복제본이 생겨 저장 공간 2배·공유 대상 앱 크기 제한에 걸림, ② `MediaStore` Downloads에 직접 기록 → API 29 미만(`minSdk 24`) 분기 필요·사용자 위치 선택 불가, ③ **`CreateDocument` 출력 스트림에 `ZipOutputStream`으로 바로 기록** → 복제 없음, 사용자가 내 파일/Drive 등 위치 선택, 실패 시 `deleteDocument`로 불완전 파일 제거. ③ 채택.
- 복원은 `cacheDir/import_tmp_*`에 먼저 풀고 JSON 파싱 성공 후에만 `media/`로 이동(실패 시 임시 폴더 삭제). `BackupArchive`는 Android 무의존 순수 JVM으로 분리해 단위 테스트(라운드트립·Zip Slip·JSON 누락)로 검증. 기존 `기록만 공유 (JSON)`과 JSON 가져오기는 호환 유지(헤더 자동 판별).

### ADR-12. 저장소 쓰기 지연(write-behind) 전환 + 고아 미디어 3중 정리 (v1.0.24)
- 대안 비교: ① 모든 저장소 메서드를 `suspend`로 바꾸고 호출부를 코루틴화 → UI 호출부 10여 곳 수정·회귀 범위 큼, ② 호출부 유지 + 메모리 상태는 `@Synchronized`로 즉시 갱신하고 **디스크 쓰기만 `Dispatchers.IO` 스코프에서 `Mutex` 직렬화 + 마지막 스냅샷만 기록**(연속 변경 병합). ② 채택 — UI는 즉시 반영, 메인 스레드 I/O 제거, 자동 스캔 대량 upsert 시 쓰기 횟수 감소. 트레이드오프: 저장 직후 프로세스 강제 종료 시 수 ms 유실 가능(백업 직전 `awaitPendingWrites()`).
- 고아 미디어: 작성 취소·첨부 제거 시 세션 복사 파일 즉시 삭제(`onDiscardMedia` → `deleteUnreferencedMediaFiles`, 참조 중 파일은 보호) / `upsertLogsBatch`에서 이전 버전 대비 빠진 파일 정리 / 앱 시작 시 `cleanupOrphanMediaAsync(24h)` — 작성 중·자동 스캔 직후 파일을 지우지 않도록 **24시간 나이 임계값**을 둠(임계값을 줄이면 편집 중 파일이 사라질 수 있음).

### ADR-13. 마커 종류 판정 규칙을 `util/MapMarkerKind.kt`로 분리해 지도·필터 공유 (v1.0.24)
- 대안 비교: ① `PinLogApp`에서 `RegionCategory`/태그로 별도 필터 로직 작성 → 지도 마커 모양 규칙과 어긋날 위험, ② **`resolveMarkerShape`를 UI 무의존 `resolveMarkerKind`로 이동하고 `KoreaIllustratedMap`은 `private typealias MapMarkerShape = MapMarkerKind`로 기존 코드 그대로 참조**. ② 채택 — 필터 결과 = 화면 마커 모양, 우선순위 로직 불변(테스트로 고정). 필터는 다중 선택·세션 메모리(미영속)이며 기록이 없는 종류 칩은 숨김.

## 2. 건드리면 안 되는 제약 (Do Not Touch)

1. **지도 라벨·핀 레이어 분리 (`KoreaIllustratedMap.kt`)**:
   - 모든 `RegionPinLabel`(`zIndex 2f/4f`)을 먼저 그리고 별도 루프에서 모든 `RegionPinHead`(`zIndex 10f/20f`)를 상단에 그려야 함(`c027fc5`). 단일 `Column`/`Box`로 합치면 인접 핀 라벨이 마커 본체를 가림!
2. **`#캠핑` / `#골프` 태그 특수 분기 (`util/MapMarkerKind.kt` → `KoreaIllustratedMap.kt`)**:
   - 우선순위: 최신 로그 태그(`골프`>`캠핑`) → 전체 로그 태그(`골프`>`캠핑`) → `RegionCategory`(`ISLAND`>`MOUNTAIN`>`SI_GUN`). 판정 함수는 `resolveMarkerKind`(지도 상단 필터와 공유, `MapMarkerKindTest`로 고정) — 순서 변경 금지.
   - **오직 `CAMPING`/`GOLF` 마커만** 방문 시·군 민트 음영에서 **제외**하고, 라벨을 `placeTitle`(세부 장소명)로 표시할 것. 일반 시·군·섬·산 기록은 지역명 라벨과 시·군 음영 색칠을 유지할 것(`2d43cd3`).
3. **오프라인 GPS 5단계 매칭 우선순위 (`KoreaMapCatalog.findByPointOffline`)**:
   - `1) 개별 섬 반경 → 2) 명산 반경 → 3) 시·군/대형섬 폴리곤 → 4) 꼭짓점 25km 보정 → 5) 중심점 35km` 순서 변경 금지. 3번을 먼저 실행하면 섬·산이 시·군에 흡수되어 테스트 실패!
4. **행정구역 특수 예외 & 레거시 마이그레이션**:
   - `korea_regions.json` 좌표 `[lng, lat]` → `LatLngPoint(lat=pt[1], lng=pt[0])` 변환 유지.
   - 옛 `경북 군위군` → `대구 군위군(22320)` 보정, 동명 시·군(강원/경남 고성, 경기 광주/광주광역시), 광역시 군(기장/강화/옹진/달성/군위/울주) 우선 검사 유지.
   - `PinLogRepository.migrateLegacyRegionIds()`: 구버전 `39010`/`39020` → `39000`(제주도) 통합 유지(`8812890`).
5. **`TripDurationUtils` 및 `autoscan` 날짜/시간 계산에서 `java.time` 사용 금지**: `minSdk = 24`(desugaring 미활성)이므로 `SimpleDateFormat` / `Calendar` + `TimeZone`만 사용(`ffd7ddf`).
6. **고정 `app/debug.keystore` 교체 금지**: 덮어쓰기 업데이트 실패.

## 3. 해결된 트러블슈팅 및 잠재 함정

| 항목 | 원인 / 영향 | 상태 / 권장 대응 |
| :--- | :--- | :--- |
| `object` 내 `companion object` 컴파일 오류 (`588b344`) | `MediaMetadataExtractor`가 Kotlin `object`인데 내부에 `companion object` 선언 | `companion` 제거로 해결 완료 |
| 갤러리 선택 시 GPS 누락 (`d296c39`) | Android 13+ Photo Picker가 EXIF GPS를 자동 삭제 | `MediaStore` 내장 갤러리 피커 + 4단계 원본 역추적으로 해결 완료 |
| 내장 갤러리 스크롤 멈춤 (`b270d69`) | `queryDeviceGallery(limit = 600)` 상한으로 과거 사진 미노출 | 제한 해제(전체 조회) 및 `추가` 버튼 필터 우측 이동으로 해결 완료 |
| 기록 추가 화면 스와이프 유실 (`d6e9943`) | `ModalBottomSheet` 스크롤 중 아래 스와이프로 시트 닫힘 | 전체 화면 고정 `Dialog` + 작성 취소 확인 팝업으로 해결 완료 |
| `#캠핑`/`#골프` 시·군 음영 문제 (`2d43cd3`) | 전체 기록에 음영 제외/장소명 라벨이 과적용됨 | `#캠핑`/`#골프` 태그 마커만 세부장소명·음영 제외로 수정 완료 |
| 백업 JSON 전용 제약 (`1fe0dec`) | `PinLog-backup.json`에 `filesDir/media/` 바이너리 미포함 | 통합 ZIP 백업/복원(`BackupArchive`, SAF 스트리밍)으로 해결 완료. JSON 공유는 보조 경로로 유지 |
| `MainActivity.handleShareIntent` 가드 부재 (`1fe0dec`) | `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY` / `intent.action = null` 누락 | 히스토리 플래그·`savedInstanceState` 가드 + 처리 후 인텐트 비움으로 해결 완료 |
| `PinLogRepository.saveDatabase` 동기 I/O (`1fe0dec`) | `@Synchronized` 메인 스레드 `writeText` | IO 스코프 쓰기 병합(write-behind)으로 해결 완료. 강제 종료 직전 수 ms 유실 가능성은 허용 |
| `LogEditorSheet` 취소 시 고아 미디어 (`1fe0dec`) | 복사만 되고 저장되지 않은 `media/` 파일 잔존 | 세션 파일 즉시 정리 + 수정 저장 diff 정리 + 시작 시 24h 청소로 해결 완료 |
| `copyMediaToInternal` 2-pass 열기 | `extract(uri)` 후 `openInputStream(uri)` 재오픈 | 1회성 공유 URI에서 실패 가능성 존재 |
| Nominatim 정책 | 무료 1 req/sec 제한, `User-Agent` 필수 | `Geocoder` 실패 시 단발 폴백으로만 사용 유지 |
