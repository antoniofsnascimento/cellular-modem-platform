# ADR-001: Hardware-Free Physical Layer through a Pseudo-Terminal Bridge

* **Status**: Accepted
* **Date**: 2026-10-15
* **Author**: António Nascimento

---

## 1. Context

The application must interact with a GSM/3G/4G modem through AT commands without physical equipment (USB dongles or serial modules). A transport between the client and the emulated modem had to be chosen. Two options were considered:

1. **Direct TCP connection** from the client to the TCP interface of the emulator (`127.0.0.1:2001`).
2. **Virtual serial port**: `socat` creates a pseudo-terminal (`/tmp/ttyB`) whose bytes are forwarded to the TCP interface of the emulator.

## 2. Decision

The virtual serial port is adopted: `socat pty,raw,echo=0,link=/tmp/ttyB tcp:127.0.0.1:2001`. The client opens `/tmp/ttyB` with the jSerialComm library.

## 3. Consequences

### Positive
* The client uses a real serial-port library; connecting it to a physical modem only requires a different port name (for example `/dev/ttyUSB0`).
* The arrangement corresponds to the laboratory architecture *application → virtual port A → bridge → virtual port B → AT emulator*.
* Client and emulator run as separate processes and share no memory.

### Negative
* An auxiliary `socat` process must be running; it terminates when the client closes the port, so repeated runs need a loop or a script (`scripts/run_e2e.sh`).
