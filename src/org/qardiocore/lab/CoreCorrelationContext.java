package org.qardiocore.lab;
import org.json.*;
/** Read-only cross-device observation, never a control path or substitute for raw Core logs. */
public final class CoreCorrelationContext {
 private static volatile String latest="{}";
 public static void publish(JSONObject value){latest=value.toString();}
 public static JSONObject snapshot(){try{return new JSONObject(latest);}catch(Exception e){return new JSONObject();}}
 private CoreCorrelationContext(){}
}
