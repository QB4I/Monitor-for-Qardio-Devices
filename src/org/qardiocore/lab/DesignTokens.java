package org.qardiocore.lab;
import android.content.Context;import android.graphics.Color;import android.graphics.Typeface;import android.graphics.drawable.GradientDrawable;import android.view.ContextThemeWrapper;
/** Semantic consumer roles. Native widgets differ across platforms; these meanings do not. */
public final class DesignTokens {
 public static final int SPACE_XS=4,SPACE_SM=8,SPACE_MD=12,SPACE_LG=20,SPACE_XL=28,TOUCH=48,RADIUS=16,RADIUS_CARD=16,RADIUS_ACTION=12,RADIUS_ROW=8;
 public static final int TYPE_TITLE=28,TYPE_SECTION=19,TYPE_BODY=16,TYPE_CAPTION=14,TYPE_METRIC=30,TYPE_SUBTITLE=24;
 public final boolean dark;public final int background,surface,raised,text,secondary,disabled,accent,onAccent,warning,error,success,outline,gridMinor,gridMajor,trace;
 public DesignTokens(boolean d){dark=d;background=c(d?"#0D1512":"#F7F9F8");surface=c(d?"#16221C":"#FFFFFF");raised=c(d?"#203027":"#EAF2ED");text=c(d?"#EEF7F1":"#172B21");secondary=c(d?"#AEC2B5":"#52695B");disabled=c(d?"#7F9587":"#6E7E74");accent=c(d?"#70E2AD":"#146D4D");onAccent=c(d?"#092318":"#FFFFFF");warning=c(d?"#F2C56B":"#785500");error=c(d?"#FFB2AD":"#A12B31");success=accent;outline=c(d?"#354C3E":"#D9E4DD");gridMinor=c(d?"#1C2D23":"#EEF3EF");gridMajor=c(d?"#2B4133":"#DCE8DF");trace=c(d?"#70E2AD":"#146D4D");}
 private static int c(String value){return Color.parseColor(value);}public static int dp(Context c,int n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
 public GradientDrawable shape(int color,int radius,boolean border){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(radius);if(border)d.setStroke(1,outline);return d;}
 public Context dialogContext(Context c){return new ContextThemeWrapper(c,dark?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert);}
 public static int graphHeightDp(int availableHeightDp,float fontScale){return Math.max(180,Math.min(420,Math.round(availableHeightDp*(fontScale>=1.5f?.34f:.43f))));}
}
