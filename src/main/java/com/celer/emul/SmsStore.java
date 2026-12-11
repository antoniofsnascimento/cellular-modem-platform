package com.celer.emul;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;

/**
 * SIM message storage ("SM") with a fixed number of slots, as defined for text mode in 3GPP TS 27.005.
 *
 * <p>New messages take the lowest free index (1..capacity). Reading a "REC UNREAD" message, either with
 * AT+CMGR or AT+CMGL, reports the original status and then changes it to "REC READ".
 */
public final class SmsStore {

    public static final String REC_UNREAD = "REC UNREAD";
    public static final String REC_READ = "REC READ";
    public static final String STO_UNSENT = "STO UNSENT";
    public static final String STO_SENT = "STO SENT";
    public static final String ALL = "ALL";

    private static final DateTimeFormatter SCTS = DateTimeFormatter.ofPattern("yy/MM/dd,HH:mm:ss+00");

    /** A stored message as reported to the TE: index, status at the time of the report, address, timestamp, text. */
    public record Entry(int index, String status, String address, String timestamp, String text) { }

    private final TreeMap<Integer, Entry> slots = new TreeMap<>();

    public synchronized int capacity() {
        return EmulatorConfig.get().smsCapacity();
    }

    public synchronized int used() {
        return slots.size();
    }

    /** Stores a message and returns its index, or -1 when the storage is full. */
    public synchronized int store(String status, String address, String text) {
        for (int index = 1; index <= capacity(); index++) {
            if (!slots.containsKey(index)) {
                slots.put(index, new Entry(index, status, address, LocalDateTime.now().format(SCTS), text));
                return index;
            }
        }
        return -1;
    }

    /** Reads one message, reporting its current status and marking it read if it was unread. */
    public synchronized Optional<Entry> read(int index) {
        Entry entry = slots.get(index);
        if (entry == null) {
            return Optional.empty();
        }
        markRead(entry);
        return Optional.of(entry);
    }

    /** Lists the messages with the given status ("ALL" for every message), marking unread ones as read. */
    public synchronized List<Entry> list(String statusFilter) {
        List<Entry> listed = new ArrayList<>();
        for (Entry entry : new ArrayList<>(slots.values())) {
            if (ALL.equals(statusFilter) || entry.status().equals(statusFilter)) {
                listed.add(entry);
                markRead(entry);
            }
        }
        return listed;
    }

    /**
     * Deletes messages according to the AT+CMGD delete flag: 0 the given index, 1 all read, 2 read and sent,
     * 3 read, sent and unsent, 4 all. Returns false when flag 0 points to an empty slot.
     */
    public synchronized boolean delete(int index, int deleteFlag) {
        if (deleteFlag == 0) {
            return slots.remove(index) != null;
        }
        slots.values().removeIf(entry -> matchesDeleteFlag(entry.status(), deleteFlag));
        return true;
    }

    public synchronized void clear() {
        slots.clear();
    }

    private void markRead(Entry entry) {
        if (REC_UNREAD.equals(entry.status())) {
            slots.put(entry.index(), new Entry(entry.index(), REC_READ, entry.address(), entry.timestamp(), entry.text()));
        }
    }

    private static boolean matchesDeleteFlag(String status, int deleteFlag) {
        return switch (deleteFlag) {
            case 1 -> REC_READ.equals(status);
            case 2 -> REC_READ.equals(status) || STO_SENT.equals(status);
            case 3 -> !REC_UNREAD.equals(status);
            default -> true;
        };
    }
}
