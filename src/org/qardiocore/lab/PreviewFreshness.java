package org.qardiocore.lab;
/** Monotonic freshness of the exact snapshot displayed, independent of later packets. */
public final class PreviewFreshness {
 public static final long MAX_AGE_NS=2000000000L;
 private PreviewFreshness(){}
 public static boolean fresh(long now,long arrival){return arrival>0&&now>=arrival&&now-arrival<=MAX_AGE_NS;}
}
