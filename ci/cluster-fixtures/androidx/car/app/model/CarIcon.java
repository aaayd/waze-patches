package androidx.car.app.model;
import androidx.core.graphics.drawable.IconCompat;
public final class CarIcon {
 private final IconCompat icon; private CarIcon(IconCompat value){icon=value;}
 public IconCompat getIcon(){return icon;}
 public static final class Builder { private final IconCompat icon; public Builder(IconCompat value){if(value==null)throw new NullPointerException();icon=value;} public CarIcon build(){return new CarIcon(icon);} }
}
