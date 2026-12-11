# Test Plan

---

## 1. Approach

The plan is deterministic: every case states the input, the expected output and the conditions under which it is observed. It is executed at two levels.

1. **Automated tests** (JUnit 5, `mvn test`). The emulator tests open in-memory sessions on the same session loop used by TCP connections, with the latency scale set to 0 and shortened timers (boot 150 ms, registration 300 ms), so that the state transitions remain observable while each test completes in about a second. Every test starts from a powered-on modem with an empty SIM storage. The client tests use recorded responses and an injected sleep function.
2. **End-to-end run** (`scripts/run_e2e.sh`). The emulator with the reference timing and latency, the `socat` bridge and `ClientApp` over the virtual serial port; logs and telemetry are stored in `results/e2e/`.

Latency values in the table are those of the reference configuration (column "Latency"); the automated tests verify the configured ranges (C01) rather than the measured delays.

---

## 2. Test Cases

### 2.1 Basic Commands (B) and State Machine (S, N)

| ID | Input | Expected output | Notes / latency |
|---|---|---|---|
| B01 | `AT`; `ATI` | `OK`; `C102`, `OK` | 20–50 ms |
| B02 | `ATE1`, `AT`; `ATE0`, `AT` | Command echoed; not echoed | Session setting |
| B03 | `AT+CMEE=?`, `AT+CMEE?`, `AT+CPIN?` in BOOT with CMEE 1, 2, 0; `AT+CMEE=3` | `(0-2)`; `1`; `+CME ERROR: 14`, `+CME ERROR: SIM busy`, `ERROR`; `ERROR` | |
| S01 | `AT+CPIN?`, `AT+CPIN=0000`, `AT+CSQ`, `AT+CREG?`, `AT+COPS?` in BOOT | `+CME ERROR: 14`, `+CME ERROR: 14`, `+CSQ: 99,99`, `+CREG: 0,0`, `+CME ERROR: 14` | First 2 s after power-on |
| S02 | First `AT+CPIN?` after the boot time | `+CPIN: SIM PIN` | Current state on the first query |
| S03 | `AT+CPIN=1234`, `AT+CPIN?`, `AT+CPIN=0000`, `AT+CPIN?`, `AT+CPIN=0000` | `+CME ERROR: 16`, `SIM PIN`, `OK`, `READY`, `+CME ERROR: 3` | |
| S04 | `AT+CFUN=1,1` in IDLE with one stored message; `AT+CPIN?`; PIN; `AT+CMGL="ALL"` | `OK`; `+CME ERROR: 14`; message still listed | Restart keeps the SIM storage |
| N01 | After the PIN: `AT+CREG?`, `AT+COPS?`; after the registration time: `AT+CREG?`, `AT+CGREG?`, `AT+COPS?`, `AT+CSQ` | `0,2`, `+COPS: 0`; `0,1`, `0,1`, `0,0,"OpenTelecom",7`, `21,0` | Registration 5 s; `AT+CSQ` 10 ms |
| N02 | `AT+CREG=1`, `AT+CGREG=1`, queries, `AT+CREG=?` | `+CREG: 1,1`, `+CGREG: 1,1`, `(0-1)` | |
| C01 | Configuration lookup with scale 1; override `latency.CSQ=5,15` | CUSD 500–3000, CMGS 200–800, CSQ 10–10, default 20–50; CSQ 5–15 | Latency table is configurable |

### 2.2 SMS (M)

