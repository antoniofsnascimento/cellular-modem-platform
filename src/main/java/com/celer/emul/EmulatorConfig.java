package com.celer.emul;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Emulator parameters: FSM timing, SIM PIN, SMS storage capacity and the per-command latency table.
 *
 * <p>Defaults come from the classpath resource {@code at-emulator.properties}. A file given by the system
 * property {@code at.config} overrides them, and individual system properties with the same keys override both,
 * so experiments and tests can change one value without editing the file.
 */
public final class EmulatorConfig {

    static final String RESOURCE = "at-emulator.properties";
    private static volatile EmulatorConfig current = load();

    private final Properties values;

    private EmulatorConfig(Properties values) {
        this.values = values;
    }

    public static EmulatorConfig get() {
        return current;
    }

    /** Reloads the configuration, e.g. after a test changes system properties. */
    public static void reload() {
        current = load();
    }

    public long bootDurationMs() {
        return longValue("fsm.boot.ms", 2000);
    }

    public long registrationDurationMs() {
        return longValue("fsm.registration.ms", 5000);
    }

    public String simPin() {
        return values.getProperty("sim.pin", "0000").trim();
    }

    public int smsCapacity() {
        return (int) longValue("sms.capacity", 20);
    }

    /** Balance returned by the USSD balance service (*#100#), in EUR. */
    public String ussdBalance() {
        return values.getProperty("ussd.balance", "5.40").trim();
    }

    /**
     * Latency range in milliseconds for a command key (for example {@code CMGS}); falls back to {@code default}.
     * The range is multiplied by {@code latency.scale}, which tests set to 0.
     */
    public long[] latencyRange(String commandKey) {
        String raw = values.getProperty("latency." + commandKey, values.getProperty("latency.default", "20,50"));
        String[] bounds = raw.split(",");
        double scale = Double.parseDouble(values.getProperty("latency.scale", "1").trim());
        long min = Math.round(Long.parseLong(bounds[0].trim()) * scale);
        long max = Math.round(Long.parseLong(bounds[bounds.length - 1].trim()) * scale);
        return new long[] {min, Math.max(min, max)};
    }

    /** Sleeps for a random duration inside the latency range of the command and returns the duration. */
    public long applyLatency(String commandKey) {
        long[] range = latencyRange(commandKey);
        long delay = range[0] + (range[1] > range[0] ? ThreadLocalRandom.current().nextLong(range[1] - range[0] + 1) : 0);
        if (delay > 0) {
            try {
                Thread.sleep(delay);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        return delay;
    }

    private long longValue(String key, long fallback) {
        String raw = values.getProperty(key);
        return raw == null ? fallback : Long.parseLong(raw.trim());
    }

    private static EmulatorConfig load() {
        Properties merged = new Properties();
        try (InputStream defaults = EmulatorConfig.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (defaults != null) {
                merged.load(defaults);
            }
        } catch (IOException ignored) {
            // The built-in fallbacks of each accessor apply when the resource is unavailable.
        }
        String externalFile = System.getProperty("at.config");
        if (externalFile != null) {
            try (Reader reader = Files.newBufferedReader(Path.of(externalFile), StandardCharsets.UTF_8)) {
                merged.load(reader);
            } catch (IOException unreadable) {
                throw new IllegalStateException("Cannot read emulator configuration " + externalFile, unreadable);
            }
        }
        for (String key : merged.stringPropertyNames().toArray(new String[0])) {
            String override = System.getProperty(key);
            if (override != null) {
                merged.setProperty(key, override);
            }
        }
        for (String key : new String[] {"latency.scale", "fsm.boot.ms", "fsm.registration.ms", "sim.pin", "sms.capacity", "ussd.balance"}) {
            String override = System.getProperty(key);
            if (override != null) {
                merged.setProperty(key, override);
            }
        }
        return new EmulatorConfig(merged);
    }
}
