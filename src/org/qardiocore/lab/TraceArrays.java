package org.qardiocore.lab;
import org.json.JSONArray;
/** Copies bounded diagnostic arrays; nonfinite display values remain explicit nulls. */
public final class TraceArrays {
 public static JSONArray of(int[] values){JSONArray a=new JSONArray();for(int v:values)a.put(v);return a;}
 public static JSONArray of(float[] values){JSONArray a=new JSONArray();for(float v:values)a.put(Float.isNaN(v)||Float.isInfinite(v)?org.json.JSONObject.NULL:Double.valueOf(v));return a;}
 public static JSONArray of(double[] values){JSONArray a=new JSONArray();for(double v:values)a.put(Double.isNaN(v)||Double.isInfinite(v)?org.json.JSONObject.NULL:Double.valueOf(v));return a;}
 private TraceArrays(){}
}
