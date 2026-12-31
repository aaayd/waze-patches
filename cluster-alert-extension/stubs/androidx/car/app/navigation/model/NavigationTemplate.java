package androidx.car.app.navigation.model;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.Template;
public final class NavigationTemplate implements Template {
    public interface NavigationInfo { }
    public NavigationInfo getNavigationInfo() { throw new RuntimeException("Stub!"); }
    public ActionStrip getActionStrip() { throw new RuntimeException("Stub!"); }
    public ActionStrip getMapActionStrip() { throw new RuntimeException("Stub!"); }
    public CarColor getBackgroundColor() { throw new RuntimeException("Stub!"); }
    public TravelEstimate getDestinationTravelEstimate() { throw new RuntimeException("Stub!"); }
    public static final class Builder {
        public Builder() { throw new RuntimeException("Stub!"); }
        public Builder setNavigationInfo(NavigationInfo info) { throw new RuntimeException("Stub!"); }
        public Builder setActionStrip(ActionStrip strip) { throw new RuntimeException("Stub!"); }
        public Builder setMapActionStrip(ActionStrip strip) { throw new RuntimeException("Stub!"); }
        public Builder setBackgroundColor(CarColor color) { throw new RuntimeException("Stub!"); }
        public Builder setDestinationTravelEstimate(TravelEstimate estimate) { throw new RuntimeException("Stub!"); }
        public NavigationTemplate build() { throw new RuntimeException("Stub!"); }
    }
}
