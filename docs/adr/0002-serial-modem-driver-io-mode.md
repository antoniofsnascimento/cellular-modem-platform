# ADR-002: Semi-Blocking Serial Reads with Final-Result Detection

* **Status**: Accepted
* **Date**: 2026-10-18
* **Author**: António Nascimento

---

## 1. Context

AT response times vary by two orders of magnitude: about 10 ms for `AT+CSQ`, 200–800 ms for `AT+CMGS` and up to 3 s for a USSD answer. The read mode of jSerialComm determines how the end of a response is detected:

* **Non-blocking** reads return immediately when the buffer is empty and produce partial responses.
* **Blocking** reads wait for a fixed number of bytes, which is unknown for an AT response, and may wait indefinitely.

## 2. Decision

`SerialModemDriver` opens the port in **semi-blocking** mode with a 100 ms read timeout and reads **line by line** until a final result code (`OK`, `ERROR`, `+CME ERROR: <n>`, `+CMS ERROR: <n>`, `NO CARRIER`) or a deadline:

* 5 s for ordinary commands and 10 s for the SMS text phase;
* for `AT+CMGS`, the driver waits for the `> ` prompt (or a final error that replaces it) before sending the text and Ctrl+Z;
* for USSD, after the final `OK` the driver waits for the unsolicited `+CUSD` until the request timeout ([ADR-010](0010-ussd-deferred-answer-and-failure-scenarios.md)).

A command succeeds only when its final result code is `OK`; the echoed command line, if present, is removed from the response.

## 3. Consequences

### Positive
* Short responses return as soon as the final result code arrives.
* Errors such as `+CME ERROR: 11` are classified as failures and can trigger retransmission.
* No read can block indefinitely.

### Negative
* Unsolicited result codes are only collected while a command is in progress; an asynchronous listener was not required by the scenarios of the platform.
