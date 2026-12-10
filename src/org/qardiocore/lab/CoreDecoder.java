package org.qardiocore.lab;

import java.util.ArrayList;
import java.util.List;

/**
 * Evidence-limited, pure Java decoder for one Core ECG notification stream.
 * Caller must serialize feed/reset/finish calls and route only ECG characteristic
 * 3ec5fa1f-c015-4979-9c11-503527be3f76. No BLE, files, network or Android APIs.
 * See docs/DECODER.md for sources, sequence assumptions and unsupported formats.
 */
public final class CoreDecoder {
    public static final String ECG_UUID = "3ec5fa1f-c015-4979-9c11-503527be3f76";
    private static final int MAX_PACKETS = 255;
    private static final int[] EMPTY = new int[0];
    private final List<byte[]> pending = new ArrayList<byte[]>();
    /** Optional independent ACC counter proof. The decoder still records the original numerical gap. */
    public interface CounterProof {
        boolean accountsFor(int previous, int next, long previousSeconds, long nextSeconds);
    }
    private final CounterProof proof;
    private long lastAcceptedSeconds = -1;
    public CoreDecoder(){this(null);}
    public CoreDecoder(CounterProof proof){this.proof=proof;}
    private int lastAcceptedNumber = -1;
    private boolean breakPending = true;
    private boolean startup = true;
    private long notifications, trailers, acceptedEnvelopes, acceptedSamples;
    private long crcFailures, malformed, duplicates, gaps, unsupportedTypes;
    private long incompleteEnvelopes, resets;

    public static final class Result {
        public final String status, reason;
        public final String resyncResult, transportClassification;
        public final int orphanPackets, resyncCandidates;
        public final boolean accepted, duplicate, sequenceGap, counterInterleaved, breakBefore, counterOnlyBreak;
        public final int previousCounter;
        public final long previousSeconds;
        public final int[] word0, word1, differences;
        public final byte[] payload, crcCoveredBytes;
        public final int crcExpected, crcComputed, packetCount, lastPayloadLength;
        public final int envelopeNumber, envelopeType, expectedEnvelopeNumber;
        public final long deviceSecondsRaw, appTimestampMs, notificationIndex;
        private Result(Builder b) {
            status=b.status; reason=b.reason; accepted=b.accepted;
            resyncResult=b.resyncResult;transportClassification=b.transportClassification;
            orphanPackets=b.orphanPackets;resyncCandidates=b.resyncCandidates;
            duplicate=b.duplicate; sequenceGap=b.sequenceGap; counterInterleaved=b.counterInterleaved; breakBefore=b.breakBefore; counterOnlyBreak=b.counterOnlyBreak;
            previousCounter=b.previousCounter;previousSeconds=b.previousSeconds;
            word0=b.word0; word1=b.word1; differences=b.differences;
            payload=b.payload; crcCoveredBytes=b.crcCoveredBytes;
            crcExpected=b.crcExpected; crcComputed=b.crcComputed;
            packetCount=b.packetCount; lastPayloadLength=b.lastPayloadLength;
            envelopeNumber=b.envelopeNumber; envelopeType=b.envelopeType;
            expectedEnvelopeNumber=b.expectedEnvelopeNumber;
            deviceSecondsRaw=b.deviceSecondsRaw; appTimestampMs=b.appTimestampMs;
            notificationIndex=b.notificationIndex;
        }
    }

    public static final class Stats {
        public final long notifications, trailers, acceptedEnvelopes, acceptedSamples;
        public final long crcFailures, malformed, duplicates, gaps, unsupportedTypes;
        public final long incompleteEnvelopes, resets;
        public final int bufferedPackets;
        private Stats(CoreDecoder d) {
            notifications=d.notifications; trailers=d.trailers;
            acceptedEnvelopes=d.acceptedEnvelopes; acceptedSamples=d.acceptedSamples;
            crcFailures=d.crcFailures; malformed=d.malformed; duplicates=d.duplicates;
            gaps=d.gaps; unsupportedTypes=d.unsupportedTypes;
            incompleteEnvelopes=d.incompleteEnvelopes; resets=d.resets;
            bufferedPackets=d.pending.size();
        }
    }

