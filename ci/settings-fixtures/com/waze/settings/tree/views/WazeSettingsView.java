package com.waze.settings.tree.views;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
/** A settings row: a hidden icon, a title and the line drawn under the row. */
public class WazeSettingsView extends ViewGroup {
 public String title, subtitle;
 public final ImageView icon; public final View separator;
 public WazeSettingsView(Context c){super(c);
  icon=new ImageView(c);icon.setId(101);TextView key=new TextView(c);key.setId(102);separator=new View(c);separator.setId(103);
  LayoutParams any=new LayoutParams(-2,-2);addView(icon,any);addView(key,any);addView(separator,any);}
 public void N(String text){title=text;} public void P(String text){subtitle=text;} public void B(int value){}
}
