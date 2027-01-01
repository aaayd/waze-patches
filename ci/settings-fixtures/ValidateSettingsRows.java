import java.util.*;
import android.view.*;
import android.content.Context;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.waze.settings.tree.views.SettingsTitleText;
import com.waze.settings.tree.views.WazeSettingsView;
import local.wazemaps.themes.*;
import local.wazemaps.alerts.AlertDistance;
import local.wazemaps.cluster.ClusterAlertSettings;
/** Runs the production row decorators against Waze's main settings page in every selection and order. */
public class ValidateSettingsRows {
 static final String[] TAGS={"morphe_themes","morphe_icon_pack","morphe_alert_distance","morphe_cluster_alerts","morphe_aa_setup"};
 static final String[] TITLES={"Themes","Icon pack","Police alert distance","Cluster alerts","Android Auto setup"};
 static int runs;
 static View decorate(View view,int patch){return patch==0?ThemeSelector.decorate(view):patch==1?IconPack.decorate(view):patch==2?AlertDistance.decorate(view):patch==3?ClusterAlertSettings.decorate(view):AndroidAutoSettings.decorate(view);}
 static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
 /** Waze's section that holds Planned drive, as its renderer returns it. */
 static ViewGroup notifications(Context context){
  LinearLayout group=new LinearLayout(context);group.setTag("notifications_and_reminders");
  View planned=new View(context);planned.setTag("planned_drive");group.addView(planned,new LinearLayout.LayoutParams(-1,-2));
  return group;
 }
 static void check(List<Integer> order,boolean named){
  Context context=new Context(); if(!named)context.resources.ids.clear();
  ViewGroup original=notifications(context); View result=original;
  for(int patch:order) result=decorate(result,patch);
  for(int patch:order) result=decorate(result,patch);
  require(original.getChildCount()==1&&"planned_drive".equals(original.getChildAt(0).getTag())&&"notifications_and_reminders".equals(original.getTag()),order+" changed Waze's section");
  if(order.isEmpty()){require(result==original&&original.getParent()==null,"Section added without a patch");runs++;return;}
  ViewGroup page=(ViewGroup)result;
  require(page.getChildCount()==2&&page.getChildAt(1)==original,order+" did not keep Waze's section below Patches");
  ViewGroup section=(ViewGroup)page.getChildAt(0);
  View heading=section.getChildAt(0);
  CharSequence headingText=named?((SettingsTitleText)heading).text.text:((TextView)heading).text;
  require("Patches".equals(headingText),order+" heading: "+headingText);
  List<String> expected=new ArrayList<>(),actual=new ArrayList<>();
  for(int i=0;i<5;i++)if(order.contains(i))expected.add(TAGS[i]);
  for(int i=1;i<section.getChildCount();i++){
   WazeSettingsView row=(WazeSettingsView)section.getChildAt(i);actual.add((String)row.getTag());
   require(row.title.equals(TITLES[Arrays.asList(TAGS).indexOf(row.getTag())])&&row.subtitle!=null&&!row.subtitle.isEmpty(),order+" row text: "+row.title);
   boolean last=i==section.getChildCount()-1;
   if(named){
    require(row.icon.drawable!=null&&row.icon.getVisibility()==View.VISIBLE,order+" row has no icon: "+row.title);
    require(row.separator.getVisibility()==(last?View.GONE:View.VISIBLE),order+" dividing line after "+row.title);
   }else require(row.icon.drawable==null,"Icon set on an unknown view");
  }
  require(expected.equals(actual),order+" -> "+actual);
  for(String tag:new String[]{"other","map_mode","planned_drive"}){View unrelated=new View(context);unrelated.setTag(tag);for(int patch:order)require(decorate(unrelated,patch)==unrelated,"Unrelated row changed: "+tag);}
  runs++;
 }
 static void visit(List<Integer> order){check(order,true);for(int i=0;i<5;i++)if(!order.contains(i)){List<Integer> next=new ArrayList<>(order);next.add(i);visit(next);}}
 public static void main(String[] args){
  visit(List.of());
  // A Waze version without the named heading and icon views still gets the section, with a plain heading.
  check(List.of(3,0,4,2,1),false);
  Context context=new Context();if(!IconPack.summary(context).equals("Google Maps"))throw new AssertionError("Default icon pack");
  context.saved="waze";if(!IconPack.summary(context).equals("Waze original"))throw new AssertionError("Saved stock choice lost");
  context.saved="google_maps";if(!IconPack.summary(context).equals("Google Maps"))throw new AssertionError("Saved Google choice lost");
  if(!ClusterAlertSettings.summary(context).equals("Below the turn card"))throw new AssertionError("Default cluster alert placement");
  context.getSharedPreferences("morphe_cluster_alerts",0).edit().putString("mode","replace").apply();
  if(!ClusterAlertSettings.summary(context).equals("In place of the turn card"))throw new AssertionError("Saved cluster alert placement lost");
  context.getSharedPreferences("morphe_cluster_alerts",0).edit().putString("mode","unknown").apply();
  if(!ClusterAlertSettings.summary(context).equals("Below the turn card"))throw new AssertionError("Unknown cluster alert placement accepted");
  System.out.println("PASS: "+runs+" settings selections/orders, Patches section above Waze's own, row order, icons, dividing lines, repeat decoration, plain-heading fallback, Google default and saved icon choices, cluster alert placement (JVM view fixtures)");
 }
}
