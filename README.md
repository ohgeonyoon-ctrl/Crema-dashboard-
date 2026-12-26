# 크레마 카르타 플러스 E-Ink 대시보드 v2.1 (`crema-carta-plus-dashboard`)

예스24 **크레마 카르타 플러스 (CREMA0650L, 2017)** — 안드로이드 4.2.2(API 17), 6인치 Carta HD 300ppi
**가로 1448×1072** — 를 책상 위 **흑백 E-Ink 대시보드**로 되살리는 초경량 네이티브 안드로이드 앱입니다.

- v2.1 (`versionCode 3`) — v2.0과 **같은 `applicationId`(`com.ohgeonyoon.cremadashboard`) · 같은 debug 서명 · 같은 `SharedPreferences` 키(`crema_dash`, `icsUrl`, `refreshMin`, `screenOn`, `flashClean`, `page`, `todosJson`, `stateJson`)** 그대로 덮어 설치하면 기존에 넣어 둔 Google Calendar `.ics` 주소와 설정이 유지됩니다.
- v2.1 추가: **Page 1 월별 달력**(오늘 일정·할 일을 압축해 나란히 배치), **Wi-Fi 상태 감시**(`[Wi-Fi 꺼짐]` 배지 · 연결 복구 시 자동 1회 갱신), **갱신 시 Wi-Fi 자동 켜기**(설정에서 끄기 가능, Wi-Fi를 자동으로 끄지는 않음), 오프라인 오류 문구를 한글로 정리.
- 외부 라이브러리 없음 (AndroidX/Google Play 서비스 0개, 순수 `android.app.Activity` + `Canvas` + `HttpURLConnection` + `org.json`)
- `minSdkVersion 17` · `targetSdkVersion 28` · `compileSdkVersion 34` (AGP 8.5.2 / Gradle 8.7 / JDK 17)
- GitHub Actions에서 **`.apk` 자동 빌드** → 아티팩트 `crema-carta-plus-dashboard`

---

## 1. 화면 구성 (가로 1448×1072, 순흑백 · 2페이지)

### 공통 상단 바
| 요소 | 내용 |
| --- | --- |
| 왼쪽 | 페이지 제목(`부산진구` / `일정 · 할 일`) + 갱신 시각·Wi-Fi 부제 |
| 오른쪽 | 배터리 아이콘 + `%` · **`화면유지 ON/OFF`** · **페이지 전환**(`일정·할일` ↔ `날씨·지표`) · **`새로고침`** · **`설정`** · **`나가기`**(홈 화면으로 바로 복귀) |

### Page 0 — `날씨 · 지표`
| 영역 | 내용 |
| --- | --- |
| 왼쪽 | 날짜 · 큰 시계 · 일출/일몰 · **날씨 상자**(아이콘, 현재 기온, 날씨, 최고/최저, 체감·강수%) · **`환율 · 주요 지표`** 카드: `EUR 1€` · `USD 1$` · `JPY 100¥`(Frankfurter ECB) + **`코스피` · `코스닥` · `나스닥` · `S&P500` · `금(oz)` · `비트코인`**(값 + 일일 `%`) |
| 오른쪽 위 | 5칸 미니 카드: 미세먼지(PM10) · 초미세(PM2.5) · 자외선(최대) · 습도 · 풍속 |
| 오른쪽 중간 | **시간별 날씨 (3시간 간격)** — 위쪽 날씨 아이콘 + 꺾은선 그래프 + 기온 라벨 + 시간 라벨 + 강수확률 `%` + 자정 경계 점선 |
| 오른쪽 아래 | **주간 날씨 (7일 예보)** — `오늘 (MM.DD)` + 내일부터 6일: 요일 라벨, 아이콘, 짧은 한글 날씨, `강수 N%`, 최저 기온, **주간 최저~최고 범위 막대**(연회색 트랙 + 검정 막대), 최고 기온 |
| 하단 푸터 | 수신 상태 · 자동 갱신 시각 · 출처 · `물리키: 양쪽 버튼 = 화면 전환` |

