package com.celer.emul;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

/**
 * Common fixture: zero latency, short FSM timers (boot 150 ms, registration 300 ms) and a freshly powered modem.
 * The timers keep the transitions observable while the tests stay fast and deterministic.
 */
abstract class EmulatorTestSupport {

    static final long BOOT_MS = 150;
    static final long REGISTRATION_MS = 300;

    private ModemSession session;

    @BeforeEach
    void configureEmulator() {
        System.setProperty("latency.scale", "0");
        System.setProperty("fsm.boot.ms", Long.toString(BOOT_MS));
        System.setProperty("fsm.registration.ms", Long.toString(REGISTRATION_MS));
        System.setProperty("sms.capacity", "20");
        EmulatorConfig.reload();
        CellularCommandHandler.resetModem();
    }

    @AfterEach
    void closeSession() throws Exception {
        if (session != null) {
            session.close();
        }
        for (String key : new String[] {"latency.scale", "fsm.boot.ms", "fsm.registration.ms", "sms.capacity"}) {
            System.clearProperty(key);
        }
        EmulatorConfig.reload();
    }

    /** New session right after power-on (state BOOT), echo off, numeric +CME errors. */
    ModemSession powerOnSession() throws Exception {
        session = new ModemSession();
        session.send("ATE0");
        session.send("AT+CMEE=1");
        return session;
    }

    /** Session in PIN_REQUIRED. */
    ModemSession bootedSession() throws Exception {
        ModemSession booted = powerOnSession();
        Thread.sleep(BOOT_MS + 50);
        return booted;
    }

    /** Session in IDLE (SIM unlocked and registered), text mode, +CMTI notifications. */
    ModemSession registeredSession() throws Exception {
        ModemSession registered = bootedSession();
        registered.send("AT+CPIN=0000");
        Thread.sleep(REGISTRATION_MS + 50);
        registered.send("AT+CMGF=1");
        registered.send("AT+CNMI=2,1,0,0,0");
        return registered;
    }
}
