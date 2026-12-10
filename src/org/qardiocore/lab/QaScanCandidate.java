package org.qardiocore.lab;
import java.util.List;import java.util.Locale;
/** Discovery admission only. GATT model/serial and normal security still verify a selected device. */
public final class QaScanCandidate {
 public static boolean matches(String name,List<String> services,boolean observedKnownAddress){if(observedKnownAddress)return true;if(services!=null)for(String service:services)if("0e3c75d9-6545-4ee6-a651-402e73c709e8".equalsIgnoreCase(service)||"5bdb282c-5361-4907-ba87-1293d2f7794b".equalsIgnoreCase(service))return true;if(name==null)return false;String key=name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]","");return key.startsWith("qardiocore")||key.equals("c100")||name.trim().toLowerCase(Locale.ROOT).matches("c100[-_ ].+");}
 private QaScanCandidate(){}
}
