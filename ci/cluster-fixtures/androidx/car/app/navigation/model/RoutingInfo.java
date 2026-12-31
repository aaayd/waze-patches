package androidx.car.app.navigation.model;
import androidx.car.app.model.*;
public final class RoutingInfo implements NavigationTemplate.NavigationInfo {
 private final Step step, next; private final Distance distance; private final CarIcon junction; private final boolean loading;
 private RoutingInfo(Builder b){step=b.step;next=b.next;distance=b.distance;junction=b.junction;loading=b.loading;}
 public Step getCurrentStep(){return step;} public Distance getCurrentDistance(){return distance;} public Step getNextStep(){return next;}
 public CarIcon getJunctionImage(){return junction;} public boolean isLoading(){return loading;}
 public static final class Builder {
  Step step, next; Distance distance; CarIcon junction; boolean loading;
  public Builder setCurrentStep(Step s,Distance d){step=java.util.Objects.requireNonNull(s);distance=java.util.Objects.requireNonNull(d);return this;}
  public Builder setNextStep(Step s){next=java.util.Objects.requireNonNull(s);return this;}
  public Builder setJunctionImage(CarIcon icon){junction=java.util.Objects.requireNonNull(icon);return this;}
  public Builder setLoading(boolean value){loading=value;return this;}
  public RoutingInfo build(){if(!loading&&(step==null||distance==null))throw new IllegalStateException("Current step and distance must be set");return new RoutingInfo(this);}
 }
}
