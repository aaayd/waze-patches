package androidx.car.app;
public abstract class Screen {
 private final CarContext context; public int invalidations;
 protected Screen(CarContext c){context=c;}
 public final CarContext getCarContext(){return context;}
 public final void invalidate(){invalidations++;}
}
