# ADR-010: Deferred USSD Answer and Failure Scenarios

* **Status**: Accepted
* **Date**: 2026-11-19
* **Author**: António Nascimento

---

## 1. Context

In 3GPP TS 27.007, `AT+CUSD=1,"<string>",<dcs>` is acknowledged with `OK` and the network answer arrives later as the unsolicited result code `+CUSD: <m>,"<string>",<dcs>`. The answer may take seconds or never arrive, so a client needs a controlled timeout; a network may also not support a given service code.

## 2. Decision

The emulator answers `OK` immediately and delivers the answer after the USSD latency (500–3000 ms):

* `*#100#`: balance (`ussd.balance`, 5.40 EUR by default);
* `*#000#`: no answer, to exercise the client timeout;
* any other valid code: `+CME ERROR: 515`, the code defined for unsupported USSD in the laboratory protocol;
* `AT+CUSD=0` disables the presentation of answers and `AT+CUSD=2` cancels the session.

`SerialModemDriver.requestUssd` waits for the `+CUSD` line until the request timeout and reports `TIMEOUT` otherwise; `UssdService` classifies the outcome.

## 3. Consequences

### Positive
* Success, unsupported service and timeout are reproducible (tests U02–U05) and appear in the end-to-end run.

### Negative
* The modem session is busy while it waits to deliver the answer; network-initiated USSD is not modelled.
