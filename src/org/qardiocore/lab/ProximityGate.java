package org.qardiocore.lab;
/** User-selected app admission threshold; never substitutes for bonding/authentication. */
public final class ProximityGate {public static final int MIN_RSSI_DBM=-75;public static boolean allowed(Integer rssi,long ageNs){return rssi!=null&&rssi>=MIN_RSSI_DBM&&ageNs>=0&&ageNs<=10000000000L;}private ProximityGate(){}}
