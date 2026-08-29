# 인수인계 문서

다른 컴퓨터에서 이 작업을 이어서 하기 위한 문서.
작성일 **2026-08-29**. 저장소 <https://github.com/jinmojung/phoneReport> (공개)

> 계획과 조사 배경은 [PLAN.md](PLAN.md)에 있다. 이 문서는 **환경 세팅과 현재 상태**를 다룬다.

---

## 1. 무엇을 만들고 있나

필라테스 스튜디오 운영자가 **고객 응대를 놓치지 않도록** 통화와 문자를 자동으로 모아 정리하는 시스템.

```
폰(갤럭시 S24)                    구글 드라이브                PC
─────────────                    ────────────                ──
문자 수신 ────────────────────▶  온문자/YYYYMM/YYYYMMDD (시트)
통화 자동 녹음 ────────────────▶  온통화/YYYYMM/상대방.m4a
                                        │
                                        └──────────────────▶ 음성→텍스트→요약
```

- **폰 앱**: 문자와 녹음을 드라이브로 올리기만 한다
- **Apps Script**: 드라이브에 폴더를 만들고 정리해서 저장한다 (앱에 구글 로그인을 넣지 않기 위함)
- **PC**: 드라이브에 쌓인 녹음을 텍스트로 바꾸고 요약한다

---

## 2. 진행 상황

| 단계 | 상태 | 비고 |
|---|---|---|
| 1. 녹음 파일 접근 | **완료** | 실기기 검증 끝. MediaStore 방식 확정 |
| 2. 앱 → 드라이브 전송 | **코드 완성, 미검증** | Apps Script 미배포 상태라 아직 못 돌려봄 |
| 3. 음성 → 텍스트 | **완료** | 로컬 Whisper `small` 로 확정 |
| 4. AI 요약 | **완료** | 로컬 Ollama `qwen3:8b` 로 가능함을 확인 |
| 5. 보기 화면 | 미착수 | 웹으로 만들기로 함 |
| (추가) 백업 파일 파싱 | 동작 확인 | `tools/parse_sms.py` |

**지금 막힌 지점: Apps Script 배포와 앱 설정 입력.** 둘 다 사람 손이 필요한 작업이다.

---

## 3. 검증 끝난 사실 (다시 확인할 필요 없음)

이 항목들은 실제 기기와 데이터로 확인했다. 시간을 아끼려면 그대로 믿고 쓰면 된다.

### 통화 녹음 접근

- 저장 위치: `/storage/emulated/0/Recordings/Call`
- **MediaStore에 정상 색인된다** (`.nomedia` 없음)
- **`IS_RECORDING = 1` 플래그가 붙는다** → 경로 문자열 대신 이 플래그로 찾는 것이 견고하다
- **`READ_MEDIA_AUDIO` 권한만으로 읽힌다.** `MANAGE_EXTERNAL_STORAGE`(모든 파일 접근) 불필요
- 검증 기기: 갤럭시 S24 (SM-S921N), 안드로이드 16 (SDK 36), One UI 8.5

### 녹음 파일 이름 규칙 — 접두사가 일정하지 않다

```
통화 114_260829_114019.m4a                 -> 114
통화 녹음 +19014629410_260401_122455.m4a   -> +19014629410
통화 누나_260829_132944.m4a                -> 누나
```

`통화 `와 `통화 녹음 ` 두 가지가 관찰됨. 접두사를 고정으로 자르면 깨진다.
뒤쪽 `_YYMMDD_HHMMSS`가 일정하므로 그것을 기준으로 삼는다 (`CallScanner.parseCounterpart`).

### 음성 → 텍스트

- **`small` 모델로 충분하다.** 1분 45초짜리 실제 예약 상담을 거의 정확히 받아썼다
- 오인식은 사소한 수준: "입금→이금", "한 시간→한 샷"
- 속도는 대략 실시간 (1분 통화 = 1분 변환), CPU만 사용
- **Whisper는 화자를 구분하지 않는다.** 원장과 고객 말이 섞여 나온다

### AI 요약

- 로컬 `qwen3:8b`(Apache 2.0, 상업적 이용 가능)로 실용 수준의 요약이 나온다
- **없는 내용을 지어내지 않았다** — 요약에서 가장 중요한 기준
- 흠: 프롬프트 지시문이 결과에 새어 나오고, 후속 조치 항목이 다소 어설프다 (프롬프트 조정으로 개선 가능)
- 기본 컨텍스트가 4096 토큰이라 **5분 넘는 통화는 뒷부분이 잘릴 수 있다** (미해결)

### 문자 백업 파일 구조

`SMS Backup & Restore` 앱이 만드는 XML. **row 마다 항목 개수가 다르다.**

- 모든 `<sms>`에 반드시 있는 항목은 9개뿐:
  `address, body, contact_name, date, date_sent, read, readable_date, sub_id, type`
