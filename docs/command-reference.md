# Command Reference

Responses are shown without the surrounding `\r\n`. "SIM ready" means state REGISTRATION or IDLE; "registered" means IDLE. `+CME ERROR` codes are formatted according to `AT+CMEE` (0: `ERROR`, 1: numeric, 2: text); `+CMS ERROR` codes are always numeric.

---

## 1. Basic Commands

| Command | Response | Notes |
|---|---|---|
| `AT` | `OK` | |
| `ATE0` / `ATE1` | `OK` | Echo of the command line in TCP sessions (default E1) |
| `AT+CMEE=<n>` / `?` / `=?` | `OK` / `+CMEE: <n>` / `+CMEE: (0-2)` | |
| `ATI`, `ATI3`, `ATI4`, `ATI5` | `C102`, `CelerSMS`, `CelerSMS AT Emulator`, `1.0.2` | Original parser |
| `AT+CGMI`, `AT+CGMM`, `AT+CGMR`, `AT+CGSN`, `AT+CIMI`, `AT+CCID` | Identification values | Original parser |
| `ATZ` | `OK` | Restores session defaults (echo, `AT+CMEE=0`, text mode, `+CMTI` indications) |
| `ATV`, `ATQ`, `ATX`, `ATS<n>`, `AT&V` | As V.250 | Original parser |

---

## 2. SIM, Power and Network

| Command | Response | Errors |
|---|---|---|
| `AT+CPIN?` | `+CPIN: SIM PIN` / `+CPIN: READY` | BOOT: `+CME ERROR: 14` |
| `AT+CPIN=<pin>` | `OK` | BOOT: 14; wrong PIN: 16; SIM already unlocked: 3 |
| `AT+CFUN=1,1` | `OK` | Restart to BOOT; SIM storage kept |
| `AT+CFUN?` / `AT+CFUN=1` | `+CFUN: 1` / `OK` | |
| `AT+CREG?` / `AT+CGREG?` | `+CREG: <n>,<stat>` / `+CGREG: <n>,<stat>` | `<stat>`: 0 not registered, 2 searching, 1 registered |
| `AT+CREG=<n>` / `AT+CGREG=<n>` | `OK` | `<n>` 0–1 |
| `AT+COPS?` | `+COPS: 0,0,"OpenTelecom",7` (IDLE), `+COPS: 0` otherwise | BOOT: 14 |
| `AT+CSQ` | `+CSQ: 21,0` (IDLE), `+CSQ: 99,99` otherwise | |

---

## 3. SMS (Text Mode)

| Command | Response | Preconditions and errors |
|---|---|---|
| `AT+CMGF=<0/1>` / `?` / `=?` | `OK` / `+CMGF: <mode>` / `+CMGF: (0-1)` | |
| `AT+CSCA?` | `+CSCA: "<address>",145` | SIM ready (314 / 311) |
| `AT+CSCA="<address>"[,<type>]` | `OK` | Invalid address: `+CMS ERROR: 304` |
| `AT+CNMI=<mode>,<mt>,<bm>,<ds>,<bfr>` / `?` / `=?` | `OK` / `+CNMI: …` / `+CNMI: (0-2),(0-3),(0,2),(0-2),(0,1)` | `<mt>` 0 store, 1 store and `+CMTI`, 2–3 `+CMT` |
| `AT+CPMS?` | `+CPMS: "SM",<used>,<total>,…` | SIM ready |
| `AT+CMGS="<da>"` → `> ` → text, Ctrl+Z | `+CMGS: <mr>` | Registered (331); invalid address or more than 160 characters: 305; ESC cancels (`OK`); injected fault: 500 |
| `AT+CMGW["<da>"]` → `> ` → text, Ctrl+Z | `+CMGW: <index>` | SIM ready; storage full: 322 |
| `AT+CMGL[="<stat>"]` | `+CMGL: <index>,"<stat>","<address>",,"<scts>"` and text, per message | `<stat>`: REC UNREAD (default), REC READ, STO UNSENT, STO SENT, ALL (or 0–4); invalid: 305 |
| `AT+CMGR=<index>` | `+CMGR: "<stat>","<address>",,"<scts>"` and text | Empty index: 321 |
| `AT+CMGD=<index>[,<delflag>]` | `OK` | `<delflag>` 0 index, 1 read, 2 read and sent, 3 read, sent and unsent, 4 all; empty index with flag 0: 321 |

