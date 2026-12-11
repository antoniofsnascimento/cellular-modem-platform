package com.celer.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.OptionalInt;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Test plan section K (client: result classification and SMS parsing). */
class CommandResultAndParserTest {

    @Test
    @DisplayName("K01 Only the final result code OK means success")
    void classification() {
        assertTrue(CommandResult.of("AT+CPIN?", "+CPIN: READY\r\nOK", 5).success());
        CommandResult cme = CommandResult.of("AT+CPIN?", "+CME ERROR: 11", 5);
        assertFalse(cme.success());
        assertEquals(11, cme.errorCode());
        CommandResult cms = CommandResult.of("AT+CMGR=9", "+CMS ERROR: 321", 5);
        assertFalse(cms.success());
        assertEquals("+CMS ERROR: 321", cms.finalResult());
        assertFalse(CommandResult.of("AT", "", 5).success());
        assertEquals(CommandResult.NO_RESPONSE, CommandResult.of("AT", "", 5).finalResult());
    }

    @Test
    @DisplayName("K02 The +CMTI index and the AT+CMGR message are parsed")
    void smsParsing() {
        assertEquals(OptionalInt.of(7), SmsParser.cmtiIndex("+CMTI: \"SM\",7\r\nOK"));
        assertTrue(SmsParser.cmtiIndex("OK").isEmpty());
        String response = "+CMGR: \"REC UNREAD\",\"+351912345678\",,\"26/11/19,18:06:10+00\"\r\nOPCAO_A\r\nOK";
        SmsParser.SmsMessage message = SmsParser.cmgr(7, response).orElseThrow();
        assertEquals("REC UNREAD", message.status());
        assertEquals("+351912345678", message.sender());
        assertEquals("26/11/19,18:06:10+00", message.timestamp());
        assertEquals("OPCAO_A", message.text());
        assertTrue(SmsParser.cmgr(7, "+CMS ERROR: 321").isEmpty());
    }

    @Test
    @DisplayName("K03 Voting: one vote per number, valid options only, case-insensitive")
    void voting() {
        VotingService voting = new VotingService("OPCAO_A", "OPCAO_B");
        assertTrue(voting.processVote("+351911111111", "opcao_a").startsWith("Vote accepted"));
        assertTrue(voting.processVote("+351911111111", "OPCAO_B").contains("already voted"));
        assertTrue(voting.processVote("+351922222222", "OPCAO_C").contains("Invalid option"));
        assertEquals(1, voting.getTotalVotes());
        assertEquals(1, voting.getResults().get("OPCAO_A"));
        assertEquals(0, voting.getResults().get("OPCAO_B"));
    }

    @Test
    @DisplayName("K04 USSD: answer, unsupported code, timeout and low-balance alert")
    void ussdInterpretation() {
        UssdService ussd = new UssdService(2.00);
        CommandResult answered = CommandResult.of("AT+CUSD", "OK", 5)
            .withUnsolicited("+CUSD: 0,\"Saldo: 1,95 EUR (Validade: 31/12/2026)\",15", true, "OK", 900);
        UssdService.UssdReply reply = ussd.interpret(answered);
        assertEquals(UssdService.Outcome.ANSWERED, reply.outcome());
        assertEquals(1.95, reply.balance(), 1e-9);
        assertTrue(ussd.isBalanceCritical(reply.balance()));
        assertEquals(UssdService.Outcome.NOT_SUPPORTED, ussd.interpret(CommandResult.of("AT+CUSD", "+CME ERROR: 515", 5)).outcome());
        CommandResult timeout = CommandResult.of("AT+CUSD", "OK", 5).withUnsolicited("", false, CommandResult.TIMEOUT, 4000);
        assertEquals(UssdService.Outcome.TIMEOUT, ussd.interpret(timeout).outcome());
        assertFalse(ussd.isBalanceCritical(-1));
    }
}
