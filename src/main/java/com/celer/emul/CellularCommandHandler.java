package com.celer.emul;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stateful 3GPP TS 27.007 / TS 27.005 commands of the emulator: SIM and registration, error reporting, text-mode
 * SMS storage and transfer, USSD, and the test hooks used to inject incoming messages and transmission faults.
 *
 * <p>The original CelerSMS parser in {@link AT} keeps handling the stateless Hayes commands (ATI, ATS, ATV, ATZ,
 * identification commands). This class receives every command line first and reports whether it handled it.
 */
final class CellularCommandHandler {

    static final ModemStateMachine MODEM = new ModemStateMachine();
    static final SmsStore SMS_STORE = new SmsStore();

    private static final String BALANCE_CODE = "*#100#";
    private static final String NO_ANSWER_CODE = "*#000#";
    private static final Pattern QUOTED = Pattern.compile("\"([^\"]*)\"");
    private static final Pattern INJECT = Pattern.compile("(?i)AT\\+INJECT=\"([^\"]*)\",\"(.*)\"\\s*");
    private static final Pattern USSD_SET = Pattern.compile("(?i)AT\\+CUSD=(\\d)(?:,\"([^\"]*)\"(?:,(\\d+))?)?\\s*");
    private static final Pattern DIAL_STRING = Pattern.compile("[0-9*#+]+");
    private static final Map<Integer, String> CME_TEXT = Map.of(
        3, "operation not allowed",
        4, "operation not supported",
        10, "SIM not inserted",
        11, "SIM PIN required",
        14, "SIM busy",
        16, "incorrect password",
        30, "no network service",
        515, "USSD not supported");

    private static volatile String smscAddress = "+351910000000";
    private static int messageReference;
    private static int faultPercent;
    private static Random faultRandom = new Random();

    /** Per-connection settings; the modem state, SIM storage and SMSC are shared by all connections. */
    static final class Session {
        boolean echo = true;
        int cmee;
        boolean textMode = true;
        int cnmiMt = 1;
        int cregN;
        int cgregN;
        int cusdN;
    }

    private final Session session;
    private final BufferedReader in;
    private final PrintStream out;

    CellularCommandHandler(Session session, BufferedReader in, PrintStream out) {
        this.session = session;
        this.in = in;
        this.out = out;
    }

    /** Resets the shared modem to its power-on state with an empty SIM storage (used by tests). */
    static synchronized void resetModem() {
        MODEM.restart();
        SMS_STORE.clear();
        smscAddress = "+351910000000";
        messageReference = 0;
        faultPercent = 0;
        faultRandom = new Random();
    }

    /** Handles the command line and returns true, or returns false to let the original parser process it. */
    boolean handle(String line) throws IOException {
        String upper = line.toUpperCase(Locale.ROOT).trim();
        if (upper.equals("ATZ") || upper.equals("ATZ0") || upper.equals("ATZ1")) {
            resetSession();
            return false; // the original parser resets the Hayes settings and answers OK
        }
        if (upper.equals("ATE") || upper.equals("ATE0") || upper.equals("ATE1")) {
            session.echo = upper.endsWith("1");
            return ok();
        }
        applyCommandLatency(upper);
        if (upper.startsWith("AT+CMEE")) return handleCmee(upper);
        if (upper.startsWith("AT+CPIN?") || upper.startsWith("AT+CPIN=") && !upper.equals("AT+CPIN=?")) return handleCpin(line, upper);
        if (upper.startsWith("AT+CFUN")) return handleCfun(upper);
        if (upper.startsWith("AT+CREG") && !upper.equals("AT+CREG=?")) return handleRegistration(upper, "+CREG", true);
        if (upper.startsWith("AT+CGREG")) return handleRegistration(upper, "+CGREG", false);
        if (upper.equals("AT+CSQ")) return handleCsq();
        if (upper.equals("AT+COPS?")) return handleCops();
        if (upper.equals("AT+CMGF?") || upper.equals("AT+CMGF=0") || upper.equals("AT+CMGF=1")) return handleCmgf(upper);
        if (upper.startsWith("AT+CSCA")) return handleCsca(line, upper);
        if (upper.startsWith("AT+CPMS")) return handleCpms(upper);
        if (upper.startsWith("AT+CMGL")) return handleCmgl(line, upper);
        if (upper.startsWith("AT+CMGR=")) return handleCmgr(upper);
        if (upper.startsWith("AT+CMGD=") && !upper.equals("AT+CMGD=?")) return handleCmgd(upper);
        if (upper.startsWith("AT+CMGW") && session.textMode) return handleCmgw(line);
        if (upper.startsWith("AT+CMGS=") && !upper.equals("AT+CMGS=?") && session.textMode) return handleCmgs(line);
        if (upper.startsWith("AT+CUSD")) return handleCusd(line, upper);
        if (upper.startsWith("AT+INJECT=")) return handleInject(line);
        if (upper.startsWith("AT+FAULT")) return handleFault(upper);
        return false;
    }


