<p align="center">
  <img src="docs/assets/hero.png" alt="SwapVe" width="100%">
</p>

<h1 align="center">SwapVe</h1>

<p align="center">
  <b>OCPP 2.1 Battery Swap (Block S) for the JVM.</b><br>
  A codec and session layer, a swap domain model, a station simulator to test your own CSMS — and a reference CSMS.
</p>

<p align="center">
  <b>English</b> · <a href="README.ko.md">한국어</a>
</p>

<p align="center">
  <a href="https://github.com/ZANNABI-LAB/swapve/actions/workflows/ci.yml"><img src="https://github.com/ZANNABI-LAB/swapve/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-blue" alt="license"></a>
  <img src="https://img.shields.io/badge/OCPP-2.1%20Edition%202-informational" alt="OCPP 2.1">
  <img src="https://img.shields.io/badge/Kotlin-2.2%2B-7F52FF" alt="Kotlin">
  <img src="https://img.shields.io/badge/JDK-17%2B-orange" alt="JDK 17 or newer">
</p>

---

## Start here

| You want to… | Use | Read |
|---|---|---|
| Speak OCPP 2.1 from a JVM server or station | `ocpp-core` · `swap-domain` from Maven Central | [Use the library](#use-the-library) |
| Check that your CSMS handles Block S | the station simulator | [Test your own CSMS](#test-your-own-csms) |
| Watch a complete swap end to end | the reference CSMS and the simulator | [Quick start](#quick-start) |

Each piece stands alone; you are not expected to take all of them.

## Use the library

```kotlin
dependencies {
    implementation("io.github.zannabi-lab:ocpp-core:0.5.5")   // codec · schema validation · session
    implementation("io.github.zannabi-lab:swap-domain:0.5.5") // the swap state machine, zero dependencies
}
```

Requires **Jackson 3** (`tools.jackson`) and, from Kotlin, **Kotlin 2.2 or newer**. Still on Jackson 2
or Kotlin 2.1? Use `0.4.1`.

| Module | What it does |
|---|---|
| `ocpp-core` | OCPP-J framing, validation against the 181 official JSON schemas, and a session layer: reply correlation, timeouts, one CALL in flight, idempotent retransmission. No framework dependencies |
| `swap-domain` | The swap state machine, slot model and invariants. No I/O and no dependencies |

You supply a transport function and a handler; the library does the rest.

```kotlin
val sessions = OcppSessions(Clock.systemUTC(), eventSink = myEventLog)

// One session per connection. After a reconnect, call open() again for the same station:
// the idempotency ledger carries across, which is what stops a retransmitted swap from
// being counted twice.
val session = sessions.open(
    stationId = "CS001",
    transmit = { line ->
        if (socket.isOpen) { socket.send(line); TransmitOutcome.Delivered }
        else TransmitOutcome.Gone("socket closed")
    },
    onCall = { stationId, call -> InboundResponse.Respond(answerFor(call)) },
)

// Feed inbound lines in arrival order:  session.receive(line)

when (val result = session.call(OcppCall("RequestBatterySwap", payload))) {
    is OcppResult.Accepted -> result.payload
    is OcppResult.Rejected -> result.knownErrorCode
    is OcppResult.InvalidResponse,
    is OcppResult.TimedOut,
    is OcppResult.NotConnected -> null   // never thrown — every outcome is a value
}
```

Good to know before you start:

- **There are no generated message DTOs.** Payloads are Jackson 3 `JsonNode`, and the official schema
  decides what is valid. The OCA schemas are CC BY-ND 4.0, so transcribing them into classes would
  make a derivative work.
- **From Java**, use `OcppSessionsAsync`: an `Executor` in, `CompletableFuture`s out. `swap-domain`
  is meant for Kotlin, because Java sees its `value class` identifiers as mangled names.
  → [docs/LAYERS.md](docs/LAYERS.md) §4
- **Three SLF4J warnings on first use** come from the schema validator, which finds no logging
  backend. Add the one you use, or `slf4j-nop` to silence them.
- **The API can still change between minor versions** while the major version is `0`.
  → [CHANGELOG.md](CHANGELOG.md)

Runnable examples are in [examples/](examples/): a CSMS and a station over an in-memory pipe in
[Kotlin](examples/src/main/kotlin/dev/swapve/examples/SessionExample.kt) and
[Java](examples/src/main/java/dev/swapve/examples/JavaSessionExample.java), and the
[swap state machine](examples/src/main/kotlin/dev/swapve/examples/SwapDomainExample.kt). The build
runs them, so they cannot fall behind the API.

## Test your own CSMS

Point the station simulator at any OCPP 2.1 CSMS. It runs a complete Block S swap and checks every
frame it receives against the official schemas — which is how it found a timestamp defect in
another library ([docs/CONFORMANCE.md](docs/CONFORMANCE.md)).

Every release from 0.5.1 carries `swapve-station-sim-<version>.zip` — the simulator alone, about
7 MB. Java 17 or newer is the only requirement.

```bash
unzip swapve-station-sim-<version>.zip && cd swapve-station-sim-<version>
./bin/station-sim --csms-url ws://your-csms:9000/ocpp                  # S01 — the station starts the swap
./bin/station-sim --csms-url ws://your-csms:9000/ocpp --remote-start   # S02 — waits for your RequestBatterySwap
./bin/station-sim --csms-url ws://your-csms:9000/ocpp --fault-f6       # F6 — drop mid-swap, reconnect, resend
```

- It connects to `<csms-url>/<station-id>` (default `CS001`), offering `ocpp2.1` and then
  `ocpp2.0.1`. Add `--password` for Basic auth.
- A completed swap prints `Exchange complete: …` and exits `0`. Anything else exits non-zero.
- A notification your CSMS has not implemented (`SecurityEventNotification`, say), answered with
  `NotImplemented` or `NotSupported`, is noted and the run carries on. Any other error, a reply that
  breaks the schema, or a timeout fails the run.
- `--help` lists the rest: slots, set size, swap order, tokens.

## Quick start

Every release carries `swapve-<version>.zip` with the reference CSMS, the simulator and a control
console, already built. Java 17 or newer is the only requirement.

```bash
unzip swapve-0.5.5.zip && cd swapve-0.5.5
java -jar csms/csms.jar --csms.security.profile=NONE --csms.api.security.enabled=false   # terminal A
./station-sim/bin/station-sim --station-id CS001       # terminal B — one swap, then exits
./sim-console/bin/sim-console                          # optional — drive it from a browser
```

Terminal B ends with `Exchange complete: requestId=1001, 42 messages exchanged`. Then ask the CSMS
what an app would see:

```bash
curl localhost:8080/api/swaps/CS001:1001      # one swap — SoC/SoH of both battery sets
curl localhost:8080/api/metrics/swaps         # success rate · duration · failure reasons
curl localhost:8080/api/stations/CS001/charging-transactions   # charging of the returned batteries (S04)
```

This demo turns both authentication layers off. The defaults are Basic over WebSocket and Basic on
the REST API → [docs/CONFIGURATION.md](docs/CONFIGURATION.md)

<details>
<summary><b>Build from source · reverse order · a CSMS-initiated swap · the control console</b></summary>

**From source**, JDK 17 and git are all you need; the Gradle wrapper fetches the rest.

```bash
git clone https://github.com/ZANNABI-LAB/swapve.git && cd swapve
./gradlew build   # full test suite + module boundary checks
./gradlew :csms:bootRun --args="--csms.security.profile=NONE --csms.api.security.enabled=false"
./gradlew :station-sim:run --args="--csms-url ws://localhost:8080/ocpp --station-id CS001 --request-id 1001"
```

**Reverse order** (`Out-In`) is just as standard: add `--swap-order Out-In` to the simulator.

**A CSMS-initiated swap** is how an app starts one (standard use case S02). Run the simulator with
`--remote-start`, then ask the CSMS. The CSMS issues the `requestId`, and the station adopts it
(S02.FR.02):

```bash
curl -X POST localhost:8080/api/swaps -H 'Content-Type: application/json' \
     -d '{"stationId":"CS001","idToken":{"idToken":"RFID-0001","type":"ISO14443"}}'
```

**The control console** adds a screen to the simulator; the CLI keeps working.

```bash
./gradlew :sim-console:run --args="--port 8090 --csms-url ws://localhost:8080/ocpp"
```

Open `localhost:8090`, then Connect → Start swap. The F1–F6 buttons fire the failure scenarios. F1
(no battery available) is CSMS-initiated, so the console waits and prints the `curl` line to paste.
The page needs no network, and the console has a control API of its own: `POST /api/stations`,
`POST /api/stations/{id}/swap` (body `{"fault":"F3"}` injects a fault), `DELETE /api/stations/{id}`,
`GET /api/state`. → [docs/VIRTUAL-STATION.md](docs/VIRTUAL-STATION.md)
</details>

## How it is verified

Three gates run on every pull request and push to `main`, kept apart so that "unit tests passed but
conformance broke" cannot hide in one green check.

| Gate | Command | What it checks |
|---|---|---|
| L1 unit | `./gradlew --no-build-cache :csms:cleanTest build` | Frame round-trips, the 181 official schemas, state machine invariants, REST contracts, module boundaries, Java interop |
| L2 conformance | `./gradlew --no-build-cache conformanceTest` | Official cases `TC_S_102_CSMS` · `TC_S_103_CSMS` · `TC_S_104_CS`, and failure scenarios F1–F6 |
| L3 load + audit | `./gradlew --no-build-cache auditTest` | 20 stations at once, then an audit that rebuilds state from the event log and compares it with the live registries |

CI also runs three narrower subsets (L4 recovery and retention, L5 station authentication, L6 REST
and console authentication), and repeats the L1–L3 tests on Java 25. `--no-build-cache` matters:
without it the build cache restores old results, and a gate that ran nothing is still green.

**Against other people's code:**

- The simulator has run against **four open-source implementations**, one OCA-certified for 2.0.1.
  Handshake, subprotocol negotiation, boot, transactions and message correlation held.
- Two of them took **Block S end to end** under their own handlers: station- and CSMS-initiated
  swaps, a stalled reply, a reconnect mid-swap. The fourth reruns in CI on every relevant pull
  request ([interop/monta](interop/monta/README.md)).
- Those runs found three defects in the simulator, all fixed and none in the published modules, and
  one in a peer.
- **Not OCTT-certified.** The OCA certifies 2.0.1 and 1.6 today, so for 2.1 there is nothing to
  apply to yet. What is here is an independent implementation of the Part 6 cases.

Sample output, success criteria S1–S7, and what each interoperability run covered and where it
stopped → [docs/CONFORMANCE.md](docs/CONFORMANCE.md)

## Why Block S

OCPP 2.1 added the **Battery Swap functional block (Block S)** in January 2025. It covers battery
exchange for scooters, e-bikes and other two- and three-wheelers, as well as full-size EVs.

Supporting 2.1 is not what sets this project apart; several implementations do. Server-side Block
S exists in open source too. What was not found anywhere else is **the station side and the tooling
to test Block S**.

| Project | Role | OCPP 2.1 | Block S |
|---|---|---|---|
| [SteVe](https://github.com/steve-community/steve) | CSMS (Java) | ❌ 1.6J only | ❌ |
| [CitrineOS](https://github.com/citrineos/citrineos) | CSMS (TypeScript) | roadmap, under "other topics" | not mentioned |
| [MaEVe](https://github.com/thoughtworks/maeve-csms) | CSMS (Go) | ❌ 1.6J + 2.0.1 | ❌ |
| [EVerest libocpp](https://github.com/EVerest/libocpp) | Charger-side library (C++) | "in development" | not mentioned |
| [Java-OCA-OCPP](https://github.com/ChargeTimeEU/Java-OCA-OCPP) | Library (Java) | ✅ 2.1 tree | ✅ server-side, undocumented, not in its published artifacts |
| [library-ocpp](https://github.com/monta-app/library-ocpp) (Monta) | Library (Kotlin) | ✅ `v21` module | ✅ server-side, on JitPack — our simulator runs against it in CI |
| Solidstudio VCP | CS simulator | ✅ supported | undetermined |
| ocpp-rs | Library + simulator (Rust) | ❌ 1.6J / 2.0.1 | ❌ |
| tzi-OCTT | CSMS verification pytest suite | ❌ 2.0.1 / 1.6J | — |
| OCTT (official) | Conformance test tool, paid subscription | ❌ 2.0.1 / 1.6 | — |
| **SwapVe** | **Library + test tooling + reference CSMS** (Kotlin) | ✅ | ✅ |

❌ means confirmed unsupported. "Not mentioned" and "undetermined" mean no evidence either way —
not evidence of absence. The Java row was found by reading source that no README mentions.
**Corrections are welcome:** if you know an implementation that handles `RequestBatterySwap` and
`BatterySwap` events, please open an issue.

## What this is not

Not a production system. `csms` is a reference implementation, not a product.

- **Security is partial.** WebSocket defaults to Basic, the REST API has its own Basic realm, and
  `sim-console` binds to loopback. There is no mTLS, credential rotation, rate limiting or
  operational audit trail.
- **Single instance.** Restarts are survived — raw messages persist to an event log (H2) and state is
  rebuilt from it — but only within the retention windows (7 days recovery, 30 days audit).
  Scaling out is not implemented, though serialization and the idempotency ledger are keyed by
  `stationId`, the partition key it would need.
- **Out of scope:** smart charging, tariffs, roaming. Not implemented, and not designed out either.

## Layout

```
swapve/
├─ ocpp-core/      OCPP-J framing · official schema validation · session layer  (framework-agnostic)
├─ swap-domain/    Battery Swap domain · swap state machine · slot model        (no I/O)
├─ csms/           the control server — WebSocket · REST API · metrics
├─ station-sim/    station simulator — slots · batteries · fault injection      (zero dependencies)
├─ sim-console/    simulator control console — demo screen + control API        (JDK's own HTTP)
├─ mcp-server/     MCP server for AI coding tools — schemas · frames · run_swap  (stdio)
├─ java-compat/    Java interop gate — the library called from Java             (tests only)
└─ examples/       runnable usage examples, Kotlin and Java                     (run by check)
```

The library modules know nothing about frameworks, and the build checks that. Dependencies flow
one way, `(sim-console, mcp-server) → station-sim → (ocpp-core, swap-domain)`; `csms` is not in that chain and can
never drive a station.

## REST API

An app asking the CSMS for a swap is a standard use case (S02: *"via a smartphone app, e.g. by
scanning a QR code"*). The app is out of scope; its contract is not.

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/swaps` | Start a swap — sends `RequestBatterySwapRequest` (S02) |
| `GET` | `/api/swaps/{id}` | Progress, SoC/SoH of both battery sets, ledger imbalance |
| `GET` | `/api/metrics/swaps` | Success rate, duration distribution, failure reasons by F1–F6 |
| `GET` | `/api/stations/{id}/charging-transactions` | Charging of the returned batteries (S04) |

The CSMS also serves a read-only operations screen at `/`: every station it knows and every frame
exchanged, verbatim. By default every `/api` request is refused until `csms.api.security.users` is
set. Full contract and reasoning → [docs/API.md](docs/API.md)

## For AI coding assistants

[llms.txt](llms.txt) is the entry point for an assistant writing code against this library;
[llms-full.txt](llms-full.txt) is every document and example in one file. An agent working *on* this
repository starts from [AGENTS.md](AGENTS.md). The three things code generators get wrong most:

- There are no message DTO classes — an assistant that writes `RequestBatterySwapRequest` is guessing
- Kotlin uses `OcppSessions`, Java uses `OcppSessionsAsync`
- `session.call` returns a sealed `OcppResult`; it does not throw

An assistant can also check its work instead of guessing, through the MCP server in `mcp-server/`.
It speaks stdio and offers five tools: `list_actions`, `get_schema` and `validate_payload` against the
181 official schemas, `decode_frame` for one OCPP-J frame as it went over the wire, and `run_swap`,
which points the station simulator at a running CSMS, runs an S01, S02 or F6 exchange and summarizes
it — with every raw frame when it fails.

Install it with one line. The script checks for Java 17 or newer, downloads the latest release and
registers the server with Claude Desktop and Claude Code, whichever it finds; restart Claude Desktop
afterwards. Run it again to update.

```powershell
irm https://github.com/ZANNABI-LAB/swapve/releases/latest/download/install.ps1 | iex   # Windows
```

```sh
curl -fsSL https://github.com/ZANNABI-LAB/swapve/releases/latest/download/install.sh | sh   # macOS, Linux
```

To install by hand, [swapve.mcpb](https://github.com/ZANNABI-LAB/swapve/releases/latest/download/swapve.mcpb)
is always the latest MCP bundle, for clients that install `.mcpb` files. Each release also carries
`swapve-mcp-<version>.zip` (about 16 MB) for any other client — unzip it and register the launcher:

```json
{ "mcpServers": { "SwapVe": { "command": "/path/to/swapve-mcp-<version>/bin/swapve-mcp" } } }
```

Every way starts the server with Java, so it needs Java 17 or newer. The server is also on the official
[MCP Registry](https://registry.modelcontextprotocol.io) as `io.github.ZANNABI-LAB/swapve`.

The server is listed on [Glama](https://glama.ai/mcp/servers/ZANNABI-LAB/swapve), where you can browse its
tools and their quality score before installing it, and try them online in Glama's
[MCP Inspector](https://glama.ai/mcp/inspector) with nothing installed.

[![swapve MCP server](https://glama.ai/mcp/servers/ZANNABI-LAB/swapve/badges/score.svg)](https://glama.ai/mcp/servers/ZANNABI-LAB/swapve)

API reference from the KDoc: [ocpp-core](https://javadoc.io/doc/io.github.zannabi-lab/ocpp-core)
· [swap-domain](https://javadoc.io/doc/io.github.zannabi-lab/swap-domain) on javadoc.io.

## Documentation

| Document | Contents |
|---|---|
| [docs/LAYERS.md](docs/LAYERS.md) | Layer boundaries, and what you take on when you use the library — Java included |
| [docs/VIRTUAL-STATION.md](docs/VIRTUAL-STATION.md) | The simulator's operations: physical acts, protocol reports, scripts |
| [docs/API.md](docs/API.md) | The full REST contract and its design record |
| [docs/CONFIGURATION.md](docs/CONFIGURATION.md) | Station authentication, REST authentication, TLS |
| [docs/CONFORMANCE.md](docs/CONFORMANCE.md) | Conformance cases, success criteria S1–S7, audit output, interoperability, limits |
| [docs/PUBLISHING.md](docs/PUBLISHING.md) | How a release reaches Maven Central and GitHub |

`docs/` is English only. This README is kept in two languages, and a build check keeps the two in
step.

## License and specification

[Apache License 2.0](LICENSE), **except `schemas/`** ([NOTICE](NOTICE)).

- `schemas/` holds the official OCA JSON schemas, unmodified. © Open Charge Alliance, CC BY-ND 4.0.
- The specification PDFs are not redistributed. Download them free from
  [openchargealliance.org/download-ocpp](https://openchargealliance.org/download-ocpp/) into
  `docs/spec/`.

<sub>"OCPP" and "Open Charge Point Protocol" are managed by the Open Charge Alliance.
This project is not affiliated with, nor endorsed by, the OCA.</sub>
