# Interop: swapve station simulator × monta library-ocpp

A minimal CSMS built on [monta-app/library-ocpp](https://github.com/monta-app/library-ocpp)
(Kotlin, OCPP 2.1 `v21` module, `v4.0.0` from JitPack), and a script that points swapve's station
simulator at it. The point is an outside referee: the verdict comes from what **monta's own
handlers** received, not from swapve's log.

| Run | What it checks |
|---|---|
| **S01** station-initiated swap | The peer's `BatterySwap` handler receives `BatteryIn` and `BatteryOut` under the station's `requestId` |
| **S02** CSMS-initiated swap | The peer sends `RequestBatterySwap`, the simulator accepts it and adopts the peer's `requestId` for both `BatterySwap` events |
| **F6** drop and retransmit | After a disconnect just before `BatteryOut`, the resent `BatteryIn` (same `messageId`) is answered |

## Run it

The monta artifacts are Java 25 bytecode, so this is a separate build — it is not part of the main
build, which targets JDK 17. From the repository root, with `JAVA_HOME` on JDK 17:

```bash
JAVA25_HOME=/path/to/jdk-25 interop/monta/run.sh
```

Logs, the peer's frames and what it observed are written to `interop/monta/build/runs/`. CI runs the
same script in [`.github/workflows/interop.yml`](../../.github/workflows/interop.yml) on pull requests
that touch the simulator or `ocpp-core`, and weekly.

To drive it by hand, start the CSMS and run the simulator against `ws://localhost:9100/ocpp`:

```bash
../../gradlew -p interop/monta run --args="--port 9100"                    # add --remote-swap 7777 for S02
./gradlew :station-sim:run --args="--csms-url ws://localhost:9100/ocpp"   # add --remote-start for S02
curl localhost:9100/observed
```

## What it found

Both are about the peer and are recorded as observations in
[docs/CONFORMANCE.md](../../docs/CONFORMANCE.md):

- Timestamps are written with the pattern `...ss.SSSX`, which gives `+09` instead of `+09:00` outside
  UTC — not RFC 3339, and rejected by the simulator's schema check. This CSMS therefore passes the
  library UTC times.
- A retransmitted `BatterySwap` with the same `messageId` runs the handler a second time.
