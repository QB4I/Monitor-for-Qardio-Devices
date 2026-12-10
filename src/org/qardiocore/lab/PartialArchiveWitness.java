package org.qardiocore.lab;

import java.util.List;

/** Byte identity only. Caller must independently establish session, connection and window ownership. */
public final class PartialArchiveWitness {
 public static final int PACKET_BYTES=20, ENVELOPE_BYTES=4080;
 // Conservative evidence floor, not an ECG amplitude/physiology rule. All packets must match.
 public static final int MIN_PACKETS=20, MIN_PREFIX_PACKETS=8;
 public static final class Candidate {
  public final String identity; public final int counter; public final long seconds; private final byte[] payload;
  public Candidate(String identity,int counter,long seconds,byte[] payload){this.identity=identity;this.counter=counter;this.seconds=seconds;this.payload=payload==null?new byte[0]:payload.clone();}
 }
 public static final class Match {
  public final int candidateIndex; public final String reason; private final int[] offsets;
  private Match(int index,String reason,int[] offsets){candidateIndex=index;this.reason=reason;this.offsets=offsets.clone();}
  public boolean accepted(){return candidateIndex>=0;}
  public int[] offsets(){return offsets.clone();}
 }
 private static Match reject(String why){return new Match(-1,why,new int[0]);}
 /** Candidates must already be independently CRC/framing validated and exact duplicates removed. */
 public static Match identify(List<byte[]> fragments,List<Candidate> candidates,int anchorCounter,long anchorSeconds){
  if(anchorCounter<1||anchorCounter>65535||anchorSeconds<0||anchorSeconds>0xffffffffL)return reject("INVALID_ANCHOR");
  if(fragments==null||fragments.size()<MIN_PACKETS||fragments.size()>=ENVELOPE_BYTES/PACKET_BYTES)return reject("INSUFFICIENT_OR_COMPLETE_WINDOW");
  for(byte[] fragment:fragments)if(fragment==null||fragment.length!=PACKET_BYTES)return reject("UNSUPPORTED_FRAGMENT_SIZE");
  if(candidates==null||candidates.isEmpty()||candidates.size()>128)return reject("CANDIDATE_BOUND");
  int winner=-1;int[] winningOffsets=null;
  // Deliberately test payload ambiguity BEFORE counter/time eligibility. A conflicting
  // header must not hide a second byte-identical candidate from the collision veto.
  for(int c=0;c<candidates.size();c++){
   Candidate candidate=candidates.get(c);if(candidate==null||candidate.payload.length!=ENVELOPE_BYTES)continue;
   int[] offsets=orderedUniqueOffsets(fragments,candidate.payload);if(offsets==null)continue;
   if(winner>=0)return reject("MULTIPLE_PAYLOAD_WITNESSES");winner=c;winningOffsets=offsets;
  }
  if(winner<0)return reject("NO_UNIQUE_ORDERED_PAYLOAD_WITNESS");
  Candidate candidate=candidates.get(winner);int expected=anchorCounter==65535?1:anchorCounter+1;
  if(candidate.counter!=expected)return reject("NOT_IMMEDIATE_COUNTER_SUCCESSOR");
  if(candidate.seconds<0||candidate.seconds>0xffffffffL)return reject("INVALID_DEVICE_SECONDS");
  long delta=candidate.seconds-anchorSeconds;
  // Supported fixed 1,020-sample blocks have observed whole-second increments 5 or 6.
  // This gate is a consistency check, not a conversion of counters to elapsed time.
  if(delta!=5&&delta!=6)return reject("DEVICE_TIME_INCONSISTENT");
  return new Match(winner,"UNIQUE_ORDERED_PARTIAL_LIVE_PAYLOAD",winningOffsets);
 }
 private static int[] orderedUniqueOffsets(List<byte[]> fragments,byte[] payload){
  int[] offsets=new int[fragments.size()];int previous=-1;
  for(int f=0;f<fragments.size();f++){
   byte[] fragment=fragments.get(f);int location=-1;
   for(int offset=0;offset<=payload.length-PACKET_BYTES;offset+=PACKET_BYTES){
    boolean equal=true;for(int b=0;b<PACKET_BYTES;b++)if(payload[offset+b]!=fragment[b]){equal=false;break;}
    if(equal){if(location>=0)return null;location=offset;}
   }
   if(location<0||location<=previous)return null;offsets[f]=location;previous=location;
  }
  for(int i=0;i<MIN_PREFIX_PACKETS;i++)if(offsets[i]!=i*PACKET_BYTES)return null;
  return offsets;
 }
 private PartialArchiveWitness(){}
}