### Page 1 — `일정 · 할 일`
| 영역 | 내용 |
| --- | --- |
| 왼쪽 | 날짜 · 큰 시계 · 일출/일몰 · **날씨 요약 상자**(아이콘·기온·날씨·최고/최저 + `미세` `초미세` `강수 %` 배지) · **다가오는 D-Day 보드**(Google Calendar `.ics`에서 앞으로 30일 일정, 최대 6행, 날짜/제목 + 테두리 `D-n` 배지) |
| 오른쪽 위 | **오늘 일정 (`N건`)** — 압축 높이(최대 4행): 시간 범위(`종일` 포함) + 제목, 아직 끝나지 않은 첫 일정에 **`다음 일정`** 배지 |
| 오른쪽 아래 (왼쪽) | **월별 달력 (`YYYY년 M월`)** — 일~토 7열, 이번 달 전체를 한눈에. **오늘 = 검정 라운드 배지(흰 글자)**, **일정이 있는 날 = 밑줄**(`.ics` 이벤트가 있는 날, 오늘이면 배지 안 흰 밑줄). 헤더에 영문 월(`DEC 2026`), 아래 범례 |
| 오른쪽 아래 (오른쪽) | **할 일 (`완료/전체`)** — `SharedPreferences` JSON 저장, 최대 8행. **행 아무 곳이나 탭 → 완료 체크**(검정 체크박스 + 취소선), **`+ 추가`** 버튼(AlertDialog 입력), **오른쪽 `×` 탭 또는 행 길게 누르기 → 삭제 확인** |
| 상단 Wi-Fi 표시 | **오프라인/ Wi-Fi 꺼짐이면 페이지 제목 옆에 검정 반전 배지 `[Wi-Fi 꺼짐]`** — 두 페이지 모두 표시. 하단 푸터에 `Wi-Fi 꺼짐 — 연결하면 자동 갱신` (Wi-Fi 깨우는 중에는 `Wi-Fi 깨우는 중…`, 12초 안에 연결 안 되면 `Wi-Fi 연결 실패 — 설정 확인`) |

### 물리 버튼 (크레마 카르타 플러스 양쪽 페이지 넘김 키)
- **양쪽 사이드 버튼 모두 화면 전환**(Page 0 ↔ Page 1). 어느 쪽이 어떤 키코드를 보내든 동작하도록 `KEYCODE_PAGE_UP/DOWN`, `VOLUME_UP/DOWN`, `DPAD_LEFT/RIGHT/UP/DOWN/CENTER`, `MEDIA_PREVIOUS/NEXT`, `F11/F12`를 모두 처리하고, 250ms 디바운스로 바운스를 막습니다.
- 화면 전환은 **캐시만 다시 그립니다 — 네트워크를 다시 호출하지 않습니다.**
- 현재 페이지는 `SharedPreferences`에 기억되어 앱을 다시 열어도 유지됩니다.
- `새로고침`은 화면 상단 버튼을 누릅니다.

### Wi-Fi 상태 감시 · 자동 복구 (v2.1)
- **이벤트 기반 감시**: 화면이 켜져 있는 동안(`onResume` 등록 / `onPause` 해제) `ConnectivityManager.CONNECTIVITY_ACTION` 브로드캐스트를 받고, 1분 틱마다 연결 상태를 재확인합니다. **상태가 바뀔 때만 다시 그립니다** (배터리 폴링 없음).
- **오프라인 / Wi-Fi 꺼짐**: 상단 제목 옆에 **검정 반전 배지 `[Wi-Fi 꺼짐]`** + 푸터 `Wi-Fi 꺼짐 — 연결하면 자동 갱신`.
- **다시 연결되면(오프라인 → 온라인)**: 배지를 즉시 지우고, 약 3초 뒤 데이터가 오래되었거나(10분 초과) 비어 있으면(주간 예보·시세·날씨 없음 등) **조용히 1회 자동 갱신**합니다.
- **갱신 시 Wi-Fi 자동 켜기(기본 ON)**: 수동 `새로고침`·예약 갱신이 오프라인에서 시작되면 `WifiManager.setWifiEnabled(true)`(이미 켜져 있으나 미연결이면 `reconnect()` 1회)를 안전하게 호출하고, **백그라운드 스레드에서 1초 간격·최대 12초** 연결을 기다립니다(UI 스레드 차단 없음, 대기 중 푸터 `Wi-Fi 깨우는 중…`). 12초 안에 연결되면 바로 정상 수집, 실패하면 `Wi-Fi 연결 실패 — 설정 확인`과 `[Wi-Fi 꺼짐]` 배지를 유지하고 종료합니다. **Wi-Fi를 자동으로 끄는 동작은 없습니다.**

