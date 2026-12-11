# ADR-004: Immediate Deletion of Processed Messages from the SIM Storage

* **Status**: Accepted
* **Date**: 2026-10-22
* **Author**: António Nascimento

---

## 1. Context

In 3GPP TS 27.005 the default message storage is the SIM ("SM"), which holds a small number of messages (20 in the emulator, `sms.capacity`). In a high-traffic service such as SMS televoting, keeping processed messages fills the storage and further incoming messages are rejected with `+CMS ERROR: 322` (memory full).

## 2. Decision

The client processes each incoming message as follows:

1. receive `+CMTI: "SM",<index>`;
2. read the message with `AT+CMGR=<index>` and extract sender and text (`SmsParser`);
3. pass it to the voting service;
4. delete it immediately with `AT+CMGD=<index>`.

The index is always the one announced by `+CMTI`, never a fixed value.

## 3. Consequences

### Positive
* The storage keeps free slots under continuous traffic; the emulator implements the capacity limit, so the behaviour can be verified (test M09).
* The index of each message is handled correctly regardless of earlier contents of the storage.

### Negative
* Messages do not remain on the SIM; any archive must be kept by the application (here, the telemetry log).
