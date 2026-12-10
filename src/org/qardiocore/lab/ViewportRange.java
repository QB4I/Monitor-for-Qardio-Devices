package org.qardiocore.lab;
/** Platform-free viewport geometry shared by gesture, button and accessibility paths. */
public final class ViewportRange {
 private static double finite(double n){return Double.isNaN(n)||Double.isInfinite(n)?0:n;}
 public static double start(double requested,double span,double duration){return Math.max(0,Math.min(finite(requested),Math.max(0,finite(duration)-Math.max(1,finite(span)))));}
 public static double cursor(double requested,double start,double span,double duration){double end=Math.min(Math.max(0,finite(duration)),start+Math.max(1,finite(span)));return Math.max(start,Math.min(Math.max(start,end-.005),finite(requested)));}
 private ViewportRange(){}
}
