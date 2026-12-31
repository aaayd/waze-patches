package android.os;
import java.util.*;
/** Runs posted work at once and keeps delayed work for a test to fire. */
public class Handler {
 public static final class Delayed { public final Runnable task; public final long delay; Delayed(Runnable t,long d){task=t;delay=d;} }
 public static final List<Delayed> delayed=new ArrayList<>();
 public Handler(Looper looper){}
 public boolean post(Runnable task){task.run();return true;}
 public boolean postDelayed(Runnable task,long delay){delayed.add(new Delayed(task,delay));return true;}
 public void removeCallbacks(Runnable task){delayed.removeIf(item->item.task==task);}
}