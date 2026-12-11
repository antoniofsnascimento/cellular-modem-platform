package com.celer.client;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Prepaid balance service over USSD: interprets the network answer and raises a low-balance alert. */
public final class UssdService {

    public enum Outcome {
        ANSWERED,
        NOT_SUPPORTED,
        TIMEOUT,
        FAILED
    }

    /** Interpretation of one USSD exchange; {@code balance} is negative when no balance was received. */
    public record UssdReply(Outcome outcome, double balance, String detail) { }

    public static final int CME_USSD_NOT_SUPPORTED = 515;
    private static final Pattern BALANCE_PATTERN = Pattern.compile("Saldo:\\s*([0-9]+[.,][0-9]{2})\\s*EUR");

    private final double lowBalanceThreshold;

    public UssdService(double lowBalanceThreshold) {
        this.lowBalanceThreshold = lowBalanceThreshold;
    }

    public UssdReply interpret(CommandResult result) {
        if (result.success()) {
            double balance = parseBalance(result.response());
            return new UssdReply(Outcome.ANSWERED, balance, balance >= 0 ? "balance received" : "answer without balance");
        }
        if (CommandResult.TIMEOUT.equals(result.finalResult())) {
            return new UssdReply(Outcome.TIMEOUT, -1, "no network answer within the timeout");
        }
        if (result.errorCode() == CME_USSD_NOT_SUPPORTED) {
            return new UssdReply(Outcome.NOT_SUPPORTED, -1, result.finalResult());
        }
        return new UssdReply(Outcome.FAILED, -1, result.finalResult());
    }

    public double parseBalance(String rawResponse) {
        Matcher matcher = BALANCE_PATTERN.matcher(rawResponse == null ? "" : rawResponse);
        return matcher.find() ? Double.parseDouble(matcher.group(1).replace(',', '.')) : -1.0;
    }

    public boolean isBalanceCritical(double balance) {
        return balance >= 0.0 && balance < lowBalanceThreshold;
    }
}
