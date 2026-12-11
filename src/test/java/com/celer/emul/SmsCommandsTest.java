package com.celer.emul;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Test plan section M (text-mode SMS, storage and notifications). */
class SmsCommandsTest extends EmulatorTestSupport {

    private static final String CTRL_Z = "\u001A";
    private static final String ESC = "\u001B";

    @Test
    @DisplayName("M01 SMS commands need an unlocked SIM; AT+CMGS also needs network registration")
    void preconditions() throws Exception {
        ModemSession modem = powerOnSession();
        assertEquals("\r\n+CMS ERROR: 314\r\n", modem.send("AT+CMGL=\"ALL\""));
        Thread.sleep(BOOT_MS + 50);
        assertEquals("\r\n+CMS ERROR: 311\r\n", modem.send("AT+CSCA?"));
        modem.send("AT+CPIN=0000");
        assertTrue(modem.send("AT+CSCA?").startsWith("\r\n+CSCA:"));
        assertEquals("\r\n+CMS ERROR: 331\r\n", modem.send("AT+CMGS=\"+351912345678\""));
    }

    @Test
    @DisplayName("M02 Text mode, capabilities and new-message indication settings")
    void configuration() throws Exception {
        ModemSession modem = registeredSession();
        assertEquals("\r\n+CMGF: 1\r\n\r\nOK\r\n", modem.send("AT+CMGF?"));
        assertEquals("\r\n+CMGF: (0-1)\r\n\r\nOK\r\n", modem.send("AT+CMGF=?"));
        assertEquals("\r\n+CNMI: (0-2),(0-3),(0,2),(0-2),(0,1)\r\n\r\nOK\r\n", modem.send("AT+CNMI=?"));
        assertEquals("\r\n+CNMI: 2,1,0,0,0\r\n\r\nOK\r\n", modem.send("AT+CNMI?"));
    }

    @Test
    @DisplayName("M03 The service centre address can be read and changed")
    void serviceCentre() throws Exception {
        ModemSession modem = registeredSession();
        assertEquals("\r\n+CSCA: \"+351910000000\",145\r\n\r\nOK\r\n", modem.send("AT+CSCA?"));
        assertEquals("\r\nOK\r\n", modem.send("AT+CSCA=\"+351919999999\",145"));
        assertEquals("\r\n+CSCA: \"+351919999999\",145\r\n\r\nOK\r\n", modem.send("AT+CSCA?"));
    }

    @Test
    @DisplayName("M04 AT+CMGS: prompt, text, Ctrl+Z; the full destination number is stored as STO SENT")
    void sendSms() throws Exception {
        ModemSession modem = registeredSession();
        assertEquals("\r\n> ", modem.sendForPrompt("AT+CMGS=\"+351912345678\""));
        assertEquals("\r\n+CMGS: 1\r\n\r\nOK\r\n", modem.sendRaw("Ola mundo" + CTRL_Z));
        String sent = modem.send("AT+CMGL=\"STO SENT\"");
        assertTrue(sent.contains("+CMGL: 1,\"STO SENT\",\"+351912345678\""), sent);
        assertTrue(sent.contains("Ola mundo"));
    }

    @Test
    @DisplayName("M05 ESC cancels the message; more than 160 characters is rejected")
    void sendSmsCancelAndTooLong() throws Exception {
        ModemSession modem = registeredSession();
        modem.sendForPrompt("AT+CMGS=\"+351912345678\"");
        assertEquals("\r\nOK\r\n", modem.sendRaw("cancelled" + ESC));
        assertEquals("\r\nOK\r\n", modem.send("AT+CMGL=\"ALL\""));
        modem.sendForPrompt("AT+CMGS=\"+351912345678\"");
        assertEquals("\r\n+CMS ERROR: 305\r\n", modem.sendRaw("x".repeat(161) + CTRL_Z));
    }

    @Test
    @DisplayName("M06 Incoming SMS: +CMTI with the index; AT+CMGR reports REC UNREAD, then REC READ")
    void receiveAndRead() throws Exception {
        ModemSession modem = registeredSession();
        assertEquals("\r\n+CMTI: \"SM\",1\r\n\r\nOK\r\n", modem.send("AT+INJECT=\"+351911111111\",\"primeira, com virgula\""));
        String first = modem.send("AT+CMGR=1");
        assertTrue(first.startsWith("\r\n+CMGR: \"REC UNREAD\",\"+351911111111\",,\""), first);
        assertTrue(first.contains("\r\nprimeira, com virgula\r\n\r\nOK\r\n"));
        assertTrue(modem.send("AT+CMGR=1").startsWith("\r\n+CMGR: \"REC READ\""));
        assertEquals("\r\n+CMS ERROR: 321\r\n", modem.send("AT+CMGR=9"));
    }

    @Test
    @DisplayName("M07 AT+CMGL filters by status and marks the listed unread messages as read")
    void listWithFilters() throws Exception {
        ModemSession modem = registeredSession();
        modem.send("AT+INJECT=\"+351911111111\",\"a\"");
        modem.send("AT+INJECT=\"+351922222222\",\"b\"");
        modem.send("AT+CMGR=1");
        modem.sendForPrompt("AT+CMGS=\"+351933333333\"");
        modem.sendRaw("c" + CTRL_Z);

        String unread = modem.send("AT+CMGL=\"REC UNREAD\"");
        assertTrue(unread.contains("+CMGL: 2,\"REC UNREAD\""), unread);
        assertFalse(unread.contains("+CMGL: 1,") || unread.contains("+CMGL: 3,"));
        String read = modem.send("AT+CMGL=\"REC READ\"");
        assertTrue(read.contains("+CMGL: 1,\"REC READ\"") && read.contains("+CMGL: 2,\"REC READ\""), read);
        assertTrue(modem.send("AT+CMGL=\"STO SENT\"").contains("+CMGL: 3,\"STO SENT\",\"+351933333333\""));
        assertEquals(3, countOccurrences(modem.send("AT+CMGL=\"ALL\""), "+CMGL:"));
        assertEquals("\r\n+CMS ERROR: 305\r\n", modem.send("AT+CMGL=\"WRONG\""));
    }

