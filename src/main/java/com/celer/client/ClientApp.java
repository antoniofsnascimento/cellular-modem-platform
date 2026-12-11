package com.celer.client;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Command-line client that exercises the modem end to end over the virtual serial port: initialisation, SIM and
 * registration, SMS configuration, the USSD balance service (success, unsupported code and timeout), the SMS
 * voting service fed by received messages, and resilient SMS confirmation under injected faults.
 *
 * <p>Usage: {@code ClientApp [port] [telemetry-file]} (defaults: {@code /tmp/ttyB}, {@code telemetry.json}).
 */
public final class ClientApp {

    private static final String PIN = "0000";
    private static final long USSD_TIMEOUT_MS = 8000;
    private static final long USSD_NO_ANSWER_TIMEOUT_MS = 4000;

    private final SerialModemDriver driver;
    private final TelemetryCollector telemetry;
    private final VotingService votingService = new VotingService("OPCAO_A", "OPCAO_B");
    private final UssdService ussdService = new UssdService(2.00);
    private final RetryPolicy retryPolicy = new RetryPolicy(3, 500);
    private double balance = -1;

    private ClientApp(SerialModemDriver driver) {
        this.driver = driver;
        this.telemetry = new TelemetryCollector(driver.portPath());
    }

    public static void main(String[] args) throws Exception {
        String portPath = args.length > 0 ? args[0] : "/tmp/ttyB";
        Path telemetryFile = Path.of(args.length > 1 ? args[1] : "telemetry.json");
        try (SerialModemDriver driver = new SerialModemDriver(portPath)) {
            driver.open();
            ClientApp client = new ClientApp(driver);
            client.run();
            client.report(telemetryFile);
        }
    }

    private void run() throws InterruptedException {
        section("1. Basic commands");
        send("ATE0");
        send("AT+CMEE=1");
        send("AT");
        send("ATI");

        section("2. SIM and network registration");
        unlockSim();
        awaitRegistration();
        send("AT+COPS?");
        send("AT+CSQ");
        send("AT+CGREG?");

        section("3. SMS configuration");
        send("AT+CMGF=1");
        send("AT+CSCA?");
        send("AT+CNMI=2,1,0,0,0");
        send("AT+CPMS?");

        section("4. USSD balance service");
        queryBalance();

        section("5. SMS voting service");
        receiveVotes(List.of(
            new String[] {"+351912345678", "OPCAO_A"},
            new String[] {"+351913333333", "opcao_b"},
            new String[] {"+351912345678", "OPCAO_B"},
            new String[] {"+351914444444", "OPCAO_C"}));
        send("AT+CMGL=\"ALL\"");

        section("6. Resilient SMS confirmation (fault injection p = 50 %, seed 7)");
        send("AT+FAULT=50,7");
        confirm("+351912345678", "Voto registado: OPCAO_A");
        confirm("+351913333333", "Voto registado: OPCAO_B");
        send("AT+FAULT=0");
    }

    private void unlockSim() throws InterruptedException {
        CommandResult status = send("AT+CPIN?");
        for (int attempt = 0; attempt < 10 && status.errorCode() == 14; attempt++) {
            Thread.sleep(500);
            status = send("AT+CPIN?");
        }
        if (status.response().contains("SIM PIN")) {
            send("AT+CPIN=" + PIN);
        }
    }

    private void awaitRegistration() throws InterruptedException {
        for (int poll = 0; poll < 12; poll++) {
            if (send("AT+CREG?").response().contains(",1")) {
                System.out.println("Registered on the home network.");
                return;
            }
            Thread.sleep(1000);
        }
        System.out.println("Network registration not completed.");
    }

    private void queryBalance() {
        UssdService.UssdReply answered = ussd("*#100#", USSD_TIMEOUT_MS);
        balance = answered.balance();
        System.out.printf("Balance: %.2f EUR%s%n", balance, ussdService.isBalanceCritical(balance) ? " (LOW BALANCE ALERT)" : "");
        ussd("*#123#", USSD_TIMEOUT_MS);
        ussd("*#000#", USSD_NO_ANSWER_TIMEOUT_MS);
    }

    private UssdService.UssdReply ussd(String code, long timeoutMs) {
        CommandResult result = driver.requestUssd(code, timeoutMs);
        log(result);
        UssdService.UssdReply reply = ussdService.interpret(result);
        System.out.println("  USSD " + code + " -> " + reply.outcome() + " (" + reply.detail() + ")");
        return reply;
    }

    /** Injects each message, reads it from the index announced by +CMTI, votes and frees the slot. */
    private void receiveVotes(List<String[]> messages) {
        for (String[] message : messages) {
            CommandResult injected = send("AT+INJECT=\"" + message[0] + "\",\"" + message[1] + "\"");
            OptionalInt index = SmsParser.cmtiIndex(injected.response());
            if (index.isEmpty()) {
                System.out.println("  No +CMTI received; message skipped.");
                continue;
            }
            CommandResult read = send("AT+CMGR=" + index.getAsInt());
            Optional<SmsParser.SmsMessage> sms = SmsParser.cmgr(index.getAsInt(), read.response());
            sms.ifPresent(parsed -> System.out.println("  Vote from " + parsed.sender() + ": " + votingService.processSms(parsed)));
            send("AT+CMGD=" + index.getAsInt());
        }
    }

    private void confirm(String number, String text) {
        CommandResult result = retryPolicy.execute(() -> {
            CommandResult attempt = driver.sendSms(number, text);
            log(attempt);
            return attempt;
        });
        System.out.println("  Confirmation to " + number + ": " + result.finalResult() + " after " + retryPolicy.lastAttempts() + " attempt(s)");
    }

    private void report(Path telemetryFile) throws java.io.IOException {
        TelemetryCollector.ServiceSnapshot services =
            new TelemetryCollector.ServiceSnapshot(votingService.getResults(), votingService.getTotalVotes(), balance);
        System.out.println();
        System.out.println(telemetry.summary(services));
        telemetry.exportToJson(telemetryFile, services);
        System.out.println("Telemetry written to " + telemetryFile);
    }

    private CommandResult send(String command) {
        CommandResult result = driver.execute(command);
        log(result);
        return result;
    }

    private void log(CommandResult result) {
        telemetry.record(result);
        System.out.printf("[%s] %s -> %s (%d ms)%n", result.success() ? " OK " : "FAIL", result.command(),
            result.response().replace("\r", "").replace("\n", " | "), result.latencyMs());
    }

    private static void section(String title) {
        System.out.println();
        System.out.println(">>> " + title);
    }
}
