# 센텀 업무 (안드로이드 앱)

센텀 인트라넷의 **상담 · 업무 메신저 · 내 업무**를 휴대폰에서 간결하게 보는 앱이다. 주요 업무는 알림으로 받는다. 웹 인트라넷과 같은 Supabase 서버에 바로 붙는다.

- 설계: [docs/DESIGN.md](docs/DESIGN.md)
- 웹 ↔ 앱 공통 자료 규격: [docs/DATA_SPEC.md](docs/DATA_SPEC.md)
- 서버 추가분(푸시) 초안: [supabase/push_draft.sql](supabase/push_draft.sql). 아직 적용하지 않았다.

> 지금은 **시험 서버**(`centum-intranet-test`)에 붙는다. 실제 의뢰인 자료는 넣지 말 것.

## 준비물

| 무엇 | 왜 |
|---|---|
| Android Studio(최신판), JDK 17 이상 | 열기·빌드·에뮬레이터 |
| Android 8.0 이상 휴대폰(또는 에뮬레이터) | 실제 화면·알림 확인 |
| 시험 서버의 승인된 직원 계정 | 로그인 |
| Firebase 프로젝트(무료) | 푸시 알림(FCM). 없어도 빌드·실행은 된다 |

## 열기·빌드

Android Studio에서 이 `android/` 폴더를 연다. 명령줄에서는 아래처럼 한다.

```bash
./gradlew :app:assembleDebug
```

```bash
./gradlew :app:testDebugUnitTest
```

- 만들어진 APK: `app/build/outputs/apk/debug/app-debug.apk`
- 서버를 바꾸려면 `local.properties`(저장소에 올리지 않음)에 적는다.

  ```properties
  supabase.url=https://<프로젝트>.supabase.co
  supabase.key=<anon 공개 키>
  ```

- 푸시를 켜려면 Firebase 콘솔에서 Android 앱(패키지 `kr.centum.intranet`)을 추가한다. 받은 `google-services.json`을 `app/`에 넣는다(저장소에 올리지 않음).

## 암호화 형식 확인(웹 ↔ 앱)

```bash
node tools/e2e-vector.mjs > app/src/test/resources/e2e-vector.json
```

```bash
./gradlew :app:testDebugUnitTest
```

```bash
node tools/e2e-verify.mjs app/src/test/resources/e2e-vector.json app/build/e2e-app-message.json
```

1. 첫 줄은 웹과 같은 WebCrypto 코드로 시험용 메시지를 만든다. 새로 만들지 않아도 된다.
2. 둘째 줄의 단위 시험이 그 메시지를 앱 코드로 풀고, 앱이 만든 메시지를 `app/build/`에 남긴다.
3. 셋째 줄은 그 메시지를 웹 방식으로 확인한다.

## 지금 되는 것 / 아직 안 되는 것

**확인한 것**
- 디버그·릴리스(R8) 빌드
- 암호화 단위 시험 4건
- 앱이 만든 메시지를 웹 방식으로 확인

**코드만 있고 아직 실제로 돌려 보지 않은 것**
- 실제 기기·에뮬레이터에서 실행
- 시험 서버 계정으로 로그인
- 실제 자료로 화면 보기

**다음 단계**
- 대화 화면
- 쓰기 기능(담당 지정·업무 진행)
- 서버 푸시(Edge Function)
- 지문 잠금
