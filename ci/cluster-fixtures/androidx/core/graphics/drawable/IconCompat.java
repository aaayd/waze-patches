package androidx.core.graphics.drawable;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
public class IconCompat {
 public final Bitmap bitmap; public final int resource;
 private IconCompat(Bitmap b,int r){bitmap=b;resource=r;}
 public static IconCompat createWithBitmap(Bitmap value){return new IconCompat(value,0);}
 public static IconCompat createWithResource(android.content.Context context,int id){return new IconCompat(null,id);}
 public Drawable loadDrawable(android.content.Context context){return new Drawable(resource);}
}
