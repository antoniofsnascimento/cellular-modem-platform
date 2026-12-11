package com.celer.client;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.LongSummaryStatistics;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Structured log of every AT exchange (timestamp, port, command, response, final result, latency) and the summary
 * metrics derived from it: error rate, latency per command, SMS sent and received.
 *
 * <p>Numbers are written with {@link Locale#ROOT}, so the JSON is valid regardless of the system locale.
 */
public final class TelemetryCollector {

    /** Business state reported together with the metrics. */
    public record ServiceSnapshot(Map<String, Integer> votes, int totalVotes, double balance) { }

    private final List<CommandResult> records = Collections.synchronizedList(new ArrayList<>());
    private final Instant sessionStart = Instant.now();
    private final String port;

    public TelemetryCollector(String port) {
        this.port = port;
    }

    public void record(CommandResult result) {
        records.add(result);
    }

    public int totalCommands() {
        return records.size();
    }

    public double errorRate() {
        List<CommandResult> snapshot = snapshot();
        return snapshot.isEmpty() ? 0.0 : (double) snapshot.stream().filter(r -> !r.success()).count() / snapshot.size();
    }

    public LongSummaryStatistics latencyStatistics() {
        return snapshot().stream().mapToLong(CommandResult::latencyMs).summaryStatistics();
    }

    /** Latency statistics per command name (the command up to '=' or '?', e.g. AT+CMGS). */
    public Map<String, LongSummaryStatistics> latencyByCommand() {
        return snapshot().stream().collect(Collectors.groupingBy(r -> commandName(r.command()), TreeMap::new,
            Collectors.summarizingLong(CommandResult::latencyMs)));
    }

    public long smsSent() {
        return snapshot().stream().filter(r -> commandName(r.command()).equals("AT+CMGS") && r.success()).count();
    }

    /** Incoming messages announced by +CMTI or delivered by +CMT during the session. */
    public long smsReceived() {
        return snapshot().stream().filter(r -> r.response().contains("+CMTI:") || r.response().contains("+CMT:")).count();
    }

    public String summary(ServiceSnapshot services) {
        LongSummaryStatistics latency = latencyStatistics();
        StringBuilder text = new StringBuilder("TELEMETRY SUMMARY\n");
        text.append(String.format(Locale.ROOT, "Port:                 %s%n", port));
        text.append(String.format(Locale.ROOT, "Commands:             %d%n", records.size()));
        text.append(String.format(Locale.ROOT, "Error rate:           %.2f %%%n", errorRate() * 100));
        text.append(String.format(Locale.ROOT, "Latency avg/min/max:  %.1f / %d / %d ms%n",
            latency.getAverage(), latency.getCount() == 0 ? 0 : latency.getMin(), latency.getCount() == 0 ? 0 : latency.getMax()));
        text.append(String.format(Locale.ROOT, "SMS sent / received:  %d / %d%n", smsSent(), smsReceived()));
        text.append(String.format(Locale.ROOT, "Votes:                %s (total %d)%n", services.votes(), services.totalVotes()));
        text.append(String.format(Locale.ROOT, "Balance:              %.2f EUR%n", services.balance()));
        text.append("Latency per command (count, avg, max ms):\n");
        latencyByCommand().forEach((command, stats) -> text.append(String.format(Locale.ROOT, "  %-12s %3d %8.1f %6d%n",
            command, stats.getCount(), stats.getAverage(), stats.getMax())));
        return text.toString();
    }

    public void exportToJson(Path file, ServiceSnapshot services) throws IOException {
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            writer.write(toJson(services));
        }
    }

    String toJson(ServiceSnapshot services) {
        LongSummaryStatistics latency = latencyStatistics();
        StringBuilder json = new StringBuilder("{\n");
        json.append("  \"sessionStart\": ").append(quote(sessionStart.toString())).append(",\n");
        json.append("  \"port\": ").append(quote(port)).append(",\n");
        json.append("  \"totalCommands\": ").append(records.size()).append(",\n");
        json.append("  \"errorRate\": ").append(String.format(Locale.ROOT, "%.4f", errorRate())).append(",\n");
        json.append("  \"avgLatencyMs\": ").append(String.format(Locale.ROOT, "%.2f", latency.getAverage())).append(",\n");
        json.append("  \"maxLatencyMs\": ").append(latency.getCount() == 0 ? 0 : latency.getMax()).append(",\n");
        json.append("  \"smsSent\": ").append(smsSent()).append(",\n");
        json.append("  \"smsReceived\": ").append(smsReceived()).append(",\n");
        json.append("  \"balanceEur\": ").append(String.format(Locale.ROOT, "%.2f", services.balance())).append(",\n");
        json.append("  \"totalVotes\": ").append(services.totalVotes()).append(",\n");
        json.append("  \"votingResults\": {");
        json.append(new TreeMap<>(services.votes()).entrySet().stream()
            .map(entry -> "\n    " + quote(entry.getKey()) + ": " + entry.getValue())
            .collect(Collectors.joining(","))).append("\n  },\n");
        json.append("  \"latencyByCommand\": {");
        json.append(latencyByCommand().entrySet().stream()
            .map(entry -> String.format(Locale.ROOT, "\n    %s: {\"count\": %d, \"avgMs\": %.2f, \"maxMs\": %d}",
                quote(entry.getKey()), entry.getValue().getCount(), entry.getValue().getAverage(), entry.getValue().getMax()))
            .collect(Collectors.joining(","))).append("\n  },\n");
        json.append("  \"log\": [");
        json.append(snapshot().stream().map(this::logEntry).collect(Collectors.joining(","))).append("\n  ]\n}\n");
        return json.toString();
    }

    private String logEntry(CommandResult result) {
        return "\n    {\"timestamp\": " + quote(result.timestamp().toString())
            + ", \"port\": " + quote(port)
            + ", \"command\": " + quote(result.command())
            + ", \"response\": " + quote(result.response())
            + ", \"finalResult\": " + quote(result.finalResult())
            + ", \"latencyMs\": " + result.latencyMs()
            + ", \"success\": " + result.success() + "}";
    }

    private List<CommandResult> snapshot() {
        synchronized (records) {
            return new ArrayList<>(records);
        }
    }

    static String commandName(String command) {
        int end = command.length();
        for (char separator : new char[] {'=', '?'}) {
            int position = command.indexOf(separator);
            if (position > 0 && position < end) {
                end = position;
            }
        }
        return command.substring(0, end).toUpperCase(Locale.ROOT);
    }

    static String quote(String value) {
        StringBuilder escaped = new StringBuilder("\"");
        for (char character : value.toCharArray()) {
            switch (character) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (character < 0x20) {
                        escaped.append(String.format(Locale.ROOT, "\\u%04x", (int) character));
                    } else {
                        escaped.append(character);
                    }
                }
            }
        }
        return escaped.append('"').toString();
    }
}
