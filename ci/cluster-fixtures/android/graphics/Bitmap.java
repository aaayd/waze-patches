package android.graphics;
public class Bitmap {
 public enum Config { ARGB_8888 }
 public final int width, height; public final boolean mutable; public boolean recycled;
 private Bitmap(int w,int h,boolean m){width=w;height=h;mutable=m;}
 public static Bitmap createBitmap(int w,int h,Config config){return new Bitmap(w,h,true);}
 public Bitmap copy(Config config,boolean isMutable){return new Bitmap(width,height,isMutable);}
 public void recycle(){recycled=true;}
}
