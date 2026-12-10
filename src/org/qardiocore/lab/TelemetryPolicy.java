package org.qardiocore.lab;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
/** Optional channels never control the ECG/session lifecycle. One attempt per BLE connection. */
public final class TelemetryPolicy {
 public enum OperationClass { REQUIRED_ECG_TRANSPORT, REQUIRED_SESSION_CONTROL, RECOVERABLE_CONNECTION, OPTIONAL_TELEMETRY, UI_ONLY }
 public enum SensorState { NOT_SUPPORTED, NOT_SUBSCRIBED, SUBSCRIBING, ACTIVE, NO_DATA, STALE, FAILED_RETRYABLE, FAILED_NONFATAL }
 private final Map<UUID,SensorState> states=new HashMap<>();
 private final Map<UUID,Long> lastObserved=new HashMap<>();
 public boolean set(UUID id,SensorState state){SensorState old=states.put(id,state);return old!=state;}
 public SensorState state(UUID id){SensorState s=states.get(id);return s==null?SensorState.NOT_SUBSCRIBED:s;}
 public void subscribed(UUID id,long now){if(!lastObserved.containsKey(id))lastObserved.put(id,now);}
 public boolean wasObserved(UUID id){return lastObserved.containsKey(id);}
 public void observed(UUID id,long now){lastObserved.put(id,now);}
 public SensorState age(UUID id,long now){SensorState s=state(id);Long last=lastObserved.get(id);if(last==null)return null;if(s==SensorState.ACTIVE&&now-last>=30000)return SensorState.STALE;return null;}
}
