#!/usr/bin/env bash
# swapve 의 스테이션 시뮬레이터를 monta-app/library-ocpp 로 만든 CSMS 에 붙여 세 경로를 돌린다.
#
#   S01  스테이션 개시 교환
#   S02  CSMS 개시 교환 — 상대가 RequestBatterySwap 을 보내고 시뮬레이터가 그 requestId 를 승계한다
#   F6   교환 도중 끊김 → 재접속 → 같은 messageId 로 재전송
#
# 판정은 시뮬레이터의 종료 코드와, 상대 CSMS 가 실제로 처리한 요청 목록(GET /observed)으로 한다.
#
#   JAVA25_HOME=<JDK 25> interop/monta/run.sh        # 저장소 루트에서. JAVA_HOME 은 JDK 17
set -euo pipefail

cd "$(dirname "$0")/../.."
: "${JAVA25_HOME:?JAVA25_HOME must point at a JDK 25 — the monta artifacts are Java 25 bytecode}"

PORT=9100
CSMS_BIN=interop/monta/build/install/swapve-interop-monta/bin/swapve-interop-monta
SIM_BIN=station-sim/build/install/station-sim/bin/station-sim
LOG_DIR=interop/monta/build/runs
mkdir -p "$LOG_DIR"

./gradlew -q :station-sim:installDist
# JAVA25_HOME 을 툴체인으로 알려 준다. 모르면 foojay 가 JDK 25 를 내려받는다.
./gradlew -q -p interop/monta installDist -Porg.gradle.java.installations.paths="$JAVA25_HOME"

csms_pid=""
stop_csms() {
  if [[ -n "$csms_pid" ]]; then kill "$csms_pid" 2>/dev/null || true; wait "$csms_pid" 2>/dev/null || true; csms_pid=""; fi
}
trap stop_csms EXIT

start_csms() { # $1 = 실행 이름, 나머지는 CSMS 인자
  local name=$1; shift
  JAVA_HOME="$JAVA25_HOME" "$CSMS_BIN" --port "$PORT" "$@" > "$LOG_DIR/$name-csms.log" 2>&1 &
  csms_pid=$!
  for _ in $(seq 1 60); do
    curl -sf -o /dev/null "http://localhost:$PORT/observed" && return 0
    sleep 1
  done
  echo "monta CSMS did not start — see $LOG_DIR/$name-csms.log" >&2
  return 1
}

failures=0
expect() { # $1 = 실행 이름, $2 = observed 에 있어야 할 줄(정규식)
  if grep -Eq "$2" "$LOG_DIR/$1-observed.txt"; then
    echo "  ok    $2"
  else
    echo "  FAIL  $2"
    failures=$((failures + 1))
  fi
}

run() { # $1 = 실행 이름, 나머지는 시뮬레이터 인자
  local name=$1; shift
  echo "== $name"
  if "$SIM_BIN" --csms-url "ws://localhost:$PORT/ocpp" --station-id CS001 "$@" > "$LOG_DIR/$name-sim.log" 2>&1; then
    echo "  ok    station-sim exited 0"
  else
    echo "  FAIL  station-sim exited $? — see $LOG_DIR/$name-sim.log"
    failures=$((failures + 1))
  fi
  curl -sf "http://localhost:$PORT/observed" > "$LOG_DIR/$name-observed.txt"
}

start_csms s01
run s01
expect s01 "BatterySwap BatteryIn requestId=1001"
expect s01 "BatterySwap BatteryOut requestId=1001"
stop_csms

start_csms s02 --remote-swap 7777
run s02 --remote-start
expect s02 "RequestBatterySwap sent requestId=7777 -> Accepted"
expect s02 "BatterySwap BatteryIn requestId=7777"
expect s02 "BatterySwap BatteryOut requestId=7777"
stop_csms

start_csms f6
run f6 --fault-f6
# F6 는 출고 직전에 끊고 입고를 다시 보낸 뒤 끝난다. 재전송에 답이 왔는지는 시뮬레이터가 판정한다(종료 코드).
expect f6 "BatterySwap BatteryIn requestId=1001"
# 같은 messageId 의 재전송을 상대가 다시 처리했는지는 판정이 아니라 관찰이다.
echo "  note  BatteryIn handled $(grep -c 'BatterySwap BatteryIn' "$LOG_DIR/f6-observed.txt") time(s) by the peer"
stop_csms

if (( failures > 0 )); then
  echo "$failures check(s) failed — logs in $LOG_DIR"
  exit 1
fi
echo "all checks passed — logs in $LOG_DIR"
