package com.celer.client;

import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses the text-mode SMS responses of 3GPP TS 27.005 used by the client. */
public final class SmsParser {

    /** A message read with AT+CMGR. */
    public record SmsMessage(int index, String status, String sender, String timestamp, String text) { }

    private static final Pattern CMTI = Pattern.compile("\\+CMTI: \"([A-Z]{2})\",(\\d+)");
    private static final Pattern CMGR = Pattern.compile(
        "\\+CMGR: \"([A-Z ]+)\",\"([^\"]*)\",[^,]*,\"([^\"]*)\"\\r?\\n(.*?)\\r?\\n(?:\\r?\\n)?OK", Pattern.DOTALL);

    private SmsParser() { }

    /** Storage index announced by "+CMTI: "SM",&lt;index&gt;", if present. */
    public static OptionalInt cmtiIndex(String response) {
        Matcher matcher = CMTI.matcher(response == null ? "" : response);
        return matcher.find() ? OptionalInt.of(Integer.parseInt(matcher.group(2))) : OptionalInt.empty();
    }

    /** Message contained in an AT+CMGR response, if the response holds one. */
    public static Optional<SmsMessage> cmgr(int index, String response) {
        Matcher matcher = CMGR.matcher(response == null ? "" : response.replace("\r\n", "\n"));
        if (!matcher.find()) {
            return Optional.empty();
        }
        return Optional.of(new SmsMessage(index, matcher.group(1), matcher.group(2), matcher.group(3), matcher.group(4).trim()));
    }
}
