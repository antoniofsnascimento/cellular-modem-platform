package com.celer.emul;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Test plan sections B (basic commands), S (SIM and state machine) and N (network). */
class BasicAndStateMachineTest extends EmulatorTestSupport {

    @Test
    @DisplayName("B01 AT and ATI answer OK and the product code")
    void basicCommands() throws Exception {
        ModemSession modem = powerOnSession();
        assertEquals("\r\nOK\r\n", modem.send("AT"));
        assertEquals("\r\nC102\r\n\r\nOK\r\n", modem.send("ATI"));
    }

    @Test
    @DisplayName("B02 ATE1 echoes the command line, ATE0 does not")
    void echo() throws Exception {
        ModemSession modem = powerOnSession();
        modem.send("ATE1");
        assertTrue(modem.send("AT").startsWith("AT\r\n"));
        modem.send("ATE0");
        assertEquals("\r\nOK\r\n", modem.send("AT"));
    }

    @Test
    @DisplayName("B03 AT+CMEE selects plain, numeric and verbose error reporting")
    void errorReportingModes() throws Exception {
        ModemSession modem = powerOnSession();
        assertEquals("\r\n+CMEE: (0-2)\r\n\r\nOK\r\n", modem.send("AT+CMEE=?"));
        assertEquals("\r\n+CMEE: 1\r\n\r\nOK\r\n", modem.send("AT+CMEE?"));
        assertEquals("\r\n+CME ERROR: 14\r\n", modem.send("AT+CPIN?"));
        modem.send("AT+CMEE=2");
        assertEquals("\r\n+CME ERROR: SIM busy\r\n", modem.send("AT+CPIN?"));
        modem.send("AT+CMEE=0");
        assertEquals("\r\nERROR\r\n", modem.send("AT+CPIN?"));
        assertEquals("\r\nERROR\r\n", modem.send("AT+CMEE=3"));
    }

    @Test
    @DisplayName("S01 During BOOT the SIM is busy and the radio reports no signal")
    void bootState() throws Exception {
        ModemSession modem = powerOnSession();
        assertEquals("\r\n+CME ERROR: 14\r\n", modem.send("AT+CPIN?"));
        assertEquals("\r\n+CME ERROR: 14\r\n", modem.send("AT+CPIN=0000"));
        assertEquals("\r\n+CSQ: 99,99\r\n\r\nOK\r\n", modem.send("AT+CSQ"));
        assertEquals("\r\n+CREG: 0,0\r\n\r\nOK\r\n", modem.send("AT+CREG?"));
        assertEquals("\r\n+CME ERROR: 14\r\n", modem.send("AT+COPS?"));
    }

    @Test
    @DisplayName("S02 After the boot time the first AT+CPIN? already reports SIM PIN")
    void stateIsCurrentOnFirstQuery() throws Exception {
        ModemSession modem = bootedSession();
        assertEquals("\r\n+CPIN: SIM PIN\r\n\r\nOK\r\n", modem.send("AT+CPIN?"));
    }

    @Test
    @DisplayName("S03 A wrong PIN is rejected, the correct PIN unlocks the SIM, a second PIN is not allowed")
    void pinHandling() throws Exception {
        ModemSession modem = bootedSession();
        assertEquals("\r\n+CME ERROR: 16\r\n", modem.send("AT+CPIN=1234"));
        assertEquals("\r\n+CPIN: SIM PIN\r\n\r\nOK\r\n", modem.send("AT+CPIN?"));
        assertEquals("\r\nOK\r\n", modem.send("AT+CPIN=0000"));
        assertEquals("\r\n+CPIN: READY\r\n\r\nOK\r\n", modem.send("AT+CPIN?"));
        assertEquals("\r\n+CME ERROR: 3\r\n", modem.send("AT+CPIN=0000"));
    }

    @Test
    @DisplayName("N01 Registration goes from searching (0,2) to registered (0,1) after the registration time")
    void registration() throws Exception {
        ModemSession modem = bootedSession();
        modem.send("AT+CPIN=0000");
        assertEquals("\r\n+CREG: 0,2\r\n\r\nOK\r\n", modem.send("AT+CREG?"));
        assertEquals("\r\n+COPS: 0\r\n\r\nOK\r\n", modem.send("AT+COPS?"));
        Thread.sleep(REGISTRATION_MS + 50);
        assertEquals("\r\n+CREG: 0,1\r\n\r\nOK\r\n", modem.send("AT+CREG?"));
        assertEquals("\r\n+CGREG: 0,1\r\n\r\nOK\r\n", modem.send("AT+CGREG?"));
        assertEquals("\r\n+COPS: 0,0,\"OpenTelecom\",7\r\n\r\nOK\r\n", modem.send("AT+COPS?"));
        assertEquals("\r\n+CSQ: 21,0\r\n\r\nOK\r\n", modem.send("AT+CSQ"));
    }

    @Test
    @DisplayName("N02 AT+CREG=1 and AT+CGREG=1 change the reported <n>")
    void registrationReportingMode() throws Exception {
        ModemSession modem = registeredSession();
        modem.send("AT+CREG=1");
        modem.send("AT+CGREG=1");
        assertEquals("\r\n+CREG: 1,1\r\n\r\nOK\r\n", modem.send("AT+CREG?"));
        assertEquals("\r\n+CGREG: 1,1\r\n\r\nOK\r\n", modem.send("AT+CGREG?"));
        assertEquals("\r\n+CREG: (0-1)\r\n\r\nOK\r\n", modem.send("AT+CREG=?"));
    }

    @Test
    @DisplayName("S04 AT+CFUN=1,1 restarts the modem (BOOT) and keeps the SIM storage")
    void restart() throws Exception {
        ModemSession modem = registeredSession();
        modem.send("AT+INJECT=\"+351911111111\",\"kept\"");
        assertEquals("\r\nOK\r\n", modem.send("AT+CFUN=1,1"));
        assertEquals("\r\n+CME ERROR: 14\r\n", modem.send("AT+CPIN?"));
        Thread.sleep(BOOT_MS + 50);
        modem.send("AT+CPIN=0000");
        assertTrue(modem.send("AT+CMGL=\"ALL\"").contains("kept"));
    }

    @Test
    @DisplayName("C01 The latency table is read from the configuration and can be overridden")
    void latencyTable() {
        System.setProperty("latency.scale", "1");
        EmulatorConfig.reload();
        assertArrayEquals(new long[] {500, 3000}, EmulatorConfig.get().latencyRange("CUSD"));
        assertArrayEquals(new long[] {200, 800}, EmulatorConfig.get().latencyRange("CMGS"));
        assertArrayEquals(new long[] {10, 10}, EmulatorConfig.get().latencyRange("CSQ"));
        assertArrayEquals(new long[] {20, 50}, EmulatorConfig.get().latencyRange("ATI"));
        System.setProperty("latency.CSQ", "5,15");
        EmulatorConfig.reload();
        assertArrayEquals(new long[] {5, 15}, EmulatorConfig.get().latencyRange("CSQ"));
        System.clearProperty("latency.CSQ");
    }
}
