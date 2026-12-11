# Architecture and Behaviour

---

## 1. Laboratory Topology

The platform follows the hardware-free laboratory architecture *application → virtual port A → bridge → virtual port B → AT emulator*. The emulator exposes a TCP interface; `socat` creates a pseudo-terminal (`/tmp/ttyB`) and forwards its bytes to that interface. The client opens the pseudo-terminal with a serial-port library exactly as it would open a USB modem ([ADR-001](adr/0001-hardware-free-layer1-emulation-via-pty.md)).

```
ClientApp / ModemGuiApp ──jSerialComm──► /tmp/ttyB (PTY) ──socat──► 127.0.0.1:2001 ──► AT emulator
```

---

## 2. Emulator (DCE)

### 2.1 Structure

| Element | Responsibility |
|---|---|
| `AT` | Process entry point. Starts the TCP listener (worker pool, 60 s inactivity timeout) and a console loop on the standard input. Each session runs `doLoop`, which reads command lines, writes the server log and passes every line to `CellularCommandHandler`; lines it does not handle are processed by the original CelerSMS parser (Hayes basics, S-registers, identification, GPRS attach, PDU-mode `AT+CMGS`). |
| `CellularCommandHandler` | Stateful 27.007/27.005 commands: echo, `AT+CMEE`, SIM and power, registration, signal and operator, SMS configuration, storage and transfer, USSD, and the test commands `AT+INJECT` and `AT+FAULT`. Formats `+CME ERROR` according to `AT+CMEE` and applies the latency table ([ADR-009](adr/0009-stateful-command-layer-and-error-reporting.md)). |
| `ModemStateMachine` | Power-up, SIM and registration lifecycle; time-driven transitions evaluated whenever the state is read. |
| `SmsStore` | SIM storage "SM": fixed capacity, lowest free index, message status. |
| `EmulatorConfig` | Parameters from `at-emulator.properties`, an optional external file and system properties. |

The modem state, the SIM storage and the service centre address belong to the device and are shared by all sessions. Echo, `AT+CMEE`, `AT+CMGF`, `AT+CNMI` and the registration/USSD reporting modes are session settings.

### 2.2 State Machine

```
           fsm.boot.ms (2 s)                 AT+CPIN=<PIN>               fsm.registration.ms (5 s)
  BOOT ─────────────────────► PIN_REQUIRED ─────────────────► REGISTRATION ─────────────────────────► IDLE
   ▲                                                                                                    │
   └──────────────────────────────────────── AT+CFUN=1,1 ───────────────────────────────────────────────┘
```

| State | Meaning | Behaviour |
|---|---|---|
| BOOT | Baseband start-up | SIM busy (`+CME ERROR: 14`, `+CMS ERROR: 314`); no signal (`+CSQ: 99,99`) |
| PIN_REQUIRED | SIM locked | `+CPIN: SIM PIN`; wrong PIN `+CME ERROR: 16`; SMS commands `+CMS ERROR: 311` |
| REGISTRATION | SIM ready, searching | `+CREG: 0,2`; storage commands available; `AT+CMGS` `+CMS ERROR: 331`; USSD `+CME ERROR: 30` |
| IDLE | Registered on the home network | `+CREG: 0,1`, `+COPS: 0,0,"OpenTelecom",7`, `+CSQ: 21,0`; all services available |

A restart keeps the SIM storage, since messages are held on the SIM card.

### 2.3 SMS Storage and Notification

* Capacity `sms.capacity` (20 by default). A new message takes the lowest free index; when no slot is free, an incoming message is rejected (`+CMS ERROR: 322`) and a sent message is transmitted without being stored.
* `AT+CMGR` and `AT+CMGL` report the status before the read and then change REC UNREAD to REC READ (TS 27.005).
* `AT+CNMI` `<mt>`: 0 stores without indication, 1 stores and emits `+CMTI: "SM",<index>`, 2 and 3 deliver `+CMT` without storing.

