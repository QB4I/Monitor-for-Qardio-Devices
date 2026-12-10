package org.qardiocore.lab;
/** Product identity is independent of hardware compatibility and distribution signing. */
public final class AppBrand {
 public static final String CONSUMER="Monitor for Qardio Devices",INTERNAL="Core QA Fleet",COMPATIBILITY="Compatible with selected QardioCore hardware.";
 public static final String SUPPORT_COPY="No ads. By design. Support keeps it that way.";
 public static final String SAFETY="For recording and review only. Not for diagnosis or emergency monitoring. Seek a qualified clinician for interpretation. Independent software; not the device manufacturer's application.";
 public static final String PACEMAKER="Follow your implanted-device clinician's guidance and the hardware manufacturer's contraindications before use; this software does not establish compatibility.";
 public static String name(boolean internal){return internal?INTERNAL:CONSUMER;}private AppBrand(){}
}
