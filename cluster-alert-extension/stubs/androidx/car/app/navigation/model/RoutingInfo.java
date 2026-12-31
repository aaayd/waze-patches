package androidx.car.app.navigation.model;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.Distance;
public final class RoutingInfo implements NavigationTemplate.NavigationInfo {
    public Step getCurrentStep() { throw new RuntimeException("Stub!"); }
    public Distance getCurrentDistance() { throw new RuntimeException("Stub!"); }
    public Step getNextStep() { throw new RuntimeException("Stub!"); }
    public boolean isLoading() { throw new RuntimeException("Stub!"); }
    public static final class Builder {
        public Builder() { throw new RuntimeException("Stub!"); }
        public Builder setCurrentStep(Step step, Distance distance) { throw new RuntimeException("Stub!"); }
        public Builder setNextStep(Step step) { throw new RuntimeException("Stub!"); }
        public Builder setJunctionImage(CarIcon image) { throw new RuntimeException("Stub!"); }
        public RoutingInfo build() { throw new RuntimeException("Stub!"); }
    }
}