### 설정 (`설정` 버튼)
- 자동 새로고침 주기: **15 / 30 / 60 / 120 / 180분** (기존 저장값 유지)
- Google Calendar **비공개 iCal 주소(.ics)** (선택)
- 30분마다 화면 전체 깜빡임(잔상 제거) — 기본 꺼짐
- **`갱신 시 Wi-Fi 자동 켜기`** — 기본 켜짐(`SharedPreferences("crema_dash")` 키 `autoWakeWifi`), 끄면 Wi-Fi를 건드리지 않고 오프라인 문구만 표시

---

## 2. 데이터 출처 (전부 무료 · API 키 없음)

| 데이터 | API | 비고 |
| --- | --- | --- |
| 날씨 · 시간별(아이콘 포함) · 7일 예보 · 일출/일몰 | `https://api.open-meteo.com/v1/forecast` | 부산진구 좌표 35.1629, 129.0531 · `Asia/Seoul` · `forecast_days=8` |
| 미세먼지·초미세·자외선 | `https://air-quality-api.open-meteo.com/v1/air-quality` | PM10, PM2.5, 자외선 최댓값 |
| 환율 EUR/USD/JPY | `https://api.frankfurter.dev/v1/latest?base=EUR&symbols=KRW,USD,JPY` | ECB 기준환율 (주말·공휴일은 직전 영업일 고시) |
| 증시·금·비트코인 | `https://query1.finance.yahoo.com/v8/finance/chart/{symbol}?interval=1d&range=5d` | `^KS11` 코스피 · `^KQ11` 코스닥 · `^IXIC` 나스닥 · `^GSPC` S&P500 · `GC=F` 금(oz) · `BTC-USD` 비트코인. `meta.regularMarketPrice`와 `chartPreviousClose`로 일일 `%` 계산 |
| 시세 대체 경로 (API 17용) | 네이버 증권 `https://stock.naver.com/api/securityService/integration/indicators?indicatorCodes=KOSPI,KOSDAQ,.INX,.IXIC,GCcv1` · 코인베이스 `https://api.coinbase.com/v2/prices/BTC-USD/historic?period=day` | 아래 5장 참고 |
| 일정 | 사용자가 `설정`에 붙여넣은 Google Calendar **비공개 iCal 주소(.ics)** | 선택 사항 — 비워 두면 안내 문구만 표시 |

---

## 3. 설치 방법 (크레마 카르타 플러스 · 순정 상태 그대로)

1. GitHub Actions에서 빌드된 **`crema-carta-plus-dashboard.apk`** 를 내려받습니다.
2. 크레마의 microSD 카드나 5핀 데이터 케이블로 크레마 내부 저장소의 **`Download` 폴더**에 `.apk` 파일을 넣습니다.
3. 크레마 홈 → **`열린서재`** → 하단 **`+`** 버튼 → 넣어 둔 **`.apk`** 선택 → **설치**.
   - v1.0이 이미 설치되어 있으면 그대로 덮어 설치됩니다 (서명 동일, 설정 유지).
   - 막히면: 크레마 `설정 → 보안 → 알 수 없는 소스(출처를 알 수 없는 앱)` 허용을 켭니다.
4. `열린서재`에 생긴 **크레마 대시보드** 아이콘을 눌러 실행합니다. 가로 화면으로 고정되어 바로 열립니다.
5. (선택) **`화면유지 ON`** 을 눌러 두면 탁상용으로 화면이 꺼지지 않습니다. 밤에는 `화면유지 OFF`로 배터리를 아낄 수 있습니다.
6. 앱을 끝낼 때는 상단 **`나가기`** 를 누르면 크레마 기본 홈으로 돌아갑니다.