    /**
     * Applies the latency of the latency table before the response. AT+CMGS and AT+CUSD apply theirs later (after
     * the message text, and between OK and the network answer); the test hooks and unknown commands have none here.
     */
    private static void applyCommandLatency(String upper) {
        String key = latencyKey(upper);
        if (key != null) {
            EmulatorConfig.get().applyLatency(key);
        }
    }

    private static String latencyKey(String upper) {
        if (upper.startsWith("AT+CMGS") || upper.startsWith("AT+CUSD") || upper.startsWith("AT+INJECT") || upper.startsWith("AT+FAULT")) {
            return null;
        }
        for (String key : new String[] {"CSQ", "CMGL", "CMGR", "CMGD", "CMGW"}) {
            if (upper.startsWith("AT+" + key)) {
                return key;
            }
        }
        for (String prefix : new String[] {"ATE", "AT+CMEE", "AT+CPIN", "AT+CFUN", "AT+CREG", "AT+CGREG", "AT+COPS", "AT+CMGF", "AT+CSCA", "AT+CPMS"}) {
            if (upper.startsWith(prefix)) {
                return "default";
            }
        }
        return null;
    }

    private void resetSession() {
        session.cmee = 0;
        session.cregN = 0;
        session.cgregN = 0;
        session.cusdN = 0;
    }

    private boolean handleCmee(String upper) {
        if (upper.equals("AT+CMEE?")) return info("+CMEE: " + session.cmee);
        if (upper.equals("AT+CMEE=?")) return info("+CMEE: (0-2)");
        Integer mode = parameter(upper, "AT+CMEE=");
        if (mode == null || mode > 2) return error();
        session.cmee = mode;
        return ok();
    }

    private boolean handleCpin(String line, String upper) {
        if (upper.equals("AT+CPIN?")) {
            return switch (MODEM.current()) {
                case BOOT -> cmeError(14);
                case PIN_REQUIRED -> info("+CPIN: SIM PIN");
                default -> info("+CPIN: READY");
            };
        }
        String pin = line.substring("AT+CPIN=".length()).replace("\"", "").trim();
        return switch (MODEM.enterPin(pin)) {
            case ACCEPTED -> {
                AT.logServer("FSM", "PIN accepted -> REGISTRATION");
                yield ok();
            }
            case SIM_BUSY -> cmeError(14);
            case WRONG_PIN -> cmeError(16);
            case NOT_REQUIRED -> cmeError(3);
        };
    }

    private boolean handleCfun(String upper) {
        if (upper.equals("AT+CFUN?")) return info("+CFUN: 1");
        if (upper.equals("AT+CFUN=?")) return info("+CFUN: (1),(0-1)");
        if (upper.equals("AT+CFUN=1,1")) {
            MODEM.restart();
            AT.logServer("FSM", "Restart requested (AT+CFUN=1,1) -> BOOT");
            return ok();
        }
        return upper.equals("AT+CFUN=1") ? ok() : error();
    }

    private boolean handleRegistration(String upper, String prefix, boolean circuitSwitched) {
        String command = "AT" + prefix;
        if (upper.equals(command + "?")) {
            int mode = circuitSwitched ? session.cregN : session.cgregN;
            return info(prefix + ": " + mode + "," + MODEM.registrationStatus());
        }
        if (upper.equals(command + "=?")) return info(prefix + ": (0-1)");
        Integer mode = parameter(upper, command + "=");
        if (mode == null || mode > 1) return error();
        if (circuitSwitched) session.cregN = mode; else session.cgregN = mode;
        return ok();
    }

    private boolean handleCsq() {
        return info(MODEM.isRegistered() ? "+CSQ: 21,0" : "+CSQ: 99,99");
    }

