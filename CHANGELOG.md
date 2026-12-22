# Changelog

Notable changes to the published artifacts — `io.github.zannabi-lab:ocpp-core` and
`io.github.zannabi-lab:swap-domain`. The applications in this repository (`csms`, `station-sim`,
`sim-console`) are not published and are mentioned only where they explain a change.

This project follows [Semantic Versioning](https://semver.org/). While the major version is `0`,
**the public API may still change between minor versions** — that is what `0.x` means, and it is
deliberate: the shape of these types has not yet been tested against a consumer other than this
repository.

## [Unreleased]

### Added

- The simulator's `GetBaseReport(FullInventory)` lists `TxCtrlr.TxStartPoint` and `TxStopPoint`,
  both read-only `EVConnected`, as the post-scenario check of Part 6 `TC_S_104_CS` asks. Not part of
  the published libraries.

## [0.5.6] — 2026-12-22

### Added

- `BatterySwapWire.TRIGGER_REASON_EV_COMMUNICATION_LOST` — the `triggerReason` for the
  `TransactionEvent(Ended)` a removed battery causes, as Part 6 `TC_S_103_CSMS` reads since the
  errata (errata 2026-11 §6.3.23). `TRIGGER_REASON_ENERGY_LIMIT_REACHED` stays, for reaching
  `MaxSoc`; **if you used it to close a transaction on removal, switch to the new constant.**

### Changed

- The simulator follows the same erratum: removing a battery now sends `NotifyEvent(Available)`
  first and then `TransactionEvent(Ended)` with `EVCommunicationLost`. Before, the order was reversed
  and the reason was `EnergyLimitReached`. Not part of the published libraries.
- The published jars still need only Java 17; CI now also runs the tests on Java 25.

### Fixed

- The one-line MCP install scripts (`install.ps1`, `install.sh`) no longer leave the downloaded
  `swapve.mcpb` (about 16 MB) next to the installed server; it is deleted once unpacked.

## [0.5.5] — 2026-12-11

**No library changes.** `ocpp-core` and `swap-domain` are built from the same sources as `0.5.4`,
published again so the coordinates and the tools stay on one version.

### Changed

- The MCP server is named **SwapVe** where clients show it: the bundle's display name, the registry
  title, the server's own `title`, and the name the install scripts register. Running an install
  script again replaces a server registered as `swapve` by an earlier one. The identifiers stay
  lowercase (`swapve` in the bundle and the server info, `io.github.ZANNABI-LAB/swapve` in the
  registry). Not part of the published libraries.

## [0.5.4] — 2026-12-11

**No library changes.** `ocpp-core` and `swap-domain` are built from the same sources as `0.5.3`,
published again so the coordinates and the tools stay on one version.

### Added

- **One-line install for the MCP server**: `install.ps1` (Windows) and `install.sh` (macOS, Linux),
  attached to every release, check for Java 17, download the latest bundle and register the server
  with Claude Desktop and Claude Code. Releases also carry `swapve.mcpb` without a version, so
  `releases/latest/download/swapve.mcpb` always points to the newest bundle. Not part of the
  published libraries.
- The MCP server has an **icon**: the `.mcpb` bundle carries it for clients such as Claude Desktop,
  and the MCP Registry entry points to it. Not part of the published libraries.

## [0.5.3] — 2026-12-11

**No library changes.** `ocpp-core` and `swap-domain` are built from the same sources as `0.5.2`,
published again so the coordinates and the tools stay on one version.

### Added

- `mcp-server/Dockerfile` builds the MCP server as an image (`docker build -f mcp-server/Dockerfile .`),
  for MCP directories such as Glama that start the server to check its tools.
- An **MCP bundle**, `swapve-<version>.mcpb`, attached to every tagged release, which clients such as
  Claude Desktop install in one step. It starts the server with `java -jar` and needs Java 17 or newer.
- Tagged releases **publish the MCP server to the official MCP Registry** as
  `io.github.ZANNABI-LAB/swapve`, through GitHub Actions OIDC.

## [0.5.2] — 2026-12-10

**No library changes.** `ocpp-core` and `swap-domain` are built from the same sources as `0.5.1`,
published again so the coordinates and the tools stay on one version.

### Added

- An **MCP server** for AI coding tools (`mcp-server/`, stdio). Five tools: `list_actions`,
  `get_schema` and `validate_payload` against the official schemas, `decode_frame` for one OCPP-J
  frame, and `run_swap`, which points the station simulator at a running CSMS and runs an S01,
  S02 or F6 exchange. A passing run returns one line per CALL; the raw frames come back
  when the run fails, or always with `include_frames`. Tagged releases attach it as
  `swapve-mcp-<version>.zip`. Not part of the published libraries.

## [0.5.1] — 2026-12-10

**No library changes.** `ocpp-core` and `swap-domain` are built from the same sources as `0.5.0`;
they are published again so that the coordinates and the tools stay on one version. What changed
is the tooling:

### Added

- A **station simulator bundle** (`swapve-station-sim-<version>.zip`, about 7 MB) is attached to
  every tagged release next to the full bundle, for someone who wants to point the simulator at
  their own CSMS and needs nothing else. The README's *Test your own CSMS* section shows how.
- **Interoperability that repeats.** [`interop/monta`](interop/monta/README.md) builds a minimal CSMS
  on [monta-app/library-ocpp](https://github.com/monta-app/library-ocpp) and runs S01, S02 and F6
  against it; the Interop workflow does so on pull requests that touch the simulator or `ocpp-core`,
  and weekly. It is not a gate. The first run found a timestamp defect in that library
  ([docs/CONFORMANCE.md](docs/CONFORMANCE.md)).

## [0.5.0] — 2026-12-10

**Breaking.** `ocpp-core`'s public API moves from Jackson 2 to Jackson 3, and the Kotlin floor
rises from 2.1 to 2.2. Both break callers, so they land together in one minor. `0.4.x` stays the
line for Jackson 2 and Kotlin 2.1.

### Changed

- **Jackson 2 → Jackson 3** (`com.fasterxml.jackson` → `tools.jackson`, `3.1.9`). Every payload
  type in the API — `JsonNode`, `ObjectNode`, `ObjectMapper` in `OcppFrameCodec` — is now the
  Jackson 3 class. `3.1.9` is the line Spring Boot 4.2 manages; asking for a newer one would drag
  a Boot application's Jackson up with it.
- **`json-schema-validator` `2.0.8` → `3.0.9`**, the Jackson 3 line. Verdicts, error codes,
  instance paths and keywords are unchanged across the same 12,757 generated payloads as in
  0.4.1. 24 `errorDescription`s differ, all in the validator's own wording of a limit: it no
  longer groups the schema's number (`at most 10,000 characters` → `at most 10000 characters`).
- **The supported Kotlin floor is 2.2.** Language and API level 2.2, `kotlin-stdlib` `2.2.20`.
  `kotlinx-coroutines-core` `1.10.2` → `1.11.0`, which needed exactly that. Built with Kotlin 2.5.
  A Kotlin 2.1 project still compiled and ran against these artifacts in the release rehearsal —
  the compiler reads metadata one version ahead — but that is not something this library keeps
  true.

### Migrating

- Imports: `com.fasterxml.jackson.databind.*` → `tools.jackson.databind.*`. Annotations stay
  `com.fasterxml.jackson.annotation.*`.
- Renamed in Jackson 3: `asText()` → `asString()`, `textValue()` → `stringValue()`,
  `isTextual` → `isString`, `fieldNames()` → `propertyNames()`, `textNode()` → `stringNode()`.
  `ObjectNode.set` no longer takes a type argument.
- ⚠️ **Kotlin: `node.map { }` no longer iterates an array.** Jackson 3 added a
  `JsonNode.map(Function)` member that applies the function to the node itself, and a member
  wins over the `Iterable.map` extension. It often still compiles — `values.map(JsonNode::asText)
  .toSet()` became a `Set<Char>` here. Write `node.values().map { }`. This repository had eleven.
- Java: Jackson 3 exceptions are unchecked, so the `try`/`catch` around `readTree` goes.

## [0.4.1] — 2026-12-10

No API changes. One fix that a peer on the wire can see, and the validator moved forward under it.

### Fixed

- **Schema violation messages no longer follow the JVM's default locale.** They go out in the
  CALLERROR's `errorDescription`, so a CSMS running on a Korean (or German, or Japanese) OS used
  to answer the same violation in that language. They are now always English.

### Changed

- **`json-schema-validator` `1.5.9` → `2.0.8`** in `ocpp-core`. Validation results are unchanged
  byte for byte — verdict, error code, `errorDescription` and every `SchemaViolation` — across
  12,757 payloads generated from all 181 schemas (required keys removed, wrong types,
  out-of-enum values, length and range breaches, unknown keys). The 3.x line moves to Jackson 3,
  which `ocpp-core`'s Jackson 2 API cannot follow without changing yours, so it is held back.

## [0.4.0] — 2026-12-10

No API changes. This release moves the dependencies forward and pins the Kotlin floor so that
moving them did not move it for you.

### Changed

- **Dependencies of `ocpp-core`**: Jackson `2.18.2` → `2.23.0`, `json-schema-validator`
  `1.5.6` → `1.5.9`, `kotlinx-coroutines-core` `1.10.1` → `1.10.2`. `swap-domain` still has none.
- **Built with Kotlin 2.4, consumable from Kotlin 2.1 — unchanged from 0.3.0.** Compiling with a
  newer Kotlin would by itself raise the compiler you need to read these artifacts, so both
  published modules are compiled at language and API level 2.1 and declare `kotlin-stdlib`
  `2.1.0`. Coroutines stays on the 1.10 line for the same reason: 1.11 requires stdlib 2.2.20,
  and `ocpp-core` exposes coroutines in its API, so that requirement would reach you
  transitively. Checked by compiling and running a Kotlin 2.1.0 project — Kotlin and Java
  callers both — against the artifacts before release.

## [0.3.0] — 2026-09-01

### Added

- **`OcppSessionsAsync` — the session layer is now usable from Java.** L1 framing and L2 schema
  validation always were; L3 was not, and the wall turned out to be one thing: `callTimeout` is a
  `kotlin.time.Duration`, a value class, and a constructor taking one cannot be name-mangled, so
  Kotlin drops the all-arguments constructor to `private`. `suspend` was never the obstacle —
  what it cost a Java consumer was a hand-written `Continuation`, a `COROUTINE_SUSPENDED`
  comparison and unwrapping `kotlin.Result.Failure` at every call site. The new entry point is
  that list written once: it takes an `Executor` you own and hands back `CompletableFuture`s, and
  `java-compat` now drives a whole session from Java with no reflection and no `kotlin.*` import.
  Two things are worth knowing before using it — waiting on a future costs a thread, so on JDK 21
  and later pass `Executors.newVirtualThreadPerTaskExecutor()`; and cancellation is not inherited
  the way it is for a Kotlin caller. Both are set out in `docs/LAYERS.md` §4. Kotlin callers
  should keep using `OcppSessions`; nothing about it changed.
  Received frames keep their order **for requests only**. Responses skip that queue on purpose:
  they are correlated by `messageId` and have no order to keep, and queuing one behind a slow
  request handler would report a timeout for a call the peer had already answered.

- A **read-only operations screen** at `/` on the CSMS, backed by two new endpoints —
  `GET /api/stations` (every station this CSMS knows, merged from the boot registry and the
  event log, with whether a session is registered) and `GET /api/stations/{id}/events` (the tail
  of the frames exchanged with it, payloads verbatim). The frames were always recorded; there was
  no way to read them back. Like the simulator console it is a single static page with no CDN,
  font, or framework link, and a build check now enforces that for this module too.
- **`sim-console` has its own tests** — the module's 1,321 lines were covered only indirectly,
  by an integration test in `csms` that stands up a CSMS and drives a whole exchange. That test
  never reaches argument parsing, authentication rejection, routing, or method handling, so those
  now have tests that start nothing but the console itself. `station-sim` got the same for its
  CLI, including a check that every option its usage text documents is one the parser actually
  accepts — otherwise someone following the documentation gets turned away.
- A **release bundle** (`swapve-<version>.zip`) is now attached to every tagged release. It
  carries the CSMS as an executable jar plus the station simulator and the control console as
  ready-to-run distributions, so the tools can be used without building from source. This is
  separate from Maven Central, which continues to carry the two libraries only.

### Changed

- **Releasing the tools no longer forces a library version.** A tag ran Maven Central upload and
  the release-bundle attachment as one sequence, so a stretch where only the screens, the CLIs
  and the documentation changed — which happened, 47 files and 2,251 lines with not one line in
  `ocpp-core` or `swap-domain` — could not produce a zip without publishing a library version
  that had nothing new in it. Central does not accept the same version twice, so there was no
  other route. The workflow now decides from the diff: if neither published module's main sources
  changed since the previous tag, it skips the upload and attaches the zip. `force_publish` on a
  manual run overrides it. Skipping is the safe direction — a version published in error cannot
  be withdrawn, while one not published can go out with the next tag.
- Every string a person sees at runtime is now English — the console screen, both CLIs, and the
  messages the server puts on screen (operation rejections, the reason a transmission never
  left, the F1–F6 scenario descriptions). Comments and KDoc stay Korean; they do not reach the
  wire or the screen. The console screenshots in the documentation were retaken.
- Both screens now share one palette taken from the project banner. The simulator console keeps
  its information and layout unchanged — only typography, spacing, and state colours moved.
- The station simulator and the console no longer print SLF4J's "no providers were found"
  warning on startup. Neither calls SLF4J; the warning came from a transitive `slf4j-api` with no
  binding, and a no-op binding now silences it. The published libraries are untouched, so they
  still leave the logging choice to whoever depends on them.

### Fixed

- **A mistyped command-line option is no longer ignored in silence.** Both CLIs read `--key
  value` pairs and accepted any key that started with `--`, so `--prot 9000` or `--slot 6` was
  parsed, discarded, and the program started on the default — the person who passed the value had
  no way to learn it had been dropped. This was found by writing the first tests `sim-console`
  has ever had, and confirmed by running the console with a mistyped flag. Both now list what
  they accept, and a wrong argument prints that list instead of a stack trace.
- `station-sim` no longer exits with a stack trace when an argument does not parse. It says what
  was wrong and exits 1, like its other failures.

## [0.2.0] — 2026-08-27

The session layer's transport boundary became total: handing a frame to the transport now returns
a value instead of throwing, and a closed session refuses both directions. The public surface also
narrowed: five types that only ever served the internals are no longer part of the contract.
Every change here came from a test or a review — this library still has no consumer outside its
own repository, which is exactly why narrowing it now was cheap.

### Added

- **`TransmitOutcome`** — `Delivered` or `Gone(reason)`, the answer to *"did the frame leave?"*.
  **`OcppTransmit`** — `suspend (String) -> TransmitOutcome`, the shape a consumer now supplies.
  Both are in `dev.swapve.ocpp.session`; the entry below says why they exist.

### Changed

- **`transmit` now reports whether the frame left, instead of throwing.** Its type went from
  `suspend (String) -> Unit` to `OcppTransmit` — `suspend (String) -> TransmitOutcome`, which is
  `Delivered` or `Gone(reason)`. `OcppSession.call()` turns `Gone` into
  `OcppResult.NotConnected`, so its documented promise — *"Never throws. Every outcome is an
  `OcppResult`"* — is now true; it previously rethrew whatever the transport raised, which the
  same file described as expected behaviour two paragraphs earlier. `send()` returns the outcome
  for the same reason and no longer returns a messageId; the frame is recorded in the event log
  before the attempt either way.

  A reply that cannot be delivered on the inbound path is now dropped deliberately rather than
  raising into whatever coroutine the consumer reads frames on. The ledger still holds the
  answer, so a retransmission after reconnect gets it back byte for byte (Part 4 §4.1.4).

  **Migration**: a transmit lambda that used to end in `Unit` now ends in `TransmitOutcome`.
  Wrap the send and report a dead connection as `Gone` rather than letting the exception out.
  Making the boundary total also makes it composable — retry, metrics or backpressure can wrap
  an `OcppTransmit`, which a throwing boundary cannot support.

- **`SessionRegistry.isConnected` is now `isRegistered`**, and `connectedStationIds` is
  `registeredStationIds`. Both only ever asked whether a session is in the map, which is not the
  same as being able to reach the station — a socket can die between the last frame and the
  teardown that unregisters it. The authoritative answer is what `StationCommandBus.send`
  returns.

### Removed

- **`validateByType`** — an extension on `OcppPayloadValidator` that nothing called, here or
  anywhere else in this repository. `validate(frame, callAction)` covers the same ground starting
  from a decoded frame.
- **`OcppSchemas` and `OcppSchemaNames` are now `internal`.** One reads a schema document off the
  classpath and the other turns an action into a schema name. Both are how the validator does its
  job, not a contract someone else was meant to hold. `OcppPayloadValidator` is the way in.
- **`InboundCallKey`, `CallClaim`, and `InboundCallLedger.claim` / `complete` / `release` are now
  `internal`.** A consumer builds an `InboundCallLedger` and hands it to the session — that is what
  the ledger is for, and driving it by hand was never part of the design. The constructor and
  `size()` stay public.

  **Migration**: none expected. Every one of these had zero callers outside `ocpp-core`, which is
  why they moved now: while the major version is `0`, narrowing the surface costs nothing, and
  once someone depends on it, it stops being free.

### Fixed

- **A closed `OcppSession` now refuses inbound frames as well as outbound ones.** `closed` was
  consulted only by `call()`, so a session that had been closed while a transport was still (or
  again) attached would keep answering the peer's requests while refusing to originate anything —
  a half-dead peer that no real station or CSMS can be. `receive()` now drops the line without
  decoding, logging or answering, and `send()` refuses too — as `TransmitOutcome.Gone`, per the
  entry above. `call()` is unchanged; it already answered `OcppResult.NotConnected`.

  **This is a behaviour change.** A session belongs to one connection: when the peer comes back,
  open a new session instead of putting a fresh transport under the closed one. Nothing in this
  repository relied on the old behaviour — it was found by a test written against the simulator
  console, not by a consumer.

## [0.1.0] — 2026-08-21

The first release intended for use. Identical in behaviour to `0.0.1`; what changed is the
documentation around it.

### Changed

- The `docs/` set is now **English only**. `README.ko.md` remains as the Korean entry point
- The POM description for `ocpp-core` now states the two facts that decide adoption: **payloads are
  Jackson `JsonNode` with no generated DTOs**, and **the session layer is Kotlin-only** while the
  codec and schema layers are callable from Java

### Added

- A tag-triggered release workflow, so publishing no longer depends on one developer's machine

## [0.0.1] — 2026-08-21

The first publication. A rehearsal release that walked the whole path — signing, the Portal, and
resolution from Central by a consumer project — deliberately kept as a record rather than deleted.

### Added

- **`ocpp-core`** — OCPP-J framing (`OcppFrameCodec`), payload validation against the **181
  official OCPP 2.1 JSON schemas** (`OcppPayloadValidator`), and a session layer
  (`OcppSession`, `OcppSessions`, `InboundCallLedger`, `StationSerializer`) implementing response
  correlation, one in-flight CALL per connection, timeouts, and idempotent retransmission.
  Battery-swap wire vocabulary (`BatterySwapWire`, `AvailabilityState`, `DeviceModelVariables`)
  is machine-checked against the official schemas on every build
- **`swap-domain`** — the battery swap state machine, slot model, and invariants, with **zero
  dependencies** and no I/O. `SwapStateMachine.replay` rebuilds state from an event log
- The official schemas ship **inside the jar** under `dev/swapve/ocpp/schemas/`, alongside
  `META-INF/LICENSE` and `META-INF/NOTICE` — the OCA schemas are CC BY-ND 4.0 and are never
  transcribed into code

### Known limitations

- **No generated message DTOs.** Payloads are Jackson `JsonNode` / `ObjectNode`; correctness is
  decided by the official schema. A licensing consequence, not an oversight
- **The session layer is Kotlin-only** (coroutines). The codec and schema layers work from Java —
  measured by the `java-compat` module, see [docs/LAYERS.md](docs/LAYERS.md) §4
- **The consumer supplies the transport**, plus reconnection, backoff, and coroutine scope
- **No interoperability testing against a third-party implementation or real hardware.** Every test
  here runs against this project's own simulator
- Security profiles 2 and 3 (mTLS) are not implemented; OCPP 1.6J is not supported

<sub>`0.0.1` and `0.1.0` link to the commit that set the version rather than to a tag: both were
uploaded to Central without a git tag ever being created. Tagging starts at `v0.2.0`.</sub>

[Unreleased]: https://github.com/ZANNABI-LAB/swapve/compare/v0.5.6...HEAD
[0.5.6]: https://github.com/ZANNABI-LAB/swapve/compare/v0.5.5...v0.5.6
[0.5.5]: https://github.com/ZANNABI-LAB/swapve/compare/v0.5.4...v0.5.5
[0.5.4]: https://github.com/ZANNABI-LAB/swapve/compare/v0.5.3...v0.5.4
[0.5.3]: https://github.com/ZANNABI-LAB/swapve/compare/v0.5.2...v0.5.3
[0.5.2]: https://github.com/ZANNABI-LAB/swapve/compare/v0.5.1...v0.5.2
[0.5.1]: https://github.com/ZANNABI-LAB/swapve/compare/v0.5.0...v0.5.1
[0.5.0]: https://github.com/ZANNABI-LAB/swapve/compare/v0.4.1...v0.5.0
[0.4.1]: https://github.com/ZANNABI-LAB/swapve/compare/v0.4.0...v0.4.1
[0.4.0]: https://github.com/ZANNABI-LAB/swapve/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/ZANNABI-LAB/swapve/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/ZANNABI-LAB/swapve/compare/eb95179...v0.2.0
[0.1.0]: https://github.com/ZANNABI-LAB/swapve/commit/eb95179
[0.0.1]: https://github.com/ZANNABI-LAB/swapve/commit/e1d07c9
