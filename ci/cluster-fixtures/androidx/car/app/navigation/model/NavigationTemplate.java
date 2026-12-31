package androidx.car.app.navigation.model;
import androidx.car.app.model.*;
public final class NavigationTemplate implements Template {
 public interface NavigationInfo { }
 private final NavigationInfo info; private final ActionStrip strip, mapStrip; private final CarColor color; private final TravelEstimate estimate;
 private NavigationTemplate(Builder b){info=b.info;strip=b.strip;mapStrip=b.mapStrip;color=b.color;estimate=b.estimate;}
 public NavigationInfo getNavigationInfo(){return info;} public ActionStrip getActionStrip(){return strip;} public ActionStrip getMapActionStrip(){return mapStrip;}
 public CarColor getBackgroundColor(){return color;} public TravelEstimate getDestinationTravelEstimate(){return estimate;}
 public static final class Builder {
  NavigationInfo info; ActionStrip strip, mapStrip; CarColor color; TravelEstimate estimate;
  public Builder setNavigationInfo(NavigationInfo value){info=java.util.Objects.requireNonNull(value);return this;}
  public Builder setActionStrip(ActionStrip value){strip=java.util.Objects.requireNonNull(value);return this;}
  public Builder setMapActionStrip(ActionStrip value){mapStrip=java.util.Objects.requireNonNull(value);return this;}
  public Builder setBackgroundColor(CarColor value){color=java.util.Objects.requireNonNull(value);return this;}
  public Builder setDestinationTravelEstimate(TravelEstimate value){estimate=java.util.Objects.requireNonNull(value);return this;}
  public NavigationTemplate build(){if(strip==null)throw new IllegalStateException("Action strip for this template must be set");return new NavigationTemplate(this);}
 }
}