---

## 4. USSD

| Command | Response | Errors |
|---|---|---|
| `AT+CUSD=1,"*#100#",15` | `OK`, then `+CUSD: 0,"Saldo: 5.40 EUR (Validade: 31/12/2026)",15` after 500–3000 ms | BOOT 14, PIN 11, not registered 30 |
| `AT+CUSD=1,"*#000#",15` | `OK`, no network answer | |
| `AT+CUSD=1,"<other code>",15` | | `+CME ERROR: 515` |
| `AT+CUSD=0` / `AT+CUSD=2` | `OK` | 0 disables the presentation of the answer; 2 cancels the session |
| `AT+CUSD?` / `AT+CUSD=?` | `+CUSD: <n>` / `+CUSD: (0-2)` | |

---

## 5. Test Commands of the Emulator

| Command | Effect |
|---|---|
| `AT+INJECT="<sender>","<text>"` | Simulates the reception of an SMS (registered state required), handled according to `AT+CNMI` `<mt>`; storage full: `+CMS ERROR: 322` |
| `AT+FAULT=<p>[,<seed>]` / `AT+FAULT?` | `AT+CMGS` fails with `+CMS ERROR: 500` with probability `p` % (optional seed for reproducible sequences) |

---

## 6. Error Codes

| Code | Meaning | Used for |
|---|---|---|
| `+CME ERROR: 3` | Operation not allowed | PIN when the SIM is already unlocked; invalid USSD request |
| `+CME ERROR: 11` | SIM PIN required | USSD before the PIN |
| `+CME ERROR: 14` | SIM busy | SIM and operator commands during BOOT |
| `+CME ERROR: 16` | Incorrect password | Wrong PIN |
| `+CME ERROR: 30` | No network service | USSD while searching |
| `+CME ERROR: 515` | USSD not supported (code table of the laboratory protocol) | Unsupported USSD service code |
| `+CMS ERROR: 302` | Operation not allowed | `AT+CPMS` with a storage other than "SM" |
| `+CMS ERROR: 304 / 305` | Invalid parameter (PDU / text mode) | Invalid address, status filter or message length |
| `+CMS ERROR: 311 / 314` | SIM PIN required / SIM busy | SMS commands before the PIN / during BOOT |
| `+CMS ERROR: 321` | Invalid memory index | `AT+CMGR`, `AT+CMGD` on an empty index |
| `+CMS ERROR: 322` | Memory full | Incoming message or `AT+CMGW` with no free slot |
| `+CMS ERROR: 331` | No network service | `AT+CMGS`, `AT+INJECT` while not registered |
| `+CMS ERROR: 500` | Unknown error | Fault injected on `AT+CMGS` |

---

## 7. Latency Table

| Key (`latency.<key>`) | Commands | Range (ms) |
|---|---|---|
| `default` | Basic, SIM, network and configuration commands | 20–50 |
| `CSQ` | `AT+CSQ` | 10 |
| `CMGS` | `AT+CMGS` (after the text) | 200–800 |
| `CUSD` | `AT+CUSD` (between `OK` and the answer) | 500–3000 |
| `CMGL` | `AT+CMGL` | 50–150 |
| `CMGR`, `CMGD`, `CMGW` | `AT+CMGR`, `AT+CMGD`, `AT+CMGW` | 30–80 |

The test commands have no latency. `latency.scale` multiplies every range (0 disables latency).
