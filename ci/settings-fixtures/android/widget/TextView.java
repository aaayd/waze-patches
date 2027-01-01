package android.widget;
import android.content.Context;
import android.view.View;
public class TextView extends View {
 public CharSequence text; public int colour=0xFF202124;
 public TextView(Context c){super(c);} public void setText(CharSequence value){text=value;} public int getCurrentTextColor(){return colour;}
}
