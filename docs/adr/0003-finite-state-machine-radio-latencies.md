# ADR-003: Modem State Machine and Configurable Latency Table

* **Status**: Accepted
* **Date**: 2026-10-20
* **Author**: António Nascimento

---

## 1. Context

An emulator that answers every command immediately with `OK` hides the behaviour a client must handle: the baseband start-up after power-on, the SIM PIN, the network search and the different response times of local commands, SMS submission and USSD.

## 2. Decision

`ModemStateMachine` implements the lifecycle **BOOT → PIN_REQUIRED → REGISTRATION → IDLE**:

* BOOT lasts `fsm.boot.ms` (2000 ms); SIM-related commands return SIM busy.
* PIN_REQUIRED waits for `AT+CPIN=<sim.pin>`; a wrong PIN returns `+CME ERROR: 16`.
* REGISTRATION lasts `fsm.registration.ms` (5000 ms) with `+CREG: 0,2`.
* IDLE reports `+CREG: 0,1` and enables SMS submission and USSD.
* `AT+CFUN=1,1` returns to BOOT.

Time-driven transitions are evaluated whenever the state is read, so the first query after a deadline already reports the new state.

Response times follow a latency table defined in `at-emulator.properties` (`latency.<command>=<min>,<max>`): 20–50 ms by default, 10 ms for `AT+CSQ`, 200–800 ms for `AT+CMGS`, 500–3000 ms for `AT+CUSD`. Values can be overridden by an external file (`-Dat.config`) or by system properties, and `latency.scale` multiplies all ranges.

## 3. Consequences

### Positive
* The client must verify the SIM and registration state before using the services.
* Timing and latency are configurable without changing the code.
* The automated tests run with zero latency and shortened timers while observing the same transitions.

### Negative
* The state belongs to the single emulated modem and is shared by all TCP sessions.
