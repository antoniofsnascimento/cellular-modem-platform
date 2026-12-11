# ADR-009: Stateful Command Layer and Error Reporting

* **Status**: Accepted
* **Date**: 2026-11-19
* **Author**: António Nascimento

---

## 1. Context

The emulator derives from the CelerSMS AT Emulator, whose parser encodes each command as a packed integer and handles the stateless Hayes and identification commands. Extending that parser with the stateful 27.007/27.005 behaviour (state-dependent preconditions, message storage with status and capacity, USSD, error reporting) would make it difficult to read and to test, and parsing destination numbers as integers had caused overflow of long numbers.

Error reporting must also follow `AT+CMEE` (0: `ERROR`, 1: numeric code, 2: text) and use codes that identify the cause (SIM busy, PIN required, wrong PIN, no network, memory full).

## 2. Decision

* `CellularCommandHandler` receives every command line first and handles the stateful commands with string-based parsing; unhandled lines go to the original parser, which is kept unchanged for the Hayes basics.
* Device state (state machine, SIM storage, service centre address, fault injection) is shared; session settings (echo, `AT+CMEE`, `AT+CMGF`, `AT+CNMI`, reporting modes) are per connection and restored by `ATZ`.
* Preconditions and error codes: SIM commands during BOOT `+CME ERROR: 14`; wrong PIN 16; PIN when not required 3; SMS commands `+CMS ERROR: 314/311` before the SIM is ready; `AT+CMGS` `+CMS ERROR: 331` while not registered; USSD `+CME ERROR: 11/30`; storage full `+CMS ERROR: 322`; empty index 321.

## 3. Consequences

### Positive
* Each stateful command is implemented and tested in isolation; destination numbers are kept as text.
* Clients can distinguish the cause of each failure.

### Negative
* Commands of the stateful layer must be sent one per line; concatenation with `;` remains available only for the original parser.
