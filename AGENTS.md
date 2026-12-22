# AGENTS.md

Instructions for coding agents working **in this repository**. If you are writing code that *uses*
the published library, read [llms.txt](llms.txt) instead.

## What this is

OCPP 2.1 Battery Swap (Block S) for the JVM, in Kotlin. Two modules are published to Maven Central
(`ocpp-core`, `swap-domain`); the rest are a reference CSMS, a station simulator and test tooling.
Module map and dependency direction: README § Layout and [docs/LAYERS.md](docs/LAYERS.md).

## Build and verify

JDK 17 (the toolchain is pinned to 17). Use the wrapper: `./gradlew` (`gradlew.bat` on Windows).

Run the gates CI runs before you call a change done. Each answers a different question — a green
L1 says nothing about L2.

```
./gradlew --no-build-cache :csms:cleanTest build     # L1 unit + every check* task + examples
./gradlew --no-build-cache conformanceTest           # L2 official cases TC_S_102/103/104, F1–F6
./gradlew --no-build-cache auditTest                 # L3 20 stations + invariant audit
```

`--no-build-cache` is required: the build cache restores test results, and a gate that did not run
the tests is green and has checked nothing. CI also runs L4–L6, which are subsets of `:csms:test`,
and repeats the L1–L3 tests on Java 25 with `-PtestJava=25`
([.github/workflows/ci.yml](.github/workflows/ci.yml)).

`interop/monta/run.sh` runs the simulator against a CSMS built on another author's library (JDK 25,
see [interop/monta](interop/monta/README.md)). It is not a gate: a red run there can be the peer's
fault. Run it when you change `station-sim` or `ocpp-core`; CI also runs it as the Interop workflow
([interop.yml](.github/workflows/interop.yml)) on such pull requests and weekly.

## Checks that fail the build

These are `check*` tasks wired into `build`. When one fails, fix the cause; do not loosen the check.

| Check | Fails when |
|---|---|
| `ocpp-core:checkNoFrameworkImports` | `ocpp-core` main code imports Spring, Netty, servlet or WebSocket/HTTP APIs, or reads the clock directly (inject a `Clock`) |
| `swap-domain:checkNoExternalDependencies` | `swap-domain` gains a dependency outside its allowlist |
| `station-sim` / `sim-console:checkNoForbiddenDependencies` | a dependency outside the allowlist appears on the compile classpath |
| `mcp-server:checkStdoutAndDependencies` | `mcp-server` main code writes to stdout (it is the MCP protocol channel) or the module depends on `csms` |
| `csms:checkNoExternalAssets` | an HTML page in `csms` links any external URL — it must load without a network |
| `java-compat:checkNoKotlinSources` | a Kotlin file lands in the Java interop module |
| `checkReadmeTranslationsInSync` | `README.md` and `README.ko.md` differ in section count, Maven coordinates or link targets |
| `checkLlmsTxt` | `llms.txt` has a stale version, a dead repo link, or misses a file in `docs/` |
| `checkLlmsFull` | `llms-full.txt` is not what `./gradlew generateLlmsFull` produces |
| `examples:runExamples` | an example under `examples/` no longer compiles or runs |

## Rules

- **Dependencies flow one way**: `(sim-console, mcp-server) → station-sim → (ocpp-core, swap-domain)`. `csms` is
  not in that chain and must never gain a dependency that lets it drive a station.
- **No message DTO classes.** Payloads are Jackson 3 `JsonNode`, validated against the 181 official
  schemas in `ocpp-core`. Do not generate classes from the schemas.
- **Kotlin floor 2.2.** Published modules compile at language and API level 2.2 with
  `kotlin-stdlib` 2.2.20; do not raise it, or use newer stdlib API, without deciding a new floor.
- **Jackson 3 (`tools.jackson`)**, pinned to the line Spring Boot manages. In Kotlin, iterate an
  array node with `node.values().map { }` — `node.map { }` calls Jackson 3's `JsonNode.map(Function)`
  on the node itself and often still compiles.
- **Both READMEs change together.** `README.md` (English) and `README.ko.md` (Korean) are full
  translations; `docs/` is English only.
- **After editing the README, `docs/`, `llms.txt` or `examples/`, run `./gradlew generateLlmsFull`**
  and commit the regenerated `llms-full.txt`.
- **A change a library user can see goes under `## [Unreleased]` in [CHANGELOG.md](CHANGELOG.md)**,
  with migration notes when it breaks callers.
- Code comments, KDoc and commit messages are written in **Korean**, in full sentences that explain
  why. Follow the style of the surrounding code; keep changes small.

## Releases

Tagging `v<version>` on `main` runs [release.yml](.github/workflows/release.yml), which uploads to
Maven Central (in practice on every tag: the version bump counts as a change to the published jars) and
attaches the `swapve-*.zip` bundles to the GitHub Release; a maintainer then presses Publish in the
Central Portal. Uploaded versions cannot be
deleted. Procedure and rehearsal: [docs/PUBLISHING.md](docs/PUBLISHING.md). Do not tag, publish or
touch credentials unless a maintainer asks.