    private static final class Builder {
        String status="buffered", reason="Waiting for an eleven-byte trailer";
        String resyncResult="NOT_ATTEMPTED",transportClassification="BUFFERED";
        int orphanPackets,resyncCandidates;
        boolean accepted, duplicate, sequenceGap, counterInterleaved, breakBefore, counterOnlyBreak;
        int previousCounter=-1;long previousSeconds=-1;
        int[] word0=EMPTY, word1=EMPTY, differences=EMPTY;
        byte[] payload=new byte[0],crcCoveredBytes=new byte[0];
        int crcExpected=-1, crcComputed=-1, packetCount=-1, lastPayloadLength=-1;
        int envelopeNumber=-1, envelopeType=-1, expectedEnvelopeNumber=-1;
        long deviceSecondsRaw=-1, appTimestampMs=-1, notificationIndex;
        Result result(String s, String r) { status=s;reason=r;return new Result(this); }
    }

    public Stats getStats() { return new Stats(this); }

    /** Clear connection-specific state, retaining cumulative diagnostics. */
    public void reset() {
        if (!pending.isEmpty()) incompleteEnvelopes++;
        pending.clear(); lastAcceptedNumber=-1; lastAcceptedSeconds=-1; breakPending=true; startup=true; resets++;
    }

    void disallowStartupResync() { startup=false; }

    /** Stop a stream; callers should log the returned incomplete result if any. */
    public Result finish() {
        Builder b=new Builder(); b.notificationIndex=notifications;
        if (pending.isEmpty()) return b.result("idle", "No incomplete envelope");
        int count=pending.size(); pending.clear(); incompleteEnvelopes++; breakPending=true; startup=false;
        b.transportClassification="UNRECOVERABLE_GAP";
        return b.result("incomplete", "Stream ended before trailer after " + count + " packets");
    }

    /** Feed exactly one ATT notification value, excluding ATT headers. */
    public Result feed(byte[] value) {
        notifications++;
        Builder b=new Builder();b.notificationIndex=notifications;
        if (value==null || value.length==0) return error(b,"Null or empty notification");
        if (value.length!=11) {
            if (value.length>20 || value.length%4!=0)
                return error(b,"Unsupported or truncated ECG notification length");
            if (pending.size()>=MAX_PACKETS)
                return error(b,"More than 255 data packets without a trailer");
            // A short data packet can only be final in the supported format.
            if (!pending.isEmpty() && pending.get(pending.size()-1).length!=20)
                return error(b,"Data packet follows a short final fragment");
            pending.add(value.clone());
            return new Result(b);
        }
        boolean mayResync=startup;startup=false;
        trailers++;
        b.crcExpected=u16(value,0); b.packetCount=value[2]&255;
        b.lastPayloadLength=value[3]&255; b.envelopeNumber=u16(value,4);
        b.deviceSecondsRaw=(value[6]&255L)|((value[7]&255L)<<8)|((value[8]&255L)<<16)|((value[9]&255L)<<24);
        // Deliberately preserve the APK's signed int overflow before widening.
        int appSeconds=(int)b.deviceSecondsRaw+1262304000;
        b.appTimestampMs=((long)appSeconds)*1000L;
        b.envelopeType=value[10]&255;
        if (b.envelopeType!=0) {
            pending.clear();unsupportedTypes++;breakPending=true;b.transportClassification="UNSUPPORTED_TYPE";
            return b.result("unsupported_type","Only envelope type zero (ECG) is supported");
        }
        if (b.packetCount!=pending.size()) {
            b.resyncResult="FAILED";
            b.transportClassification=pending.size()<b.packetCount?"INSUFFICIENT_FRAGMENTS":"UNRECOVERABLE_GAP";
            if (!mayResync || !startupSuffix(b))
                return error(b,"Trailer count mismatch; no unique supported startup suffix");
        }
        if (b.packetCount==0 || b.lastPayloadLength<1 || b.lastPayloadLength>20)
            return error(b,"Trailer count or last payload length mismatch");
        if (pending.get(pending.size()-1).length<b.lastPayloadLength)
            return error(b,"Last fragment is shorter than trailer length");
        if (b.lastPayloadLength%4!=0)
            return error(b,"Useful ECG bytes do not form complete four-byte samples");
        byte[] padded=new byte[b.packetCount*20];
        int useful=(b.packetCount-1)*20+b.lastPayloadLength;
        for (int i=0;i<pending.size();i++) {
            byte[] packet=pending.get(i);
            int length=i==pending.size()-1 ? b.lastPayloadLength : 20;
            if (packet.length<length) return error(b,"Truncated intermediate fragment");
            System.arraycopy(packet,0,padded,i*20,length);
        }
        pending.clear();
        b.payload=java.util.Arrays.copyOf(padded,useful);b.crcCoveredBytes=padded;
        b.crcComputed=crc16(padded);
        if (b.crcComputed!=b.crcExpected) {
            crcFailures++;breakPending=true;b.transportClassification="CRC_FAILURE";
            return b.result("crc_mismatch","CRC failed; no samples accepted");
        }
        // The APK's storage paths reject number zero; history wraps 65535 to 1.
        if (b.envelopeNumber==0) return error(b,"Envelope number zero is unsupported");
        if (lastAcceptedNumber>=0) {
            b.expectedEnvelopeNumber=lastAcceptedNumber==65535 ? 1 : lastAcceptedNumber+1;
            if (b.envelopeNumber==lastAcceptedNumber) {
                b.duplicate=true;duplicates++;b.transportClassification="DUPLICATE";
                return b.result("duplicate","Repeated last accepted envelope number; samples suppressed");
            }
            b.sequenceGap=b.envelopeNumber!=b.expectedEnvelopeNumber;
            if (b.sequenceGap){
                gaps++;
                b.counterInterleaved=proof!=null && proof.accountsFor(lastAcceptedNumber,b.envelopeNumber,lastAcceptedSeconds,b.deviceSecondsRaw);
            }
        }
        int count=useful/4;
        b.word0=new int[count];b.word1=new int[count];b.differences=new int[count];
        for (int i=0;i<count;i++) {
            int a=(short)u16(padded,i*4), c=(short)u16(padded,i*4+2);
            b.word0[i]=a;b.word1[i]=c;b.differences[i]=c-a;
        }
        b.previousCounter=lastAcceptedNumber;b.previousSeconds=lastAcceptedSeconds;
        b.accepted=true;b.counterOnlyBreak=!breakPending && b.sequenceGap && !b.counterInterleaved;
        b.breakBefore=breakPending || b.counterOnlyBreak;
        b.transportClassification=b.resyncResult.equals("RECOVERED")?"RESYNC_RECOVERED":"NORMAL_COMPLETION";
        lastAcceptedNumber=b.envelopeNumber;lastAcceptedSeconds=b.deviceSecondsRaw;breakPending=false;
        acceptedEnvelopes++;acceptedSamples+=count;
        return b.result("accepted",b.counterInterleaved ? "CRC-valid ECG; intervening counters accounted for by ACC" : b.sequenceGap ? "Sequence discontinuity; no interpolation" : "CRC-valid complete ECG envelope");
    }

