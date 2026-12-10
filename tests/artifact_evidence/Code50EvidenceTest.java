import org.qardiocore.lab.*;
public class Code50EvidenceTest {
 static void eq(long a,long b){if(a!=b)throw new AssertionError(a+" != "+b);}
 public static void main(String[] args)throws Exception{
  eq(DigitalLimitEvidence.classify(-32768,32767),15);eq(DigitalLimitEvidence.classify(-32764,32763),3);eq(DigitalLimitEvidence.classify(-32763,32762),0);eq(DigitalLimitEvidence.classify(-32769,0),-1);eq(DigitalLimitEvidence.classify(0,32768),-1);
  String common="\"trigger_event_number\":1,\"envelope_number\":1,\"sample_index_in_envelope\":0,\"word0_raw\":-32768,\"word1_raw\":0,\"difference_raw\":32768,\"unit\":\"counts\",\"assembly\":\"NORMAL\",\"nominal_offset_ms\":0,\"time_basis\":\"app-derived nominal interval; no claim of exact device sample time\",\"host_trailer_monotonic_ns\":100";
  long[] fast=RecordingStore.sampleFields("{"+common+"}");eq(fast[2],32768);eq(fast[4],5);eq(RecordingStore.qualityFlags(fast),160);
  long[] missing=RecordingStore.sampleFields("{\"trigger_event_number\":1,\"sample_index_in_envelope\":0,\"difference_raw\":5,\"host_trailer_monotonic_ns\":100}");eq(missing[4],-1);eq(RecordingStore.qualityFlags(missing),0);eq(RecordingStore.qualityFlags(new long[]{1,2,3,4}),0);
  String str="{\"trigger_event_number\":1,\"sample_index_in_envelope\":0,\"difference_raw\":32767,\"host_trailer_monotonic_ns\":100,\"word0_raw\":\"0\",\"word1_raw\":32767}";eq(RecordingStore.sampleFields(str)[4],-1);eq(RecordingStore.sampleFields(str.replace("\"0\"","0.1"))[4],-1);eq(RecordingStore.sampleFields(str.replace("\"0\"","0"))[4],10);eq(RecordingStore.sampleFields(str.replace("\"0\"","1"))[4],-1);
  System.out.println("PASS exact, near, ordinary, invalid, fast/fallback JSON, missing/string/fraction/mismatch, flag shift");
 }
}
