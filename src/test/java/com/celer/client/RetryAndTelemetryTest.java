package com.celer.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Test plan section K (client: retransmission and telemetry). */
class RetryAndTelemetryTest {

    private static CommandResult ok(String command) {
        return CommandResult.of(command, "+CMGS: 1\r\nOK", 300);
    }

    private static CommandResult failed(String command) {
        return CommandResult.of(command, "+CMS ERROR: 500", 300);
    }

    @Test
    @DisplayName("K05 Retry: exponential backoff with bounded jitter until success")
    void retriesWithBackoffAndJitter() {
        List<Long> waits = new ArrayList<>();
        RetryPolicy policy = new RetryPolicy(3, 500, 8000, 100, new Random(42), waits::add);
        Deque<CommandResult> outcomes = new ArrayDeque<>(List.of(failed("S"), failed("S"), ok("S")));
        CommandResult result = policy.execute(outcomes::removeFirst);
        assertTrue(result.success());
        assertEquals(3, policy.lastAttempts());
        assertEquals(2, waits.size());
        assertTrue(waits.get(0) >= 400 && waits.get(0) <= 600, "first wait " + waits.get(0));
        assertTrue(waits.get(1) >= 900 && waits.get(1) <= 1100, "second wait " + waits.get(1));
    }

    @Test
    @DisplayName("K06 Retry: gives up after maxRetries and returns the last failure; no wait on immediate success")
    void givesUpAndSkipsWaitOnSuccess() {
        List<Long> waits = new ArrayList<>();
        RetryPolicy policy = new RetryPolicy(2, 500, 8000, 0, new Random(1), waits::add);
        CommandResult result = policy.execute(() -> failed("S"));
        assertFalse(result.success());
        assertEquals(3, policy.lastAttempts());
        assertEquals(List.of(500L, 1000L), waits);
        waits.clear();
        assertTrue(policy.execute(() -> ok("S")).success());
        assertTrue(waits.isEmpty());
    }

    @Test
    @DisplayName("K07 Telemetry: valid JSON in any locale, escaped responses, per-command metrics and SMS counts")
    void telemetryExport() {
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("pt-PT"));
        try {
            TelemetryCollector telemetry = new TelemetryCollector("/tmp/ttyB");
            telemetry.record(CommandResult.of("AT+INJECT=\"+351911111111\",\"a\"", "+CMTI: \"SM\",1\r\nOK", 3));
            telemetry.record(CommandResult.of("AT+CMGS=\"+351911111111\"", "+CMGS: 1\r\nOK", 401));
            telemetry.record(CommandResult.of("AT+CMGS=\"+351911111111\"", "+CMS ERROR: 500", 399));
            telemetry.record(CommandResult.of("AT+CSQ", "+CSQ: 21,0\r\nOK", 12));

            JsonObject json = JsonParser.parseString(telemetry.toJson(
                new TelemetryCollector.ServiceSnapshot(Map.of("OPCAO_A", 1), 1, 5.4))).getAsJsonObject();

            assertEquals(4, json.get("totalCommands").getAsInt());
            assertEquals(0.25, json.get("errorRate").getAsDouble(), 1e-9);
            assertEquals(1, json.get("smsSent").getAsInt());
            assertEquals(1, json.get("smsReceived").getAsInt());
            assertEquals(5.40, json.get("balanceEur").getAsDouble(), 1e-9);
            assertEquals(2, json.getAsJsonObject("latencyByCommand").getAsJsonObject("AT+CMGS").get("count").getAsInt());
            JsonObject firstEntry = json.getAsJsonArray("log").get(0).getAsJsonObject();
            assertEquals("+CMTI: \"SM\",1\r\nOK", firstEntry.get("response").getAsString());
            assertEquals("/tmp/ttyB", firstEntry.get("port").getAsString());
            assertTrue(firstEntry.has("timestamp"));
        } finally {
            Locale.setDefault(previous);
        }
    }
}
