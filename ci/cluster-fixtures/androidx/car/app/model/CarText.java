package androidx.car.app.model;
public final class CarText {
 private final String text; private CarText(String value){text=value;}
 public static CarText create(CharSequence value){return new CarText(value.toString());}
 @Override public String toString(){return text;}
}
