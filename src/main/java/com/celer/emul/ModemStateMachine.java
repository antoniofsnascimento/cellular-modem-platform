package com.celer.emul;

/**
 * Power-up, SIM and network registration lifecycle of the emulated modem.
 *
 * <pre>
 * BOOT --(fsm.boot.ms)--> PIN_REQUIRED --(AT+CPIN=&lt;correct PIN&gt;)--> REGISTRATION --(fsm.registration.ms)--> IDLE
 * </pre>
 *
 * <p>There is one modem per emulator process, so all TCP sessions share this state, as several applications
 * opening the same physical device would. Time-driven transitions are evaluated lazily whenever the state is read.
 */
public final class ModemStateMachine {

    public enum State {
        BOOT,
        PIN_REQUIRED,
        REGISTRATION,
        IDLE
    }

    public enum PinResult {
        ACCEPTED,
        SIM_BUSY,
        WRONG_PIN,
        NOT_REQUIRED
    }

    private State state = State.BOOT;
    private long stateEnteredAt = System.currentTimeMillis();

    public synchronized State current() {
        advanceTimedTransitions();
        return state;
    }

    public synchronized boolean isSimReady() {
        State now = current();
        return now == State.REGISTRATION || now == State.IDLE;
    }

    public synchronized boolean isRegistered() {
        return current() == State.IDLE;
    }

    public synchronized PinResult enterPin(String pin) {
        State now = current();
        if (now == State.BOOT) {
            return PinResult.SIM_BUSY;
        }
        if (now != State.PIN_REQUIRED) {
            return PinResult.NOT_REQUIRED;
        }
        if (!EmulatorConfig.get().simPin().equals(pin)) {
            return PinResult.WRONG_PIN;
        }
        enter(State.REGISTRATION);
        return PinResult.ACCEPTED;
    }

    /** Power cycle (AT+CFUN=1,1): the SIM storage survives, the security and radio state does not. */
    public synchronized void restart() {
        enter(State.BOOT);
    }

    /** 27.007 registration status: 0 not registered, 1 registered (home), 2 searching. */
    public synchronized int registrationStatus() {
        return switch (current()) {
            case REGISTRATION -> 2;
            case IDLE -> 1;
            default -> 0;
        };
    }

    private void advanceTimedTransitions() {
        long elapsed = System.currentTimeMillis() - stateEnteredAt;
        EmulatorConfig config = EmulatorConfig.get();
        if (state == State.BOOT && elapsed >= config.bootDurationMs()) {
            enter(State.PIN_REQUIRED);
        } else if (state == State.REGISTRATION && elapsed >= config.registrationDurationMs()) {
            enter(State.IDLE);
        }
    }

    private void enter(State next) {
        state = next;
        stateEnteredAt = System.currentTimeMillis();
    }
}