> **안전 안내**: 오래된 기기는 배터리 스웰링(부풀음)이 없는지 확인하세요. 뒷판이 들떠 있으면 상시 충전 사용은 피해 주세요.

---

## 4. Google Calendar 일정 연결 (선택)

1. PC 웹에서 [Google Calendar](https://calendar.google.com) → 오른쪽 위 **톱니(설정)** → 왼쪽 **`내 캘린더` 설정** → 원하는 캘린더 클릭.
2. 아래로 스크롤 → **`캘린더 통합`** → **`비공개 주소의 iCal 형식`** 의 주소를 복사
   (예: `https://calendar.google.com/calendar/ical/…/private-…/basic.ics`).
3. 크레마 대시보드 상단 **`설정`** → `Google Calendar 비공개 iCal 주소` 칸에 붙여넣고 **`저장`**.
4. 잠시 후 **오늘 일정**(`다음 일정` 배지), **월별 달력**(일정 있는 날 밑줄·오늘 검정 배지), **다가오는 D-Day 보드**(30일 이내, `D-3` 배지)가 표시됩니다.

- 이 주소는 비밀 링크이므로 다른 사람과 공유하지 마세요. 기기 안 `SharedPreferences`에만 저장됩니다.
- 지원: 종일 일정, 시간 지정 일정(UTC `Z` / `TZID`), 반복 일정(매일·매주(BYDAY)·매월·매년, `INTERVAL`/`COUNT`/`UNTIL`), `EXDATE` 제외, `RECURRENCE-ID` 개별 변경.

---

## 5. 안드로이드 4.2(API 17) 대응 · 전력 절약 메모

- **TLS 1.2 강제 활성화**: Android 4.2는 TLS 1.2가 꺼져 있어서 `Tls12SocketFactory`로 TLS 1.2/1.1/1.0과 사용 가능한 암호군(CBC-SHA 포함)을 켭니다.
- **구형 루트 CA 저장소 보완**: Android 4.2의 시스템 CA에는 Let's Encrypt·Google Trust Services가 없습니다.
  `res/raw/roots.pem`에 ISRG Root X1/X2, GTS Root R1/R4, GlobalSign Root CA, DigiCert Global Root G2, Amazon Root CA 1을
  함께 묶어 **시스템 신뢰 저장소 또는 번들 루트** 중 하나로 검증합니다.
- **Open-Meteo는 자동 HTTP 대체**: Open-Meteo(Cloudflare)는 TLS 1.2에서 ECDSA+GCM 암호군만 허용하는데 API 17은 이를 지원하지 않아
  HTTPS가 거부될 수 있습니다. 이때 앱이 자동으로 `http://api.open-meteo.com` 으로 다시 요청하며, 하단에 `날씨: HTTP 대체 연결 사용 중` 이 표시됩니다.
  (Frankfurter와 Google Calendar iCal은 CBC-SHA를 허용하므로 HTTPS 그대로 동작합니다 — 실기기 확인 완료.)
- **Yahoo Finance는 API 17에서 TLS 협상 불가 (실측)**: `query1.finance.yahoo.com`은 TLS 1.2에서 `ECDHE-ECDSA-AES128-GCM-SHA256` 계열만 받고, 평문 HTTP는 HTTPS로 301 리다이렉트합니다.
  따라서 일반 네트워크(PC·최신 기기)에서는 Yahoo를 먼저 시도하고, 첫 심볼이 실패하면 **같은 새로고침 안에서** 네이버 증권 지표 API(코스피·코스닥·S&P500·나스닥·국제 금, `ECDHE-RSA-AES128-SHA` CBC로 API 17에서 동작 확인)와 코인베이스(비트코인 24시간 `%`)로 자동 대체합니다.
  대체 경로의 금(oz)은 가격만 제공되어 `%`가 `—`로 표시됩니다. 모든 시세는 마지막 성공값을 캐시에 남겨 오프라인에서도 유지됩니다.
- **전력 절약**:
  - 분이 바뀔 때만 다시 그립니다(1분 카운트다운마다 무조건 `invalidate()` 하지 않음). 데이터 갱신·페이지 전환·터치·배터리 % 변경 때만 redraw.
  - 화면이 꺼지면(`onPause`) 분 타이머 콜백을 완전히 제거하고 `onResume`에서 다시 겁니다. 애니메이션·백그라운드 폴링 스레드 없음.
  - `PARTIAL_WAKE_LOCK`을 잡지 않습니다 (권한 `WAKE_LOCK` 제거). 화면유지 ON일 때만 `FLAG_KEEP_SCREEN_ON`.
  - 한 번의 새로고침에서 날씨·미세먼지·환율·시세·일정을 **하나의 백그라운드 작업**으로 몰아서 받고(연결 8초/읽기 10초 타임아웃), Page 0 ↔ Page 1 전환은 캐시만 사용.
  - **환율·시세 캐시 30분 재사용** — 30분 안에 다시 받지 않으며, 사용자가 `새로고침`을 누르면 즉시 갱신. 일정 `.ics`는 10분 캐시.
  - 전체 화면 잔상 제거 깜빡임은 설정을 켠 경우에만 30분마다 동작(기본 꺼짐).
- **오프라인 캐시**: 마지막 성공 데이터 전체를 `SharedPreferences`에 JSON으로 저장 → 부팅 직후·와이파이 끊김에도 화면이 비지 않습니다.
- **배터리**: `ACTION_BATTERY_CHANGED` 스티키 브로드캐스트로 표시(충전 중이면 `%` 뒤에 `+`), 값이 바뀔 때만 다시 그림.
- **권한**: `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE` (v2.1에서 Wi-Fi 상태 감시·자동 켜기용 2개 추가).
- **일정 파싱 범위 (v2.1)**: `.ics`를 이번 달 1일부터 31일 뒤까지 파싱하므로 월별 달력의 지난 날들도 일정 밑줄이 표시됩니다. D-Day 보드는 그대로 오늘~30일만, 오늘 일정은 오늘만 표시.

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
├── app/build.gradle                        # versionCode 3 · versionName "2.1" · minSdk 17 · targetSdk 28 · compileSdk 34
└── app/src/main/
    ├── AndroidManifest.xml                # 가로 고정 · 전체화면 · 권한 2개 (INTERNET, ACCESS_NETWORK_STATE)
    ├── res/raw/roots.pem                  # 번들 루트 CA 7종
    ├── res/values/strings.xml · styles.xml
    ├── res/drawable/ic_launcher.png
    └── java/com/ohgeonyoon/cremadashboard/
        ├── MainActivity.java              # 캐시 로드 · 갱신 파이프라인 · 설정 · 할 일 · 물리키(양쪽 페이지 전환) · 나가기 · Wi-Fi 감시/자동 켜기
        ├── DashboardView.java             # 전체 UI 커스텀 Canvas 드로잉(1448×1072 설계 좌표) · 2페이지 · 월별 달력 · [Wi-Fi 꺼짐] 배지 · 터치/길게누르기
        ├── DashboardState.java            # 화면 데이터 모델(시간별/7일/시세/할 일) + SharedPreferences JSON 캐시
        ├── OpenMeteo.java                 # 날씨(현재·시간별·7일) · 대기질 파서
        ├── Frankfurter.java               # 환율 파서
        ├── YahooFinance.java              # Yahoo Finance v8 차트 파서 (주 경로)
        ├── Markets.java                   # 시세 6종 수집 + 네이버/코인베이스 API 17 대체 경로
        ├── Ics.java                       # Google Calendar iCal(.ics) 파서 (RRULE·EXDATE 등)
        ├── Wmo.java                       # WMO 날씨 코드 → 한글/짧은 한글/아이콘, 등급 계산
        ├── Net.java                       # HTTPS(TLS 1.2 + 번들 루트 + 호스트명 검증) · HTTP 대체 · 타임아웃
        ├── Tls12SocketFactory.java        # API 17용 TLS 1.2 소켓 팩토리
        └── TimeU.java                     # KST 날짜·시간 유틸
```
