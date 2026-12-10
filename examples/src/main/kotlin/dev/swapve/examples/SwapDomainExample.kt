package dev.swapve.examples

import dev.swapve.swap.BatteryData
import dev.swapve.swap.IdToken
import dev.swapve.swap.SlotId
import dev.swapve.swap.StationId
import dev.swapve.swap.SwapEvent
import dev.swapve.swap.SwapKey
import dev.swapve.swap.SwapRequestId
import dev.swapve.swap.SwapStateMachine
import dev.swapve.swap.SwapTransaction
import dev.swapve.swap.SwapTransition
import java.time.Instant

/**
 * `swap-domain`: the battery swap state machine, with no I/O and no dependencies.
 *
 * You turn OCPP messages into [SwapEvent]s; the machine tells you what state the swap is in,
 * and says so — rather than throwing — when an event does not fit. Kotlin only: the
 * identifiers are value classes, which Java sees under mangled names.
 */
fun main() {
    val key = SwapKey(StationId("CS001"), SwapRequestId(42))
    val token = IdToken("049A1B2C3D", "ISO14443")
    val t0 = Instant.parse("2026-08-14T09:00:00Z")

    val depleted = listOf(BatteryData(SlotId(0), "1234", soC = 23.0, soH = 85.0))
    val charged = listOf(BatteryData(SlotId(2), "4321", soC = 80.0, soH = 95.0))

    // Rebuilding a swap from its events is a fold — the same thing a CSMS does after a restart.
    val state = SwapStateMachine.replay(
        SwapTransaction.Idle,
        listOf(
            SwapEvent.Authorized(key, token, t0),
            SwapEvent.BatteryIn(key, token, depleted, t0.plusSeconds(10)),
            SwapEvent.BatteryOut(key, token, charged, t0.plusSeconds(40)),
        ),
    )
    check(state is SwapTransaction.Completed) { "expected Completed, got $state" }
    println("swap ${key} -> Completed, ${state.batteryCount} battery")

    // One step at a time, the answer is a value too. A battery coming out of an idle station is
    // not an exception; it is a transition you can log, alert on, or ignore.
    val stray = SwapStateMachine.transition(
        SwapTransaction.Idle,
        SwapEvent.BatteryOut(key, token, charged, t0),
    )
    check(stray !is SwapTransition.Advanced) { "a stray BatteryOut must not advance: $stray" }
    println("BatteryOut while Idle -> ${stray::class.simpleName}")
    println("SwapDomainExample OK")
}
