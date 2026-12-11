#!/usr/bin/env bash
# End-to-end verification: AT emulator (TCP) <- socat PTY bridge <- ClientApp over the virtual serial port.
# The emulator log, the client log and the exported telemetry are kept in results/e2e/<UTC timestamp>/.
# The PTY link lives in /tmp so that no local directory path ends up in the recorded logs.

set -euo pipefail

PORT="${1:-2001}"
PROJECT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RUN_DIR="${PROJECT_ROOT}/results/e2e/$(date -u +%Y%m%dT%H%M%SZ)"
PTY_LINK="/tmp/ttyB-e2e-${PORT}"
EMULATOR_PID=""
BRIDGE_PID=""

main() {
    mkdir -p "${RUN_DIR}"
    build
    trap cleanup EXIT
    start_emulator
    start_bridge
    run_client
    echo "Results: ${RUN_DIR}"
}

build() {
    local classpath_file
    classpath_file="$(mktemp)"
    (cd "${PROJECT_ROOT}" && mvn -q compile dependency:build-classpath -Dmdep.includeScope=runtime -Dmdep.outputFile="${classpath_file}")
    CLASSPATH_VALUE="${PROJECT_ROOT}/target/classes:$(cat "${classpath_file}")"
    rm -f "${classpath_file}"
}

start_emulator() {
    # The console loop ends at EOF on stdin; the TCP listener thread keeps the emulator running.
    java -cp "${CLASSPATH_VALUE}" com.celer.emul.AT "${PORT}" < /dev/null > "${RUN_DIR}/emulator.log" 2>&1 &
    EMULATOR_PID=$!
    wait_for_tcp_port
}

start_bridge() {
    socat pty,raw,echo=0,link="${PTY_LINK}" tcp:127.0.0.1:"${PORT}" > "${RUN_DIR}/socat.log" 2>&1 &
    BRIDGE_PID=$!
    for _ in $(seq 1 50); do
        [ -e "${PTY_LINK}" ] && return 0
        sleep 0.1
    done
    echo "socat did not create ${PTY_LINK}" >&2
    exit 1
}

run_client() {
    (cd "${RUN_DIR}" && java -cp "${CLASSPATH_VALUE}" com.celer.client.ClientApp "${PTY_LINK}" telemetry.json | tee client.log)
}

wait_for_tcp_port() {
    for _ in $(seq 1 50); do
        if nc -z 127.0.0.1 "${PORT}" 2>/dev/null; then
            return 0
        fi
        sleep 0.1
    done
    echo "Emulator did not open TCP port ${PORT}" >&2
    exit 1
}

cleanup() {
    [ -n "${BRIDGE_PID}" ] && kill "${BRIDGE_PID}" 2>/dev/null || true
    pkill -f "com.celer.emul.AT ${PORT}" 2>/dev/null || true
    [ -n "${EMULATOR_PID}" ] && kill "${EMULATOR_PID}" 2>/dev/null || true
}

main "$@"
