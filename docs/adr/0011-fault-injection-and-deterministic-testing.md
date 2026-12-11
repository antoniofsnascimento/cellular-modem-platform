# ADR-011: Fault Injection and Deterministic Testing

* **Status**: Accepted
* **Date**: 2026-11-19
* **Author**: António Nascimento

---

## 1. Context

The retransmission policy ([ADR-006](0006-exponential-backoff-retry-policy.md)) is only exercised when transmissions fail, which never happens in an ideal emulator. A deterministic test plan with automated tests is also required, and real latencies and timers (2 s boot, 5 s registration, up to 3 s USSD) would make the tests slow.

## 2. Decision

* **Intermittent faults.** `AT+FAULT=<p>[,<seed>]` makes `AT+CMGS` fail with `+CMS ERROR: 500` with probability *p* %; the optional seed fixes the sequence of failures. The end-to-end scenario uses `AT+FAULT=50,7`.
* **Incoming messages.** `AT+INJECT="<sender>","<text>"` simulates the reception of an SMS according to `AT+CNMI`.
* **Automated tests.** JUnit 5 tests open in-memory sessions on the same session loop used by TCP connections, with `latency.scale=0`, a 150 ms boot and a 300 ms registration, and reset the modem before each test. Client tests use recorded responses and an injected waiting function.
* **Test plan.** `docs/test-plan.md` lists each case with input, expected output and notes, identified by the same code as the corresponding test.

## 3. Consequences

### Positive
* The full test suite runs in seconds and gives the same result on every execution.
* The retry policy is demonstrated under controlled failures.

### Negative
* `AT+FAULT` and `AT+INJECT` are emulator-specific commands, documented as test commands.
