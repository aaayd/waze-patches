package androidx.car.app.model;
public final class Alert {
 private final int id; private final CarText title; private final long duration; private CarText subtitle; private CarIcon icon; private AlertCallbackDelegate callback;
 public int actions;
 private Alert(Builder b){id=b.id;title=b.title;duration=b.duration;subtitle=b.subtitle;icon=b.icon;callback=b.callback;actions=b.actions;}
 public int getId(){return id;} public CarText getTitle(){return title;} public CarText getSubtitle(){return subtitle;} public CarIcon getIcon(){return icon;}
 public long getDurationMillis(){return duration;} public AlertCallbackDelegate getCallbackDelegate(){return callback;}
 public static final class Builder {
  final int id; final CarText title; final long duration; CarText subtitle; CarIcon icon; AlertCallbackDelegate callback; int actions;
  public Builder(int alertId,CarText text,long millis){if(millis<=0)throw new IllegalArgumentException("Duration");if(text==null||text.toString().isEmpty())throw new IllegalArgumentException("Title");id=alertId;title=text;duration=millis;}
  public Builder setSubtitle(CarText value){subtitle=value;return this;} public Builder setIcon(CarIcon value){icon=value;return this;}
  /** Fixture only: the main screen's alert has buttons and a callback. */
  public Builder main(Object stub,int buttons){callback=new Delegate(stub);actions=buttons;return this;}
  public Alert build(){return new Alert(this);}
 }
 /** Mirrors AlertCallbackDelegateImpl, whose binder field is part of the library's wire format. */
 public static final class Delegate implements AlertCallbackDelegate { private final Object mCallback; Delegate(Object stub){mCallback=stub;} }
}