- 나머지 35개는 있을 때도 없을 때도 있다. 항목 조합이 **13가지**
- **RCS 문자는 `body`가 화면 구성 JSON 덩어리**다 (최대 2,376자). 글만 캐내야 한다
- **MMS는 `<mms>`라는 다른 요소**이고 `body` 속성이 아예 없다. `<part>` 안에 글과 사진이 들어 있다
- 광고 판별: `maap_traffic_type="advertisement"` 또는 `is_bot="1"`
- MMS 사진은 `<part ct="image/jpeg" data="...base64...">`로 들어 있어 추출 가능

---

## 4. 다른 컴퓨터에서 세팅하기

### 4-1. 저장소 받기

```bash
git clone https://github.com/jinmojung/phoneReport.git
cd phoneReport
```

### 4-2. 안드로이드 개발 환경

1. **Android Studio 설치** — 안드로이드 SDK도 함께 설치된다
   ```bash
   winget install Google.AndroidStudio
   ```
2. Android Studio로 이 폴더를 열면 Gradle 동기화가 자동으로 돈다
3. 명령줄 빌드도 된다 (JDK 17 이상 필요)
   ```bash
   ./gradlew assembleDebug
   ```

빌드 결과물: `app/build/outputs/apk/debug/app-debug.apk`

**참고:** 이 프로젝트는 AGP 9.3.2를 쓴다. 코틀린 플러그인을 따로 선언하지 않아도 코틀린이 컴파일된다.

### 4-3. 폰 연결 (adb)

`adb`는 Android Studio 설치 시 함께 깔린다.
경로: `<SDK>/platform-tools/adb.exe` (윈도우 기본값 `%LOCALAPPDATA%\Android\Sdk\platform-tools`)

폰 준비:
1. 설정 → 휴대전화 정보 → 소프트웨어 정보 → **빌드번호 7번 탭** (개발자 옵션 켜기)
2. 설정 → 개발자 옵션 → **USB 디버깅** 켜기
3. USB 연결 후 폰에 뜨는 **"이 컴퓨터에서 항상 허용"** 승인
4. **화면 잠금을 풀어둔다** (잠기면 연결이 끊긴다)

확인:
```bash
adb devices          # device 라고 나오면 성공
```

자주 쓰는 명령:
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell pm grant com.jinmo.phonereport android.permission.READ_MEDIA_AUDIO
adb shell am start -n com.jinmo.phonereport/.MainActivity
adb exec-out screencap -p > screen.png
```

> **Git Bash 주의:** 폰 경로(`/sdcard/...`)를 넘길 때 윈도우 경로로 바꿔버린다.
> 명령 전체를 따옴표로 묶거나 `MSYS_NO_PATHCONV=1`을 앞에 붙인다.
> ```bash
> adb shell "ls -la /sdcard/Recordings/Call/"
> MSYS_NO_PATHCONV=1 adb pull /sdcard/Recordings/Call samples/
> ```

### 4-4. 음성 변환 (Python)

```bash
pip install faster-whisper
pip install "av==17.1.0"
```

> **반드시 `av` 를 17.1.0으로 내려야 한다.**
> 최신 18.x는 파이썬 3.14 윈도우에서 DLL 로딩에 실패한다
> (`ImportError: DLL load failed while importing hwaccel`).
> `faster-whisper`를 설치하면 18.x가 딸려오므로 **설치 후 덮어써야 한다.**

검증된 조합:

| 패키지 | 버전 |
|---|---|
| Python | 3.14.7 |
| faster-whisper | 1.2.1 |
| **av** | **17.1.0** (18.x 불가) |
| ctranslate2 | 4.8.1 |
| onnxruntime | 1.29.0 |

별도 ffmpeg 설치는 필요 없다. 첫 실행 때 모델(약 500MB)을 자동으로 받는다.

### 4-5. AI 요약 (Ollama)

```bash
winget install Ollama.Ollama
ollama pull qwen3:8b
```

모델은 5.2GB. 그래픽카드 VRAM 6GB 이상이면 GPU로 돌아간다.
(검증 환경: RTX 2070 8GB, 전량 VRAM 적재됨)

Ollama는 설치 후 자동 실행된다. 확인:
```bash
curl http://localhost:11434/api/tags
```

---

## 5. 파일별 역할

### 안드로이드 앱 `app/src/main/java/com/jinmo/phonereport/`

| 파일 | 역할 |
|---|---|
| `MainActivity.kt` | 설정 입력과 상태 표시 화면. 평소엔 열 일이 없다 |
| `SmsReceiver.kt` | 문자 도착 감지 + 연락처에서 발신자 이름 조회 |
| `CallScanner.kt` | MediaStore에서 새 녹음 찾기, 파일명에서 상대방 추출 |
| `Uploader.kt` | Apps Script로 전송 (JSON, 녹음은 base64) |
| `SyncWorker.kt` | 자동 실행과 재시도. 문자는 즉시, 녹음은 15분 주기 |
| `Db.kt` | 로컬 SQLite. 중복 업로드 방지와 실패분 보관 |
| `Settings.kt` | Apps Script 주소와 토큰 저장 |

### 그 외

| 경로 | 역할 |
|---|---|
| `apps-script/Code.gs` | 구글 드라이브 저장. script.google.com에 붙여넣어 쓴다 |
| `tools/transcribe.py` | 녹음 → 텍스트 (로컬 Whisper) |
| `tools/summarize.py` | 텍스트 → 상담 요약 (로컬 Ollama) |
| `tools/parse_sms.py` | 문자 백업 XML → 발신번호·시간·내용 추출 |
| `PLAN.md` | 조사 배경과 단계별 계획 |

### 실행 예

```bash
# 녹음을 텍스트로 (samples/Call 전체)
python tools/transcribe.py --model small

