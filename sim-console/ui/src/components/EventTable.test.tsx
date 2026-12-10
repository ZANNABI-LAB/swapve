import { fireEvent, render, screen, within } from "@testing-library/react"
import { describe, expect, it, vi } from "vitest"
import { EventTable } from "./EventTable"
import type { Station } from "../types"

function station(over: Partial<Station> = {}): Station {
  return {
    stationId: "CS001",
    csmsUrl: "ws://localhost:8080/ocpp",
    connectUrl: "ws://localhost:8080/ocpp/CS001",
    connected: true,
    swapOrder: "In-Out",
    idToken: "RFID-0001",
    idTokenType: "ISO14443",
    progress: "ATTACHED",
    fault: null,
    note: null,
    error: null,
    requestId: null,
    messageCount: 0,
    subprotocol: "ocpp2.1",
    lastTransmitFailure: null,
    lastCallTimeout: null,
    slots: [],
    events: [],
    ...over,
  }
}

describe("EventTable", () => {
  it("renders empty state when there are no events", () => {
    render(<EventTable station={station({ events: [] })} open={true} onToggle={vi.fn()} />)

    expect(screen.getByText("0 frames exchanged (newest first)")).toBeInTheDocument()
    expect(screen.getByText("No frames have been exchanged yet.")).toBeInTheDocument()
    expect(screen.queryByRole("table")).not.toBeInTheDocument()
  })

  it("treats missing events array as empty", () => {
    render(<EventTable station={station({ events: undefined })} open={true} onToggle={vi.fn()} />)

    expect(screen.getByText("0 frames exchanged (newest first)")).toBeInTheDocument()
    expect(screen.getByText("No frames have been exchanged yet.")).toBeInTheDocument()
  })

  it("renders one row per event preserving the exact order given by station.events", () => {
    const events = [
      { seq: 10, direction: "INBOUND", action: "Heartbeat", occurredAt: "2026-09-02T00:00:01Z" },
      { seq: 25, direction: "OUTBOUND", action: "BatterySwap", occurredAt: "2026-09-02T00:00:05Z" },
      { seq: 3, direction: "INBOUND", action: "BootNotification", occurredAt: "2026-09-02T00:00:03Z" },
    ]
    render(<EventTable station={station({ events })} open={true} onToggle={vi.fn()} />)

    expect(screen.getByText("3 frames exchanged (newest first)")).toBeInTheDocument()

    const table = screen.getByRole("table")
    const rows = within(table).getAllByRole("row")
    // 1行目はヘッダー、2〜4行目がイベント
    expect(rows).toHaveLength(4)

    expect(within(rows[1]).getAllByRole("cell").map(c => c.textContent)).toEqual([
      "10",
      "received",
      "Heartbeat",
      "2026-09-02T00:00:01Z",
    ])
    expect(within(rows[2]).getAllByRole("cell").map(c => c.textContent)).toEqual([
      "25",
      "sent",
      "BatterySwap",
      "2026-09-02T00:00:05Z",
    ])
    expect(within(rows[3]).getAllByRole("cell").map(c => c.textContent)).toEqual([
      "3",
      "received",
      "BootNotification",
      "2026-09-02T00:00:03Z",
    ])
  })

  it("calls onToggle with the new open state when <details> is toggled", () => {
    const onToggle = vi.fn()
    const { container } = render(
      <EventTable station={station({ events: [] })} open={false} onToggle={onToggle} />,
    )

    const details = container.querySelector("details")!
    details.open = true
    fireEvent(details, new Event("toggle"))

    expect(onToggle).toHaveBeenCalledTimes(1)
    expect(onToggle).toHaveBeenCalledWith(true)
  })
})