    /**
     * Only the first trailer in a connection can resynchronize. Real evidence:
     * 21972, 213 full packets, last 204 uniquely match CRC. At most ten
     * contiguous candidates; acceptance must be the suffix ending at trailer.
     * Earlier candidates only veto ambiguity, never become accepted payloads.
     */
    private boolean startupSuffix(Builder b) {
        int extra=pending.size()-b.packetCount;
        if (b.packetCount!=204 || b.lastPayloadLength!=20 || b.envelopeNumber==0
                || extra<1 || extra>9) return false;
        for(byte[] packet:pending) if(packet.length!=20) return false;
        int chosen=-1;
        byte[] candidate=new byte[204*20];
        for(int start=0;start<=extra;start++) {
            for(int i=0;i<204;i++)System.arraycopy(pending.get(start+i),0,candidate,i*20,20);
            if(crc16(candidate)==b.crcExpected){b.resyncCandidates++;chosen=start;}
        }
        if(b.resyncCandidates>1){b.resyncResult="AMBIGUOUS";return false;}
        if(b.resyncCandidates!=1 || chosen!=extra)return false;
        b.orphanPackets=extra;b.resyncResult="RECOVERED";
        pending.subList(0,extra).clear();
        return true;
    }

    private Result error(Builder b,String reason) {
        pending.clear();malformed++;breakPending=true;startup=false;
        if(b.transportClassification.equals("BUFFERED"))b.transportClassification="UNRECOVERABLE_GAP";
        return b.result("malformed",reason+"; pending envelope cleared");
    }
    private static int u16(byte[] d,int offset) {
        return (d[offset]&255)|((d[offset+1]&255)<<8);
    }
    public static int crc16(byte[] data) {
        int crc=65535;
        for (byte value:data) {
            int x=(((crc<<8)|(crc>>>8))&65535)^(value&255);
            x^=(x&255)>>>4;x^=(x<<12)&65535;
            crc=x^(((x&255)<<5)&65535);
        }
        return crc&65535;
    }
}