# 텍스트를 요약으로
python tools/summarize.py --model qwen3:8b

# 문자 백업에서 뽑기
python tools/parse_sms.py "D:/down/sms-....xml" --limit 5
python tools/parse_sms.py "D:/down/sms-....xml" --csv out/sms.csv --only-person
```

> **윈도우에서 결과가 깨져 보이면** 앞에 `PYTHONIOENCODING=utf-8`을 붙인다.
> 콘솔 기본 인코딩이 cp949라 한글이 깨진다. 저장되는 파일은 정상이다.

---

## 6. 개인정보 — 반드시 지킬 것

**고객 통화 내용과 문자는 개인정보다.** 다음 폴더는 `.gitignore`로 막혀 있고, 저장소는 **공개**다.

```
samples/    실제 통화 녹음 원본
out/        변환된 전문과 요약
```

새 폴더에 통화·문자 관련 데이터를 두게 되면 **반드시 `.gitignore`에 추가**할 것.

**`apps-script/Code.gs`의 `TOKEN`을 실제 값으로 바꿔 커밋하지 말 것.**
현재 값은 `CHANGE_ME_아무거나_긴_문자열` placeholder다.
실제 토큰은 script.google.com 편집기에서만 바꾸고, 이 파일은 그대로 둔다.
토큰이 유출되면 누구나 드라이브에 파일을 넣을 수 있다.

---

## 7. 다음에 할 일

### 바로 이어서 (사람 손이 필요)

1. **Apps Script 배포**
   - <https://script.new> 로 새 프로젝트 생성
   - `apps-script/Code.gs` 내용 전체 붙여넣기
   - `TOKEN`을 직접 정한 값으로 변경 (20자 이상 권장)
   - 배포 → 새 배포 → **웹 앱** / 실행 계정 **나** / 액세스 **모든 사용자**
   - "확인되지 않은 앱" 경고는 정상 (개발자가 본인 계정) → 고급 → 이동
   - 발급된 `/exec` 주소 복사
   - 브라우저로 열어 `{"ok":true,"message":"phoneReport 수신 대기중"}` 확인

2. **앱에 주소와 토큰 입력** → 저장 → **지금 올리기**
   - 대기 중인 녹음이 드라이브 `온통화/YYYYMM`으로 올라가는지 확인
   - 문자 한 통 받아 `온문자/YYYYMM/YYYYMMDD` 시트가 생기는지 확인

### 미해결 과제

- **RCS 문자의 body가 JSON 덩어리로 시트에 들어간다.** 앱에도 `parse_sms.py`의 추출 로직을 옮겨야 한다
- **광고 문자 필터** — `maap_traffic_type`, `is_bot`으로 거를 수 있으나 앱에는 미적용
- **택배 문자가 `010` 번호로 온다.** 번호만으로는 고객과 구분되지 않는다
- 요약 모델의 컨텍스트가 4096이라 **긴 통화는 잘린다**
- 5단계 보기 화면(웹) 미착수
- 부재중 전화 관리 (통화 기록 683건 중 288건이 부재중, 전체의 42%) — 검토만 함

### 결정되지 않은 것

- 요약을 로컬 AI로 할지, 폰의 Claude 앱에 붙여넣을지
  (구독과 API는 별개 과금이라 API는 쓰지 않기로 함)
- MMS 사진을 저장할지 (추출은 가능함을 확인)
- 통화 녹음 업로드를 폴더 동기화 앱에 맡길지

---

## 8. 겪은 문제와 해결

| 증상 | 원인과 해결 |
|---|---|
| `ImportError: DLL load failed while importing hwaccel` | `av` 18.x가 파이썬 3.14에서 실패. `av==17.1.0`으로 내린다 |
| `adb`가 `C:/Program Files/Git/sdcard/...` 를 찾음 | Git Bash 경로 변환. 명령을 따옴표로 묶거나 `MSYS_NO_PATHCONV=1` |
| 콘솔 한글이 깨짐 | cp949 인코딩. `PYTHONIOENCODING=utf-8` 사용. 파일 저장은 정상 |
| `adb: no devices found` | 화면 잠금, 케이블 헐거움, USB 모드가 "충전만" |
| Apps Script POST가 302를 반환 | 정상 동작. 리다이렉트를 따라가면 본문이 사라지므로 직접 GET으로 결과를 읽는다 (`Uploader.kt`) |
| 구글 "확인되지 않은 앱" 경고 | 개발자 이메일이 본인이면 정상. 고급 → 이동 |
