package android.widget;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.View;
public class ImageView extends View {
 public Drawable drawable;
 public ImageView(Context c){super(c);setVisibility(GONE);} public void setImageDrawable(Drawable value){drawable=value;}
}
