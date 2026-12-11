# ADR-007: Structured Telemetry and JSON Export

* **Status**: Accepted
* **Date**: 2026-10-28
* **Author**: António Nascimento

---

## 1. Context

The behaviour of the client must be observable and auditable: each exchange with the modem (time, port, command, response, outcome, latency) and summary metrics (error rate, latency per command, messages sent and received), together with the final state of the services.

## 2. Decision

`TelemetryCollector` records every `CommandResult` and produces:

* a log entry per exchange with `timestamp`, `port`, `command`, `response`, `finalResult`, `latencyMs` and `success`;
* summary metrics: number of commands, error rate, average and maximum latency, latency statistics per command, SMS sent (successful `AT+CMGS`) and received (`+CMTI`/`+CMT`), votes and balance;
* a console summary and a JSON file.

Numbers are formatted with `Locale.ROOT` and strings are escaped, so the file is valid JSON on any system locale (test K07). The emulator keeps its own log on the standard output, with the modem state of each received command.

## 3. Consequences

### Positive
* The client-side log and the server-side log together cover command, response, latency and internal state.
* No external JSON library is required at run time.

### Negative
* The file is written at the end of the run; an interrupted run produces only the console output.
