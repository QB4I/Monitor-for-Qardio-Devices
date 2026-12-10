package org.qardiocore.lab;

/** Separate transport notification freshness from CRC-accepted ECG freshness. Times are monotonic ns. */
public final class CoreFreshness {
 public static final long VALID_ECG_STALE_AFTER_NS=15_000_000_000L;
 public static final long ECG_NOTIFICATION_STALE_AFTER_NS=5_000_000_000L;
 public enum State { NOT_RECORDING, WAITING_FOR_FIRST_VALID_ECG, HEALTHY, SIGNAL_STALE, NOTIFICATIONS_WITHOUT_VALID_ECG, DISCONNECTED, DISCONNECTED_RECONNECTING }
 public static final class Snapshot {
  public final State state;
  public final long lastBleNotificationNs,lastEcgNotificationNs,lastValidEcgEnvelopeNs,lastAcceptedEcgSampleNs,lastAccObservationNs,lastSlowObservationNs,lastContactObservationNs;
  public final long bleNotificationAgeMs,ecgNotificationAgeMs,validEcgAgeMs,acceptedSampleAgeMs,accAgeMs,slowAgeMs,contactAgeMs,nextRetryInMs,disconnectedForMs;
  public final int malformedEnvelopeCount,incompleteEnvelopeCount,crcFailureCount,rejectedEnvelopeCount,lastExpectedFragmentCount,lastReceivedFragmentCount,lastFragmentDeficit,reconnectAttempts;
  public final String lastIntegrityIssue,recoveryStatus;
  private Snapshot(State state,long now,long notification,long ecgNotification,long valid,long sample,long acc,long slow,long contact,int malformed,int incomplete,int crc,int rejected,int expected,int received,int deficit,String issue,int attempts,long nextRetry,long disconnected,String recovery){
   this.state=state;lastBleNotificationNs=notification;lastEcgNotificationNs=ecgNotification;lastValidEcgEnvelopeNs=valid;lastAcceptedEcgSampleNs=sample;lastAccObservationNs=acc;lastSlowObservationNs=slow;lastContactObservationNs=contact;
   bleNotificationAgeMs=ageMs(now,notification);ecgNotificationAgeMs=ageMs(now,ecgNotification);validEcgAgeMs=ageMs(now,valid);acceptedSampleAgeMs=ageMs(now,sample);accAgeMs=ageMs(now,acc);slowAgeMs=ageMs(now,slow);contactAgeMs=ageMs(now,contact);
   malformedEnvelopeCount=malformed;incompleteEnvelopeCount=incomplete;crcFailureCount=crc;rejectedEnvelopeCount=rejected;lastExpectedFragmentCount=expected;lastReceivedFragmentCount=received;lastFragmentDeficit=deficit;lastIntegrityIssue=issue;reconnectAttempts=attempts;nextRetryInMs=nextRetry;disconnectedForMs=disconnected;recoveryStatus=recovery;
  }
 }
 private long recordingStartedNs,lastBleNotificationNs,lastEcgNotificationNs,lastEcgRejectionNs,lastValidEcgEnvelopeNs,lastAcceptedEcgSampleNs,lastAccObservationNs,lastSlowObservationNs,lastContactObservationNs;
 private int malformedEnvelopeCount,incompleteEnvelopeCount,crcFailureCount,rejectedEnvelopeCount,lastExpectedFragmentCount=-1,lastReceivedFragmentCount=-1,lastFragmentDeficit=-1;
 private String lastIntegrityIssue="";
 public synchronized void recordingStarted(long monotonicNs){if(monotonicNs>0)recordingStartedNs=monotonicNs;}
 public synchronized void notification(String channel,long monotonicNs){if(monotonicNs<=0)return;lastBleNotificationNs=Math.max(lastBleNotificationNs,monotonicNs);if("ECG".equals(channel))lastEcgNotificationNs=Math.max(lastEcgNotificationNs,monotonicNs);else if("ACC".equals(channel))lastAccObservationNs=Math.max(lastAccObservationNs,monotonicNs);else if("SLOW".equals(channel))lastSlowObservationNs=Math.max(lastSlowObservationNs,monotonicNs);}
 public synchronized void contactObservation(long monotonicNs){if(monotonicNs>0)lastContactObservationNs=Math.max(lastContactObservationNs,monotonicNs);}
 public synchronized void acceptedEcg(long monotonicNs,int sampleCount){if(monotonicNs<=0||sampleCount<=0)return;lastValidEcgEnvelopeNs=Math.max(lastValidEcgEnvelopeNs,monotonicNs);lastAcceptedEcgSampleNs=Math.max(lastAcceptedEcgSampleNs,monotonicNs);}
 public synchronized void rejectedEcg(String status,String reason,int expectedFragments,int receivedFragments,long monotonicNs){
  if(status==null)status="unknown";rejectedEnvelopeCount++;lastEcgRejectionNs=Math.max(lastEcgRejectionNs,monotonicNs);
  if("malformed".equals(status))malformedEnvelopeCount++;else if("incomplete".equals(status))incompleteEnvelopeCount++;else if("crc_mismatch".equals(status)||"crc_failure".equals(status))crcFailureCount++;
  lastExpectedFragmentCount=expectedFragments;lastReceivedFragmentCount=receivedFragments;lastFragmentDeficit=expectedFragments>=0&&receivedFragments>=0?Math.max(0,expectedFragments-receivedFragments):-1;
  lastIntegrityIssue=status+(reason==null||reason.isEmpty()?"":": "+reason);
 }
 public synchronized Snapshot snapshot(long nowNs,boolean recordingRequested,boolean connected,boolean reconnecting,int attempts,long nextRetryAtNs,long disconnectedAtNs,String recoveryStatus){
  State state;
  if(!recordingRequested)state=State.NOT_RECORDING;
  else if(reconnecting)state=State.DISCONNECTED_RECONNECTING;
  else if(!connected)state=State.DISCONNECTED;
  else {
   boolean hasValid=lastValidEcgEnvelopeNs>0&&nowNs>=lastValidEcgEnvelopeNs;
   long validAge=hasValid?nowNs-lastValidEcgEnvelopeNs:recordingStartedNs>0&&nowNs>=recordingStartedNs?nowNs-recordingStartedNs:0;
   boolean notificationsFresh=lastEcgNotificationNs>0&&nowNs>=lastEcgNotificationNs&&nowNs-lastEcgNotificationNs<=ECG_NOTIFICATION_STALE_AFTER_NS;
   boolean newRejected=lastEcgRejectionNs>0&&lastEcgRejectionNs>lastValidEcgEnvelopeNs;
   if((newRejected&&notificationsFresh)||(hasValid&&validAge>VALID_ECG_STALE_AFTER_NS&&notificationsFresh))state=State.NOTIFICATIONS_WITHOUT_VALID_ECG;
   else if(hasValid&&validAge<=VALID_ECG_STALE_AFTER_NS)state=State.HEALTHY;
   else if(!hasValid&&recordingStartedNs>0&&nowNs>=recordingStartedNs&&validAge<=VALID_ECG_STALE_AFTER_NS)state=State.WAITING_FOR_FIRST_VALID_ECG;
   else state=State.SIGNAL_STALE;
  }
  long nextRetry=nextRetryAtNs>nowNs&&nextRetryAtNs!=Long.MAX_VALUE?(nextRetryAtNs-nowNs)/1_000_000L:0;
  long disconnected=disconnectedAtNs>0&&nowNs>=disconnectedAtNs?(nowNs-disconnectedAtNs)/1_000_000L:0;
  return new Snapshot(state,nowNs,lastBleNotificationNs,lastEcgNotificationNs,lastValidEcgEnvelopeNs,lastAcceptedEcgSampleNs,lastAccObservationNs,lastSlowObservationNs,lastContactObservationNs,malformedEnvelopeCount,incompleteEnvelopeCount,crcFailureCount,rejectedEnvelopeCount,lastExpectedFragmentCount,lastReceivedFragmentCount,lastFragmentDeficit,lastIntegrityIssue,attempts,nextRetry,disconnected,recoveryStatus==null?"":recoveryStatus);
 }
 private static long ageMs(long now,long at){return at<=0||now<at?Long.MAX_VALUE:(now-at)/1_000_000L;}
}
