package androidx.car.app.navigation.model;
import androidx.car.app.model.CarIcon;
public final class MessageInfo implements NavigationTemplate.NavigationInfo {
 public final String title, text; public final CarIcon image;
 private MessageInfo(Builder b){title=b.title;text=b.text;image=b.image;}
 public static final class Builder {
  final String title; String text; CarIcon image;
  public Builder(CharSequence value){if(value.length()==0)throw new IllegalArgumentException("Title");title=value.toString();}
  public Builder setText(CharSequence value){text=value.toString();return this;} public Builder setImage(CarIcon value){image=java.util.Objects.requireNonNull(value);return this;}
  public MessageInfo build(){return new MessageInfo(this);}
 }
}
