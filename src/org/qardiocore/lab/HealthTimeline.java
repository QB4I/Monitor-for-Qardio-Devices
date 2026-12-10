package org.qardiocore.lab;
import org.json.*;
/** Portable typed timeline. No device commands or automatic platform writes. */
public final class HealthTimeline {
 public enum Kind { CORE_ECG_SEGMENT, HEART_RATE, RR, HRV, MOTION, RECOVERY, BLOOD_PRESSURE, ANNOTATION, MAP, ARM_PULSE, ARM_STATUS_FLAG, DEVICE_EVENT }
 public final Kind kind;public final MetricLineage lineage;public final JSONObject data;
 public HealthTimeline(Kind kind,MetricLineage lineage,JSONObject data){if(kind==null||lineage==null||data==null)throw new IllegalArgumentException();this.kind=kind;this.lineage=lineage;try{this.data=new JSONObject(data.toString());}catch(JSONException e){throw new IllegalArgumentException("Invalid timeline snapshot",e);}}
 public JSONObject json(){JSONObject o=new JSONObject();Session.put(o,"kind",kind.name());Session.put(o,"lineage",lineage.json());Session.put(o,"data",data);return o;}
}
