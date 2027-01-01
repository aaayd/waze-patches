package android.view;
import android.content.Context;
public class View {
 public static final int VISIBLE=0, GONE=8;
 private Object tag; private final Context context; ViewGroup parent; private int id=-1, visibility=VISIBLE;
 public interface OnClickListener { void onClick(View view); }
 public View(Context c){context=c;}
 public void setTag(Object value){tag=value;} public Object getTag(){return tag;}
 public void setId(int value){id=value;} public int getId(){return id;}
 public void setVisibility(int value){visibility=value;} public int getVisibility(){return visibility;}
 public ViewGroup getParent(){return parent;}
 public Context getContext(){return context;}
 public void setOnClickListener(OnClickListener listener){}
 public void setPadding(int left,int top,int right,int bottom){}
 @SuppressWarnings("unchecked") public <T extends View> T findViewWithTag(Object wanted){return wanted.equals(tag)?(T)this:null;}
 @SuppressWarnings("unchecked") public <T extends View> T findViewById(int wanted){return wanted!=-1&&wanted==id?(T)this:null;}
}