### 2.4 USSD

`AT+CUSD=1,"<code>",15` answers `OK` and, after the USSD latency, delivers the network answer as an unsolicited `+CUSD` ([ADR-010](adr/0010-ussd-deferred-answer-and-failure-scenarios.md)):

| Code | Network behaviour |
|---|---|
| `*#100#` | `+CUSD: 0,"Saldo: 5.40 EUR (Validade: 31/12/2026)",15` |
| `*#000#` | No answer (timeout scenario, handled by the client) |
| Other valid codes | `+CME ERROR: 515` (service not supported) |

### 2.5 Server Log

Each line is written as `[HH:mm:ss.SSS] [TAG] message`, with the tags `RX` (command and current state), `TX` (response), `FSM`, `LATENCY`, `STORE`, `URC`, `USSD` and `FAULT`.

---

## 3. Client (DTE)

| Element | Responsibility |
|---|---|
| `SerialModemDriver` | Opens the port (115200 8N1, semi-blocking reads with 100 ms timeout); reads line by line until a final result code (`OK`, `ERROR`, `+CME ERROR`, `+CMS ERROR`, `NO CARRIER`) or a per-command deadline; SMS submission with the `> ` prompt and Ctrl+Z; USSD request with wait for the deferred `+CUSD` ([ADR-002](adr/0002-serial-modem-driver-io-mode.md)). |
| `CommandResult` | Command, response, final result code, latency and timestamp; success only for `OK`. |
| `SmsParser` | `+CMTI` index and `AT+CMGR` message (status, sender, timestamp, text). |
| `VotingService` | Televoting: valid options, case-insensitive, one vote per sender ([ADR-005](adr/0005-decoupling-vas-business-logic-from-modem-driver.md)). |
| `UssdService` | Interpretation of the USSD outcome (answer, unsupported, timeout, failure), balance extraction and low-balance alert. |
| `RetryPolicy` | Exponential backoff with jitter ([ADR-006](adr/0006-exponential-backoff-retry-policy.md)). |
| `TelemetryCollector` | Log of every exchange and derived metrics, exported to JSON ([ADR-007](adr/0007-structured-telemetry-and-metric-export.md)). |
| `ClientApp` | Scripted scenario covering every functional area. |
| `ModemGuiApp` | Swing dashboard: status indicators, AT console, SMS, voting and USSD actions ([ADR-008](adr/0008-operator-gui-dashboard-diagnostics.md)). |

### 3.1 Televoting Flow

```
AT+INJECT (test: incoming SMS) ─► +CMTI: "SM",<i> ─► AT+CMGR=<i> ─► SmsParser ─► VotingService ─► AT+CMGD=<i>
                                                                                      │
                                                    confirmation SMS ◄── RetryPolicy ◄┘
```

The message is deleted from the SIM as soon as it has been processed, so that the storage does not fill up ([ADR-004](adr/0004-sim-memory-lifecycle-management.md)).

### 3.2 ClientApp Scenario

1. Basic commands: `ATE0`, `AT+CMEE=1`, `AT`, `ATI`.
2. SIM and registration: `AT+CPIN?` repeated while the SIM is busy, `AT+CPIN=0000`, `AT+CREG?` polled until registered, `AT+COPS?`, `AT+CSQ`, `AT+CGREG?`.
3. SMS configuration: `AT+CMGF=1`, `AT+CSCA?`, `AT+CNMI=2,1,0,0,0`, `AT+CPMS?`.
4. USSD: balance (`*#100#`), unsupported code (`*#123#`), no answer (`*#000#`, 4 s timeout).
5. Televoting: four received messages (two valid votes, one duplicate, one invalid option), followed by `AT+CMGL="ALL"`.
6. Confirmations: `AT+FAULT=50,7`, two confirmation SMS through the retry policy, `AT+FAULT=0`.
7. Telemetry summary and JSON export.
