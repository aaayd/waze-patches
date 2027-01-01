package android.content.res;
import java.util.*;
public class Resources {
 public final Map<String,Integer> ids=new HashMap<>(Map.of("id/settingsViewIcon",101,"id/settingsViewKey",102,"id/settingsViewSeparator",103,"id/settingsTitleText",104));
 private final android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();
 public android.util.DisplayMetrics getDisplayMetrics(){return metrics;}
 public int getIdentifier(String name,String type,String pkg) {
  if (!pkg.equals("com.waze")) throw new AssertionError("Wrong package");
  return ids.getOrDefault(type+"/"+name,0);
 }
}
