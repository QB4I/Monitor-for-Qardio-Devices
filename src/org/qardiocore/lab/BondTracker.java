package org.qardiocore.lab;

/**
 * Pure Java state tracker for asynchronous Android bonding (10/11/12).
 * No platform calls are performed here. The caller must serialize calls, filter
 * broadcasts by current device/connection, and call reset at connection boundaries.
 * timeout() is an explicit deadline notification; this class does not choose or
 * schedule a timeout. All times are caller-supplied monotonic nanoseconds.
 */
public final class BondTracker {
    public static final int NONE = 10, BONDING = 11, BONDED = 12;
    public static final String WAIT="WAIT", READY="READY", FAILED="FAILED", IGNORED="IGNORED";

    /** Monotonic attempt identifier; reset does not reuse an earlier identifier. */
    public long attempt;
    public int initial=-1, current=-1, previous=-1;
    public boolean seenBonding;
    public Boolean returnValue;
    public long startedNs=-1, lastTransitionNs=-1;
    private boolean begun, active;

    public static final class Outcome {
        public final String status, reason;
        public final boolean shouldCreateBond;
        public final long attempt, elapsedNs, stateElapsedNs;
        private Outcome(String status,String reason,boolean shouldCreateBond,
                        long attempt,long elapsedNs,long stateElapsedNs) {
            this.status=status;this.reason=reason;this.shouldCreateBond=shouldCreateBond;
            this.attempt=attempt;this.elapsedNs=elapsedNs;this.stateElapsedNs=stateElapsedNs;
        }
    }

    /**
     * NONE requests exactly one createBond call; an existing BONDING state only
     * waits; BONDED is immediately ready. Repeated begin requires explicit reset.
     */
    public Outcome begin(int initialBondState,long nowNs) {
        if (begun) return outcome(IGNORED,"ATTEMPT_ALREADY_STARTED",false,nowNs);
        attempt++;begun=true;active=true;
        initial=initialBondState;current=initialBondState;previous=initialBondState;
        seenBonding=initialBondState==BONDING;returnValue=null;
        startedNs=nowNs;lastTransitionNs=nowNs;
        if (initialBondState==BONDED) return terminal(READY,"ALREADY_BONDED",nowNs);
        if (initialBondState==BONDING) return outcome(WAIT,"EXISTING_BONDING",false,nowNs);
        if (initialBondState==NONE) return outcome(WAIT,"CREATE_BOND_REQUIRED",true,nowNs);
        return terminal(FAILED,"INVALID_INITIAL_BOND_STATE",nowNs);
    }

    /** Record createBond's immediate result; true does not mean pairing finished. */
    public Outcome returned(boolean value,long nowNs) {
        if (!active) return outcome(IGNORED,"NO_ACTIVE_ATTEMPT",false,nowNs);
        if (returnValue!=null) return outcome(IGNORED,"RETURN_ALREADY_RECORDED",false,nowNs);
        returnValue=Boolean.valueOf(value);
        if (!value) return terminal(FAILED,"CREATE_BOND_RETURNED_FALSE",nowNs);
        return outcome(WAIT,seenBonding ? "BONDING_PENDING" : "WAITING_FOR_BONDING",false,nowNs);
    }

    /**
     * A repeated NONE alone is not evidence of failure. Failure requires a prior
     * observed BONDING state, or the broadcast's explicit previous=BONDING field.
     */
    public Outcome transition(int previousState,int currentState,long nowNs) {
        if (!active) return outcome(IGNORED,"NO_ACTIVE_ATTEMPT",false,nowNs);
        if (currentState!=NONE && currentState!=BONDING && currentState!=BONDED)
            return outcome(IGNORED,"INVALID_CURRENT_BOND_STATE",false,nowNs);
        boolean changed=currentState!=current || previousState!=currentState;
        previous=previousState;current=currentState;
        if (changed) lastTransitionNs=nowNs;
        if (previousState==BONDING || currentState==BONDING) seenBonding=true;
        if (currentState==BONDED) return terminal(READY,"BOND_COMPLETED",nowNs);
        if (currentState==BONDING) return outcome(WAIT,"BONDING_PENDING",false,nowNs);
        if (seenBonding) return terminal(FAILED,"BONDING_RETURNED_TO_NONE",nowNs);
        return outcome(WAIT,"WAITING_FOR_BONDING",false,nowNs);
    }

    /** Invoke only once the caller's monotonic deadline actually expires. */
    public Outcome timeout(long nowNs) {
        if (!active) return outcome(IGNORED,"NO_ACTIVE_ATTEMPT",false,nowNs);
        return terminal(FAILED,seenBonding ? "ENTERED_TIMEOUT" : "NEVER_ENTERED_BONDING",nowNs);
    }

    /** Forget connection state. Late events before another begin are ignored. */
    public void reset() {
        begun=false;active=false;initial=-1;current=-1;previous=-1;
        seenBonding=false;returnValue=null;startedNs=-1;lastTransitionNs=-1;
    }

    private Outcome terminal(String status,String reason,long nowNs) {
        active=false;return outcome(status,reason,false,nowNs);
    }
    private Outcome outcome(String status,String reason,boolean create,long nowNs) {
        return new Outcome(status,reason,create,attempt,
                begun ? elapsed(nowNs,startedNs) : 0,
                begun ? elapsed(nowNs,lastTransitionNs) : 0);
    }
    private static long elapsed(long nowNs,long fromNs) {
        // Do not emit negative elapsed values if a caller supplies an older event.
        return Math.max(0L,nowNs-fromNs);
    }
}
