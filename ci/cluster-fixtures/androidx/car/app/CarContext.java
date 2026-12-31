package androidx.car.app;
public class CarContext extends android.content.Context {
 public final AppManager manager=new AppManager();
 /** Every session shares the application's preferences. */
 private final android.content.Context application;
 public CarContext(android.content.Context app){application=app;}
 @Override public android.content.SharedPreferences getSharedPreferences(String name,int mode){return application.getSharedPreferences(name,mode);}
 @SuppressWarnings("unchecked") public <T> T getCarService(Class<T> type){if(type!=AppManager.class)throw new AssertionError("Unexpected car service");return (T)manager;}
}
