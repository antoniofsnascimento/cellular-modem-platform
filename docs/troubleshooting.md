# Operational Issues and Resolution

| # | Symptom | Cause | Resolution |
|---|---|---|---|
| 1 | `Serial port '/tmp/ttyB' not found` when a client starts | The `socat` bridge is not running | Start the bridge (`socat pty,raw,echo=0,link=/tmp/ttyB tcp:127.0.0.1:2001`) before the client |
| 2 | The second client run cannot open `/tmp/ttyB` | `socat` terminates when the client closes the port and removes the link | Run `socat` in a loop (`while true; do socat …; sleep 1; done`) or use `scripts/run_e2e.sh` |
| 3 | `socat` reports `Connection refused` | The emulator is not listening on the TCP port | Start the emulator with the same port number |
| 4 | `AT+CPIN?` answers `ERROR` or `+CME ERROR: 14` | The modem is still in BOOT (first 2 s after start or after `AT+CFUN=1,1`) | Repeat the query after the boot time |
| 5 | SMS commands answer `+CMS ERROR: 311`; USSD answers `+CME ERROR: 11` | SIM PIN not entered | `AT+CPIN=0000` (value of `sim.pin`) |
| 6 | `AT+CMGS` answers `+CMS ERROR: 331`; USSD answers `+CME ERROR: 30` | Registration in progress (5 s after the PIN) | Poll `AT+CREG?` until `+CREG: 0,1` |
| 7 | No `+CMTI` after an incoming message | `AT+CNMI` `<mt>` is 0 (no indication) or 2/3 (`+CMT` direct delivery) | `AT+CNMI=2,1,0,0,0` |
| 8 | Incoming messages rejected with `+CMS ERROR: 322` | SIM storage full (`sms.capacity`) | Delete processed messages (`AT+CMGD=<index>` or `AT+CMGD=1,4`) |
| 9 | The client receives `OK` to `AT+CUSD` but no balance | The answer is delivered later as `+CUSD`, or the code is the no-answer code `*#000#` | Wait for the unsolicited `+CUSD` with a timeout (`SerialModemDriver.requestUssd`) |
| 10 | Responses start with the command text | Echo enabled (`ATE1`, default) | `ATE0` at the start of the session (the driver also removes the echo) |
| 11 | `AT+CMGS` fails with `+CMS ERROR: 500` | Fault injection active (`AT+FAULT?`) | `AT+FAULT=0` |
| 12 | `ModemGuiApp` does not start on a remote server | No graphical display available | Use `ClientApp`, or a virtual display (e.g. Xvfb) |
