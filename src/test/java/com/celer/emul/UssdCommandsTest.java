package com.celer.emul;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Test plan section U (USSD). */
class UssdCommandsTest extends EmulatorTestSupport {

    @Test
    @DisplayName("U01 USSD needs network registration (+CME ERROR: 30 while searching)")
    void needsRegistration() throws Exception {
        ModemSession modem = bootedSession();
        assertEquals("\r\n+CME ERROR: 11\r\n", modem.send("AT+CUSD=1,\"*#100#\",15"));
        modem.send("AT+CPIN=0000");
        assertEquals("\r\n+CME ERROR: 30\r\n", modem.send("AT+CUSD=1,\"*#100#\",15"));
    }

    @Test
    @DisplayName("U02 Balance request: OK, then the network answer as +CUSD")
    void balance() throws Exception {
        ModemSession modem = registeredSession();
        assertEquals("\r\nOK\r\n", modem.send("AT+CUSD=1,\"*#100#\",15"));
        assertEquals("\r\n+CUSD: 0,\"Saldo: 5.40 EUR (Validade: 31/12/2026)\",15\r\n", modem.readFor(300));
    }

    @Test
    @DisplayName("U03 An unsupported service code is rejected with +CME ERROR: 515")
    void unsupportedCode() throws Exception {
        ModemSession modem = registeredSession();
        assertEquals("\r\n+CME ERROR: 515\r\n", modem.send("AT+CUSD=1,\"*#123#\",15"));
    }

    @Test
    @DisplayName("U04 Timeout scenario: *#000# is accepted but the network never answers")
    void noAnswer() throws Exception {
        ModemSession modem = registeredSession();
        assertEquals("\r\nOK\r\n", modem.send("AT+CUSD=1,\"*#000#\",15"));
        assertFalse(modem.readFor(500).contains("+CUSD"));
    }

    @Test
    @DisplayName("U05 Session control: cancel (n=2), presentation off (n=0), read and test commands")
    void sessionControl() throws Exception {
        ModemSession modem = registeredSession();
        assertEquals("\r\nOK\r\n", modem.send("AT+CUSD=2"));
        assertEquals("\r\nOK\r\n", modem.send("AT+CUSD=0"));
        assertEquals("\r\n+CUSD: 0\r\n\r\nOK\r\n", modem.send("AT+CUSD?"));
        assertEquals("\r\n+CUSD: (0-2)\r\n\r\nOK\r\n", modem.send("AT+CUSD=?"));
        assertEquals("\r\nOK\r\n", modem.send("AT+CUSD=0,\"*#100#\",15"));
        assertFalse(modem.readFor(300).contains("+CUSD"));
    }
}
