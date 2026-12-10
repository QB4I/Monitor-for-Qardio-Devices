package org.qardiocore.lab;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;

/** Original schematic vectors, drawn for this project. No product artwork or photos. */
public final class DeviceIllustration extends View {
 public enum Kind {
  CORE("ECG chest strap"), ARM("Blood-pressure cuff"), ARM2("Blood-pressure cuff, generation 2"), BASE("Round bathroom scale"), TEMP("Handheld infrared thermometer");
  final String description;Kind(String description){this.description=description;}
 }
 private final Kind kind;private final DesignTokens theme;private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);private final Path path=new Path();
 public DeviceIllustration(Context c,Kind kind,DesignTokens theme){super(c);this.kind=kind;this.theme=theme;setContentDescription(kind.description);}
 private void fill(Canvas c,int color,float l,float t,float r,float b,float radius){paint.setColor(color);paint.setStyle(Paint.Style.FILL);c.drawRoundRect(l,t,r,b,radius,radius,paint);}
 private void line(Canvas c,int color,float width,float... xy){paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(width);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);path.reset();path.moveTo(xy[0],xy[1]);for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);c.drawPath(path,paint);}
 private void outline(Canvas c,int color,float l,float top,float r,float b,float radius){paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2);c.drawRoundRect(l,top,r,b,radius,radius,paint);}
 private void oval(Canvas c,int color,float l,float t,float r,float b){paint.setColor(color);paint.setStyle(Paint.Style.FILL);c.drawOval(l,t,r,b,paint);}
 @Override protected void onDraw(Canvas c){super.onDraw(c);float scale=Math.min(getWidth()/160f,getHeight()/112f);c.save();c.translate((getWidth()-160*scale)/2,(getHeight()-112*scale)/2);c.scale(scale,scale);
  int body=theme.dark?0xffe5eeeb:0xfff6faf8,edge=theme.dark?0xff6c8e82:0xff80998f,ink=0xff253d36,metal=0xffaec6bd,accent=theme.dark?0xff76dfb1:0xff23825f;
  if(kind==Kind.CORE){
   // Curved textile belt, with the broad three-contact ECG body across its front.
   paint.setColor(edge);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(10);c.drawOval(9,21,151,98,paint);
   fill(c,ink,4,48,156,76,9);fill(c,edge,27,34,134,84,22);fill(c,body,30,35,131,80,20);
   oval(c,metal,39,44,61,67);oval(c,metal,69,42,92,66);oval(c,metal,102,44,123,67);
   line(c,accent,2.5f,44,75,62,75,68,69,75,78,82,69,89,75,116,75);
  }else if(kind==Kind.ARM||kind==Kind.ARM2){
   // A fabric cuff loop and an integrated control housing; the 2 badge is a model label, not a hardware claim.
   oval(c,edge,15,16,111,108);oval(c,ink,22,25,105,100);oval(c,metal,34,34,92,92);
   fill(c,ink,59,29,144,94,13);line(c,edge,2,68,84,134,84);line(c,edge,2,72,89,130,89);
   fill(c,edge,58,13,148,58,15);fill(c,body,61,13,147,53,13);if(!theme.dark)outline(c,edge,61,13,147,53,13);line(c,metal,3,70,22,132,22);
   oval(c,accent,118,31,129,42);line(c,edge,2,132,31,139,31);
   if(kind==Kind.ARM2){oval(c,accent,124,65,154,95);paint.setStyle(Paint.Style.FILL);paint.setColor(theme.dark?ink:Color.WHITE);paint.setTypeface(Typeface.DEFAULT_BOLD);paint.setTextSize(23);paint.setTextAlign(Paint.Align.CENTER);c.drawText("2",139,88,paint);}
  }else if(kind==Kind.BASE){
   oval(c,edge,26,5,138,109);oval(c,body,24,3,136,103);if(!theme.dark){paint.setColor(edge);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2);c.drawOval(24,3,136,103,paint);}
   fill(c,metal,42,27,65,50,8);fill(c,metal,95,27,118,50,8);fill(c,metal,42,62,65,86,8);fill(c,metal,95,62,118,86,8);
   fill(c,ink,64,11,99,26,5);line(c,accent,2,70,18,75,18,79,18,84,18,88,18,93,18);oval(c,accent,76,48,85,57);
  }else{
   c.save();c.rotate(20,80,56);fill(c,edge,52,10,106,109,16);fill(c,body,54,8,103,106,14);if(!theme.dark)outline(c,edge,54,8,103,106,14);
   fill(c,body,45,5,110,37,13);if(!theme.dark)outline(c,edge,45,5,110,37,13);fill(c,edge,45,7,60,34,5);oval(c,ink,46,11,56,30);
   fill(c,ink,62,40,95,67,5);fill(c,metal,66,44,91,61,2);line(c,accent,2,70,49,76,49,80,49,86,49);
   oval(c,accent,70,74,88,92);oval(c,edge,75,96,83,100);c.restore();
  }
  c.restore();
 }
 public static LinearLayout card(Activity a,LinearLayout parent,DesignTokens t,Kind kind,String name,String status,String detail,Runnable action){
  LinearLayout card=new LinearLayout(a){@Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(info);info.setClassName(Button.class.getName());}};
  card.setOrientation(LinearLayout.HORIZONTAL);card.setGravity(Gravity.CENTER_VERTICAL);int pad=DesignTokens.dp(a,12);card.setPadding(pad,pad,pad,pad);card.setMinimumHeight(DesignTokens.dp(a,104));
  card.setBackground(new RippleDrawable(ColorStateList.valueOf(t.dark?0x24ffffff:0x16000000),t.shape(t.surface,DesignTokens.dp(a,20),true),null));card.setClickable(true);card.setFocusable(true);card.setOnClickListener(v->action.run());
  card.setContentDescription(name+", "+kind.description+". "+status+(detail.isEmpty()?"":". "+detail));
  DeviceIllustration illustration=new DeviceIllustration(a,kind,t);illustration.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
  int width=a.getResources().getConfiguration().screenWidthDp<350?92:112;card.addView(illustration,new LinearLayout.LayoutParams(DesignTokens.dp(a,width),DesignTokens.dp(a,80)));
  LinearLayout words=new LinearLayout(a);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(pad,0,0,0);words.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);card.addView(words,new LinearLayout.LayoutParams(0,-2,1));
  TextView title=new TextView(a);title.setText(name);title.setTextColor(t.text);title.setTextSize(18);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);words.addView(title);
  TextView state=new TextView(a);state.setText(status);state.setTextColor(t.secondary);state.setTextSize(13);state.setPadding(0,DesignTokens.dp(a,5),0,0);words.addView(state);
  if(!detail.isEmpty()){TextView caption=new TextView(a);caption.setText(detail);caption.setTextColor(t.secondary);caption.setTextSize(12);caption.setPadding(0,DesignTokens.dp(a,3),0,0);words.addView(caption);}
  TextView chevron=new TextView(a);chevron.setText("›");chevron.setTextSize(26);chevron.setTextColor(t.secondary);chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);card.addView(chevron,new LinearLayout.LayoutParams(DesignTokens.dp(a,18),-2));
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=DesignTokens.dp(a,10);parent.addView(card,lp);return card;
 }
}
