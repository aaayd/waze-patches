package androidx.car.app;
import androidx.car.app.model.Alert;
import java.util.*;
import local.wazemaps.cluster.ClusterAlerts;
/** Records what reaches the car, with the patch's two entry hooks in place. */
public class AppManager {
 public final List<Alert> shown=new ArrayList<>(); public final List<Integer> dismissed=new ArrayList<>();
 public void showAlert(Alert alert){ClusterAlerts.shown(this,alert);shown.add(alert);}
 public void dismissAlert(int id){ClusterAlerts.dismissed(this,id);dismissed.add(id);}
}