    private boolean handleCops() {
        return switch (MODEM.current()) {
            case BOOT -> cmeError(14);
            case IDLE -> info("+COPS: 0,0,\"OpenTelecom\",7");
            default -> info("+COPS: 0");
        };
    }


    private boolean handleCmgf(String upper) {
        if (upper.equals("AT+CMGF?")) return info("+CMGF: " + (session.textMode ? 1 : 0));
        session.textMode = upper.endsWith("1");
        return ok();
    }

    private boolean handleCsca(String line, String upper) {
        if (upper.equals("AT+CSCA=?")) return ok();
        if (!simReadyForSms()) return true;
        if (upper.equals("AT+CSCA?")) return info("+CSCA: \"" + smscAddress + "\",145");
        Matcher quoted = QUOTED.matcher(line);
        if (!quoted.find() || !DIAL_STRING.matcher(quoted.group(1)).matches()) return cmsError(304);
        smscAddress = quoted.group(1);
        return ok();
    }

    private boolean handleCpms(String upper) {
        if (upper.equals("AT+CPMS=?")) return info("+CPMS: (\"SM\"),(\"SM\"),(\"SM\")");
        if (!simReadyForSms()) return true;
        String usage = SMS_STORE.used() + "," + SMS_STORE.capacity();
        if (upper.equals("AT+CPMS?")) {
            return info("+CPMS: \"SM\"," + usage + ",\"SM\"," + usage + ",\"SM\"," + usage);
        }
        if (!upper.startsWith("AT+CPMS=") || upper.replace("\"SM\"", "").replace(",", "").length() != "AT+CPMS=".length()) {
            return cmsError(302);
        }
        return info("+CPMS: " + usage + "," + usage + "," + usage);
    }

    private boolean handleCmgl(String line, String upper) {
        if (upper.equals("AT+CMGL=?")) {
            return info("+CMGL: (\"REC UNREAD\",\"REC READ\",\"STO UNSENT\",\"STO SENT\",\"ALL\")");
        }
        if (!simReadyForSms()) return true;
        String filter = upper.equals("AT+CMGL") ? SmsStore.REC_UNREAD : statusFilter(line.substring("AT+CMGL=".length()));
        if (filter == null) return cmsError(305);
        List<SmsStore.Entry> entries = SMS_STORE.list(filter);
        StringBuilder listing = new StringBuilder();
        for (SmsStore.Entry entry : entries) {
            listing.append("\r\n+CMGL: ").append(entry.index()).append(",\"").append(entry.status()).append("\",\"")
                .append(entry.address()).append("\",,\"").append(entry.timestamp()).append("\"\r\n").append(entry.text());
        }
        if (!entries.isEmpty()) {
            listing.append("\r\n");
        }
        AT.logServer("TX", entries.size() + " message(s) listed with filter " + filter);
        out.print(listing);
        return ok();
    }

    private boolean handleCmgr(String upper) {
        if (upper.equals("AT+CMGR=?")) return ok();
        if (!simReadyForSms()) return true;
        Integer index = parameter(upper, "AT+CMGR=");
        if (index == null) return cmsError(321);
        Optional<SmsStore.Entry> entry = SMS_STORE.read(index);
        if (entry.isEmpty()) return cmsError(321);
        SmsStore.Entry message = entry.get();
        out.print("\r\n+CMGR: \"" + message.status() + "\",\"" + message.address() + "\",,\"" + message.timestamp() + "\"\r\n" + message.text() + "\r\n");
        AT.logServer("TX", "+CMGR: " + index + " (" + message.status() + ")");
        return ok();
    }

    private boolean handleCmgd(String upper) {
        if (!simReadyForSms()) return true;
        String[] fields = upper.substring("AT+CMGD=".length()).split(",");
        Integer index = number(fields[0]);
        Integer deleteFlag = fields.length > 1 ? number(fields[1]) : Integer.valueOf(0);
        if (index == null || deleteFlag == null || deleteFlag > 4) return cmsError(321);
        if (!SMS_STORE.delete(index, deleteFlag)) return cmsError(321);
        AT.logServer("STORE", "Deleted index " + index + " (flag " + deleteFlag + "), used " + SMS_STORE.used());
        return ok();
    }

