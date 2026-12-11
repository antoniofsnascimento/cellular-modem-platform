# ADR-008: Operator Dashboard for Interactive Diagnosis

* **Status**: Accepted
* **Date**: 2026-11-04
* **Author**: António Nascimento

---

## 1. Context

The application may be a command-line program, a graphical interface or a service. The scripted command-line client (`ClientApp`) is suited to automated and repeatable verification; demonstrations and exploratory tests benefit from a visual interface with status indicators and an interactive AT console.

## 2. Decision

`ModemGuiApp` is a Java Swing dashboard:

1. it depends only on the JDK (`java.desktop`);
2. all serial operations run on a dedicated worker thread (`Executors.newSingleThreadExecutor()`), and interface updates are dispatched with `SwingUtilities.invokeLater()`, so the interface remains responsive during modem latencies;
3. an AT console shows transmitted and received lines with timestamps and latency, and accepts arbitrary commands;
4. it shows registration state, operator and signal (`+CSQ` converted to dBm, 99 shown as unknown), and the USSD balance;
5. the voting action reads the message from the index announced by `+CMTI` and passes its sender and text to the same `VotingService` used by `ClientApp`;
6. on connection it configures the session (`ATE0`, `AT+CMEE=1`, `AT+CMGF=1`, `AT+CNMI=2,1,0,0,0`).

## 3. Consequences

### Positive
* Interactive demonstration of the state machine, the services and arbitrary commands, without changing the scripted client.

### Negative
* A graphical display is required.