| ID | Input | Expected output | Notes / latency |
|---|---|---|---|
| M01 | `AT+CMGL` in BOOT; `AT+CSCA?` before the PIN; `AT+CSCA?` after the PIN; `AT+CMGS` while searching | `+CMS ERROR: 314`; `311`; `+CSCA: …`; `+CMS ERROR: 331` | Preconditions |
| M02 | `AT+CMGF?`, `AT+CMGF=?`, `AT+CNMI=?`, `AT+CNMI?` | `1`, `(0-1)`, `(0-2),(0-3),(0,2),(0-2),(0,1)`, `2,1,0,0,0` | |
| M03 | `AT+CSCA?`, `AT+CSCA="+351919999999",145`, `AT+CSCA?` | default address; `OK`; new address | |
| M04 | `AT+CMGS="+351912345678"`, text, Ctrl+Z; `AT+CMGL="STO SENT"` | `> `; `+CMGS: 1`; message with the full number | 200–800 ms |
| M05 | `AT+CMGS`, text, ESC; `AT+CMGS`, 161 characters, Ctrl+Z | `OK`, nothing stored; `+CMS ERROR: 305` | |
| M06 | `AT+INJECT` with a comma in the text; `AT+CMGR=1` twice; `AT+CMGR=9` | `+CMTI: "SM",1`; `REC UNREAD` then `REC READ`; `+CMS ERROR: 321` | 30–80 ms |
| M07 | Two received (one read), one sent; `AT+CMGL` with each filter and an invalid filter | Only matching messages; listed unread become read; `+CMS ERROR: 305` | 50–150 ms |
| M08 | `AT+CMGD=1` twice; `AT+CMGD=1,1`; `AT+CMGD=1,4` | `OK`, `+CMS ERROR: 321`; read messages deleted; storage empty | 30–80 ms |
| M09 | Capacity 3: four incoming messages; `AT+CPMS?`; delete index 2, new message | Indices 1–3, then `+CMS ERROR: 322`; `3,3`; new message at index 2 | Lowest free index |
| M10 | `AT+CNMI=2,2,…` + incoming; `AT+CNMI=2,0,…` + incoming | `+CMT` with the text, not stored; no indication, stored | |
| M11 | `AT+CMGW="+351912345678"`, text, Ctrl+Z | `+CMGW: 1`; listed as STO UNSENT | |
| M12 | `AT+FAULT=100,1`, `AT+CMGS`; `AT+FAULT=0`, `AT+CMGS` | `+CMS ERROR: 500`, not stored; `+CMGS: <mr>` | Fault injection extension |

### 2.3 USSD (U)

| ID | Input | Expected output | Notes / latency |
|---|---|---|---|
| U01 | `AT+CUSD=1,"*#100#",15` before the PIN; while searching | `+CME ERROR: 11`; `+CME ERROR: 30` | |
| U02 | `AT+CUSD=1,"*#100#",15` in IDLE | `OK`, then `+CUSD: 0,"Saldo: 5.40 EUR (Validade: 31/12/2026)",15` | 500–3000 ms until the answer |
| U03 | `AT+CUSD=1,"*#123#",15` | `+CME ERROR: 515` | Failure scenario |
| U04 | `AT+CUSD=1,"*#000#",15` | `OK`, no `+CUSD` | Timeout scenario |
| U05 | `AT+CUSD=2`, `AT+CUSD=0`, `AT+CUSD?`, `AT+CUSD=?`, request with n=0 | `OK`, `OK`, `+CUSD: 0`, `(0-2)`; `OK` without presented answer | |

### 2.4 Client (K)

| ID | Input | Expected output |
|---|---|---|
| K01 | Responses ending in `OK`, `+CME ERROR: 11`, `+CMS ERROR: 321`, empty | Success only for `OK`; error codes 11 and 321; `NO RESPONSE` |
| K02 | `+CMTI: "SM",7`; `+CMGR` response; `+CMS ERROR: 321` | Index 7; status, sender, timestamp and text; no message |
| K03 | Votes `opcao_a`, repeated number, `OPCAO_C` | Accepted; rejected (already voted); rejected (invalid option); tally 1/0 |
| K04 | Balance answer "1,95 EUR", `+CME ERROR: 515`, timeout | ANSWERED with 1.95 and low-balance alert; NOT_SUPPORTED; TIMEOUT |
| K05 | Two failures then success, backoff 500 ms, jitter ±100 ms | Three attempts; waits in [400, 600] and [900, 1100] ms |
| K06 | Permanent failure with two retries, no jitter; immediate success | Three attempts, waits 500 and 1000 ms, last failure returned; no wait |
| K07 | Four records exported with the pt-PT locale | Valid JSON; error rate 0.25; SMS sent 1, received 1; per-command metrics; escaped response with timestamp and port |

---

## 3. Results

| Level | Result | Evidence |
|---|---|---|
| Automated tests | 34 of 34 passed in three consecutive executions | `mvn test` (Surefire reports in `target/surefire-reports/`) |
| End-to-end run | 43 commands; all expected outcomes observed | `results/e2e/20261119T181654Z/` |

In the end-to-end run, 6 of the 43 commands ended in an error, all of them part of the scenario: three `AT+CPIN?` queries while the SIM was busy after power-on, the unsupported USSD code (`+CME ERROR: 515`), the USSD request without network answer (client timeout after 4 s) and one injected `AT+CMGS` failure, recovered on the second attempt.
