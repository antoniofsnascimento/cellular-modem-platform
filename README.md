# Cellular Modem AT Command Emulation Platform

This repository contains a hardware-free platform for the study of the interaction between an application and a GSM/3G/4G modem through AT commands (ITU-T V.250, 3GPP TS 27.007 and TS 27.005). An emulated modem, reached through a virtual serial port, reproduces the power-up and SIM lifecycle, network registration, text-mode SMS storage and transfer, USSD and unsolicited result codes, with configurable latencies. A Java client uses it to provide two higher-level services, SMS televoting and prepaid balance monitoring over USSD, with resilient transmission and structured telemetry.

---

## 1. Architecture

```
┌──────────────────────────────┐   serial (jSerialComm)    ┌────────┐   TCP 2001   ┌───────────────────────────────────┐
│ Client applications          │ ────────► /tmp/ttyB ────► │ socat  │ ───────────► │ AT emulator (com.celer.emul.AT)   │
│  • ClientApp  (CLI, scripted)│     pseudo-terminal       │ bridge │              │  • Hayes parser (CelerSMS)        │
│  • ModemGuiApp (Swing GUI)   │ ◄──────────────────────── │        │ ◄─────────── │  • 27.007/27.005 command handler  │
│  services: voting, USSD      │                           └────────┘              │  • state machine, SIM SMS storage │
└──────────────────────────────┘                                                   │  • latency table, server log      │
                                                                                   └───────────────────────────────────┘
```

The client uses a real serial-port library over a pseudo-terminal created by `socat`, which forwards the bytes to the TCP interface of the emulator. The client code is therefore the same as for a USB modem; only the port name changes. The design decisions are recorded in [docs/adr/](docs/adr/README.md) and the components are specified in [docs/architecture.md](docs/architecture.md).

| Component | Package / class | Role |
|---|---|---|
| Emulator entry point and Hayes parser | `com.celer.emul.AT` | TCP server and console loop; stateless Hayes and identification commands |
| Stateful command layer | `com.celer.emul.CellularCommandHandler` | SIM, registration, error reporting, SMS, USSD and test hooks |
| State machine | `com.celer.emul.ModemStateMachine` | BOOT → PIN_REQUIRED → REGISTRATION → IDLE |
| SIM message storage | `com.celer.emul.SmsStore` | Indexed storage with capacity and message status |
| Configuration | `com.celer.emul.EmulatorConfig`, `at-emulator.properties` | FSM timing, PIN, capacity, latency table |
| Serial driver | `com.celer.client.SerialModemDriver` | Command/response exchange, SMS prompt, deferred USSD answer |
| Services | `VotingService`, `UssdService` | Televoting (one vote per number) and balance with low-balance alert |
| Resilience | `RetryPolicy` | Exponential backoff with jitter |
| Observability | `TelemetryCollector` | Structured log and metrics exported to JSON |
| Applications | `ClientApp`, `ModemGuiApp` | Scripted end-to-end client and operator dashboard |

The emulator derives from the *AT Emulator* 1.0.2 by CelerSMS, distributed under the MIT licence, whose copyright notice is preserved in `AT.java`.

---

## 2. Functional Scope

| Area | Implemented behaviour |
|---|---|
| Basic commands | `AT`, `ATE0/ATE1` (echo), `AT+CMEE=0/1/2` (plain, numeric or verbose errors), `ATI`, `ATZ`, `AT&V`, S-registers |
| SIM and network | `AT+CPIN?/=`, `AT+CFUN`, `AT+CREG?`, `AT+CGREG?`, `AT+COPS?`, `AT+CSQ` |
| SMS (text mode) | `AT+CMGF`, `AT+CSCA`, `AT+CNMI`, `AT+CPMS`, `AT+CMGS` (prompt and Ctrl+Z), `AT+CMGW`, `AT+CMGL` (status filter), `AT+CMGR`, `AT+CMGD` (index and delete flags); statuses REC UNREAD, REC READ, STO UNSENT, STO SENT; indices 1..N |
| USSD | `AT+CUSD` with deferred network answer, unsupported-service error (`+CME ERROR: 515`) and no-answer scenario |
| Unsolicited result codes | `+CMTI` (stored message), `+CMT` (direct delivery), `+CUSD` (network answer) |
| State machine and latency | BOOT (2 s), PIN_REQUIRED, REGISTRATION (5 s), IDLE; per-command latency table |
| High-level services | SMS televoting driven by received messages; USSD balance monitor with low-balance alert |
| Extensions | Retransmission with exponential backoff and jitter; intermittent fault injection on `AT+CMGS` |
| Observability | Server log with tags (`RX`, `TX`, `FSM`, `LATENCY`, `STORE`, `URC`, `USSD`, `FAULT`); client telemetry in JSON with per-command metrics |
| Verification | 34 automated tests and a scripted end-to-end run |

The complete command set, responses, preconditions and error codes are specified in [docs/command-reference.md](docs/command-reference.md).

---

## 3. Repository Structure

```
cellular-modem-platform/
├── README.md
├── pom.xml
├── src/main/java/com/celer/emul/      # Emulator: AT, CellularCommandHandler, ModemStateMachine, SmsStore, EmulatorConfig
├── src/main/java/com/celer/client/    # Client: driver, parser, services, retry policy, telemetry, CLI and GUI
├── src/main/resources/at-emulator.properties   # FSM timing, PIN, capacity and latency table
├── src/test/java/                     # JUnit 5 tests (emulator and client)
├── scripts/run_e2e.sh                 # End-to-end run: emulator, socat bridge and ClientApp
├── results/e2e/<UTC timestamp>/       # Emulator log, client log and telemetry of each end-to-end run
└── docs/
    ├── architecture.md                # Components and behaviour
    ├── command-reference.md           # Command set, responses and errors
    ├── test-plan.md                   # Deterministic test plan and results
    ├── troubleshooting.md             # Operational issues and resolution
    └── adr/                           # Architecture Decision Records
```

