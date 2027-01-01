package com.waze.settings.tree.views;
import android.content.Context;
import android.util.AttributeSet;
import android.view.ViewGroup;
import android.widget.TextView;
/** A section heading. */
public class SettingsTitleText extends ViewGroup {
 public final TextView text;
 public SettingsTitleText(Context c,AttributeSet attributes){super(c);text=new TextView(c);text.setId(104);addView(text,new LayoutParams(-2,-2));}
}
