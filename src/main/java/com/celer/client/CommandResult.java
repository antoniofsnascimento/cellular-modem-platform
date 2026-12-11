package com.celer.client;

import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Outcome of one AT command: raw response, final result code, latency and time of issue.
 *
 * <p>A command succeeds only when its final result code is {@code OK}. Information responses that start with
 * {@code +} (for example {@code +CME ERROR: 11}) are not evidence of success.
 */
public record CommandResult(
    String command,
    String response,
    long latencyMs,
    boolean success,
    String finalResult,
    Instant timestamp
) {
    public static final String NO_RESPONSE = "NO RESPONSE";
    public static final String TIMEOUT = "TIMEOUT";

    private static final Pattern FINAL_RESULT =
        Pattern.compile("^(OK|ERROR|NO CARRIER|\\+CME ERROR: .+|\\+CMS ERROR: .+)$");
    private static final Pattern ERROR_CODE = Pattern.compile("\\+CM[ES] ERROR: (\\d+)");

    public static CommandResult of(String command, String response, long latencyMs) {
        String finalResult = finalResultCode(response);
        return new CommandResult(command, response, latencyMs, "OK".equals(finalResult), finalResult, Instant.now());
    }

    public static CommandResult failure(String command, String reason, long latencyMs, String finalResult) {
        return new CommandResult(command, reason == null ? "" : reason, latencyMs, false, finalResult, Instant.now());
    }

    /** Last final result code found in the response, or {@link #NO_RESPONSE}. */
    public static String finalResultCode(String response) {
        if (response == null) {
            return NO_RESPONSE;
        }
        String found = NO_RESPONSE;
        for (String line : response.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (FINAL_RESULT.matcher(trimmed).matches()) {
                found = trimmed;
            }
        }
        return found;
    }

    /** Numeric code of a +CME/+CMS error, or -1. */
    public int errorCode() {
        Matcher matcher = ERROR_CODE.matcher(finalResult);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : -1;
    }

    /** Returns a copy with an additional unsolicited result code appended to the response. */
    public CommandResult withUnsolicited(String urc, boolean urcSuccess, String outcome, long totalLatencyMs) {
        return new CommandResult(command, (response + "\n" + urc).trim(), totalLatencyMs, urcSuccess, outcome, timestamp);
    }
}
