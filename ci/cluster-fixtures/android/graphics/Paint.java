package android.graphics;
public class Paint {
 public static final int ANTI_ALIAS_FLAG=1; public float size;
 public Paint(int flags){}
 public void setColor(int color){} public Typeface setTypeface(Typeface face){return face;} public void setTextSize(float value){size=value;}
 public float ascent(){return -size*0.9f;} public float descent(){return size*0.2f;}
 public float measureText(String value){return value.length()*size*0.5f;}
}
