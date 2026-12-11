package com.celer.emul;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * An in-memory AT session against {@link AT#doLoop}, with the same semantics as a TCP connection (no banner,
 * echo controlled by ATE). The emulator runs on its own thread; the test writes lines and reads the output.
 */
final class ModemSession implements AutoCloseable {

    private static final Pattern FINAL_RESULT =
        Pattern.compile("(?s).*\\r\\n(OK|ERROR|\\+CME ERROR: [^\\r]+|\\+CMS ERROR: [^\\r]+)\\r\\n$");

    private final PipedOutputStream toModem = new PipedOutputStream();
    private final BlockingQueue<Character> fromModem = new LinkedBlockingQueue<>();
    private final Thread loop;

    ModemSession() throws IOException {
        PipedInputStream modemInput = new PipedInputStream(toModem, 4096);
        OutputStream collector = new OutputStream() {
            @Override
            public void write(int value) {
                fromModem.add((char) value);
            }
        };
        PrintStream modemOutput = new PrintStream(collector, true, StandardCharsets.ISO_8859_1);
        loop = new Thread(() -> AT.doLoop(new InputStreamReader(modemInput, StandardCharsets.ISO_8859_1), modemOutput, false));
        loop.setDaemon(true);
        loop.start();
    }

    /** Sends a command line and returns the output up to and including the final result code. */
    String send(String command) throws Exception {
        write(command + "\r");
        return readUntilFinal(2000);
    }

    /** Sends raw characters (message text, Ctrl+Z, ESC) and returns the output up to the final result code. */
    String sendRaw(String characters) throws Exception {
        write(characters);
        return readUntilFinal(2000);
    }

    /** Sends a command that answers with the "> " prompt and returns the output up to the prompt. */
    String sendForPrompt(String command) throws Exception {
        write(command + "\r");
        StringBuilder output = new StringBuilder();
        long deadline = System.currentTimeMillis() + 2000;
        while (!output.toString().endsWith("> ") && System.currentTimeMillis() < deadline) {
            appendNext(output, deadline);
            if (FINAL_RESULT.matcher(output).matches()) {
                break;
            }
        }
        return output.toString();
    }

    /** Output received within the given time, without waiting for a final result code (used for URCs). */
    String readFor(long millis) throws InterruptedException {
        StringBuilder output = new StringBuilder();
        long deadline = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < deadline) {
            appendNext(output, deadline);
        }
        return output.toString();
    }

    private String readUntilFinal(long timeoutMs) throws InterruptedException {
        StringBuilder output = new StringBuilder();
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (!FINAL_RESULT.matcher(output).matches() && System.currentTimeMillis() < deadline) {
            appendNext(output, deadline);
        }
        return output.toString();
    }

    private void appendNext(StringBuilder output, long deadline) throws InterruptedException {
        Character next = fromModem.poll(Math.max(1, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
        if (next != null) {
            output.append(next);
        }
    }

    private void write(String text) throws IOException {
        toModem.write(text.getBytes(StandardCharsets.ISO_8859_1));
        toModem.flush();
    }

    @Override
    public void close() throws IOException {
        toModem.close();
        loop.interrupt();
    }
}
