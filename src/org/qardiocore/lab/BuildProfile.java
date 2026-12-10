package org.qardiocore.lab;
/** Staging replaces constants per artifact; no remote feature flags or store claims. */
public final class BuildProfile {
 public enum Channel { ENGINEERING, BETA, PRODUCTION }
 public static final String VERSION="0.0.0.1-alpha";
 public static final Channel CHANNEL=Channel.ENGINEERING;
 public static final boolean FULL_DIAGNOSTICS=true;
 public static final boolean FLEET=false;
 public static final boolean INTERNAL_ENTITLEMENTS=true;
 public static final boolean INCLUDE_RESEARCH_ASSETS=true;
 public static final String INDEPENDENT_NAME="Monitor for Qardio Devices";
 public static final String COMPATIBILITY_STATEMENT="Compatible with selected QardioCore hardware.";
 public static String channel(){return CHANNEL.name();}
 private BuildProfile(){}
}