    private boolean handleCmgw(String line) throws IOException {
        if (!simReadyForSms()) return true;
        Matcher quoted = QUOTED.matcher(line);
        String address = quoted.find() ? quoted.group(1) : "";
        out.print("\r\n> ");
        String body = readMessageBody();
        if (body == null) return ok();
        if (body.length() > 160) return cmsError(305);
        int index = SMS_STORE.store(SmsStore.STO_UNSENT, address, body);
        if (index < 0) return cmsError(322);
        AT.logServer("STORE", "Message written at index " + index + " (STO UNSENT)");
        return info("+CMGW: " + index);
    }

    private boolean handleCmgs(String line) throws IOException {
        if (!simReadyForSms()) return true;
        if (!MODEM.isRegistered()) return cmsError(331);
        Matcher quoted = QUOTED.matcher(line);
        if (!quoted.find() || !DIAL_STRING.matcher(quoted.group(1)).matches()) return cmsError(305);
        String destination = quoted.group(1);
        out.print("\r\n> ");
        String body = readMessageBody();
        if (body == null) return ok();
        if (body.length() > 160) return cmsError(305);
        EmulatorConfig.get().applyLatency("CMGS");
        if (injectFault()) {
            AT.logServer("FAULT", "AT+CMGS to " + destination + " failed by fault injection");
            return cmsError(500);
        }
        int reference = nextMessageReference();
        int index = SMS_STORE.store(SmsStore.STO_SENT, destination, body);
        AT.logServer("STORE", "Sent to " + destination + " (MR " + reference + ")" + (index > 0 ? " stored at index " + index : ", storage full, not stored"));
        return info("+CMGS: " + reference);
    }


    private boolean handleCusd(String line, String upper) {
        if (upper.equals("AT+CUSD?")) return info("+CUSD: " + session.cusdN);
        if (upper.equals("AT+CUSD=?")) return info("+CUSD: (0-2)");
        Matcher request = USSD_SET.matcher(line.trim());
        if (!request.matches() || Integer.parseInt(request.group(1)) > 2) return cmeError(3);
        int mode = Integer.parseInt(request.group(1));
        String code = request.group(2);
        if (mode == 2) return ok();
        session.cusdN = mode;
        if (code == null) return ok();
        if (!networkReadyForUssd()) return true;
        if (!DIAL_STRING.matcher(code).matches()) return cmeError(3);
        if (!BALANCE_CODE.equals(code) && !NO_ANSWER_CODE.equals(code)) return cmeError(515);
        ok();
        if (NO_ANSWER_CODE.equals(code)) {
            AT.logServer("USSD", code + " sent; the network does not answer");
            return true;
        }
        long delay = EmulatorConfig.get().applyLatency("CUSD");
        String answer = "+CUSD: 0,\"Saldo: " + EmulatorConfig.get().ussdBalance() + " EUR (Validade: 31/12/2026)\",15";
        AT.logServer("URC", answer + " after " + delay + " ms");
        if (session.cusdN == 1) {
            out.print("\r\n" + answer + "\r\n");
        }
        return true;
    }


    private boolean handleInject(String line) {
        if (!simReadyForSms()) return true;
        if (!MODEM.isRegistered()) return cmsError(331);
        Matcher injected = INJECT.matcher(line.trim());
        if (!injected.matches()) return cmsError(305);
        String sender = injected.group(1);
        String text = injected.group(2);
        if (session.cnmiMt >= 2) {
            out.print("\r\n+CMT: \"" + sender + "\",,\"" + java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yy/MM/dd,HH:mm:ss+00")) + "\"\r\n" + text + "\r\n");
            AT.logServer("URC", "+CMT delivered directly (CNMI mt=" + session.cnmiMt + ")");
            return ok();
        }
        int index = SMS_STORE.store(SmsStore.REC_UNREAD, sender, text);
        if (index < 0) {
            AT.logServer("STORE", "Incoming SMS rejected: storage full");
            return cmsError(322);
        }
        if (session.cnmiMt == 1) {
            out.print("\r\n+CMTI: \"SM\"," + index + "\r\n");
        }
        AT.logServer("URC", "Incoming SMS stored at index " + index + " (CNMI mt=" + session.cnmiMt + ")");
        return ok();
    }

