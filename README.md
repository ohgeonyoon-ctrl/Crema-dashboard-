# 크레마 카르타 플러스 E-Ink 대시보드 (`crema-carta-plus-dashboard`)

예스24 **크레마 카르타 플러스 (CREMA0650L, 2017)** — 안드로이드 4.2(API 17), 6인치 Carta HD 300ppi
**가로 1448×1072** — 를 책상 위 **흑백 E-Ink 대시보드**로 되살리는 초경량 네이티브 안드로이드 앱입니다.

- 외부 라이브러리 없음 (AndroidX/Google Play 서비스 0개, 순수 `android.app.Activity` + `Canvas` + `HttpURLConnection` + `org.json`)
- `minSdkVersion 17` · `targetSdkVersion 28` · `compileSdkVersion 34` (AGP 8.5.2 / Gradle 8.7 / JDK 17)
- GitHub Actions에서 **`.apk` 자동 빌드** → 아티팩트 `crema-carta-plus-dashboard`

---

## 1. 화면 구성 (가로 1448×1072, 순흑백)

| 영역 | 내용 |
| --- | --- |
| **상단 바** | 지역명 `부산진구` · `최근 갱신: HH:MM · Wi-Fi` · `배터리 %` · **`화면유지 ON/OFF`** · **`새로고침`** · **`설정`** |
| **왼쪽 열 (36%)** | `2026년 12월 27일 (일)` · 큰 디지털 시계(1분마다 갱신) · `일출/일몰` · E-Ink 날씨 아이콘 + 현재 기온·날씨·체감·최저/최고 · **오늘의 환율** `EUR · 유로 1€`, `USD · 달러 1$`, `JPY · 엔화 100¥` (원화) |
| **오른쪽 열 (64%)** | **5칸 미니 카드**: 미세먼지(PM10) · 초미세(PM2.5) · 자외선(최대) · 습도 · 풍속 <br> **시간별 날씨 (3시간 간격)** 꺾은선 그래프 + 기온 라벨 + 강수확률 % <br> **이번 달 미니 달력**(오늘 반전 강조, 일정 있는 날 밑줄) + **오늘·다가오는 일정** |
| **하단 푸터** | `Open-Meteo · Frankfurter · Google Calendar iCal` + 수신 상태 |

모든 버튼과 글자는 화면에 그려진 터치 영역으로 동작합니다 (`설정` → 갱신 주기 15/30/60분, Google Calendar iCal 주소, 30분 잔상 제거 깜빡임).

---

## 2. 데이터 출처 (전부 무료 · API 키 없음)

| 데이터 | API | 비고 |
| --- | --- | --- |
| 날씨 · 시간별 · 일출/일몰 | `https://api.open-meteo.com/v1/forecast` | 부산진구 좌표 35.1629, 129.0531 · `Asia/Seoul` |
| 미세먼지·초미세·자외선 | `https://air-quality-api.open-meteo.com/v1/air-quality` | PM10, PM2.5, 자외선 최댓값 |
| 환율 | `https://api.frankfurter.dev/v1/latest?base=EUR&symbols=KRW,USD,JPY` | ECB 기준환율 (주말·공휴일은 직전 영업일 고시, 날짜는 화면에 표시) |
| 일정 | 사용자가 `설정`에 붙여넣은 Google Calendar **비공개 iCal 주소(.ics)** | 선택 사항 — 비워 두면 안내 문구만 표시 |

---

## 3. 설치 방법 (크레마 카르타 플러스 · 순정 상태 그대로)

1. GitHub Actions에서 빌드된 **`crema-carta-plus-dashboard.apk`** 를 내려받습니다.
2. 크레마의 microSD 카드나 5핀 데이터 케이블로 크레마 내부 저장소의 **`Download` 폴더**에 `.apk` 파일을 넣습니다.
3. 크레마 홈 → **`열린서재`** → 하단 **`+`** 버튼 → 넣어 둔 **`.apk`** 선택 → **설치**.
   - 막히면: 크레마 `설정 → 보안 → 알 수 없는 소스(출처를 알 수 없는 앱)` 허용을 켭니다.
4. `열린서재`에 생긴 **크레마 대시보드** 아이콘을 눌러 실행합니다. 가로 화면으로 고정되어 바로 열립니다.
5. (선택) **`화면유지 ON`** 을 눌러 두면 탁상용으로 화면이 꺼지지 않습니다. 밤에는 `화면유지 OFF`로 배터리를 아낄 수 있습니다.

> **안전 안내**: 오래된 기기는 배터리 스웰링(부풀음)이 없는지 확인하세요. 뒷판이 들떠 있으면 상시 충전 사용은 피해 주세요.

---

## 4. Google Calendar 일정 연결 (선택)

