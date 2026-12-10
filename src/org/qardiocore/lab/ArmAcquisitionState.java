package org.qardiocore.lab;
/** Deterministic policy exercised without Bluetooth; all mutating transitions are serialized by ArmBleClient. */
public final class ArmAcquisitionState {
 public enum State {IDLE,CONNECTING,DISCOVERING,AUTH_WAIT,IDENTITY,SUBSCRIBING,READY,STARTING,MEASURING,STOPPING,COMPLETE,FAILED,DISCONNECTED}
 public volatile State state=State.IDLE;public int polls;public String reason="";public boolean startIssued;
 public void connect(){if(state!=State.IDLE)throw new IllegalStateException("New connection requires a new session");state=State.CONNECTING;}
 public void connected(){require(State.CONNECTING);state=State.DISCOVERING;}
 public void discovered(){require(State.DISCOVERING);state=State.AUTH_WAIT;}
 public boolean auth(int status){require(State.AUTH_WAIT);if(status==3){state=State.IDENTITY;return true;}if(status==0){if(++polls>10)fail("PAIRING_STATUS_TIMEOUT");return false;}fail(status==2?"DEVICE_REPORTS_PAIRING_RESET_REQUIRED_NO_RESET_PERFORMED":status==-1?"DEVICE_REPORTS_NEED_PAIRING":"UNSUPPORTED_PAIRING_STATUS_"+status);return false;}
 public void identity(String family,String model){require(State.IDENTITY);if(!modelMatches(family,model)){fail("GENERATION_MODEL_MISMATCH_OR_UNKNOWN");return;}state=State.SUBSCRIBING;}
 public static boolean modelMatches(String family,String model){if("QARDIOARM2".equals(family))return "A200".equals(model);return "QARDIOARM_LEGACY".equals(family)&&"A100".equals(model);}
 public void ready(){require(State.SUBSCRIBING);state=State.READY;}
 public void start(boolean userConfirmed){require(State.READY);if(!userConfirmed)throw new IllegalArgumentException("Explicit user confirmation required");startIssued=true;state=State.STARTING;}
 public void startAcknowledged(){require(State.STARTING);state=State.MEASURING;}
 public void stop(){if(state!=State.MEASURING&&state!=State.STARTING)throw new IllegalStateException("No active measurement");state=State.STOPPING;}
 public void completed(){if(state!=State.MEASURING&&state!=State.STARTING&&state!=State.STOPPING)throw new IllegalStateException("Result outside measurement");state=State.COMPLETE;}
 public void readyForNextMeasurement(){require(State.COMPLETE);startIssued=false;polls=0;state=State.READY;}
 public void fail(String why){reason=why;state=State.FAILED;}public void disconnected(){if(state!=State.COMPLETE&&state!=State.FAILED)state=State.DISCONNECTED;}
 private void require(State expected){if(state!=expected)throw new IllegalStateException("Expected "+expected+"; got "+state);}
}
