package androidx.car.app.navigation;
import local.wazemaps.cluster.ClusterAlerts;
/** Records what the car is told, with the patch's entry hooks in place and the library's own guards. */
public class NavigationManager {
 public boolean navigating, callback; public int starts, ends;
 public void setNavigationManagerCallback(Object value){ClusterAlerts.navigation(this);callback=true;}
 public void navigationStarted(){ClusterAlerts.started(this);if(navigating)return;if(!callback)throw new IllegalStateException("No callback has been set");navigating=true;starts++;}
 public void navigationEnded(){ClusterAlerts.ended(this);if(!navigating)return;navigating=false;ends++;}
}
