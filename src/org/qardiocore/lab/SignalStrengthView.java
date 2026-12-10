package org.qardiocore.lab;
import android.content.Context;import android.graphics.*;import android.view.View;
/** Qualitative RSSI rings. Not a ranging instrument. */
public final class SignalStrengthView extends View {
 private final int rssi;private final DesignTokens theme;private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
 public SignalStrengthView(Context context,int rssi,boolean dark){super(context);this.rssi=rssi;theme=new DesignTokens(dark);setContentDescription(label(rssi)+". Bluetooth signal strength, not physical distance.");setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);}
 public static String label(int rssi){return rssi==0?"Signal unavailable":rssi>=-60?"Very close":rssi>=-75?"Nearby":"Weak signal";}
 public static int fromRow(String row){try{String[] parts=row.split("\\|");return Integer.parseInt(parts[parts.length-1].trim().split(" ")[0]);}catch(Exception ignored){return -127;}}
 @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),DesignTokens.dp(getContext(),52));}
 @Override protected void onDraw(Canvas canvas){float d=getResources().getDisplayMetrics().density;int bands=rssi==0?0:rssi>=-60?3:rssi>=-75?2:1;pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(3*d);for(int i=0;i<3;i++){float radius=(9+i*8)*d;pen.setColor(i<bands?theme.accent:theme.outline);canvas.drawArc(new RectF(30*d-radius,44*d-radius,30*d+radius,44*d+radius),215,110,false,pen);}pen.setStyle(Paint.Style.FILL);pen.setColor(theme.secondary);pen.setTextSize(14*getResources().getDisplayMetrics().scaledDensity);canvas.drawText(label(rssi),68*d,32*d,pen);}
}
