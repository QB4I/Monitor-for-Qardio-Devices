package org.qardiocore.lab;
/** Pure midpoint anchor calculation shared with gesture regression tests. */
public final class ZoomAnchor{public static double start(double oldStart,double oldSpan,double newSpan,double fraction,double duration){double f=Math.max(0,Math.min(1,fraction));return Math.max(0,Math.min(Math.max(0,duration-newSpan),oldStart+oldSpan*f-newSpan*f));}private ZoomAnchor(){}}
