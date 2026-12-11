package com.celer.client;

import com.fazecast.jSerialComm.SerialPort;
import com.fazecast.jSerialComm.SerialPortTimeoutException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * DTE side of the serial link: writes AT commands to a (virtual) serial port and collects the response up to the
 * final result code.
 *
 * <p>The port is read in semi-blocking mode with a 100 ms timeout, so short responses return as soon as their final
 * result code arrives while slow ones (SMS, USSD) are bounded by a per-command deadline.
 */
public final class SerialModemDriver implements AutoCloseable {

    static final long DEFAULT_TIMEOUT_MS = 5000;
    static final long SMS_TIMEOUT_MS = 10000;
    private static final long PROMPT_TIMEOUT_MS = 3000;

    private final String portPath;
    private SerialPort serialPort;
    private InputStream inputStream;
    private OutputStream outputStream;
    private final StringBuilder pending = new StringBuilder();

    public SerialModemDriver(String portPath) {
        this.portPath = portPath;
    }

    public String portPath() {
        return portPath;
    }

    public void open() {
        if (!new File(portPath).exists()) {
            throw new IllegalStateException("Serial port '" + portPath + "' not found. Start the socat bridge first "
                + "(socat pty,raw,echo=0,link=" + portPath + " tcp:127.0.0.1:2001).");
        }
        serialPort = SerialPort.getCommPort(portPath);
        serialPort.setBaudRate(115200);
        serialPort.setNumDataBits(8);
        serialPort.setNumStopBits(SerialPort.ONE_STOP_BIT);
        serialPort.setParity(SerialPort.NO_PARITY);
        serialPort.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, 100, 0);
        if (!serialPort.openPort()) {
            throw new IllegalStateException("Failed to open serial port " + portPath);
        }
        inputStream = serialPort.getInputStream();
        outputStream = serialPort.getOutputStream();
        discardStaleInput();
    }

    public CommandResult execute(String command) {
        return execute(command, DEFAULT_TIMEOUT_MS);
    }

    public CommandResult execute(String command, long timeoutMs) {
        ensureOpen();
        long start = System.currentTimeMillis();
        try {
            write(command + "\r");
            String response = readUntilFinalResult(start + timeoutMs);
            return resultOf(command, response, start);
        } catch (IOException ioFailure) {
            return CommandResult.failure(command, ioFailure.getMessage(), elapsed(start), CommandResult.NO_RESPONSE);
        }
    }

    /**
     * Sends a text-mode SMS: AT+CMGS, wait for the "&gt;" prompt, text terminated by Ctrl+Z.
     * An error returned instead of the prompt (e.g. +CMS ERROR: 331) is reported without sending the text.
     */
    public CommandResult sendSms(String number, String message) {
        ensureOpen();
        String command = "AT+CMGS=\"" + number + "\"";
        long start = System.currentTimeMillis();
        try {
            write(command + "\r");
            String beforePrompt = readUntilPromptOrFinalResult(start + PROMPT_TIMEOUT_MS);
            if (!beforePrompt.contains(">")) {
                return resultOf(command, beforePrompt, start);
            }
            write(message + "\u001A");
            String response = readUntilFinalResult(System.currentTimeMillis() + SMS_TIMEOUT_MS);
            return resultOf(command, response, start);
        } catch (IOException ioFailure) {
            return CommandResult.failure(command, ioFailure.getMessage(), elapsed(start), CommandResult.NO_RESPONSE);
        }
    }

    /**
     * Sends a USSD request and waits for the network answer, which the modem delivers as an unsolicited
     * +CUSD result code after the final OK. Without an answer within the timeout the result is {@code TIMEOUT}.
     */
    public CommandResult requestUssd(String code, long timeoutMs) {
        String command = "AT+CUSD=1,\"" + code + "\",15";
        long start = System.currentTimeMillis();
        CommandResult accepted = execute(command, timeoutMs);
        if (!accepted.success()) {
            return accepted;
        }
        try {
            String urc = readUntilLineStartingWith("+CUSD:", start + timeoutMs);
            if (urc == null) {
                return accepted.withUnsolicited("", false, CommandResult.TIMEOUT, elapsed(start));
            }
            boolean answered = urc.startsWith("+CUSD: 0") || urc.startsWith("+CUSD: 1");
            return accepted.withUnsolicited(urc, answered, answered ? "OK" : urc, elapsed(start));
        } catch (IOException ioFailure) {
            return CommandResult.failure(command, ioFailure.getMessage(), elapsed(start), CommandResult.NO_RESPONSE);
        }
    }

    public boolean isOpen() {
        return serialPort != null && serialPort.isOpen();
    }

    @Override
    public void close() {
        if (isOpen()) {
            serialPort.closePort();
        }
    }

    private CommandResult resultOf(String command, String rawResponse, long start) {
        return CommandResult.of(command, stripEcho(command, rawResponse), elapsed(start));
    }

    // With ATE1 the modem repeats the command line before the response.
    private static String stripEcho(String command, String response) {
        String trimmed = response.trim();
        return trimmed.startsWith(command) ? trimmed.substring(command.length()).trim() : trimmed;
    }

    private String readUntilFinalResult(long deadline) throws IOException {
        StringBuilder response = new StringBuilder();
        while (System.currentTimeMillis() < deadline) {
            String line = nextLine(deadline);
            if (line == null) {
                break;
            }
            response.append(line).append("\r\n");
            if (!CommandResult.NO_RESPONSE.equals(CommandResult.finalResultCode(line))) {
                break;
            }
        }
        return response.toString();
    }

    private String readUntilPromptOrFinalResult(long deadline) throws IOException {
        StringBuilder received = new StringBuilder();
        while (System.currentTimeMillis() < deadline) {
            fill();
            received.append(pending);
            pending.setLength(0);
            if (received.indexOf(">") >= 0
                || !CommandResult.NO_RESPONSE.equals(CommandResult.finalResultCode(received.toString()))) {
                break;
            }
            pause();
        }
        return received.toString();
    }

    private String readUntilLineStartingWith(String prefix, long deadline) throws IOException {
        while (System.currentTimeMillis() < deadline) {
            String line = nextLine(deadline);
            if (line == null) {
                return null;
            }
            if (line.startsWith(prefix)) {
                return line;
            }
        }
        return null;
    }

    /** Next non-empty line, or null when the deadline passes. */
    private String nextLine(long deadline) throws IOException {
        while (System.currentTimeMillis() < deadline) {
            int lineEnd = indexOfLineEnd();
            if (lineEnd >= 0) {
                String line = pending.substring(0, lineEnd).trim();
                pending.delete(0, lineEnd + 1);
                if (!line.isEmpty()) {
                    return line;
                }
                continue;
            }
            if (!fill()) {
                pause();
            }
        }
        return null;
    }

    private int indexOfLineEnd() {
        for (int position = 0; position < pending.length(); position++) {
            char character = pending.charAt(position);
            if (character == '\n' || character == '\r') {
                return position;
            }
        }
        return -1;
    }

    private boolean fill() throws IOException {
        byte[] buffer = new byte[1024];
        int count;
        try {
            count = inputStream.read(buffer);
        } catch (SerialPortTimeoutException noDataWithinReadTimeout) {
            count = 0;
        }
        if (count > 0) {
            pending.append(new String(buffer, 0, count, StandardCharsets.UTF_8));
            return true;
        }
        return false;
    }

    private void write(String text) throws IOException {
        pending.setLength(0);
        outputStream.write(text.getBytes(StandardCharsets.UTF_8));
        outputStream.flush();
    }

    private void discardStaleInput() {
        try {
            while (inputStream.available() > 0) {
                inputStream.read();
            }
        } catch (IOException ignored) {
            // A failure here only means there was nothing to discard.
        }
    }

    private void ensureOpen() {
        if (!isOpen()) {
            throw new IllegalStateException("Serial port not open");
        }
    }

    private static long elapsed(long start) {
        return System.currentTimeMillis() - start;
    }

    private static void pause() {
        try {
            Thread.sleep(10);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
