package org.qardiocore.lab;
import org.json.*;import java.io.*;
/** Lexical resource bound before untrusted JSON reaches a recursive parser. */
public final class JsonBoundary {
 public static JSONObject object(String text,int maximum)throws IOException {if(text.length()>maximum)throw new IOException("Recording metadata is too large");int depth=0,tokens=0;boolean quoted=false,escaped=false;for(int i=0;i<text.length();i++){char c=text.charAt(i);if(quoted){if(escaped)escaped=false;else if(c=='\\')escaped=true;else if(c=='\"')quoted=false;continue;}if(c=='\"'){quoted=true;tokens++;}else if(c=='{'||c=='['){if(++depth>32)throw new IOException("Recording metadata is too complex");tokens++;}else if(c=='}'||c==']'){if(--depth<0)throw new IOException("Invalid recording metadata");}else if(c==','||c==':')tokens++;if(tokens>64000)throw new IOException("Recording metadata is too complex");}if(quoted||depth!=0)throw new IOException("Recording metadata is truncated");try{return new JSONObject(text);}catch(JSONException bad){throw new IOException("Invalid recording metadata",bad);}}
 private JsonBoundary(){}
}
