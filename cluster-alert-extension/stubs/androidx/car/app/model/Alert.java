package androidx.car.app.model;
public final class Alert {
    public int getId() { throw new RuntimeException("Stub!"); }
    public CarText getTitle() { throw new RuntimeException("Stub!"); }
    public CarText getSubtitle() { throw new RuntimeException("Stub!"); }
    public CarIcon getIcon() { throw new RuntimeException("Stub!"); }
    public long getDurationMillis() { throw new RuntimeException("Stub!"); }
    public AlertCallbackDelegate getCallbackDelegate() { throw new RuntimeException("Stub!"); }
    public static final class Builder {
        public Builder(int alertId, CarText title, long durationMillis) { throw new RuntimeException("Stub!"); }
        public Builder setSubtitle(CarText subtitle) { throw new RuntimeException("Stub!"); }
        public Builder setIcon(CarIcon icon) { throw new RuntimeException("Stub!"); }
        public Alert build() { throw new RuntimeException("Stub!"); }
    }
}
