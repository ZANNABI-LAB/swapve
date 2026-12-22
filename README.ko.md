<p align="center">
  <img src="docs/assets/hero.png" alt="SwapVe" width="100%">
</p>

<h1 align="center">SwapVe</h1>

<p align="center">
  <b>JVM 용 OCPP 2.1 Battery Swap(Block S).</b><br>
  코덱과 세션 층, 교환 도메인 모델, 내 CSMS 를 시험하는 스테이션 시뮬레이터 — 그리고 참조 CSMS.
</p>

<p align="center">
  <a href="README.md">English</a> · <b>한국어</b>
</p>

<p align="center">
  <a href="https://github.com/ZANNABI-LAB/swapve/actions/workflows/ci.yml"><img src="https://github.com/ZANNABI-LAB/swapve/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-blue" alt="license"></a>
  <img src="https://img.shields.io/badge/OCPP-2.1%20Edition%202-informational" alt="OCPP 2.1">
  <img src="https://img.shields.io/badge/Kotlin-2.2%2B-7F52FF" alt="Kotlin">
  <img src="https://img.shields.io/badge/JDK-17%2B-orange" alt="JDK 17 이상">
</p>

---

## 여기서 시작하세요

| 하려는 일 | 쓸 것 | 읽을 곳 |
|---|---|---|
| JVM 서버나 스테이션에서 OCPP 2.1 을 말한다 | Maven Central 의 `ocpp-core` · `swap-domain` | [라이브러리 쓰기](#라이브러리-쓰기) |
| 내 CSMS 가 Block S 를 처리하는지 확인한다 | 스테이션 시뮬레이터 | [내 CSMS 시험하기](#내-csms-시험하기) |
| 교환 한 건을 처음부터 끝까지 본다 | 참조 CSMS 와 시뮬레이터 | [빠른 시작](#빠른-시작) |

하나씩 따로 쓸 수 있습니다. 전부 가져다 쓸 필요는 없습니다.

## 라이브러리 쓰기

```kotlin
dependencies {
    implementation("io.github.zannabi-lab:ocpp-core:0.5.6")   // 코덱 · 스키마 검증 · 세션
    implementation("io.github.zannabi-lab:swap-domain:0.5.6") // 교환 상태머신, 의존성 0
}
```

**Jackson 3**(`tools.jackson`)이 필요하고, Kotlin 에서 쓴다면 **Kotlin 2.2 이상**이 필요합니다.
아직 Jackson 2 나 Kotlin 2.1 이라면 `0.4.1` 을 쓰세요.

| 모듈 | 하는 일 |
|---|---|
| `ocpp-core` | OCPP-J 프레이밍, 공식 JSON 스키마 181개 검증, 세션 층(응답 상관, 타임아웃, CALL 하나씩, 멱등 재전송). 프레임워크 의존성 없음 |
| `swap-domain` | 교환 상태머신, 슬롯 모델, 불변식. I/O 도 의존성도 없음 |

전송 함수와 핸들러만 넘기면 나머지는 라이브러리가 합니다.

```kotlin
val sessions = OcppSessions(Clock.systemUTC(), eventSink = myEventLog)

// 연결 하나에 세션 하나. 재접속하면 같은 스테이션으로 open() 을 다시 부른다:
// 멱등 원장이 이어지기 때문에 재전송된 교환이 두 번 세어지지 않는다.
val session = sessions.open(
    stationId = "CS001",
    transmit = { line ->
        if (socket.isOpen) { socket.send(line); TransmitOutcome.Delivered }
        else TransmitOutcome.Gone("socket closed")
    },
    onCall = { stationId, call -> InboundResponse.Respond(answerFor(call)) },
)

// 받은 줄은 도착 순서대로 넣는다:  session.receive(line)

when (val result = session.call(OcppCall("RequestBatterySwap", payload))) {
    is OcppResult.Accepted -> result.payload
    is OcppResult.Rejected -> result.knownErrorCode
    is OcppResult.InvalidResponse,
    is OcppResult.TimedOut,
    is OcppResult.NotConnected -> null   // 던지지 않는다 — 모든 결과가 값이다
}
```

시작하기 전에 알아 둘 것:

- **메시지 DTO 클래스가 없습니다.** 페이로드는 Jackson 3 `JsonNode` 이고, 무엇이 맞는지는 공식
  스키마가 정합니다. OCA 스키마는 CC BY-ND 4.0 이라, 클래스로 옮겨 적으면 2차 저작물이 됩니다.
- **Java 에서는** `OcppSessionsAsync` 를 씁니다. `Executor` 를 받고 `CompletableFuture` 를 돌려줍니다.
  `swap-domain` 은 Kotlin 용입니다 — Java 에서는 `value class` 식별자가 바뀐 이름으로 보입니다.
  → [docs/LAYERS.md](docs/LAYERS.md) §4
- **처음 쓸 때 SLF4J 경고가 세 줄** 나옵니다. 스키마 검증기가 로깅 백엔드를 찾지 못해서입니다.
  쓰는 백엔드를 추가하거나, 조용히 하려면 `slf4j-nop` 을 넣으세요.
- **메이저 버전이 `0` 인 동안은 마이너 버전 사이에 API 가 바뀔 수 있습니다.**
  → [CHANGELOG.md](CHANGELOG.md)

돌려 볼 수 있는 예제는 [examples/](examples/) 에 있습니다. 메모리 안의 파이프로 이어진 CSMS 와
스테이션을 [Kotlin](examples/src/main/kotlin/dev/swapve/examples/SessionExample.kt) 과
[Java](examples/src/main/java/dev/swapve/examples/JavaSessionExample.java) 로, 그리고
[교환 상태머신](examples/src/main/kotlin/dev/swapve/examples/SwapDomainExample.kt) 을 보여 줍니다.
빌드가 이 예제들을 실행하므로 API 보다 뒤처질 수 없습니다.

## 내 CSMS 시험하기

스테이션 시뮬레이터를 아무 OCPP 2.1 CSMS 에 붙이세요. Block S 교환을 끝까지 돌리고, 받은
프레임을 하나하나 공식 스키마로 검사합니다. 다른 라이브러리의 시각 형식 결함도 이렇게
찾았습니다 ([docs/CONFORMANCE.md](docs/CONFORMANCE.md)).

0.5.1 부터 릴리스마다 시뮬레이터만 담은 `swapve-station-sim-<version>.zip`(약 7MB)이 붙습니다.
Java 17 이상만 있으면 됩니다.

```bash
unzip swapve-station-sim-<version>.zip && cd swapve-station-sim-<version>
./bin/station-sim --csms-url ws://your-csms:9000/ocpp                  # S01 — 스테이션이 교환을 시작
./bin/station-sim --csms-url ws://your-csms:9000/ocpp --remote-start   # S02 — 당신의 RequestBatterySwap 을 기다림
./bin/station-sim --csms-url ws://your-csms:9000/ocpp --fault-f6       # F6 — 교환 중 끊김, 재접속, 재전송
```

- `<csms-url>/<station-id>`(기본 `CS001`)로 접속하고, `ocpp2.1` 다음 `ocpp2.0.1` 순으로 제안합니다.
  Basic 인증은 `--password` 를 붙입니다.
- 교환을 마치면 `Exchange complete: …` 를 찍고 `0` 으로 끝납니다. 그 밖에는 0 이 아닌 값으로 끝납니다.
- 구현하지 않은 알림(`SecurityEventNotification` 등)에 `NotImplemented` · `NotSupported` 로 답하면
  기록만 하고 계속합니다. 그 밖의 오류, 스키마를 어긴 응답, 타임아웃은 실행을 실패시킵니다.
- 나머지 옵션(슬롯 수, 세트 크기, 교환 순서, 토큰)은 `--help` 에 있습니다.

## 빠른 시작

릴리스마다 참조 CSMS, 시뮬레이터, 조종 콘솔을 빌드해 둔 `swapve-<version>.zip` 이 붙습니다.
Java 17 이상만 있으면 됩니다.

```bash
unzip swapve-0.5.6.zip && cd swapve-0.5.6
java -jar csms/csms.jar --csms.security.profile=NONE --csms.api.security.enabled=false   # 터미널 A
./station-sim/bin/station-sim --station-id CS001       # 터미널 B — 교환 1건을 완주하고 끝난다
./sim-console/bin/sim-console                          # 선택 — 브라우저에서 조종한다
```

터미널 B 는 `Exchange complete: requestId=1001, 42 messages exchanged` 로 끝납니다. 이제 앱이 볼
내용을 CSMS 에 물어보세요:

```bash
curl localhost:8080/api/swaps/CS001:1001      # 교환 1건 — 양쪽 배터리 세트의 SoC/SoH
curl localhost:8080/api/metrics/swaps         # 성공률 · 소요 시간 · 실패 사유
curl localhost:8080/api/stations/CS001/charging-transactions   # 반납된 배터리의 충전 (S04)
```

이 데모는 인증 두 층을 모두 끕니다. 기본값은 WebSocket Basic, REST API Basic 입니다
→ [docs/CONFIGURATION.md](docs/CONFIGURATION.md)

<details>
<summary><b>소스로 빌드 · 역순 교환 · CSMS 가 시작하는 교환 · 조종 콘솔</b></summary>

**소스로 빌드**할 때도 JDK 17 과 git 이면 됩니다. 나머지는 Gradle 래퍼가 받아 옵니다.

```bash
git clone https://github.com/ZANNABI-LAB/swapve.git && cd swapve
./gradlew build   # 전체 시험 + 모듈 경계 검증
./gradlew :csms:bootRun --args="--csms.security.profile=NONE --csms.api.security.enabled=false"
./gradlew :station-sim:run --args="--csms-url ws://localhost:8080/ocpp --station-id CS001 --request-id 1001"
```

**역순**(`Out-In`)도 똑같이 표준입니다. 시뮬레이터에 `--swap-order Out-In` 을 붙이세요.

**CSMS 가 시작하는 교환**이 앱이 교환을 시작하는 방식입니다(표준 사용 사례 S02). 시뮬레이터를
`--remote-start` 로 띄운 뒤 CSMS 에 요청하세요. `requestId` 는 CSMS 가 발번하고 스테이션이 그대로
받아 씁니다(S02.FR.02):

```bash
curl -X POST localhost:8080/api/swaps -H 'Content-Type: application/json' \
     -d '{"stationId":"CS001","idToken":{"idToken":"RFID-0001","type":"ISO14443"}}'
```

**조종 콘솔**은 시뮬레이터에 화면을 더합니다. CLI 는 그대로 동작합니다.

```bash
./gradlew :sim-console:run --args="--port 8090 --csms-url ws://localhost:8080/ocpp"
```

`localhost:8090` 을 열고 Connect → Start swap 을 누르세요. F1~F6 버튼이 실패 시나리오를 일으킵니다.
F1(재고 없음)은 CSMS 가 시작하는 시나리오라, 콘솔이 대기하면서 붙여 넣을 `curl` 줄을 보여 줍니다.
화면은 네트워크 없이 뜨고, 콘솔에는 자체 조종 API 도 있습니다: `POST /api/stations`,
`POST /api/stations/{id}/swap`(본문 `{"fault":"F3"}` 로 결함 주입), `DELETE /api/stations/{id}`,
`GET /api/state`. → [docs/VIRTUAL-STATION.md](docs/VIRTUAL-STATION.md)
</details>

## 어떻게 검증하나

게이트 셋이 PR 마다, 그리고 `main` 에 푸시할 때마다 돕니다. 하나로 합치지 않는 이유는 "단위는
통과했는데 적합성이 깨졌다"가 초록 체크 하나 뒤에 숨지 않게 하려는 것입니다.

| 게이트 | 명령 | 확인하는 것 |
|---|---|---|
| L1 단위 | `./gradlew --no-build-cache :csms:cleanTest build` | 프레임 왕복, 공식 스키마 181개, 상태머신 불변식, REST 계약, 모듈 경계, Java 호환 |
| L2 적합성 | `./gradlew --no-build-cache conformanceTest` | 공식 케이스 `TC_S_102_CSMS` · `TC_S_103_CSMS` · `TC_S_104_CS` 와 실패 시나리오 F1~F6 |
| L3 부하·감사 | `./gradlew --no-build-cache auditTest` | 스테이션 20대 동시 접속, 그 뒤 이벤트 로그로 상태를 재구성해 레지스트리와 대조하는 감사 |

CI 는 좁은 부분집합 셋(L4 복구·보존, L5 스테이션 인증, L6 REST·콘솔 인증)도 함께 돌리고, L1~L3 의
시험을 Java 25 에서 한 번 더 돌립니다.
`--no-build-cache` 는 꼭 필요합니다. 없으면 빌드 캐시가 예전 결과를 복원해서, 아무것도 돌리지
않은 게이트도 초록이 됩니다.

**남의 코드를 상대로:**

- 시뮬레이터를 **공개 구현 네 곳**에 붙였고, 그중 하나는 OCPP 2.0.1 로 OCA 인증을 받은
  구현입니다. 핸드셰이크, 서브프로토콜 협상, 부팅, 트랜잭션, 메시지 상관이 모두 성립했습니다.
- 그중 둘은 **Block S 를 자기 핸들러로 끝까지** 받았습니다: 스테이션이 시작한 교환과 CSMS 가
  시작한 교환, 붙잡힌 응답, 교환 도중 재접속. 네 번째는 관련 PR 마다 CI 에서 다시 돕니다
  ([interop/monta](interop/monta/README.md)).
- 그 과정에서 시뮬레이터의 결함 셋을 찾아 고쳤고(배포 모듈에는 없었습니다), 상대 쪽 결함도
  하나 찾았습니다.
- **OCTT 인증은 받지 않았습니다.** OCA 는 지금 2.0.1 과 1.6 만 인증하므로 2.1 은 아직 신청할 곳이
  없습니다. 여기 있는 것은 Part 6 케이스의 독립 구현입니다.

출력 예시, 성공 기준 S1~S7, 상호운용 실행마다 확인한 것과 멈춘 곳
→ [docs/CONFORMANCE.md](docs/CONFORMANCE.md)

## 왜 Block S 인가

OCPP 2.1 은 2025년 1월 **Battery Swap 기능 블록(Block S)** 을 더했습니다. 전동킥보드, 전기자전거
같은 2·3륜과 일반 EV 의 배터리 교환을 다룹니다.

2.1 지원은 이 프로젝트의 차별점이 아닙니다. 여러 구현이 지원합니다. 서버 측 Block S 도 오픈소스에
있습니다. 다른 곳에서 찾지 못한 것은 **스테이션 측과 Block S 를 시험하는 도구**입니다.

| 프로젝트 | 역할 | OCPP 2.1 | Block S |
|---|---|---|---|
| [SteVe](https://github.com/steve-community/steve) | CSMS (Java) | ❌ 1.6J 전용 | ❌ |
| [CitrineOS](https://github.com/citrineos/citrineos) | CSMS (TypeScript) | 로드맵의 "기타 주제"에만 | 언급 없음 |
| [MaEVe](https://github.com/thoughtworks/maeve-csms) | CSMS (Go) | ❌ 1.6J + 2.0.1 | ❌ |
| [EVerest libocpp](https://github.com/EVerest/libocpp) | 충전기 측 라이브러리 (C++) | "개발 중" | 언급 없음 |
| [Java-OCA-OCPP](https://github.com/ChargeTimeEU/Java-OCA-OCPP) | 라이브러리 (Java) | ✅ 2.1 트리 | ✅ 서버 측, 문서에 없고 배포물에도 없음 |
| [library-ocpp](https://github.com/monta-app/library-ocpp) (Monta) | 라이브러리 (Kotlin) | ✅ `v21` 모듈 | ✅ 서버 측, JitPack 배포 — 우리 시뮬레이터가 CI 에서 붙어 돈다 |
| Solidstudio VCP | CS 시뮬레이터 | ✅ 지원함 | 확인 안 됨 |
| ocpp-rs | 라이브러리 + 시뮬레이터 (Rust) | ❌ 1.6J / 2.0.1 | ❌ |
| tzi-OCTT | CSMS 검증 pytest 스위트 | ❌ 2.0.1 / 1.6J | — |
| OCTT (공식) | 적합성 시험 도구, 유료 구독 | ❌ 2.0.1 / 1.6 | — |
| **SwapVe** | **라이브러리 + 시험 도구 + 참조 CSMS** (Kotlin) | ✅ | ✅ |

❌ 는 미지원으로 확인된 것입니다. "언급 없음"과 "확인 안 됨"은 어느 쪽 근거도 없다는 뜻이지
부재의 증거가 아닙니다. Java 행도 어느 README 에도 없는 소스를 읽어서 찾았습니다.
**반증을 환영합니다:** `RequestBatterySwap` 과 `BatterySwap` 이벤트를 다루는 구현을 아신다면 이슈로
알려 주세요.

## 무엇이 아닌가

운영 시스템이 아닙니다. `csms` 는 참조 구현이지 제품이 아닙니다.

- **보안은 일부만 있습니다.** WebSocket 은 기본이 Basic, REST API 는 별도 Basic 영역, `sim-console` 은
  루프백에만 붙습니다. mTLS, 자격 증명 교체, 요청 제한, 운영 감사 기록은 없습니다.
- **단일 인스턴스입니다.** 재시작은 견딥니다 — 원본 메시지를 이벤트 로그(H2)에 남기고 거기서 상태를
  다시 세웁니다 — 단 보존 기간(복구 7일, 감사 30일) 안에서만입니다. 수평 확장은 구현하지 않았지만,
  직렬화와 멱등 원장이 그 분할 키가 될 `stationId` 로 나뉘어 있습니다.
- **범위 밖:** 스마트 충전, 요금, 로밍. 구현하지 않았지만 설계에서 막아 두지도 않았습니다.

## 구성

```
swapve/
├─ ocpp-core/      OCPP-J 프레이밍 · 공식 스키마 검증 · 세션 층          (프레임워크 무관)
├─ swap-domain/    Battery Swap 도메인 · 교환 상태머신 · 슬롯 모델       (I/O 없음)
├─ csms/           제어 서버 — WebSocket · REST API · 지표
├─ station-sim/    스테이션 시뮬레이터 — 슬롯 · 배터리 · 결함 주입       (의존성 0)
├─ sim-console/    시뮬레이터 조종 콘솔 — 데모 화면 + 조종 API          (JDK 내장 HTTP)
├─ mcp-server/     AI 코딩 도구용 MCP 서버 — 스키마 · 프레임 · run_swap   (stdio)
├─ java-compat/    Java 호환 게이트 — Java 에서 라이브러리 호출         (시험 전용)
└─ examples/       실행 가능한 사용 예제, Kotlin 과 Java               (check 가 실행)
```

라이브러리 모듈은 프레임워크를 모르고, 빌드가 그것을 검사합니다. 의존성은 한 방향
`(sim-console, mcp-server) → station-sim → (ocpp-core, swap-domain)` 으로만 흐릅니다. `csms` 는 그 사슬 밖에
있어서 스테이션을 조종할 수 없습니다.

## REST API

앱이 CSMS 에 교환을 요청하는 것은 표준 사용 사례입니다(S02: *"via a smartphone app, e.g. by
scanning a QR code"*). 앱은 범위 밖이지만, 그 계약은 설계했습니다.

| 메서드 | 경로 | 용도 |
|---|---|---|
| `POST` | `/api/swaps` | 교환 시작 — `RequestBatterySwapRequest` 를 보냄 (S02) |
| `GET` | `/api/swaps/{id}` | 진행 상황, 양쪽 배터리 세트의 SoC/SoH, 원장 불일치 |
| `GET` | `/api/metrics/swaps` | 성공률, 소요 시간 분포, F1~F6 별 실패 사유 |
| `GET` | `/api/stations/{id}/charging-transactions` | 반납된 배터리의 충전 (S04) |

CSMS 는 `/` 에서 읽기 전용 운영 화면도 보여 줍니다. 아는 스테이션 전부와 주고받은 프레임 전부를
그대로 보여 줍니다. 기본 설정에서는 `csms.api.security.users` 를 지정하기 전까지 모든 `/api` 요청을
거부합니다. 전체 계약과 설계 이유 → [docs/API.md](docs/API.md)

## AI 코딩 도구에게

[llms.txt](llms.txt) 는 이 라이브러리로 코드를 쓰는 AI 도구의 입구이고,
[llms-full.txt](llms-full.txt) 는 모든 문서와 예제를 한 파일로 묶은 것입니다. 이 저장소 *안에서*
일하는 에이전트는 [AGENTS.md](AGENTS.md) 에서 시작합니다. 코드 생성기가 가장 자주 틀리는 셋:

- 메시지 DTO 클래스가 없습니다 — `RequestBatterySwapRequest` 를 쓰는 도구는 추측하는 것입니다
- Kotlin 은 `OcppSessions`, Java 는 `OcppSessionsAsync` 를 씁니다
- `session.call` 은 봉인된 `OcppResult` 를 돌려주고, 던지지 않습니다

AI 도구가 추측하는 대신 직접 확인하게 할 수도 있습니다 — `mcp-server/` 의 MCP 서버입니다. stdio 로
말하고 도구 다섯을 내놓습니다. 공식 스키마 181개로 확인하는 `list_actions` · `get_schema` ·
`validate_payload`, 오간 그대로의 OCPP-J 프레임 한 줄을 푸는 `decode_frame`, 그리고 돌고 있는 CSMS 에
스테이션 시뮬레이터를 붙여 S01 · S02 · F6 교환을 돌리고 요약해 주는 `run_swap` 입니다 — 실패하면 프레임
원문을 전부 싣습니다.

설치는 한 줄입니다. 스크립트가 Java 17 이상이 있는지 보고, 최신 릴리스를 받아 Claude Desktop 과
Claude Code 중 찾은 쪽에 서버를 등록합니다. 끝나면 Claude Desktop 을 다시 시작하세요. 다시 돌리면
새 버전으로 바뀝니다.

```powershell
irm https://github.com/ZANNABI-LAB/swapve/releases/latest/download/install.ps1 | iex   # Windows
```

```sh
curl -fsSL https://github.com/ZANNABI-LAB/swapve/releases/latest/download/install.sh | sh   # macOS, Linux
```

손으로 설치하려면 [swapve.mcpb](https://github.com/ZANNABI-LAB/swapve/releases/latest/download/swapve.mcpb) 가
늘 최신 MCP 번들입니다 — `.mcpb` 파일을 설치하는 클라이언트용입니다. 그 밖의 클라이언트에는 릴리스마다 붙는
`swapve-mcp-<version>.zip`(약 16MB)을 풀어 실행 파일을 등록합니다:

```json
{ "mcpServers": { "SwapVe": { "command": "/path/to/swapve-mcp-<version>/bin/swapve-mcp" } } }
```

어느 방법이든 서버를 Java 로 띄우므로 Java 17 이상이 있어야 합니다. 서버는 공식
[MCP 레지스트리](https://registry.modelcontextprotocol.io) 에도 `io.github.ZANNABI-LAB/swapve` 로 올라 있습니다.

이 서버는 [Glama](https://glama.ai/mcp/servers/ZANNABI-LAB/swapve) 에 올라 있어, 설치하기 전에 도구 목록과
품질 점수를 볼 수 있고, Glama 의 [MCP Inspector](https://glama.ai/mcp/inspector) 에서 아무것도 설치하지 않고
도구를 바로 써 볼 수 있습니다.

[![swapve MCP server](https://glama.ai/mcp/servers/ZANNABI-LAB/swapve/badges/score.svg)](https://glama.ai/mcp/servers/ZANNABI-LAB/swapve)

KDoc 으로 만든 API 문서: [ocpp-core](https://javadoc.io/doc/io.github.zannabi-lab/ocpp-core)
· [swap-domain](https://javadoc.io/doc/io.github.zannabi-lab/swap-domain) (javadoc.io).

## 문서

| 문서 | 내용 |
|---|---|
| [docs/LAYERS.md](docs/LAYERS.md) | 층 경계, 그리고 라이브러리로 쓸 때 떠안는 것 — Java 포함 |
| [docs/VIRTUAL-STATION.md](docs/VIRTUAL-STATION.md) | 시뮬레이터 조작: 물리 행위, 프로토콜 보고, 스크립트 |
| [docs/API.md](docs/API.md) | REST 전체 계약과 설계 기록 |
| [docs/CONFIGURATION.md](docs/CONFIGURATION.md) | 스테이션 인증, REST 인증, TLS |
| [docs/CONFORMANCE.md](docs/CONFORMANCE.md) | 적합성 케이스, 성공 기준 S1~S7, 감사 출력, 상호운용, 한계 |
| [docs/PUBLISHING.md](docs/PUBLISHING.md) | 릴리스가 Maven Central 과 GitHub 에 닿는 과정 |

`docs/` 는 영어로만 씁니다. 두 언어로 유지하는 것은 이 README 한 장이고, 빌드 검사가 두 파일을
맞춰 둡니다.

## 라이선스와 스펙

[Apache License 2.0](LICENSE), **단 `schemas/` 는 제외**([NOTICE](NOTICE)).

- `schemas/` 에는 OCA 공식 JSON 스키마가 수정 없이 들어 있습니다. © Open Charge Alliance, CC BY-ND 4.0.
- 스펙 PDF 는 재배포하지 않습니다.
  [openchargealliance.org/download-ocpp](https://openchargealliance.org/download-ocpp/) 에서 무료로
  받아 `docs/spec/` 에 두세요.

<sub>"OCPP" 와 "Open Charge Point Protocol" 은 Open Charge Alliance 가 관리합니다.
이 프로젝트는 OCA 와 제휴하거나 보증받지 않았습니다.</sub>
