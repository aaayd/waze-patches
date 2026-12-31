package androidx.car.app;
public class CarContext extends android.content.ContextWrapper {
    CarContext() { super(null); }
    public <T> T getCarService(Class<T> serviceClass) { throw new RuntimeException("Stub!"); }
}
