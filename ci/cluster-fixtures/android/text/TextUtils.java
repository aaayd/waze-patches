package android.text;
public class TextUtils {
 public enum TruncateAt { END }
 public static CharSequence ellipsize(CharSequence value,TextPaint paint,float width,TruncateAt where){
  String text=value.toString();
  while(text.length()>1 && paint.measureText(text)>width) text=text.substring(0,text.length()-2)+"\u2026";
  return text;
 }
}