    @Test
    @DisplayName("M08 AT+CMGD deletes one index, rejects empty slots and supports delete flags")
    void delete() throws Exception {
        ModemSession modem = registeredSession();
        modem.send("AT+INJECT=\"+351911111111\",\"a\"");
        modem.send("AT+INJECT=\"+351922222222\",\"b\"");
        modem.send("AT+INJECT=\"+351933333333\",\"c\"");
        assertEquals("\r\nOK\r\n", modem.send("AT+CMGD=1"));
        assertEquals("\r\n+CMS ERROR: 321\r\n", modem.send("AT+CMGD=1"));
        modem.send("AT+CMGR=2");
        assertEquals("\r\nOK\r\n", modem.send("AT+CMGD=1,1"));
        String remaining = modem.send("AT+CMGL=\"ALL\"");
        assertTrue(remaining.contains("+CMGL: 3,") && !remaining.contains("+CMGL: 2,"), remaining);
        assertEquals("\r\nOK\r\n", modem.send("AT+CMGD=1,4"));
        assertEquals("\r\nOK\r\n", modem.send("AT+CMGL=\"ALL\""));
    }

    @Test
    @DisplayName("M09 The SIM storage has a capacity: memory full (+CMS ERROR: 322) and AT+CPMS? usage")
    void storageCapacity() throws Exception {
        System.setProperty("sms.capacity", "3");
        EmulatorConfig.reload();
        ModemSession modem = registeredSession();
        for (int message = 1; message <= 3; message++) {
            assertTrue(modem.send("AT+INJECT=\"+35191000000" + message + "\",\"m\"").contains("+CMTI: \"SM\"," + message));
        }
        assertEquals("\r\n+CMS ERROR: 322\r\n", modem.send("AT+INJECT=\"+351910000004\",\"m\""));
        assertEquals("\r\n+CPMS: \"SM\",3,3,\"SM\",3,3,\"SM\",3,3\r\n\r\nOK\r\n", modem.send("AT+CPMS?"));
        modem.send("AT+CMGD=2");
        assertTrue(modem.send("AT+INJECT=\"+351910000005\",\"m\"").contains("+CMTI: \"SM\",2"));
    }

    @Test
    @DisplayName("M10 AT+CNMI <mt>: 2 delivers +CMT without storing, 0 stores without indication")
    void newMessageIndicationModes() throws Exception {
        ModemSession modem = registeredSession();
        modem.send("AT+CNMI=2,2,0,0,0");
        String direct = modem.send("AT+INJECT=\"+351911111111\",\"direct\"");
        assertTrue(direct.startsWith("\r\n+CMT: \"+351911111111\",,\"") && direct.contains("\r\ndirect\r\n"), direct);
        assertEquals("\r\nOK\r\n", modem.send("AT+CMGL=\"ALL\""));
        modem.send("AT+CNMI=2,0,0,0,0");
        assertEquals("\r\nOK\r\n", modem.send("AT+INJECT=\"+351911111111\",\"silent\""));
        assertTrue(modem.send("AT+CMGL=\"ALL\"").contains("silent"));
    }

    @Test
    @DisplayName("M11 AT+CMGW writes a message to the storage as STO UNSENT")
    void writeToStorage() throws Exception {
        ModemSession modem = registeredSession();
        modem.sendForPrompt("AT+CMGW=\"+351912345678\"");
        assertEquals("\r\n+CMGW: 1\r\n\r\nOK\r\n", modem.sendRaw("rascunho" + CTRL_Z));
        assertTrue(modem.send("AT+CMGL=\"STO UNSENT\"").contains("+CMGL: 1,\"STO UNSENT\",\"+351912345678\""));
    }

    @Test
    @DisplayName("M12 Fault injection: with p = 100 % AT+CMGS fails with +CMS ERROR: 500 and nothing is stored")
    void faultInjection() throws Exception {
        ModemSession modem = registeredSession();
        assertEquals("\r\nOK\r\n", modem.send("AT+FAULT=100,1"));
        assertEquals("\r\n+FAULT: 100\r\n\r\nOK\r\n", modem.send("AT+FAULT?"));
        modem.sendForPrompt("AT+CMGS=\"+351912345678\"");
        assertEquals("\r\n+CMS ERROR: 500\r\n", modem.sendRaw("x" + CTRL_Z));
        assertEquals("\r\nOK\r\n", modem.send("AT+CMGL=\"ALL\""));
        modem.send("AT+FAULT=0");
        modem.sendForPrompt("AT+CMGS=\"+351912345678\"");
        assertTrue(modem.sendRaw("x" + CTRL_Z).contains("+CMGS:"));
    }

    private static int countOccurrences(String text, String token) {
        return text.split(java.util.regex.Pattern.quote(token), -1).length - 1;
    }
}
