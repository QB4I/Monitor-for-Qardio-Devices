package org.qardiocore.lab;
/** Presentation-only terminal acknowledgement. Active work and errors never expire here. */
public final class ExportNotice {
 private String id="";private long began;private boolean temporary;
 public boolean visible(String jobId,boolean transientNotice,long nowMs){String next=jobId==null?"":jobId;if(!transientNotice){temporary=false;id=next;return true;}if(!temporary||!next.equals(id)||nowMs<began){id=next;began=nowMs;temporary=true;}return nowMs-began<8000;}
}
