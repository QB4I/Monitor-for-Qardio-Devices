package org.qardiocore.lab;
/** Portable, immutable consumer contract. Transport text is adapted only at the BLE boundary. */
public final class ConsumerState {
 public enum RecordingState { IDLE, CONNECTING, READY, WAITING, RECORDING, RECONNECTING, SUSPENDED, STOPPING, SAVED, FAILED }
 public enum ConnectionState { DISCONNECTED, CONNECTING, DISCOVERING, AUTHENTICATING, READY, RECONNECTING, FAILED }
 public enum RecoveryState { IDLE, CHECKING, RECOVERING, RECONCILING, COMPLETED, PARTIAL, FAILED, CANCELLED }
 public enum SignalQualityState { UNKNOWN, PROVISIONAL, USABLE, CHECK_SIGNAL }
 public enum ContactState { UNKNOWN, DETECTED, CHECK_CONTACT }
 public enum ExportState { IDLE, QUEUED, EXPORTING, COMPLETED, FAILED, CANCELLED }
 public enum ImportState { IDLE, VALIDATING, IMPORTING, COMPLETED, FAILED, CANCELLED }
 public enum HistoryItemState { SAVED, RECOVERED, PARTIALLY_RECOVERED, INTERRUPTED, NO_ECG, IMPORTED, SYNTHETIC }
 public enum DevicePresenceState { CONNECTED, NEARBY, NOT_SEEN }
 public enum AnnotationState { USER, SYSTEM, EDITED, DELETED }
 public static final class BatteryReading {
  public final Integer percent; public final long wallMs; public final boolean fresh; public final String source;
  public BatteryReading(Integer value,long at,long now,String origin){percent=value;wallMs=at;fresh=value!=null&&at>0&&now>=at&&now-at<=300000;source=origin==null?"":origin;}
 }
 public static final class SignalReading {
  public final Integer dbm;public final long ageMs;public final boolean fresh;
  public SignalReading(Integer value,long at,long now){dbm=value;ageMs=at<=0?Long.MAX_VALUE:Math.max(0,now-at);fresh=value!=null&&at>0&&ageMs<=15000;}
 }
 public static final class Snapshot {
  public final RecordingState recording;public final ConnectionState connection;public final ContactState contact;public final SignalQualityState quality;public final BatteryReading battery;public final SignalReading signal;
  public final String sessionId,serial,address,error;public final long elapsedMs,startedWallMs,samples,reconnectRemainingMs;public final boolean active,ready,finishing,scanning,provisionalPreview;public final Double heartRate;public final LiveMeasurements measurements;
  public Snapshot(RecordingState r,ConnectionState c,ContactState contact,SignalQualityState quality,BatteryReading b,SignalReading s,String id,String serial,String address,String error,long elapsed,long started,long samples,long remaining,boolean active,boolean ready,boolean finishing,boolean scanning,boolean provisional){this(r,c,contact,quality,b,s,id,serial,address,error,elapsed,started,samples,remaining,active,ready,finishing,scanning,provisional,LiveMeasurements.unavailable(LiveMeasurements.Status.NOT_RECORDING,"No live measurements"));}
  public Snapshot(RecordingState r,ConnectionState c,ContactState contact,SignalQualityState quality,BatteryReading b,SignalReading s,String id,String serial,String address,String error,long elapsed,long started,long samples,long remaining,boolean active,boolean ready,boolean finishing,boolean scanning,boolean provisional,LiveMeasurements observed){boolean finalizing=finishing||r==RecordingState.STOPPING;this.recording=finalizing?RecordingState.STOPPING:r;this.connection=c;this.contact=finalizing?ContactState.UNKNOWN:contact;this.quality=finalizing?SignalQualityState.UNKNOWN:quality;battery=b;signal=s;sessionId=id;this.serial=serial;this.address=address;this.error=error;elapsedMs=elapsed;startedWallMs=started;this.samples=samples;reconnectRemainingMs=remaining;this.active=active;this.ready=!finalizing&&ready;this.finishing=finalizing;this.scanning=scanning;provisionalPreview=!finalizing&&provisional;LiveMeasurements projected=observed==null?LiveMeasurements.unavailable(LiveMeasurements.Status.WAITING_FOR_BEATS,"Waiting for clean ECG"):observed;measurements=finalizing?LiveMeasurements.unavailable(LiveMeasurements.Status.NOT_RECORDING,"Recording is finalizing"):projected;heartRate=measurements.heartRate;}
 }
 /** Late transport/decoder callbacks cannot move a finalizing capture back to a live state. */
 public static RecordingState updateRecordingState(RecordingState current,boolean finishing,RecordingState update){if(finishing||current==RecordingState.STOPPING)return RecordingState.STOPPING;return current==RecordingState.SAVED?RecordingState.SAVED:update;}
 /** Only compatibility boundary for the existing transport. It never changes security or GATT actions. */
 /** Acquisition status is not proof of known device state or archive availability. */
 public static boolean isAcquiringTransport(String value){return "CAPTURING".equals(value)||"CAPTURING_DEGRADED".equals(value)||(value!=null&&value.startsWith("CAPTURING_DEGRADED — "));}
 public static ConnectionState transport(String value){if(value.startsWith("ERROR"))return ConnectionState.FAILED;if(value.startsWith("READY")||isAcquiringTransport(value)||value.startsWith("WAITING_FOR_DEVICE")||value.startsWith("INITIALIZING"))return ConnectionState.READY;if(value.startsWith("DISCOVER"))return ConnectionState.DISCOVERING;if(value.startsWith("BOND")||value.startsWith("AUTH")||value.startsWith("SECUR")||value.startsWith("SUBSCR"))return ConnectionState.AUTHENTICATING;if(value.startsWith("DISCONNECT")||value.equals("CLOSED"))return ConnectionState.DISCONNECTED;return ConnectionState.CONNECTING;}
 private ConsumerState(){}
}