    private boolean handleFault(String upper) {
        if (upper.equals("AT+FAULT?")) return info("+FAULT: " + faultPercent);
        String[] fields = upper.substring("AT+FAULT=".length()).split(",");
        Integer percent = number(fields[0]);
        if (percent == null || percent > 100) return error();
        synchronized (CellularCommandHandler.class) {
            faultPercent = percent;
            faultRandom = fields.length > 1 && number(fields[1]) != null ? new Random(number(fields[1])) : new Random();
        }
        AT.logServer("FAULT", "AT+CMGS failure probability set to " + percent + "%");
        return ok();
    }


    private boolean simReadyForSms() {
        return switch (MODEM.current()) {
            case BOOT -> !cmsError(314);
            case PIN_REQUIRED -> !cmsError(311);
            default -> true;
        };
    }

    private boolean networkReadyForUssd() {
        return switch (MODEM.current()) {
            case BOOT -> !cmeError(14);
            case PIN_REQUIRED -> !cmeError(11);
            case REGISTRATION -> !cmeError(30);
            case IDLE -> true;
        };
    }

    /**
     * Reads the text after the "> " prompt: Ctrl+Z (0x1A) sends, ESC (0x1B) cancels and returns null.
     * With echo on (ATE1) the text is echoed and each new line gets a new prompt, as in a physical modem.
     */
    private String readMessageBody() throws IOException {
        StringBuilder body = new StringBuilder();
        int character;
        while ((character = in.read()) != -1) {
            if (character == 0x1A) {
                discardTrailingLineEnd();
                return body.toString();
            }
            if (character == 0x1B) {
                return null;
            }
            if (character == '\r' || character == '\n') {
                if (body.length() > 0) body.append('\n');
                if (session.echo && character == '\r') out.print("\r\n> ");
            } else {
                body.append((char) character);
                if (session.echo) out.print((char) character);
            }
            if (session.echo) out.flush();
        }
        return null;
    }

    // Some terminals send CR after Ctrl+Z; it must not be taken as an empty command.
    private void discardTrailingLineEnd() throws IOException {
        if (in.ready()) {
            in.mark(1);
            int next = in.read();
            if (next != '\r' && next != '\n') {
                in.reset();
            }
        }
    }

    private static synchronized boolean injectFault() {
        return faultPercent > 0 && faultRandom.nextInt(100) < faultPercent;
    }

    private static synchronized int nextMessageReference() {
        messageReference = messageReference % 255 + 1;
        return messageReference;
    }

    private static String statusFilter(String argument) {
        String value = argument.replace("\"", "").trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "REC UNREAD", "0" -> SmsStore.REC_UNREAD;
            case "REC READ", "1" -> SmsStore.REC_READ;
            case "STO UNSENT", "2" -> SmsStore.STO_UNSENT;
            case "STO SENT", "3" -> SmsStore.STO_SENT;
            case "ALL", "4" -> SmsStore.ALL;
            default -> null;
        };
    }

    private static Integer parameter(String upper, String prefix) {
        return upper.startsWith(prefix) ? number(upper.substring(prefix.length())) : null;
    }

    private static Integer number(String text) {
        String trimmed = text.trim();
        if (trimmed.isEmpty() || trimmed.length() > 9 || !trimmed.chars().allMatch(Character::isDigit)) {
            return null;
        }
        return Integer.valueOf(trimmed);
    }

    private boolean info(String response) {
        out.print("\r\n" + response + "\r\n");
        AT.logServer("TX", response);
        return ok();
    }

    private boolean ok() {
        out.print("\r\nOK\r\n");
        return true;
    }

    private boolean error() {
        out.print("\r\nERROR\r\n");
        AT.logServer("TX", "ERROR");
        return true;
    }

    /** +CME ERROR according to AT+CMEE: 0 plain ERROR, 1 numeric code, 2 verbose text. */
    private boolean cmeError(int code) {
        String result = switch (session.cmee) {
            case 1 -> "+CME ERROR: " + code;
            case 2 -> "+CME ERROR: " + CME_TEXT.getOrDefault(code, "unknown");
            default -> "ERROR";
        };
        out.print("\r\n" + result + "\r\n");
        AT.logServer("TX", result + " (CME " + code + ")");
        return true;
    }

    private boolean cmsError(int code) {
        out.print("\r\n+CMS ERROR: " + code + "\r\n");
        AT.logServer("TX", "+CMS ERROR: " + code);
        return true;
    }
}