1. PC 웹에서 [Google Calendar](https://calendar.google.com) → 오른쪽 위 **톱니(설정)** → 왼쪽 **`내 캘린더` 설정** → 원하는 캘린더 클릭.
2. 아래로 스크롤 → **`캘린더 통합`** → **`비공개 주소의 iCal 형식`** 의 주소를 복사
   (예: `https://calendar.google.com/calendar/ical/…/private-…/basic.ics`).
3. 크레마 대시보드 상단 **`설정`** → `Google Calendar 비공개 iCal 주소` 칸에 붙여넣고 **`저장`**.
4. 잠시 후 오늘 일정(반전 바)과 다가오는 3주 일정(`D-3` 표시)이 표시됩니다.

- 이 주소는 비밀 링크이므로 다른 사람과 공유하지 마세요. 기기 안 `SharedPreferences`에만 저장됩니다.
- 지원: 종일 일정, 시간 지정 일정(UTC `Z` / `TZID`), 반복 일정(매일·매주(BYDAY)·매월·매년, `INTERVAL`/`COUNT`/`UNTIL`), `EXDATE` 제외, `RECURRENCE-ID` 개별 변경.

---

## 5. 안드로이드 4.2(API 17) 대응 메모

- **TLS 1.2 강제 활성화**: Android 4.2는 TLS 1.2가 꺼져 있어서 `Tls12SocketFactory`로 TLS 1.2/1.1/1.0과 사용 가능한 암호군(CBC-SHA 포함)을 켭니다.
- **구형 루트 CA 저장소 보완**: Android 4.2의 시스템 CA에는 Let's Encrypt·Google Trust Services가 없습니다.
  `res/raw/roots.pem`에 ISRG Root X1/X2, GTS Root R1/R4, GlobalSign Root CA, DigiCert Global Root G2, Amazon Root CA 1을
  함께 묶어 **시스템 신뢰 저장소 또는 번들 루트** 중 하나로 검증합니다. (인증서 체인이 바뀌어 연결이 안 되면 `roots.pem`을 갱신해 다시 빌드)
- **Open-Meteo는 자동 HTTP 대체**: Open-Meteo(Cloudflare)는 TLS 1.2에서 ECDSA+GCM 암호군만 허용하는데 API 17은 이를 지원하지 않아
  HTTPS가 거부될 수 있습니다. 이때 앱이 자동으로 `http://api.open-meteo.com` 으로 다시 요청하며, 하단에 `날씨: HTTP 대체 연결 사용 중` 이 표시됩니다.
  (Frankfurter와 Google Calendar iCal은 CBC-SHA를 허용하므로 HTTPS 그대로 동작합니다.)
- **오프라인 캐시**: 마지막 성공 데이터 전체를 `SharedPreferences`에 JSON으로 저장 → 부팅 직후·와이파이 끊김에도 화면이 비지 않습니다.
- **배터리**: `ACTION_BATTERY_CHANGED` 스티키 브로드캐스트로 실시간 표시(충전 중이면 `%` 뒤에 `+`).
- **화면유지**: `FLAG_KEEP_SCREEN_ON` (잠금 권한 `WAKE_LOCK` 선언).
- **잔상 제거**: `설정` → `30분마다 화면 전체 깜빡임(잔상 제거)` 체크 시 30분마다 검정→흰색 전체 갱신.
- 권한: `INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK` 만 사용.

---

## 6. 빌드

### GitHub Actions (자동)
- `main` 브랜치에 push 하거나 Actions 탭에서 **Build APK → Run workflow**.
- 워크플로: `.github/workflows/build-apk.yml` (ubuntu-latest, JDK 17 Temurin, Gradle 8.7, `gradle assembleDebug`).
- 결과물: Actions 실행의 아티팩트 **`crema-carta-plus-dashboard`** (`crema-carta-plus-dashboard.apk`).
- 디버그 서명 APK라서 Android 4.2에서도 바로 설치됩니다 (`minSdkVersion 17` → v1 JAR 서명 SHA-1).

### 로컬 (Android Studio / 명령줄)
```bash
# JDK 17 + Android SDK 필요
gradle assembleDebug
# → app/build/outputs/apk/debug/app-debug.apk
```

---

## 7. 파일 구조

```
crema-dashboard/
├── .github/workflows/build-apk.yml        # GitHub Actions APK 빌드
├── settings.gradle · build.gradle · gradle.properties
├── app/build.gradle                        # minSdk 17 · targetSdk 28 · compileSdk 34
└── app/src/main/
    ├── AndroidManifest.xml                # 가로 고정 · 전체화면 · 권한 3개
    ├── res/raw/roots.pem                  # 번들 루트 CA 7종
    ├── res/values/strings.xml · styles.xml
    ├── res/drawable/ic_launcher.png
    └── java/com/ohgeonyoon/cremadashboard/
        ├── MainActivity.java              # 캐시 로드 · 갱신 파이프라인 · 설정 대화상자 · 배터리
        ├── DashboardView.java             # 전체 UI 커스텀 Canvas 드로잉(1448×1072 설계 좌표)
        ├── DashboardState.java            # 화면 데이터 모델 + SharedPreferences JSON 캐시
        ├── OpenMeteo.java                 # 날씨·대기질 파서
        ├── Frankfurter.java               # 환율 파서
        ├── Ics.java                       # Google Calendar iCal(.ics) 파서 (RRULE·EXDATE 등)
        ├── Wmo.java                       # WMO 날씨 코드 → 한글/아이콘, 등급 계산
        ├── Net.java                       # HTTPS(TLS 1.2 + 번들 루트 + 호스트명 검증) · HTTP 대체
        ├── Tls12SocketFactory.java        # API 17용 TLS 1.2 소켓 팩토리
        └── TimeU.java                     # KST 날짜·시간 유틸
```
