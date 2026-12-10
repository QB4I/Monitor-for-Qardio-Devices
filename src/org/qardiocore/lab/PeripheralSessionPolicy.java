package org.qardiocore.lab;

/** Pure logical-session state machine shared by peripheral transport owners. */
public final class PeripheralSessionPolicy {
    public interface Clock { long elapsedRealtimeMs(); }

    public enum Family {
        // Owner-observed 1-3 minute wait plus margin; not a verified protocol duration.
        THERMOMETER("THERMOMETER", 240_000L),
        ARM("QARDIOARM_LEGACY", 300_000L),
        ARM2("QARDIOARM2", 300_000L),
        BASE2("BASE", 300_000L);

        public final String displayName;
        private final long idleTimeoutMs;
        Family(String displayName, long timeout) { this.displayName = displayName; this.idleTimeoutMs = timeout; }
        public long idleTimeoutMs() { return idleTimeoutMs; }
        public static Family from(String value) {
            if (value == null) throw new IllegalArgumentException("Peripheral family required");
            String v = value.trim().toUpperCase(java.util.Locale.ROOT);
            if (v.equals("THERMOMETER") || v.equals("QARDIOTEMP") || v.equals("TD1261")) return THERMOMETER;
            if (v.equals("ARM") || v.equals("QARDIOARM") || v.equals("QARDIOARM_LEGACY")) return ARM;
            if (v.equals("ARM2") || v.equals("QARDIOARM2")) return ARM2;
            if (v.equals("BASE") || v.equals("BASE2") || v.equals("QARDIOBASE") || v.equals("QARDIOBASE2")) return BASE2;
            throw new IllegalArgumentException("Unsupported peripheral family: " + value);
        }
    }

    public enum State {
        IDLE, SCANNING, CONNECTING, READY, WAITING_FOR_DEVICE, MEASURING,
        RESULT_RECEIVED, TEMPORARILY_DISCONNECTED, RECONNECTING, SESSION_COMPLETE, ERROR
    }

    public enum Activity { USER_ACTION, VALID_RESULT, VALID_DEVICE_STATE }

    public enum EndReason {
        NONE(false),
        UNEXPECTED_DISCONNECT(true), CONNECT_TIMEOUT(true), GATT_OPERATION_TIMEOUT(true),
        SCAN_FAILED(true), CONNECT_REJECTED(true), MEASUREMENT_INTERRUPTED(true),
        USER_STOP(false), IDLE_TIMEOUT(false), SESSION_COMPLETED(false), RESET_COMPLETED(false),
        RESET_TRANSACTION_UNCERTAIN(false), BASE_TRANSACTION_UNCERTAIN(false),
        PERMISSION_REVOKED(false), IDENTITY_MISMATCH(false), PROTOCOL_FAILURE(false),
        PERSISTENCE_FAILURE(false), CALLBACK_OVERFLOW(false), SERVICE_DESTROYED(false);

        private final boolean recoverable;
        EndReason(boolean recoverable) { this.recoverable = recoverable; }
        public boolean recoverable() { return recoverable; }
    }

    public static final class Snapshot {
        public final String family;
        public final State state;
        public final String logicalSessionId;
        /** -1 while an explicitly active Arm attempt suspends the idle timeout; otherwise nonnegative. */
        public final long remainingMs;
        public final boolean transportConnected, measurementActive;
        public final EndReason lastEndReason;
        public final int reconnectAttempt, connectionGeneration;

        private Snapshot(PeripheralSessionPolicy p, long now) {
            family = p.family.displayName;
            state = p.state;
            logicalSessionId = p.logicalSessionId;
            remainingMs = p.terminal ? 0L : p.measurementActive ? -1L : Math.max(0L, p.deadlineMs - now);
            transportConnected = p.transportConnected;
            measurementActive = p.measurementActive;
            lastEndReason = p.lastEndReason;
            reconnectAttempt = p.reconnectAttempt;
            connectionGeneration = p.connectionGeneration;
        }
    }

    private static final long[] BACKOFF_MS = {0L, 1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 30_000L};
    private final String logicalSessionId;
    private final Family family;
    private final Clock clock;
    private State state = State.IDLE;
    private EndReason lastEndReason = EndReason.NONE;
    private long deadlineMs;
    private int reconnectAttempt, connectionGeneration;
    private boolean transportConnected, measurementActive, terminal;

    public PeripheralSessionPolicy(String logicalSessionId, String family, Clock clock) {
        if (logicalSessionId == null || logicalSessionId.trim().isEmpty()) throw new IllegalArgumentException("Logical session id required");
        if (clock == null) throw new IllegalArgumentException("Monotonic clock required");
        this.logicalSessionId = logicalSessionId;
        this.family = Family.from(family);
        this.clock = clock;
    }

    public synchronized void begin() {
        if (state != State.IDLE) throw new IllegalStateException("Session already began");
        long now = now();
        deadlineMs = now + family.idleTimeoutMs();
        state = State.CONNECTING;
        connectionGeneration = 1;
    }

    /** Called immediately before each physical connectGatt attempt; it never changes the logical id. */
    public synchronized void connectAttemptStarted() {
        requireActive();
        if (state != State.CONNECTING && state != State.RECONNECTING && state != State.WAITING_FOR_DEVICE && state != State.TEMPORARILY_DISCONNECTED)
            throw new IllegalStateException("Cannot connect from " + state);
        transportConnected = false;
        connectionGeneration++;
        state = State.CONNECTING;
    }

