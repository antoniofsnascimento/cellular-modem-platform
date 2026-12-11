# ADR-005: Separation of the Value-Added Services from the Modem Driver

* **Status**: Accepted
* **Date**: 2026-10-24
* **Author**: António Nascimento

---

## 1. Context

The platform provides two value-added services: SMS televoting and prepaid balance monitoring over USSD. Placing their rules (vote counting, one vote per number, balance extraction) in the serial driver or in the emulator would make those components specific to one service and would mix transport and business responsibilities.

## 2. Decision

* The emulator and `SerialModemDriver` are generic: they exchange AT commands and know nothing about votes or balances.
* `SmsParser` converts AT responses (`+CMTI`, `+CMGR`) into messages.
* `VotingService` receives the sender and text of each message, validates the option (case-insensitive) and enforces one vote per sender.
* `UssdService` interprets the USSD outcome (answer, unsupported service, timeout, failure), extracts the balance and raises a low-balance alert.
* `ClientApp` and `ModemGuiApp` orchestrate driver, parser and services.

## 3. Consequences

### Positive
* The modem can send and receive arbitrary messages.
* The services are tested without a serial port or emulator (tests K02–K04).
* The command-line client and the graphical dashboard share the same services.

### Negative
* An orchestrating layer is required between the driver and the services.
