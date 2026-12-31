package android.graphics;
import java.util.*;
public class Canvas {
 /** Text drawn by the most recent canvas, in drawing order. */
 public static final List<String> text=new ArrayList<>();
 public static int drawables;
 public Canvas(Bitmap bitmap){text.clear();drawables=0;}
 public void drawColor(int color){}
 public void drawText(String value,float x,float y,Paint paint){if(x<0||y<0)throw new AssertionError("Text outside the card");text.add(value);}
}