    public synchronized void transportConnected() {
        requireActive();
        if (state != State.CONNECTING) throw new IllegalStateException("Connection callback outside CONNECTING");
        transportConnected = true;
    }

    public synchronized void markReady() {
        requireActive();
        if (!transportConnected) throw new IllegalStateException("READY requires a connected transport");
        state = State.READY;
        // Start a fresh waiting window after setup; no measurement-start event is inferred.
        if (family == Family.THERMOMETER) touch(now());
        reconnectAttempt = 0;
    }

    /** Returns true when the link loss is recoverable within the same logical session. */
    public synchronized boolean transportLost(EndReason reason) {
        if (reason == null || reason == EndReason.NONE) throw new IllegalArgumentException("Typed transport end reason required");
        if (terminal) return false;
        transportConnected = false;
        if (!reason.recoverable()) { endInternal(reason); return false; }
        boolean interruptedMeasurement = measurementActive;
        measurementActive = false;
        lastEndReason = reason;
        state = State.TEMPORARILY_DISCONNECTED;
        if (interruptedMeasurement) touch(now());
        state = State.WAITING_FOR_DEVICE;
        return true;
    }

    /** Begins one bounded scan window and advances the visible retry count. */
    public synchronized void beginReconnectAttempt() {
        requireActive();
        if (transportConnected) throw new IllegalStateException("Cannot scan while transport is connected");
        if (state != State.WAITING_FOR_DEVICE && state != State.TEMPORARILY_DISCONNECTED && state != State.RECONNECTING)
            throw new IllegalStateException("Cannot scan from " + state);
        reconnectAttempt = Math.min(reconnectAttempt + 1, Integer.MAX_VALUE);
        state = State.RECONNECTING;
    }

    public synchronized void scanWindowEnded() {
        requireActive();
        if (transportConnected) throw new IllegalStateException("Scan window ended while connected");
        if (state == State.RECONNECTING) state = State.WAITING_FOR_DEVICE;
    }

    public synchronized void activity(Activity activity) {
        if (activity == null) throw new IllegalArgumentException("Activity required");
        requireActive();
        long now = now();
        touch(now);
        if (activity == Activity.VALID_RESULT) state = transportConnected ? State.RESULT_RECEIVED : State.WAITING_FOR_DEVICE;
        else if (activity == Activity.VALID_DEVICE_STATE && transportConnected && !measurementActive) state = State.READY;
    }

    public synchronized void measurementStarted() {
        requireActive();
        if (family != Family.ARM && family != Family.ARM2) throw new IllegalStateException("Only Arm families have an explicit measurement attempt");
        if (!transportConnected || state != State.READY) throw new IllegalStateException("Measurement requires READY transport");
        measurementActive = true;
        state = State.MEASURING;
        lastEndReason = EndReason.NONE;
    }

    public synchronized void measurementCompleted() {
        requireActive();
        if (!measurementActive) throw new IllegalStateException("No active measurement attempt");
        measurementActive = false;
        touch(now());
        state = State.RESULT_RECEIVED;
    }

    /** Clears a reserved Arm attempt when the transport client rejects the explicit start before issuing F101. */
    public synchronized void measurementStartRejected() {
        requireActive();
        if (!measurementActive) return;
        measurementActive = false;
        state = transportConnected ? State.READY : State.WAITING_FOR_DEVICE;
    }

    public synchronized void resultHandled() {
        requireActive();
        if (state != State.RESULT_RECEIVED) throw new IllegalStateException("No result is awaiting handling");
        state = transportConnected ? State.READY : State.WAITING_FOR_DEVICE;
    }

    /** Expires only idle sessions; a live Arm measurement is never ended by the idle timer. */
    public synchronized boolean tick() {
        if (terminal) return true;
        if (!measurementActive && now() >= deadlineMs) {
            endInternal(EndReason.IDLE_TIMEOUT);
            return true;
        }
        return false;
    }

    public synchronized void end(EndReason reason) {
        if (reason == null || reason == EndReason.NONE || reason.recoverable()) throw new IllegalArgumentException("Terminal end reason required");
        if (!terminal) endInternal(reason);
    }

    public synchronized Snapshot snapshot() { return new Snapshot(this, now()); }

    public static long backoffMs(int attempt) {
        if (attempt <= 1) return BACKOFF_MS[0];
        return BACKOFF_MS[Math.min(attempt - 1, BACKOFF_MS.length - 1)];
    }

    private void touch(long now) { deadlineMs = now + family.idleTimeoutMs(); }
    private long now() { return clock.elapsedRealtimeMs(); }
    private void requireActive() { if (terminal || state == State.IDLE) throw new IllegalStateException("Logical session is not active"); }
    private void endInternal(EndReason reason) {
        terminal = true;
        transportConnected = false;
        measurementActive = false;
        lastEndReason = reason;
        state = reason == EndReason.USER_STOP || reason == EndReason.IDLE_TIMEOUT || reason == EndReason.SESSION_COMPLETED || reason == EndReason.RESET_COMPLETED ? State.SESSION_COMPLETE : State.ERROR;
    }
}