---

## 4. Build and Execution

### 4.1 Requirements

JDK 21 or later, Apache Maven 3.9 or later and `socat` (macOS: `brew install socat`; Debian/Ubuntu: `apt install socat`). The reference environment was macOS on Apple Silicon with OpenJDK 27 and Maven 3.10.

### 4.2 Build and Automated Tests

```bash
mvn test
```

### 4.3 Manual Execution

1. Start the emulator on TCP port 2001:
   ```bash
   mvn -q compile dependency:build-classpath -Dmdep.includeScope=runtime -Dmdep.outputFile=cp.txt
   java -cp "target/classes:$(cat cp.txt)" com.celer.emul.AT 2001
   ```
2. Create the virtual serial port `/tmp/ttyB` connected to the emulator (the loop recreates the bridge after each client disconnects):
   ```bash
   while true; do socat pty,raw,echo=0,link=/tmp/ttyB tcp:127.0.0.1:2001; sleep 1; done
   ```
3. Run a client:
   ```bash
   java -cp "target/classes:$(cat cp.txt)" com.celer.client.ClientApp /tmp/ttyB telemetry.json
   java -cp "target/classes:$(cat cp.txt)" com.celer.client.ModemGuiApp /tmp/ttyB
   ```
   For interactive tests without the serial bridge, `nc 127.0.0.1 2001` connects directly to the emulator.

The emulator parameters are changed in `at-emulator.properties`, in a file given with `-Dat.config=<file>`, or with system properties of the same name (for example `-Dfsm.registration.ms=10000`).

### 4.4 End-to-End Verification

```bash
./scripts/run_e2e.sh [port]
```

The script builds the project, starts the emulator and the bridge, runs `ClientApp` and stores `emulator.log`, `client.log` and `telemetry.json` in `results/e2e/<UTC timestamp>/`.

---

## 5. Emulator Behaviour

| State | Entered | `AT+CPIN?` | `AT+CREG?` | `AT+CSQ` | SMS commands | `AT+CMGS`, `AT+CUSD` |
|---|---|---|---|---|---|---|
| BOOT | Power-on, `AT+CFUN=1,1` | `+CME ERROR: 14` | `0,0` | `99,99` | `+CMS ERROR: 314` | refused (SIM busy) |
| PIN_REQUIRED | 2 s after power-on | `+CPIN: SIM PIN` | `0,0` | `99,99` | `+CMS ERROR: 311` | refused (PIN required) |
| REGISTRATION | Correct `AT+CPIN` | `+CPIN: READY` | `0,2` | `99,99` | available | `+CMS ERROR: 331` / `+CME ERROR: 30` |
| IDLE | 5 s after the PIN | `+CPIN: READY` | `0,1` | `21,0` | available | available |

The modem is shared by all TCP sessions, as a physical device opened by several applications would be; error reporting (`AT+CMEE`), echo, message format and indication settings are kept per session.

| Command | Latency (ms) |
|---|---|
| Basic and configuration commands | 20–50 |
| `AT+CSQ` | 10 |
| `AT+CMGS` | 200–800 |
| `AT+CUSD` (until the network answer) | 500–3000 |
| `AT+CMGL` / `AT+CMGR` / `AT+CMGD` / `AT+CMGW` | 50–150 / 30–80 / 30–80 / 30–80 |

---

## 6. Verification Results

The automated tests cover the commands and transitions listed in [docs/test-plan.md](docs/test-plan.md); all 34 tests pass. The reference end-to-end run (`results/e2e/20261119T181654Z/`) executed 43 commands: the SIM was busy during the first second after power-on, the network registration completed 5 s after the PIN, the balance request answered 5.40 EUR, the unsupported code and the no-answer code produced the expected failure and timeout, four received messages produced two accepted votes and two rejections (duplicate number and invalid option), and an injected transmission failure was recovered on the second attempt.

---

## 7. Limitations

* URCs are delivered to the session that triggers them (`AT+INJECT`, `AT+CUSD`); `AT+CREG=1` changes the reported mode but does not emit spontaneous `+CREG` codes.
* Commands of the stateful layer must be sent one per line; concatenation with `;` is supported only by the original Hayes parser.
* PDU mode is accepted by the original parser for `AT+CMGS` without storage; delivery reports (`+CDS`), the PUK procedure and network-initiated USSD are not implemented.
* `AT+INJECT` and `AT+FAULT` are test commands of the emulator and do not exist in real modems.

---

## 8. Development Workflow

Features are developed on dedicated branches and integrated into `main` through merge commits; commit messages follow the Conventional Commits specification.

---

## 9. References

* ITU-T Recommendation V.250, *Serial asynchronous automatic dialling and control*.
* 3GPP TS 27.007, *AT command set for User Equipment (UE)*.
* 3GPP TS 27.005, *Use of Data Terminal Equipment – Data Circuit terminating Equipment (DTE-DCE) interface for Short Message Service (SMS) and Cell Broadcast Service (CBS)*.
* CelerSMS, *AT Emulator* 1.0.2 (MIT licence).
* jSerialComm: <https://fazecast.github.io/jSerialComm/>
* socat: <http://www.dest-unreach.org/socat/>
